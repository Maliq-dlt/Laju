import type { Sql, TransactionSql } from "postgres";
import { ApiError, jsonResponse } from "../_shared/errors.ts";
import {
  runOwnerTransaction,
  type VerifiedSession,
  verifyFreshCredentialsWithGoTrue,
} from "../_shared/owner.ts";
import {
  addCalendarMonths,
  decodeCursor,
  encodeCursor,
  isUuid,
  localDateInZone,
  MAX_ACCEPTED_POINTS,
  MAX_FUTURE_SKEW_MS,
  MAX_TRIP_DISTANCE_M,
  MAX_TRIP_DURATION_S,
  MAX_VEHICLE_METERS,
  optionalPeakKmh,
  optionalSafeInt,
  optionalString,
  optionalUuid,
  parsePageLimit,
  readJsonBody,
  requireDateOnly,
  requireIanaZone,
  requireIdempotencyKey,
  requireRfc3339Utc,
  requireSafeInt,
  requireString,
  requireUuid,
  sha256Hex,
} from "../_shared/validation.ts";
import {
  type ActiveCycleRow,
  consumeReauthProof,
  evaluateReminderForCycle,
  loadVehicleSnapshot,
  lookupIdempotentReplay,
  type ReauthAction,
  runIdempotentMutation,
  saveReceipt,
  toDateOnly,
  toIso,
} from "./idempotency.ts";

const MAX_VEHICLES_PER_ACCOUNT = 50;
const MAX_RECONCILE_IDS = 100;
const REAUTH_TTL_MS = 5 * 60 * 1000; // 5 min baseline (SECURITY §3.4)
const ALLOWED_FILTER_VERSIONS = new Set(["gps-1"]);

export interface HandlerContext {
  sql: Sql;
  req: Request;
  url: URL;
  session: VerifiedSession;
  authIssuer: string;
  publishableKey?: string;
  requestId: string;
  now: () => Date;
}

async function lockActiveVehicle(
  tx: TransactionSql,
  ownerId: string,
  vehicleId: string,
) {
  const [v] = await tx`
    select
      vehicle_id, type, alias, anchor_id, anchor_panel_m, anchor_seq,
      anchor_effective_at, estimate_m, version, event_seq, archived_at
    from laju_private.vehicles
    where owner_id = ${ownerId}::uuid
      and vehicle_id = ${vehicleId}::uuid
    for update`;
  if (!v) throw new ApiError(404, "NOT_FOUND", "vehicle.not_found");
  if (v.archived_at !== null) {
    throw new ApiError(409, "VEHICLE_ARCHIVED", "vehicle.archived");
  }
  return v;
}

function generateProofToken(): string {
  const bytes = new Uint8Array(32);
  crypto.getRandomValues(bytes);
  return btoa(String.fromCharCode(...bytes))
    .replaceAll("+", "-")
    .replaceAll("/", "_")
    .replace(/=+$/, "");
}

function validateScheduleFields(
  body: Record<string, unknown>,
  fallbackPanelM?: number,
) {
  const mode = body.mode;
  if (mode !== "DISTANCE" && mode !== "TIME" && mode !== "COMBINED") {
    throw new ApiError(422, "INVALID_SCHEDULE", "validation.invalid_schedule_mode");
  }
  const zone = requireIanaZone(body.zone ?? "Asia/Jakarta");
  const reference = optionalString(body.reference, "reference", 500, true);
  const referenceKind = body.reference_kind === undefined || body.reference_kind === null
    ? "OWNER_INPUT"
    : body.reference_kind;
  if (
    referenceKind !== "MANUFACTURER" &&
    referenceKind !== "OWNER_INPUT" &&
    referenceKind !== "SIMULATION"
  ) {
    throw new ApiError(422, "INVALID_SCHEDULE", "validation.invalid_reference_kind");
  }
  if (referenceKind === "MANUFACTURER" && !reference) {
    throw new ApiError(422, "INVALID_SCHEDULE", "validation.manufacturer_reference_required");
  }

  let servicePanelM: number | null = null;
  let intervalM: number | null = null;
  let dueM: number | null = null;
  let serviceDate: string | null = null;
  let intervalMonths: number | null = null;
  let dueDate: string | null = null;

  if (mode === "DISTANCE" || mode === "COMBINED") {
    const rawPanel = body.service_panel_m !== undefined ? body.service_panel_m : fallbackPanelM;
    servicePanelM = requireSafeInt(rawPanel, "service_panel_m", 0, MAX_VEHICLE_METERS);
    intervalM = requireSafeInt(body.interval_m, "interval_m", 1, 1_000_000_000);
    dueM = servicePanelM + intervalM;
    if (dueM > MAX_VEHICLE_METERS) {
      throw new ApiError(422, "INVALID_DISTANCE", "validation.distance_overflow");
    }
  } else if (body.interval_m !== undefined && body.interval_m !== null) {
    throw new ApiError(422, "INVALID_SCHEDULE", "validation.unexpected_interval_m");
  }

  if (mode === "TIME" || mode === "COMBINED") {
    serviceDate = requireDateOnly(body.service_date, "service_date");
    intervalMonths = requireSafeInt(body.interval_months, "interval_months", 1, 120);
    dueDate = addCalendarMonths(serviceDate, intervalMonths);
  } else if (body.interval_months !== undefined && body.interval_months !== null) {
    throw new ApiError(422, "INVALID_SCHEDULE", "validation.unexpected_interval_months");
  }

  return {
    mode: mode as "DISTANCE" | "TIME" | "COMBINED",
    zone,
    reference,
    referenceKind: referenceKind as "MANUFACTURER" | "OWNER_INPUT" | "SIMULATION",
    servicePanelM,
    intervalM,
    dueM,
    serviceDate,
    intervalMonths,
    dueDate,
  };
}

// 0. POST /v1/auth/reauth — Issue single-use, session-bound, action-bound proof (SECURITY §3.4)
export async function handleCreateReauth(ctx: HandlerContext): Promise<Response> {
  const body = await readJsonBody(ctx.req, ["action", "password"]);
  const action = body.action;
  if (action !== "SOURCE_TRANSFER" && action !== "ACCOUNT_DELETION") {
    throw new ApiError(422, "INVALID_ACTION", "validation.invalid_reauth_action");
  }
  const password = body.password;
  if (typeof password !== "string" || password.length < 1 || password.length > 1024) {
    throw new ApiError(422, "INVALID_FIELD", "validation.invalid_password");
  }
  if (!ctx.session.email) {
    throw new ApiError(403, "REAUTH_REQUIRED", "auth.reauth_unavailable");
  }

  // Verify credentials online against GoTrue BEFORE acquiring any DB connection.
  await verifyFreshCredentialsWithGoTrue({
    issuer: ctx.authIssuer,
    publishableKey: ctx.publishableKey,
    expectedOwnerId: ctx.session.ownerId,
    email: ctx.session.email,
    password,
  });

  const challengeId = crypto.randomUUID();
  const proof = generateProofToken();
  const proofHash = await sha256Hex(proof);
  const now = ctx.now();
  const expiresAt = new Date(now.getTime() + REAUTH_TTL_MS);

  await runOwnerTransaction(ctx.sql, ctx.session.ownerId, async (tx) => {
    await tx`
      insert into laju_private.reauth_challenges (
        owner_id, challenge_id, session_id, action, proof_hash, created_at, expires_at
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${challengeId}::uuid,
        ${ctx.session.sessionId}::uuid,
        ${action as ReauthAction},
        ${proofHash},
        ${now.toISOString()}::timestamptz,
        ${expiresAt.toISOString()}::timestamptz
      )`;
  });

  return jsonResponse(
    201,
    {
      challenge_id: challengeId,
      action,
      reauth_proof: proof,
      expires_at: expiresAt.toISOString(),
    },
    ctx.requestId,
  );
}

// 1. GET /v1/me
export async function handleGetMe(ctx: HandlerContext): Promise<Response> {
  const result = await runOwnerTransaction(
    ctx.sql,
    ctx.session.ownerId,
    (_tx, status) =>
      Promise.resolve({
        owner_id: ctx.session.ownerId,
        account_status: status,
        aal: ctx.session.aal,
        api_version: "v1",
        schema_version: 1,
        server_time: ctx.now().toISOString(),
      }),
  );
  return jsonResponse(200, result, ctx.requestId);
}

// 2. GET /v1/vehicles
export async function handleListVehicles(ctx: HandlerContext): Promise<Response> {
  const limit = parsePageLimit(ctx.url);
  const cursor = decodeCursor(ctx.url.searchParams.get("cursor"), ctx.session.ownerId);

  const data = await runOwnerTransaction(ctx.sql, ctx.session.ownerId, async (tx) => {
    const rows = cursor
      ? await tx`
          select vehicle_id, created_at
          from laju_private.vehicles
          where owner_id = ${ctx.session.ownerId}::uuid
            and (created_at, vehicle_id) < (${cursor.ts}::timestamptz, ${cursor.id}::uuid)
          order by created_at desc, vehicle_id desc
          limit ${limit + 1}`
      : await tx`
          select vehicle_id, created_at
          from laju_private.vehicles
          where owner_id = ${ctx.session.ownerId}::uuid
          order by created_at desc, vehicle_id desc
          limit ${limit + 1}`;

    const hasMore = rows.length > limit;
    const pageRows = hasMore ? rows.slice(0, limit) : rows;
    const items = [];
    for (const r of pageRows) {
      items.push(await loadVehicleSnapshot(tx, ctx.session.ownerId, r.vehicle_id));
    }
    const last = pageRows[pageRows.length - 1];
    return {
      items,
      next_cursor: hasMore && last
        ? encodeCursor({
          o: ctx.session.ownerId,
          ts: toIso(last.created_at),
          id: last.vehicle_id,
        })
        : null,
      server_time: ctx.now().toISOString(),
    };
  });
  return jsonResponse(200, data, ctx.requestId);
}

// 3. POST /v1/vehicles
export async function handleCreateVehicle(ctx: HandlerContext): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, [
    "event_id",
    "vehicle_id",
    "type",
    "alias",
    "brand",
    "model",
    "year",
    "initial_panel_m",
    "observed_at",
    "source_id",
    "source_label",
    "anchor_id",
  ]);
  const eventId = requireUuid(body.event_id, "event_id");
  const vehicleId = requireUuid(body.vehicle_id, "vehicle_id");
  const type = body.type;
  if (type !== "MOTOR" && type !== "CAR") {
    throw new ApiError(422, "INVALID_VEHICLE_TYPE", "validation.invalid_vehicle_type");
  }
  const alias = requireString(body.alias, "alias", 1, 80);
  const brand = optionalString(body.brand, "brand", 80, true);
  const model = optionalString(body.model, "model", 80, true);
  const year = optionalSafeInt(body.year, "year", 1900, 2100);
  const initialPanelM = requireSafeInt(
    body.initial_panel_m,
    "initial_panel_m",
    0,
    MAX_VEHICLE_METERS,
    "INVALID_DISTANCE",
  );
  const observedAt = requireRfc3339Utc(body.observed_at, "observed_at");
  const sourceId = requireUuid(body.source_id, "source_id");
  const sourceLabel = optionalString(body.source_label, "source_label", 80, true);
  const anchorId = optionalUuid(body.anchor_id, "anchor_id") ?? eventId;

  const now = ctx.now();
  if (observedAt.getTime() > now.getTime() + MAX_FUTURE_SKEW_MS) {
    throw new ApiError(422, "INVALID_TIMESTAMP", "validation.future_timestamp");
  }

  const route = "/v1/vehicles";
  const requestHash = await sha256Hex({
    event_id: eventId,
    vehicle_id: vehicleId,
    type,
    alias,
    brand,
    model,
    year,
    initial_panel_m: initialPanelM,
    observed_at: observedAt.toISOString(),
    source_id: sourceId,
    source_label: sourceLabel,
    anchor_id: anchorId,
  });

  const replayParams = {
    ownerId: ctx.session.ownerId,
    idempotencyKey,
    route,
    requestHash,
    eventId,
    expectedVehicleId: vehicleId,
    expectedKind: "VEHICLE_CREATED",
  };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    // Serialize account-level vehicle creation & enforce bounded vehicle cap.
    await tx`
      select owner_id from laju_private.accounts
      where owner_id = ${ctx.session.ownerId}::uuid
      for update`;

    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    const [existingVehicle] = await tx`
      select vehicle_id from laju_private.vehicles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    if (existingVehicle) {
      throw new ApiError(409, "VEHICLE_EXISTS", "vehicle.already_exists");
    }

    const [countRow] = await tx`
      select count(*)::int as total from laju_private.vehicles
      where owner_id = ${ctx.session.ownerId}::uuid
        and archived_at is null`;
    if (Number(countRow.total) >= MAX_VEHICLES_PER_ACCOUNT) {
      throw new ApiError(422, "VEHICLE_LIMIT_REACHED", "vehicle.limit_reached");
    }

    await tx`
      insert into laju_private.vehicles (
        owner_id, vehicle_id, type, alias, brand, model, year,
        anchor_id, anchor_panel_m, anchor_seq, anchor_effective_at,
        estimate_m, version, event_seq
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${type},
        ${alias},
        ${brand},
        ${model},
        ${year},
        ${anchorId}::uuid,
        ${initialPanelM},
        1,
        ${observedAt.toISOString()}::timestamptz,
        ${initialPanelM},
        1,
        1
      )`;

    await tx`
      insert into laju_private.sources (
        owner_id, vehicle_id, source_id, label, activated_at
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${sourceId}::uuid,
        ${sourceLabel},
        ${observedAt.toISOString()}::timestamptz
      )`;

    const responseBody = {
      result: "ACCEPTED",
      event_id: eventId,
      vehicle_id: vehicleId,
      source_id: sourceId,
      anchor_id: anchorId,
      applied_seq: 1,
      applied_version: 1,
      estimate_after_m: initialPanelM,
    };

    await tx`
      insert into laju_private.events (
        owner_id, event_id, vehicle_id, event_seq, kind, payload_hash, response_status, result_summary
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${eventId}::uuid,
        ${vehicleId}::uuid,
        1,
        'VEHICLE_CREATED',
        ${requestHash},
        201,
        ${JSON.stringify(responseBody)}::jsonb
      )`;

    await tx`
      insert into laju_private.anchors (
        owner_id, vehicle_id, anchor_id, panel_m, covers_event_seq, effective_at, kind, event_id
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${anchorId}::uuid,
        ${initialPanelM},
        1,
        ${observedAt.toISOString()}::timestamptz,
        'REGISTRATION',
        ${eventId}::uuid
      )`;

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId,
      status: 201,
      body: responseBody,
    });

    return { status: 201, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 4. GET /v1/vehicles/{id}
export async function handleGetVehicle(ctx: HandlerContext, vehicleId: string): Promise<Response> {
  const snapshot = await runOwnerTransaction(ctx.sql, ctx.session.ownerId, async (tx) => ({
    snapshot: await loadVehicleSnapshot(tx, ctx.session.ownerId, vehicleId),
    server_time: ctx.now().toISOString(),
  }));
  return jsonResponse(200, snapshot, ctx.requestId);
}

// 5. POST /v1/vehicles/{id}/source (requires single-use SOURCE_TRANSFER reauth proof)
export async function handleTransferSource(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, [
    "event_id",
    "new_source_id",
    "source_label",
    "base_version",
    "acknowledge_pending_risk",
    "reauth_proof",
  ]);
  const eventId = requireUuid(body.event_id, "event_id");
  const newSourceId = requireUuid(body.new_source_id, "new_source_id");
  const sourceLabel = optionalString(body.source_label, "source_label", 80, true);
  const baseVersion = requireSafeInt(body.base_version, "base_version", 1, Number.MAX_SAFE_INTEGER);
  if (body.acknowledge_pending_risk !== true) {
    throw new ApiError(422, "ACK_REQUIRED", "source.acknowledge_pending_risk_required");
  }
  const reauthProof = typeof body.reauth_proof === "string" ? body.reauth_proof : "";
  if (!reauthProof) {
    throw new ApiError(403, "REAUTH_REQUIRED", "auth.reauth_required");
  }

  const route = `/v1/vehicles/${vehicleId}/source`;
  const requestHash = await sha256Hex({
    event_id: eventId,
    new_source_id: newSourceId,
    source_label: sourceLabel,
    base_version: baseVersion,
    acknowledge_pending_risk: true,
  });

  const replayParams = {
    ownerId: ctx.session.ownerId,
    idempotencyKey,
    route,
    requestHash,
    eventId,
    expectedVehicleId: vehicleId,
    expectedKind: "SOURCE_TRANSFERRED",
  };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    const vehicle = await lockActiveVehicle(tx, ctx.session.ownerId, vehicleId);

    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    const now = ctx.now();
    await consumeReauthProof(tx, {
      ownerId: ctx.session.ownerId,
      sessionId: ctx.session.sessionId,
      action: "SOURCE_TRANSFER",
      proof: reauthProof,
      now,
    });

    if (Number(vehicle.version) !== baseVersion) {
      throw new ApiError(409, "STALE_VERSION", "sync.stale_version");
    }

    const [existingSource] = await tx`
      select source_id, revoked_at from laju_private.sources
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and source_id = ${newSourceId}::uuid`;
    if (existingSource) {
      throw new ApiError(409, "SOURCE_ALREADY_USED", "source.already_used");
    }

    const [activeSource] = await tx`
      select source_id, activated_at from laju_private.sources
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and revoked_at is null`;

    const effectiveTs =
      activeSource && new Date(activeSource.activated_at).getTime() > now.getTime()
        ? toIso(activeSource.activated_at)
        : now.toISOString();

    if (activeSource) {
      await tx`
        update laju_private.sources
        set revoked_at = ${effectiveTs}::timestamptz
        where owner_id = ${ctx.session.ownerId}::uuid
          and vehicle_id = ${vehicleId}::uuid
          and source_id = ${activeSource.source_id}::uuid`;
    }

    await tx`
      insert into laju_private.sources (
        owner_id, vehicle_id, source_id, label, activated_at
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${newSourceId}::uuid,
        ${sourceLabel},
        ${effectiveTs}::timestamptz
      )`;

    const nextSeq = Number(vehicle.event_seq) + 1;
    const nextVersion = Number(vehicle.version) + 1;
    await tx`
      update laju_private.vehicles
      set event_seq = ${nextSeq}, version = ${nextVersion}
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;

    const responseBody = {
      result: "ACCEPTED",
      event_id: eventId,
      vehicle_id: vehicleId,
      revoked_source_id: activeSource?.source_id ?? null,
      active_source_id: newSourceId,
      applied_seq: nextSeq,
      applied_version: nextVersion,
      snapshot_refresh_required: true,
    };

    await tx`
      insert into laju_private.events (
        owner_id, event_id, vehicle_id, event_seq, kind, payload_hash, response_status, result_summary
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${eventId}::uuid,
        ${vehicleId}::uuid,
        ${nextSeq},
        'SOURCE_TRANSFERRED',
        ${requestHash},
        200,
        ${JSON.stringify(responseBody)}::jsonb
      )`;

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId,
      status: 200,
      body: responseBody,
    });

    return { status: 200, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 6. POST /v1/vehicles/{id}/schedule
export async function handleCreateSchedule(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, [
    "event_id",
    "cycle_id",
    "base_version",
    "mode",
    "service_panel_m",
    "service_date",
    "interval_m",
    "interval_months",
    "zone",
    "reference",
    "reference_kind",
  ]);
  const eventId = requireUuid(body.event_id, "event_id");
  const cycleId = requireUuid(body.cycle_id, "cycle_id");
  const baseVersion = requireSafeInt(body.base_version, "base_version", 1, Number.MAX_SAFE_INTEGER);
  const sched = validateScheduleFields(body);

  const route = `/v1/vehicles/${vehicleId}/schedule`;
  const requestHash = await sha256Hex({
    event_id: eventId,
    cycle_id: cycleId,
    base_version: baseVersion,
    mode: sched.mode,
    service_panel_m: sched.servicePanelM,
    service_date: sched.serviceDate,
    interval_m: sched.intervalM,
    interval_months: sched.intervalMonths,
    zone: sched.zone,
    reference: sched.reference,
    reference_kind: sched.referenceKind,
  });

  const replayParams = {
    ownerId: ctx.session.ownerId,
    idempotencyKey,
    route,
    requestHash,
    eventId,
    expectedVehicleId: vehicleId,
    expectedKind: "SCHEDULE_CREATED",
  };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    const vehicle = await lockActiveVehicle(tx, ctx.session.ownerId, vehicleId);

    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    if (Number(vehicle.version) !== baseVersion) {
      throw new ApiError(409, "STALE_VERSION", "sync.stale_version");
    }

    const [anyCycle] = await tx`
      select cycle_id from laju_private.cycles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
      limit 1`;
    if (anyCycle) {
      throw new ApiError(409, "SCHEDULE_ALREADY_EXISTS", "schedule.already_exists");
    }

    if (sched.servicePanelM !== null && sched.servicePanelM > Number(vehicle.estimate_m)) {
      throw new ApiError(422, "INVALID_SCHEDULE", "validation.service_panel_exceeds_odometer");
    }

    const now = ctx.now();
    if (sched.serviceDate !== null) {
      const maxLocalToday = localDateInZone(
        new Date(now.getTime() + MAX_FUTURE_SKEW_MS),
        sched.zone,
      );
      if (sched.serviceDate > maxLocalToday) {
        throw new ApiError(422, "INVALID_DATE", "validation.future_service_date");
      }
    }

    const [createdCycle] = await tx`
      insert into laju_private.cycles (
        owner_id, vehicle_id, cycle_id, ordinal, mode,
        service_panel_m, service_date, interval_m, interval_months,
        due_m, due_date, zone, reference, reference_kind, status
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${cycleId}::uuid,
        1,
        ${sched.mode},
        ${sched.servicePanelM},
        ${sched.serviceDate}::date,
        ${sched.intervalM},
        ${sched.intervalMonths},
        ${sched.dueM},
        ${sched.dueDate}::date,
        ${sched.zone},
        ${sched.reference},
        ${sched.referenceKind},
        'ACTIVE'
      )
      returning *`;

    const estimateM = Number(vehicle.estimate_m);
    const rem = await evaluateReminderForCycle(tx, {
      ownerId: ctx.session.ownerId,
      vehicleId,
      cycle: createdCycle as unknown as ActiveCycleRow,
      estimateM,
      now,
    });

    const nextSeq = Number(vehicle.event_seq) + 1;
    const nextVersion = Number(vehicle.version) + 1;
    await tx`
      update laju_private.vehicles
      set event_seq = ${nextSeq}, version = ${nextVersion}
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;

    const responseBody = {
      result: "ACCEPTED",
      event_id: eventId,
      vehicle_id: vehicleId,
      cycle_id: cycleId,
      mode: sched.mode,
      due_m: sched.dueM,
      due_date: sched.dueDate,
      remaining_m: sched.dueM !== null ? sched.dueM - estimateM : null,
      reminder_cycle_id: rem.reminderCycleId,
      applied_seq: nextSeq,
      applied_version: nextVersion,
      snapshot_refresh_required: true,
    };

    await tx`
      insert into laju_private.events (
        owner_id, event_id, vehicle_id, event_seq, kind, payload_hash, response_status, result_summary
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${eventId}::uuid,
        ${vehicleId}::uuid,
        ${nextSeq},
        'SCHEDULE_CREATED',
        ${requestHash},
        201,
        ${JSON.stringify(responseBody)}::jsonb
      )`;

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId,
      status: 201,
      body: responseBody,
    });

    return { status: 201, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 7. GET /v1/vehicles/{id}/trips
export async function handleListTrips(ctx: HandlerContext, vehicleId: string): Promise<Response> {
  const limit = parsePageLimit(ctx.url);
  const cursor = decodeCursor(ctx.url.searchParams.get("cursor"), ctx.session.ownerId, vehicleId);
  const fromParam = ctx.url.searchParams.get("from");
  const toParam = ctx.url.searchParams.get("to");
  const fromDate = fromParam ? requireRfc3339Utc(fromParam, "from") : null;
  const toDate = toParam ? requireRfc3339Utc(toParam, "to") : null;
  if (fromDate && toDate && fromDate.getTime() > toDate.getTime()) {
    throw new ApiError(422, "INVALID_DATE_RANGE", "validation.invalid_date_range");
  }
  const fromTs = fromDate?.toISOString() ?? null;
  const toTs = toDate?.toISOString() ?? null;

  const data = await runOwnerTransaction(ctx.sql, ctx.session.ownerId, async (tx) => {
    const [exists] = await tx`
      select vehicle_id from laju_private.vehicles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    if (!exists) throw new ApiError(404, "NOT_FOUND", "vehicle.not_found");

    const rows = await tx`
      select
        t.trip_id, t.source_id, t.cycle_id, t.anchor_id,
        t.started_at, t.ended_at, t.duration_s, t.distance_m,
        t.peak_kmh, t.accepted_points, t.gap_s, t.quality, t.filter_version,
        e.event_seq
      from laju_private.trips t
      join laju_private.events e
        on e.owner_id = t.owner_id and e.vehicle_id = t.vehicle_id and e.event_id = t.trip_id
      where t.owner_id = ${ctx.session.ownerId}::uuid
        and t.vehicle_id = ${vehicleId}::uuid
        and (${fromTs}::timestamptz is null or t.started_at >= ${fromTs}::timestamptz)
        and (${toTs}::timestamptz is null or t.started_at <= ${toTs}::timestamptz)
        and (
          ${cursor ? cursor.ts : null}::timestamptz is null
          or (t.started_at, t.trip_id) < (${cursor ? cursor.ts : null}::timestamptz, ${
      cursor ? cursor.id : null
    }::uuid)
        )
      order by t.started_at desc, t.trip_id desc
      limit ${limit + 1}`;

    const hasMore = rows.length > limit;
    const pageRows = hasMore ? rows.slice(0, limit) : rows;
    const last = pageRows[pageRows.length - 1];
    return {
      items: pageRows.map((r) => ({
        trip_id: r.trip_id,
        source_id: r.source_id,
        cycle_id: r.cycle_id,
        anchor_id: r.anchor_id,
        event_seq: Number(r.event_seq),
        started_at: toIso(r.started_at),
        ended_at: toIso(r.ended_at),
        duration_s: Number(r.duration_s),
        distance_m: Number(r.distance_m),
        average_kmh: Number((3.6 * Number(r.distance_m) / Number(r.duration_s)).toFixed(2)),
        peak_kmh: r.peak_kmh !== null ? Number(r.peak_kmh) : null,
        accepted_points: Number(r.accepted_points),
        gap_s: Number(r.gap_s),
        quality: r.quality,
        filter_version: r.filter_version,
      })),
      next_cursor: hasMore && last
        ? encodeCursor({
          o: ctx.session.ownerId,
          v: vehicleId,
          ts: toIso(last.started_at),
          id: last.trip_id,
        })
        : null,
      server_time: ctx.now().toISOString(),
    };
  });

  return jsonResponse(200, data, ctx.requestId);
}

// 8. POST /v1/vehicles/{id}/trips
export async function handleCreateTrip(ctx: HandlerContext, vehicleId: string): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, [
    "trip_id",
    "source_id",
    "cycle_id",
    "anchor_id",
    "started_at",
    "ended_at",
    "duration_s",
    "distance_m",
    "peak_kmh",
    "accepted_points",
    "gap_s",
    "quality",
    "filter_version",
  ]);
  const tripId = requireUuid(body.trip_id, "trip_id");
  const sourceId = requireUuid(body.source_id, "source_id");
  const cycleId = optionalUuid(body.cycle_id, "cycle_id");
  const anchorId = requireUuid(body.anchor_id, "anchor_id");
  const startedAt = requireRfc3339Utc(body.started_at, "started_at");
  const endedAt = requireRfc3339Utc(body.ended_at, "ended_at");
  const durationS = requireSafeInt(body.duration_s, "duration_s", 1, MAX_TRIP_DURATION_S);
  const distanceM = requireSafeInt(
    body.distance_m,
    "distance_m",
    1,
    MAX_TRIP_DISTANCE_M,
    "INVALID_DISTANCE",
  );
  const peakKmh = optionalPeakKmh(body.peak_kmh);
  const acceptedPoints = requireSafeInt(
    body.accepted_points,
    "accepted_points",
    2,
    MAX_ACCEPTED_POINTS,
  );
  const gapS = requireSafeInt(body.gap_s, "gap_s", 0, durationS);
  const quality = body.quality;
  if (quality !== "GOOD" && quality !== "PARTIAL") {
    throw new ApiError(422, "INVALID_QUALITY", "validation.invalid_quality");
  }
  const filterVersion = body.filter_version;
  if (typeof filterVersion !== "string" || !ALLOWED_FILTER_VERSIONS.has(filterVersion)) {
    throw new ApiError(422, "INVALID_FILTER_VERSION", "validation.invalid_filter_version");
  }

  // Plausibility & interval rules (SECURITY §7, TRACKING_ENGINE §10.3).
  const wallDiffSec = (endedAt.getTime() - startedAt.getTime()) / 1000;
  if (wallDiffSec <= 0 || Math.abs(wallDiffSec - durationS) >= 2) {
    throw new ApiError(422, "INVALID_DURATION", "validation.duration_mismatch");
  }
  const now = ctx.now();
  if (endedAt.getTime() > now.getTime() + MAX_FUTURE_SKEW_MS) {
    throw new ApiError(422, "INVALID_TIMESTAMP", "validation.future_timestamp");
  }
  if (distanceM > 70 * (durationS + 1) + 1) {
    throw new ApiError(422, "IMPLAUSIBLE_SPEED", "validation.implausible_speed");
  }
  if (quality === "GOOD" && gapS > 0.1 * (durationS + 1) + 1) {
    throw new ApiError(422, "INVALID_QUALITY", "validation.good_gap_exceeded");
  }

  const route = `/v1/vehicles/${vehicleId}/trips`;
  const requestHash = await sha256Hex({
    trip_id: tripId,
    source_id: sourceId,
    cycle_id: cycleId,
    anchor_id: anchorId,
    started_at: startedAt.toISOString(),
    ended_at: endedAt.toISOString(),
    duration_s: durationS,
    distance_m: distanceM,
    peak_kmh: peakKmh,
    accepted_points: acceptedPoints,
    gap_s: gapS,
    quality,
    filter_version: filterVersion,
  });

  const replayParams = {
    ownerId: ctx.session.ownerId,
    idempotencyKey,
    route,
    requestHash,
    eventId: tripId,
    expectedVehicleId: vehicleId,
    expectedKind: "TRIP",
  };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    // Dedup BEFORE stale checks (ARCHITECTURE §7.2, SECURITY §6.4).
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    const vehicle = await lockActiveVehicle(tx, ctx.session.ownerId, vehicleId);

    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    // Source authorization & active check.
    const [source] = await tx`
      select source_id, activated_at, revoked_at
      from laju_private.sources
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and source_id = ${sourceId}::uuid`;
    if (!source || source.revoked_at !== null) {
      throw new ApiError(409, "SOURCE_REVOKED", "sync.source_revoked");
    }

    // Anchor check.
    if (vehicle.anchor_id !== anchorId) {
      throw new ApiError(409, "STALE_ANCHOR", "sync.stale_anchor");
    }

    // Cycle check: null allowed only when vehicle has no active cycle.
    const [activeCycle] = await tx`
      select * from laju_private.cycles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and status = 'ACTIVE'`;
    const activeCycleId = activeCycle?.cycle_id ?? null;
    if (cycleId !== activeCycleId) {
      throw new ApiError(409, "STALE_CYCLE", "sync.review_cycle");
    }

    // Temporal guards against latest anchor effective_at and source activated_at.
    const anchorEffMs = new Date(vehicle.anchor_effective_at).getTime();
    const sourceActMs = new Date(source.activated_at).getTime();
    if (startedAt.getTime() < anchorEffMs) {
      throw new ApiError(409, "STALE_ANCHOR", "sync.trip_before_anchor");
    }
    if (startedAt.getTime() < sourceActMs) {
      throw new ApiError(409, "SOURCE_REVOKED", "sync.trip_before_source");
    }

    // Overlap check under vehicle lock: [started_at, ended_at) intersects iff s1 < e2 && e1 > s2.
    const [overlap] = await tx`
      select trip_id from laju_private.trips
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and started_at < ${endedAt.toISOString()}::timestamptz
        and ended_at > ${startedAt.toISOString()}::timestamptz
      limit 1`;
    if (overlap) {
      throw new ApiError(409, "OVERLAP", "sync.trip_overlap");
    }

    const nextEstimateM = Number(vehicle.estimate_m) + distanceM;
    if (nextEstimateM > MAX_VEHICLE_METERS) {
      throw new ApiError(422, "INVALID_DISTANCE", "validation.vehicle_total_exceeded");
    }

    const nextSeq = Number(vehicle.event_seq) + 1;
    const nextVersion = Number(vehicle.version) + 1;
    const averageKmh = Number((3.6 * distanceM / durationS).toFixed(2));

    const rem = await evaluateReminderForCycle(tx, {
      ownerId: ctx.session.ownerId,
      vehicleId,
      cycle: (activeCycle ?? null) as unknown as ActiveCycleRow | null,
      estimateM: nextEstimateM,
      now,
    });

    const responseBody = {
      result: "ACCEPTED",
      event_id: tripId,
      applied_seq: nextSeq,
      applied_version: nextVersion,
      distance_m: distanceM,
      average_kmh: averageKmh,
      estimate_after_m: nextEstimateM,
      reminder_cycle_id: rem.reminderCycleId,
      snapshot_refresh_required: true,
    };

    await tx`
      insert into laju_private.events (
        owner_id, event_id, vehicle_id, event_seq, kind, payload_hash, response_status, result_summary
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${tripId}::uuid,
        ${vehicleId}::uuid,
        ${nextSeq},
        'TRIP',
        ${requestHash},
        201,
        ${JSON.stringify(responseBody)}::jsonb
      )`;

    await tx`
      insert into laju_private.trips (
        owner_id, vehicle_id, trip_id, source_id, cycle_id, anchor_id,
        started_at, ended_at, duration_s, distance_m, peak_kmh,
        accepted_points, gap_s, quality, filter_version
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${tripId}::uuid,
        ${sourceId}::uuid,
        ${cycleId}::uuid,
        ${anchorId}::uuid,
        ${startedAt.toISOString()}::timestamptz,
        ${endedAt.toISOString()}::timestamptz,
        ${durationS},
        ${distanceM},
        ${peakKmh},
        ${acceptedPoints},
        ${gapS},
        ${quality},
        ${filterVersion}
      )`;

    await tx`
      update laju_private.vehicles
      set estimate_m = ${nextEstimateM},
          event_seq = ${nextSeq},
          version = ${nextVersion}
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId: tripId,
      status: 201,
      body: responseBody,
    });

    return { status: 201, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 9. POST /v1/vehicles/{id}/reconcile (read-only consistent REPEATABLE READ snapshot)
export async function handleReconcile(ctx: HandlerContext, vehicleId: string): Promise<Response> {
  const body = await readJsonBody(ctx.req, ["known_version", "pending_event_ids"]);
  const knownVersion = body.known_version === undefined || body.known_version === null
    ? 0
    : requireSafeInt(body.known_version, "known_version", 0, Number.MAX_SAFE_INTEGER);
  if (!Array.isArray(body.pending_event_ids) || body.pending_event_ids.length > MAX_RECONCILE_IDS) {
    throw new ApiError(422, "INVALID_PENDING_IDS", "validation.invalid_pending_ids");
  }
  const pendingIds: string[] = [];
  const seen = new Set<string>();
  for (const item of body.pending_event_ids) {
    if (!isUuid(item)) {
      throw new ApiError(422, "INVALID_PENDING_IDS", "validation.invalid_pending_ids");
    }
    const lower = item.toLowerCase();
    if (!seen.has(lower)) {
      seen.add(lower);
      pendingIds.push(lower);
    }
  }

  const data = await runOwnerTransaction(
    ctx.sql,
    ctx.session.ownerId,
    async (tx) => {
      const snapshot = await loadVehicleSnapshot(tx, ctx.session.ownerId, vehicleId);
      const foundMap = new Map<string, { applied_seq: number; payload_hash: string }>();
      if (pendingIds.length > 0) {
        const rows = await tx`
          select event_id, event_seq, payload_hash
          from laju_private.events
          where owner_id = ${ctx.session.ownerId}::uuid
            and vehicle_id = ${vehicleId}::uuid
            and event_id = any(${pendingIds}::uuid[])`;
        for (const r of rows) {
          foundMap.set(r.event_id, {
            applied_seq: Number(r.event_seq),
            payload_hash: r.payload_hash,
          });
        }
      }

      return {
        known_version: knownVersion,
        snapshot,
        membership: pendingIds.map((id) => {
          const hit = foundMap.get(id);
          return hit
            ? {
              event_id: id,
              status: "APPLIED",
              applied_seq: hit.applied_seq,
              payload_hash: hit.payload_hash,
            }
            : { event_id: id, status: "NOT_FOUND", applied_seq: null, payload_hash: null };
        }),
        server_time: ctx.now().toISOString(),
      };
    },
    { repeatableReadOnly: true },
  );

  return jsonResponse(200, data, ctx.requestId);
}

// 10. POST /v1/vehicles/{id}/reminders/evaluate
export async function handleEvaluateReminders(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, ["event_id"]);
  const eventId = optionalUuid(body.event_id, "event_id");

  const route = `/v1/vehicles/${vehicleId}/reminders/evaluate`;
  const requestHash = await sha256Hex({ event_id: eventId, action: "evaluate" });
  const replayParams = { ownerId: ctx.session.ownerId, idempotencyKey, route, requestHash };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    const vehicle = await lockActiveVehicle(tx, ctx.session.ownerId, vehicleId);
    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    const [activeCycle] = await tx`
      select * from laju_private.cycles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and status = 'ACTIVE'`;

    const now = ctx.now();
    const evalRes = await evaluateReminderForCycle(tx, {
      ownerId: ctx.session.ownerId,
      vehicleId,
      cycle: (activeCycle ?? null) as unknown as ActiveCycleRow | null,
      estimateM: Number(vehicle.estimate_m),
      now,
    });

    if (evalRes.changed) {
      await tx`
        update laju_private.vehicles
        set version = version + 1
        where owner_id = ${ctx.session.ownerId}::uuid
          and vehicle_id = ${vehicleId}::uuid`;
    }

    const snapshot = await loadVehicleSnapshot(tx, ctx.session.ownerId, vehicleId);
    const responseBody = {
      result: "EVALUATED",
      reminder_cycle_id: evalRes.reminderCycleId,
      changed: evalRes.changed,
      snapshot,
      server_time: now.toISOString(),
    };

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId: null,
      status: 200,
      body: responseBody,
    });
    return { status: 200, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 11. GET /v1/vehicles/{id}/reminders
export async function handleListReminders(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const limit = parsePageLimit(ctx.url);
  const cursor = decodeCursor(ctx.url.searchParams.get("cursor"), ctx.session.ownerId, vehicleId);

  const data = await runOwnerTransaction(ctx.sql, ctx.session.ownerId, async (tx) => {
    const [exists] = await tx`
      select vehicle_id from laju_private.vehicles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    if (!exists) throw new ApiError(404, "NOT_FOUND", "vehicle.not_found");

    const [active] = await tx`
      select cycle_id, reason_mask, trigger_m, trigger_date, created_at, read_at, closed_at
      from laju_private.reminders
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and closed_at is null
      limit 1`;

    const closedRows = cursor
      ? await tx`
          select cycle_id, reason_mask, trigger_m, trigger_date, created_at, read_at, closed_at
          from laju_private.reminders
          where owner_id = ${ctx.session.ownerId}::uuid
            and vehicle_id = ${vehicleId}::uuid
            and closed_at is not null
            and (closed_at, cycle_id) < (${cursor.ts}::timestamptz, ${cursor.id}::uuid)
          order by closed_at desc, cycle_id desc
          limit ${limit + 1}`
      : await tx`
          select cycle_id, reason_mask, trigger_m, trigger_date, created_at, read_at, closed_at
          from laju_private.reminders
          where owner_id = ${ctx.session.ownerId}::uuid
            and vehicle_id = ${vehicleId}::uuid
            and closed_at is not null
          order by closed_at desc, cycle_id desc
          limit ${limit + 1}`;

    const hasMore = closedRows.length > limit;
    const pageRows = hasMore ? closedRows.slice(0, limit) : closedRows;
    const last = pageRows[pageRows.length - 1];
    const mapRow = (r: Record<string, unknown>) => ({
      cycle_id: r.cycle_id,
      state: r.closed_at ? "CLOSED" : "ACTIVE",
      reason_mask: Number(r.reason_mask),
      trigger_m: r.trigger_m !== null ? Number(r.trigger_m) : null,
      trigger_date: toDateOnly(r.trigger_date),
      created_at: toIso(r.created_at),
      read_at: r.read_at ? toIso(r.read_at) : null,
      closed_at: r.closed_at ? toIso(r.closed_at) : null,
    });

    return {
      active: active ? mapRow(active) : null,
      closed: pageRows.map(mapRow),
      next_cursor: hasMore && last
        ? encodeCursor({
          o: ctx.session.ownerId,
          v: vehicleId,
          ts: toIso(last.closed_at),
          id: last.cycle_id,
        })
        : null,
      server_time: ctx.now().toISOString(),
    };
  });

  return jsonResponse(200, data, ctx.requestId);
}

// 12. POST /v1/vehicles/{id}/reminders/{cycle_id}/read
export async function handleMarkReminderRead(
  ctx: HandlerContext,
  vehicleId: string,
  cycleId: string,
): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, ["event_id"]);
  const eventId = requireUuid(body.event_id, "event_id");

  const route = `/v1/vehicles/${vehicleId}/reminders/${cycleId}/read`;
  const requestHash = await sha256Hex({ event_id: eventId, cycle_id: cycleId });
  const replayParams = { ownerId: ctx.session.ownerId, idempotencyKey, route, requestHash };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    const vehicle = await lockActiveVehicle(tx, ctx.session.ownerId, vehicleId);
    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    const [rem] = await tx`
      select cycle_id, read_at, closed_at
      from laju_private.reminders
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and cycle_id = ${cycleId}::uuid`;
    if (!rem) {
      throw new ApiError(404, "NOT_FOUND", "reminder.not_found");
    }

    const now = ctx.now();
    let readAtIso: string;
    let appliedVersion = Number(vehicle.version);
    if (rem.read_at === null) {
      readAtIso = now.toISOString();
      await tx`
        update laju_private.reminders
        set read_at = ${readAtIso}::timestamptz
        where owner_id = ${ctx.session.ownerId}::uuid
          and vehicle_id = ${vehicleId}::uuid
          and cycle_id = ${cycleId}::uuid`;
      appliedVersion += 1;
      await tx`
        update laju_private.vehicles
        set version = ${appliedVersion}
        where owner_id = ${ctx.session.ownerId}::uuid
          and vehicle_id = ${vehicleId}::uuid`;
    } else {
      readAtIso = toIso(rem.read_at);
    }

    const responseBody = {
      result: "READ",
      cycle_id: cycleId,
      state: rem.closed_at ? "CLOSED" : "ACTIVE",
      read_at: readAtIso,
      applied_version: appliedVersion,
    };

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId: null,
      status: 200,
      body: responseBody,
    });
    return { status: 200, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 13. GET /v1/vehicles/{id}/services
export async function handleListServices(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const limit = parsePageLimit(ctx.url);
  const cursor = decodeCursor(ctx.url.searchParams.get("cursor"), ctx.session.ownerId, vehicleId);

  const data = await runOwnerTransaction(ctx.sql, ctx.session.ownerId, async (tx) => {
    const [exists] = await tx`
      select vehicle_id from laju_private.vehicles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    if (!exists) throw new ApiError(404, "NOT_FOUND", "vehicle.not_found");

    const rows = cursor
      ? await tx`
          select
            s.service_id, s.closed_cycle_id, s.new_cycle_id, s.anchor_id,
            s.service_date, s.observed_at, s.panel_m, s.before_m,
            s.work_type, s.notes, e.event_seq, c.due_m as next_due_m, c.due_date as next_due_date
          from laju_private.services s
          join laju_private.events e
            on e.owner_id = s.owner_id and e.vehicle_id = s.vehicle_id and e.event_id = s.service_id
          join laju_private.cycles c
            on c.owner_id = s.owner_id and c.vehicle_id = s.vehicle_id and c.cycle_id = s.new_cycle_id
          where s.owner_id = ${ctx.session.ownerId}::uuid
            and s.vehicle_id = ${vehicleId}::uuid
            and (s.observed_at, s.service_id) < (${cursor.ts}::timestamptz, ${cursor.id}::uuid)
          order by s.observed_at desc, s.service_id desc
          limit ${limit + 1}`
      : await tx`
          select
            s.service_id, s.closed_cycle_id, s.new_cycle_id, s.anchor_id,
            s.service_date, s.observed_at, s.panel_m, s.before_m,
            s.work_type, s.notes, e.event_seq, c.due_m as next_due_m, c.due_date as next_due_date
          from laju_private.services s
          join laju_private.events e
            on e.owner_id = s.owner_id and e.vehicle_id = s.vehicle_id and e.event_id = s.service_id
          join laju_private.cycles c
            on c.owner_id = s.owner_id and c.vehicle_id = s.vehicle_id and c.cycle_id = s.new_cycle_id
          where s.owner_id = ${ctx.session.ownerId}::uuid
            and s.vehicle_id = ${vehicleId}::uuid
          order by s.observed_at desc, s.service_id desc
          limit ${limit + 1}`;

    const hasMore = rows.length > limit;
    const pageRows = hasMore ? rows.slice(0, limit) : rows;
    const last = pageRows[pageRows.length - 1];
    return {
      items: pageRows.map((r) => ({
        service_id: r.service_id,
        event_seq: Number(r.event_seq),
        closed_cycle_id: r.closed_cycle_id,
        new_cycle_id: r.new_cycle_id,
        anchor_id: r.anchor_id,
        service_date: toDateOnly(r.service_date),
        observed_at: toIso(r.observed_at),
        panel_m: Number(r.panel_m),
        before_m: Number(r.before_m),
        delta_m: Number(r.panel_m) - Number(r.before_m),
        work_type: r.work_type,
        notes: r.notes,
        next_due_m: r.next_due_m !== null ? Number(r.next_due_m) : null,
        next_due_date: toDateOnly(r.next_due_date),
      })),
      next_cursor: hasMore && last
        ? encodeCursor({
          o: ctx.session.ownerId,
          v: vehicleId,
          ts: toIso(last.observed_at),
          id: last.service_id,
        })
        : null,
      server_time: ctx.now().toISOString(),
    };
  });

  return jsonResponse(200, data, ctx.requestId);
}

// 14. POST /v1/vehicles/{id}/services
export async function handleCreateService(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, [
    "service_id",
    "cycle_id",
    "new_cycle_id",
    "anchor_id",
    "base_version",
    "panel_m",
    "observed_at",
    "service_date",
    "work_type",
    "notes",
    "next_mode",
    "next_interval_m",
    "next_interval_months",
    "next_zone",
    "next_reference",
    "next_reference_kind",
  ]);
  const serviceId = requireUuid(body.service_id, "service_id");
  const cycleId = requireUuid(body.cycle_id, "cycle_id");
  const newCycleId = requireUuid(body.new_cycle_id, "new_cycle_id");
  if (cycleId === newCycleId) {
    throw new ApiError(422, "INVALID_CYCLE", "validation.cycle_ids_must_differ");
  }
  const anchorId = optionalUuid(body.anchor_id, "anchor_id") ?? serviceId;
  const baseVersion = requireSafeInt(body.base_version, "base_version", 1, Number.MAX_SAFE_INTEGER);
  const panelM = requireSafeInt(body.panel_m, "panel_m", 0, MAX_VEHICLE_METERS, "INVALID_DISTANCE");
  const observedAt = requireRfc3339Utc(body.observed_at, "observed_at");
  const serviceDate = requireDateOnly(body.service_date, "service_date");
  const workType = requireString(body.work_type, "work_type", 1, 120);
  const notes = optionalString(body.notes, "notes", 1000, true);

  const now = ctx.now();
  if (observedAt.getTime() > now.getTime() + MAX_FUTURE_SKEW_MS) {
    throw new ApiError(422, "INVALID_TIMESTAMP", "validation.future_timestamp");
  }

  const route = `/v1/vehicles/${vehicleId}/services`;
  const requestHash = await sha256Hex({
    service_id: serviceId,
    cycle_id: cycleId,
    new_cycle_id: newCycleId,
    anchor_id: anchorId,
    base_version: baseVersion,
    panel_m: panelM,
    observed_at: observedAt.toISOString(),
    service_date: serviceDate,
    work_type: workType,
    notes,
    next_mode: body.next_mode ?? null,
    next_interval_m: body.next_interval_m ?? null,
    next_interval_months: body.next_interval_months ?? null,
    next_zone: body.next_zone ?? null,
    next_reference: body.next_reference ?? null,
    next_reference_kind: body.next_reference_kind ?? null,
  });

  const replayParams = {
    ownerId: ctx.session.ownerId,
    idempotencyKey,
    route,
    requestHash,
    eventId: serviceId,
    expectedVehicleId: vehicleId,
    expectedKind: "SERVICE",
  };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    const vehicle = await lockActiveVehicle(tx, ctx.session.ownerId, vehicleId);

    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    if (Number(vehicle.version) !== baseVersion) {
      throw new ApiError(409, "STALE_VERSION", "sync.stale_version");
    }

    const [activeCycle] = await tx`
      select * from laju_private.cycles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and status = 'ACTIVE'`;
    if (!activeCycle || activeCycle.cycle_id !== cycleId) {
      throw new ApiError(409, "STALE_CYCLE", "sync.review_cycle");
    }

    // Physical panel cannot move backwards below last confirmed physical anchor (PRD §7.6).
    if (panelM < Number(vehicle.anchor_panel_m)) {
      throw new ApiError(422, "INVALID_PANEL", "validation.panel_below_anchor");
    }

    // Backdated panel check against latest accepted trip & anchor (ARCHITECTURE §7.2).
    const [latestTrip] = await tx`
      select max(ended_at) as last_end
      from laju_private.trips
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    if (latestTrip?.last_end && observedAt.getTime() < new Date(latestTrip.last_end).getTime()) {
      throw new ApiError(409, "STALE_ANCHOR", "sync.service_precedes_accepted_trip");
    }
    if (observedAt.getTime() < new Date(vehicle.anchor_effective_at).getTime()) {
      throw new ApiError(409, "STALE_ANCHOR", "sync.service_precedes_anchor");
    }

    const nextZone = body.next_zone !== undefined && body.next_zone !== null
      ? requireIanaZone(body.next_zone)
      : activeCycle.zone;
    const maxLocalToday = localDateInZone(new Date(now.getTime() + MAX_FUTURE_SKEW_MS), nextZone);
    if (serviceDate > maxLocalToday) {
      throw new ApiError(422, "INVALID_DATE", "validation.future_service_date");
    }

    // PRD §8.2: service_date cannot precede previous confirmed service (even on DISTANCE-only cycles).
    const [lastServiceRow] = await tx`
      select max(service_date) as last_service_date
      from laju_private.services
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    const prevCycleDate = toDateOnly(activeCycle.service_date);
    const prevHistoryDate = toDateOnly(lastServiceRow?.last_service_date);
    const minServiceDate = prevCycleDate && prevHistoryDate
      ? (prevCycleDate > prevHistoryDate ? prevCycleDate : prevHistoryDate)
      : (prevCycleDate ?? prevHistoryDate);
    if (minServiceDate && serviceDate < minServiceDate) {
      throw new ApiError(422, "INVALID_DATE", "validation.service_date_before_previous");
    }

    const nextMode = (body.next_mode ?? activeCycle.mode) as "DISTANCE" | "TIME" | "COMBINED";
    const nextSched = validateScheduleFields({
      mode: nextMode,
      zone: nextZone,
      service_panel_m: nextMode === "TIME" ? undefined : panelM,
      service_date: nextMode === "DISTANCE" ? undefined : serviceDate,
      interval_m: nextMode === "TIME" ? undefined : (
        body.next_interval_m ??
          (activeCycle.interval_m !== null ? Number(activeCycle.interval_m) : undefined)
      ),
      interval_months: nextMode === "DISTANCE"
        ? undefined
        : (body.next_interval_months ?? activeCycle.interval_months ?? undefined),
      reference: body.next_reference !== undefined ? body.next_reference : activeCycle.reference,
      reference_kind: body.next_reference_kind !== undefined
        ? body.next_reference_kind
        : activeCycle.reference_kind,
    });

    const closedAtIso = now.toISOString();
    await tx`
      update laju_private.cycles
      set status = 'CLOSED', closed_at = ${closedAtIso}::timestamptz
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and cycle_id = ${cycleId}::uuid`;

    await tx`
      update laju_private.reminders
      set closed_at = ${closedAtIso}::timestamptz
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and cycle_id = ${cycleId}::uuid
        and closed_at is null`;

    const nextOrdinal = Number(activeCycle.ordinal) + 1;
    const [newCycle] = await tx`
      insert into laju_private.cycles (
        owner_id, vehicle_id, cycle_id, ordinal, mode,
        service_panel_m, service_date, interval_m, interval_months,
        due_m, due_date, zone, reference, reference_kind, status
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${newCycleId}::uuid,
        ${nextOrdinal},
        ${nextSched.mode},
        ${nextSched.servicePanelM},
        ${nextSched.serviceDate}::date,
        ${nextSched.intervalM},
        ${nextSched.intervalMonths},
        ${nextSched.dueM},
        ${nextSched.dueDate}::date,
        ${nextSched.zone},
        ${nextSched.reference},
        ${nextSched.referenceKind},
        'ACTIVE'
      )
      returning *`;

    const beforeM = Number(vehicle.estimate_m);
    const nextSeq = Number(vehicle.event_seq) + 1;
    const nextVersion = Number(vehicle.version) + 1;

    const rem = await evaluateReminderForCycle(tx, {
      ownerId: ctx.session.ownerId,
      vehicleId,
      cycle: newCycle as unknown as ActiveCycleRow,
      estimateM: panelM,
      now,
    });

    const responseBody = {
      result: "ACCEPTED",
      event_id: serviceId,
      closed_cycle_id: cycleId,
      new_cycle_id: newCycleId,
      anchor_id: anchorId,
      applied_seq: nextSeq,
      applied_version: nextVersion,
      before_m: beforeM,
      panel_m: panelM,
      delta_m: panelM - beforeM,
      estimate_after_m: panelM,
      next_due_m: nextSched.dueM,
      next_due_date: nextSched.dueDate,
      reminder_cycle_id: rem.reminderCycleId,
      snapshot_refresh_required: true,
    };

    await tx`
      insert into laju_private.events (
        owner_id, event_id, vehicle_id, event_seq, kind, payload_hash, response_status, result_summary
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${serviceId}::uuid,
        ${vehicleId}::uuid,
        ${nextSeq},
        'SERVICE',
        ${requestHash},
        201,
        ${JSON.stringify(responseBody)}::jsonb
      )`;

    await tx`
      insert into laju_private.anchors (
        owner_id, vehicle_id, anchor_id, panel_m, covers_event_seq, effective_at, kind, event_id
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${anchorId}::uuid,
        ${panelM},
        ${nextSeq},
        ${observedAt.toISOString()}::timestamptz,
        'SERVICE',
        ${serviceId}::uuid
      )`;

    await tx`
      insert into laju_private.services (
        owner_id, vehicle_id, service_id, closed_cycle_id, new_cycle_id, anchor_id,
        service_date, observed_at, panel_m, before_m, work_type, notes
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${serviceId}::uuid,
        ${cycleId}::uuid,
        ${newCycleId}::uuid,
        ${anchorId}::uuid,
        ${serviceDate}::date,
        ${observedAt.toISOString()}::timestamptz,
        ${panelM},
        ${beforeM},
        ${workType},
        ${notes}
      )`;

    await tx`
      update laju_private.vehicles
      set anchor_id = ${anchorId}::uuid,
          anchor_panel_m = ${panelM},
          anchor_seq = ${nextSeq},
          anchor_effective_at = ${observedAt.toISOString()}::timestamptz,
          estimate_m = ${panelM},
          event_seq = ${nextSeq},
          version = ${nextVersion}
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId: serviceId,
      status: 201,
      body: responseBody,
    });

    return { status: 201, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 15. GET /v1/vehicles/{id}/adjustments
export async function handleListAdjustments(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const limit = parsePageLimit(ctx.url);
  const cursor = decodeCursor(ctx.url.searchParams.get("cursor"), ctx.session.ownerId, vehicleId);

  const data = await runOwnerTransaction(ctx.sql, ctx.session.ownerId, async (tx) => {
    const [exists] = await tx`
      select vehicle_id from laju_private.vehicles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    if (!exists) throw new ApiError(404, "NOT_FOUND", "vehicle.not_found");

    const rows = cursor
      ? await tx`
          select
            a.adjustment_id, a.anchor_id, a.before_m, a.after_m,
            a.observed_at, a.reason, e.event_seq
          from laju_private.adjustments a
          join laju_private.events e
            on e.owner_id = a.owner_id and e.vehicle_id = a.vehicle_id and e.event_id = a.adjustment_id
          where a.owner_id = ${ctx.session.ownerId}::uuid
            and a.vehicle_id = ${vehicleId}::uuid
            and (a.observed_at, a.adjustment_id) < (${cursor.ts}::timestamptz, ${cursor.id}::uuid)
          order by a.observed_at desc, a.adjustment_id desc
          limit ${limit + 1}`
      : await tx`
          select
            a.adjustment_id, a.anchor_id, a.before_m, a.after_m,
            a.observed_at, a.reason, e.event_seq
          from laju_private.adjustments a
          join laju_private.events e
            on e.owner_id = a.owner_id and e.vehicle_id = a.vehicle_id and e.event_id = a.adjustment_id
          where a.owner_id = ${ctx.session.ownerId}::uuid
            and a.vehicle_id = ${vehicleId}::uuid
          order by a.observed_at desc, a.adjustment_id desc
          limit ${limit + 1}`;

    const hasMore = rows.length > limit;
    const pageRows = hasMore ? rows.slice(0, limit) : rows;
    const last = pageRows[pageRows.length - 1];
    return {
      items: pageRows.map((r) => ({
        adjustment_id: r.adjustment_id,
        event_seq: Number(r.event_seq),
        anchor_id: r.anchor_id,
        before_m: Number(r.before_m),
        after_m: Number(r.after_m),
        delta_m: Number(r.after_m) - Number(r.before_m),
        observed_at: toIso(r.observed_at),
        reason: r.reason,
      })),
      next_cursor: hasMore && last
        ? encodeCursor({
          o: ctx.session.ownerId,
          v: vehicleId,
          ts: toIso(last.observed_at),
          id: last.adjustment_id,
        })
        : null,
      server_time: ctx.now().toISOString(),
    };
  });

  return jsonResponse(200, data, ctx.requestId);
}

// 16. POST /v1/vehicles/{id}/adjustments
export async function handleCreateAdjustment(
  ctx: HandlerContext,
  vehicleId: string,
): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, [
    "adjustment_id",
    "anchor_id",
    "base_version",
    "panel_m",
    "observed_at",
    "reason",
  ]);
  const adjustmentId = requireUuid(body.adjustment_id, "adjustment_id");
  const anchorId = requireUuid(body.anchor_id, "anchor_id");
  const baseVersion = requireSafeInt(body.base_version, "base_version", 1, Number.MAX_SAFE_INTEGER);
  const panelM = requireSafeInt(body.panel_m, "panel_m", 0, MAX_VEHICLE_METERS, "INVALID_DISTANCE");
  const observedAt = requireRfc3339Utc(body.observed_at, "observed_at");
  const reason = requireString(body.reason, "reason", 1, 500);

  const now = ctx.now();
  if (observedAt.getTime() > now.getTime() + MAX_FUTURE_SKEW_MS) {
    throw new ApiError(422, "INVALID_TIMESTAMP", "validation.future_timestamp");
  }

  const route = `/v1/vehicles/${vehicleId}/adjustments`;
  const requestHash = await sha256Hex({
    adjustment_id: adjustmentId,
    anchor_id: anchorId,
    base_version: baseVersion,
    panel_m: panelM,
    observed_at: observedAt.toISOString(),
    reason,
  });

  const replayParams = {
    ownerId: ctx.session.ownerId,
    idempotencyKey,
    route,
    requestHash,
    eventId: adjustmentId,
    expectedVehicleId: vehicleId,
    expectedKind: "ADJUSTMENT",
  };

  const outcome = await runIdempotentMutation(ctx.sql, replayParams, async (tx) => {
    const replay = await lookupIdempotentReplay(tx, replayParams);
    if (replay) return replay;

    const vehicle = await lockActiveVehicle(tx, ctx.session.ownerId, vehicleId);

    const recheck = await lookupIdempotentReplay(tx, replayParams);
    if (recheck) return recheck;

    if (Number(vehicle.version) !== baseVersion) {
      throw new ApiError(409, "STALE_VERSION", "sync.stale_version");
    }

    // FX06 & PRD §7.6: reject panel below last confirmed physical anchor.
    if (panelM < Number(vehicle.anchor_panel_m)) {
      throw new ApiError(422, "INVALID_PANEL", "validation.panel_below_anchor");
    }

    const [latestTrip] = await tx`
      select max(ended_at) as last_end
      from laju_private.trips
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;
    if (latestTrip?.last_end && observedAt.getTime() < new Date(latestTrip.last_end).getTime()) {
      throw new ApiError(409, "STALE_ANCHOR", "sync.adjustment_precedes_accepted_trip");
    }
    if (observedAt.getTime() < new Date(vehicle.anchor_effective_at).getTime()) {
      throw new ApiError(409, "STALE_ANCHOR", "sync.adjustment_precedes_anchor");
    }

    const [activeCycle] = await tx`
      select * from laju_private.cycles
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid
        and status = 'ACTIVE'`;

    const beforeM = Number(vehicle.estimate_m);
    const nextSeq = Number(vehicle.event_seq) + 1;
    const nextVersion = Number(vehicle.version) + 1;

    // Never closes existing confirmed reminder even if estimate decreased; may trigger if increased.
    const rem = await evaluateReminderForCycle(tx, {
      ownerId: ctx.session.ownerId,
      vehicleId,
      cycle: (activeCycle ?? null) as unknown as ActiveCycleRow | null,
      estimateM: panelM,
      now,
    });

    const responseBody = {
      result: "ACCEPTED",
      event_id: adjustmentId,
      anchor_id: anchorId,
      applied_seq: nextSeq,
      applied_version: nextVersion,
      before_m: beforeM,
      after_m: panelM,
      delta_m: panelM - beforeM,
      due_m: activeCycle?.due_m !== null && activeCycle?.due_m !== undefined
        ? Number(activeCycle.due_m)
        : null,
      reminder_cycle_id: rem.reminderCycleId,
      snapshot_refresh_required: true,
    };

    await tx`
      insert into laju_private.events (
        owner_id, event_id, vehicle_id, event_seq, kind, payload_hash, response_status, result_summary
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${adjustmentId}::uuid,
        ${vehicleId}::uuid,
        ${nextSeq},
        'ADJUSTMENT',
        ${requestHash},
        201,
        ${JSON.stringify(responseBody)}::jsonb
      )`;

    await tx`
      insert into laju_private.anchors (
        owner_id, vehicle_id, anchor_id, panel_m, covers_event_seq, effective_at, kind, event_id
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${anchorId}::uuid,
        ${panelM},
        ${nextSeq},
        ${observedAt.toISOString()}::timestamptz,
        'ADJUSTMENT',
        ${adjustmentId}::uuid
      )`;

    await tx`
      insert into laju_private.adjustments (
        owner_id, vehicle_id, adjustment_id, anchor_id, before_m, after_m, observed_at, reason
      ) values (
        ${ctx.session.ownerId}::uuid,
        ${vehicleId}::uuid,
        ${adjustmentId}::uuid,
        ${anchorId}::uuid,
        ${beforeM},
        ${panelM},
        ${observedAt.toISOString()}::timestamptz,
        ${reason}
      )`;

    await tx`
      update laju_private.vehicles
      set anchor_id = ${anchorId}::uuid,
          anchor_panel_m = ${panelM},
          anchor_seq = ${nextSeq},
          anchor_effective_at = ${observedAt.toISOString()}::timestamptz,
          estimate_m = ${panelM},
          event_seq = ${nextSeq},
          version = ${nextVersion}
      where owner_id = ${ctx.session.ownerId}::uuid
        and vehicle_id = ${vehicleId}::uuid`;

    await saveReceipt(tx, {
      ownerId: ctx.session.ownerId,
      idempotencyKey,
      route,
      requestHash,
      eventId: adjustmentId,
      status: 201,
      body: responseBody,
    });

    return { status: 201, body: responseBody };
  });

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 17. POST /v1/account/deletion (requires single-use ACCOUNT_DELETION reauth proof)
export async function handleRequestAccountDeletion(ctx: HandlerContext): Promise<Response> {
  const idempotencyKey = requireIdempotencyKey(ctx.req);
  const body = await readJsonBody(ctx.req, ["deletion_id", "confirmation", "reauth_proof"]);
  const deletionId = requireUuid(body.deletion_id, "deletion_id");
  if (body.confirmation !== "DELETE_MY_ACCOUNT") {
    throw new ApiError(422, "CONFIRMATION_REQUIRED", "account.deletion_confirmation_required");
  }
  const reauthProof = typeof body.reauth_proof === "string" ? body.reauth_proof : "";
  if (!reauthProof) {
    throw new ApiError(403, "REAUTH_REQUIRED", "auth.reauth_required");
  }

  const route = "/v1/account/deletion";
  const requestHash = await sha256Hex({
    deletion_id: deletionId,
    confirmation: "DELETE_MY_ACCOUNT",
  });
  const replayParams = { ownerId: ctx.session.ownerId, idempotencyKey, route, requestHash };

  const outcome = await runIdempotentMutation(
    ctx.sql,
    replayParams,
    async (tx, accountStatus) => {
      const replay = await lookupIdempotentReplay(tx, replayParams);
      if (replay) return replay;

      // Lock account row before any vehicle locks (ARCHITECTURE §7.2).
      await tx`
        select owner_id from laju_private.accounts
        where owner_id = ${ctx.session.ownerId}::uuid
        for update`;

      const recheck = await lookupIdempotentReplay(tx, replayParams);
      if (recheck) return recheck;

      const [existing] = await tx`
        select deletion_id, status, requested_at, updated_at
        from laju_private.account_deletions
        where owner_id = ${ctx.session.ownerId}::uuid`;

      if (existing) {
        if (existing.deletion_id !== deletionId) {
          throw new ApiError(409, "DELETION_ALREADY_REQUESTED", "account.deletion_in_progress");
        }
        const existingBody = {
          deletion_id: existing.deletion_id,
          status: existing.status,
          requested_at: toIso(existing.requested_at),
          updated_at: toIso(existing.updated_at),
          business_access_blocked: true,
        };
        await saveReceipt(tx, {
          ownerId: ctx.session.ownerId,
          idempotencyKey,
          route,
          requestHash,
          eventId: null,
          status: 202,
          body: existingBody,
        });
        return { status: 202, body: existingBody };
      }

      if (accountStatus === "DELETING") {
        throw new ApiError(409, "DELETION_ALREADY_REQUESTED", "account.deletion_in_progress");
      }

      await consumeReauthProof(tx, {
        ownerId: ctx.session.ownerId,
        sessionId: ctx.session.sessionId,
        action: "ACCOUNT_DELETION",
        proof: reauthProof,
        now: ctx.now(),
      });

      await tx`
        update laju_private.accounts
        set status = 'DELETING'
        where owner_id = ${ctx.session.ownerId}::uuid`;

      const [inserted] = await tx`
        insert into laju_private.account_deletions (owner_id, deletion_id, status)
        values (${ctx.session.ownerId}::uuid, ${deletionId}::uuid, 'PENDING')
        returning deletion_id, status, requested_at, updated_at`;

      const responseBody = {
        deletion_id: inserted.deletion_id,
        status: inserted.status,
        requested_at: toIso(inserted.requested_at),
        updated_at: toIso(inserted.updated_at),
        business_access_blocked: true,
      };

      await saveReceipt(tx, {
        ownerId: ctx.session.ownerId,
        idempotencyKey,
        route,
        requestHash,
        eventId: null,
        status: 202,
        body: responseBody,
      });
      return { status: 202, body: responseBody };
    },
    { allowDeleting: true },
  );

  return jsonResponse(outcome.status, outcome.body, ctx.requestId);
}

// 18. GET /v1/account/deletion (readable even while DELETING per SECURITY §5.3 & §11)
export async function handleGetAccountDeletion(ctx: HandlerContext): Promise<Response> {
  const data = await runOwnerTransaction(
    ctx.sql,
    ctx.session.ownerId,
    async (tx, accountStatus) => {
      const [row] = await tx`
        select deletion_id, status, requested_at, updated_at
        from laju_private.account_deletions
        where owner_id = ${ctx.session.ownerId}::uuid`;
      return {
        account_status: accountStatus,
        deletion_id: row?.deletion_id ?? null,
        status: row?.status ?? "NONE",
        requested_at: row ? toIso(row.requested_at) : null,
        updated_at: row ? toIso(row.updated_at) : null,
        server_time: ctx.now().toISOString(),
      };
    },
    { allowDeleting: true },
  );

  return jsonResponse(200, data, ctx.requestId);
}
