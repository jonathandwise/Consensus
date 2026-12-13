// Regenerates the app's demo feed and the Worker-output fixture used by the Android unit tests.
// Run from worker/: node scripts/make-fixtures.mjs
import { writeFileSync } from 'node:fs';
import * as f from '../test/fakes.js';
const { runPipeline } = await import('../src/pipeline.js');
globalThis.fetch = f.makeFetch();
const env = f.makeEnv();
await runPipeline(env, f.NOW);
const feed = await env.KV.get('feed');
writeFileSync(new URL('../../android/app/src/test/resources/worker_feed.json', import.meta.url), feed);

// Clearly fictional sample titles for the in-app demo (no real titles, no posters).
const today = new Date();
const d = (days) => new Date(today.getTime() - days * 86400000).toISOString().slice(0, 10);
const src = (s, label, kind, score, display, votes) => ({ s, label, kind, score, display, votes });
const ids = { Streamly: 9001, FlixHub: 9002 };
const prov = (names) => ({ stream: names.map((n) => ({ id: ids[n], name: n, logo: null })), rent: [], buy: [], link: null });
const item = (o) => ({
  key: `${o.type}:${o.id}`, type: o.type, tmdbId: o.id, imdbId: null, title: o.title, year: today.getFullYear(), date: d(o.ago),
  released: o.type === 'movie' ? { theatrical: d(o.ago + 30), digital: d(o.ago) } : null,
  season: o.season ?? null, seasonLabel: o.season ? `Season ${o.season}` : null, episodes: o.type === 'tv' ? 8 : null,
  poster: null, backdrop: null, overview: o.overview, genres: o.genres, runtime: o.type === 'movie' ? 118 : 50, cert: o.cert, status: o.type === 'movie' ? 'Released' : 'Returning Series', lang: o.lang || 'en', pop: o.pop,
  scores: { critic: o.critic, audience: o.audience, confidence: o.conf, split: o.critic != null && o.audience != null && Math.abs(o.critic - o.audience) >= 20, scope: o.season ? 'series' : 'title', sources: o.sources },
  ai: o.ai, flags: o.flags, providers: prov(o.providers), tmdbUrl: null, updated: today.toISOString(),
});
const ai = (verdict, praise, dealbreakers, pacing, tone, flags = [], basedOn = 18) => ({ verdict, praise, dealbreakers, pacing, tone, flags, divisive: false, lowData: false, model: 'sample', basedOn, at: d(1) });
const items = [
  item({ type: 'movie', id: 1, title: 'Sample: The Lantern Keeper', ago: 12, pop: 90, critic: 91, audience: 84, conf: 0.9, cert: 'PG-13', genres: ['Drama', 'Mystery'],
    overview: 'Made-up title for the demo. A lighthouse keeper finds letters that should not exist.',
    sources: [src('tomatoes', 'Rotten Tomatoes', 'critic', 94, '94%', 180), src('metacritic', 'Metacritic', 'critic', 86, '86', 42), src('imdb', 'IMDb', 'audience', 81, '8.1', 52000), src('letterboxd', 'Letterboxd', 'audience', 80, '4.0/5', 31000)],
    ai: ai('A quietly gripping mystery anchored by a superb lead; patient viewers are rewarded.', ['lead performance', 'atmosphere', 'score'], ['slow first act'], 28, 35, ['slow_start']), flags: ['slow_start'], providers: ['Streamly'] }),
  item({ type: 'movie', id: 2, title: 'Sample: Turbo Tuesday', ago: 20, pop: 120, critic: 58, audience: 79, conf: 0.8, cert: 'PG-13', genres: ['Action', 'Comedy'],
    overview: 'Made-up title for the demo. A courier has one day to deliver a very loud package.',
    sources: [src('tomatoes', 'Rotten Tomatoes', 'critic', 55, '55%', 140), src('imdb', 'IMDb', 'audience', 74, '7.4', 88000), src('popcorn', 'RT Popcornmeter', 'audience', 88, '88%', null)],
    ai: ai('Critics found it thin, but audiences love the chase sequences and goofy energy.', ['car chases', 'comic timing'], ['paper-thin plot', 'overlong finale'], 92, 82, ['too_long']), flags: ['too_long', 'split'], providers: ['Streamly', 'FlixHub'] }),
  item({ type: 'tv', id: 3, title: 'Sample: Northern Line', ago: 8, pop: 75, season: 2, critic: 88, audience: 86, conf: 0.75, cert: 'TV-MA', genres: ['Crime', 'Drama'],
    overview: 'Made-up title for the demo. Detectives work cases along a frozen rail line.',
    sources: [src('tomatoes', 'Rotten Tomatoes', 'critic', 90, '90%', 40), src('imdb', 'IMDb', 'audience', 85, '8.5', 12000), src('trakt', 'Trakt', 'audience', 84, '84%', 900)],
    ai: ai('A stronger second season with tighter cases and a gut-punch midseason turn.', ['tight plotting', 'ensemble cast'], ['bleak tone'], 55, 12, ['bleak', 'violence']), flags: ['bleak', 'violence'], providers: ['FlixHub'] }),
  item({ type: 'tv', id: 4, title: 'Sample: Small Kitchen, Big Dreams', ago: 25, pop: 40, critic: 79, audience: 82, conf: 0.5, cert: 'TV-PG', genres: ['Comedy'],
    overview: 'Made-up title for the demo. Three roommates open a restaurant in a studio apartment.',
    sources: [src('tomatoes', 'Rotten Tomatoes', 'critic', 80, '80%', 15), src('imdb', 'IMDb', 'audience', 78, '7.8', 2100)],
    ai: ai('Warm, funny comfort viewing; the jokes land more often than not.', ['cozy vibe', 'chemistry'], ['predictable arcs'], 62, 90), flags: [], providers: ['Streamly'] }),
  item({ type: 'movie', id: 5, title: 'Sample: Echo Chamber', ago: 40, pop: 60, critic: 72, audience: 48, conf: 0.7, cert: 'R', genres: ['Horror', 'Thriller'],
    overview: 'Made-up title for the demo. A podcast crew records something in an abandoned studio.',
    sources: [src('tomatoes', 'Rotten Tomatoes', 'critic', 74, '74%', 90), src('imdb', 'IMDb', 'audience', 52, '5.2', 30000), src('letterboxd', 'Letterboxd', 'audience', 54, '2.7/5', 20000)],
    ai: ai('Effective sound design and scares, undercut by a muddled final act.', ['sound design', 'creepy first half'], ['confusing ending', 'cheap jump scares'], 70, 8, ['jump_scares', 'weak_ending', 'gore']), flags: ['jump_scares', 'weak_ending', 'gore', 'split'], providers: [] }),
  item({ type: 'movie', id: 6, title: 'Sample: Paper Moons', ago: 70, pop: 30, critic: 85, audience: 80, conf: 0.6, cert: 'PG', genres: ['Animation', 'Family'], lang: 'ja',
    overview: 'Made-up title for the demo. A girl builds a moon out of origami to bring her grandfather home.',
    sources: [src('tomatoes', 'Rotten Tomatoes', 'critic', 88, '88%', 35), src('letterboxd', 'Letterboxd', 'audience', 82, '4.1/5', 9000)],
    ai: ai('Gorgeous hand-drawn animation and a tender story for all ages.', ['animation', 'emotional story'], [], 30, 70), flags: ['subtitles'], providers: ['FlixHub'] }),
  item({ type: 'tv', id: 7, title: 'Sample: Launch Window', ago: 3, pop: 55, critic: null, audience: 70, conf: 0.15, cert: 'TV-14', genres: ['Science Fiction', 'Drama'],
    overview: 'Made-up title for the demo. A space agency intern accidentally becomes mission control.',
    sources: [src('imdb', 'IMDb', 'audience', 70, '7.0', 300)],
    ai: { verdict: '', praise: [], dealbreakers: [], pacing: 60, tone: 55, flags: [], divisive: false, lowData: true, model: 'sample', basedOn: 1, at: d(1) }, flags: [], providers: ['Streamly'] }),
];
writeFileSync(new URL('../../android/app/src/main/assets/sample_feed.json', import.meta.url), JSON.stringify({ v: 1, generatedAt: today.toISOString(), region: 'US', windowDays: 90, count: items.length, items }, null, 1));
console.log('ok', feed.length);
