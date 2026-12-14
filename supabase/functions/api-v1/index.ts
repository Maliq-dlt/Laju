import postgres, { type Sql } from "postgres";
import { ApiError, errorResponse } from "../_shared/errors.ts";
import { createSessionVerifier } from "../_shared/owner.ts";
import { enforceQuota, type QuotaClass, type QuotaRule } from "../_shared/quota.ts";
import { isUuid } from "../_shared/validation.ts";
import {
  handleCreateAdjustment,
  handleCreateReauth,
  handleCreateSchedule,
  handleCreateService,
  handleCreateTrip,
  handleCreateVehicle,
  handleEvaluateReminders,
  handleGetAccountDeletion,
  handleGetMe,
  handleGetVehicle,
  handleListAdjustments,
  handleListReminders,
  handleListServices,
  handleListTrips,
  handleListVehicles,
  handleMarkReminderRead,
  type HandlerContext,
  handleReconcile,
  handleRequestAccountDeletion,
  handleTransferSource,
} from "./handlers.ts";

// Privacy-safe minimal structured operational log (SECURITY §9.1: zero tokens, zero PII, zero coords).
export interface OperationalLogEntry {
  request_id: string;
  method: string;
  route: string;
  status: number;
  error_code: string | null;
  latency_ms: number;
}

export interface ApiConfig {
  sql: Sql;
  authIssuer: string;
  publishableKey?: string;
  now?: () => Date;
  quotaOverrides?: Partial<Record<QuotaClass, QuotaRule>>;
  onLog?: (entry: OperationalLogEntry) => void;
}

function normalizePath(pathname: string): string {
  // Support direct /v1/... as well as Supabase Edge mount /functions/v1/api-v1/v1/... or /api-v1/v1/...
  // Strip only the known mount prefixes: the first "/v1/" may be the gateway's /functions/v1/.
  const stripped = pathname.replace(/^(?:\/functions\/v1)?\/api-v1(?=\/)/, "");
  return stripped.length > 1 && stripped.endsWith("/") ? stripped.slice(0, -1) : stripped;
}

function requirePathUuid(raw: string): string {
  if (!isUuid(raw)) {
    throw new ApiError(400, "INVALID_PATH_ID", "validation.invalid_path_id");
  }
  return raw.toLowerCase();
}

interface MatchedRoute {
  pattern: string;
  quotaClasses: QuotaClass[];
  run: (ctx: HandlerContext) => Promise<Response>;
}

function matchRoute(method: string, path: string): MatchedRoute {
  if (method === "POST" && path === "/v1/auth/reauth") {
    return { pattern: "/v1/auth/reauth", quotaClasses: ["reauth"], run: handleCreateReauth };
  }
  if (method === "GET" && path === "/v1/me") {
    return { pattern: "/v1/me", quotaClasses: ["read"], run: handleGetMe };
  }
  if (method === "GET" && path === "/v1/vehicles") {
    return { pattern: "/v1/vehicles", quotaClasses: ["read"], run: handleListVehicles };
  }
  if (method === "POST" && path === "/v1/vehicles") {
    return { pattern: "/v1/vehicles", quotaClasses: ["write"], run: handleCreateVehicle };
  }
  if (method === "POST" && path === "/v1/account/deletion") {
    return {
      pattern: "/v1/account/deletion",
      quotaClasses: ["write", "account_deletion"],
      run: handleRequestAccountDeletion,
    };
  }
  if (method === "GET" && path === "/v1/account/deletion") {
    return {
      pattern: "/v1/account/deletion",
      quotaClasses: ["read"],
      run: handleGetAccountDeletion,
    };
  }

  const seg = path.split("/").filter(Boolean);
  if (seg[0] === "v1" && seg[1] === "vehicles" && seg.length >= 3) {
    const vehicleId = requirePathUuid(seg[2]);

    if (seg.length === 3 && method === "GET") {
      return {
        pattern: "/v1/vehicles/{id}",
        quotaClasses: ["read"],
        run: (ctx) => handleGetVehicle(ctx, vehicleId),
      };
    }
    if (seg.length === 4) {
      const sub = seg[3];
      if (sub === "source" && method === "POST") {
        return {
          pattern: "/v1/vehicles/{id}/source",
          quotaClasses: ["write", "source_transfer"],
          run: (ctx) => handleTransferSource(ctx, vehicleId),
        };
      }
      if (sub === "schedule" && method === "POST") {
        return {
          pattern: "/v1/vehicles/{id}/schedule",
          quotaClasses: ["write"],
          run: (ctx) => handleCreateSchedule(ctx, vehicleId),
        };
      }
      if (sub === "trips" && method === "GET") {
        return {
          pattern: "/v1/vehicles/{id}/trips",
          quotaClasses: ["read"],
          run: (ctx) => handleListTrips(ctx, vehicleId),
        };
      }
      if (sub === "trips" && method === "POST") {
        return {
          pattern: "/v1/vehicles/{id}/trips",
          quotaClasses: ["write", "trip"],
          run: (ctx) => handleCreateTrip(ctx, vehicleId),
        };
      }
      if (sub === "reconcile" && method === "POST") {
        return {
          pattern: "/v1/vehicles/{id}/reconcile",
          quotaClasses: ["reconcile"],
          run: (ctx) => handleReconcile(ctx, vehicleId),
        };
      }
      if (sub === "reminders" && method === "GET") {
        return {
          pattern: "/v1/vehicles/{id}/reminders",
          quotaClasses: ["read"],
          run: (ctx) => handleListReminders(ctx, vehicleId),
        };
      }
      if (sub === "services" && method === "GET") {
        return {
          pattern: "/v1/vehicles/{id}/services",
          quotaClasses: ["read"],
          run: (ctx) => handleListServices(ctx, vehicleId),
        };
      }
      if (sub === "services" && method === "POST") {
        return {
          pattern: "/v1/vehicles/{id}/services",
          quotaClasses: ["write"],
          run: (ctx) => handleCreateService(ctx, vehicleId),
        };
      }
      if (sub === "adjustments" && method === "GET") {
        return {
          pattern: "/v1/vehicles/{id}/adjustments",
          quotaClasses: ["read"],
          run: (ctx) => handleListAdjustments(ctx, vehicleId),
        };
      }
      if (sub === "adjustments" && method === "POST") {
        return {
          pattern: "/v1/vehicles/{id}/adjustments",
          quotaClasses: ["write"],
          run: (ctx) => handleCreateAdjustment(ctx, vehicleId),
        };
      }
    }
    if (seg.length === 5 && seg[3] === "reminders" && seg[4] === "evaluate" && method === "POST") {
      return {
        pattern: "/v1/vehicles/{id}/reminders/evaluate",
        quotaClasses: ["write"],
        run: (ctx) => handleEvaluateReminders(ctx, vehicleId),
      };
    }
    if (seg.length === 6 && seg[3] === "reminders" && seg[5] === "read" && method === "POST") {
      const cycleId = requirePathUuid(seg[4]);
      return {
        pattern: "/v1/vehicles/{id}/reminders/{cycle_id}/read",
        quotaClasses: ["write"],
        run: (ctx) => handleMarkReminderRead(ctx, vehicleId, cycleId),
      };
    }
  }

  throw new ApiError(404, "ROUTE_NOT_FOUND", "error.route_not_found");
}

export function createApiHandler(config: ApiConfig) {
  const verifySession = createSessionVerifier(config.authIssuer, config.publishableKey);
  const now = config.now ?? (() => new Date());

  return async function handleRequest(req: Request): Promise<Response> {
    const requestId = crypto.randomUUID();
    const startMs = performance.now();
    let routePattern = "unmatched";
    try {
      const url = new URL(req.url);
      const path = normalizePath(url.pathname);
      if (req.method !== "GET" && req.method !== "POST") {
        throw new ApiError(405, "METHOD_NOT_ALLOWED", "error.method_not_allowed");
      }

      // Match route before DB work; verify JWT + GoTrue session before quota & business SQL.
      const route = matchRoute(req.method, path);
      routePattern = route.pattern;
      const session = await verifySession(req.headers.get("Authorization"));

      // Atomic DB quota in dedicated short transaction (SECURITY §5.4).
      await enforceQuota(config.sql, session.ownerId, route.quotaClasses, config.quotaOverrides);

      const response = await route.run({
        sql: config.sql,
        req,
        url,
        session,
        authIssuer: config.authIssuer,
        publishableKey: config.publishableKey,
        requestId,
        now,
      });
      config.onLog?.({
        request_id: requestId,
        method: req.method,
        route: routePattern,
        status: response.status,
        error_code: null,
        latency_ms: Math.round(performance.now() - startMs),
      });
      return response;
    } catch (err) {
      const res = errorResponse(err, requestId);
      config.onLog?.({
        request_id: requestId,
        method: req.method,
        route: routePattern,
        status: res.status,
        error_code: err instanceof ApiError ? err.code : "INTERNAL_ERROR",
        latency_ms: Math.round(performance.now() - startMs),
      });
      return res;
    }
  };
}

// Supabase Edge Function runtime entrypoint.
if (import.meta.main) {
  const dbUrl = Deno.env.get("LAJU_RUNTIME_DB_URL");
  const authIssuer = Deno.env.get("LAJU_AUTH_ISSUER");
  const publishableKey = Deno.env.get("SUPABASE_ANON_KEY");
  if (!dbUrl || !authIssuer) {
    throw Error("Missing LAJU_RUNTIME_DB_URL or LAJU_AUTH_ISSUER");
  }
  const sql = postgres(dbUrl, {
    max: 5,
    prepare: false, // Transaction pooler compatible (ARCHITECTURE §7.3)
    connect_timeout: 3,
    idle_timeout: 20,
    onnotice: () => {},
  });
  const handler = createApiHandler({
    sql,
    authIssuer,
    publishableKey,
    onLog: (entry) => console.log(JSON.stringify(entry)),
  });
  Deno.serve(handler);
}
