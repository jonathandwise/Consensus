import { test } from 'node:test';
import assert from 'node:assert/strict';
import { computeScores } from '../src/scoring.js';
import { parseAIJson, sanitizeAI, selectTexts, buildMessages } from '../src/ai.js';
import { cleanText, truncate } from '../src/util.js';
import { normalizeGenres, movieReleaseInfo, latestSeason } from '../src/tmdb.js';
import { parseMdblistRatings } from '../src/sources.js';

test('scores: few votes are pulled toward the prior', () => {
  const tiny = computeScores([{ source: 'tomatoes', value: 100, score: 100, votes: 4 }], null);
  const big = computeScores([{ source: 'tomatoes', value: 88, score: 88, votes: 200 }], null);
  assert.ok(tiny.critic < big.critic, `${tiny.critic} should be below ${big.critic}`);
  assert.equal(tiny.audience, null);
});

test('scores: critic/audience split and source display', () => {
  const s = computeScores([
    { source: 'tomatoes', value: 92, score: 92, votes: 120 },
    { source: 'metacritic', value: 85, score: 85, votes: 40 },
    { source: 'imdb', value: 5.9, score: 59, votes: 20000 },
    { source: 'letterboxd', value: 2.8, score: 56, votes: 8000 },
    { source: 'rogerebert', value: 3.5, score: null, votes: null },
    { source: 'nonsense', value: 1, score: 1, votes: 1 },
  ], { avg: 6.1, count: 400 });
  assert.ok(s.critic > 80 && s.audience < 65, JSON.stringify(s));
  assert.equal(s.split, true);
  assert.deepEqual(s.sources.map((x) => x.s).slice(0, 3), ['tomatoes', 'metacritic', 'rogerebert']);
  assert.equal(s.sources.find((x) => x.s === 'letterboxd').display, '2.8/5');
  assert.equal(s.sources.find((x) => x.s === 'rogerebert').display, '3.5/4');
  assert.ok(s.sources.some((x) => x.s === 'tmdb'), 'adds TMDB fallback');
  assert.ok(s.confidence > 0.8);
});

test('scores: values without a normalized score are scaled', () => {
  const s = computeScores([{ source: 'imdb', value: 8, score: null, votes: 100000 }, { source: 'tomatoesaudience', value: 90, votes: 1000 }], null);
  assert.equal(s.sources.find((x) => x.s === 'imdb').score, 80);
  assert.ok(s.sources.some((x) => x.s === 'popcorn'));
});

test('AI output parsing handles object, fenced, OpenAI and junk shapes', () => {
  const body = { verdict: 'x', praise: [], dealbreakers: [], pacing: 1, tone: 2, flags: [], divisive: false };
  assert.deepEqual(parseAIJson({ response: body }), body);
  assert.deepEqual(parseAIJson({ response: '```json\n' + JSON.stringify(body) + '\n```' }), body);
  assert.deepEqual(parseAIJson({ choices: [{ message: { content: JSON.stringify(body) } }] }), body);
  assert.deepEqual(parseAIJson('<think>hmm {not json}</think>' + JSON.stringify(body)), body);
  assert.equal(parseAIJson({ response: 'nothing' }), null);
});

test('AI sanitizing clamps numbers, cleans tags and filters flags', () => {
  const a = sanitizeAI({ verdict: ' Great.  ', praise: ['Lead Performance.', 'lead performance', 'a', 'b', 'c', 'd'], dealbreakers: ['way too many words in this complaint to keep it'], pacing: 140, tone: -3, flags: ['gore', 'bogus'], divisive: 'yes' }, false);
  assert.deepEqual(a.praise, ['lead performance', 'a', 'b', 'c']);
  assert.deepEqual(a.dealbreakers, []);
  assert.equal(a.pacing, 100);
  assert.equal(a.tone, 0);
  assert.deepEqual(a.flags, ['gore']);
  assert.equal(a.divisive, true);
  const scale = sanitizeAI({ verdict: 'v', praise: [], dealbreakers: [], pacing: 1, tone: 10, flags: [] }, false);
  assert.deepEqual([scale.pacing, scale.tone], [0, 100], '1-10 answers map onto 0-100');
  assert.equal(sanitizeAI({ pacing: 5.5, tone: '7' }, true).pacing, 50);
  assert.equal(sanitizeAI({ pacing: null }, true).pacing, 50);
  const low = sanitizeAI({ verdict: 'x', praise: ['y'], pacing: 30, tone: 70, flags: ['gore'] }, true);
  assert.deepEqual([low.verdict, low.praise, low.flags, low.pacing], ['', [], [], 30]);
});

test('text selection interleaves sources and respects the budget', () => {
  const long = 'word '.repeat(400);
  const reviews = Array.from({ length: 20 }, (_, i) => ({ src: 'TMDB review', text: `${i} ${long}`, likes: 0 }));
  const comments = Array.from({ length: 20 }, (_, i) => ({ src: 'Trakt comment', text: `${i} ${long}`, likes: i }));
  const picked = selectTexts(reviews, comments);
  assert.ok(picked.length >= 10 && picked.length <= 27);
  assert.equal(picked[0].src, 'TMDB review');
  assert.equal(picked[1].src, 'Trakt comment');
  assert.ok(picked.reduce((n, t) => n + t.text.length, 0) <= 8000);
  const { messages, lowData } = buildMessages({ type: 'tv', title: 'X', year: 2026, seasonLabel: 'Season 2', genres: ['Drama'], overview: 'o' }, picked, { critic: 80, audience: null });
  assert.equal(lowData, false);
  assert.match(messages[1].content, /TV series \(Season 2\)/);
  assert.match(messages[1].content, /critics 80\/100/);
});

test('helpers: text cleanup, genres, release info, seasons, MDBList parsing', () => {
  assert.equal(cleanText('**Bold** [link](http://x.y) <i>it</i>  https://a.b/c ok'), 'Bold link it ok');
  assert.equal(truncate('one two three four', 9), 'one two…');
  assert.deepEqual(normalizeGenres([{ name: 'Sci-Fi & Fantasy' }, { name: 'Drama' }, { name: 'Action & Adventure' }]), ['Science Fiction', 'Fantasy', 'Drama', 'Action', 'Adventure']);
  const rel = movieReleaseInfo({ release_dates: { results: [{ iso_3166_1: 'US', release_dates: [{ type: 3, release_date: '2026-10-01T00:00:00Z', certification: 'PG-13' }, { type: 4, release_date: '2026-12-30T00:00:00Z' }] }] } }, 'US', '2026-12-12');
  assert.deepEqual(rel, { date: '2026-10-01', theatrical: '2026-10-01', digital: '2026-12-30', cert: 'PG-13' });
  assert.equal(latestSeason({ seasons: [{ season_number: 1, air_date: '2025-01-01' }, { season_number: 2, air_date: '2027-01-01' }] }, '2026-12-12').season_number, 1);
  assert.deepEqual(parseMdblistRatings({ ratings: [{ source: 'Tomatoes', value: 90, score: 90, votes: 10 }] }), [{ source: 'tomatoes', value: 90, score: 90, votes: 10 }]);
});

test('thinking is switched off, failures are explained, each model gets one try', async () => {
  const { summarize } = await import('../src/ai.js');
  const { config } = await import('../src/config.js');
  const seen = [];
  const env = { AI: { run: async (model, input) => {
    seen.push({ model, json: Boolean(input.response_format), kwargs: input.chat_template_kwargs, last: input.messages.at(-1).content.slice(-9) });
    if (model.includes('gemma')) return { choices: [{ message: { content: null }, finish_reason: 'length' }], usage: {} };
    if (model.includes('qwen') && input.response_format) throw new Error('response_format not supported');
    return { response: '<think></think>{"verdict":"ok","praise":[],"dealbreakers":[],"pacing":5,"tone":5,"flags":[],"divisive":false}' };
  } } };
  const texts = [1, 2, 3].map((n) => ({ src: 'TMDB review', text: `review ${n}`, likes: 0 }));
  const r = await summarize(env, config({}), { type: 'movie', title: 'X', genres: [], overview: '' }, texts, { critic: null, audience: null });
  assert.deepEqual(seen.map((x) => [x.model.split('/').pop(), x.json]), [
    ['gemma-4-26b-a4b-it', true], ['qwen3-30b-a3b-fp8', true], ['qwen3-30b-a3b-fp8', false],
  ]);
  assert.deepEqual(seen[0].kwargs, { enable_thinking: false });
  assert.equal(seen[1].last, '/no_think');
  assert.equal(r.model, '@cf/qwen/qwen3-30b-a3b-fp8');
  assert.match(r.notes[0], /gemma-4-26b-a4b-it \(json mode\): no JSON .*finish length/);
  assert.equal(r.ai.pacing, 44);
  const llama = config({ AI_MODELS: '@cf/meta/llama-3.3-70b-instruct-fp8-fast' });
  seen.length = 0;
  await summarize(env, llama, { type: 'movie', title: 'X', genres: [], overview: '' }, texts, { critic: null, audience: null });
  assert.equal(seen[0].kwargs, undefined, 'non-thinking models get no extra settings');
});
