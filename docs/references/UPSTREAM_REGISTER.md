# LAJU — Upstream Provenance & Adoption Register

**Status:** R0 Baseline Locked (2026-12-14)  
**Companion:** `docs/REFERENCES.md`, `THIRD_PARTY_NOTICES.md`, `evidence/references/dependencies.csv`

## 1. Base Codebase Decision (G-R01–G-R08 / ADR A14)

| Candidate | Canonical URL | Decision | Rationale |
|---|---|---|---|
| **OSS01 — Vectura Garage** | https://github.com/fearmikey/Vectura-Garage | **REJECTED as base (PATTERN only)** | Targets Android 10+ without Google Play Services; conflicts with LAJU `minSdk 26` + FLP baseline and carries extra non-MVP features/dependencies. |
| **OSS02 — Android Architecture Templates** | https://github.com/android/architecture-templates (commit `9932b6aaa7bb9697aca56e42d45bd769adac4019`) | **APPROVED fallback base** | Official Apache-2.0 template; minimal Gradle DSL shell (`android/settings.gradle.kts`, `android/gradle/libs.versions.toml`) verified under `--dependency-verification=strict` with zero sample screens or telemetry. |

## 2. Adopted Runtime & Tooling Dependencies

| Component | Version / Pin | License | Scope | Security / Verification Notes |
|---|---|---|---|---|
| Android Gradle Plugin | `9.4.1` | Apache-2.0 | Android build | Locked in `android/gradle/libs.versions.toml`, `gradle.lockfile`, and `gradle/verification-metadata.xml` with security floor constraints (`guava 33.7.2-jre`, `commons-lang3 3.18.0`, `bcprov/bcpkix 1.85`, `jdom2 2.0.6.1`, `jose4j 0.9.6`, `kotlin-gradle-plugin 2.4.20`, `httpclient 4.5.14`). |
| Gradle Wrapper | `9.8.0` | Apache-2.0 | Android build | Wrapper verified locally; notice preserved in `THIRD_PARTY_NOTICES.md`. |
| `jose` | `6.3.1` | MIT | Supabase Edge Functions | Frozen in `supabase/deno.lock`; used for strict ES256 JWKS verification. |
| `postgres` (Postgres.js) | `4.3.0` | Unlicense | Supabase Edge Functions | Frozen in `supabase/deno.lock`; transaction pooler compatible (`prepare: false`). |
| Docker test images (`postgres`, `supabase/gotrue`, `postgrest/postgrest`) | Pinned by immutable SHA-256 digest in `supabase/tests/local.ts` | PostgreSQL / MIT / MIT | Local test only | Never shipped to APK or production. |
