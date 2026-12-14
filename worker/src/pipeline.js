import { config } from './config.js';
import { Budget, DAY, OutOfSubrequests, cleanText, dayMs, isoDay, truncate } from './util.js';
import {
  discoverAll, latestSeason, movieReleaseInfo, normalizeGenres, providersFor, tmdbDetails, tvRating,
} from './tmdb.js';
import { fetchMdblist, fetchTraktComments, tmdbReviews } from './sources.js';
import { computeScores } from './scoring.js';
import { AI_VERSION, buildMessages, selectTexts, summarize } from './ai.js';

export const STATE_KEY = 'state';
export const FEED_KEY = 'feed';
export const titleKey = (key) => `t:${key}`;

const HOUR = 3_600_000;
const AI_RESERVE = 250; // neurons kept free before starting another summary

export async function loadState(env) {
  let saved = null;
  try {
    const raw = await env.KV.get(STATE_KEY);
    saved = raw ? JSON.parse(raw) : null;
  } catch {
    saved = null;
  }
  return {
    v: 1,
    lastDiscover: null,
    index: {},
    budget: { day: null, neurons: 0 },
    errors: [],
    feedAt: null,
    feedCount: 0,
    ...(saved || {}),
  };
}

function logError(state, where, e) {
  state.errors = [{ at: new Date().toISOString(), where, msg: String(e?.message || e).slice(0, 300) }, ...(state.errors || [])].slice(0, 10);
}

export function mergeIndex(state, candidates, nowMs) {
  const today = isoDay(nowMs);
  for (const c of candidates) {
    const e = state.index[c.key];
    if (e) {
      e.pop = c.pop;
      e.seen = today;
      if (!e.processedAt && c.date) e.date = c.date;
    } else {
      state.index[c.key] = { type: c.type, id: c.id, title: c.title, date: c.date || today, pop: c.pop, src: c.src, added: today, seen: today };
    }
  }
}

// Drops titles whose release date has left the window, and never-shown entries that
// discovery hasn't returned for 10+ days.
export function prune(state, nowMs, c) {
  const cutoff = isoDay(nowMs - c.windowDays * DAY);
  const stale = isoDay(nowMs - 10 * DAY);
  const removed = [];
  for (const [key, e] of Object.entries(state.index)) {
    const skipping = e.skipUntil && e.skipUntil > nowMs;
    const tooOld = e.date && e.date < cutoff;
    const forgotten = !e.ready && e.seen && e.seen < stale && !skipping;
    if ((tooOld && !skipping) || forgotten) {
      if (e.ready) removed.push(key);
      delete state.index[key];
    }
  }
  return removed;
}

function isDue(e, nowMs, aiRoom) {
  if (e.skipUntil && e.skipUntil > nowMs) return false;
  if (!e.processedAt) return true;
  if (e.aiPending && aiRoom) return true;
  const ageDays = (nowMs - dayMs(e.date || isoDay(nowMs))) / DAY;
  const every = ageDays < 21 ? 2 * DAY : 7 * DAY; // scores move fast in the first weeks
  return nowMs - e.processedAt >= every;
}

export function pickBatch(state, nowMs, n, aiRoom) {
  const due = Object.entries(state.index)
    .filter(([, e]) => isDue(e, nowMs, aiRoom))
    .sort(([, a], [, b]) => (!a.processedAt - !b.processedAt) * -1 || (b.pop || 0) - (a.pop || 0));
  // If a run gets cut off (e.g. by the CPU limit) nothing is saved, so the same title would come up
  // first forever. Rotating the starting point between runs keeps one bad title from blocking the rest.
  const start = due.length > n ? Math.floor(nowMs / 600_000) % Math.min(3, due.length) : 0;
  return [...due.slice(start), ...due.slice(0, start)].slice(0, n);
}

/**
 * Fetches everything for one title and builds its feed record (no KV writes).
 * Returns {skip:true, reason, date} for TV shows whose latest season started before the window.
 */
export async function buildRecord(env, c, run, key, entry, prev, nowMs, aiPlan) {
  const { type, id } = entry;
  const today = isoDay(nowMs);
  const cutoff = isoDay(nowMs - c.windowDays * DAY);
  const det = await tmdbDetails(run, env, type, id);
  if (!det.ok || !det.data) throw new Error(`TMDB details HTTP ${det.status}${det.error ? ` ${det.error}` : ''}`);
  const d = det.data;

  let date;
  let year;
  let season = null;
  let seasonLabel = null;
  let episodes = null;
  let runtime;
  let cert;
  let released = null;
  if (type === 'movie') {
    const rel = movieReleaseInfo(d, c.region, today);
    date = rel.date;
    year = (d.release_date || date || '').slice(0, 4);
    runtime = d.runtime || null;
    cert = rel.cert;
    released = { theatrical: rel.theatrical, digital: rel.digital };
  } else {
    const ls = latestSeason(d, today);
    const newShow = d.first_air_date && d.first_air_date >= cutoff;
    if (!newShow) {
      if (!ls || ls.air_date < cutoff) return { skip: true, reason: 'latest season started before the window' };
      season = ls.season_number;
      seasonLabel = `Season ${season}`;
      date = ls.air_date;
    } else {
      season = null;
      date = d.first_air_date;
    }
    episodes = ls?.episode_count || null;
    year = (date || d.first_air_date || '').slice(0, 4);
    runtime = (d.episode_run_time && d.episode_run_time[0]) || d.last_episode_to_air?.runtime || null;
    cert = tvRating(d, c.region);
  }

  const imdbId = d.external_ids?.imdb_id || d.imdb_id || null;
  const [mdb, comments] = await Promise.all([
    fetchMdblist(run, env, type, id),
    fetchTraktComments(run, env, type, imdbId, season, date),
  ]);
  const reviews = tmdbReviews(d, seasonLabel ? date : null);
  const texts = selectTexts(reviews.items, comments.items);
  const nText = reviews.total + comments.total;
  const scores = computeScores(mdb.ratings, { avg: d.vote_average || 0, count: d.vote_count || 0 });

  const meta = {
    type,
    title: d.title || d.name || entry.title,
    year: Number(year) || null,
    seasonLabel,
    genres: normalizeGenres(d.genres),
    overview: truncate(cleanText(d.overview || ''), 360),
  };

  // Decide whether this title needs a (new) AI summary.
  const prevAI = prev?.ai || null;
  const lastN = entry.nText || 0;
  const needAI = !prevAI
    || prevAI.v !== AI_VERSION
    || (prevAI.lowData && texts.length >= 3)
    || nText >= Math.max(lastN * 1.5, lastN + 4)
    || (nText > lastN && nowMs - (entry.aiAt || 0) > 14 * DAY);

  let ai = prevAI;
  let neurons = 0;
  let aiRan = false;
  let aiPending = false;
  let aiError = null;
  let aiNotes = [];
  if (needAI) {
    if (aiPlan.allowed()) {
      try {
        const r = await summarize(env, c, meta, texts, scores);
        ai = { ...r.ai, at: today };
        neurons = r.neurons;
        aiRan = true;
        aiNotes = r.notes;
      } catch (e) {
        neurons = e.neurons || 0;
        aiPending = true;
        aiError = e;
        aiNotes = e.notes || [];
      }
    } else {
      aiPending = true;
    }
  }

  const flags = [
    ...(ai?.flags || []),
    d.original_language && d.original_language !== 'en' ? 'subtitles' : null,
    d.status === 'Canceled' ? 'canceled' : null,
    scores.split ? 'split' : null,
  ].filter(Boolean);

  const record = {
    key,
    type,
    tmdbId: id,
    imdbId,
    title: meta.title,
    year: meta.year,
    date,
    released,
    season,
    seasonLabel,
    episodes,
    poster: d.poster_path || null,
    backdrop: d.backdrop_path || null,
    overview: meta.overview,
    genres: meta.genres,
    runtime,
    cert: cert || null,
    status: d.status || null,
    lang: d.original_language || null,
    pop: entry.pop || 0,
    scores: { ...scores, scope: seasonLabel ? 'series' : 'title' },
    ai: ai || null,
    flags: [...new Set(flags)],
    providers: providersFor(d, c.region),
    tmdbUrl: `https://www.themoviedb.org/${type}/${id}`,
    updated: new Date(nowMs).toISOString(),
  };
  const sources = {
    tmdbReviews: reviews.total,
    traktComments: comments.total,
    traktHttp: comments.status,
    scores: mdb.ratings.length,
    mdblist: mdb.note || 'ok',
    textsUsed: texts.length,
    model: aiRan ? ai.model.split('/').pop() : undefined,
    aiNotes: aiNotes.length ? aiNotes : undefined,
  };
  return { record, nText, aiRan, aiPending, aiError, neurons, texts, meta, scores, sources, mdbNote: mdb.note };
}

async function processTitle(env, c, run, state, key, entry, nowMs) {
  let prev = null;
  try {
    const raw = await env.KV.get(titleKey(key));
    prev = raw ? JSON.parse(raw) : null;
  } catch {
    prev = null;
  }
  const aiPlan = { allowed: () => c.neuronBudget - state.budget.neurons > AI_RESERVE };
  const r = await buildRecord(env, c, run, key, entry, prev, nowMs, aiPlan);
  if (r.skip) {
    entry.skipUntil = nowMs + 14 * DAY;
    entry.skipped = true;
    entry.date = isoDay(nowMs);
    entry.processedAt = nowMs;
    if (entry.ready) {
      await env.KV.delete(titleKey(key));
      entry.ready = false;
      return { skipped: true, removed: true };
    }
    return { skipped: true };
  }
  state.budget.neurons += r.neurons;
  if (r.aiError) logError(state, key, r.aiError);
  // What each source returned for the last few titles, shown on /status for troubleshooting.
  state.recent = [{
    key,
    title: r.record.title,
    at: new Date(nowMs).toISOString(),
    ...r.sources,
    ai: r.aiRan ? 'summarized' : r.aiPending ? 'pending' : 'kept',
  }, ...(state.recent || [])].slice(0, 12);
  await env.KV.put(titleKey(key), JSON.stringify(r.record));
  Object.assign(entry, {
    title: r.record.title,
    date: r.record.date || entry.date,
    processedAt: nowMs,
    ready: true,
    skipped: false,
    fails: 0,
    aiPending: r.aiPending,
  });
  delete entry.skipUntil;
  if (r.aiRan) {
    entry.aiAt = nowMs;
    entry.nText = r.nText;
  }
  return { ai: r.aiRan };
}

async function getMany(kv, keys) {
  const out = [];
  for (let i = 0; i < keys.length; i += 100) {
    const chunk = keys.slice(i, i + 100);
    let got = null;
    try {
      const m = await kv.get(chunk); // bulk read where supported
      if (m instanceof Map) got = chunk.map((k) => m.get(k) ?? null);
    } catch {
      got = null;
    }
    if (!got) got = await Promise.all(chunk.map((k) => kv.get(k)));
    out.push(...got);
  }
  return out;
}

// The feed is assembled by joining stored JSON strings, so it costs almost no CPU.
async function rebuildFeed(env, state, c, nowMs) {
  const keys = Object.entries(state.index).filter(([, e]) => e.ready).map(([k]) => titleKey(k));
  const values = (await getMany(env.KV, keys)).filter(Boolean);
  const body = `{"v":1,"generatedAt":"${new Date(nowMs).toISOString()}","region":"${c.region}",`
    + `"windowDays":${c.windowDays},"count":${values.length},"items":[${values.join(',')}]}`;
  await env.KV.put(FEED_KEY, body);
  state.feedAt = nowMs;
  state.feedCount = values.length;
}

export async function runPipeline(env, nowMs = Date.now(), opts = {}) {
  const c = config(env);
  const run = { sub: new Budget(c.subrequestLimit) };
  const state = await loadState(env);
  const today = isoDay(nowMs);
  if (state.budget?.day !== today) state.budget = { day: today, neurons: 0 };
  const summary = { discovered: 0, processed: [], skipped: [], failed: [], pruned: 0, aiCalls: 0 };
  let stateChanged = false;
  let feedChanged = false;

  if (opts.discover || state.lastDiscover !== today) {
    try {
      const candidates = await discoverAll(run, env, c, nowMs);
      mergeIndex(state, candidates, nowMs);
      state.lastDiscover = today;
      summary.discovered = candidates.length;
    } catch (e) {
      logError(state, 'discover', e);
    }
    stateChanged = true;
  }

  const removed = prune(state, nowMs, c);
  if (removed.length) {
    await Promise.all(removed.map((k) => env.KV.delete(titleKey(k))));
    summary.pruned = removed.length;
    stateChanged = true;
    feedChanged = true;
  }

  const aiRoom = c.neuronBudget - state.budget.neurons > AI_RESERVE;
  // Discovery gets a run to itself so each run stays inside the free plan's 10 ms CPU limit.
  const picks = summary.discovered && !opts.alsoProcess ? [] : pickBatch(state, nowMs, opts.limit || c.batchSize, aiRoom);
  for (const [key, entry] of picks) {
    if (run.sub.left < 5) break;
    try {
      const r = await processTitle(env, c, run, state, key, entry, nowMs);
      stateChanged = true;
      if (r.skipped) {
        summary.skipped.push(key);
        if (r.removed) feedChanged = true;
      } else {
        summary.processed.push(key);
        feedChanged = true;
        if (r.ai) summary.aiCalls++;
      }
    } catch (e) {
      if (e instanceof OutOfSubrequests) break;
      entry.fails = (entry.fails || 0) + 1;
      entry.skipUntil = nowMs + Math.min(24, 2 ** entry.fails) * HOUR;
      logError(state, key, e);
      summary.failed.push(key);
      stateChanged = true;
    }
  }

  if (feedChanged || (!state.feedAt && Object.values(state.index).some((e) => e.ready))) {
    await rebuildFeed(env, state, c, nowMs);
    stateChanged = true;
  }
  if (stateChanged) await env.KV.put(STATE_KEY, JSON.stringify(state));
  summary.subrequests = run.sub.used;
  summary.neuronsToday = Math.round(state.budget.neurons);
  return summary;
}

export async function statusOf(env, nowMs = Date.now()) {
  const c = config(env);
  const state = await loadState(env);
  const entries = Object.values(state.index);
  const aiRoom = c.neuronBudget - (state.budget?.day === isoDay(nowMs) ? state.budget.neurons : 0) > AI_RESERVE;
  return {
    feedUpdated: state.feedAt ? new Date(state.feedAt).toISOString() : null,
    titlesInFeed: state.feedCount || 0,
    tracked: entries.length,
    waiting: entries.filter((e) => isDue(e, nowMs, aiRoom)).length,
    summariesPending: entries.filter((e) => e.aiPending).length,
    lastDiscover: state.lastDiscover,
    neuronsToday: state.budget?.day === isoDay(nowMs) ? Math.round(state.budget.neurons) : 0,
    neuronBudget: c.neuronBudget,
    models: c.models.map((m) => m.split('/').pop()),
    keys: {
      tmdb: Boolean(env.TMDB_TOKEN),
      mdblist: Boolean(env.MDBLIST_KEY),
      trakt: Boolean(env.TRAKT_CLIENT_ID),
      ai: Boolean(env.AI),
    },
    recentErrors: state.errors || [],
    recentTitles: state.recent || [],
  };
}

// For /admin/debug: everything about one title without saving anything.
export async function debugTitle(env, type, id, withAI, nowMs = Date.now()) {
  const c = config(env);
  const run = { sub: new Budget(c.subrequestLimit) };
  const entry = { type, id: Number(id), title: '', pop: 0 };
  const aiPlan = { allowed: () => withAI };
  const r = await buildRecord(env, c, run, `${type}:${id}`, entry, null, nowMs, aiPlan);
  if (r.skip) return r;
  return {
    record: r.record,
    textsUsed: r.texts.length,
    textsAvailable: r.nText,
    mdblist: r.mdbNote || 'ok',
    aiError: r.aiError ? String(r.aiError.message) : null,
    neurons: Math.round(r.neurons),
    prompt: buildMessages(r.meta, r.texts, r.scores).messages[1].content,
    subrequests: run.sub.used,
  };
}
