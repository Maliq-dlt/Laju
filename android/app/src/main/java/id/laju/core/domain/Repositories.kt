package id.laju.core.domain

import id.laju.core.model.Page
import id.laju.core.model.AccountInfo
import id.laju.core.model.AdjustmentRecord
import id.laju.core.model.ApiOutcome
import id.laju.core.model.DeletionInfo
import id.laju.core.model.ReconcileResult
import id.laju.core.model.ReminderSummary
import id.laju.core.model.ServiceRecord
import id.laju.core.model.TripSummary
import id.laju.core.model.VehicleSnapshot

// Core repository & sync interfaces (ARCHITECTURE §5.1).
// Feature layers depend only on these contracts, never on HTTP or Room DAOs directly.

interface VehicleRepository {
    fun listVehicles(limit: Int = 50, cursor: String? = null): ApiOutcome<Page<VehicleSnapshot>>
    fun getVehicle(vehicleId: String): ApiOutcome<VehicleSnapshot>
    fun listReminders(vehicleId: String): ApiOutcome<Pair<ReminderSummary?, List<ReminderSummary>>>
    fun listServices(vehicleId: String): ApiOutcome<List<ServiceRecord>>
    fun listAdjustments(vehicleId: String): ApiOutcome<List<AdjustmentRecord>>
}

interface TripRepository {
    fun listTrips(vehicleId: String, limit: Int = 50, cursor: String? = null): ApiOutcome<Page<TripSummary>>
    fun submitTrip(
        vehicleId: String,
        trip: TripSummary,
        idempotencyKey: String,
    ): ApiOutcome<Long>
}

interface SyncCoordinator {
    fun getAccount(): ApiOutcome<AccountInfo>
    fun reconcile(
        vehicleId: String,
        knownVersion: Long,
        pendingEventIds: List<String>,
    ): ApiOutcome<ReconcileResult>
    fun getDeletionStatus(): ApiOutcome<DeletionInfo>
}
