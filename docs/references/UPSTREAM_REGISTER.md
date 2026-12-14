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
| AndroidX Room (`room-runtime`, `room-compiler`) + Room Gradle plugin | `2.8.5` | Apache-2.0 (compiler bundles `room-external-antlr`, BSD-3-Clause, build-time only) | Android local DB (ARCHITECTURE §6.1) | Owner approved R1 data-layer libraries on 2026-12-14 ("lanjut"). Compiler runs through KSP `2.3.15`; KSP classpath gets the same `toolFixes` security floor as lint. Schema exported to `android/app/schemas/`. |
| `kotlinx-coroutines-android` / `-test` | `1.11.0` | Apache-2.0 | Runtime / unit test | Same approval. Reducer runs on a single-parallelism dispatcher. |
| AndroidX WorkManager (`work-runtime`) | `2.12.0` | Apache-2.0 | Outbox sync worker only (no GPS loop) | Same approval. Unique work per account file name. |
| Google Play services Location (`play-services-location`) + `base`/`basement`/`tasks` | `21.4.0` (+ 18.9.0 / 18.9.0 / 18.4.0) | **Android Software Development Kit License (proprietary, not OSS)** | Fused Location Provider: the single GPS engine (baseline A-table) | No-cost SDK, requires Google Play services on device; non-GMS devices cannot record (documented limitation). No location upload: SDK only delivers fixes to the app process. |
| JUnit 4 (+ `hamcrest-core 1.3`) | `4.13.2` | EPL-1.0 (+ BSD-3-Clause) | Unit test only | Never packaged into the APK. |
| JSON-java `org.json:json` | `20260814` | Public Domain | Unit test only (2026-12-15) | `android.jar` only ships `org.json` stubs for JVM tests; the app uses the platform copy. Chose the release before the 2-day-old `20261213`; SHA-256 `7dd2de15…04fe` equals Maven Central's published `.sha256`. |

Checksums for these artifacts were added to `verification-metadata.xml` with `--write-verification-metadata sha256` from Google Maven / Maven Central over HTTPS (trust on first use; no independent PGP check). Full transitive inventory with POM licenses: `evidence/references/dependencies.csv` (scopes `R1-runtime`, `R1-ksp`, `R1-test`).
