# Security and privacy

## On the phone
- **Database:** Room over SQLCipher (AES-256). The 32-byte key is random per install and stored in `EncryptedSharedPreferences`, whose master key lives in the Android Keystore.
- **Tokens:** access and refresh tokens are stored in the same encrypted preferences, never in plain files or logs.
- **Files:** uploads are copied into the app's private storage. Type is checked from the file's bytes (magic numbers), not its name. Limit 25 MB; zip bombs are capped; duplicates are rejected by SHA-256; old binary .doc/.ppt are refused.
- **Backups:** Android cloud backup and device transfer are disabled for all app data.
- **Lock:** optional fingerprint/face/screen-lock prompt on open and on return from the background.
- **Network:** HTTPS only in release builds (cleartext allowed in debug builds for 10.0.2.2/localhost only). Optional certificate pinning.
- **Overlays:** floating cards need the student's explicit switch and the system "Display over other apps" grant. They close themselves after 45 s and have a one-tap Turn off.
- **Notifications:** Android 13+ permission requested in onboarding. Nothing shows during calls, video meetings or Do Not Disturb.

## On the server
- Passwords hashed with scrypt; login errors do not reveal which emails exist.
- JWT access tokens (15 min). Rotating, single-use refresh tokens stored as SHA-256 hashes; reuse revokes all sessions.
- Every query is filtered by the signed-in user's id. Other users' files return 404 (no IDOR).
- Pydantic validation and size caps on every input; SQLAlchemy parameters (no SQL injection); request body cap; per-IP limits on auth and per-user limits on AI and code routes.
- Uploads: content sniffing, 25 MB cap, zip-bomb check, optional ClamAV scan, random storage names outside any web root.
- Code runs only in Piston: no network, 3 s run limit, 128 MB memory. The API process never executes submitted code.
- AI keys only in server environment variables. Per-user daily token budget and caching control cost.
- Security headers (nosniff, frame deny, no-referrer, no-store; HSTS in production). `/docs` hidden in production. Startup refuses a weak `JWT_SECRET` in production.

## Data use
- Only the pages being analysed or asked about are sent to the AI provider, and only when the student is signed in with AI features on.
- Student documents are never used for model training (`training_consent` defaults to false and nothing reads it for training).
- Students can export everything (Settings › Export) and delete everything on the phone and server (Settings › Delete all my data).

## Known limits
- In-memory rate limiting suits one API instance; use Redis if you scale out.
- AI providers' own data policies apply to the text sent to them. Choose a provider whose terms you accept, or use `rules` / self-hosted `ollama`.
