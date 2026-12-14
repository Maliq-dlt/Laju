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

    /** Provisional reminders of a closed cycle are obsolete once the official snapshot moves on. */
    @Query("DELETE FROM reminder_local WHERE vehicle_id = :vehicleId AND provisional = 1 AND (:activeCycleId IS NULL OR cycle_id <> :activeCycleId)")
    protected abstract suspend fun deleteStaleProvisionalReminders(vehicleId: String, activeCycleId: String?)

    /** Snapshots are monotonic per vehicle: an older server read never overwrites a newer one. */
    @Transaction
    open suspend fun applyIfNewer(entity: VehicleSnapshotEntity): Boolean {
        val current = get(entity.vehicleId)
        if (current != null && current.version > entity.version) return false
        upsert(entity)
        deleteStaleProvisionalReminders(entity.vehicleId, entity.activeCycleId)
        return true
    }

    @Query("SELECT source_id FROM device_source WHERE vehicle_id = :vehicleId")
    abstract suspend fun deviceSource(vehicleId: String): String?

    /** Call only after the server accepted create-vehicle or source-transfer with this source id. */
    @Upsert
    abstract suspend fun saveDeviceSource(source: DeviceSourceEntity)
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
    abstract suspend fun setTripSync(tripId: String, state: String, appliedSeq: Long?, error: String?)

    @Query("SELECT MIN(retry_at_ms) FROM outbox WHERE state = 'RETRY'")
    abstract suspend fun nextRetryAtMs(): Long?

    @Query("UPDATE outbox SET state = 'PENDING' WHERE state = 'HOLD_AUTH'")
    abstract suspend fun releaseAuthHolds(): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE state IN ('PENDING','RETRY','IN_FLIGHT','HOLD_AUTH')")
    abstract fun observeQueued(): Flow<Int>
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

    @Query("SELECT * FROM reminder_local WHERE vehicle_id = :vehicleId")
    abstract fun observeReminders(vehicleId: String): Flow<List<ReminderLocalEntity>>
}

@Database(
    entities = [
        VehicleSnapshotEntity::class,
        DeviceSourceEntity::class,
        TripSessionEntity::class,
        TripLocalEntity::class,
        OutboxEntity::class,
        ReminderLocalEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class LajuDatabase : RoomDatabase() {
    abstract fun snapshots(): SnapshotDao
    abstract fun tracking(): TrackingDao
    abstract fun outbox(): OutboxDao
    abstract fun projection(): ProjectionDao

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
