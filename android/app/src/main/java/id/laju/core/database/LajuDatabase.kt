package id.laju.core.database

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import id.laju.core.model.ReminderSummary
import kotlinx.coroutines.flow.Flow
import java.security.MessageDigest

// ARCHITECTURE §6.1: Room is the UI source of truth. One database file per account (opaque hash name).
// ponytail: service/adjustment drafts, history_cache and sync_meta tables come with R1.4/R3.7 screens.

object SessionState {
    const val WAITING_FIX = "WAITING_FIX"
    const val RECORDING = "RECORDING"
    const val FINALIZING = "FINALIZING"
    const val INTERRUPTED = "INTERRUPTED"
    const val REVIEW_REQUIRED = "REVIEW_REQUIRED"
    const val COMPLETED = "COMPLETED"
    const val DISCARDED = "DISCARDED"
    const val CANCELLED = "CANCELLED"
}

object TripSyncState {
    const val PENDING = "PENDING"
    const val DONE = "DONE"
    const val CONFLICT = "CONFLICT"
    const val REJECTED = "REJECTED"
}

@Entity(tableName = "vehicle_snapshot")
data class VehicleSnapshotEntity(
    @PrimaryKey @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    val type: String,
    val alias: String,
    val version: Long,
    @ColumnInfo(name = "event_seq") val eventSeq: Long,
    @ColumnInfo(name = "estimate_m") val estimateM: Long,
    @ColumnInfo(name = "anchor_id") val anchorId: String,
    @ColumnInfo(name = "anchor_panel_m") val anchorPanelM: Long,
    @ColumnInfo(name = "anchor_effective_at") val anchorEffectiveAt: String,
    @ColumnInfo(name = "active_source_id") val activeSourceId: String?,
    @ColumnInfo(name = "active_cycle_id") val activeCycleId: String?,
    @ColumnInfo(name = "due_m") val dueM: Long?,
    @ColumnInfo(name = "due_date") val dueDate: String?,
    /** Device clock when this snapshot was fetched; display freshness only, never business logic. */
    @ColumnInfo(name = "fetched_at_ms") val fetchedAtMs: Long,
    /** IANA zone of the active cycle: its calendar decides when a time-based reminder is due. */
    @ColumnInfo(name = "cycle_zone") val cycleZone: String? = null,
)

/**
 * ARCHITECTURE A08 / §6 source_snapshot: the writer source THIS device created and the server accepted
 * (create vehicle or online source transfer). Without a row here the device is read-only for tracking.
 */
@Entity(tableName = "device_source")
data class DeviceSourceEntity(
    @PrimaryKey @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "source_id") val sourceId: String,
    @ColumnInfo(name = "confirmed_at_ms") val confirmedAtMs: Long,
)

/** One row per recording attempt. Coordinates are never stored here (TRACKING_ENGINE §9.1). */
@Entity(tableName = "trip_session", indices = [Index("state")])
data class TripSessionEntity(
    @PrimaryKey @ColumnInfo(name = "trip_id") val tripId: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "source_id") val sourceId: String,
    @ColumnInfo(name = "cycle_id") val cycleId: String?,
    @ColumnInfo(name = "anchor_id") val anchorId: String,
    val generation: Long,
    val state: String,
    @ColumnInfo(name = "filter_version") val filterVersion: String,
    @ColumnInfo(name = "started_at_utc") val startedAtUtc: String? = null,
    @ColumnInfo(name = "start_elapsed_ns") val startElapsedNs: Long? = null,
    @ColumnInfo(name = "checkpoint_elapsed_ns") val checkpointElapsedNs: Long? = null,
    @ColumnInfo(name = "checkpoint_revision") val checkpointRevision: Long = 0,
    @ColumnInfo(name = "boot_count") val bootCount: Int,
    @ColumnInfo(name = "distance_accumulator_m") val distanceAccumulatorM: Double = 0.0,
    @ColumnInfo(name = "peak_speed_mps") val peakSpeedMps: Double? = null,
    @ColumnInfo(name = "accepted_points") val acceptedPoints: Int = 0,
    @ColumnInfo(name = "positive_segments") val positiveSegments: Int = 0,
    @ColumnInfo(name = "closed_gap_ns") val closedGapNs: Long = 0,
    @ColumnInfo(name = "open_gap_start_ns") val openGapStartNs: Long? = null,
    @ColumnInfo(name = "last_qualified_ns") val lastQualifiedNs: Long? = null,
    @ColumnInfo(name = "review_required") val reviewRequired: Boolean = false,
    /** Frozen canonical body of a PARTIAL trip awaiting the owner's decision; not yet eligible. */
    @ColumnInfo(name = "review_payload") val reviewPayload: String? = null,
    @ColumnInfo(name = "review_distance_m") val reviewDistanceM: Int? = null,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)

/** Immutable once written; contributes to the local projection until covered by a snapshot. */
@Entity(tableName = "trip_local", indices = [Index("vehicle_id")])
data class TripLocalEntity(
    @PrimaryKey @ColumnInfo(name = "trip_id") val tripId: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "canonical_body") val canonicalBody: String,
    @ColumnInfo(name = "distance_m") val distanceM: Int,
    val quality: String,
    @ColumnInfo(name = "sync_state") val syncState: String,
    @ColumnInfo(name = "applied_seq") val appliedSeq: Long? = null,
    @ColumnInfo(name = "sync_error") val syncError: String? = null,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)

@Entity(
    tableName = "outbox",
    indices = [Index(value = ["idempotency_key"], unique = true), Index("state"), Index("vehicle_id")],
)
data class OutboxEntity(
    @PrimaryKey @ColumnInfo(name = "event_id") val eventId: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    val command: String,
    val body: String,
    @ColumnInfo(name = "idempotency_key") val idempotencyKey: String,
    val state: String,
    val attempts: Int = 0,
    @ColumnInfo(name = "retry_at_ms") val retryAtMs: Long? = null,
    @ColumnInfo(name = "lease_id") val leaseId: String? = null,
    @ColumnInfo(name = "lease_expires_at_ms") val leaseExpiresAtMs: Long? = null,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)

/** Unique per (vehicle, cycle) so the confirmed reminder replaces the provisional one, never duplicates it. */
@Entity(tableName = "reminder_local", primaryKeys = ["vehicle_id", "cycle_id"])
data class ReminderLocalEntity(
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "cycle_id") val cycleId: String,
    val provisional: Boolean,
    @ColumnInfo(name = "read_at_utc") val readAtUtc: String? = null,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)

@Dao
abstract class SnapshotDao {
    @Query("SELECT * FROM vehicle_snapshot WHERE vehicle_id = :vehicleId")
    abstract suspend fun get(vehicleId: String): VehicleSnapshotEntity?

    @Query("SELECT * FROM vehicle_snapshot WHERE vehicle_id = :vehicleId")
    abstract fun observe(vehicleId: String): Flow<VehicleSnapshotEntity?>

    @Upsert
    protected abstract suspend fun upsert(entity: VehicleSnapshotEntity)

    /** Reminders of any closed/superseded cycle are obsolete once the official snapshot moves on. */
    @Query("DELETE FROM reminder_local WHERE vehicle_id = :vehicleId AND (:activeCycleId IS NULL OR cycle_id <> :activeCycleId)")
    protected abstract suspend fun deleteStaleReminders(vehicleId: String, activeCycleId: String?)

    @Query("SELECT * FROM reminder_local WHERE vehicle_id = :vehicleId AND cycle_id = :cycleId")
    protected abstract suspend fun reminder(vehicleId: String, cycleId: String): ReminderLocalEntity?

    @Upsert
    protected abstract suspend fun upsertReminder(reminder: ReminderLocalEntity)

    /**
     * Snapshots are monotonic per vehicle: an older server read never overwrites a newer one. The server's
     * reminder for the active cycle replaces the provisional one (PRD §7.5) in the same transaction, keeping
     * a local "read" mark the server has not seen yet.
     */
    @Transaction
    open suspend fun applyIfNewer(entity: VehicleSnapshotEntity, official: ReminderSummary? = null): Boolean {
        val current = get(entity.vehicleId)
        if (current != null && current.version > entity.version) return false
        upsert(entity)
        deleteStaleReminders(entity.vehicleId, entity.activeCycleId)
        if (official != null && official.cycleId == entity.activeCycleId && official.closedAtUtc == null) {
            val local = reminder(entity.vehicleId, official.cycleId)
            upsertReminder(
                ReminderLocalEntity(
                    vehicleId = entity.vehicleId,
                    cycleId = official.cycleId,
                    provisional = false,
                    readAtUtc = official.readAtUtc ?: local?.readAtUtc,
                    createdAtMs = local?.createdAtMs ?: entity.fetchedAtMs,
                ),
            )
        }
        return true
    }

    @Query("SELECT source_id FROM device_source WHERE vehicle_id = :vehicleId")
    abstract suspend fun deviceSource(vehicleId: String): String?

    /** Call only after the server accepted create-vehicle or source-transfer with this source id. */
    @Upsert
    abstract suspend fun saveDeviceSource(source: DeviceSourceEntity)

    @Query("SELECT * FROM vehicle_snapshot WHERE active_cycle_id IS NOT NULL AND due_date IS NOT NULL")
    abstract suspend fun withDueDate(): List<VehicleSnapshotEntity>

    /** Never replaces an existing (official or already provisional) reminder of the same cycle. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addProvisionalReminder(reminder: ReminderLocalEntity): Long // -1 when one exists
}

@Dao
abstract class TrackingDao {
    @Query("SELECT * FROM trip_session WHERE state IN ('WAITING_FIX','RECORDING','FINALIZING') LIMIT 1")
    abstract suspend fun active(): TripSessionEntity?

    @Query("SELECT * FROM trip_session WHERE state IN ('WAITING_FIX','RECORDING','FINALIZING','INTERRUPTED','REVIEW_REQUIRED') ORDER BY created_at_ms DESC LIMIT 1")
    abstract fun observeUnresolved(): Flow<TripSessionEntity?>

    @Query("SELECT * FROM trip_session WHERE trip_id = :tripId")
    abstract suspend fun session(tripId: String): TripSessionEntity?

    @Query("SELECT COUNT(*) FROM trip_session WHERE state IN ('WAITING_FIX','RECORDING','FINALIZING','INTERRUPTED','REVIEW_REQUIRED')")
    protected abstract suspend fun unresolvedCount(): Int

    /** Sessions of one vehicle that are live or still waiting for the owner's review. */
    @Query("SELECT COUNT(*) FROM trip_session WHERE vehicle_id = :vehicleId AND state IN ('WAITING_FIX','RECORDING','FINALIZING','INTERRUPTED','REVIEW_REQUIRED')")
    abstract suspend fun unresolvedCount(vehicleId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertSession(session: TripSessionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertTrip(trip: TripLocalEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertOutbox(event: OutboxEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertReminderIfAbsent(reminder: ReminderLocalEntity)

    @Query("UPDATE trip_session SET state = :state, review_payload = :reviewPayload, review_distance_m = :reviewDistanceM WHERE trip_id = :tripId")
    protected abstract suspend fun setState(tripId: String, state: String, reviewPayload: String?, reviewDistanceM: Int?): Int

    @Query("SELECT COUNT(*) FROM trip_local WHERE trip_id = :tripId")
    protected abstract suspend fun tripExists(tripId: String): Int

    /** Compare-and-set: at most one unresolved session per device (F03, U08/U35). */
    @Transaction
    open suspend fun startSession(session: TripSessionEntity): Boolean {
        if (unresolvedCount() > 0) return false
        insertSession(session)
        return true
    }

    @Query(
        """UPDATE trip_session SET state = :state, started_at_utc = :startedAtUtc, start_elapsed_ns = :startElapsedNs,
        checkpoint_elapsed_ns = :checkpointElapsedNs, checkpoint_revision = :revision,
        distance_accumulator_m = :distanceM, peak_speed_mps = :peakSpeedMps, accepted_points = :acceptedPoints,
        positive_segments = :positiveSegments, closed_gap_ns = :closedGapNs, open_gap_start_ns = :openGapStartNs,
        last_qualified_ns = :lastQualifiedNs, review_required = :reviewRequired
        WHERE trip_id = :tripId AND generation = :generation AND checkpoint_revision < :revision
        AND state IN ('WAITING_FIX','RECORDING')""",
    )
    abstract suspend fun saveCheckpoint(
        tripId: String,
        generation: Long,
        revision: Long,
        state: String,
        startedAtUtc: String?,
        startElapsedNs: Long?,
        checkpointElapsedNs: Long,
        distanceM: Double,
        peakSpeedMps: Double?,
        acceptedPoints: Int,
        positiveSegments: Int,
        closedGapNs: Long,
        openGapStartNs: Long?,
        lastQualifiedNs: Long?,
        reviewRequired: Boolean,
    ): Int

    /**
     * §9.3 step 3: trip_local + outbox + session COMPLETED (+ provisional reminder) in ONE transaction.
     * A crash anywhere rolls everything back; a replay after commit is a no-op.
     */
    @Transaction
    open suspend fun commitTrip(trip: TripLocalEntity, event: OutboxEntity, reminder: ReminderLocalEntity?): Boolean {
        if (tripExists(trip.tripId) > 0) return false
        insertTrip(trip)
        insertOutbox(event)
        reminder?.let { insertReminderIfAbsent(it) }
        check(setState(trip.tripId, SessionState.COMPLETED, null, null) == 1) { "Session missing for trip" }
        return true
    }

    @Transaction
    open suspend fun moveToReview(tripId: String, payload: String?, distanceM: Int?) {
        setState(tripId, SessionState.REVIEW_REQUIRED, payload, distanceM)
    }

    @Transaction
    open suspend fun discard(tripId: String, terminal: String = SessionState.DISCARDED) {
        setState(tripId, terminal, null, null)
    }

    /**
     * Process death / reboot recovery (§9.2): a committed trip is COMPLETED, anything still live is
     * INTERRUPTED for review. Never resumes with an old anchor.
     */
    @Transaction
    open suspend fun recoverAfterProcessDeath(): List<TripSessionEntity> {
        val live = liveSessions()
        val interrupted = mutableListOf<TripSessionEntity>()
        for (s in live) {
            if (tripExists(s.tripId) > 0) {
                setState(s.tripId, SessionState.COMPLETED, null, null)
            } else {
                setState(s.tripId, SessionState.INTERRUPTED, null, null)
                interrupted += s
            }
        }
        return interrupted
    }

    @Query("SELECT * FROM trip_session WHERE state IN ('WAITING_FIX','RECORDING','FINALIZING')")
    protected abstract suspend fun liveSessions(): List<TripSessionEntity>
}

@Dao
abstract class OutboxDao {
    @Query(
        """SELECT * FROM outbox WHERE state = 'PENDING'
        OR (state = 'RETRY' AND retry_at_ms <= :nowMs)
        OR (state = 'IN_FLIGHT' AND lease_expires_at_ms <= :nowMs)
        ORDER BY created_at_ms LIMIT :limit""",
    )
    protected abstract suspend fun eligible(nowMs: Long, limit: Int): List<OutboxEntity>

    @Query("UPDATE outbox SET state = 'IN_FLIGHT', lease_id = :leaseId, lease_expires_at_ms = :expiresAtMs WHERE event_id = :eventId")
    protected abstract suspend fun lease(eventId: String, leaseId: String, expiresAtMs: Long)

    /** Atomic claim with a lease; an expired lease (process death mid-request) is safely re-claimed. */
    @Transaction
    open suspend fun claim(nowMs: Long, leaseId: String, leaseMs: Long, limit: Int = 10): List<OutboxEntity> {
        val batch = eligible(nowMs, limit)
        batch.forEach { lease(it.eventId, leaseId, nowMs + leaseMs) }
        return batch.map { it.copy(state = "IN_FLIGHT", leaseId = leaseId, leaseExpiresAtMs = nowMs + leaseMs) }
    }

    @Query(
        """UPDATE outbox SET state = :state, attempts = attempts + :attemptDelta, retry_at_ms = :retryAtMs,
        last_error = :error, lease_id = NULL, lease_expires_at_ms = NULL
        WHERE event_id = :eventId AND lease_id = :leaseId""",
    )
    abstract suspend fun settle(eventId: String, leaseId: String, state: String, attemptDelta: Int, retryAtMs: Long?, error: String?): Int

    @Query("UPDATE trip_local SET sync_state = :state, applied_seq = :appliedSeq, sync_error = :error WHERE trip_id = :tripId")
    protected abstract suspend fun setTripSync(tripId: String, state: String, appliedSeq: Long?, error: String?)

    /**
     * Outbox row and trip state change together or not at all; a lost lease (another drainer re-claimed
     * the event) changes nothing. Prevents a trip stuck PENDING after its submission is already DONE.
     */
    @Transaction
    open suspend fun settleTrip(
        eventId: String,
        leaseId: String,
        state: String,
        attemptDelta: Int,
        retryAtMs: Long?,
        error: String?,
        tripState: String?,
        appliedSeq: Long?,
    ): Boolean {
        if (settle(eventId, leaseId, state, attemptDelta, retryAtMs, error) != 1) return false
        if (tripState != null) setTripSync(eventId, tripState, appliedSeq, error)
        return true
    }

    @Query("SELECT COUNT(*) FROM outbox WHERE vehicle_id = :vehicleId AND state IN ('PENDING','RETRY','IN_FLIGHT','HOLD_AUTH')")
    abstract suspend fun pendingCount(vehicleId: String): Int

    /**
     * Queued submissions whose fate on the server is unknown: tried before (the answer may have been lost)
     * or restored from a backup (another device may have sent them). Not leased, so never in flight.
     */
    @Query(
        """SELECT * FROM outbox WHERE command = 'SUBMIT_TRIP' AND state IN ('PENDING','RETRY')
        AND (attempts > 0 OR last_error IS NOT NULL) ORDER BY vehicle_id, created_at_ms LIMIT 500""",
    )
    abstract suspend fun needsReconcile(): List<OutboxEntity>

    @Query(
        """UPDATE outbox SET state = :state, last_error = :error, retry_at_ms = NULL, lease_id = NULL,
        lease_expires_at_ms = NULL WHERE event_id = :eventId AND state IN ('PENDING','RETRY')""",
    )
    protected abstract suspend fun resolveUnleased(eventId: String, state: String, error: String?): Int

    /** Reconcile outcome for a queued (unleased) trip; skipped if a drainer claimed it meanwhile. */
    @Transaction
    open suspend fun resolveByReconcile(eventId: String, state: String, tripState: String, appliedSeq: Long?, error: String?): Boolean {
        if (resolveUnleased(eventId, state, error) != 1) return false
        setTripSync(eventId, tripState, appliedSeq, error)
        return true
    }

    @Query("SELECT MIN(retry_at_ms) FROM outbox WHERE state = 'RETRY'")
    abstract suspend fun nextRetryAtMs(): Long?

    @Query("UPDATE outbox SET state = 'PENDING' WHERE state = 'HOLD_AUTH'")
    abstract suspend fun releaseAuthHolds(): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE state IN ('PENDING','RETRY','IN_FLIGHT','HOLD_AUTH')")
    abstract fun observeQueued(): Flow<Int>

    /** Everything a local wipe would lose that the server does not have yet. */
    @Query(
        """SELECT (SELECT COUNT(*) FROM outbox WHERE state IN ('PENDING','RETRY','IN_FLIGHT','HOLD_AUTH'))
        + (SELECT COUNT(*) FROM trip_session WHERE state IN ('WAITING_FIX','RECORDING','FINALIZING','INTERRUPTED','REVIEW_REQUIRED'))
        + (SELECT COUNT(*) FROM service_draft WHERE state = 'DRAFT')""",
    )
    abstract suspend fun unsyncedCount(): Int
}

@Dao
abstract class ProjectionDao {
    /**
     * ARCHITECTURE §6.3: eligible meters not yet covered by the snapshot. A trip the server applied at a
     * sequence above the snapshot still counts until the newer snapshot arrives (never double, never dropped).
     */
    @Query(
        """SELECT COALESCE(SUM(distance_m), 0) FROM trip_local WHERE vehicle_id = :vehicleId
        AND (sync_state = 'PENDING' OR (sync_state = 'DONE' AND applied_seq > :snapshotSeq))""",
    )
    abstract suspend fun uncoveredMeters(vehicleId: String, snapshotSeq: Long): Long

    @Query(
        """SELECT COALESCE(SUM(t.distance_m), 0) FROM trip_local t JOIN vehicle_snapshot v ON v.vehicle_id = t.vehicle_id
        WHERE t.vehicle_id = :vehicleId
        AND (t.sync_state = 'PENDING' OR (t.sync_state = 'DONE' AND t.applied_seq > v.event_seq))""",
    )
    abstract fun observeUncoveredMeters(vehicleId: String): Flow<Long>

    @Query(
        """SELECT r.* FROM reminder_local r JOIN vehicle_snapshot v ON v.vehicle_id = r.vehicle_id
        WHERE r.vehicle_id = :vehicleId AND v.active_cycle_id = r.cycle_id""",
    )
    abstract fun observeReminders(vehicleId: String): Flow<List<ReminderLocalEntity>>
}

data class OutboxKey(
    @ColumnInfo(name = "event_id") val eventId: String,
    @ColumnInfo(name = "idempotency_key") val idempotencyKey: String,
)

data class TripBody(
    @ColumnInfo(name = "trip_id") val tripId: String,
    @ColumnInfo(name = "canonical_body") val canonicalBody: String,
)

/** Export and validated merge-restore (SECURITY §10.3). Never touches sessions or the device writer source. */
@Dao
abstract class BackupDao {
    @Query("SELECT * FROM vehicle_snapshot ORDER BY vehicle_id")
    protected abstract suspend fun snapshots(): List<VehicleSnapshotEntity>

    @Query("SELECT * FROM trip_local ORDER BY created_at_ms, trip_id")
    abstract suspend fun trips(): List<TripLocalEntity>

    @Query("SELECT * FROM outbox WHERE state IN ('PENDING','RETRY','IN_FLIGHT','HOLD_AUTH') ORDER BY created_at_ms")
    protected abstract suspend fun pendingOutbox(): List<OutboxEntity>

    @Query("SELECT * FROM reminder_local ORDER BY vehicle_id, cycle_id")
    protected abstract suspend fun reminders(): List<ReminderLocalEntity>

    data class ExportData(
        val vehicles: List<VehicleSnapshotEntity>,
        val trips: List<TripLocalEntity>,
        val outbox: List<OutboxEntity>,
        val reminders: List<ReminderLocalEntity>,
    )

    /** One read transaction so the backup never pairs a trip with a missing or stale queue entry. */
    @Transaction
    open suspend fun exportData() = ExportData(snapshots(), trips(), pendingOutbox(), reminders())

    @Query("SELECT trip_id, canonical_body FROM trip_local")
    protected abstract suspend fun tripBodies(): List<TripBody>

    @Query("SELECT event_id, idempotency_key FROM outbox")
    protected abstract suspend fun outboxKeys(): List<OutboxKey>

    @Query("SELECT * FROM vehicle_snapshot WHERE vehicle_id = :vehicleId")
    protected abstract suspend fun snapshot(vehicleId: String): VehicleSnapshotEntity?

    @Upsert
    protected abstract suspend fun upsertSnapshot(entity: VehicleSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertTrips(trips: List<TripLocalEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertOutbox(events: List<OutboxEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertReminders(reminders: List<ReminderLocalEntity>)

    @Transaction
    open suspend fun plan(manifest: id.laju.core.backup.BackupManifest): id.laju.core.backup.RestorePlan =
        id.laju.core.backup.RestorePlan.plan(
            manifest,
            tripBodies().associate { it.tripId to it.canonicalBody },
            outboxKeys().associate { it.eventId to it.idempotencyKey },
        )

    /** Plans and applies atomically: any failure rolls the whole restore back; running it twice adds nothing. */
    @Transaction
    open suspend fun restore(manifest: id.laju.core.backup.BackupManifest): id.laju.core.backup.RestorePlan {
        val plan = plan(manifest)
        for (v in plan.vehicles) {
            val current = snapshot(v.vehicleId)
            if (current == null || current.version < v.version) upsertSnapshot(v) // never roll a snapshot back
        }
        insertTrips(plan.newTrips)
        insertOutbox(plan.newOutbox)
        // Active-cycle reminders only: never resurrect a closed cycle's reminder from an older backup.
        insertReminders(plan.reminders.filter { snapshot(it.vehicleId)?.activeCycleId == it.cycleId })
        return plan
    }
}

object ServiceDraftState {
    const val DRAFT = "DRAFT"
    const val SENT = "SENT"
    const val CONFLICT = "CONFLICT"
    const val REJECTED = "REJECTED"
}

/**
 * Offline maintenance record (PRD F08, U52). A draft never closes the official cycle: it is committed online
 * only after the vehicle's trips are resolved and the cycle is revalidated. IDs and the Idempotency-Key are
 * fixed at creation; [baseVersion] is frozen at the first send, so every retry is byte-identical.
 */
@Entity(tableName = "service_draft", indices = [Index("vehicle_id"), Index(value = ["idempotency_key"], unique = true)])
data class ServiceDraftEntity(
    @PrimaryKey @ColumnInfo(name = "service_id") val serviceId: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "cycle_id") val cycleId: String,
    @ColumnInfo(name = "new_cycle_id") val newCycleId: String,
    @ColumnInfo(name = "anchor_id") val anchorId: String,
    @ColumnInfo(name = "idempotency_key") val idempotencyKey: String,
    @ColumnInfo(name = "panel_m") val panelM: Long,
    @ColumnInfo(name = "observed_at") val observedAtUtc: String,
    @ColumnInfo(name = "service_date") val serviceDate: String,
    @ColumnInfo(name = "work_type") val workType: String,
    val notes: String?,
    @ColumnInfo(name = "next_mode") val nextMode: String?,
    @ColumnInfo(name = "next_interval_m") val nextIntervalM: Long?,
    @ColumnInfo(name = "next_interval_months") val nextIntervalMonths: Int?,
    @ColumnInfo(name = "next_zone") val nextZone: String?,
    val state: String = ServiceDraftState.DRAFT,
    @ColumnInfo(name = "base_version") val baseVersion: Long? = null,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)

@Dao
abstract class ServiceDraftDao {
    @Query("SELECT * FROM service_draft WHERE service_id = :serviceId")
    abstract suspend fun get(serviceId: String): ServiceDraftEntity?

    @Query("SELECT * FROM service_draft WHERE vehicle_id = :vehicleId AND state = 'DRAFT' LIMIT 1")
    abstract suspend fun openFor(vehicleId: String): ServiceDraftEntity?

    @Query("SELECT * FROM service_draft WHERE vehicle_id = :vehicleId ORDER BY created_at_ms DESC")
    abstract fun observe(vehicleId: String): Flow<List<ServiceDraftEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insert(draft: ServiceDraftEntity)

    /** At most one open draft per vehicle: a second one would describe the same service twice. */
    @Transaction
    open suspend fun create(draft: ServiceDraftEntity): Boolean {
        if (openFor(draft.vehicleId) != null) return false
        insert(draft)
        return true
    }

    /** Pins the base version the next send will carry (only after the server proved nothing was applied). */
    @Query("UPDATE service_draft SET base_version = :baseVersion WHERE service_id = :serviceId AND state = 'DRAFT'")
    abstract suspend fun pinBaseVersion(serviceId: String, baseVersion: Long): Int

    @Query("UPDATE service_draft SET state = :state, last_error = :error WHERE service_id = :serviceId AND state = 'DRAFT'")
    abstract suspend fun settle(serviceId: String, state: String, error: String?): Int

    /**
     * Discards a draft the server provably does not hold: never sent, or settled as CONFLICT/REJECTED.
     * A sent DRAFT (outcome unknown) and a SENT draft are kept; commit again to learn the outcome.
     */
    @Query(
        """DELETE FROM service_draft WHERE service_id = :serviceId
        AND (state IN ('CONFLICT','REJECTED') OR (state = 'DRAFT' AND base_version IS NULL))""",
    )
    abstract suspend fun discard(serviceId: String): Int
}

@Database(
    entities = [
        VehicleSnapshotEntity::class,
        DeviceSourceEntity::class,
        TripSessionEntity::class,
        TripLocalEntity::class,
        OutboxEntity::class,
        ReminderLocalEntity::class,
        ServiceDraftEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class LajuDatabase : RoomDatabase() {
    abstract fun snapshots(): SnapshotDao
    abstract fun tracking(): TrackingDao
    abstract fun outbox(): OutboxDao
    abstract fun projection(): ProjectionDao
    abstract fun backup(): BackupDao
    abstract fun serviceDrafts(): ServiceDraftDao

    companion object {
        /** Account isolation (ARCHITECTURE §6.1, U43): file name derives from a hash of the verified owner id. */
        fun fileNameFor(ownerId: String): String {
            require(ownerId.matches(Regex("^[0-9a-f-]{36}$"))) { "Owner id must be a lowercase UUID" }
            val digest = MessageDigest.getInstance("SHA-256").digest(ownerId.toByteArray(Charsets.UTF_8))
            return "laju-" + digest.take(12).joinToString("") { "%02x".format(it) } + ".db"
        }

        fun open(context: Context, ownerId: String): LajuDatabase =
            Room.databaseBuilder(context.applicationContext, LajuDatabase::class.java, fileNameFor(ownerId))
                .build()
    }
}
