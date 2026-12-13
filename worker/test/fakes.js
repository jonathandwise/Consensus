// Test doubles for KV, Workers AI and the outside APIs.

export class FakeKV {
  constructor({ bulk = true } = {}) {
    this.map = new Map();
    this.bulk = bulk;
    this.reads = 0;
    this.writes = 0;
    this.deletes = 0;
  }
  async get(key) {
    if (Array.isArray(key)) {
      if (!this.bulk) return null; // like an old runtime: falls back to single reads
      this.reads += key.length;
      return new Map(key.map((k) => [k, this.map.get(k) ?? null]));
    }
    this.reads++;
    return this.map.get(key) ?? null;
  }
  async put(key, value) {
    this.writes++;
    this.map.set(key, value);
  }
  async delete(key) {
    this.deletes++;
    this.map.delete(key);
  }
}

export class FakeAI {
  constructor(mode = 'object') {
    this.mode = mode;
    this.calls = [];
  }
  async run(model, input) {
    this.calls.push({ model, input });
    if (this.mode === 'fail') throw new Error('4006: you have used up your daily free allocation');
    const body = {
      verdict: 'A tense, well-acted thriller that rewards patience.',
      praise: ['Lead performance', 'tense set pieces', 'score'],
      dealbreakers: ['slow first hour'],
      pacing: 140,
      tone: 22,
      flags: ['slow_start', 'not_a_flag'],
      divisive: false,
    };
    const usage = { prompt_tokens: 2000, completion_tokens: 200 };
    if (this.mode === 'object') return { response: body, usage };
    if (this.mode === 'fenced') return { response: `Sure!\n\`\`\`json\n${JSON.stringify(body)}\n\`\`\``, usage };
    if (this.mode === 'openai') return { choices: [{ message: { content: JSON.stringify(body) } }], usage };
    return { response: 'no json here', usage };
  }
}

const TODAY = '2026-12-12';
export const NOW = Date.parse(`${TODAY}T18:00:00Z`);

function movieDetails(id) {
  return {
    id,
    title: `Movie ${id}`,
    release_date: '2026-10-10',
    runtime: 112,
    status: 'Released',
    original_language: id === 103 ? 'ko' : 'en',
    genres: [{ id: 53, name: 'Thriller' }, { id: 18, name: 'Drama' }],
    overview: 'A **detective** returns home. <b>Things</b> go wrong. https://example.com',
    poster_path: `/p${id}.jpg`,
    backdrop_path: `/b${id}.jpg`,
    vote_average: 7.4,
    vote_count: 310,
    external_ids: { imdb_id: `tt${id}` },
    release_dates: {
      results: [{
        iso_3166_1: 'US',
        release_dates: [
          { type: 3, release_date: '2026-10-10T00:00:00.000Z', certification: 'R' },
          { type: 4, release_date: '2026-11-25T00:00:00.000Z', certification: '' },
        ],
      }],
    },
    reviews: {
      results: [
        { content: 'Gripping from start to finish, the lead performance is superb and the score is haunting.', created_at: '2026-10-20T00:00:00Z', author_details: { rating: 8 } },
        { content: 'The first hour drags badly, but the tense set pieces in the second half pay off big time.', created_at: '2026-10-22T00:00:00Z', author_details: { rating: 7 } },
      ],
    },
    'watch/providers': {
      results: {
        US: {
          link: `https://www.themoviedb.org/movie/${id}/watch?locale=US`,
          flatrate: [{ provider_id: 8, provider_name: 'Netflix', logo_path: '/n.jpg' }],
          rent: [{ provider_id: 2, provider_name: 'Apple TV', logo_path: '/a.jpg' }],
        },
      },
    },
  };
}

function tvDetails(id) {
  const returning = id >= 250;
  return {
    id,
    name: `Show ${id}`,
    first_air_date: returning ? '2019-03-01' : '2026-11-01',
    status: id === 202 ? 'Canceled' : 'Returning Series',
    original_language: 'en',
    genres: [{ id: 10765, name: 'Sci-Fi & Fantasy' }, { id: 10759, name: 'Action & Adventure' }],
    overview: 'Crew of a ship.',
    poster_path: `/p${id}.jpg`,
    episode_run_time: [48],
    vote_average: 8.1,
    vote_count: 90,
    external_ids: { imdb_id: `tt${id}` },
    content_ratings: { results: [{ iso_3166_1: 'US', rating: 'TV-MA' }] },
    seasons: returning
      ? [
        { season_number: 0, air_date: '2019-01-01', episode_count: 2 },
        { season_number: 1, air_date: '2019-03-01', episode_count: 8 },
        // 251 has a fresh season in the window; 252's latest season is old (should be skipped)
        { season_number: 2, air_date: id === 251 ? '2026-11-20' : '2024-02-01', episode_count: 10 },
      ]
      : [{ season_number: 1, air_date: '2026-11-01', episode_count: 8 }],
    reviews: { results: [] },
    'watch/providers': { results: {} },
  };
}

export function makeFetch({ failMdblist = false } = {}) {
  const log = [];
  const fn = async (url) => {
    const u = String(url);
    log.push(u);
    const ok = (data) => new Response(JSON.stringify(data), { status: 200, headers: { 'content-type': 'application/json' } });
    if (u.includes('api.themoviedb.org/3/discover/movie')) {
      const page = Number(new URL(u).searchParams.get('page'));
      if (page > 1) return ok({ results: [] });
      return ok({ results: [101, 102, 103].map((id, i) => ({ id, title: `Movie ${id}`, release_date: '2026-10-10', popularity: 100 - i })) });
    }
    if (u.includes('api.themoviedb.org/3/discover/tv')) {
      const p = new URL(u).searchParams;
      if (Number(p.get('page')) > 1) return ok({ results: [] });
      if (p.get('air_date.gte')) return ok({ results: [251, 252].map((id) => ({ id, name: `Show ${id}`, first_air_date: '2019-03-01', popularity: 50 })) });
      return ok({ results: [201, 202].map((id) => ({ id, name: `Show ${id}`, first_air_date: '2026-11-01', popularity: 60 })) });
    }
    const m = u.match(/api\.themoviedb\.org\/3\/(movie|tv)\/(\d+)\?/);
    if (m) return ok(m[1] === 'movie' ? movieDetails(Number(m[2])) : tvDetails(Number(m[2])));
    if (u.includes('api.mdblist.com')) {
      if (failMdblist) return new Response('nope', { status: 500 });
      return ok({
        ratings: [
          { source: 'imdb', value: 7.6, score: 76, votes: 15000 },
          { source: 'metacritic', value: 71, score: 71, votes: 40 },
          { source: 'tomatoes', value: 88, score: 88, votes: 150 },
          { source: 'letterboxd', value: 3.6, score: 72, votes: 9000 },
          { source: 'popcorn', value: 80, score: 80, votes: null },
          { source: 'trakt', value: 75, score: 75, votes: 800 },
        ],
      });
    }
    if (u.includes('mdblist.com/api/')) return new Response('nope', { status: 500 });
    if (u.includes('api.trakt.tv')) {
      return ok([
        { comment: 'Loved the lead performance and the music, a slow start though.', spoiler: false, likes: 5, user_stats: { rating: 8 }, created_at: '2026-10-21T00:00:00Z' },
        { comment: 'The twist where the brother dies at the end ruined it for me honestly.', spoiler: true, likes: 9 },
        { comment: 'Set pieces are incredibly tense, the cinematography is gorgeous too.', spoiler: false, likes: 2, user_stats: { rating: 9 }, created_at: '2026-10-25T00:00:00Z' },
      ]);
    }
    return new Response('unexpected', { status: 404 });
  };
  fn.log = log;
  return fn;
}

export function makeEnv(overrides = {}) {
  return {
    KV: new FakeKV(),
    AI: new FakeAI(),
    TMDB_TOKEN: 'eyJfake',
    MDBLIST_KEY: 'k',
    TRAKT_CLIENT_ID: 'c',
    ADMIN_TOKEN: 'secret',
    BATCH_SIZE: '10',
    ...overrides,
  };
}
