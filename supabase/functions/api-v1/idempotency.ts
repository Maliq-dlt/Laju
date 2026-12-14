import type { Sql, TransactionSql } from "postgres";
import { ApiError } from "../_shared/errors.ts";
import { type OwnerTxOptions, runOwnerTransaction } from "../_shared/owner.ts";
import { localDateInZone, sha256Hex } from "../_shared/validation.ts";

export interface StoredMutationResult {
  status: number;
  body: Record<string, unknown>;
}

export type ReauthAction = "SOURCE_TRANSFER" | "ACCOUNT_DELETION";

export function toIso(value: unknown): string {
  if (value instanceof Date) return value.toISOString();
  if (typeof value === "string") return new Date(value).toISOString();
  throw new ApiError(500, "INTERNAL_ERROR", "error.internal");
}

export function toDateOnly(value: unknown): string | null {
  if (value === null || value === undefined) return null;
  if (value instanceof Date) return value.toISOString().slice(0, 10);
  if (typeof value === "string") return value.slice(0, 10);
  throw new ApiError(500, "INTERNAL_ERROR", "error.internal");
}

export function parseJsonb(value: unknown): Record<string, unknown> {
  if (typeof value === "string") {
    return JSON.parse(value) as Record<string, unknown>;
  }
  return value as Record<string, unknown>;
}

export interface ReplayLookupParams {
  ownerId: string;
  idempotencyKey: string;
  route: string;
  requestHash: string;
  eventId?: string;
  expectedVehicleId?: string;
  expectedKind?: string;
}

export async function lookupIdempotentReplay(
  tx: TransactionSql,
  params: ReplayLookupParams,
): Promise<StoredMutationResult | null> {
  const [receipt] = await tx`
    select method, route, request_hash, status_code, response_body
    from laju_private.request_receipts
    where owner_id = ${params.ownerId}::uuid
      and idempotency_key = ${params.idempotencyKey}::uuid`;

  if (receipt) {
    if (
      receipt.method !== "POST" ||
      receipt.route !== params.route ||
      receipt.request_hash !== params.requestHash
    ) {
      throw new ApiError(409, "IDEMPOTENCY_MISMATCH", "sync.idempotency_mismatch");
    }
    return {
      status: Number(receipt.status_code),
      body: parseJsonb(receipt.response_body),
    };
  }

  if (params.eventId) {
    const [ev] = await tx`
      select vehicle_id, kind, payload_hash, response_status, result_summary
      from laju_private.events
      where owner_id = ${params.ownerId}::uuid
        and event_id = ${params.eventId}::uuid`;

    if (ev) {
      if (
        ev.payload_hash !== params.requestHash ||
        (params.expectedVehicleId && ev.vehicle_id !== params.expectedVehicleId) ||
        (params.expectedKind && ev.kind !== params.expectedKind)
      ) {
        throw new ApiError(409, "EVENT_MISMATCH", "sync.event_mismatch");
      }
      const body = parseJsonb(ev.result_summary);
      const status = Number(ev.response_status);
      // Persist receipt for the new idempotency key so subsequent retries match fast.
      await tx`
        insert into laju_private.request_receipts (
          owner_id, idempotency_key, method, route, request_hash, event_id, status_code, response_body
        ) values (
          ${params.ownerId}::uuid,
          ${params.idempotencyKey}::uuid,
          'POST',
          ${params.route},
          ${params.requestHash},
          ${params.eventId}::uuid,
          ${status},
          ${JSON.stringify(body)}::jsonb
        )
        on conflict (owner_id, idempotency_key) do nothing`;
      return { status, body };
    }
  }

  return null;
}

// Handles cross-vehicle concurrent 23505 races on request_receipts / events cleanly -> replay or 409 (never 500).
export async function runIdempotentMutation(
  sql: Sql,
  replayParams: ReplayLookupParams,
  work: (tx: TransactionSql, accountStatus: "ACTIVE" | "DELETING") => Promise<StoredMutationResult>,
  options: OwnerTxOptions = {},
): Promise<StoredMutationResult> {
  try {
    return await runOwnerTransaction(sql, replayParams.ownerId, work, options);
  } catch (err) {
    const pgCode = typeof err === "object" && err !== null && "code" in err
      ? String((err as { code?: unknown }).code ?? "")
      : "";
    if (pgCode === "23505") {
      const recovered = await runOwnerTransaction(
        sql,
        replayParams.ownerId,
        (tx) => lookupIdempotentReplay(tx, replayParams),
        options,
      );
      if (recovered) return recovered;
      throw new ApiError(409, "CONFLICT", "sync.conflict");
    }
    throw err;
  }
}

// Atomically consumes a single-use, session-bound, action-bound reauth proof (SECURITY §3.4).
export async function consumeReauthProof(
  tx: TransactionSql,
  params: {
    ownerId: string;
    sessionId: string;
    action: ReauthAction;
    proof: string;
    now: Date;
  },
): Promise<void> {
  if (params.proof.length < 24 || params.proof.length > 256) {
    throw new ApiError(403, "REAUTH_REQUIRED", "auth.reauth_required");
  }
  const proofHash = await sha256Hex(params.proof);
  const nowIso = params.now.toISOString();
  const [consumed] = await tx`
    update laju_private.reauth_challenges
    set consumed_at = ${nowIso}::timestamptz
    where owner_id = ${params.ownerId}::uuid
      and session_id = ${params.sessionId}::uuid
      and action = ${params.action}
      and proof_hash = ${proofHash}
      and consumed_at is null
      and expires_at > ${nowIso}::timestamptz
    returning challenge_id`;
  if (!consumed) {
    throw new ApiError(403, "REAUTH_REQUIRED", "auth.reauth_required");
  }
}

export async function saveReceipt(
  tx: TransactionSql,
  params: {
    ownerId: string;
    idempotencyKey: string;
    route: string;
    requestHash: string;
    eventId: string | null;
    status: number;
    body: Record<string, unknown>;
  },
): Promise<void> {
  await tx`
    insert into laju_private.request_receipts (
      owner_id, idempotency_key, method, route, request_hash, event_id, status_code, response_body
    ) values (
      ${params.ownerId}::uuid,
      ${params.idempotencyKey}::uuid,
      'POST',
      ${params.route},
      ${params.requestHash},
      ${params.eventId}::uuid,
      ${params.status},
      ${JSON.stringify(params.body)}::jsonb
    )`;
}

export interface ActiveCycleRow {
  cycle_id: string;
  ordinal: number;
  mode: "DISTANCE" | "TIME" | "COMBINED";
  service_panel_m: string | number | null;
  service_date: string | Date | null;
  interval_m: string | number | null;
  interval_months: number | null;
  due_m: string | number | null;
  due_date: string | Date | null;
  zone: string;
  reference: string | null;
  reference_kind: string;
  status: string;
}

export async function evaluateReminderForCycle(
  tx: TransactionSql,
  params: {
    ownerId: string;
    vehicleId: string;
    cycle: ActiveCycleRow | null;
    estimateM: number;
    now: Date;
  },
): Promise<{ reminderCycleId: string | null; changed: boolean }> {
  const { cycle } = params;
  if (!cycle || cycle.status !== "ACTIVE") {
    return { reminderCycleId: null, changed: false };
  }

  const dueM = cycle.due_m !== null ? Number(cycle.due_m) : null;
  const dueDate = toDateOnly(cycle.due_date);
  const localToday = localDateInZone(params.now, cycle.zone);

  const distanceDue = dueM !== null && params.estimateM >= dueM;
  const timeDue = dueDate !== null && localToday >= dueDate;
  const newMask = (distanceDue ? 1 : 0) | (timeDue ? 2 : 0);

  const [existing] = await tx`
    select reason_mask, trigger_m, trigger_date, closed_at
    from laju_private.reminders
    where owner_id = ${params.ownerId}::uuid
      and vehicle_id = ${params.vehicleId}::uuid
      and cycle_id = ${cycle.cycle_id}::uuid`;

  if (existing) {
    if (existing.closed_at !== null) {
      return { reminderCycleId: null, changed: false };
    }
    const mergedMask = Number(existing.reason_mask) | newMask;
    if (mergedMask !== Number(existing.reason_mask)) {
      const nextTriggerM = existing.trigger_m !== null
        ? Number(existing.trigger_m)
        : (distanceDue ? params.estimateM : null);
      const nextTriggerDate = toDateOnly(existing.trigger_date) ?? (timeDue ? localToday : null);
      await tx`
        update laju_private.reminders
        set reason_mask = ${mergedMask},
            trigger_m = ${nextTriggerM},
            trigger_date = ${nextTriggerDate}::date
        where owner_id = ${params.ownerId}::uuid
          and vehicle_id = ${params.vehicleId}::uuid
          and cycle_id = ${cycle.cycle_id}::uuid`;
      return { reminderCycleId: cycle.cycle_id, changed: true };
    }
    return { reminderCycleId: cycle.cycle_id, changed: false };
  }

  if (newMask === 0) {
    return { reminderCycleId: null, changed: false };
  }

  await tx`
    insert into laju_private.reminders (
      owner_id, vehicle_id, cycle_id, reason_mask, trigger_m, trigger_date
    ) values (
      ${params.ownerId}::uuid,
      ${params.vehicleId}::uuid,
      ${cycle.cycle_id}::uuid,
      ${newMask},
      ${distanceDue ? params.estimateM : null},
      ${timeDue ? localToday : null}::date
    )`;
  return { reminderCycleId: cycle.cycle_id, changed: true };
}

export async function loadVehicleSnapshot(
  tx: TransactionSql,
  ownerId: string,
  vehicleId: string,
): Promise<Record<string, unknown>> {
  const [v] = await tx`
    select
      vehicle_id, type, alias, brand, model, year,
      anchor_id, anchor_panel_m, anchor_seq, anchor_effective_at,
      estimate_m, version, event_seq, created_at, archived_at
    from laju_private.vehicles
    where owner_id = ${ownerId}::uuid
      and vehicle_id = ${vehicleId}::uuid`;
  if (!v) {
    throw new ApiError(404, "NOT_FOUND", "vehicle.not_found");
  }

  const [source] = await tx`
    select source_id, label, activated_at
    from laju_private.sources
    where owner_id = ${ownerId}::uuid
      and vehicle_id = ${vehicleId}::uuid
      and revoked_at is null`;

  const [cycle] = await tx`
    select
      cycle_id, ordinal, mode, service_panel_m, service_date,
      interval_m, interval_months, due_m, due_date, zone, reference, reference_kind, status
    from laju_private.cycles
    where owner_id = ${ownerId}::uuid
      and vehicle_id = ${vehicleId}::uuid
      and status = 'ACTIVE'`;

  let reminder: Record<string, unknown> | null = null;
  if (cycle) {
    const [r] = await tx`
      select cycle_id, reason_mask, trigger_m, trigger_date, created_at, read_at, closed_at
      from laju_private.reminders
      where owner_id = ${ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and cycle_id = ${cycle.cycle_id}::uuid`;
    if (r) {
      reminder = {
        cycle_id: r.cycle_id,
        state: r.closed_at ? "CLOSED" : "ACTIVE",
        reason_mask: Number(r.reason_mask),
        trigger_m: r.trigger_m !== null ? Number(r.trigger_m) : null,
        trigger_date: toDateOnly(r.trigger_date),
        created_at: toIso(r.created_at),
        read_at: r.read_at ? toIso(r.read_at) : null,
        closed_at: r.closed_at ? toIso(r.closed_at) : null,
      };
    }
  }

  const estimateM = Number(v.estimate_m);
  const dueM = cycle?.due_m !== null && cycle?.due_m !== undefined ? Number(cycle.due_m) : null;

  return {
    vehicle_id: v.vehicle_id,
    type: v.type,
    alias: v.alias,
    brand: v.brand,
    model: v.model,
    year: v.year !== null ? Number(v.year) : null,
    version: Number(v.version),
    event_seq: Number(v.event_seq),
    estimate_m: estimateM,
    anchor_id: v.anchor_id,
    anchor_panel_m: Number(v.anchor_panel_m),
    anchor_seq: Number(v.anchor_seq),
    anchor_effective_at: toIso(v.anchor_effective_at),
    active_source_id: source?.source_id ?? null,
    active_source_activated_at: source ? toIso(source.activated_at) : null,
    cycle_id: cycle?.cycle_id ?? null,
    cycle: cycle
      ? {
        cycle_id: cycle.cycle_id,
        ordinal: Number(cycle.ordinal),
        mode: cycle.mode,
        service_panel_m: cycle.service_panel_m !== null ? Number(cycle.service_panel_m) : null,
        service_date: toDateOnly(cycle.service_date),
        interval_m: cycle.interval_m !== null ? Number(cycle.interval_m) : null,
        interval_months: cycle.interval_months !== null ? Number(cycle.interval_months) : null,
        due_m: dueM,
        due_date: toDateOnly(cycle.due_date),
        remaining_m: dueM !== null ? dueM - estimateM : null,
        zone: cycle.zone,
        reference: cycle.reference,
        reference_kind: cycle.reference_kind,
      }
      : null,
    due_m: dueM,
    due_date: cycle ? toDateOnly(cycle.due_date) : null,
    remaining_m: dueM !== null ? dueM - estimateM : null,
    reminder_state: reminder ? reminder.state : "NONE",
    reminder,
    created_at: toIso(v.created_at),
    archived_at: v.archived_at ? toIso(v.archived_at) : null,
  };
}
