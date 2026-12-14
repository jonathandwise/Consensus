# Consensus

An Android app for picking what to watch from the last 90 days of movies and TV, ranked by what critics and audiences actually say instead of what a streaming service wants to promote.

- **Scores** from Rotten Tomatoes, Metacritic, IMDb, Letterboxd, Trakt and TMDB (via MDBList), blended into one critic score and one audience score. Titles with only a handful of ratings get pulled toward neutral so they can't top the list on hype.
- **Praise and deal-breaker tags**, a one-line verdict, and pacing/tone estimates, written once per title by an AI model that reads TMDB reviews and Trakt comments (spoiler comments are skipped).
- **Your taste, on the phone**: pacing and tone sliders, critics-vs-audiences weight, liked/hidden genres, "hide anything flagged for gore / slow start / subtitles…", your streaming services, a minimum score. None of it leaves the phone.

## How it fits together

```
Cloudflare Worker (every 10 min)                         Android app
  TMDB discover ──► new releases (90 days)                 downloads /feed once
  per title: TMDB details + reviews                        ranks it with your sliders
             MDBList scores, Trakt comments                caches it for offline use
             Workers AI ─► tags, verdict, pacing, tone     updates itself from GitHub Releases
  stores each title in KV, publishes one /feed JSON
```

The AI runs once per title (again only when many new reviews arrive), so the cost doesn't grow with the number of people using the app. It stays inside Cloudflare's free 10,000 AI "neurons" per day: about 30 neurons per title with the default model, so a few hundred titles a day.

## Setup (one time, about 15 minutes, all in a browser)

### 1. Get the free API keys

| Secret name | Where |
|---|---|
| `TMDB_TOKEN` | themoviedb.org → Settings → API → request a **Developer** key → copy the **API Read Access Token** (the long one) |
| `TRAKT_CLIENT_ID` | trakt.tv/oauth/applications → New application (redirect URI `urn:ietf:wg:oauth:2.0:oob`) → **Client ID** |
| `MDBLIST_KEY` | mdblist.com → log in with Trakt → Preferences → API Access → copy the key |
| `ADMIN_TOKEN` | Make up a long random password. It protects the Worker's admin pages. |

### 2. Get a Cloudflare API token

1. dash.cloudflare.com → My Profile → API Tokens → **Create Token** → template **Edit Cloudflare Workers** → pick your account → Create. Copy it.
2. Your **Account ID** is on the Workers & Pages overview page (right side).

### 3. Add them to this repo

GitHub → this repo → Settings → Secrets and variables → Actions → **New repository secret**, once for each:
`CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`, `TMDB_TOKEN`, `TRAKT_CLIENT_ID`, `MDBLIST_KEY`, `ADMIN_TOKEN`.

### 4. Run the workflow

Actions → **Build and deploy** → **Run workflow**. It will:

1. test the Worker, create its KV storage, deploy it, upload the secrets, and run it once;
2. build the APK with the Worker's URL built in, and publish it under **Releases**.

The "Run the pipeline once and show status" step prints what happened. The first run of each day only discovers new releases; after that the Worker fills in 2 titles every 10 minutes, so the full list (~250 titles) is ready within about a day.

### 5. Install on the phone

Open the newest release on your phone, download `Consensus-1.0.N.apk`, open it and allow the install. Later versions install over the top: the app checks this repo on launch and offers **Update now**.

Until the Worker is deployed the app shows clearly labelled **sample data** (made-up titles), so you can try the screens first. You can also paste a Worker URL in Settings → Feed at any time.

## Checking on the Worker

- `https://consensus.<your-subdomain>.workers.dev/status`: how many titles are in the feed, how many are waiting, AI neurons used today, which keys are set, and the most recent errors.
- `.../feed`: the JSON the app downloads.
- `.../admin/run?token=ADMIN_TOKEN`: run one batch now (`&discover=1` to re-run discovery).
- `.../admin/debug?token=ADMIN_TOKEN&type=movie&id=TMDB_ID&ai=1`: everything about one title, including the exact prompt, without saving anything. Useful if a score or tag looks wrong.

## Tuning

In `worker/wrangler.toml` under `[vars]`:

| Setting | Default | What it does |
|---|---|---|
| `WINDOW_DAYS` | 90 | How far back "new" goes |
| `BATCH_SIZE` | 2 | Titles per 10-minute run. Raise it only on the paid Workers plan: the free plan allows 10 ms of CPU and 50 outside requests per run, and a run that goes over is cut off without saving |
| `AI_MODEL` | `@cf/google/gemma-4-26b-a4b-it` | Workers AI model for the summaries. `@cf/meta/llama-3.3-70b-instruct-fp8-fast` writes better tags but costs about 5× the neurons |
| `DAILY_NEURON_BUDGET` | 9000 | Summaries pause for the day when this is reached (free allowance is 10,000) |
| `REGION` | US | Release dates and streaming services country |

## Repo layout

```
worker/    Cloudflare Worker (plain JavaScript)
  src/pipeline.js   discovery, per-title processing, feed assembly
  src/scoring.js    blending critic/audience scores
  src/ai.js         prompt, JSON parsing, flag vocabulary
  test/             node --test suite with fake TMDB/MDBList/Trakt/AI
  scripts/          deploy prep + fixture generator
android/   Kotlin + Jetpack Compose app
  domain/Ranker.kt  all ranking and filtering (unit tested)
  data/             feed download/cache, settings
  ui/               feed, detail and taste screens
  update/           GitHub Releases self-update
```

## Before any Play Store release

The current setup is for personal use. To publish it:

- **TMDB**: the free key is for non-commercial use only. Ads or in-app purchases need a commercial agreement with TMDB (sales@themoviedb.org). Also add the TMDB logo next to the attribution text.
- **MDBList and Trakt**: confirm their terms allow a public app, and expect to need a paid MDBList tier for more requests.
- **Self-update**: Google Play doesn't allow apps to install their own updates. Set `SELF_UPDATE` to `false` in `android/app/build.gradle.kts` for the Play build.
- **Signing**: `consensus.jks` is checked in with a simple password, which is fine for sideloading only. Use Play App Signing with a private upload key for Play.
