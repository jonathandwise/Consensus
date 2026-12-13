// Used by GitHub Actions before `wrangler deploy`:
//  1. finds or creates the "consensus-feed" KV namespace and writes its id into wrangler.toml
//  2. looks up the account's workers.dev subdomain and outputs the Worker URL
//  3. writes secrets.json for `wrangler secret bulk` (only the secrets that are set)
import { appendFileSync, readFileSync, writeFileSync } from 'node:fs';

const token = process.env.CLOUDFLARE_API_TOKEN;
const account = process.env.CLOUDFLARE_ACCOUNT_ID;
if (!token || !account) {
  console.error('CLOUDFLARE_API_TOKEN and CLOUDFLARE_ACCOUNT_ID are required.');
  process.exit(1);
}
const API = `https://api.cloudflare.com/client/v4/accounts/${account}`;
const NAMESPACE = 'consensus-feed';
const WORKER = 'consensus';

async function cf(path, init = {}) {
  const res = await fetch(`${API}${path}`, {
    ...init,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', ...(init.headers || {}) },
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok || body.success === false) {
    const msg = (body.errors || []).map((e) => `${e.code}: ${e.message}`).join('; ') || `HTTP ${res.status}`;
    throw new Error(`Cloudflare API ${path} failed: ${msg}`);
  }
  return body;
}

async function findNamespace() {
  for (let page = 1; page <= 20; page++) {
    const body = await cf(`/storage/kv/namespaces?per_page=100&page=${page}`);
    const hit = body.result.find((n) => n.title === NAMESPACE);
    if (hit) return hit.id;
    if (!body.result_info || page >= body.result_info.total_pages) break;
  }
  return null;
}

let id = await findNamespace();
if (!id) {
  const body = await cf('/storage/kv/namespaces', { method: 'POST', body: JSON.stringify({ title: NAMESPACE }) });
  id = body.result.id;
  console.log(`Created KV namespace ${NAMESPACE}`);
} else {
  console.log(`Using KV namespace ${NAMESPACE}`);
}
const toml = readFileSync('wrangler.toml', 'utf8').replace('__KV_NAMESPACE_ID__', id);
writeFileSync('wrangler.toml', toml);

const sub = await cf('/workers/subdomain');
const url = sub.result?.subdomain ? `https://${WORKER}.${sub.result.subdomain}.workers.dev` : '';
if (!url) console.warn('No workers.dev subdomain found. Open Workers & Pages in the Cloudflare dashboard once to create one.');
else console.log(`Worker URL: ${url}`);
if (process.env.GITHUB_OUTPUT) appendFileSync(process.env.GITHUB_OUTPUT, `url=${url}\n`);

const secrets = {};
for (const name of ['TMDB_TOKEN', 'MDBLIST_KEY', 'TRAKT_CLIENT_ID', 'ADMIN_TOKEN']) {
  if (process.env[name]) secrets[name] = process.env[name];
}
writeFileSync('secrets.json', JSON.stringify(secrets));
console.log(`Secrets to upload: ${Object.keys(secrets).join(', ') || 'none'}`);
