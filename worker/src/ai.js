import { clamp, truncate } from './util.js';
import { estimateNeurons } from './config.js';

// Fixed vocabulary so the app can offer "hide anything flagged for ..." filters.
// The app keeps the same keys and labels in Flags.kt.
export const AI_FLAGS = {
  slow_start: 'Slow start',
  sagging_middle: 'Sags in the middle',
  weak_ending: 'Weak ending',
  cliffhanger: 'Ends on a cliffhanger',
  too_long: 'Overlong',
  confusing: 'Confusing plot',
  violence: 'Graphic violence',
  gore: 'Gore',
  sexual_content: 'Sexual content',
  jump_scares: 'Jump scares',
  bleak: 'Bleak',
  animal_harm: 'Animal harm',
  shaky_cam: 'Shaky camera',
};

// Bump when the prompt or output format changes, so every title gets re-summarized.
export const AI_VERSION = 2;

const MAX_TEXT_CHARS = 8000;
const PER_ITEM_CHARS = 600;

// Picks a varied set of reviews/comments within a character budget, interleaving sources.
export function selectTexts(reviews, comments) {
  const byLikes = [...comments].sort((a, b) => b.likes - a.likes);
  const queues = [reviews.slice(0, 12), byLikes.slice(0, 15)];
  const picked = [];
  let used = 0;
  let i = 0;
  while (queues.some((q) => q.length)) {
    const q = queues[i++ % queues.length];
    const item = q.shift();
    if (!item) continue;
    const text = truncate(item.text, PER_ITEM_CHARS);
    if (used + text.length > MAX_TEXT_CHARS) break;
    picked.push({ ...item, text });
    used += text.length;
  }
  return picked;
}

const SCHEMA = {
  type: 'object',
  properties: {
    verdict: { type: 'string' },
    praise: { type: 'array', items: { type: 'string' } },
    dealbreakers: { type: 'array', items: { type: 'string' } },
    pacing: { type: 'integer', minimum: 1, maximum: 10 },
    tone: { type: 'integer', minimum: 1, maximum: 10 },
    flags: { type: 'array', items: { type: 'string', enum: Object.keys(AI_FLAGS) } },
    divisive: { type: 'boolean' },
  },
  required: ['verdict', 'praise', 'dealbreakers', 'pacing', 'tone', 'flags', 'divisive'],
};

export function buildMessages(meta, texts, scores) {
  const lowData = texts.length < 3;
  const what = meta.type === 'movie' ? 'movie' : meta.seasonLabel ? `TV series (${meta.seasonLabel})` : 'TV series';
  const scoreLine = [
    scores.critic !== null ? `critics ${scores.critic}/100` : null,
    scores.audience !== null ? `audiences ${scores.audience}/100` : null,
  ].filter(Boolean).join(', ') || 'no scores yet';

  const lines = texts.map((t, n) => {
    const tags = [t.src, t.rating ? `${t.rating}/10` : null, t.likes ? `${t.likes} likes` : null].filter(Boolean).join(', ');
    return `${n + 1}. [${tags}] ${t.text}`;
  });

  const system = 'You distill reactions to a newly released movie or TV season into short, spoiler-free tags for a '
    + 'discovery app that helps people decide what to watch. Base praise, deal-breakers, verdict and flags only on the '
    + 'reviews provided, never on your own opinion or outside knowledge. Pacing and tone may also use the synopsis and '
    + 'genres. Never reveal plot twists, deaths or endings. Reply with a single JSON object and nothing else.';

  const rules = lowData
    ? 'There are too few reviews to judge consensus. Return "verdict": "", empty "praise", "dealbreakers" and "flags", '
      + '"divisive": false, and estimate pacing and tone from the synopsis and genres, each an integer from 1 to 10 '
      + '(pacing: 1 = slow-burn, 10 = relentless; tone: 1 = dark and heavy, 10 = light and comedic).'
    : [
      'Return a JSON object with these keys:',
      '- verdict: one sentence, at most 20 words, on what reviewers agree on and who it suits.',
      '- praise: up to 4 things reviewers repeatedly praise, each 1-4 words, lowercase (e.g. "lead performance", "tense set pieces").',
      '- dealbreakers: up to 3 recurring complaints that would make someone skip or quit it, each 1-5 words, lowercase (e.g. "slow first hour").',
      '- pacing: integer from 1 to 10 (1 = slow-burn or meditative, 5 = steady, 10 = relentless).',
      '- tone: integer from 1 to 10 (1 = dark, bleak or heavy, 5 = mixed, 10 = light, comedic or feel-good).',
      `- flags: only keys from this list that reviewers explicitly mention: ${Object.keys(AI_FLAGS).join(', ')}.`,
      '- divisive: true only if reactions are sharply split.',
      'Only list praise or complaints that at least two different reviewers make, unless there are fewer than 5 reviews.',
    ].join('\n');

  const user = [
    `Title: ${meta.title}${meta.year ? ` (${meta.year})` : ''} - ${what}`,
    `Genres: ${meta.genres.join(', ') || 'unknown'}`,
    `Synopsis: ${meta.overview || 'none'}`,
    `Scores: ${scoreLine}`,
    '',
    texts.length ? `Reviews and comments (${texts.length}):\n${lines.join('\n')}` : 'Reviews and comments: none yet.',
    '',
    rules,
  ].join('\n');

  return { messages: [{ role: 'system', content: system }, { role: 'user', content: user }], lowData };
}

// Pulls a JSON object out of whatever shape the model returned.
export function parseAIJson(out) {
  if (out && typeof out === 'object') {
    if (out.response && typeof out.response === 'object') return out.response;
    const content = out.choices?.[0]?.message?.content;
    if (typeof content === 'string') return parseAIJson(content);
    if (typeof out.response === 'string') return parseAIJson(out.response);
    if ('verdict' in out || 'praise' in out) return out;
    return null;
  }
  if (typeof out !== 'string') return null;
  const text = out.replace(/<think>[\s\S]*?<\/think>/g, '').replace(/```(?:json)?/g, '');
  const start = text.indexOf('{');
  const end = text.lastIndexOf('}');
  if (start < 0 || end <= start) return null;
  try {
    return JSON.parse(text.slice(start, end + 1));
  } catch {
    return null;
  }
}

function cleanTags(list, max, maxWords) {
  const out = [];
  for (const raw of Array.isArray(list) ? list : []) {
    const t = String(raw || '').replace(/["“”.]+/g, '').replace(/\s+/g, ' ').trim().toLowerCase();
    if (!t || t.split(' ').length > maxWords + 2 || out.includes(t)) continue;
    out.push(t.length > 40 ? truncate(t, 40) : t);
    if (out.length >= max) break;
  }
  return out;
}

export function sanitizeAI(obj, lowData) {
  if (!obj || typeof obj !== 'object') return null;
  // The model answers on a 1-10 scale; the app uses 0-100. Values above 10 are treated as 0-100 already.
  const int = (x, d) => {
    const n = Number(x);
    if (x === null || x === '' || !Number.isFinite(n)) return d;
    return n <= 10 ? Math.round((clamp(n, 1, 10) - 1) / 9 * 100) : clamp(Math.round(n), 0, 100);
  };
  const verdict = lowData ? '' : truncate(String(obj.verdict || '').replace(/\s+/g, ' ').trim(), 180);
  return {
    verdict,
    praise: lowData ? [] : cleanTags(obj.praise, 4, 4),
    dealbreakers: lowData ? [] : cleanTags(obj.dealbreakers, 3, 5),
    pacing: int(obj.pacing, 50),
    tone: int(obj.tone, 50),
    flags: lowData ? [] : [...new Set((Array.isArray(obj.flags) ? obj.flags : []).filter((f) => f in AI_FLAGS))],
    divisive: lowData ? false : Boolean(obj.divisive),
    lowData,
    v: AI_VERSION,
  };
}

// Models that "think" before answering can spend the whole token allowance thinking and never
// write the JSON, so thinking is switched off for them.
const THINKERS = /gemma-4|qwen3|glm-4|deepseek-r1|qwq/i;

async function callModel(env, model, messages, withSchema) {
  let msgs = messages;
  const input = { max_tokens: 700, temperature: 0.2 };
  if (THINKERS.test(model)) input.chat_template_kwargs = { enable_thinking: false };
  if (/qwen3/i.test(model)) {
    msgs = messages.map((m, i) => (i === messages.length - 1 ? { ...m, content: `${m.content}\n/no_think` } : m));
  }
  input.messages = msgs;
  if (withSchema) input.response_format = { type: 'json_schema', json_schema: SCHEMA };
  return env.AI.run(model, input);
}

// Short description of an unusable reply, for /status.
function describe(out) {
  if (!out || typeof out !== 'object') return typeof out;
  const choice = out.choices?.[0];
  const content = choice ? choice.message?.content : out.response;
  const len = typeof content === 'string' ? content.length : content ? 'object' : 0;
  return `keys ${Object.keys(out).join(',')}; content ${len}${choice?.finish_reason ? `; finish ${choice.finish_reason}` : ''}`;
}

/**
 * Runs the summary. Tries JSON mode, then plain prompting, then the fallback model.
 * Returns {ai, neurons, model} or throws if every attempt failed.
 */
export async function summarize(env, c, meta, texts, scores) {
  const { messages, lowData } = buildMessages(meta, texts, scores);
  const inTok = Math.ceil(messages.reduce((n, m) => n + m.content.length, 0) / 3.6);
  let neurons = 0;
  let lastErr = null;
  const notes = [];
  for (const model of c.models) {
    // JSON mode first; plain prompting only if this model rejects JSON mode outright.
    for (const withSchema of [true, false]) {
      const name = `${model.split('/').pop()}${withSchema ? ' (json mode)' : ''}`;
      try {
        const out = await callModel(env, model, messages, withSchema);
        const usage = out?.usage || {};
        neurons += estimateNeurons(model, usage.prompt_tokens || inTok, usage.completion_tokens || 300);
        const ai = sanitizeAI(parseAIJson(out), lowData);
        if (ai) return { ai: { ...ai, model, basedOn: texts.length }, neurons, model, notes };
        lastErr = new Error(`${model} returned no usable JSON`);
        notes.push(`${name}: no JSON (${describe(out)})`);
        break;
      } catch (e) {
        lastErr = e;
        notes.push(`${name}: ${String(e?.message || e).slice(0, 160)}`);
        // Out of free neurons for today: don't burn more attempts.
        if (/daily|allocation|4006|quota/i.test(String(e?.message))) return fail(lastErr, neurons, notes);
      }
    }
  }
  return fail(lastErr, neurons, notes);
}

function fail(lastErr, neurons, notes) {
  const err = new Error(`AI summary failed: ${lastErr?.message || 'unknown'}`);
  err.neurons = neurons;
  err.notes = notes;
  throw err;
}
