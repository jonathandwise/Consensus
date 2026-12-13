import { cleanText, getJson } from './util.js';

// ---------- MDBList: critic and audience scores (RT, Metacritic, IMDb, Letterboxd, Trakt, ...) ----------

export async function fetchMdblist(run, env, type, tmdbId) {
  const key = (env.MDBLIST_KEY || '').trim();
  if (!key) return { ratings: [], note: 'MDBLIST_KEY not set' };
  const m = type === 'tv' ? 'show' : 'movie';
  let r = await getJson(run, `https://api.mdblist.com/tmdb/${m}/${tmdbId}?apikey=${encodeURIComponent(key)}`);
  if (!(r.ok && r.data && Array.isArray(r.data.ratings)) && run.sub.left > 0) {
    // Older endpoint, kept as a fallback in case the newer one changes.
    r = await getJson(run, `https://mdblist.com/api/?apikey=${encodeURIComponent(key)}&tm=${tmdbId}&m=${m}`);
  }
  if (!r.ok || !r.data) return { ratings: [], note: `MDBList HTTP ${r.status}` };
  return { ratings: parseMdblistRatings(r.data), note: null };
}

export function parseMdblistRatings(data) {
  const list = Array.isArray(data?.ratings) ? data.ratings : [];
  return list
    .map((x) => ({
      source: String(x.source || '').toLowerCase().replace(/\s+/g, ''),
      value: x.value ?? null,
      score: x.score ?? null,
      votes: x.votes ?? null,
    }))
    .filter((x) => x.source);
}

// ---------- Trakt: community comments (text for the AI) ----------

export async function fetchTraktComments(run, env, type, imdbId, season) {
  const id = (env.TRAKT_CLIENT_ID || '').trim();
  if (!id || !imdbId) return [];
  const path = type === 'movie'
    ? `/movies/${imdbId}/comments/likes`
    : season
      ? `/shows/${imdbId}/seasons/${season}/comments/likes`
      : `/shows/${imdbId}/comments/likes`;
  const r = await getJson(run, `https://api.trakt.tv${path}?limit=25`, {
    'Content-Type': 'application/json',
    'trakt-api-version': '2',
    'trakt-api-key': id,
    'User-Agent': 'Consensus/1.0 (personal discovery app)',
  });
  if (!r.ok || !Array.isArray(r.data)) return [];
  return r.data
    .filter((c) => !c.spoiler && c.comment)
    .map((c) => ({
      src: 'Trakt comment',
      text: cleanText(c.comment),
      rating: Number.isFinite(c.user_stats?.rating) ? c.user_stats.rating : (Number.isFinite(c.user_rating) ? c.user_rating : null),
      likes: c.likes || 0,
      date: (c.created_at || '').slice(0, 10),
    }))
    .filter((c) => c.text.length >= 25);
}

// ---------- TMDB reviews (already in the details response) ----------

export function tmdbReviews(details, sinceDate) {
  return (details.reviews?.results || [])
    .map((r) => ({
      src: 'TMDB review',
      text: cleanText(r.content),
      rating: Number.isFinite(r.author_details?.rating) ? r.author_details.rating : null,
      likes: 0,
      date: (r.created_at || '').slice(0, 10),
    }))
    .filter((r) => r.text.length >= 40 && (!sinceDate || r.date >= sinceDate))
    .sort((a, b) => (a.date < b.date ? 1 : -1));
}
