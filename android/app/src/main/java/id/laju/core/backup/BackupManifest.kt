package id.laju.core.backup

import id.laju.core.data.OutboxCommand
import id.laju.core.data.OutboxState
import id.laju.core.database.OutboxEntity
import id.laju.core.database.ReminderLocalEntity
import id.laju.core.database.TripLocalEntity
import id.laju.core.database.TripSyncState
import id.laju.core.database.VehicleSnapshotEntity
import id.laju.core.model.TripQuality
import id.laju.core.model.VehicleType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant

/**
 * Decrypted backup content (SECURITY §10.3). Holds no token, key, raw GPS route, session checkpoint or the
 * device writer source: a restored device must still obtain the source through an online transfer (A08).
 */
data class BackupManifest(
    val exportId: String,
    val createdAtUtc: String,
    val ownerId: String,
    val appVersion: String,
    val vehicles: List<VehicleSnapshotEntity>,
    val trips: List<TripLocalEntity>,
    val outbox: List<OutboxEntity>,
    val reminders: List<ReminderLocalEntity>,
)

object BackupManifestCodec {
    const val FORMAT = "laju-backup-manifest"
    const val SCHEMA_VERSION = 1
    const val RESTORED_UNVERIFIED = "RESTORED_UNVERIFIED"
    private const val MAX_ITEMS = 200_000
    private const val MAX_STRING = 8_192
    private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val PENDING_OUTBOX = setOf(OutboxState.PENDING, OutboxState.RETRY, OutboxState.IN_FLIGHT, OutboxState.HOLD_AUTH).map { it.name }.toSet()

    fun isRestorableOutbox(state: String) = state in PENDING_OUTBOX

    fun encode(m: BackupManifest): String = JSONObject()
        .put("format", FORMAT)
        .put("schema_version", SCHEMA_VERSION)
        .put("export_id", m.exportId)
        .put("created_at", m.createdAtUtc)
        .put("owner_id", m.ownerId)
        .put("app_version", m.appVersion)
        .put("vehicles", JSONArray(m.vehicles.map(::vehicleJson)))
        .put("trips", JSONArray(m.trips.map(::tripJson)))
        .put("outbox", JSONArray(m.outbox.map(::outboxJson)))
        .put("reminders", JSONArray(m.reminders.map(::reminderJson)))
        .toString()

    /** Strict parse: allowlisted fields, bounded sizes, typed values and cross references (§10.3 step 3). */
    fun decode(json: String, expectedOwner: String, nowMs: Long): BackupManifest = try {
        val o = JSONObject(json)
        keys(o, "format", "schema_version", "export_id", "created_at", "owner_id", "app_version", "vehicles", "trips", "outbox", "reminders")
        check(o.getString("format") == FORMAT && o.getInt("schema_version") == SCHEMA_VERSION)
        val owner = uuid(o, "owner_id")
        check(owner == expectedOwner) // never reassign another account's data silently (§10.3 step 4)
        val vehicles = list(o, "vehicles") { v ->
            keys(v, "vehicle_id", "type", "alias", "version", "event_seq", "estimate_m", "anchor_id", "anchor_panel_m",
                "anchor_effective_at", "active_source_id", "active_cycle_id", "due_m", "due_date", "fetched_at_ms", "cycle_zone")
            VehicleSnapshotEntity(
                vehicleId = uuid(v, "vehicle_id"),
                type = VehicleType.valueOf(v.getString("type")).name,
                alias = str(v, "alias", 100),
                version = long(v, "version", 1),
                eventSeq = long(v, "event_seq", 0),
                estimateM = long(v, "estimate_m", 0),
                anchorId = uuid(v, "anchor_id"),
                anchorPanelM = long(v, "anchor_panel_m", 0),
                anchorEffectiveAt = instant(v, "anchor_effective_at", nowMs),
                activeSourceId = optUuid(v, "active_source_id"),
                activeCycleId = optUuid(v, "active_cycle_id"),
                dueM = if (v.isNull("due_m")) null else long(v, "due_m", 0),
                dueDate = if (v.isNull("due_date")) null else str(v, "due_date", 10).also { java.time.LocalDate.parse(it) },
                fetchedAtMs = long(v, "fetched_at_ms", 0),
                cycleZone = if (v.isNull("cycle_zone")) null else str(v, "cycle_zone", 64).also { java.time.ZoneId.of(it) },
            )
        }
        val vehicleIds = unique(vehicles.map { it.vehicleId })
        val trips = list(o, "trips") { t ->
            keys(t, "trip_id", "vehicle_id", "canonical_body", "distance_m", "quality", "sync_state", "applied_seq", "created_at_ms")
            val tripId = uuid(t, "trip_id")
            val body = str(t, "canonical_body", 4_096)
            val canonical = JSONObject(body)
            val distance = long(t, "distance_m", 1).toInt()
            check(canonical.getString("trip_id") == tripId && canonical.getLong("distance_m") == distance.toLong())
            val state = str(t, "sync_state", 16)
            check(state in setOf(TripSyncState.PENDING, TripSyncState.DONE, TripSyncState.CONFLICT, TripSyncState.REJECTED))
            val applied = if (t.isNull("applied_seq")) null else long(t, "applied_seq", 1)
            check((state == TripSyncState.DONE) == (applied != null))
            TripLocalEntity(
                tripId = tripId,
                vehicleId = uuid(t, "vehicle_id").also { check(it in vehicleIds) },
                canonicalBody = body,
                distanceM = distance,
                quality = TripQuality.valueOf(t.getString("quality")).name,
                syncState = state,
                appliedSeq = applied,
                createdAtMs = long(t, "created_at_ms", 0),
            )
        }
        val tripsById = trips.associateBy { it.tripId }
        check(tripsById.size == trips.size)
        val outbox = list(o, "outbox") { e ->
            keys(e, "event_id", "vehicle_id", "command", "body", "idempotency_key", "created_at_ms")
            val eventId = uuid(e, "event_id")
            val trip = tripsById[eventId]
            val body = str(e, "body", 4_096)
            // Only an unsent trip may carry a queued submission, byte-identical to its frozen body.
            check(trip != null && trip.syncState == TripSyncState.PENDING && trip.canonicalBody == body)
            check(e.getString("command") == OutboxCommand.SUBMIT_TRIP)
            OutboxEntity(
                eventId = eventId,
                vehicleId = uuid(e, "vehicle_id").also { check(it == trip.vehicleId) },
                command = OutboxCommand.SUBMIT_TRIP,
                body = body,
                idempotencyKey = uuid(e, "idempotency_key"),
                state = OutboxState.PENDING.name,
                // Another device may already have sent it: the drainer reconciles before re-sending.
                lastError = RESTORED_UNVERIFIED,
                createdAtMs = long(e, "created_at_ms", 0),
            )
        }
        val queued = unique(outbox.map { it.eventId })
        unique(outbox.map { it.idempotencyKey })
        // An unsent trip without its queue entry could never sync and would be counted forever.
        check(trips.filter { it.syncState == TripSyncState.PENDING }.all { it.tripId in queued })
        val reminders = list(o, "reminders") { r ->
            keys(r, "vehicle_id", "cycle_id", "provisional", "read_at_utc", "created_at_ms")
            ReminderLocalEntity(
                vehicleId = uuid(r, "vehicle_id").also { check(it in vehicleIds) },
                cycleId = uuid(r, "cycle_id"),
                provisional = r.getBoolean("provisional"),
                readAtUtc = if (r.isNull("read_at_utc")) null else instant(r, "read_at_utc", nowMs),
                createdAtMs = long(r, "created_at_ms", 0),
            )
        }
        BackupManifest(
            exportId = uuid(o, "export_id"),
            createdAtUtc = instant(o, "created_at", nowMs),
            ownerId = owner,
            appVersion = str(o, "app_version", 32),
            vehicles = vehicles,
            trips = trips,
            outbox = outbox,
            reminders = reminders,
        )
    } catch (_: JSONException) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    } catch (_: IllegalStateException) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    } catch (_: IllegalArgumentException) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    } catch (_: java.time.DateTimeException) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    }

    /** Plain CSV of trip history (UI10 warns it is readable by anyone). Values are UUID/ISO/number/enum only. */
    fun tripsCsv(trips: List<TripLocalEntity>): String = buildString {
        append("trip_id,vehicle_id,started_at,ended_at,duration_s,distance_m,peak_kmh,quality,sync_state\n")
        for (t in trips) {
            val c = JSONObject(t.canonicalBody)
            listOf(
                t.tripId, t.vehicleId, c.getString("started_at"), c.getString("ended_at"),
                c.getLong("duration_s").toString(), t.distanceM.toString(),
                if (c.isNull("peak_kmh")) "" else String.format(java.util.Locale.ROOT, "%.2f", c.getDouble("peak_kmh")), t.quality, t.syncState,
            ).joinTo(this, ",")
            append('\n')
        }
    }

    private fun vehicleJson(v: VehicleSnapshotEntity) = JSONObject()
        .put("vehicle_id", v.vehicleId).put("type", v.type).put("alias", v.alias).put("version", v.version)
        .put("event_seq", v.eventSeq).put("estimate_m", v.estimateM).put("anchor_id", v.anchorId)
        .put("anchor_panel_m", v.anchorPanelM).put("anchor_effective_at", v.anchorEffectiveAt)
        .put("active_source_id", v.activeSourceId ?: JSONObject.NULL).put("active_cycle_id", v.activeCycleId ?: JSONObject.NULL)
        .put("due_m", v.dueM ?: JSONObject.NULL).put("due_date", v.dueDate ?: JSONObject.NULL).put("fetched_at_ms", v.fetchedAtMs)
        .put("cycle_zone", v.cycleZone ?: JSONObject.NULL)

    private fun tripJson(t: TripLocalEntity) = JSONObject()
        .put("trip_id", t.tripId).put("vehicle_id", t.vehicleId).put("canonical_body", t.canonicalBody)
        .put("distance_m", t.distanceM).put("quality", t.quality).put("sync_state", t.syncState)
        .put("applied_seq", t.appliedSeq ?: JSONObject.NULL).put("created_at_ms", t.createdAtMs)

    private fun outboxJson(e: OutboxEntity) = JSONObject()
        .put("event_id", e.eventId).put("vehicle_id", e.vehicleId).put("command", e.command).put("body", e.body)
        .put("idempotency_key", e.idempotencyKey).put("created_at_ms", e.createdAtMs)

    private fun reminderJson(r: ReminderLocalEntity) = JSONObject()
        .put("vehicle_id", r.vehicleId).put("cycle_id", r.cycleId).put("provisional", r.provisional)
        .put("read_at_utc", r.readAtUtc ?: JSONObject.NULL).put("created_at_ms", r.createdAtMs)

    private fun keys(o: JSONObject, vararg allowed: String) {
        check(o.length() == allowed.size && allowed.all(o::has)) // exact field set: unknown or missing = reject
    }

    private fun <T> list(o: JSONObject, name: String, parse: (JSONObject) -> T): List<T> {
        val arr = o.getJSONArray(name)
        check(arr.length() <= MAX_ITEMS)
        return List(arr.length()) { parse(arr.getJSONObject(it)) }
    }

    private fun str(o: JSONObject, name: String, max: Int): String {
        check(o.get(name) is String)
        return o.getString(name).also { check(it.length <= minOf(max, MAX_STRING)) }
    }

    private fun uuid(o: JSONObject, name: String) = str(o, name, 36).also { check(UUID.matches(it)) }

    private fun optUuid(o: JSONObject, name: String) = if (o.isNull(name)) null else uuid(o, name)

    private fun long(o: JSONObject, name: String, min: Long): Long {
        val v = o.get(name)
        check(v is Int || v is Long) // no floats, no numeric strings
        return (v as Number).toLong().also { check(it in min..MAX_SAFE_INTEGER) }
    }

    private fun instant(o: JSONObject, name: String, nowMs: Long): String =
        str(o, name, 40).also { check(Instant.parse(it).toEpochMilli() <= nowMs + 86_400_000L) }

    private fun <T> unique(items: List<T>): Set<T> = items.toSet().also { check(it.size == items.size) }

    private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L
}

/** What a restore would do; computed inside the same Room transaction that applies it. */
data class RestorePlan(
    val vehicles: List<VehicleSnapshotEntity>,
    val newTrips: List<TripLocalEntity>,
    val newOutbox: List<OutboxEntity>,
    val reminders: List<ReminderLocalEntity>,
    val duplicateTrips: Int,
    val conflictTripIds: List<String>,
) {
    data class Summary(val newTrips: Int, val duplicateTrips: Int, val conflictTrips: Int, val queuedForSync: Int)

    val summary get() = Summary(newTrips.size, duplicateTrips, conflictTripIds.size, newOutbox.size)

    companion object {
        /**
         * Same trip id + same canonical body = duplicate (skipped); same id + different body = conflict
         * (kept out, never overwritten). IDs are preserved so dedup works across devices (§10.3 step 5).
         */
        fun plan(m: BackupManifest, existingBodies: Map<String, String>, existingOutboxKeys: Map<String, String>): RestorePlan {
            val conflicts = mutableListOf<String>()
            var duplicates = 0
            val newTrips = m.trips.filter { t ->
                when (val existing = existingBodies[t.tripId]) {
                    null -> true
                    t.canonicalBody -> false.also { duplicates++ }
                    else -> false.also { conflicts += t.tripId }
                }
            }
            val candidates = newTrips.map { it.tripId }.toSet()
            val usedKeys = existingOutboxKeys.values.toSet()
            val newOutbox = m.outbox.filter { e ->
                e.eventId in candidates && e.eventId !in existingOutboxKeys && e.idempotencyKey !in usedKeys
            }
            // An unsent trip whose queue entry cannot be restored would never sync: hold it back as a conflict.
            val queued = newOutbox.map { it.eventId }.toSet()
            val (restorable, orphaned) = newTrips.partition { it.syncState != TripSyncState.PENDING || it.tripId in queued }
            conflicts += orphaned.map { it.tripId }
            return RestorePlan(m.vehicles, restorable, newOutbox, m.reminders, duplicates, conflicts)
        }
    }
}
