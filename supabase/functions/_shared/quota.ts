import type { Sql } from "postgres";
import { ApiError } from "./errors.ts";

export type QuotaClass =
  | "read"
  | "write"
  | "trip"
  | "reconcile"
  | "source_transfer"
  | "account_deletion"
  | "reauth";

export interface QuotaRule {
  endpointClass: QuotaClass;
  limit: number;
  windowSeconds: number;
}

// Baseline limits from SECURITY §5.4 and TESTING §8 (separate classes for source transfer vs account deletion).
export const QUOTA_RULES: Record<QuotaClass, QuotaRule> = {
  read: { endpointClass: "read", limit: 60, windowSeconds: 60 },
  write: { endpointClass: "write", limit: 20, windowSeconds: 60 },
  trip: { endpointClass: "trip", limit: 10, windowSeconds: 60 },
  reconcile: { endpointClass: "reconcile", limit: 15, windowSeconds: 60 },
  source_transfer: { endpointClass: "source_transfer", limit: 3, windowSeconds: 900 },
  account_deletion: { endpointClass: "account_deletion", limit: 3, windowSeconds: 900 },
  reauth: { endpointClass: "reauth", limit: 5, windowSeconds: 900 },
};

// Runs in its OWN transaction before business work so rejected/rolled-back business writes still count (SECURITY §5.4).
export async function enforceQuota(
  sql: Sql,
  ownerId: string,
  classes: readonly QuotaClass[],
  overrides?: Partial<Record<QuotaClass, QuotaRule>>,
): Promise<void> {
  // Deterministic class order prevents deadlocks when checking parent + sub-limit (e.g. write + trip).
  const ordered = [...new Set(classes)].sort();
  let exceededRetryAfter: number | null = null;

  await sql.begin(async (tx) => {
    const [ctx] = await tx`
      select current_user = 'laju_runtime'
        and pg_catalog.row_security_active('laju_private.quota_buckets') as restricted,
        set_config('laju.owner_id', ${ownerId}, true),
        set_config('statement_timeout', '3s', true),
        set_config('lock_timeout', '1s', true),
        set_config('search_path', 'pg_catalog', true)`;
    if (!ctx?.restricted) {
      throw new ApiError(503, "SERVICE_UNAVAILABLE", "error.service_unavailable", true, 5);
    }

    for (const cls of ordered) {
      const rule = overrides?.[cls] ?? QUOTA_RULES[cls];
      const [row] = await tx`
        with now_utc as (
          select now() as ts
        ),
        win as (
          select
            to_timestamp(
              floor(extract(epoch from ts) / ${rule.windowSeconds}) * ${rule.windowSeconds}
            ) as window_start,
            ts
          from now_utc
        ),
        upserted as (
          insert into laju_private.quota_buckets (owner_id, endpoint_class, window_start, hit_count)
          select ${ownerId}::uuid, ${cls}, window_start, 1 from win
          on conflict (owner_id, endpoint_class, window_start)
          do update set hit_count = laju_private.quota_buckets.hit_count + 1
          returning hit_count, window_start
        )
        select
          u.hit_count,
          greatest(
            1,
            ceil(extract(epoch from (u.window_start + make_interval(secs => ${rule.windowSeconds}) - w.ts)))
          )::int as retry_after_s
        from upserted u cross join win w`;

      if (Number(row.hit_count) > rule.limit) {
        const retryAfter = Number(row.retry_after_s);
        exceededRetryAfter = exceededRetryAfter === null
          ? retryAfter
          : Math.max(exceededRetryAfter, retryAfter);
      }
    }
  });

  if (exceededRetryAfter !== null) {
    throw new ApiError(429, "RATE_LIMITED", "error.rate_limited", true, exceededRetryAfter);
  }
}
