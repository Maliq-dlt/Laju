import assert from "node:assert/strict";
import postgres from "postgres";
import { localStack } from "./local.ts";
import { createApiHandler, type OperationalLogEntry } from "../functions/api-v1/index.ts";

const FIXTURE = JSON.parse(
  await Deno.readTextFile(new URL("../../contracts/fixtures/maintenance.json", import.meta.url)),
);

async function applyMigrations(admin: postgres.Sql) {
  const m0 = await Deno.readTextFile(
    new URL("../migrations/20261214000000_accounts.sql", import.meta.url),
  );
  const m1 = await Deno.readTextFile(
    new URL("../migrations/20261214000001_laju_core.sql", import.meta.url),
  );
  const m2 = await Deno.readTextFile(
    new URL("../migrations/20261215000000_account_purge.sql", import.meta.url),
  );
  await admin.unsafe(m0);
  await admin.unsafe(m1);
  await admin.unsafe(m2);
}

Deno.test("R3 • LAJU API v1 business invariants, FX01-FX11, reauth, concurrency and security", async (t) => {
  await using stack = await localStack();
  const { admin, sign, issuer } = stack;
  const nowSec = Math.floor(Date.now() / 1000);
  const operator = await sign({
    role: "service_role",
    aud: "authenticated",
    iss: issuer,
    iat: nowSec,
    exp: nowSec + 300,
  });

  async function authApi(path: string, body: object, token?: string) {
    const res = await fetch(issuer + path, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        ...(token && { Authorization: "Bearer " + token }),
      },
      body: JSON.stringify(body),
      redirect: "error",
      signal: AbortSignal.timeout(5000),
    });
    const doc = await res.json();
    if (!res.ok) throw Error(`${path} ${res.status} ${JSON.stringify(doc)}`);
    return doc;
  }

  async function createUser() {
    const email = crypto.randomUUID() + "@example.com";
    const password = crypto.randomUUID();
    const { id } = await authApi(
      "/admin/users",
      { email, password, email_confirm: true, role: "authenticated" },
      operator,
    );
    const { access_token } = await authApi("/token?grant_type=password", { email, password });
    return { id: id as string, email, password, bearer: "Bearer " + access_token };
  }

  const userA = await createUser();
  const userB = await createUser();

  const runtimePassword = crypto.randomUUID();
  await admin.unsafe(
    `create role laju_runtime login noinherit password '${runtimePassword}'`,
  );
  await applyMigrations(admin);
  await admin`insert into laju_private.accounts (owner_id) values (${userA.id}), (${userB.id})`;

  const runtimeSql = postgres({
    ...stack.options,
    max: 6,
    user: "laju_runtime",
    password: runtimePassword,
  });
  await using _close = { [Symbol.asyncDispose]: () => runtimeSql.end({ timeout: 2 }) };

  let fakeNow = new Date("2026-12-14T02:00:00Z");
  const logs: OperationalLogEntry[] = [];
  const api = createApiHandler({
    sql: runtimeSql,
    authIssuer: issuer,
    now: () => fakeNow,
    onLog: (entry) => logs.push(entry),
    quotaOverrides: {
      read: { endpointClass: "read", limit: 500, windowSeconds: 60 },
      write: { endpointClass: "write", limit: 500, windowSeconds: 60 },
      trip: { endpointClass: "trip", limit: 500, windowSeconds: 60 },
      reconcile: { endpointClass: "reconcile", limit: 500, windowSeconds: 60 },
      source_transfer: { endpointClass: "source_transfer", limit: 50, windowSeconds: 900 },
      account_deletion: { endpointClass: "account_deletion", limit: 50, windowSeconds: 900 },
      reauth: { endpointClass: "reauth", limit: 50, windowSeconds: 900 },
    },
  });

  async function callApi(
    method: "GET" | "POST",
    path: string,
    bearer: string,
    body?: unknown,
    idempotencyKey?: string,
    handler = api,
  ) {
    const headers = new Headers({ Authorization: bearer });
    if (body !== undefined) headers.set("Content-Type", "application/json");
    if (idempotencyKey) headers.set("Idempotency-Key", idempotencyKey);
    const req = new Request("https://api.laju.local" + path, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
    const res = await handler(req);
    const json = await res.json();
    return { status: res.status, headers: res.headers, json };
  }

  async function getReauthProof(
    user: { bearer: string; password: string },
    action: "SOURCE_TRANSFER" | "ACCOUNT_DELETION",
  ) {
    const r = await callApi("POST", "/v1/auth/reauth", user.bearer, {
      action,
      password: user.password,
    });
    assert.equal(r.status, 201);
    return r.json.reauth_proof as string;
  }

  const motorId = FIXTURE.motor.vehicle_id as string;
  const carId = FIXTURE.car.vehicle_id as string;
  const sourceId = FIXTURE.trip.source_id as string;
  const cycleId = FIXTURE.trip.cycle_id as string;
  const anchorId = FIXTURE.trip.anchor_id as string;
  const tripId = FIXTURE.trip.trip_id as string;
  const carSourceId = crypto.randomUUID();
  const carAnchorId = crypto.randomUUID();

  await t.step("F01 • GET /v1/me returns verified owner and schema v1", async () => {
    const r = await callApi("GET", "/v1/me", userA.bearer);
    assert.equal(r.status, 200);
    assert.equal(r.headers.get("Cache-Control"), "no-store");
    assert.equal(r.json.owner_id, userA.id);
    assert.equal(r.json.account_status, "ACTIVE");
    assert.equal(r.json.api_version, "v1");
    assert.equal(r.json.schema_version, 1);
  });

  await t.step("Routing • gateway mount prefixes reach the same route", async () => {
    for (const path of ["/api-v1/v1/me", "/functions/v1/api-v1/v1/me", "/v1/me/"]) {
      const r = await callApi("GET", path, userA.bearer);
      assert.equal(r.status, 200, path);
      assert.equal(r.json.owner_id, userA.id);
    }
    assert.equal((await callApi("GET", "/functions/v1/v1/me", userA.bearer)).status, 404);
  });

  await t.step(
    "FX01 • register motor (998 km) + car (32,000 km) + schedule (due 1,000 km)",
    async () => {
      const createMotor = await callApi(
        "POST",
        "/v1/vehicles",
        userA.bearer,
        {
          event_id: crypto.randomUUID(),
          vehicle_id: motorId,
          type: "MOTOR",
          alias: "Vario 160",
          brand: "Honda",
          model: "Vario 160",
          year: 2025,
          initial_panel_m: FIXTURE.motor.panel_m,
          observed_at: "2026-12-14T00:00:00Z",
          source_id: sourceId,
          anchor_id: anchorId,
        },
        crypto.randomUUID(),
      );
      assert.equal(createMotor.status, 201);
      assert.equal(createMotor.json.estimate_after_m, 998000);

      const createCar = await callApi(
        "POST",
        "/v1/vehicles",
        userA.bearer,
        {
          event_id: crypto.randomUUID(),
          vehicle_id: carId,
          type: "CAR",
          alias: "Brio RS",
          initial_panel_m: FIXTURE.car.panel_m,
          observed_at: "2026-12-14T00:00:00Z",
          source_id: carSourceId,
          anchor_id: carAnchorId,
        },
        crypto.randomUUID(),
      );
      assert.equal(createCar.status, 201);

      const sched = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/schedule`,
        userA.bearer,
        {
          event_id: crypto.randomUUID(),
          cycle_id: cycleId,
          base_version: 1,
          mode: "DISTANCE",
          service_panel_m: FIXTURE.motor.service_panel_m,
          interval_m: FIXTURE.motor.interval_m,
          zone: "Asia/Jakarta",
          reference_kind: "SIMULATION",
          reference: "Fixture FX01",
        },
        crypto.randomUUID(),
      );
      assert.equal(sched.status, 201);
      assert.equal(sched.json.due_m, FIXTURE.FX01.expected.due_m);
      assert.equal(sched.json.remaining_m, FIXTURE.FX01.expected.remaining_m);
      assert.equal(sched.json.reminder_cycle_id, null);
    },
  );

  await t.step(
    "FX02–FX03 • 2 km/180 s trip, 5x retries, TTL replay, 409 mismatch, reconcile",
    async () => {
      const tripPayload = {
        trip_id: tripId,
        source_id: sourceId,
        cycle_id: cycleId,
        anchor_id: anchorId,
        started_at: FIXTURE.trip.started_at,
        ended_at: FIXTURE.trip.ended_at,
        duration_s: FIXTURE.trip.duration_s,
        distance_m: FIXTURE.trip.distance_m,
        peak_kmh: FIXTURE.trip.peak_kmh,
        accepted_points: FIXTURE.trip.accepted_points,
        gap_s: FIXTURE.trip.gap_s,
        quality: FIXTURE.trip.quality,
        filter_version: FIXTURE.trip.filter_version,
      };
      const key1 = crypto.randomUUID();
      const first = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/trips`,
        userA.bearer,
        tripPayload,
        key1,
      );
      assert.equal(first.status, 201);
      assert.equal(first.json.average_kmh, FIXTURE.FX02.expected.average_kmh);
      assert.equal(first.json.estimate_after_m, FIXTURE.FX03.expected.official_m);
      assert.equal(first.json.reminder_cycle_id, cycleId);

      for (let i = 0; i < FIXTURE.FX03.retries; i++) {
        const retryKey = i < 3 ? key1 : crypto.randomUUID();
        const retry = await callApi(
          "POST",
          `/v1/vehicles/${motorId}/trips`,
          userA.bearer,
          tripPayload,
          retryKey,
        );
        assert.equal(retry.status, 201);
        assert.deepEqual(retry.json, first.json);
      }

      const mismatchKey = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/trips`,
        userA.bearer,
        { ...tripPayload, distance_m: 2001 },
        key1,
      );
      assert.equal(mismatchKey.status, 409);
      assert.equal(mismatchKey.json.error.code, "IDEMPOTENCY_MISMATCH");

      const mismatchEvent = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/trips`,
        userA.bearer,
        { ...tripPayload, distance_m: 2001 },
        crypto.randomUUID(),
      );
      assert.equal(mismatchEvent.status, 409);
      assert.equal(mismatchEvent.json.error.code, "EVENT_MISMATCH");

      const unknownId = crypto.randomUUID();
      const rec = await callApi("POST", `/v1/vehicles/${motorId}/reconcile`, userA.bearer, {
        known_version: 2,
        pending_event_ids: [tripId, unknownId],
      });
      assert.equal(rec.status, 200);
      assert.equal(rec.json.snapshot.estimate_m, 1000000);
      assert.equal(rec.json.snapshot.reminder_state, "ACTIVE");
      assert.equal(rec.json.membership[0].status, "APPLIED");
      assert.equal(rec.json.membership[0].applied_seq, first.json.applied_seq);
      assert.equal(rec.json.membership[1].status, "NOT_FOUND");

      const [tripCount] =
        await admin`select count(*)::int as c from laju_private.trips where vehicle_id=${motorId}::uuid`;
      const [remCount] =
        await admin`select count(*)::int as c from laju_private.reminders where vehicle_id=${motorId}::uuid`;
      assert.equal(tripCount.c, FIXTURE.FX03.expected.trips);
      assert.equal(remCount.c, FIXTURE.FX03.expected.active_reminders);

      const carSnap = await callApi("GET", `/v1/vehicles/${carId}`, userA.bearer);
      assert.equal(carSnap.json.snapshot.estimate_m, FIXTURE.car.expected_panel_m);
    },
  );

  await t.step("F07 • mark reminder read keeps state ACTIVE", async () => {
    const readRes = await callApi(
      "POST",
      `/v1/vehicles/${motorId}/reminders/${cycleId}/read`,
      userA.bearer,
      { event_id: crypto.randomUUID() },
      crypto.randomUUID(),
    );
    assert.equal(readRes.status, 200);
    assert.equal(readRes.json.state, "ACTIVE");
    assert.ok(readRes.json.read_at);
  });

  await t.step(
    "FX04 + FX06 • +3 km overdue, panel correction, service, and backdated service_date guard",
    async () => {
      const trip2 = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/trips`,
        userA.bearer,
        {
          trip_id: crypto.randomUUID(),
          source_id: sourceId,
          cycle_id: cycleId,
          anchor_id: anchorId,
          started_at: "2026-12-14T01:03:00Z",
          ended_at: "2026-12-14T01:08:00Z",
          duration_s: 300,
          distance_m: FIXTURE.FX04.additional_m,
          peak_kmh: 50,
          accepted_points: 301,
          gap_s: 0,
          quality: "GOOD",
          filter_version: "gps-1",
        },
        crypto.randomUUID(),
      );
      assert.equal(trip2.status, 201);
      assert.equal(trip2.json.estimate_after_m, 1003000);

      const overlap = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/trips`,
        userA.bearer,
        {
          trip_id: crypto.randomUUID(),
          source_id: sourceId,
          cycle_id: cycleId,
          anchor_id: anchorId,
          started_at: "2026-12-14T01:05:00Z",
          ended_at: "2026-12-14T01:09:00Z",
          duration_s: 240,
          distance_m: 1000,
          peak_kmh: 30,
          accepted_points: 200,
          gap_s: 0,
          quality: "GOOD",
          filter_version: "gps-1",
        },
        crypto.randomUUID(),
      );
      assert.equal(overlap.status, 409);
      assert.equal(overlap.json.error.code, "OVERLAP");

      const snapBeforeAdj = await callApi("GET", `/v1/vehicles/${motorId}`, userA.bearer);
      assert.equal(snapBeforeAdj.json.snapshot.remaining_m, -FIXTURE.FX04.expected_overdue_m);
      const vNow = snapBeforeAdj.json.snapshot.version as number;

      const badAdj = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/adjustments`,
        userA.bearer,
        {
          adjustment_id: crypto.randomUUID(),
          anchor_id: crypto.randomUUID(),
          base_version: vNow,
          panel_m: FIXTURE.FX06.reject_panel_m,
          observed_at: "2026-12-14T01:10:00Z",
          reason: "Panel check lower than anchor",
        },
        crypto.randomUUID(),
      );
      assert.equal(badAdj.status, 422);
      assert.equal(badAdj.json.error.code, "INVALID_PANEL");

      const adj = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/adjustments`,
        userA.bearer,
        {
          adjustment_id: crypto.randomUUID(),
          anchor_id: crypto.randomUUID(),
          base_version: vNow,
          panel_m: FIXTURE.FX06.actual_m,
          observed_at: "2026-12-14T01:10:00Z",
          reason: "Sesuaikan dengan panel fisik",
        },
        crypto.randomUUID(),
      );
      assert.equal(adj.status, 201);
      assert.equal(adj.json.delta_m, FIXTURE.FX06.expected_delta_m);
      assert.equal(adj.json.due_m, FIXTURE.FX06.expected_due_m);
      assert.equal(adj.json.reminder_cycle_id, cycleId);

      const nextCycleId = crypto.randomUUID();
      const svc = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/services`,
        userA.bearer,
        {
          service_id: crypto.randomUUID(),
          cycle_id: cycleId,
          new_cycle_id: nextCycleId,
          base_version: adj.json.applied_version,
          panel_m: FIXTURE.FX04.panel_m,
          observed_at: "2026-12-14T01:15:00Z",
          service_date: "2026-12-14",
          work_type: "Ganti oli & servis berkala",
          notes: "Bengkel resmi",
        },
        crypto.randomUUID(),
      );
      assert.equal(svc.status, 201);
      assert.equal(svc.json.next_due_m, FIXTURE.FX04.expected_due_m);
      assert.equal(svc.json.reminder_cycle_id, null);

      // Backdated service_date earlier than previous DISTANCE-only service must be rejected 422.
      const backdatedSvc = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/services`,
        userA.bearer,
        {
          service_id: crypto.randomUUID(),
          cycle_id: nextCycleId,
          new_cycle_id: crypto.randomUUID(),
          base_version: svc.json.applied_version,
          panel_m: 1003000,
          observed_at: "2026-12-14T01:16:00Z",
          service_date: "2026-12-13",
          work_type: "Servis salah tanggal",
        },
        crypto.randomUUID(),
      );
      assert.equal(backdatedSvc.status, 422);
      assert.equal(backdatedSvc.json.error.code, "INVALID_DATE");

      // Invalid date range from > to on GET /trips must be rejected 422.
      const badRange = await callApi(
        "GET",
        `/v1/vehicles/${motorId}/trips?from=2026-12-15T00:00:00Z&to=2026-12-14T00:00:00Z`,
        userA.bearer,
      );
      assert.equal(badRange.status, 422);
      assert.equal(badRange.json.error.code, "INVALID_DATE_RANGE");

      const rems = await callApi("GET", `/v1/vehicles/${motorId}/reminders`, userA.bearer);
      assert.equal(rems.status, 200);
      assert.equal(rems.json.active, null);
      assert.equal(rems.json.closed.length, 1);
      assert.equal(rems.json.closed[0].state, "CLOSED");
    },
  );

  await t.step(
    "FX07 + FX08 + FX09 • 1 m precision threshold & calendar month-end / leap year",
    async () => {
      const fx7Vid = crypto.randomUUID();
      const fx7Src = crypto.randomUUID();
      const fx7Anc = crypto.randomUUID();
      const fx7Cyc = crypto.randomUUID();
      await callApi("POST", "/v1/vehicles", userA.bearer, {
        event_id: crypto.randomUUID(),
        vehicle_id: fx7Vid,
        type: "MOTOR",
        alias: "FX07 Motor",
        initial_panel_m: 998000,
        observed_at: "2026-12-14T00:00:00Z",
        source_id: fx7Src,
        anchor_id: fx7Anc,
      }, crypto.randomUUID());
      await callApi("POST", `/v1/vehicles/${fx7Vid}/schedule`, userA.bearer, {
        event_id: crypto.randomUUID(),
        cycle_id: fx7Cyc,
        base_version: 1,
        mode: "DISTANCE",
        service_panel_m: 900000,
        interval_m: 100000,
        zone: "Asia/Jakarta",
      }, crypto.randomUUID());

      const t1999 = await callApi("POST", `/v1/vehicles/${fx7Vid}/trips`, userA.bearer, {
        trip_id: crypto.randomUUID(),
        source_id: fx7Src,
        cycle_id: fx7Cyc,
        anchor_id: fx7Anc,
        started_at: "2026-12-14T00:10:00Z",
        ended_at: "2026-12-14T00:13:00Z",
        duration_s: 180,
        distance_m: 1999,
        peak_kmh: null,
        accepted_points: 180,
        gap_s: 0,
        quality: "GOOD",
        filter_version: "gps-1",
      }, crypto.randomUUID());
      assert.equal(t1999.status, 201);
      assert.equal(t1999.json.reminder_cycle_id, null);

      const snap1 = await callApi("GET", `/v1/vehicles/${fx7Vid}`, userA.bearer);
      assert.equal(snap1.json.snapshot.remaining_m, 1);

      const t1 = await callApi("POST", `/v1/vehicles/${fx7Vid}/trips`, userA.bearer, {
        trip_id: crypto.randomUUID(),
        source_id: fx7Src,
        cycle_id: fx7Cyc,
        anchor_id: fx7Anc,
        started_at: "2026-12-14T00:13:00Z",
        ended_at: "2026-12-14T00:13:05Z",
        duration_s: 5,
        distance_m: 1,
        peak_kmh: null,
        accepted_points: 5,
        gap_s: 0,
        quality: "GOOD",
        filter_version: "gps-1",
      }, crypto.randomUUID());
      assert.equal(t1.status, 201);
      assert.equal(t1.json.reminder_cycle_id, fx7Cyc);

      fakeNow = new Date("2026-02-15T00:00:00Z");
      const fx8Vid = crypto.randomUUID();
      await callApi("POST", "/v1/vehicles", userA.bearer, {
        event_id: crypto.randomUUID(),
        vehicle_id: fx8Vid,
        type: "CAR",
        alias: "FX08 Calendar",
        initial_panel_m: 10000,
        observed_at: "2026-01-31T00:00:00Z",
        source_id: crypto.randomUUID(),
      }, crypto.randomUUID());
      const fx8Sched = await callApi("POST", `/v1/vehicles/${fx8Vid}/schedule`, userA.bearer, {
        event_id: crypto.randomUUID(),
        cycle_id: crypto.randomUUID(),
        base_version: 1,
        mode: "TIME",
        service_date: FIXTURE.FX08.last_service,
        interval_months: FIXTURE.FX08.months,
        zone: FIXTURE.FX08.zone,
      }, crypto.randomUUID());
      assert.equal(fx8Sched.status, 201);
      assert.equal(fx8Sched.json.due_date, FIXTURE.FX08.expected_due_date);

      fakeNow = new Date("2026-02-27T17:05:00Z");
      const evalRes = await callApi(
        "POST",
        `/v1/vehicles/${fx8Vid}/reminders/evaluate`,
        userA.bearer,
        { event_id: crypto.randomUUID() },
        crypto.randomUUID(),
      );
      assert.equal(evalRes.status, 200);
      assert.equal(evalRes.json.changed, true);
      assert.equal(evalRes.json.snapshot.reminder_state, "ACTIVE");
      assert.equal(evalRes.json.snapshot.reminder.reason_mask, 2);

      fakeNow = new Date("2028-02-01T00:00:00Z");
      const fx9Vid = crypto.randomUUID();
      await callApi("POST", "/v1/vehicles", userA.bearer, {
        event_id: crypto.randomUUID(),
        vehicle_id: fx9Vid,
        type: "CAR",
        alias: "FX09 Leap",
        initial_panel_m: 10000,
        observed_at: "2028-01-31T00:00:00Z",
        source_id: crypto.randomUUID(),
      }, crypto.randomUUID());
      const fx9Sched = await callApi("POST", `/v1/vehicles/${fx9Vid}/schedule`, userA.bearer, {
        event_id: crypto.randomUUID(),
        cycle_id: crypto.randomUUID(),
        base_version: 1,
        mode: "TIME",
        service_date: FIXTURE.FX09.last_service,
        interval_months: FIXTURE.FX09.months,
        zone: FIXTURE.FX09.zone,
      }, crypto.randomUUID());
      assert.equal(fx9Sched.status, 201);
      assert.equal(fx9Sched.json.due_date, FIXTURE.FX09.expected_due_date);
      fakeNow = new Date("2026-12-14T02:00:00Z");
    },
  );

  await t.step(
    "SECURITY §3.4 • single-use action-bound reauth proof + source transfer + replay",
    async () => {
      // Wrong password rejected 401.
      const badReauth = await callApi("POST", "/v1/auth/reauth", userA.bearer, {
        action: "SOURCE_TRANSFER",
        password: "wrong-password-123",
      });
      assert.equal(badReauth.status, 401);

      const snap = await callApi("GET", `/v1/vehicles/${motorId}`, userA.bearer);
      const curVersion = snap.json.snapshot.version as number;
      const curAnchor = snap.json.snapshot.anchor_id as string;
      const curCycle = snap.json.snapshot.cycle_id as string;

      // Wrong action proof (ACCOUNT_DELETION proof used on SOURCE_TRANSFER) -> 403 REAUTH_REQUIRED.
      const wrongActionProof = await getReauthProof(userA, "ACCOUNT_DELETION");
      const wrongUse = await callApi("POST", `/v1/vehicles/${motorId}/source`, userA.bearer, {
        event_id: crypto.randomUUID(),
        new_source_id: crypto.randomUUID(),
        base_version: curVersion,
        acknowledge_pending_risk: true,
        reauth_proof: wrongActionProof,
      }, crypto.randomUUID());
      assert.equal(wrongUse.status, 403);
      assert.equal(wrongUse.json.error.code, "REAUTH_REQUIRED");

      // Valid SOURCE_TRANSFER proof succeeds once; same Idempotency-Key still replays 200; reuse on new key fails 403.
      const proof = await getReauthProof(userA, "SOURCE_TRANSFER");
      const newSourceId = crypto.randomUUID();
      const xferKey = crypto.randomUUID();
      const xferBody = {
        event_id: crypto.randomUUID(),
        new_source_id: newSourceId,
        base_version: curVersion,
        acknowledge_pending_risk: true,
        reauth_proof: proof,
      };
      const xfer = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/source`,
        userA.bearer,
        xferBody,
        xferKey,
      );
      assert.equal(xfer.status, 200);
      assert.equal(xfer.json.active_source_id, newSourceId);

      const xferReplay = await callApi(
        "POST",
        `/v1/vehicles/${motorId}/source`,
        userA.bearer,
        xferBody,
        xferKey,
      );
      assert.equal(xferReplay.status, 200);
      assert.deepEqual(xferReplay.json, xfer.json);

      // Reusing consumed proof on a second transfer fails 403.
      const reuseProof = await callApi("POST", `/v1/vehicles/${motorId}/source`, userA.bearer, {
        event_id: crypto.randomUUID(),
        new_source_id: crypto.randomUUID(),
        base_version: xfer.json.applied_version,
        acknowledge_pending_risk: true,
        reauth_proof: proof,
      }, crypto.randomUUID());
      assert.equal(reuseProof.status, 403);
      assert.equal(reuseProof.json.error.code, "REAUTH_REQUIRED");

      // Old revoked source trip rejected 409 SOURCE_REVOKED.
      const oldSourceTrip = await callApi("POST", `/v1/vehicles/${motorId}/trips`, userA.bearer, {
        trip_id: crypto.randomUUID(),
        source_id: sourceId,
        cycle_id: curCycle,
        anchor_id: curAnchor,
        started_at: "2026-12-14T02:01:00Z",
        ended_at: "2026-12-14T02:02:00Z",
        duration_s: 60,
        distance_m: 500,
        peak_kmh: 35,
        accepted_points: 60,
        gap_s: 0,
        quality: "GOOD",
        filter_version: "gps-1",
      }, crypto.randomUUID());
      assert.equal(oldSourceTrip.status, 409);
      assert.equal(oldSourceTrip.json.error.code, "SOURCE_REVOKED");
    },
  );

  await t.step(
    "FX11 + ST • implausible speed, unknown fields, 413 body, A/B isolation, DB least-privilege",
    async () => {
      const snap = await callApi("GET", `/v1/vehicles/${motorId}`, userA.bearer);
      const activeSrc = snap.json.snapshot.active_source_id as string;
      const curAnchor = snap.json.snapshot.anchor_id as string;
      const curCycle = snap.json.snapshot.cycle_id as string;

      const implausible = await callApi("POST", `/v1/vehicles/${motorId}/trips`, userA.bearer, {
        trip_id: crypto.randomUUID(),
        source_id: activeSrc,
        cycle_id: curCycle,
        anchor_id: curAnchor,
        started_at: "2026-12-14T01:20:00Z",
        ended_at: "2026-12-14T01:20:10Z",
        duration_s: 10,
        distance_m: 50000,
        peak_kmh: null,
        accepted_points: 10,
        gap_s: 0,
        quality: "GOOD",
        filter_version: "gps-1",
      }, crypto.randomUUID());
      assert.equal(implausible.status, 422);
      assert.equal(implausible.json.error.code, "IMPLAUSIBLE_SPEED");

      const unknownField = await callApi("POST", "/v1/vehicles", userA.bearer, {
        event_id: crypto.randomUUID(),
        vehicle_id: crypto.randomUUID(),
        type: "MOTOR",
        alias: "Hacked",
        initial_panel_m: 0,
        observed_at: "2026-12-14T01:00:00Z",
        source_id: crypto.randomUUID(),
        owner_id: userB.id,
      }, crypto.randomUUID());
      assert.equal(unknownField.status, 422);
      assert.equal(unknownField.json.error.code, "UNKNOWN_FIELD");

      const big = await callApi("POST", "/v1/vehicles", userA.bearer, {
        event_id: crypto.randomUUID(),
        vehicle_id: crypto.randomUUID(),
        type: "MOTOR",
        alias: "x".repeat(33 * 1024),
        initial_panel_m: 0,
        observed_at: "2026-12-14T01:00:00Z",
        source_id: crypto.randomUUID(),
      }, crypto.randomUUID());
      assert.equal(big.status, 413);
      assert.equal(big.json.error.code, "PAYLOAD_TOO_LARGE");

      const bGet = await callApi("GET", `/v1/vehicles/${motorId}`, userB.bearer);
      assert.equal(bGet.status, 404);
      const bReconcile = await callApi("POST", `/v1/vehicles/${motorId}/reconcile`, userB.bearer, {
        pending_event_ids: [tripId],
      });
      assert.equal(bReconcile.status, 404);
      const bList = await callApi("GET", "/v1/vehicles", userB.bearer);
      assert.equal(bList.status, 200);
      assert.equal(bList.json.items.length, 0);

      await assert.rejects(runtimeSql`delete from laju_private.trips`, { code: "42501" });
      await assert.rejects(runtimeSql`update laju_private.trips set distance_m = 1`, {
        code: "42501",
      });
      await assert.rejects(
        runtimeSql`select * from laju_private.cleanup_expired_operational_rows(10)`,
        { code: "42501" },
      );
    },
  );

  await t.step(
    "G4 + ST • concurrent duplicate + cross-vehicle key race + quota 429 + deletion + cleanup + logs",
    async () => {
      const snap = await callApi("GET", `/v1/vehicles/${motorId}`, userA.bearer);
      const activeSource = snap.json.snapshot.active_source_id as string;
      const activeAnchor = snap.json.snapshot.anchor_id as string;
      const activeCycle = snap.json.snapshot.cycle_id as string;
      const estBefore = snap.json.snapshot.estimate_m as number;

      // 1) Parallel identical trip -> commits exactly once.
      const dupTripId = crypto.randomUUID();
      const dupKey = crypto.randomUUID();
      const dupBody = {
        trip_id: dupTripId,
        source_id: activeSource,
        cycle_id: activeCycle,
        anchor_id: activeAnchor,
        started_at: "2026-12-14T02:01:00Z",
        ended_at: "2026-12-14T02:03:00Z",
        duration_s: 120,
        distance_m: 1500,
        peak_kmh: 45,
        accepted_points: 120,
        gap_s: 0,
        quality: "GOOD",
        filter_version: "gps-1",
      };
      const [p1, p2, p3] = await Promise.all([
        callApi("POST", `/v1/vehicles/${motorId}/trips`, userA.bearer, dupBody, dupKey),
        callApi("POST", `/v1/vehicles/${motorId}/trips`, userA.bearer, dupBody, dupKey),
        callApi("POST", `/v1/vehicles/${motorId}/trips`, userA.bearer, dupBody, dupKey),
      ]);
      assert.equal(p1.status, 201);
      assert.deepEqual(p2.json, p1.json);
      assert.deepEqual(p3.json, p1.json);
      const snapAfter = await callApi("GET", `/v1/vehicles/${motorId}`, userA.bearer);
      assert.equal(snapAfter.json.snapshot.estimate_m, estBefore + 1500);

      // 2) Cross-vehicle concurrent same Idempotency-Key -> one 201, one 409 IDEMPOTENCY_MISMATCH (never 500!).
      const sharedKey = crypto.randomUUID();
      const [c1, c2] = await Promise.all([
        callApi("POST", `/v1/vehicles/${motorId}/trips`, userA.bearer, {
          trip_id: crypto.randomUUID(),
          source_id: activeSource,
          cycle_id: activeCycle,
          anchor_id: activeAnchor,
          started_at: "2026-12-14T02:04:00Z",
          ended_at: "2026-12-14T02:05:00Z",
          duration_s: 60,
          distance_m: 400,
          peak_kmh: 30,
          accepted_points: 60,
          gap_s: 0,
          quality: "GOOD",
          filter_version: "gps-1",
        }, sharedKey),
        callApi("POST", `/v1/vehicles/${carId}/trips`, userA.bearer, {
          trip_id: crypto.randomUUID(),
          source_id: carSourceId,
          cycle_id: null,
          anchor_id: carAnchorId,
          started_at: "2026-12-14T02:04:00Z",
          ended_at: "2026-12-14T02:05:00Z",
          duration_s: 60,
          distance_m: 400,
          peak_kmh: 30,
          accepted_points: 60,
          gap_s: 0,
          quality: "GOOD",
          filter_version: "gps-1",
        }, sharedKey),
      ]);
      const statuses = [c1.status, c2.status].sort((a, b) => a - b);
      assert.deepEqual(statuses, [201, 409]);

      // 3) Atomic quota 429 with Retry-After.
      await admin`delete from laju_private.quota_buckets where owner_id = ${userB.id}::uuid`;
      const tightApi = createApiHandler({
        sql: runtimeSql,
        authIssuer: issuer,
        now: () => fakeNow,
        quotaOverrides: {
          read: { endpointClass: "read", limit: 2, windowSeconds: 60 },
        },
      });
      assert.equal(
        (await callApi("GET", "/v1/me", userB.bearer, undefined, undefined, tightApi)).status,
        200,
      );
      assert.equal(
        (await callApi("GET", "/v1/me", userB.bearer, undefined, undefined, tightApi)).status,
        200,
      );
      const r3 = await callApi("GET", "/v1/me", userB.bearer, undefined, undefined, tightApi);
      assert.equal(r3.status, 429);
      assert.equal(r3.json.error.code, "RATE_LIMITED");
      assert.ok(Number(r3.headers.get("Retry-After")) >= 1);

      // B owns real business data so the purge below must cascade through every table.
      const bVehicleId = crypto.randomUUID();
      const bVehicle = await callApi(
        "POST",
        "/v1/vehicles",
        userB.bearer,
        {
          event_id: crypto.randomUUID(),
          vehicle_id: bVehicleId,
          type: "CAR",
          alias: "Mobil B",
          initial_panel_m: 5_000_000,
          observed_at: "2026-12-14T00:00:00Z",
          source_id: crypto.randomUUID(),
          anchor_id: crypto.randomUUID(),
        },
        crypto.randomUUID(),
      );
      assert.equal(bVehicle.status, 201);

      // 4) Account deletion requires valid ACCOUNT_DELETION reauth proof, blocks business routes, keeps status readable.
      const delProof = await getReauthProof(userB, "ACCOUNT_DELETION");
      const delId = crypto.randomUUID();
      const delReq = await callApi(
        "POST",
        "/v1/account/deletion",
        userB.bearer,
        { deletion_id: delId, confirmation: "DELETE_MY_ACCOUNT", reauth_proof: delProof },
        crypto.randomUUID(),
      );
      assert.equal(delReq.status, 202);
      assert.equal(delReq.json.status, "PENDING");

      const blockedMe = await callApi("GET", "/v1/me", userB.bearer);
      assert.equal(blockedMe.status, 403);
      assert.equal(blockedMe.json.error.code, "ACCOUNT_DELETING");

      const delStatus = await callApi("GET", "/v1/account/deletion", userB.bearer);
      assert.equal(delStatus.status, 200);
      assert.equal(delStatus.json.account_status, "DELETING");
      assert.equal(delStatus.json.status, "PENDING");
      assert.equal(delStatus.json.deletion_id, delId);

      // Trigger prevents reactivating DELETING account even by laju_runtime.
      await assert.rejects(
        runtimeSql.begin(async (tx) => {
          await tx`select set_config('laju.owner_id', ${userB.id}, true)`;
          await tx`update laju_private.accounts set status = 'ACTIVE' where owner_id = ${userB.id}::uuid`;
        }),
        { code: "42501" },
      );

      // 5) Operator retention cleanup runs cleanly without removing immutable events.
      const [eventsBefore] = await admin`select count(*)::int as c from laju_private.events`;
      const [cleanup] =
        await admin`select * from laju_private.cleanup_expired_operational_rows(100)`;
      assert.equal(typeof cleanup.deleted_quota_buckets, "number");
      const [eventsAfter] = await admin`select count(*)::int as c from laju_private.events`;
      assert.equal(eventsAfter.c, eventsBefore.c);

      // 6) Privacy-safe structured logs contain zero secrets, passwords, emails, or notes.
      assert.ok(logs.length > 10);
      const serializedLogs = JSON.stringify(logs);
      assert.equal(serializedLogs.includes(userA.password), false);
      assert.equal(serializedLogs.includes(userA.email), false);
      assert.equal(serializedLogs.includes("Bengkel resmi"), false);

      // 7) F13/U50 purge: operator-only, B's data gone, A untouched, idempotent, then identity + confirm.
      const countFor = async (owner: string) => {
        const [r] = await admin`
          select
            (select count(*)::int from laju_private.vehicles where owner_id = ${owner}::uuid) as vehicles,
            (select count(*)::int from laju_private.events where owner_id = ${owner}::uuid) as events,
            (select count(*)::int from laju_private.sources where owner_id = ${owner}::uuid) as sources,
            (select count(*)::int from laju_private.request_receipts where owner_id = ${owner}::uuid)
              as receipts`;
        return r;
      };
      const aBefore = await countFor(userA.id);
      assert.ok((await countFor(userB.id)).events > 0);

      await assert.rejects(
        runtimeSql`select * from laju_private.purge_deleting_account(${userB.id}::uuid)`,
        { code: "42501" },
      );
      await assert.rejects(
        admin`select * from laju_private.purge_deleting_account(${userA.id}::uuid)`,
        /not marked for deletion/,
      );
      await assert.rejects(
        admin`select * from laju_private.confirm_account_deletion(${userB.id}::uuid)`,
        /Purge business data first/,
      );

      const [purged] = await admin`select * from laju_private.purge_pending_account_deletions(10)`;
      assert.equal(purged.status, "DATA_PURGED");
      assert.equal(purged.deletion_id, delId);
      assert.equal(purged.purged_vehicles, 1);
      assert.deepEqual(await countFor(userB.id), {
        vehicles: 0,
        events: 0,
        sources: 0,
        receipts: 0,
      });
      assert.deepEqual(await countFor(userA.id), aBefore);

      const [again] =
        await admin`select * from laju_private.purge_deleting_account(${userB.id}::uuid)`;
      assert.equal(again.status, "DATA_PURGED");
      assert.equal(again.purged_vehicles, 0);
      const purgedStatus = await callApi("GET", "/v1/account/deletion", userB.bearer);
      assert.equal(purgedStatus.json.status, "DATA_PURGED");

      await assert.rejects(
        admin`select * from laju_private.confirm_account_deletion(${userB.id}::uuid)`,
        /Auth identity still exists/,
      );
      const delUser = await fetch(issuer + "/admin/users/" + userB.id, {
        method: "DELETE",
        headers: { Authorization: "Bearer " + operator },
        redirect: "error",
        signal: AbortSignal.timeout(5000),
      });
      await delUser.body?.cancel();
      assert.equal(delUser.ok, true);
      const [confirmed] =
        await admin`select * from laju_private.confirm_account_deletion(${userB.id}::uuid)`;
      assert.equal(confirmed.status, "CONFIRMED");

      // Tombstone: a token issued before deletion still cannot mutate or read business data.
      const stale = await callApi("GET", "/v1/vehicles", userB.bearer);
      assert.ok(stale.status === 401 || stale.status === 403);
      await assert.rejects(
        admin`insert into laju_private.accounts (owner_id) values (${crypto.randomUUID()}::uuid)`,
        /existing Auth identity/,
      );
    },
  );
});
