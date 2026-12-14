import { createRemoteJWKSet, errors, jwtVerify } from "jose";
import type { Sql, TransactionSql } from "postgres";
import { ApiError } from "./errors.ts";

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export interface VerifiedSession {
  ownerId: string;
  sessionId: string;
  email: string | null;
  aal: "aal1" | "aal2";
  iat: number;
  exp: number;
}

export interface OwnerTxOptions {
  allowDeleting?: boolean;
  repeatableReadOnly?: boolean;
}

function validateIssuer(issuer: string): void {
  const url = new URL(issuer);
  if (
    (url.protocol !== "https:" && !(url.protocol === "http:" && url.hostname === "127.0.0.1")) ||
    url.username || url.password || url.search || url.hash || issuer.endsWith("/")
  ) {
    throw Error("Invalid Auth issuer");
  }
}

export function createSessionVerifier(issuer: string, publishableKey?: string) {
  validateIssuer(issuer);
  const keys = createRemoteJWKSet(new URL(issuer + "/.well-known/jwks.json"), {
    timeoutDuration: 2500,
  });

  return async function verifySession(authorization: string | null): Promise<VerifiedSession> {
    const token = /^Bearer ([\w-]+\.[\w-]+\.[\w-]+)$/i.exec(authorization ?? "")?.[1];
    if (!token) throw new ApiError(401, "AUTH_REQUIRED", "auth.required");

    const { payload, protectedHeader } = await jwtVerify(token, keys, {
      issuer,
      audience: "authenticated",
      algorithms: ["ES256"],
      requiredClaims: ["exp", "iat", "sub", "role", "session_id", "aal"],
    }).catch((e) => {
      if (
        e instanceof errors.JWTClaimValidationFailed || e instanceof errors.JWTExpired ||
        e instanceof errors.JWTInvalid || e instanceof errors.JWSInvalid ||
        e instanceof errors.JOSEAlgNotAllowed ||
        e instanceof errors.JWSSignatureVerificationFailed ||
        e instanceof errors.JWKSNoMatchingKey
      ) throw new ApiError(401, "AUTH_REQUIRED", "auth.invalid_token");
      throw new ApiError(503, "AUTH_UNAVAILABLE", "auth.unavailable", true, 5);
    });

    const { sub, session_id, role, aal, iat, exp } = payload;
    if (
      !protectedHeader.kid || role !== "authenticated" || payload.aud !== "authenticated" ||
      payload.is_anonymous !== false || typeof sub !== "string" || !uuid.test(sub) ||
      typeof session_id !== "string" || !uuid.test(session_id) ||
      (aal !== "aal1" && aal !== "aal2") || !iat || !exp || !Number.isSafeInteger(iat) ||
      !Number.isSafeInteger(exp) || iat >= exp ||
      iat > Date.now() / 1000 + 30
    ) throw new ApiError(401, "AUTH_REQUIRED", "auth.invalid_token");

    // GoTrue checks the session online. Never hold a database connection across this call.
    const response = await fetch(issuer + "/user", {
      headers: {
        Authorization: "Bearer " + token,
        ...(publishableKey && { apikey: publishableKey }),
      },
      redirect: "error",
      signal: AbortSignal.timeout(3000),
    }).catch(() => {
      throw new ApiError(503, "AUTH_UNAVAILABLE", "auth.unavailable", true, 5);
    });
    if (!response.ok) {
      await response.body?.cancel();
      if ([401, 403].includes(response.status)) {
        throw new ApiError(401, "AUTH_REQUIRED", "auth.session_revoked");
      }
      throw new ApiError(503, "AUTH_UNAVAILABLE", "auth.unavailable", true, 5);
    }
    const user = await response.json();
    if (
      user.id !== sub || user.is_anonymous !== false ||
      (aal !== "aal2" && user.factors?.some((f: { status: string }) => f.status === "verified"))
    ) {
      throw new ApiError(401, "AUTH_REQUIRED", "auth.invalid_token");
    }

    return {
      ownerId: sub.toLowerCase(),
      sessionId: session_id.toLowerCase(),
      email: typeof user.email === "string" && user.email.length > 0 ? user.email : null,
      aal,
      iat,
      exp,
    };
  };
}

// Re-verify credentials directly with Supabase Auth (GoTrue) before issuing a single-use reauth proof (SECURITY §3.4).
// Never trusts JWT iat or a client-supplied boolean. Revokes the throwaway token immediately after verifying identity.
export async function verifyFreshCredentialsWithGoTrue(params: {
  issuer: string;
  publishableKey?: string;
  expectedOwnerId: string;
  email: string;
  password: string;
}): Promise<void> {
  const res = await fetch(params.issuer + "/token?grant_type=password", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      ...(params.publishableKey && { apikey: params.publishableKey }),
    },
    body: JSON.stringify({ email: params.email, password: params.password }),
    redirect: "error",
    signal: AbortSignal.timeout(3000),
  }).catch(() => {
    throw new ApiError(503, "AUTH_UNAVAILABLE", "auth.unavailable", true, 5);
  });

  if (!res.ok) {
    await res.body?.cancel();
    if ([400, 401, 403].includes(res.status)) {
      throw new ApiError(401, "INVALID_CREDENTIALS", "auth.reauth_failed");
    }
    throw new ApiError(503, "AUTH_UNAVAILABLE", "auth.unavailable", true, 5);
  }

  const doc = await res.json();
  const tempToken = typeof doc.access_token === "string" ? doc.access_token : null;
  const matchedUser = typeof doc.user?.id === "string" &&
    doc.user.id.toLowerCase() === params.expectedOwnerId;

  // Revoke ONLY the throwaway verification session (?scope=local) so the caller's primary session stays active.
  if (tempToken) {
    await fetch(params.issuer + "/logout?scope=local", {
      method: "POST",
      headers: {
        Authorization: "Bearer " + tempToken,
        ...(params.publishableKey && { apikey: params.publishableKey }),
      },
      redirect: "error",
      signal: AbortSignal.timeout(2000),
    }).then((r) => r.body?.cancel()).catch(() => {});
  }

  if (!matchedUser) {
    throw new ApiError(401, "INVALID_CREDENTIALS", "auth.reauth_failed");
  }
}

export function runOwnerTransaction<T>(
  sql: Sql,
  ownerId: string,
  work: (tx: TransactionSql, accountStatus: "ACTIVE" | "DELETING") => Promise<T>,
  options: OwnerTxOptions = {},
): Promise<T> {
  const txMode = options.repeatableReadOnly
    ? "isolation level repeatable read read only"
    : "isolation level read committed";
  return sql.begin(txMode, async (tx) => {
    const [context] = await tx`select current_user = 'laju_runtime'
      and pg_catalog.row_security_active('laju_private.accounts') as restricted,
      set_config('laju.owner_id', ${ownerId}, true),
      set_config('statement_timeout', '5s', true),
      set_config('lock_timeout', '2s', true),
      set_config('search_path', 'pg_catalog', true)`;
    if (!context?.restricted) {
      throw new ApiError(503, "SERVICE_UNAVAILABLE", "error.service_unavailable", true, 5);
    }
    const [account] = await tx`
      select status from laju_private.accounts where owner_id = ${ownerId}::uuid`;
    const status = account?.status as "ACTIVE" | "DELETING" | undefined;
    if (!status) {
      throw new ApiError(403, "ACCOUNT_DISABLED", "auth.account_inactive");
    }
    if (status !== "ACTIVE" && !options.allowDeleting) {
      throw new ApiError(403, "ACCOUNT_DELETING", "auth.account_deleting");
    }
    return work(tx, status);
  });
}

// Legacy R0.5 helper kept compatible for isolation_test.ts assertions.
export function ownerTransactions(sql: Sql, issuer: string, publishableKey?: string) {
  const verify = createSessionVerifier(issuer, publishableKey);

  return async function withOwner<T>(
    authorization: string | null,
    work: (tx: TransactionSql) => Promise<T>,
  ) {
    let session: VerifiedSession;
    try {
      session = await verify(authorization);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) throw Error("Unauthorized");
      throw Error("Auth unavailable");
    }

    return sql.begin(async (tx) => {
      const [context] = await tx`select current_user = 'laju_runtime'
        and pg_catalog.row_security_active('laju_private.accounts') as restricted,
        set_config('laju.owner_id',${session.ownerId},true),
        set_config('statement_timeout','5s',true), set_config('lock_timeout','2s',true),
        set_config('search_path','pg_catalog',true)`;
      if (!context.restricted) throw Error("Unprivileged runtime required");
      const [account] =
        await tx`select status from laju_private.accounts where owner_id=${session.ownerId}`;
      if (account?.status !== "ACTIVE") throw Error("Inactive account");
      return work(tx);
    });
  };
}
