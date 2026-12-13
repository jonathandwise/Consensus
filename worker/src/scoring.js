import { clamp } from './util.js';

// Each source is normalized to 0-100, then pulled toward a neutral prior when it has few votes,
// so a 100% from 4 critics doesn't outrank an 88% from 200. k = votes needed for half trust.
export const SOURCES = {
  tomatoes: { label: 'Rotten Tomatoes', kind: 'critic', weight: 1.0, k: 12 },
  metacritic: { label: 'Metacritic', kind: 'critic', weight: 1.0, k: 6 },
  rogerebert: { label: 'RogerEbert.com', kind: 'critic', weight: 0.4, k: 1 },
  imdb: { label: 'IMDb', kind: 'audience', weight: 1.0, k: 400 },
  letterboxd: { label: 'Letterboxd', kind: 'audience', weight: 1.0, k: 300 },
  popcorn: { label: 'RT Popcornmeter', kind: 'audience', weight: 0.7, k: 100 },
  trakt: { label: 'Trakt', kind: 'audience', weight: 0.7, k: 60 },
  metacriticuser: { label: 'Metacritic users', kind: 'audience', weight: 0.5, k: 25 },
  tmdb: { label: 'TMDB', kind: 'audience', weight: 0.5, k: 60 },
};

const ALIASES = {
  tomatoesaudience: 'popcorn',
  rottentomatoes: 'tomatoes',
  rtaudience: 'popcorn',
  'metacritic_user': 'metacriticuser',
};

const PRIOR = 62;

function toHundred(src, value, score) {
  const s = Number(score);
  if (score !== null && Number.isFinite(s) && s > 0 && s <= 100) return s;
  const v = Number(value);
  if (value === null || !Number.isFinite(v) || v <= 0) return null;
  if (src === 'letterboxd') return v <= 5 ? v * 20 : v;
  if (src === 'rogerebert') return v <= 4 ? v * 25 : v;
  if (['imdb', 'tmdb', 'metacriticuser', 'trakt'].includes(src)) return v <= 10 ? v * 10 : v;
  return v <= 100 ? v : null;
}

function display(src, value, s100) {
  const v = Number(value);
  const has = value !== null && Number.isFinite(v) && v > 0;
  switch (src) {
    case 'tomatoes':
    case 'popcorn':
    case 'trakt':
      return `${Math.round(has && v <= 100 ? v : s100)}%`;
    case 'metacritic':
      return `${Math.round(has ? v : s100)}`;
    case 'letterboxd':
      return `${(has && v <= 5 ? v : s100 / 20).toFixed(1)}/5`;
    case 'rogerebert':
      return `${has && v <= 4 ? v : (s100 / 25).toFixed(1)}/4`;
    default:
      return (has && v <= 10 ? v : s100 / 10).toFixed(1);
  }
}

/**
 * ratings: [{source, value, score, votes}] from MDBList.
 * tmdbVote: {avg, count} from TMDB details, used when MDBList has no TMDB entry.
 * Returns {critic, audience, confidence, split, sources:[...]}; critic/audience are 0-100 or null.
 */
export function computeScores(ratings, tmdbVote) {
  const rows = [];
  for (const r of ratings || []) {
    const src = ALIASES[r.source] || r.source;
    const def = SOURCES[src];
    if (!def || rows.some((x) => x.s === src)) continue;
    const s100 = toHundred(src, r.value, r.score);
    if (s100 === null) continue;
    const votes = Number.isFinite(Number(r.votes)) && Number(r.votes) > 0 ? Number(r.votes) : null;
    rows.push({ s: src, label: def.label, kind: def.kind, score: Math.round(s100), display: display(src, r.value, s100), votes });
  }
  if (!rows.some((x) => x.s === 'tmdb') && tmdbVote && tmdbVote.count > 0 && tmdbVote.avg > 0) {
    const s100 = tmdbVote.avg * 10;
    rows.push({ s: 'tmdb', label: 'TMDB', kind: 'audience', score: Math.round(s100), display: tmdbVote.avg.toFixed(1), votes: tmdbVote.count });
  }

  const blend = (kind) => {
    let num = 0;
    let den = 0;
    for (const r of rows.filter((x) => x.kind === kind)) {
      const def = SOURCES[r.s];
      const v = r.votes ?? def.k; // unknown vote count: trust it halfway
      const shrunk = (v * r.score + def.k * PRIOR) / (v + def.k);
      num += def.weight * shrunk;
      den += def.weight;
    }
    return den > 0 ? Math.round(num / den) : null;
  };

  const critic = blend('critic');
  const audience = blend('audience');
  const audVotes = rows.filter((x) => x.kind === 'audience' && x.s !== 'popcorn').reduce((a, x) => a + (x.votes || 0), 0);
  const critCount = Math.max(0, ...rows.filter((x) => x.kind === 'critic').map((x) => x.votes || 0));
  const a = clamp(Math.log10(1 + audVotes) / 4, 0, 1);
  const b = clamp(critCount / 40, 0, 1);
  const confidence = critic !== null ? 0.5 * a + 0.5 * b : 0.8 * a;

  rows.sort((x, y) => (x.kind === y.kind ? SOURCES[y.s].weight - SOURCES[x.s].weight : x.kind === 'critic' ? -1 : 1));
  return {
    critic,
    audience,
    confidence: Math.round(confidence * 100) / 100,
    split: critic !== null && audience !== null && Math.abs(critic - audience) >= 20,
    sources: rows,
  };
}
