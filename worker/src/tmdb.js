import { DAY, getJson, inChunks, isoDay } from './util.js';

const BASE = 'https://api.themoviedb.org/3';

// News, Reality, Soap and Talk shows rarely have reviews worth distilling.
const TV_EXCLUDE = '10763|10764|10766|10767';

export function tmdbGet(run, env, path, params = {}) {
  const token = (env.TMDB_TOKEN || '').trim();
  const qs = new URLSearchParams(params);
  const headers = { accept: 'application/json' };
  // Accepts either the long "API Read Access Token" (a JWT) or the short v3 API key.
  if (token.startsWith('eyJ')) headers.Authorization = `Bearer ${token}`;
  else if (token) qs.set('api_key', token);
  return getJson(run, `${BASE}${path}?${qs}`, headers);
}

// Finds candidate titles released within the window. Returns [{key,type,id,title,date,pop,src}].
export async function discoverAll(run, env, c, nowMs) {
  const today = isoDay(nowMs);
  const from = isoDay(nowMs - c.windowDays * DAY);
  const beforeWindow = isoDay(nowMs - (c.windowDays + 1) * DAY);
  const jobs = [];
  for (let p = 1; p <= c.moviePages; p++) {
    jobs.push(['movie', 'movie', {
      region: c.region,
      'release_date.gte': from,
      'release_date.lte': today,
      with_release_type: '2|3|4|5|6',
      'with_runtime.gte': '40',
      include_adult: 'false',
      sort_by: 'popularity.desc',
      page: String(p),
    }]);
  }
  for (let p = 1; p <= c.tvNewPages; p++) {
    jobs.push(['tv', 'tv_new', {
      'first_air_date.gte': from,
      'first_air_date.lte': today,
      without_genres: TV_EXCLUDE,
      include_adult: 'false',
      sort_by: 'popularity.desc',
      page: String(p),
    }]);
  }
  for (let p = 1; p <= c.tvReturningPages; p++) {
    jobs.push(['tv', 'tv_ret', {
      'air_date.gte': from,
      'air_date.lte': today,
      'first_air_date.lte': beforeWindow,
      without_genres: TV_EXCLUDE,
      include_adult: 'false',
      sort_by: 'popularity.desc',
      page: String(p),
    }]);
  }

  const pages = await inChunks(jobs, 6, async ([type, src, params]) => {
    const r = await tmdbGet(run, env, `/discover/${type}`, params);
    if (!r.ok || !r.data || !Array.isArray(r.data.results)) {
      throw new Error(`TMDB discover ${src} failed (HTTP ${r.status}${r.error ? `, ${r.error}` : ''})`);
    }
    return r.data.results.map((x) => ({
      key: `${type}:${x.id}`,
      type,
      id: x.id,
      title: x.title || x.name || '',
      // Returning shows: the real date (latest season premiere) is found when the title is processed.
      date: src === 'tv_ret' ? today : x.release_date || x.first_air_date || null,
      pop: Math.round((x.popularity || 0) * 10) / 10,
      src,
    }));
  });

  const seen = new Map();
  for (const item of pages.flat()) {
    const prev = seen.get(item.key);
    if (!prev || item.pop > prev.pop) seen.set(item.key, item);
  }
  return [...seen.values()];
}

export function tmdbDetails(run, env, type, id) {
  const append = type === 'movie'
    ? 'external_ids,reviews,watch/providers,release_dates'
    : 'external_ids,reviews,watch/providers,content_ratings';
  return tmdbGet(run, env, `/${type}/${id}`, { append_to_response: append, language: 'en-US' });
}

// TV genres on TMDB are bundled ("Sci-Fi & Fantasy"); split them so movies and shows share one list.
const GENRE_SPLIT = {
  'Action & Adventure': ['Action', 'Adventure'],
  'Sci-Fi & Fantasy': ['Science Fiction', 'Fantasy'],
  'War & Politics': ['War'],
  Kids: ['Family'],
};

export function normalizeGenres(genres) {
  const out = [];
  for (const g of genres || []) {
    for (const name of GENRE_SPLIT[g.name] || [g.name]) {
      if (name && !out.includes(name)) out.push(name);
    }
  }
  return out;
}

// US release info for a movie: latest release on or before today (types 2-6), plus labelled dates.
export function movieReleaseInfo(details, region, today) {
  const country = (details.release_dates?.results || []).find((r) => r.iso_3166_1 === region);
  const dates = (country?.release_dates || [])
    .map((r) => ({ type: r.type, date: (r.release_date || '').slice(0, 10), cert: r.certification || '' }))
    .filter((r) => r.date);
  const pick = (types) => dates.filter((d) => types.includes(d.type)).map((d) => d.date).sort()[0] || null;
  const theatrical = pick([2, 3]);
  const digital = pick([4]);
  const released = dates.filter((d) => d.type >= 2 && d.date <= today).map((d) => d.date).sort();
  const cert = dates.map((d) => d.cert).find((x) => x) || '';
  return {
    date: released[released.length - 1] || details.release_date || null,
    theatrical,
    digital,
    cert,
  };
}

export function tvRating(details, region) {
  const r = (details.content_ratings?.results || []).find((x) => x.iso_3166_1 === region);
  return r?.rating || '';
}

// Latest season that has started airing (season 0 is "Specials").
export function latestSeason(details, today) {
  const seasons = (details.seasons || [])
    .filter((s) => s.season_number > 0 && s.air_date && s.air_date <= today)
    .sort((a, b) => a.season_number - b.season_number);
  return seasons[seasons.length - 1] || null;
}

export function providersFor(details, region) {
  const r = details['watch/providers']?.results?.[region];
  if (!r) return null;
  const map = (list) => {
    const out = [];
    for (const p of list || []) {
      if (out.length >= 8 || out.some((x) => x.id === p.provider_id)) continue;
      out.push({ id: p.provider_id, name: p.provider_name, logo: p.logo_path || null });
    }
    return out;
  };
  return {
    stream: map([...(r.flatrate || []), ...(r.free || []), ...(r.ads || [])]),
    rent: map(r.rent),
    buy: map(r.buy),
    link: r.link || null,
  };
}
