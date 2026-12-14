package id.laju.core.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import id.laju.core.database.LajuDatabase
import id.laju.core.database.SnapshotDao
import id.laju.core.database.TripSyncState
import id.laju.core.database.VehicleSnapshotEntity
import id.laju.core.model.ApiOutcome
import id.laju.core.model.VehicleSnapshot
import id.laju.core.network.LajuApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Implemented by SessionManager (R1.5) and installed by LajuApp. Null when the build has no backend config.
 * ponytail: manual locator instead of Hilt; swap when DI is adopted.
 */
interface SyncEnvironment {
    val apiBaseUrl: String
    val apiKey: String?

    /**
     * Access token ONLY if the signed-in session belongs to [ownerId]; null holds the queue (U43).
     * Throws IOException when auth is merely unreachable, so callers back off instead of holding.
     */
    fun accessTokenFor(ownerId: String): String?

    /** True when [ownerId] is the account signed in on this device (local check, works offline). */
    fun isSignedIn(ownerId: String): Boolean
    fun database(ownerId: String): LajuDatabase

    /** Queue changed outside the worker (e.g. a reviewed trip was accepted): drain soon. */
    fun requestSync(ownerId: String)
}

object LajuRuntime {
    @Volatile var sync: SyncEnvironment? = null
}

/** Drains one account's outbox. Every send reuses the frozen body and original idempotency key. */
class OutboxDrainer(
    private val db: LajuDatabase,
    private val api: LajuApiClient,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val jitter: () -> Double = { Random.nextDouble() },
    private val leaseMs: Long = LEASE_MS,
) {
    data class Result(val sent: Int, val nextRetryAtMs: Long?, val heldForAuth: Boolean)

    suspend fun drain(maxBatches: Int = 5): Result {
        val leaseId = UUID.randomUUID().toString()
        var sent = 0
        val touched = mutableSetOf<String>()
        sent += reconcileUncertain()
        for (round in 0 until maxBatches) {
            val batch = db.outbox().claim(nowMs(), leaseId, leaseMs)
            if (batch.isEmpty()) break
            for (event in batch) {
                if (event.command != OutboxCommand.SUBMIT_TRIP) continue
                val outcome = withContext(Dispatchers.IO) {
                    api.submitCanonicalTrip(event.vehicleId, event.body, event.idempotencyKey)
                }
                when (outcome) {
                    is ApiOutcome.Success -> {
                        val settled = db.outbox().settleTrip(
                            event.eventId, leaseId, OutboxState.DONE.name, 1, null, null,
                            TripSyncState.DONE, outcome.data.appliedSeq,
                        )
                        if (settled) {
                            touched += event.vehicleId
                            sent++
                        }
                    }
                    is ApiOutcome.Failure -> {
                        val d = OutboxPolicy.onFailure(outcome.error, event.attempts, nowMs(), jitter())
                        val tripState = when (d.state) {
                            OutboxState.CONFLICT -> TripSyncState.CONFLICT
                            OutboxState.REJECTED -> TripSyncState.REJECTED
                            else -> null
                        }
                        db.outbox().settleTrip(
                            event.eventId, leaseId, d.state.name,
                            if (d.countsAsAttempt) 1 else 0, d.retryAtMs, d.reasonCode, tripState, null,
                        )
                        if (d.state == OutboxState.HOLD_AUTH) {
                            refresh(touched)
                            return Result(sent, null, heldForAuth = true)
                        }
                    }
                }
            }
        }

        refresh(touched)
        return Result(sent, db.outbox().nextRetryAtMs(), heldForAuth = false)
    }

    /**
     * ARCHITECTURE §6.3 / U40: before re-sending anything whose outcome is unknown, ask the server which of
     * those event IDs it already applied. Applied with the same content -> DONE (no second request); same ID
     * with other content -> CONFLICT for review; not found -> keep sending (idempotent). Read-only; on any
     * failure the normal send path still runs, which is safe because it carries the same Idempotency-Key.
     */
    private suspend fun reconcileUncertain(): Int {
        var resolved = 0
        for ((vehicleId, events) in db.outbox().needsReconcile().groupBy { it.vehicleId }) {
            for (chunk in events.chunked(MAX_RECONCILE_IDS)) {
                val known = db.snapshots().get(vehicleId)?.version ?: 0
                val outcome = withContext(Dispatchers.IO) { api.reconcile(vehicleId, known, chunk.map { it.eventId }) }
                if (outcome !is ApiOutcome.Success) return resolved
                val byId = chunk.associateBy { it.eventId }
                for (m in outcome.data.membership) {
                    val event = byId[m.eventId]?.takeIf { m.applied } ?: continue
                    val local = runCatching { TripPayloadHash.of(event.body) }.getOrNull() ?: continue
                    // Mark DONE before the snapshot moves, so the trip is counted exactly once throughout.
                    val ok = if (local == m.payloadHash) {
                        db.outbox().resolveByReconcile(event.eventId, OutboxState.DONE.name, TripSyncState.DONE, m.appliedSeq, null)
                    } else {
                        db.outbox().resolveByReconcile(event.eventId, OutboxState.CONFLICT.name, TripSyncState.CONFLICT, null, PAYLOAD_MISMATCH)
                    }
                    if (ok && local == m.payloadHash) resolved++
                }
                db.snapshots().applyServer(outcome.data.snapshot, nowMs())
            }
        }
        return resolved
    }

    /** Newer official snapshot covers applied events; applied only if monotonic (ARCHITECTURE §6.3). */
    private suspend fun refresh(vehicleIds: Set<String>) {
        for (id in vehicleIds) {
            val outcome = withContext(Dispatchers.IO) { api.getVehicle(id) }
            if (outcome is ApiOutcome.Success) db.snapshots().applyServer(outcome.data, nowMs())
        }
    }

    /** Pulls every garage snapshot into Room (pages through next_cursor). Returns false on any failure. */
    suspend fun refreshGarage(maxPages: Int = 20): Boolean {
        var cursor: String? = null
        repeat(maxPages) {
            val outcome = withContext(Dispatchers.IO) { api.listVehicles(cursor = cursor) }
            if (outcome !is ApiOutcome.Success) return false
            outcome.data.items.forEach { db.snapshots().applyServer(it, nowMs()) }
            cursor = outcome.data.nextCursor ?: return true
        }
        return true
    }

    companion object {
        const val LEASE_MS = 2 * 60 * 1000L // longer than connect + read timeouts
        const val MAX_RECONCILE_IDS = 100 // contracts/openapi.yaml reconcile maxItems
        const val PAYLOAD_MISMATCH = "PAYLOAD_MISMATCH"
    }
}

/** Stores a server snapshot together with its official reminder (one transaction). */
suspend fun SnapshotDao.applyServer(snap: VehicleSnapshot, fetchedAtMs: Long): Boolean =
    applyIfNewer(snap.toEntity(fetchedAtMs), snap.reminder)

fun VehicleSnapshot.toEntity(fetchedAtMs: Long) = VehicleSnapshotEntity(
    vehicleId = vehicleId,
    type = type.name,
    alias = alias,
    version = version,
    eventSeq = eventSeq,
    estimateM = estimateM,
    anchorId = anchorId,
    anchorPanelM = anchorPanelM,
    anchorEffectiveAt = anchorEffectiveAtUtc,
    activeSourceId = activeSourceId,
    activeCycleId = cycle?.cycleId,
    dueM = dueM,
    dueDate = dueDate,
    fetchedAtMs = fetchedAtMs,
    cycleZone = cycle?.zone,
)

class OutboxSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ownerId = inputData.getString(KEY_OWNER) ?: return Result.failure()
        val env = LajuRuntime.sync ?: return Result.success() // no sign-in wiring yet: queue stays durable
        val db = env.database(ownerId)
        val api = LajuApiClient(env.apiBaseUrl, accessTokenProvider = { env.accessTokenFor(ownerId) }, apiKey = env.apiKey)
        val drainer = OutboxDrainer(db, api)
        val result = drainer.drain()
        if (!result.heldForAuth) drainer.refreshGarage() // keeps snapshots fresh so recording can start
        LocalTripStore(db).refreshTimeReminders() // offline-safe; uses the snapshots just refreshed
        result.nextRetryAtMs?.let { at ->
            schedule(applicationContext, ownerId, delayMs = (at - System.currentTimeMillis()).coerceAtLeast(0))
        }
        return Result.success()
    }

    companion object {
        private const val KEY_OWNER = "owner_id"

        /** Unique per account so two workers never drain the same queue concurrently. */
        fun schedule(context: Context, ownerId: String, delayMs: Long = 0) {
            val request = OneTimeWorkRequestBuilder<OutboxSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_OWNER to ownerId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(ownerId),
                if (delayMs > 0) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /** Logout / account switch: stop the old account's worker before its DB handle closes (§6.1). */
        fun cancel(context: Context, ownerId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(ownerId))
        }

        /** Blocking; call off the main thread. */
        fun isRunning(context: Context, ownerId: String): Boolean =
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(workName(ownerId)).get()
                .any { it.state == WorkInfo.State.RUNNING }

        private fun workName(ownerId: String) = "outbox-" + LajuDatabase.fileNameFor(ownerId)
    }
}
