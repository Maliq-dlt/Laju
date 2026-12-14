package id.laju.feature

import id.laju.core.model.AdjustmentRecord
import id.laju.core.model.ReferenceKind
import id.laju.core.model.ReminderState
import id.laju.core.model.ScheduleMode
import id.laju.core.model.ServiceCycle
import id.laju.core.model.ServiceRecord
import id.laju.core.model.SyncStatus
import id.laju.core.model.TripQuality
import id.laju.core.model.TripSummary
import id.laju.core.model.VehicleSnapshot
import id.laju.core.model.VehicleType

// Information Architecture destinations (PRD §10.1: UI01–UI10).
enum class MainTab { BERANDA, GARASI, RIWAYAT, PENGATURAN }

enum class ModalRoute {
    NONE,
    UI01_ONBOARDING,
    UI04_PERSIAPAN,
    UI05_REKAMAN,
    UI06_RINGKASAN,
    UI07_PENGINGAT,
    UI08_SERVIS_KOREKSI,
}

// Immutable UiState contracts ready for ViewModel + StateFlow / Compose binding.
data class DashboardUiState(
    val activeVehicle: VehicleSnapshot?,
    val localEstimateM: Long,
    val pendingTripsCount: Int,
    val syncStatus: SyncStatus,
    val isSyntheticPreview: Boolean,
)

data class GarageUiState(
    val vehicles: List<VehicleSnapshot>,
    val activeVehicleId: String?,
    val isSyntheticPreview: Boolean,
)

data class HistoryUiState(
    val trips: List<TripSummary>,
    val services: List<ServiceRecord>,
    val adjustments: List<AdjustmentRecord>,
    val isSyntheticPreview: Boolean,
)

data class SettingsUiState(
    val accountLabel: String,
    val apiBaseUrlConfigured: Boolean,
    val themeMode: String = "SYSTEM",
    val languageLabel: String = "Bahasa Indonesia",
)

// Clearly labeled synthetic FX01 fixture state for UI shell preview (ROADMAP R1).
// Never represents live cloud or GPS measurements.
object SyntheticPreviewFixtures {
    val motor = VehicleSnapshot(
        vehicleId = "3c496636-0c5e-4fdc-975d-5d343994e788",
        type = VehicleType.MOTOR,
        alias = "Vario 160 (Simulasi)",
        brand = "Honda",
        model = "Vario 160",
        year = 2025,
        version = 2L,
        eventSeq = 2L,
        estimateM = 998_000L,
        anchorId = "36a3e09d-076c-4599-9cf4-f85f9b681c73",
        anchorPanelM = 998_000L,
        anchorSeq = 1L,
        anchorEffectiveAtUtc = "2026-12-14T00:00:00Z",
        activeSourceId = "99d93358-b5a4-47df-bec4-8be897e32a52",
        cycle = ServiceCycle(
            cycleId = "c3a76da2-84ea-4c92-9bd0-380df62b4511",
            ordinal = 1,
            mode = ScheduleMode.DISTANCE,
            servicePanelM = 900_000L,
            serviceDate = null,
            intervalM = 100_000L,
            intervalMonths = null,
            dueM = 1_000_000L,
            dueDate = null,
            remainingM = 2_000L,
            zone = "Asia/Jakarta",
            reference = "Simulasi FX01",
            referenceKind = ReferenceKind.SIMULATION,
        ),
        dueM = 1_000_000L,
        dueDate = null,
        remainingM = 2_000L,
        reminderState = ReminderState.NONE,
        reminder = null,
    )

    val car = VehicleSnapshot(
        vehicleId = "88ece1b4-8eef-4a78-9242-0b25d76c6a32",
        type = VehicleType.CAR,
        alias = "Brio RS (Simulasi)",
        brand = "Honda",
        model = "Brio RS",
        year = 2024,
        version = 1L,
        eventSeq = 1L,
        estimateM = 32_000_000L,
        anchorId = "88ece1b4-8eef-4a78-9242-0b25d76c6a32",
        anchorPanelM = 32_000_000L,
        anchorSeq = 1L,
        anchorEffectiveAtUtc = "2026-12-14T00:00:00Z",
        activeSourceId = "11111111-1111-4111-8111-111111111111",
        cycle = null,
        dueM = null,
        dueDate = null,
        remainingM = null,
        reminderState = ReminderState.NONE,
        reminder = null,
    )

    val sampleTrips = listOf(
        TripSummary(
            tripId = "5264cfe6-7977-46b7-b9c6-18ff3fe48040",
            sourceId = "99d93358-b5a4-47df-bec4-8be897e32a52",
            cycleId = "c3a76da2-84ea-4c92-9bd0-380df62b4511",
            anchorId = "36a3e09d-076c-4599-9cf4-f85f9b681c73",
            startedAtUtc = "2026-12-14T01:00:00Z",
            endedAtUtc = "2026-12-14T01:03:00Z",
            durationS = 180,
            distanceM = 2_000,
            averageKmh = 40.0,
            peakKmh = 48.0,
            acceptedPoints = 181,
            gapS = 0,
            quality = TripQuality.GOOD,
            syncStatus = SyncStatus.PENDING,
        ),
    )

    fun dashboard(activeVehicle: VehicleSnapshot = motor) = DashboardUiState(
        activeVehicle = activeVehicle,
        localEstimateM = activeVehicle.estimateM,
        pendingTripsCount = 0,
        syncStatus = SyncStatus.OFFLINE,
        isSyntheticPreview = true,
    )

    fun garage(activeVehicleId: String = motor.vehicleId) = GarageUiState(
        vehicles = listOf(motor, car),
        activeVehicleId = activeVehicleId,
        isSyntheticPreview = true,
    )

    fun history() = HistoryUiState(
        trips = sampleTrips,
        services = emptyList(),
        adjustments = emptyList(),
        isSyntheticPreview = true,
    )

    fun settings() = SettingsUiState(
        accountLabel = "Mode Pratinjau Lokal (Belum terhubung cloud)",
        apiBaseUrlConfigured = false,
    )
}
