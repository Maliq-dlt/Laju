package id.laju.core.network

import id.laju.core.domain.SyncCoordinator
import id.laju.core.domain.TripRepository
import id.laju.core.domain.VehicleRepository
import id.laju.core.model.Page
import id.laju.core.model.AccountInfo
import id.laju.core.model.AccountStatus
import id.laju.core.model.AdjustmentRecord
import id.laju.core.model.ApiErrorEnvelope
import id.laju.core.model.ApiOutcome
import id.laju.core.model.DeletionInfo
import id.laju.core.model.DeletionStatus
import id.laju.core.model.EventMembership
import id.laju.core.model.ReconcileResult
import id.laju.core.model.ReferenceKind
import id.laju.core.model.ReminderState
import id.laju.core.model.ReminderSummary
import id.laju.core.model.ScheduleMode
import id.laju.core.model.ServiceCycle
import id.laju.core.model.ServiceRecord
import id.laju.core.model.TripQuality
import id.laju.core.model.TripSummary
import id.laju.core.model.VehicleSnapshot
import id.laju.core.model.VehicleType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

// ponytail: uses stdlib HttpURLConnection + org.json so the Android shell compiles with zero
// unapproved dependencies under --dependency-verification=strict. Upgrade path: swap transport to
// Ktor Client + OkHttp + kotlinx.serialization once owner approves dependency lock update (ARCHITECTURE §3).
class LajuApiClient(
    baseUrl: String,
    private val accessTokenProvider: () -> String?,
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 10_000,
) : VehicleRepository, TripRepository, SyncCoordinator {

    private val normalizedBase: String

    init {
        val uri = URI(baseUrl.trimEnd('/'))
        require(uri.scheme == "https" || (uri.scheme == "http" && uri.host == "127.0.0.1")) {
            "LAJU API baseUrl must use HTTPS (SECURITY §5.1)"
        }
        normalizedBase = uri.toString()
    }

    override fun getAccount(): ApiOutcome<AccountInfo> =
        request("GET", "/v1/me", null, null) { json ->
            AccountInfo(
                ownerId = json.getString("owner_id"),
                accountStatus = AccountStatus.valueOf(json.getString("account_status")),
                aal = json.getString("aal"),
                apiVersion = json.getString("api_version"),
                schemaVersion = json.getInt("schema_version"),
                serverTimeUtc = json.getString("server_time"),
            )
        }

    override fun listVehicles(limit: Int, cursor: String?): ApiOutcome<Page<VehicleSnapshot>> {
        val query = buildQuery("limit" to limit.toString(), "cursor" to cursor)
        return request("GET", "/v1/vehicles$query", null, null) { json ->
            val items = json.getJSONArray("items")
            Page(List(items.length()) { i -> parseSnapshot(items.getJSONObject(i)) }, json.optStringOrNull("next_cursor"))
        }
    }

    override fun getVehicle(vehicleId: String): ApiOutcome<VehicleSnapshot> =
        request("GET", "/v1/vehicles/$vehicleId", null, null) { json ->
            parseSnapshot(json.getJSONObject("snapshot"))
        }

    override fun listTrips(
        vehicleId: String,
        limit: Int,
        cursor: String?,
    ): ApiOutcome<Page<TripSummary>> {
        val query = buildQuery("limit" to limit.toString(), "cursor" to cursor)
        return request("GET", "/v1/vehicles/$vehicleId/trips$query", null, null) { json ->
            val items = json.getJSONArray("items")
            Page(
                List(items.length()) { i ->
                val o = items.getJSONObject(i)
                TripSummary(
                    tripId = o.getString("trip_id"),
                    sourceId = o.getString("source_id"),
                    cycleId = o.optStringOrNull("cycle_id"),
                    anchorId = o.getString("anchor_id"),
                    startedAtUtc = o.getString("started_at"),
                    endedAtUtc = o.getString("ended_at"),
                    durationS = o.getInt("duration_s"),
                    distanceM = o.getInt("distance_m"),
                    averageKmh = o.getDouble("average_kmh"),
                    peakKmh = if (o.isNull("peak_kmh")) null else o.getDouble("peak_kmh"),
                    acceptedPoints = o.getInt("accepted_points"),
                    gapS = o.getInt("gap_s"),
                    quality = TripQuality.valueOf(o.getString("quality")),
                    filterVersion = o.getString("filter_version"),
                )
            },
                json.optStringOrNull("next_cursor"),
            )
        }
    }

    override fun submitTrip(
        vehicleId: String,
        trip: TripSummary,
        idempotencyKey: String,
    ): ApiOutcome<Long> {
        val body = JSONObject().apply {
            put("trip_id", trip.tripId)
            put("source_id", trip.sourceId)
            put("cycle_id", trip.cycleId ?: JSONObject.NULL)
            put("anchor_id", trip.anchorId)
            put("started_at", trip.startedAtUtc)
            put("ended_at", trip.endedAtUtc)
            put("duration_s", trip.durationS)
            put("distance_m", trip.distanceM)
            put("peak_kmh", trip.peakKmh ?: JSONObject.NULL)
            put("accepted_points", trip.acceptedPoints)
            put("gap_s", trip.gapS)
            put("quality", trip.quality.name)
            put("filter_version", trip.filterVersion)
        }
        return request("POST", "/v1/vehicles/$vehicleId/trips", body.toString(), idempotencyKey) { json ->
            json.getLong("estimate_after_m")
        }
    }

    /**
     * Sends the canonical body frozen at finalisation, byte for byte, with its original key (ARCHITECTURE §9).
     * Retries after a lost response replay the server receipt; they never add meters twice.
     */
    fun submitCanonicalTrip(vehicleId: String, canonicalBody: String, idempotencyKey: String): ApiOutcome<TripAccepted> =
        request("POST", "/v1/vehicles/$vehicleId/trips", canonicalBody, idempotencyKey) { json ->
            TripAccepted(
                eventId = json.getString("event_id"),
                appliedSeq = json.getLong("applied_seq"),
                estimateAfterM = json.getLong("estimate_after_m"),
                reminderCycleId = json.optStringOrNull("reminder_cycle_id"),
            )
        }

    override fun reconcile(
        vehicleId: String,
        knownVersion: Long,
        pendingEventIds: List<String>,
    ): ApiOutcome<ReconcileResult> {
        val body = JSONObject().apply {
            put("known_version", knownVersion)
            put("pending_event_ids", JSONArray(pendingEventIds))
        }
        return request("POST", "/v1/vehicles/$vehicleId/reconcile", body.toString(), null) { json ->
            val memArr = json.getJSONArray("membership")
            val membership = List(memArr.length()) { i ->
                val m = memArr.getJSONObject(i)
                EventMembership(
                    eventId = m.getString("event_id"),
                    applied = m.getString("status") == "APPLIED",
                    appliedSeq = if (m.isNull("applied_seq")) null else m.getLong("applied_seq"),
                    payloadHash = m.optStringOrNull("payload_hash"),
                )
            }
            ReconcileResult(
                snapshot = parseSnapshot(json.getJSONObject("snapshot")),
                membership = membership,
                serverTimeUtc = json.getString("server_time"),
            )
        }
    }

    override fun listReminders(vehicleId: String): ApiOutcome<Pair<ReminderSummary?, List<ReminderSummary>>> =
        request("GET", "/v1/vehicles/$vehicleId/reminders", null, null) { json ->
            val active = if (json.isNull("active")) null else parseReminder(json.getJSONObject("active"))
            val closedArr = json.getJSONArray("closed")
            val closed = List(closedArr.length()) { i -> parseReminder(closedArr.getJSONObject(i)) }
            active to closed
        }

    override fun listServices(vehicleId: String): ApiOutcome<List<ServiceRecord>> =
        request("GET", "/v1/vehicles/$vehicleId/services", null, null) { json ->
            val items = json.getJSONArray("items")
            List(items.length()) { i ->
                val o = items.getJSONObject(i)
                ServiceRecord(
                    serviceId = o.getString("service_id"),
                    closedCycleId = o.getString("closed_cycle_id"),
                    newCycleId = o.getString("new_cycle_id"),
                    anchorId = o.getString("anchor_id"),
                    serviceDate = o.getString("service_date"),
                    observedAtUtc = o.getString("observed_at"),
                    panelM = o.getLong("panel_m"),
                    beforeM = o.getLong("before_m"),
                    deltaM = o.getLong("delta_m"),
                    workType = o.getString("work_type"),
                    notes = o.optStringOrNull("notes"),
                    nextDueM = if (o.isNull("next_due_m")) null else o.getLong("next_due_m"),
                    nextDueDate = o.optStringOrNull("next_due_date"),
                )
            }
        }

    override fun listAdjustments(vehicleId: String): ApiOutcome<List<AdjustmentRecord>> =
        request("GET", "/v1/vehicles/$vehicleId/adjustments", null, null) { json ->
            val items = json.getJSONArray("items")
            List(items.length()) { i ->
                val o = items.getJSONObject(i)
                AdjustmentRecord(
                    adjustmentId = o.getString("adjustment_id"),
                    anchorId = o.getString("anchor_id"),
                    beforeM = o.getLong("before_m"),
                    afterM = o.getLong("after_m"),
                    deltaM = o.getLong("delta_m"),
                    observedAtUtc = o.getString("observed_at"),
                    reason = o.getString("reason"),
                )
            }
        }

    fun createReauthProof(action: String, password: String): ApiOutcome<String> {
        val body = JSONObject().apply {
            put("action", action)
            put("password", password)
        }
        return request("POST", "/v1/auth/reauth", body.toString(), null) { json ->
            json.getString("reauth_proof")
        }
    }

    override fun getDeletionStatus(): ApiOutcome<DeletionInfo> =
        request("GET", "/v1/account/deletion", null, null) { json ->
            DeletionInfo(
                accountStatus = AccountStatus.valueOf(json.getString("account_status")),
                deletionId = json.optStringOrNull("deletion_id"),
                status = DeletionStatus.valueOf(json.getString("status")),
                requestedAtUtc = json.optStringOrNull("requested_at"),
                updatedAtUtc = json.optStringOrNull("updated_at"),
            )
        }

    private fun <T> request(
        method: String,
        path: String,
        body: String?,
        idempotencyKey: String?,
        parser: (JSONObject) -> T,
    ): ApiOutcome<T> {
        val token = accessTokenProvider()
            ?: return ApiOutcome.Failure(
                ApiErrorEnvelope(401, "AUTH_REQUIRED", "auth.required", false, "local"),
            )
        val conn = (URI(normalizedBase + path).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false // SECURITY §5.1: never forward bearer across redirects
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (idempotencyKey != null) setRequestProperty("Idempotency-Key", idempotencyKey)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            if (code in 200..299) {
                ApiOutcome.Success(parser(json))
            } else {
                val err = json.optJSONObject("error")
                val retryAfter = conn.getHeaderField("Retry-After")?.toIntOrNull()
                ApiOutcome.Failure(
                    ApiErrorEnvelope(
                        httpStatus = code,
                        code = err?.optString("code", "HTTP_$code") ?: "HTTP_$code",
                        messageKey = err?.optString("message_key", "error.unknown") ?: "error.unknown",
                        retryable = err?.optBoolean("retryable", code >= 500 || code == 429) ?: false,
                        requestId = err?.optString("request_id", "unknown") ?: "unknown",
                        retryAfterSeconds = retryAfter,
                    ),
                )
            }
        } catch (_: IOException) {
            ApiOutcome.Failure(
                ApiErrorEnvelope(0, "NETWORK_UNAVAILABLE", "error.network_unavailable", true, "local"),
            )
        } catch (_: JSONException) {
            // Non-JSON body (e.g. gateway HTML 502) or missing field: report, never crash the caller.
            ApiOutcome.Failure(
                ApiErrorEnvelope(0, "INVALID_RESPONSE", "error.invalid_response", true, "local"),
            )
        } catch (_: IllegalArgumentException) {
            // Unknown enum value from a newer server contract.
            ApiOutcome.Failure(
                ApiErrorEnvelope(0, "INVALID_RESPONSE", "error.invalid_response", false, "local"),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun parseSnapshot(o: JSONObject): VehicleSnapshot {
        val cycleObj = o.optJSONObject("cycle")
        val remObj = o.optJSONObject("reminder")
        return VehicleSnapshot(
            vehicleId = o.getString("vehicle_id"),
            type = VehicleType.valueOf(o.getString("type")),
            alias = o.getString("alias"),
            brand = o.optStringOrNull("brand"),
            model = o.optStringOrNull("model"),
            year = if (o.isNull("year")) null else o.getInt("year"),
            version = o.getLong("version"),
            eventSeq = o.getLong("event_seq"),
            estimateM = o.getLong("estimate_m"),
            anchorId = o.getString("anchor_id"),
            anchorPanelM = o.getLong("anchor_panel_m"),
            anchorSeq = o.getLong("anchor_seq"),
            anchorEffectiveAtUtc = o.getString("anchor_effective_at"),
            activeSourceId = o.optStringOrNull("active_source_id"),
            cycle = cycleObj?.let { c ->
                ServiceCycle(
                    cycleId = c.getString("cycle_id"),
                    ordinal = c.getInt("ordinal"),
                    mode = ScheduleMode.valueOf(c.getString("mode")),
                    servicePanelM = if (c.isNull("service_panel_m")) null else c.getLong("service_panel_m"),
                    serviceDate = c.optStringOrNull("service_date"),
                    intervalM = if (c.isNull("interval_m")) null else c.getLong("interval_m"),
                    intervalMonths = if (c.isNull("interval_months")) null else c.getInt("interval_months"),
                    dueM = if (c.isNull("due_m")) null else c.getLong("due_m"),
                    dueDate = c.optStringOrNull("due_date"),
                    remainingM = if (c.isNull("remaining_m")) null else c.getLong("remaining_m"),
                    zone = c.getString("zone"),
                    reference = c.optStringOrNull("reference"),
                    referenceKind = ReferenceKind.valueOf(c.getString("reference_kind")),
                )
            },
            dueM = if (o.isNull("due_m")) null else o.getLong("due_m"),
            dueDate = o.optStringOrNull("due_date"),
            remainingM = if (o.isNull("remaining_m")) null else o.getLong("remaining_m"),
            reminderState = ReminderState.valueOf(o.getString("reminder_state")),
            reminder = remObj?.let(::parseReminder),
        )
    }

    private fun parseReminder(o: JSONObject): ReminderSummary = ReminderSummary(
        cycleId = o.getString("cycle_id"),
        state = ReminderState.valueOf(o.getString("state")),
        reasonMask = o.getInt("reason_mask"),
        triggerM = if (o.isNull("trigger_m")) null else o.getLong("trigger_m"),
        triggerDate = o.optStringOrNull("trigger_date"),
        createdAtUtc = o.getString("created_at"),
        readAtUtc = o.optStringOrNull("read_at"),
        closedAtUtc = o.optStringOrNull("closed_at"),
    )

    private fun buildQuery(vararg params: Pair<String, String?>): String {
        val pairs = params.mapNotNull { (k, v) ->
            v?.let { "$k=${URLEncoder.encode(it, "UTF-8")}" }
        }
        return if (pairs.isEmpty()) "" else "?" + pairs.joinToString("&")
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}

data class TripAccepted(
    val eventId: String,
    val appliedSeq: Long,
    val estimateAfterM: Long,
    val reminderCycleId: String?,
)
