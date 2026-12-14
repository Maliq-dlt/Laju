# LAJU — Cross-Document Conflict Resolution Ledger

**Version:** 3.0.1 · 14 Desember 2026  
**Authority:** Reconciles contradictions across the 10 V3 specification documents and legacy V2 artifacts without altering core P0 product invariants (`F01–F15`, `B01–B10`).

| ID | Conflicting sources | Conflict summary | Authoritative resolution | Code / artifact synced |
|---|---|---|---|---|
| C01 | `docs/archive/V2-LAJU-PRD-dan-Roadmap.md` vs V3 `PRD.md` & `ARCHITECTURE.md` | V2 proposed Rust/Axum/Tokio/SQLx, Room 3, generic Material 3, and cloud-only reminders; V3 locked Supabase Edge (Deno/TS), PostgreSQL 17, Quiet Performance, and offline provisional reminders. | V3 is normative. Legacy V2 moved to `docs/archive/V2-LAJU-PRD-dan-Roadmap.md` for historical traceability only. | `docs/archive/`, `supabase/` |
| C02 | `PRD.md §0` & `AGENTS.md §1` vs actual `docs/` | `PRD.md §0` stated companion docs were *"belum dihasilkan"*; `AGENTS.md §1` stated `OPERATIONS.md` was *"planned / if missing"*, though all 10/10 V3 docs exist. | Updated stale notes in `PRD.md §0` and `AGENTS.md §1`; all 10 V3 docs are present in `docs/`. | `docs/PRD.md`, `AGENTS.md` |
| C03 | `SECURITY.md §3.4` vs `ARCHITECTURE.md §7–8` | `SECURITY.md §3.4` requires single-use, session/action-bound 5-min reauth proof (forbidding JWT `iat` or `recent_auth=true`), while `ARCHITECTURE.md §7.1` & `§8` lacked the table and endpoint. | Adopted **ADR-0001**: added `laju_private.reauth_challenges` + `POST /v1/auth/reauth` (online GoTrue credential re-verification) and mandatory `reauth_proof` atomic consume on `POST /v1/vehicles/{id}/source` & `POST /v1/account/deletion`. | `20261214000001_laju_core.sql`, `handlers.ts`, `openapi.yaml`, `docs/adr/0001-*.md` |
| C04 | `SECURITY.md §11` vs `ARCHITECTURE.md §7.1` | `SECURITY.md §11` requires durable deletion workflow state (`PENDING`, `DATA_PURGED`, `CONFIRMED`), while `ARCHITECTURE.md §7.1` only listed `accounts.status`. | Adopted **ADR-0001**: added `laju_private.account_deletions` paired with `accounts.status = 'DELETING'` + trigger forbidding reactivation. | `20261214000001_laju_core.sql`, `handlers.ts`, `openapi.yaml` |
| C05 | `SECURITY.md §5.4` & `TESTING.md §8` vs `ARCHITECTURE.md §7.1` | `SECURITY.md §5.4` specifies `3/15 min per class` for deletion and source transfer separately, plus auth re-verification budget. | Split `quota_buckets.endpoint_class` into distinct classes: `read` (60/m), `write` (20/m), `trip` (10/m), `reconcile` (15/m), `source_transfer` (3/15m), `account_deletion` (3/15m), `reauth` (5/15m). | `20261214000001_laju_core.sql`, `quota.ts` |
| C06 | `REFERENCES.md §2.1` (Vectura Android 10+ / non-GMS) vs `PRD.md §4.2` (`minSdk 26` + FLP) | Vectura Garage targets Android 10+ without GMS, conflicting with LAJU's `minSdk 26` & FLP baseline. | Adopted fallback **OSS02 (`Android Architecture Templates`, Apache-2.0)** per `REFERENCES.md §0` & `ARCHITECTURE.md` ADR A14; recorded in `docs/references/UPSTREAM_REGISTER.md`. | `docs/references/UPSTREAM_REGISTER.md`, `android/` |
| C07 | `SECURITY.md §3.2` gateway JWT vs `supabase/config.toml` `verify_jwt = false` | Supabase Edge asymmetric ES256 + online GoTrue session revocation check requires in-function verification. | Set `verify_jwt = false` in `supabase/config.toml` paired with mandatory in-function ES256 JWKS + GoTrue `/user` check (`owner.ts`), covered by negative token/revocation tests (`isolation_test.ts`, ST04–ST06). | `supabase/config.toml`, `owner.ts`, `isolation_test.ts` |
| C08 | `PRD.md §8.2` vs `ARCHITECTURE.md §7.2` — backdated `service_date` & clock skew | `PRD.md §8.2` forbids `service_date` before last confirmed service and future dates beyond clock tolerance, including on `DISTANCE`-only cycles. | Enforced check against both `activeCycle.service_date` and `max(services.service_date)` plus consistent `+5 min` clock skew tolerance (`MAX_FUTURE_SKEW_MS`). | `handlers.ts`, `api_v1_test.ts` |

## Precedence Rule (Single Source of Truth)
1. **Product scope & business math:** `docs/PRD.md`
2. **Security boundaries & defense-in-depth:** `docs/SECURITY.md` (overrides convenience shortcuts)
3. **Data, API, and module contracts:** `docs/ARCHITECTURE.md` + `docs/adr/` + `contracts/openapi.yaml`
4. **Tracking math:** `docs/TRACKING_ENGINE.md`
5. **Visual tokens & UX:** `docs/DESIGN.md`
6. **Legacy archive (`docs/archive/`):** Historical reference only, non-normative.
