import { FEED_KEY, debugTitle, runPipeline, statusOf } from './pipeline.js';

const JSON_HEADERS = {
  'content-type': 'application/json; charset=utf-8',
  'access-control-allow-origin': '*',
};

function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data, null, 2), { status, headers: { ...JSON_HEADERS, ...extra } });
}

function isAdmin(req, url, env) {
  const token = (env.ADMIN_TOKEN || '').trim();
  if (!token) return false;
  const given = url.searchParams.get('token') || (req.headers.get('authorization') || '').replace(/^Bearer\s+/i, '');
  return given === token;
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const path = url.pathname.replace(/\/+$/, '') || '/';

    if (path === '/feed') {
      const body = await env.KV.get(FEED_KEY);
      if (!body) {
        return json({ v: 1, generatedAt: null, count: 0, items: [], note: 'Warming up: the first titles appear within about 20 minutes of deploying.' });
      }
      return new Response(body, { headers: { ...JSON_HEADERS, 'cache-control': 'public, max-age=600' } });
    }

    if (path === '/' || path === '/status') {
      return json({ app: 'Consensus feed worker', ...(await statusOf(env)) });
    }

    if (path.startsWith('/admin/')) {
      if (!isAdmin(req, url, env)) return json({ error: 'Add ?token=<ADMIN_TOKEN> to use admin routes.' }, 401);
      try {
        if (path === '/admin/run') {
          return json(await runPipeline(env, Date.now(), { discover: url.searchParams.get('discover') === '1' }));
        }
        if (path === '/admin/debug') {
          const type = url.searchParams.get('type') === 'tv' ? 'tv' : 'movie';
          const id = url.searchParams.get('id');
          if (!id) return json({ error: 'Pass ?type=movie|tv&id=<TMDB id>' }, 400);
          return json(await debugTitle(env, type, id, url.searchParams.get('ai') === '1'));
        }
      } catch (e) {
        return json({ error: String(e?.message || e) }, 500);
      }
      return json({ error: 'Unknown admin route' }, 404);
    }

    return json({ error: 'Not found. Try /feed or /status.' }, 404);
  },

  async scheduled(event, env) {
    const s = await runPipeline(env, Date.now());
    console.log(JSON.stringify({ run: 'scheduled', ...s }));
  },
};
