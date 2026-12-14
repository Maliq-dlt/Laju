# ADR-0001: Single-Use Reauthentication Proof, Durable Deletion State, and Per-Class Quota Buckets

- **Status:** Accepted (2026-12-14)
- **Resolves:** C03, C04, C05, C07, C08 in `docs/CONFLICT_RESOLUTION.md`
- **Affected specs:** `ARCHITECTURE.md §7–8`, `SECURITY.md §3.4, §5.4, §11`, `contracts/openapi.yaml`
- **Affected test IDs:** ST04–ST06, ST09, ST12–ST14, F03, F13

## Context
`SECURITY.md §3.4` prohibits trusting JWT `iat` or client-supplied booleans as fresh authentication proof for sensitive operations (`POST /v1/vehicles/{id}/source`, `POST /v1/account/deletion`) and mandates single-use, session-bound, action-bound proofs with a 5-minute TTL. `SECURITY.md §11` mandates durable account deletion status tracking, and `SECURITY.md §5.4` / `TESTING.md §8` mandate independent `3/15 min` rate-limit classes for source transfer vs account deletion.

## Decision
1. **Reauth proof store (`laju_private.reauth_challenges`):** Stores SHA-256 hash of a 32-byte CSPRNG proof bound to `(owner_id, session_id, action)` with 5-minute `expires_at`, `FORCE ROW LEVEL SECURITY`, and an immutable-consumption trigger (`guard_reauth_consume`).
2. **Reauth endpoint (`POST /v1/auth/reauth`):** Accepts `{ action, password }`, verifies credentials online against Supabase GoTrue `/token?grant_type=password` using the verified JWT subject's email, revokes the throwaway session immediately, and issues a single-use `reauth_proof`.
3. **Atomic consume on sensitive mutations:** `POST /v1/vehicles/{id}/source` and `POST /v1/account/deletion` require `reauth_proof` and consume it atomically inside the mutation transaction after idempotency replay checks.
4. **Durable deletion table (`laju_private.account_deletions`):** Tracks `deletion_id` and `status` (`PENDING`, `DATA_PURGED`, `CONFIRMED`). Transitioning `accounts.status` to `DELETING` is guarded by `guard_account_status_transition()` so `laju_runtime` can never reactivate a deleting account.
5. **Per-class quota buckets:** `laju_private.quota_buckets.endpoint_class` enforces independent windows for `read`, `write`, `trip`, `reconcile`, `source_transfer`, `account_deletion`, and `reauth`.
6. **Operator maintenance cleanup:** `laju_private.cleanup_expired_operational_rows(batch_limit)` (revoked from `laju_runtime`) removes expired operational rows (`quota_buckets > 48h`, `reauth_challenges > 24h`, `request_receipts > 30d`) without touching `events` or immutable business history.

## Rollback / Forward-Fix
Changes are additive in `20261214000001_laju_core.sql` prior to production deployment. Post-deployment changes must follow forward-fix SQL migrations preserving all existing `events` and `account_deletions` rows.
