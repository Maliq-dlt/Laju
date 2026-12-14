package id.laju.core.model

import java.util.UUID

/**
 * Cloud commands (contracts/openapi.yaml). Create each command ONCE per user action and reuse the same
 * instance on every retry: its IDs and idempotency key make a retried or late-answered request harmless.
 */
private fun uuid() = UUID.randomUUID().toString()

data class CommandReceipt(val result: String, val appliedVersion: Long?)

data class CreateVehicleCommand(
    val type: VehicleType,
    val alias: String,
    val initialPanelM: Long,
    val observedAtUtc: String,
    val brand: String? = null,
    val model: String? = null,
    val year: Int? = null,
    val sourceLabel: String? = null,
    val eventId: String = uuid(),
    val vehicleId: String = uuid(),
    val sourceId: String = uuid(),
    val anchorId: String = uuid(),
    val idempotencyKey: String = uuid(),
)

/** Moves the GPS writer role to THIS device (requires the owner's password again, SECURITY §3.4). */
data class TransferSourceCommand(
    val vehicleId: String,
    val baseVersion: Long,
    val acknowledgePendingRisk: Boolean,
    val sourceLabel: String? = null,
    val eventId: String = uuid(),
    val newSourceId: String = uuid(),
    val idempotencyKey: String = uuid(),
)

data class CreateScheduleCommand(
    val vehicleId: String,
    val baseVersion: Long,
    val mode: ScheduleMode,
    val servicePanelM: Long? = null,
    val serviceDate: String? = null,
    val intervalM: Long? = null,
    val intervalMonths: Int? = null,
    val zone: String = "Asia/Jakarta",
    val reference: String? = null,
    val referenceKind: ReferenceKind = ReferenceKind.OWNER_INPUT,
    val eventId: String = uuid(),
    val cycleId: String = uuid(),
    val idempotencyKey: String = uuid(),
)

data class RecordServiceCommand(
    val vehicleId: String,
    val cycleId: String,
    val baseVersion: Long,
    val panelM: Long,
    val observedAtUtc: String,
    val serviceDate: String,
    val workType: String,
    val notes: String? = null,
    val nextMode: ScheduleMode? = null,
    val nextIntervalM: Long? = null,
    val nextIntervalMonths: Int? = null,
    val nextZone: String? = null,
    val serviceId: String = uuid(),
    val newCycleId: String = uuid(),
    val anchorId: String = uuid(),
    val idempotencyKey: String = uuid(),
)

/** Manual panel correction: explicit reason required; history is never rewritten (PRD F11). */
data class CorrectOdometerCommand(
    val vehicleId: String,
    val baseVersion: Long,
    val panelM: Long,
    val observedAtUtc: String,
    val reason: String,
    val adjustmentId: String = uuid(),
    val anchorId: String = uuid(),
    val idempotencyKey: String = uuid(),
)

/** What the owner fills in while offline; the cycle being serviced is taken from the local snapshot. */
data class ServiceDraftInput(
    val vehicleId: String,
    val panelM: Long,
    val observedAtUtc: String,
    val serviceDate: String,
    val workType: String,
    val notes: String? = null,
    val nextMode: ScheduleMode? = null,
    val nextIntervalM: Long? = null,
    val nextIntervalMonths: Int? = null,
    val nextZone: String? = null,
) {
    init { // same bounds as contracts/openapi.yaml createService; the server re-validates everything
        require(panelM in 0..10_000_000_000L) { "panel_m out of range" }
        java.time.Instant.parse(observedAtUtc)
        java.time.LocalDate.parse(serviceDate)
        require(workType.isNotBlank() && workType.length <= 120) { "work_type 1..120" }
        require(notes == null || notes.length <= 1000) { "notes <= 1000" }
        require(nextIntervalM == null || nextIntervalM in 1..1_000_000_000L) { "next_interval_m out of range" }
        require(nextIntervalMonths == null || nextIntervalMonths in 1..120) { "next_interval_months 1..120" }
        require(nextZone == null || nextZone.length <= 64) { "next_zone <= 64" }
    }
}

data class AccountDeletionCommand(
    val deletionId: String = uuid(),
    val idempotencyKey: String = uuid(),
)

enum class ReauthAction { SOURCE_TRANSFER, ACCOUNT_DELETION }
