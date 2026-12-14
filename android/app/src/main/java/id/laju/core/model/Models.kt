package id.laju.core.model

// Pure Kotlin models matching contracts/openapi.yaml (ARCHITECTURE §5).
// No Android, Compose, Room, or HTTP framework imports allowed in core.model.

enum class VehicleType { MOTOR, CAR }

enum class ScheduleMode { DISTANCE, TIME, COMBINED }

enum class ReferenceKind { MANUFACTURER, OWNER_INPUT, SIMULATION }

enum class TripQuality { GOOD, PARTIAL }

enum class ReminderState { NONE, ACTIVE, CLOSED }

enum class AccountStatus { ACTIVE, DELETING }

enum class DeletionStatus { NONE, PENDING, DATA_PURGED, CONFIRMED }

enum class SyncStatus { SYNCED, PENDING, CONFLICT, OFFLINE }

data class AccountInfo(
    val ownerId: String,
    val accountStatus: AccountStatus,
    val aal: String,
    val apiVersion: String,
    val schemaVersion: Int,
    val serverTimeUtc: String,
)

data class ServiceCycle(
    val cycleId: String,
    val ordinal: Int,
    val mode: ScheduleMode,
    val servicePanelM: Long?,
    val serviceDate: String?,
    val intervalM: Long?,
    val intervalMonths: Int?,
    val dueM: Long?,
    val dueDate: String?,
    val remainingM: Long?,
    val zone: String,
    val reference: String?,
    val referenceKind: ReferenceKind,
)

data class ReminderSummary(
    val cycleId: String,
    val state: ReminderState,
    val reasonMask: Int,
    val triggerM: Long?,
    val triggerDate: String?,
    val createdAtUtc: String,
    val readAtUtc: String?,
    val closedAtUtc: String?,
)

data class VehicleSnapshot(
    val vehicleId: String,
    val type: VehicleType,
    val alias: String,
    val brand: String?,
    val model: String?,
    val year: Int?,
    val version: Long,
    val eventSeq: Long,
    val estimateM: Long,
    val anchorId: String,
    val anchorPanelM: Long,
    val anchorSeq: Long,
    val anchorEffectiveAtUtc: String,
    val activeSourceId: String?,
    val cycle: ServiceCycle?,
    val dueM: Long?,
    val dueDate: String?,
    val remainingM: Long?,
    val reminderState: ReminderState,
    val reminder: ReminderSummary?,
)

data class TripSummary(
    val tripId: String,
    val sourceId: String,
    val cycleId: String?,
    val anchorId: String,
    val startedAtUtc: String,
    val endedAtUtc: String,
    val durationS: Int,
    val distanceM: Int,
    val averageKmh: Double,
    val peakKmh: Double?,
    val acceptedPoints: Int,
    val gapS: Int,
    val quality: TripQuality,
    val filterVersion: String = "gps-1",
    val syncStatus: SyncStatus = SyncStatus.SYNCED,
)

data class ServiceRecord(
    val serviceId: String,
    val closedCycleId: String,
    val newCycleId: String,
    val anchorId: String,
    val serviceDate: String,
    val observedAtUtc: String,
    val panelM: Long,
    val beforeM: Long,
    val deltaM: Long,
    val workType: String,
    val notes: String?,
    val nextDueM: Long?,
    val nextDueDate: String?,
)

data class AdjustmentRecord(
    val adjustmentId: String,
    val anchorId: String,
    val beforeM: Long,
    val afterM: Long,
    val deltaM: Long,
    val observedAtUtc: String,
    val reason: String,
)

data class EventMembership(
    val eventId: String,
    val applied: Boolean,
    val appliedSeq: Long?,
    val payloadHash: String?,
)

data class ReconcileResult(
    val snapshot: VehicleSnapshot,
    val membership: List<EventMembership>,
    val serverTimeUtc: String,
)

data class DeletionInfo(
    val accountStatus: AccountStatus,
    val deletionId: String?,
    val status: DeletionStatus,
    val requestedAtUtc: String?,
    val updatedAtUtc: String?,
)

data class ApiErrorEnvelope(
    val httpStatus: Int,
    val code: String,
    val messageKey: String,
    val retryable: Boolean,
    val requestId: String,
    val retryAfterSeconds: Int? = null,
)

sealed class ApiOutcome<out T> {
    data class Success<T>(val data: T) : ApiOutcome<T>()
    data class Failure(val error: ApiErrorEnvelope) : ApiOutcome<Nothing>()
}

/** One page of a list endpoint; pass [nextCursor] back to fetch the next page (null = last page). */
data class Page<T>(val items: List<T>, val nextCursor: String?)
