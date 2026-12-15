# Deployment (free or low-cost)

## Option A: one small server (simplest, includes the code sandbox)
A 2 GB VM (Oracle Cloud free tier, Hetzner, DigitalOcean) with Docker:
```bash
cd backend
cp .env.example .env    # set JWT_SECRET, POSTGRES_PASSWORD, AI_PROVIDER and its key
docker compose up -d --build                 # API + Postgres + Piston
docker compose --profile scan up -d clamav   # optional virus scanning; then set CLAMAV_HOST=clamav
```
Install the languages students need in Piston once:
```bash
docker compose exec piston piston ppman install python java gcc kotlin node sqlite3
```
Put HTTPS in front with Caddy (`api.yourdomain.com { reverse_proxy localhost:8000 }`). Only port 443 should be open. Postgres and Piston stay on the internal Docker network.

## Option B: fully free online (recommended to start)
Everything below is free and needs no payment card. Total setup is about 20 minutes.

| Piece | Free service | Limits that matter |
| --- | --- | --- |
| API server | Render free web service (from `render.yaml`) | Sleeps after 15 idle minutes, about 1 minute to wake; 750 hours a month |
| Database | Neon free Postgres | 0.5–1 GB storage, sleeps after 5 idle minutes (wakes in under a second) |
| AI | Google AI Studio (Gemini) free key | A few requests per minute; the app falls back to rules when the limit is hit |
| Code running | Judge0 CE on RapidAPI, Basic plan | 50 runs a day |
| APK builds + tests | GitHub Actions | Free minutes on private repos are enough for this project |

1. **Neon database.** Sign up at neon.tech, create a project (region: Frankfurt, closest to Eswatini on Render too), and copy the connection string (`postgresql://...?sslmode=require`). The server converts it to the right driver form by itself, and creates the tables on start.
2. **Gemini key.** At aistudio.google.com choose *Get API key* → *Create API key*. Keep `GEMINI_MODEL=auto`: the server picks the newest free Flash model, so it keeps working when Google retires a model.
3. **Judge0 key (optional, for Run code).** At rapidapi.com open *Judge0 CE*, subscribe to the free *Basic* plan and copy your `X-RapidAPI-Key`. Without it, code answers are still marked, only Run code is off.
4. **Render.** Sign in to render.com with GitHub, choose *New* → *Blueprint*, pick this repository. Render reads `render.yaml` and asks for `DATABASE_URL`, `GEMINI_API_KEY` and `JUDGE0_KEY`. `JWT_SECRET` is generated for you. When the deploy is green, open `https://<service>.onrender.com/health`.
5. **App address.** The app uses `https://smartstudy-ai-api.onrender.com` by default. If Render gave a different name, change `DEFAULT_API_URL` in `app/build.gradle.kts` (or in the app: Settings › Account › Server).
6. **Keep it warm (optional).** In GitHub: *Settings* → *Secrets and variables* → *Actions* → *Variables*, add `API_URL` = your Render address. The `Keep API warm` workflow then pings it every 10 minutes from 06:00 to 22:00, using about 500 of the 750 free hours.

Uploaded files are not kept on the free server (`FILES_ENABLED=false`) because Render's free disk is wiped on every restart. Documents are processed on the phone and stay there; only study data syncs.

Keys live only in Render's environment settings, never in the repository or the APK.

## Option C: other managed free tiers
Fly.io or Koyeb can run the same `backend/Dockerfile`; Supabase can replace Neon (`DATABASE_URL` works the same way).

## AI provider (free first)
| `AI_PROVIDER` | Cost | Notes |
| --- | --- | --- |
| `rules` | free | No AI. Deterministic extraction and marking. |
| `gemini` | free tier | Get a key at Google AI Studio → `GEMINI_API_KEY`. `GEMINI_MODEL=auto` picks the newest free Flash model. |
| `groq` | free tier | `GROQ_API_KEY` |
| `openrouter` | free models available | `OPENROUTER_API_KEY`, model ending `:free` |
| `ollama` | free, self-hosted | Needs a machine with enough RAM; `OLLAMA_URL` |

Keys live only in the server's environment. The APK never contains them.

## Database migrations
Production runs `alembic upgrade head` on start (see Dockerfile). After changing models: `alembic revision --autogenerate -m "describe change"`, review it, commit it.

## Point the app at your server
In `app/build.gradle.kts` (release block) set `DEFAULT_API_URL` to your HTTPS address. Students can also change it under Settings › Account › Server.

Optional certificate pinning: set `API_HOST` and `API_PIN` (`sha256/...`). Get the pin with:
```bash
openssl s_client -connect api.yourdomain.com:443 </dev/null 2>/dev/null | openssl x509 -pubkey -noout \
 | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | base64
```
Pin the intermediate or keep a backup pin before rotating certificates, or old app versions will stop connecting.
