package id.laju.core.data

import id.laju.core.database.DeviceSourceEntity
import id.laju.core.database.ServiceDraftEntity
import id.laju.core.database.ServiceDraftState
import id.laju.core.model.AccountDeletionCommand
import id.laju.core.model.ApiErrorEnvelope
import id.laju.core.model.ApiOutcome
import id.laju.core.model.CommandReceipt
import id.laju.core.model.CorrectOdometerCommand
import id.laju.core.model.CreateScheduleCommand
import id.laju.core.model.CreateVehicleCommand
import id.laju.core.model.ReauthAction
import id.laju.core.model.RecordServiceCommand
import id.laju.core.model.ScheduleMode
import id.laju.core.model.ServiceDraftInput
import id.laju.core.model.TransferSourceCommand
import id.laju.core.network.LajuApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Online, cloud-authoritative commands for ONE signed-in account (immutable owner context, SECURITY §4.4).
 * Each command instance carries its own IDs and idempotency key: retry with the same instance.
 */
class CloudCommands(
    private val env: SyncEnvironment,
    private val ownerId: String,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    sealed interface Result {
        data class Done(val receipt: CommandReceipt) : Result

        /** Unsent or unreviewed trips exist for this vehicle: resolve them first (PRD F08/F11, AGENTS §5). */
        data object PendingTripsFirst : Result
        data class Failed(val error: ApiErrorEnvelope) : Result

        /** The official cycle changed since the draft was written; the owner must review it (never auto-moved). */
        data object DraftOutdated : Result
    }

    sealed interface DraftResult {
        data class Saved(val draft: ServiceDraftEntity) : DraftResult
        data object AlreadyOpen : DraftResult

        /** No synced service cycle for this vehicle yet: set a schedule (online) first. */
        data object NoActiveCycle : DraftResult
    }

    private val db get() = env.database(ownerId)
    private val api by lazy { LajuApiClient(env.apiBaseUrl, accessTokenProvider = { env.accessTokenFor(ownerId) }, apiKey = env.apiKey) }

    /** Main-safe read for screens (A5): runs a blocking API read on IO, e.g. `read { listTrips(vehicleId) }`. */
    suspend fun <T> read(call: LajuApiClient.() -> ApiOutcome<T>): ApiOutcome<T> = io { api.call() }

    /** Keeps a reviewed PARTIAL trip (F05) and schedules its upload right away. */
    suspend fun acceptReview(tripId: String): Boolean =
        LocalTripStore(db).acceptReview(tripId).also { if (it) env.requestSync(ownerId) }

    /** Registers the vehicle with THIS device as its writer source (A08). */
    suspend fun createVehicle(c: CreateVehicleCommand): Result =
        send(c.vehicleId) { api.createVehicle(c) }.also {
            if (it is Result.Done) db.snapshots().saveDeviceSource(DeviceSourceEntity(c.vehicleId, c.sourceId, nowMs()))
        }

    /** Fresh password proof, then moves the writer source here. UI must show the pending-trip risk first. */
    suspend fun transferSource(c: TransferSourceCommand, password: String): Result {
        require(c.acknowledgePendingRisk) { "Owner must acknowledge the pending-trip risk" }
        val proof = when (val p = io { api.createReauthProof(ReauthAction.SOURCE_TRANSFER, password) }) {
            is ApiOutcome.Success -> p.data
            is ApiOutcome.Failure -> return Result.Failed(p.error)
        }
        return send(c.vehicleId) { api.transferSource(c, proof) }.also {
            if (it is Result.Done) db.snapshots().saveDeviceSource(DeviceSourceEntity(c.vehicleId, c.newSourceId, nowMs()))
        }
    }

    suspend fun createSchedule(c: CreateScheduleCommand): Result = send(c.vehicleId) { api.createSchedule(c) }

    /** Closes the official cycle; only after every trip of this vehicle is synced or resolved. */
    suspend fun recordService(c: RecordServiceCommand): Result =
        if (hasUnresolvedTrips(c.vehicleId)) Result.PendingTripsFirst else send(c.vehicleId) { api.recordService(c) }

    /** F08 offline: records the service locally. It does not close the official cycle (U52). */
    suspend fun saveServiceDraft(input: ServiceDraftInput): DraftResult {
        val cycle = db.snapshots().get(input.vehicleId)?.activeCycleId ?: return DraftResult.NoActiveCycle
        val draft = ServiceDraftEntity(
            serviceId = UUID.randomUUID().toString(),
            vehicleId = input.vehicleId,
            cycleId = cycle,
            newCycleId = UUID.randomUUID().toString(),
            anchorId = UUID.randomUUID().toString(),
            idempotencyKey = UUID.randomUUID().toString(),
            panelM = input.panelM,
            observedAtUtc = input.observedAtUtc,
            serviceDate = input.serviceDate,
            workType = input.workType,
            notes = input.notes,
            nextMode = input.nextMode?.name,
            nextIntervalM = input.nextIntervalM,
            nextIntervalMonths = input.nextIntervalMonths,
            nextZone = input.nextZone,
            createdAtMs = nowMs(),
        )
        return if (db.serviceDrafts().create(draft)) DraftResult.Saved(draft) else DraftResult.AlreadyOpen
    }

    /**
     * Commits a draft once online. Order (AGENTS §5): trips of this vehicle resolved -> if it was sent before,
     * ask the server whether that service is already applied (a lost answer must not record it twice) ->
     * revalidate the open cycle and pin the current version -> send with the draft's fixed IDs and key.
     */
    suspend fun commitServiceDraft(serviceId: String): Result {
        val draft = db.serviceDrafts().get(serviceId)?.takeIf { it.state == ServiceDraftState.DRAFT }
            ?: return Result.Failed(ApiErrorEnvelope(404, "DRAFT_NOT_FOUND", "service.draft_not_found", false, "local"))
        if (hasUnresolvedTrips(draft.vehicleId)) return Result.PendingTripsFirst

        val server = when (val check = reconcileDraft(draft)) {
            is ApiOutcome.Success -> check.data
            is ApiOutcome.Failure -> return Result.Failed(check.error)
        }
        if (server.membership.any { it.eventId == draft.serviceId && it.applied }) {
            db.serviceDrafts().settle(serviceId, ServiceDraftState.SENT, null)
            return Result.Done(CommandReceipt("ALREADY_APPLIED", server.snapshot.version))
        }
        if (server.snapshot.cycle?.cycleId != draft.cycleId) {
            db.serviceDrafts().settle(serviceId, ServiceDraftState.CONFLICT, "CYCLE_CHANGED")
            return Result.DraftOutdated
        }
        db.serviceDrafts().pinBaseVersion(serviceId, server.snapshot.version)

        val command = RecordServiceCommand(
            vehicleId = draft.vehicleId,
            cycleId = draft.cycleId,
            baseVersion = server.snapshot.version,
            panelM = draft.panelM,
            observedAtUtc = draft.observedAtUtc,
            serviceDate = draft.serviceDate,
            workType = draft.workType,
            notes = draft.notes,
            nextMode = draft.nextMode?.let(ScheduleMode::valueOf),
            nextIntervalM = draft.nextIntervalM,
            nextIntervalMonths = draft.nextIntervalMonths,
            nextZone = draft.nextZone,
            serviceId = draft.serviceId,
            newCycleId = draft.newCycleId,
            anchorId = draft.anchorId,
            idempotencyKey = draft.idempotencyKey,
        )
        val result = send(draft.vehicleId) { api.recordService(command) }
        when {
            result is Result.Done -> db.serviceDrafts().settle(serviceId, ServiceDraftState.SENT, null)
            result is Result.Failed && result.error.httpStatus == 409 -> {
                // A delayed earlier send may have landed meanwhile (same key, older base version): check first.
                val again = reconcileDraft(draft)
                if (again is ApiOutcome.Success && again.data.membership.any { it.eventId == draft.serviceId && it.applied }) {
                    db.serviceDrafts().settle(serviceId, ServiceDraftState.SENT, null)
                    return Result.Done(CommandReceipt("ALREADY_APPLIED", again.data.snapshot.version))
                }
                db.serviceDrafts().settle(serviceId, ServiceDraftState.CONFLICT, result.error.code)
            }
            result is Result.Failed && result.error.httpStatus in FINAL_REJECTIONS ->
                db.serviceDrafts().settle(serviceId, ServiceDraftState.REJECTED, result.error.code)
            else -> Unit // offline, 401/403, 429, 5xx: stays a draft; the next try reconciles first
        }
        return result
    }

    /** True when removed; false when it may already be on the server (commit it again instead). */
    suspend fun discardServiceDraft(serviceId: String): Boolean = db.serviceDrafts().discard(serviceId) > 0

    private suspend fun reconcileDraft(draft: ServiceDraftEntity) =
        io { api.reconcile(draft.vehicleId, draft.baseVersion ?: 0, listOf(draft.serviceId)) }.also {
            if (it is ApiOutcome.Success) db.snapshots().applyServer(it.data.snapshot, nowMs())
        }

    suspend fun correctOdometer(c: CorrectOdometerCommand): Result {
        require(c.reason.isNotBlank()) { "A correction needs a reason" }
        return if (hasUnresolvedTrips(c.vehicleId)) Result.PendingTripsFirst else send(c.vehicleId) { api.correctOdometer(c) }
    }

    suspend fun markReminderRead(vehicleId: String, cycleId: String, eventId: String, idempotencyKey: String): Result =
        send(vehicleId) { api.markReminderRead(vehicleId, cycleId, eventId, idempotencyKey) }

    suspend fun evaluateReminders(vehicleId: String, eventId: String, idempotencyKey: String): Result =
        send(vehicleId) { api.evaluateReminders(vehicleId, eventId, idempotencyKey) }

    /** Starts durable deletion (F13). Local data stays until the owner signs out; the account is then locked. */
    suspend fun requestAccountDeletion(c: AccountDeletionCommand, password: String): Result {
        val proof = when (val p = io { api.createReauthProof(ReauthAction.ACCOUNT_DELETION, password) }) {
            is ApiOutcome.Success -> p.data
            is ApiOutcome.Failure -> return Result.Failed(p.error)
        }
        return when (val r = io { api.requestAccountDeletion(c, proof) }) {
            is ApiOutcome.Success -> Result.Done(r.data)
            is ApiOutcome.Failure -> Result.Failed(r.error)
        }
    }

    private suspend fun hasUnresolvedTrips(vehicleId: String) =
        db.outbox().pendingCount(vehicleId) > 0 || db.tracking().unresolvedCount(vehicleId) > 0

    /** Sends, then pulls the new official snapshot so Room (the UI source of truth) reflects the change. */
    private suspend fun send(vehicleId: String, call: () -> ApiOutcome<CommandReceipt>): Result =
        when (val r = io(call)) {
            is ApiOutcome.Success -> {
                val snap = io { api.getVehicle(vehicleId) }
                if (snap is ApiOutcome.Success) db.snapshots().applyServer(snap.data, nowMs())
                Result.Done(r.data)
            }
            is ApiOutcome.Failure -> Result.Failed(r.error)
        }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        val FINAL_REJECTIONS = setOf(400, 404, 413, 422)
    }
}
