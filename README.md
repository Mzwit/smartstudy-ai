# SmartStudy AI

A personal Android learning companion. It turns a student's own lecture notes and past papers into short learning cards through the day and a daily exam challenge of at least 10 questions. It uses spaced repetition, a tutor grounded in the student's notes, code practice in a sandbox, and progress tracking.

| Part | Folder | Tech |
| --- | --- | --- |
| Android app | `app/` | Kotlin, Jetpack Compose, Material 3, MVVM + Clean Architecture, Hilt, Room (SQLCipher), WorkManager, DataStore |
| Backend API | `backend/` | FastAPI, SQLAlchemy 2, Alembic, PostgreSQL, pluggable AI (Gemini / Groq / OpenRouter / Ollama / rules) |
| Code sandbox | `backend/docker-compose.yml` | Piston (isolated, no network, CPU/memory/time limits) |
| Demo files | `sample-materials/` | Lecture notes, a past paper and its marking guide to try the whole pipeline |
| Docs | `docs/` | API, deployment, security, APK build, user guide |

The app works fully offline without the backend: uploads, on-device text extraction and OCR, rule-based cards and questions, revision, the daily challenge with on-device marking, notifications, the widget and progress tracking. The backend adds AI analysis, AI marking, the tutor, code running, backup/sync and the friends leaderboard.

## Quick start

**App:** open this folder in Android Studio (Ladybug 2024.2+), let Gradle sync, run `app` on Android 8.0+. Debug builds talk to `http://10.0.2.2:8000`, the backend on your computer as seen from the emulator.

**Backend (local):**
```bash
cd backend
python -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
cp .env.example .env              # set AI_PROVIDER=rules to start without any AI key
uvicorn app.main:app --reload     # API docs at http://localhost:8000/docs
```

**Try the demo:** in the app, complete onboarding, add a module, open it and upload the files from `sample-materials/`. Upload lecture notes under *Lecture materials*, the past paper under *Past papers*, then the marking guide under *Marking guides* and choose that paper. Cards, the question bank and your daily challenge fill in from them.

## Web app (install from the browser)
A web version lives in [`web/`](web/) and is published free on GitHub Pages: **https://mzwit.github.io/smartstudy-ai/**.
Open it in Chrome, Edge or Safari and choose *Install* (Android/desktop) or *Share › Add to Home Screen* (iPhone). It works offline,
keeps notes and progress in the browser (IndexedDB, with backup download/restore), imports from StudyOS with the same passcode,
and uses the same Render server for AI when signed in. **Voice lessons** teach at least 2 chapters a day aloud from your notes (browser speech, free), and you can interrupt by voice to ask questions. Plain JavaScript, no build step: `cd web && python3 -m http.server 8080`.

## Online (free)
The backend runs free on Render + Neon + Gemini, and GitHub Actions builds the APK. Step-by-step: [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md#option-b-fully-free-online-recommended-to-start). To install on a phone, open [Releases › latest](https://github.com/Mzwit/smartstudy-ai/releases/latest) and download `SmartStudyAI.apk`.

## Tests

| Suite | Command | Count |
| --- | --- | --- |
| Engines (pure Kotlin, JVM) | `./gradlew testDebugUnitTest` | 58 |
| Database + repositories (device/emulator) | `./gradlew connectedDebugAndroidTest` | 8 |
| Backend | `cd backend && pytest` | 25 |

## Development checklist

- [x] Phase 1: architecture, database (29 tables), onboarding, Material 3 UI, five tabs
- [x] Phase 2: module folders (lectures, papers, guides, assignments, notes), uploads with type, size and duplicate checks, on-device text from PDF/DOCX/PPTX/TXT, ML Kit OCR for photos and scanned pages, document viewer
- [x] Phase 3: FastAPI backend, accounts, AI provider layer with rule-based fallback, AI cards and questions with page links and honest origin labels, offline-first sync
- [x] Phase 4: notification channels, daily planner (around-time, not exact), reveal / got it / revise again / typed answer from the notification, floating cards (opt-in), home-screen widget, quiet hours, calls/meetings/Do Not Disturb respected, restart and time-zone handling, duplicate prevention
- [x] Phase 5: past-paper parsing (numbers, parts, marks, 14 question types, language, difficulty), marking-guide matching, question bank
- [x] Phase 6: 10+ questions every day, catch-up for missed days, AI practice questions to fill a short bank, completion summary
- [x] Phase 7: code editor with syntax colours, line numbers and auto-indent; sandbox runs; AI examiner with per-point marks, misconceptions, improved answer and a similar question; submissions saved
- [x] Phase 8: SM-2 revision with bookmarks, AI tutor using retrieval over the student's notes with page citations and "beyond your notes" labelling, struggle detection
- [x] Phase 9: XP, levels, achievements, streak bonus, weekly/monthly charts, module reports, recommendations, opt-in friends leaderboard, settings for every option, light/dark theme
- [x] Phase 10: SQLCipher database, Keystore-protected keys and tokens, biometric lock, optional certificate pinning, export and full deletion, release signing, shrinker rules, docs

## Honest status

- Pure Kotlin engines and the backend are compiled and tested. The Android UI and framework code was written to the approved designs but **has not yet been compiled**, because the environment it was written in could not download the Android SDK. Expect a short round of compile fixes on first sync. See `docs/APK_BUILD.md`.
- Navigation apps cannot be detected reliably by a normal app. Cards pause for calls, video meetings (communication audio mode) and Do Not Disturb. Floating cards are off by default.
- WorkManager delivers learning moments *around* their planned time; Android may delay them to save battery.
