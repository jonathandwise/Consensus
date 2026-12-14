// All tunables come from [vars] in wrangler.toml, with safe defaults here.

function num(v, d) {
  const x = Number(v);
  return Number.isFinite(x) && x > 0 ? x : d;
}

const DEFAULT_MODELS = '@cf/google/gemma-4-26b-a4b-it,@cf/qwen/qwen3-30b-a3b-fp8,@cf/meta/llama-3.3-70b-instruct-fp8-fast';

export function config(env) {
  return {
    region: (env.REGION || 'US').toUpperCase(),
    windowDays: num(env.WINDOW_DAYS, 90),
    batchSize: num(env.BATCH_SIZE, 2),
    // Tried in order until one returns usable JSON.
    models: (env.AI_MODELS || [env.AI_MODEL, env.AI_FALLBACK_MODEL].filter(Boolean).join(',') || DEFAULT_MODELS)
      .split(',').map((m) => m.trim()).filter(Boolean),
    neuronBudget: num(env.DAILY_NEURON_BUDGET, 9000),
    moviePages: num(env.MOVIE_PAGES, 8),
    tvNewPages: num(env.TV_NEW_PAGES, 4),
    tvReturningPages: num(env.TV_RETURNING_PAGES, 3),
    // Free plan: 50 external subrequests per invocation. Keep a margin.
    subrequestLimit: num(env.SUBREQUEST_LIMIT, 46),
  };
}

// Neurons per million tokens [input, output], from Cloudflare's Workers AI pricing page.
// Used only to stay under the free 10,000 neurons/day. Unknown models get a cautious estimate.
export const NEURON_RATES = {
  '@cf/google/gemma-4-26b-a4b-it': [9091, 27273],
  '@cf/meta/llama-3.3-70b-instruct-fp8-fast': [26668, 204805],
  '@cf/meta/llama-3.1-8b-instruct-fp8': [13778, 26128],
  '@cf/qwen/qwen3-30b-a3b-fp8': [4625, 30475],
  '@cf/openai/gpt-oss-20b': [18182, 27273],
  '@cf/mistralai/mistral-small-3.1-24b-instruct': [31876, 50488],
  '@cf/meta/llama-4-scout-17b-16e-instruct': [24545, 77273],
};

export function estimateNeurons(model, inTokens, outTokens) {
  const [i, o] = NEURON_RATES[model] || [40000, 150000];
  return (inTokens * i + outTokens * o) / 1_000_000;
}
