export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly messageKey: string;
  readonly retryable: boolean;
  readonly retryAfterSec?: number;

  constructor(
    status: number,
    code: string,
    messageKey: string,
    retryable = false,
    retryAfterSec?: number,
  ) {
    super(code);
    this.status = status;
    this.code = code;
    this.messageKey = messageKey;
    this.retryable = retryable;
    this.retryAfterSec = retryAfterSec;
  }
}

export function jsonResponse(
  status: number,
  body: unknown,
  requestId: string,
  extraHeaders?: Record<string, string>,
): Response {
  const headers = new Headers({
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "X-Request-Id": requestId,
    ...extraHeaders,
  });
  return new Response(JSON.stringify(body), { status, headers });
}

export function errorResponse(err: unknown, requestId: string): Response {
  if (err instanceof ApiError) {
    const extra = err.retryAfterSec !== undefined
      ? { "Retry-After": String(Math.max(1, Math.ceil(err.retryAfterSec))) }
      : undefined;
    return jsonResponse(
      err.status,
      {
        error: {
          code: err.code,
          message_key: err.messageKey,
          retryable: err.retryable,
          request_id: requestId,
        },
      },
      requestId,
      extra,
    );
  }
  const pgCode = typeof err === "object" && err !== null && "code" in err
    ? String((err as { code?: unknown }).code ?? "")
    : "";
  if (pgCode === "57014" || pgCode === "55P03") {
    return jsonResponse(
      503,
      {
        error: {
          code: "SERVICE_UNAVAILABLE",
          message_key: "error.service_unavailable",
          retryable: true,
          request_id: requestId,
        },
      },
      requestId,
      { "Retry-After": "2" },
    );
  }
  return jsonResponse(
    500,
    {
      error: {
        code: "INTERNAL_ERROR",
        message_key: "error.internal",
        retryable: true,
        request_id: requestId,
      },
    },
    requestId,
  );
}
