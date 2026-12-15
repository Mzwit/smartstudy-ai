# SmartStudy AI API

Base URL: your deployment (e.g. `https://api.yourdomain.com`). Interactive docs at `/docs` when `ENVIRONMENT` is not `production`.

All bodies are JSON with snake_case fields. Authenticated routes need `Authorization: Bearer <access_token>`. Access tokens last 15 minutes. Refresh tokens last 30 days, are single use and rotate on each refresh; reusing an old one revokes every session.

| Method | Path | Auth | Purpose |
| --- | --- | --- | --- |
| GET | `/health` | no | Liveness |
| POST | `/auth/register` | no | `{email, password (10+), display_name}` → tokens |
| POST | `/auth/login` | no | `{email, password}` → tokens |
| POST | `/auth/refresh` | no | `{refresh_token}` → new tokens |
| GET / PATCH | `/auth/me` | yes | Profile; PATCH `display_name`, `leaderboard_opt_in` |
| DELETE | `/auth/me` | yes | Delete the account and all server data (files, sync rows, cache) |
| GET | `/ai/status` | no | Active AI provider |
| POST | `/ai/extract` | yes | `{document_name, pages:[{id, number, text}]}` → cards, questions, topics, relationships |
| POST | `/ai/parse-paper` | yes | `{pages, guide_pages?}` → questions with number, sub_label, marks, type, difficulty, language, options, guide_answer |
| POST | `/ai/mark` | yes | `{question, type, marks, answer, expected_answer?, rubric?, language?, run_output?}` → marks, rubric points, feedback, improved answer, similar question |
| POST | `/ai/tutor` | yes | `{message, passages:[{page_id, document_name, page_number, text}], mode, history}` → reply, citations, supplementary |
| POST | `/ai/generate-questions` | yes | `{pages, types, count ≤ 20}` → labelled AI practice questions |
| POST | `/code/run` | yes | `{language, code, stdin}` → compiled, stdout, stderr, exit_code, timed_out (Piston sandbox) |
| POST | `/sync/push` | yes | `{rows:[{table, id, updated_at, deleted, data}]}`; newer `updated_at` wins |
| GET | `/sync/pull?since=<seq>` | yes | Rows changed after `since`, paged |
| POST / GET / DELETE | `/files`, `/files/{id}` | yes | Optional private file backup (content-type sniffed, 25 MB cap, ClamAV if configured) |
| PUT | `/social/xp` | yes | Report weekly XP `{week: "2026-W51", xp}` |
| POST / DELETE | `/social/friends` | yes | Add or remove a friend by 8-character friend code |
| GET | `/social/leaderboard` | yes | This week's XP among opted-in friends |

## Guarantees the AI routes enforce

- A card is labelled `LECTURE_MATERIAL` only if its answer appears word for word in the cited page; anything else is `AI_GENERATED`.
- Citations to pages that were not sent are removed. Tutor replies keep only `[p:id]` markers for passages provided.
- Parsed past-paper questions must match the paper's text; invented ones cause a fallback to rules.
- Marks are clamped to the question's maximum; multiple choice is marked exactly, without AI.
- Every result says which `provider` produced it and carries a `notice` when rules were used (no AI key, budget spent, bad AI output).
- Results are cached per user by input hash; each user has a daily token budget (`DAILY_TOKEN_BUDGET`).

Errors: `{"detail": "..."}` with 401 (sign in), 403, 404, 409, 413, 415, 422, 429 (rate limit), 503 (sandbox or scanner unavailable).
