// Small helpers shared by the Worker modules.

export const DAY = 86_400_000;

export function isoDay(ms) {
  return new Date(ms).toISOString().slice(0, 10);
}

export function dayMs(iso) {
  return Date.parse(`${iso}T00:00:00Z`);
}

export function clamp(x, lo, hi) {
  return Math.min(hi, Math.max(lo, x));
}

// Strips markdown, HTML and links from review text so the model sees plain prose.
export function cleanText(s) {
  return String(s || '')
    .replace(/<[^>]+>/g, ' ')
    .replace(/!?\[([^\]]*)\]\([^)]*\)/g, '$1')
    .replace(/https?:\/\/\S+/g, ' ')
    .replace(/[*_~`>#|]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export function truncate(s, n) {
  if (s.length <= n) return s;
  const cut = s.slice(0, n);
  const i = cut.lastIndexOf(' ');
  return `${i > n * 0.6 ? cut.slice(0, i) : cut}…`;
}

// Counts external fetches so one run never passes the free plan's 50-subrequest cap.
export class Budget {
  constructor(limit) {
    this.limit = limit;
    this.used = 0;
  }
  take(n = 1) {
    if (this.used + n > this.limit) return false;
    this.used += n;
    return true;
  }
  get left() {
    return this.limit - this.used;
  }
}

export class OutOfSubrequests extends Error {}

export async function getJson(run, url, headers = {}) {
  if (!run.sub.take(1)) throw new OutOfSubrequests('subrequest budget used up for this run');
  let res;
  try {
    res = await fetch(url, { headers, signal: AbortSignal.timeout(15_000) });
  } catch (e) {
    return { ok: false, status: 0, data: null, error: String((e && e.message) || e) };
  }
  const text = await res.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = null;
  }
  return { ok: res.ok, status: res.status, data };
}

// Runs async jobs a few at a time (Workers allow 6 open connections per invocation).
export async function inChunks(items, size, fn) {
  const out = [];
  for (let i = 0; i < items.length; i += size) {
    out.push(...(await Promise.all(items.slice(i, i + size).map(fn))));
  }
  return out;
}
