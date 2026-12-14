package id.laju.core.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import id.laju.core.database.LajuDatabase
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
 * Supplied by the app composition root once sign-in exists (R1.5). Until then the worker holds the queue.
 * ponytail: manual locator instead of Hilt; swap when DI is adopted.
 */
interface SyncEnvironment {
    val apiBaseUrl: String

    /** Access token ONLY if the signed-in session belongs to [ownerId]; null holds the queue (U43). */
    fun accessTokenFor(ownerId: String): String?
    fun database(ownerId: String): LajuDatabase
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
        var held = false
        val touched = mutableSetOf<String>()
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
                        db.outbox().settle(event.eventId, leaseId, OutboxState.DONE.name, 1, null, null)
                        db.outbox().setTripSync(event.eventId, TripSyncState.DONE, outcome.data.appliedSeq, null)
                        touched += event.vehicleId
                        sent++
                    }
                    is ApiOutcome.Failure -> {
                        val d = OutboxPolicy.onFailure(outcome.error, event.attempts, nowMs(), jitter())
                        db.outbox().settle(
                            event.eventId, leaseId, d.state.name,
                            if (d.countsAsAttempt) 1 else 0, d.retryAtMs, d.reasonCode,
                        )
                        when (d.state) {
                            OutboxState.CONFLICT -> db.outbox().setTripSync(event.eventId, TripSyncState.CONFLICT, null, d.reasonCode)
                            OutboxState.REJECTED -> db.outbox().setTripSync(event.eventId, TripSyncState.REJECTED, null, d.reasonCode)
                            OutboxState.HOLD_AUTH -> held = true
                            else -> Unit
                        }
                        if (d.state == OutboxState.HOLD_AUTH) return Result(sent, null, true).also { refresh(touched) }
                    }
                }
            }
        }
        refresh(touched)
        return Result(sent, db.outbox().nextRetryAtMs(), held)
    }

    /** Newer official snapshot covers applied events; applied only if monotonic (ARCHITECTURE §6.3). */
    private suspend fun refresh(vehicleIds: Set<String>) {
        for (id in vehicleIds) {
            val outcome = withContext(Dispatchers.IO) { api.getVehicle(id) }
            if (outcome is ApiOutcome.Success) db.snapshots().applyIfNewer(outcome.data.toEntity(nowMs()))
        }
    }

    /** Pulls every garage snapshot into Room (pages through next_cursor). Returns false on any failure. */
    suspend fun refreshGarage(maxPages: Int = 20): Boolean {
        var cursor: String? = null
        repeat(maxPages) {
            val outcome = withContext(Dispatchers.IO) { api.listVehicles(cursor = cursor) }
            if (outcome !is ApiOutcome.Success) return false
            outcome.data.items.forEach { db.snapshots().applyIfNewer(it.toEntity(nowMs())) }
            cursor = outcome.data.nextCursor ?: return true
        }
        return true
    }

    companion object {
        const val LEASE_MS = 2 * 60 * 1000L // longer than connect + read timeouts
    }
}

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
)

class OutboxSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ownerId = inputData.getString(KEY_OWNER) ?: return Result.failure()
        val env = LajuRuntime.sync ?: return Result.success() // no sign-in wiring yet: queue stays durable
        val db = env.database(ownerId)
        val api = LajuApiClient(env.apiBaseUrl, accessTokenProvider = { env.accessTokenFor(ownerId) })
        val drainer = OutboxDrainer(db, api)
        val result = drainer.drain()
        if (!result.heldForAuth) drainer.refreshGarage() // keeps snapshots fresh so recording can start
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
                "outbox-" + LajuDatabase.fileNameFor(ownerId),
                if (delayMs > 0) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /** Logout / account switch: stop the old account's worker before its DB handle closes (§6.1). */
        fun cancel(context: Context, ownerId: String) {
            WorkManager.getInstance(context).cancelUniqueWork("outbox-" + LajuDatabase.fileNameFor(ownerId))
        }
    }
}
