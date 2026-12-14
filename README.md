# LAJU — Vehicle Odometer & Maintenance Companion

Offline-first Android native companion + authoritative Supabase cloud backend (`PostgreSQL 17` + `Supabase Auth` + `Edge Functions / Deno`).

## Repository Layout

| Path | Role |
|---|---|
| `supabase/migrations/` | Ordered SQL migrations (`laju_private` private schema, composite FKs, RLS + `FORCE RLS`, least-privilege `laju_runtime`, immutable transition triggers) |
| `supabase/functions/api-v1/` | Edge Function API v1 covering all 19 `/v1/*` routes (`ARCHITECTURE.md §8`, `SECURITY.md §3.4, §5.3`, `ADR-0001`) |
| `supabase/functions/_shared/` | ES256 JWKS + GoTrue `/user` verifier, transaction-scoped `laju.owner_id`, atomic SQL `quota_buckets`, strict allowlist validation, standardized error envelope |
| `supabase/tests/` | Real Docker PostgreSQL 17 + GoTrue + PostgREST integration & security tests (`FX01–FX11`, RLS isolation, concurrency, quota 429, account deletion) |
| `contracts/openapi.yaml` | OpenAPI 3.1 contract synchronized with `api-v1/` |
| `contracts/fixtures/maintenance.json` | Canonical synthetic fixtures (`FX01–FX09`) |
| `android/app/src/main/java/id/laju/` | Android app: `core.model`, `core.domain` (+ `tracking` gps-1 reducer), `core.network`, `core.database` (Room, per account), `core.auth` (GoTrue sign-in, Keystore session vault, session manager), `core.backup` (`LAJU-BACKUP-1`, strict manifest, merge restore), `core.data` (trip store, outbox, reconcile, sync worker, cloud commands, service drafts), `core.location` (foreground recorder), `core.designsystem` tokens, `feature.UiStates`, `app.MainActivity` 4-tab shell. Status: `docs/IMPLEMENTATION_STATUS.md` |
| `android/app/src/test/` | JVM unit tests (PRD fixtures, gps-1 replay, outbox policy, canonical payload) |
| `docs/` | V3 Master Development Blueprint (`PRD`, `ARCHITECTURE`, `DESIGN`, `TRACKING_ENGINE`, `SECURITY`, `REFERENCES`, `TESTING`, `ROADMAP`, `OPERATIONS`), `CONFLICT_RESOLUTION.md`, `IMPLEMENTATION_STATUS.md`, `adr/`, `references/`, and `archive/` |
| `.github/workflows/ci.yml` | Read-only CI checks (Deno fmt/lint/check, `contents: read`, pinned action SHAs, zero production secrets) |

## Local Verification

Requires Docker Desktop running locally (pinned Postgres 17, GoTrue, and PostgREST images).

```powershell
# Backend fmt + lint + type-check + real Docker Postgres/Auth/PostgREST tests
powershell -NoProfile -File .\check.ps1

# Backend + Android debug build, lint, and strict dependency verification
powershell -NoProfile -File .\check.ps1 -Android
```

## Frontend Handoff

Tim frontend mulai dari checklist terurut + titik masuk wiring Android di [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md#5-checklist-tim-frontend-urut-sesuai-roadmap), bersama spesifikasi visual [`docs/DESIGN.md`](docs/DESIGN.md) dan kontrak API [`contracts/openapi.yaml`](contracts/openapi.yaml).

> `.tmp/` and `.cache/` are gitignored local caches/tooling and are never committed to GitHub.
