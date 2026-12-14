import { ApiError } from "./errors.ts";

export const MAX_BODY_BYTES = 32 * 1024; // 32 KiB baseline (SECURITY §5.4)
export const MAX_VEHICLE_METERS = 10_000_000_000; // 10^10 m (ARCHITECTURE §7.1)
export const MAX_TRIP_DISTANCE_M = 2_000_000;
export const MAX_TRIP_DURATION_S = 86_400;
export const MAX_ACCEPTED_POINTS = 172_801;
export const MAX_PEAK_KMH = 252;
export const MAX_FUTURE_SKEW_MS = 5 * 60 * 1000; // +5 min (SECURITY §7)

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;
const RFC3339_UTC_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,6})?Z$/;

export type JsonRecord = Record<string, unknown>;

export function isUuid(value: unknown): value is string {
  return typeof value === "string" && UUID_RE.test(value);
}

export function requireUuid(value: unknown, field: string): string {
  if (!isUuid(value)) {
    throw new ApiError(422, "INVALID_UUID", `validation.invalid_${field}`);
  }
  return value.toLowerCase();
}

export function optionalUuid(value: unknown, field: string): string | null {
  if (value === undefined || value === null) return null;
  return requireUuid(value, field);
}

export function requireIdempotencyKey(req: Request): string {
  const raw = req.headers.get("Idempotency-Key");
  if (!isUuid(raw)) {
    throw new ApiError(400, "INVALID_IDEMPOTENCY_KEY", "validation.invalid_idempotency_key");
  }
  return raw.toLowerCase();
}

export async function readJsonBody(
  req: Request,
  allowedKeys: readonly string[],
): Promise<JsonRecord> {
  const ct = (req.headers.get("Content-Type") ?? "").split(";")[0].trim().toLowerCase();
  if (ct !== "application/json") {
    throw new ApiError(400, "UNSUPPORTED_MEDIA_TYPE", "validation.json_required");
  }
  const ce = req.headers.get("Content-Encoding");
  if (ce && ce.trim().toLowerCase() !== "identity") {
    throw new ApiError(400, "UNSUPPORTED_ENCODING", "validation.encoding_unsupported");
  }
  const contentLength = req.headers.get("Content-Length");
  if (contentLength !== null) {
    const declared = Number(contentLength);
    if (!Number.isFinite(declared) || declared < 0) {
      throw new ApiError(400, "MALFORMED_REQUEST", "validation.malformed_request");
    }
    if (declared > MAX_BODY_BYTES) {
      throw new ApiError(413, "PAYLOAD_TOO_LARGE", "validation.payload_too_large");
    }
  }

  // Count actual bytes from stream so chunked bodies cannot bypass 32 KiB cap.
  const reader = req.body?.getReader();
  if (!reader) {
    throw new ApiError(400, "MALFORMED_JSON", "validation.malformed_json");
  }
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (!value) continue;
      total += value.byteLength;
      if (total > MAX_BODY_BYTES) {
        await reader.cancel();
        throw new ApiError(413, "PAYLOAD_TOO_LARGE", "validation.payload_too_large");
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }

  const merged = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(merged));
  } catch {
    throw new ApiError(400, "MALFORMED_JSON", "validation.malformed_json");
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new ApiError(400, "MALFORMED_JSON", "validation.json_object_required");
  }
  const record = parsed as JsonRecord;
  const allow = new Set(allowedKeys);
  for (const key of Object.keys(record)) {
    if (!allow.has(key)) {
      throw new ApiError(422, "UNKNOWN_FIELD", "validation.unknown_field");
    }
  }
  return record;
}

export function codePointLength(value: string): number {
  let count = 0;
  for (const _ of value) count++;
  return count;
}

export function requireString(
  value: unknown,
  field: string,
  minCp: number,
  maxCp: number,
): string {
  if (typeof value !== "string") {
    throw new ApiError(422, "INVALID_FIELD", `validation.invalid_${field}`);
  }
  const trimmed = value.trim();
  const len = codePointLength(trimmed);
  if (len < minCp || len > maxCp) {
    throw new ApiError(422, "INVALID_FIELD", `validation.invalid_${field}`);
  }
  return trimmed;
}

export function optionalString(
  value: unknown,
  field: string,
  maxCp: number,
  allowEmpty = false,
): string | null {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    throw new ApiError(422, "INVALID_FIELD", `validation.invalid_${field}`);
  }
  const trimmed = value.trim();
  const len = codePointLength(trimmed);
  if ((!allowEmpty && len === 0) || len > maxCp) {
    throw new ApiError(422, "INVALID_FIELD", `validation.invalid_${field}`);
  }
  return len === 0 ? null : trimmed;
}

export function requireSafeInt(
  value: unknown,
  field: string,
  min: number,
  max: number,
  code = "INVALID_NUMBER",
): number {
  if (typeof value !== "number" || !Number.isSafeInteger(value) || value < min || value > max) {
    throw new ApiError(422, code, `validation.invalid_${field}`);
  }
  return value;
}

export function optionalSafeInt(
  value: unknown,
  field: string,
  min: number,
  max: number,
  code = "INVALID_NUMBER",
): number | null {
  if (value === undefined || value === null) return null;
  return requireSafeInt(value, field, min, max, code);
}

export function optionalPeakKmh(value: unknown): number | null {
  if (value === undefined || value === null) return null;
  if (typeof value !== "number" || !Number.isFinite(value) || value < 0 || value > MAX_PEAK_KMH) {
    throw new ApiError(422, "INVALID_PEAK_KMH", "validation.invalid_peak_kmh");
  }
  const scaled = value * 100;
  if (Math.abs(scaled - Math.round(scaled)) > 1e-6) {
    throw new ApiError(422, "INVALID_PEAK_KMH", "validation.invalid_peak_kmh");
  }
  return Math.round(scaled) / 100;
}

export function requireRfc3339Utc(value: unknown, field: string): Date {
  if (typeof value !== "string" || !RFC3339_UTC_RE.test(value)) {
    throw new ApiError(422, "INVALID_TIMESTAMP", `validation.invalid_${field}`);
  }
  const ms = Date.parse(value);
  if (!Number.isFinite(ms)) {
    throw new ApiError(422, "INVALID_TIMESTAMP", `validation.invalid_${field}`);
  }
  const date = new Date(ms);
  // Reject overflowed calendar dates like 2026-02-31T00:00:00Z.
  if (date.toISOString().slice(0, 10) !== value.slice(0, 10)) {
    throw new ApiError(422, "INVALID_TIMESTAMP", `validation.invalid_${field}`);
  }
  return date;
}

export function requireDateOnly(value: unknown, field: string): string {
  if (typeof value !== "string") {
    throw new ApiError(422, "INVALID_DATE", `validation.invalid_${field}`);
  }
  const m = DATE_RE.exec(value);
  if (!m) {
    throw new ApiError(422, "INVALID_DATE", `validation.invalid_${field}`);
  }
  const year = Number(m[1]);
  const month = Number(m[2]);
  const day = Number(m[3]);
  const probe = new Date(Date.UTC(year, month - 1, day));
  if (
    probe.getUTCFullYear() !== year ||
    probe.getUTCMonth() !== month - 1 ||
    probe.getUTCDate() !== day
  ) {
    throw new ApiError(422, "INVALID_DATE", `validation.invalid_${field}`);
  }
  return value;
}

export function requireIanaZone(value: unknown): string {
  if (typeof value !== "string" || value.length < 1 || value.length > 64) {
    throw new ApiError(422, "INVALID_TIMEZONE", "validation.invalid_zone");
  }
  try {
    const resolved = new Intl.DateTimeFormat("en-US", { timeZone: value }).resolvedOptions()
      .timeZone;
    if (!resolved) {
      throw new ApiError(422, "INVALID_TIMEZONE", "validation.invalid_zone");
    }
    return value;
  } catch {
    throw new ApiError(422, "INVALID_TIMEZONE", "validation.invalid_zone");
  }
}

// PRD §8.2 & FX08/FX09: calendar month addition clamping to target month's last day.
export function addCalendarMonths(dateStr: string, months: number): string {
  const m = DATE_RE.exec(dateStr);
  if (!m) throw new ApiError(422, "INVALID_DATE", "validation.invalid_date");
  const startYear = Number(m[1]);
  const startMonthIndex = Number(m[2]) - 1;
  const startDay = Number(m[3]);
  const totalMonths = startYear * 12 + startMonthIndex + months;
  const targetYear = Math.floor(totalMonths / 12);
  const targetMonthIndex = totalMonths % 12;
  const daysInTargetMonth = new Date(Date.UTC(targetYear, targetMonthIndex + 1, 0)).getUTCDate();
  const clampedDay = Math.min(startDay, daysInTargetMonth);
  const yyyy = String(targetYear).padStart(4, "0");
  const mm = String(targetMonthIndex + 1).padStart(2, "0");
  const dd = String(clampedDay).padStart(2, "0");
  return `${yyyy}-${mm}-${dd}`;
}

export function localDateInZone(now: Date, zone: string): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: zone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(now);
  const year = parts.find((p) => p.type === "year")?.value;
  const month = parts.find((p) => p.type === "month")?.value;
  const day = parts.find((p) => p.type === "day")?.value;
  if (!year || !month || !day) {
    throw new ApiError(500, "INTERNAL_ERROR", "error.internal");
  }
  return `${year}-${month}-${day}`;
}

export function canonicalJson(value: unknown): string {
  if (value === null || typeof value !== "object") {
    return JSON.stringify(value);
  }
  if (Array.isArray(value)) {
    return "[" + value.map(canonicalJson).join(",") + "]";
  }
  const entries = Object.entries(value as Record<string, unknown>)
    .filter(([, v]) => v !== undefined)
    .sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0));
  return "{" + entries.map(([k, v]) => `${JSON.stringify(k)}:${canonicalJson(v)}`).join(",") + "}";
}

export async function sha256Hex(value: unknown): Promise<string> {
  const encoded = new TextEncoder().encode(
    typeof value === "string" ? value : canonicalJson(value),
  );
  const digest = await crypto.subtle.digest("SHA-256", encoded);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

export function parsePageLimit(url: URL): number {
  const raw = url.searchParams.get("limit");
  if (raw === null) return 50;
  if (!/^\d+$/.test(raw)) {
    throw new ApiError(400, "INVALID_LIMIT", "validation.invalid_limit");
  }
  const n = Number(raw);
  if (!Number.isSafeInteger(n) || n < 1 || n > 100) {
    throw new ApiError(400, "INVALID_LIMIT", "validation.invalid_limit");
  }
  return n;
}

export interface PageCursor {
  o: string; // owner_id
  v?: string; // vehicle_id
  ts: string; // ISO timestamp
  id: string; // tiebreaker UUID
}

export function encodeCursor(cursor: PageCursor): string {
  const bytes = new TextEncoder().encode(JSON.stringify(cursor));
  return btoa(String.fromCharCode(...bytes))
    .replaceAll("+", "-")
    .replaceAll("/", "_")
    .replace(/=+$/, "");
}

export function decodeCursor(
  raw: string | null,
  expectedOwner: string,
  expectedVehicle?: string,
): PageCursor | null {
  if (raw === null) return null;
  if (raw.length > 512 || !/^[A-Za-z0-9_-]+$/.test(raw)) {
    throw new ApiError(400, "INVALID_CURSOR", "validation.invalid_cursor");
  }
  try {
    const padded = raw.replaceAll("-", "+").replaceAll("_", "/") +
      "=".repeat((4 - (raw.length % 4)) % 4);
    const decoded = new TextDecoder("utf-8", { fatal: true }).decode(
      Uint8Array.from(atob(padded), (c) => c.charCodeAt(0)),
    );
    const obj = JSON.parse(decoded) as Partial<PageCursor>;
    if (
      obj.o !== expectedOwner ||
      (expectedVehicle !== undefined ? obj.v !== expectedVehicle : obj.v !== undefined) ||
      typeof obj.ts !== "string" || !Number.isFinite(Date.parse(obj.ts)) ||
      !isUuid(obj.id)
    ) {
      throw new ApiError(400, "INVALID_CURSOR", "validation.invalid_cursor");
    }
    return { o: obj.o, v: obj.v, ts: obj.ts, id: obj.id.toLowerCase() };
  } catch (err) {
    if (err instanceof ApiError) throw err;
    throw new ApiError(400, "INVALID_CURSOR", "validation.invalid_cursor");
  }
}
