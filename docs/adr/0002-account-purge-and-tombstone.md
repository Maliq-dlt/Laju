# ADR-0002: Operator Purge, Identity-Removal Path and Deletion Tombstone

- **Status:** Accepted (2026-12-15), owner delegated security decisions to the implementer
- **Resolves:** audit gap A3 in `docs/IMPLEMENTATION_STATUS.md` (deletion stopped at `PENDING`)
- **Affected specs:** `SECURITY.md §11`, `OPERATIONS.md §13`, `ARCHITECTURE.md §7.2`, ADR-0001 decision 4
- **Affected test IDs:** F13, U50, OP12; `supabase/tests/api_v1_test.ts` step "Retry-After, reauth deletion…" part 7

## Context
ADR-0001 created the durable `PENDING → DATA_PURGED → CONFIRMED` states, but nothing ever advanced them. In addition `laju_private.accounts.owner_id` referenced `auth.users(id)` without `ON DELETE`, so once an account was provisioned its Auth identity could not be deleted at all, and cascading that FK would have erased the deletion status the owner may still poll (SECURITY §11: status must stay honest and provable).

## Decision
1. Migration `20261215000000_account_purge.sql` (forward-only, does not edit earlier migrations).
2. The FK `accounts → auth.users` is replaced by `accounts_identity_guard`, a `BEFORE INSERT` trigger with the same check. Provisioning still requires a real identity; deleting the identity becomes possible.
3. `purge_deleting_account(owner)` (operator only): requires `accounts.status = 'DELETING'` and a deletion row; locks account then vehicles (same order as the API); deletes vehicles (cascading sources, cycles, events, anchors, trips, reminders, services, adjustments), request receipts, quota buckets and reauth challenges; sets `DATA_PURGED`. Re-running is a no-op.
4. `purge_pending_account_deletions(limit)` is the batch entry point for a scheduler.
5. `confirm_account_deletion(owner)` sets `CONFIRMED` only after `DATA_PURGED` **and** once the Auth identity no longer exists.
6. A minimal tombstone stays: `accounts(owner_id, status='DELETING', created_at)` + `account_deletions(deletion_id, status, timestamps)`. It contains no email, name or business data, keeps any still-unexpired access token of the deleted subject blocked (`ACCOUNT_DELETING`), and is the operator's proof of completion.
7. All functions revoke `EXECUTE` from `public`, `anon`, `authenticated` and `laju_runtime`, and fail closed unless the caller is superuser/`BYPASSRLS`: under forced RLS any other role would delete zero rows and report success.

## Consequences
- The deleted owner's UUID is retained as a tombstone. That is the minimum needed to block resurrection; it is not linkable to an email once the identity is gone.
- Provider backups/PITR may still hold older copies; OPERATIONS §13 retention and restore-exclusion rules apply.

## Rollback / Forward-Fix
Not yet deployed. After deployment, forward-fix only; never re-add a cascading FK that would drop `account_deletions` rows.
