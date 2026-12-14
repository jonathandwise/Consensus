import { test, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import worker from '../src/index.js';
import { runPipeline, loadState, FEED_KEY } from '../src/pipeline.js';
import { FakeAI, FakeKV, NOW, makeEnv, makeFetch } from './fakes.js';

let fetchFn;
beforeEach(() => {
  fetchFn = makeFetch();
  globalThis.fetch = fetchFn;
});

const feedOf = async (env) => JSON.parse(await env.KV.get(FEED_KEY));

// The first run of a day only discovers; the next run processes titles.
async function fill(env, now = NOW) {
  const first = await runPipeline(env, now);
  const second = await runPipeline(env, now + 60_000);
  return { ...second, discovered: first.discovered, first };
}

test('discovery run, then a processing run that summarizes and publishes a feed', async () => {
  const env = makeEnv();
  const s = await fill(env);
  assert.equal(s.first.processed.length, 0, 'discovery gets a run to itself');
  assert.ok(s.first.subrequests <= 46 && s.subrequests <= 46, `used ${s.first.subrequests} + ${s.subrequests} subrequests`);
  assert.equal(s.discovered, 7);
  assert.ok(s.processed.length >= 5, JSON.stringify(s));
  assert.deepEqual(s.skipped, ['tv:252'], 'old-season returning show is skipped');

  const feed = await feedOf(env);
  assert.equal(feed.count, s.processed.length);
  const m = feed.items.find((x) => x.key === 'movie:101');
  assert.equal(m.title, 'Movie 101');
  assert.equal(m.date, '2026-11-25', 'latest US release (digital) is the feed date');
  assert.equal(m.cert, 'R');
  assert.equal(m.overview, 'A detective returns home. Things go wrong.');
  assert.deepEqual(m.genres, ['Thriller', 'Drama']);
  assert.equal(m.providers.stream[0].name, 'Netflix');
  assert.ok(m.scores.critic > 70 && m.scores.audience > 60);
  assert.equal(m.ai.pacing, 100);
  assert.deepEqual(m.ai.flags, ['slow_start']);
  assert.deepEqual(m.ai.praise, ['lead performance', 'tense set pieces', 'score']);
  assert.equal(m.ai.basedOn, 4, '2 TMDB reviews + 2 non-spoiler Trakt comments');

  const ko = feed.items.find((x) => x.key === 'movie:103');
  assert.ok(ko.flags.includes('subtitles'));

  // Spoiler comments never reach the model.
  const prompts = env.AI.calls.map((c) => c.input.messages[1].content).join('\n');
  assert.ok(!prompts.includes('brother dies'));
});

test('TV: new series vs returning season, canceled flag, season comments', async () => {
  const env = makeEnv();
  await fill(env);
  const feed = await feedOf(env);
  const ret = feed.items.find((x) => x.key === 'tv:251');
  assert.equal(ret.seasonLabel, 'Season 2');
  assert.equal(ret.date, '2026-11-20');
  assert.equal(ret.scores.scope, 'series');
  assert.deepEqual(ret.genres, ['Science Fiction', 'Fantasy', 'Action', 'Adventure']);
  assert.ok(fetchFn.log.some((u) => u.includes('/shows/tt251/seasons/2/comments')));
  const fresh = feed.items.find((x) => x.key === 'tv:201');
  assert.equal(fresh.seasonLabel, null);
  assert.ok(feed.items.find((x) => x.key === 'tv:202').flags.includes('canceled'));
  assert.ok(!feed.items.some((x) => x.key === 'tv:252'));
});

test('idle run writes nothing; later runs refresh without re-summarizing', async () => {
  const env = makeEnv();
  await fill(env);
  const calls = env.AI.calls.length;
  const writes = env.KV.writes;
  const s2 = await runPipeline(env, NOW + 15 * 60_000);
  assert.equal(s2.processed.length, 0);
  assert.equal(env.KV.writes, writes, 'no KV writes when nothing is due');

  const s3 = await fill(env, NOW + 3 * 86_400_000);
  assert.ok(s3.processed.length > 0, 'young titles refresh after 2 days');
  assert.equal(env.AI.calls.length, calls, 'same review count: no new AI call');
});

test('AI out of quota: titles still publish with scores and are retried later', async () => {
  const env = makeEnv({ AI: new FakeAI('fail') });
  const s = await fill(env);
  assert.ok(s.processed.length > 0);
  const feed = await feedOf(env);
  assert.ok(feed.items.every((x) => x.ai === null));
  const state = await loadState(env);
  assert.ok(Object.values(state.index).some((e) => e.aiPending));
  assert.ok(state.errors.some((e) => /AI summary failed/.test(e.msg)));

  env.AI = new FakeAI('fenced');
  const s2 = await fill(env, NOW + 86_400_000);
  assert.ok(s2.aiCalls > 0, 'pending summaries run once quota resets');
  const feed2 = await feedOf(env);
  assert.ok(feed2.items.some((x) => x.ai && x.ai.verdict));
});

test('neuron budget stops new summaries for the day', async () => {
  const env = makeEnv({ DAILY_NEURON_BUDGET: '300' });
  const s = await fill(env);
  // ~24 neurons per fake call; summaries stop once fewer than 250 of the 300 remain.
  assert.ok(s.aiCalls >= 1 && s.aiCalls <= 3, `aiCalls ${s.aiCalls}`);
  assert.ok(s.neuronsToday < 300);
  const state = await loadState(env);
  assert.ok(Object.values(state.index).filter((e) => e.aiPending).length >= 3);
});

test('batch size and subrequest cap are respected; KV without bulk reads works', async () => {
  const env = makeEnv({ BATCH_SIZE: '2', KV: new FakeKV({ bulk: false }) });
  const s = await fill(env);
  assert.equal(s.processed.length + s.skipped.length, 2);
  const env2 = makeEnv({ SUBREQUEST_LIMIT: '20' });
  const s2 = await fill(env2);
  assert.ok(s2.first.subrequests <= 20 && s2.subrequests <= 20);
  assert.ok((await feedOf(env)).count === s.processed.length);
});

test('MDBList failure falls back to TMDB score and records still publish', async () => {
  globalThis.fetch = makeFetch({ failMdblist: true });
  const env = makeEnv();
  await fill(env);
  const m = (await feedOf(env)).items.find((x) => x.key === 'movie:101');
  assert.equal(m.scores.critic, null);
  assert.deepEqual(m.scores.sources.map((x) => x.s), ['tmdb']);
});

test('titles leave the feed when their release ages out of the window', async () => {
  const env = makeEnv({ WINDOW_DAYS: '90' });
  await fill(env);
  const later = Date.parse('2027-03-10T18:00:00Z'); // movie dates in Oct/Nov 2026 fall out
  globalThis.fetch = makeFetch();
  const s = await runPipeline(env, later);
  assert.ok(s.pruned >= 3, JSON.stringify(s));
  const feed = await feedOf(env);
  assert.ok(!feed.items.some((x) => x.key.startsWith('movie:')));
});

test('HTTP routes: feed, status, admin auth and debug', async () => {
  const env = makeEnv();
  const empty = await (await worker.fetch(new Request('https://w/feed'), env)).json();
  assert.equal(empty.count, 0);
  await fill(env);
  const res = await worker.fetch(new Request('https://w/feed'), env);
  assert.equal(res.headers.get('cache-control'), 'public, max-age=600');
  assert.ok((await res.json()).count > 0);
  const st = await (await worker.fetch(new Request('https://w/status'), env)).json();
  assert.equal(st.keys.tmdb, true);
  assert.equal((await worker.fetch(new Request('https://w/admin/run'), env)).status, 401);
  const dbg = await (await worker.fetch(new Request('https://w/admin/debug?token=secret&type=movie&id=101&ai=1'), env)).json();
  assert.equal(dbg.record.title, 'Movie 101');
  assert.ok(dbg.prompt.includes('Reviews and comments (4)'));
  assert.ok(dbg.record.ai.verdict.length > 0);
});

test('rotation keeps one stuck title from blocking every run', async () => {
  const { pickBatch } = await import('../src/pipeline.js');
  const state = { index: {} };
  for (let i = 0; i < 6; i++) state.index[`movie:${i}`] = { type: 'movie', id: i, pop: 100 - i, date: '2026-12-01' };
  const firsts = new Set();
  for (let slot = 0; slot < 6; slot++) firsts.add(pickBatch(state, NOW + slot * 600_000, 2, true)[0][0]);
  assert.ok(firsts.size >= 2, 'different runs start from different titles');
  assert.equal(pickBatch(state, NOW, 10, true).length, 6);
});

test('only the start of long reviews is cleaned (CPU)', async () => {
  const { tmdbReviews } = await import('../src/sources.js');
  const long = 'great acting **really** '.repeat(2000);
  const r = tmdbReviews({ reviews: { results: Array.from({ length: 30 }, (_, i) => ({ content: long, created_at: `2026-11-${String(i % 28 + 1).padStart(2, '0')}T00:00:00Z` })) } }, null);
  assert.equal(r.total, 30);
  assert.equal(r.items.length, 15);
  assert.ok(r.items.every((x) => x.text.length <= 900 && !x.text.includes('*')));
  assert.equal(r.items[0].date, '2026-11-28');
});

test('returning seasons also read recent show comments; /status lists per-title source counts', async () => {
  const env = makeEnv();
  await fill(env);
  assert.ok(fetchFn.log.some((u) => u.includes('/shows/tt251/seasons/2/comments/likes')));
  assert.ok(fetchFn.log.some((u) => u.includes('/shows/tt251/comments/newest')));
  const st = await (await worker.fetch(new Request('https://w/status'), env)).json();
  const m = st.recentTitles.find((x) => x.key === 'movie:101');
  assert.deepEqual([m.tmdbReviews, m.traktComments, m.traktHttp, m.textsUsed, m.ai], [2, 2, '200', 4, 'summarized']);
  const show = st.recentTitles.find((x) => x.key === 'tv:251');
  assert.equal(show.traktHttp, '200+200');
});

test('older summaries are redone once after a prompt change', async () => {
  const env = makeEnv();
  await fill(env);
  const key = 't:movie:101';
  const rec = JSON.parse(await env.KV.get(key));
  rec.ai.v = 1;
  await env.KV.put(key, JSON.stringify(rec));
  const before = env.AI.calls.length;
  await fill(env, NOW + 3 * 86_400_000);
  assert.ok(env.AI.calls.length > before);
  assert.equal(JSON.parse(await env.KV.get(key)).ai.v, 2);
});
