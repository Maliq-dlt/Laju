package id.laju.core.data

import id.laju.core.database.DeviceSourceEntity
import id.laju.core.database.LajuDatabase
import id.laju.core.database.OutboxEntity
import id.laju.core.database.ReminderLocalEntity
import id.laju.core.database.SessionState
import id.laju.core.database.TripLocalEntity
import id.laju.core.database.TripSessionEntity
import id.laju.core.database.TripSyncState
import id.laju.core.domain.OdometerMath
import id.laju.core.domain.tracking.FILTER_VERSION_GPS1
import id.laju.core.domain.tracking.Gps1Reducer
import id.laju.core.domain.tracking.TrackerCheckpoint
import id.laju.core.domain.tracking.TripFinal
import id.laju.core.domain.tracking.TripFinalQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.util.UUID

/**
 * Session lifecycle over Room (ARCHITECTURE §6.2, TRACKING_ENGINE §9.3).
 * WAITING_FIX → RECORDING → COMPLETED | REVIEW_REQUIRED | DISCARDED; INTERRUPTED after process death.
 */
class LocalTripStore(
    private val db: LajuDatabase,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    sealed interface StartResult {
        data class Started(val session: TripSessionEntity) : StartResult
        data object SessionAlreadyOpen : StartResult
        data object VehicleNotSynced : StartResult
        data object NoActiveSource : StartResult

        /** Another device holds the writer source (A08); recording needs an online source transfer first. */
        data object NotThisDevicesSource : StartResult
    }

    sealed interface FinishResult {
        data object Committed : FinishResult
        data object NeedsReview : FinishResult
        data class Discarded(val reason: String) : FinishResult
    }

    /** Locks vehicle, source, cycle and anchor from the last official snapshot (F03). */
    suspend fun start(vehicleId: String, generation: Long, bootCount: Int): StartResult {
        val snap = db.snapshots().get(vehicleId) ?: return StartResult.VehicleNotSynced
        val source = snap.activeSourceId ?: return StartResult.NoActiveSource
        if (db.snapshots().deviceSource(vehicleId) != source) return StartResult.NotThisDevicesSource
        val session = TripSessionEntity(
            tripId = newId(),
            vehicleId = vehicleId,
            sourceId = source,
            cycleId = snap.activeCycleId,
            anchorId = snap.anchorId,
            generation = generation,
            state = SessionState.WAITING_FIX,
            filterVersion = FILTER_VERSION_GPS1,
            bootCount = bootCount,
            createdAtMs = nowMs(),
        )
        return if (db.tracking().startSession(session)) StartResult.Started(session) else StartResult.SessionAlreadyOpen
    }

    /** Record the writer source after the server accepted create-vehicle or source transfer (A08). */
    suspend fun confirmDeviceSource(vehicleId: String, sourceId: String) =
        db.snapshots().saveDeviceSource(DeviceSourceEntity(vehicleId, sourceId, nowMs()))

    /** Durable, coordinate-free checkpoint; a stale revision never overwrites a newer one. */
    suspend fun checkpoint(session: TripSessionEntity, revision: Long, startedAtUtc: Instant?, cp: TrackerCheckpoint) {
        db.tracking().saveCheckpoint(
            tripId = session.tripId,
            generation = session.generation,
            revision = revision,
            state = if (cp.startElapsedNs == null) SessionState.WAITING_FIX else SessionState.RECORDING,
            startedAtUtc = startedAtUtc?.toString(),
            startElapsedNs = cp.startElapsedNs,
            checkpointElapsedNs = cp.checkpointElapsedNs,
            distanceM = cp.distanceAccumulatorM,
            peakSpeedMps = cp.peakSpeedMps,
            acceptedPoints = cp.acceptedPoints,
            positiveSegments = cp.positiveSegments,
            closedGapNs = cp.closedGapNs,
            openGapStartNs = cp.openGapStartNs,
            lastQualifiedNs = cp.lastQualifiedNs,
            reviewRequired = cp.reviewRequired,
        )
    }

    suspend fun finish(session: TripSessionEntity, final: TripFinal, startedAtUtc: Instant?): FinishResult {
        if (final.quality == TripFinalQuality.INVALID || startedAtUtc == null) {
            db.tracking().discard(session.tripId)
            return FinishResult.Discarded(if (startedAtUtc == null) "no_fix" else "no_valid_segment")
        }
        val (summary, body) = CanonicalTripPayload.build(identity(session), final, startedAtUtc)
        if (final.quality == TripFinalQuality.PARTIAL) {
            // Frozen now, eligible only after the owner accepts the valid portion.
            db.tracking().moveToReview(session.tripId, body, summary.distanceM)
            return FinishResult.NeedsReview
        }
        commit(session, body, summary.distanceM, summary.quality.name)
        return FinishResult.Committed
    }

    /** Screens should call [CloudCommands.acceptReview], which also schedules the upload. */
    suspend fun acceptReview(tripId: String): Boolean {
        val s = db.tracking().session(tripId) ?: return false
        val body = s.reviewPayload ?: return false
        if (s.state != SessionState.REVIEW_REQUIRED) return false
        commit(s, body, requireNotNull(s.reviewDistanceM), "PARTIAL")
        return true
    }

    suspend fun discardReview(tripId: String) = db.tracking().discard(tripId)

    /**
     * Call once on app/process start before any new session. Committed trips become COMPLETED; live ones
     * become reviewable PARTIAL summaries up to the last checkpoint, or are discarded when nothing is valid.
     */
    suspend fun recoverAfterProcessDeath(reducer: Gps1Reducer) {
        for (s in db.tracking().recoverAfterProcessDeath()) {
            val startedAt = s.startedAtUtc?.let(Instant::parse)
            val cpAt = s.checkpointElapsedNs
            if (startedAt == null || cpAt == null) {
                db.tracking().discard(s.tripId)
                continue
            }
            val final = reducer.recover(
                TrackerCheckpoint(
                    generation = s.generation,
                    startElapsedNs = s.startElapsedNs,
                    checkpointElapsedNs = cpAt,
                    distanceAccumulatorM = s.distanceAccumulatorM,
                    peakSpeedMps = s.peakSpeedMps,
                    acceptedPoints = s.acceptedPoints,
                    positiveSegments = s.positiveSegments,
                    closedGapNs = s.closedGapNs,
                    openGapStartNs = s.openGapStartNs,
                    lastQualifiedNs = s.lastQualifiedNs,
                    reviewRequired = s.reviewRequired,
                ),
            )
            if (final.quality == TripFinalQuality.INVALID) {
                db.tracking().discard(s.tripId)
            } else {
                val (summary, body) = CanonicalTripPayload.build(identity(s), final, startedAt)
                db.tracking().moveToReview(s.tripId, body, summary.distanceM)
            }
        }
    }

    /**
     * Provisional time-based reminders (F07, offline): one per open cycle whose due date has arrived in the
     * cycle's own zone. Same (vehicle, cycle) identity as the official reminder, so it is never duplicated;
     * the server's evaluation replaces it. Call on app start and after each sync.
     */
    suspend fun refreshTimeReminders(): Int {
        val now = nowMs()
        var added = 0
        for (s in db.snapshots().withDueDate()) {
            val cycle = s.activeCycleId ?: continue
            if (!OdometerMath.isTimeDue(s.dueDate, s.cycleZone, now)) continue
            val row = db.snapshots().addProvisionalReminder(ReminderLocalEntity(s.vehicleId, cycle, provisional = true, createdAtMs = now))
            if (row != -1L) added++
        }
        return added
    }

    /** Device estimate = official snapshot + uncovered eligible trips (ARCHITECTURE §6.3, B03). */
    fun observeLocalEstimate(vehicleId: String): Flow<Long?> =
        db.snapshots().observe(vehicleId).combine(db.projection().observeUncoveredMeters(vehicleId)) { snap, pending ->
            snap?.let { it.estimateM + pending }
        }

    private suspend fun commit(session: TripSessionEntity, body: String, distanceM: Int, quality: String) {
        val now = nowMs()
        val snap = db.snapshots().get(session.vehicleId)
        // Provisional distance reminder (F07): shares (vehicle, cycle) identity with the official one.
        // Time-based ones come from refreshTimeReminders(), which does not depend on a trip.
        val reminder = snap?.let {
            val estimate = OdometerMath.computeLocalEstimate(
                it.estimateM,
                listOf(db.projection().uncoveredMeters(it.vehicleId, it.eventSeq), distanceM.toLong()).filter { m -> m > 0 },
            )
            val due = it.dueM
            if (session.cycleId != null && due != null && estimate >= due) {
                ReminderLocalEntity(session.vehicleId, session.cycleId, provisional = true, createdAtMs = now)
            } else {
                null
            }
        }
        db.tracking().commitTrip(
            trip = TripLocalEntity(
                tripId = session.tripId,
                vehicleId = session.vehicleId,
                canonicalBody = body,
                distanceM = distanceM,
                quality = quality,
                syncState = TripSyncState.PENDING,
                createdAtMs = now,
            ),
            event = OutboxEntity(
                eventId = session.tripId,
                vehicleId = session.vehicleId,
                command = OutboxCommand.SUBMIT_TRIP,
                body = body,
                idempotencyKey = newId(),
                state = OutboxState.PENDING.name,
                createdAtMs = now,
            ),
            reminder = reminder,
        )
    }

    private fun identity(s: TripSessionEntity) = SessionIdentity(s.tripId, s.vehicleId, s.sourceId, s.cycleId, s.anchorId)
}

/**
 * Serialises orphan-session recovery inside one process. The app start runs it once per account; the
 * recorder runs it before every Start. Because both mark the account under the same lock, the app-start
 * pass can never mistake a session the recorder has just opened for one left by a dead process.
 */
object SessionRecovery {
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val recovered = HashSet<String>()

    suspend fun recover(ownerId: String, store: LocalTripStore, reducer: Gps1Reducer, onlyOnce: Boolean) {
        lock.lock()
        try {
            if (onlyOnce && ownerId in recovered) return
            store.recoverAfterProcessDeath(reducer)
            recovered += ownerId
        } finally {
            lock.unlock()
        }
    }
}

object OutboxCommand {
    const val SUBMIT_TRIP = "SUBMIT_TRIP"
}
