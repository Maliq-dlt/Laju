package id.laju.preview

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import id.laju.core.data.LocalTripStore
import id.laju.core.data.SessionRecovery
import id.laju.core.data.SyncEnvironment
import id.laju.core.database.LajuDatabase
import id.laju.core.database.VehicleSnapshotEntity
import id.laju.core.domain.OdometerMath
import id.laju.core.domain.tracking.Gps1Reducer
import id.laju.core.location.AndroidGeodesic
import id.laju.core.location.TripRecorderService
import id.laju.core.model.CreateScheduleCommand
import id.laju.core.model.CreateVehicleCommand
import id.laju.core.model.VehicleType
import java.time.LocalDate

// Local-only debug storage. Never registered as a cloud SyncEnvironment or an Auth session.
// A private filename outside the account namespace prevents replay by any account worker.
internal class DeviceGarage private constructor(context: Context) : SyncEnvironment {
    private val db by lazy {
        Room.databaseBuilder(context, LajuDatabase::class.java, "strive-device-trips.db").build()
    }
    override val apiBaseUrl: String get() = error("Device trips have no cloud API")
    override val apiKey: String? = null
    override fun accessTokenFor(ownerId: String): String? = null
    override fun isSignedIn(ownerId: String) = false
    override fun requestSync(ownerId: String) = Unit
    override fun database(ownerId: String): LajuDatabase {
        require(ownerId == TripRecorderService.DEVICE_ONLY)
        return db
    }

    suspend fun prepare() {
        val store = LocalTripStore(db)
        SessionRecovery.recover(TripRecorderService.DEVICE_ONLY, store, Gps1Reducer(AndroidGeodesic), onlyOnce = true)
        db.withTransaction {
            if (db.snapshots().get(CAR) == null) add(CreateVehicleCommand(
                VehicleType.CAR, "Toyota Innova Zenix", 0, observationTime(), vehicleId = CAR))
            if (db.snapshots().get(MOTOR) == null) add(CreateVehicleCommand(
                VehicleType.MOTOR, "Yamaha NMAX 155", 0, observationTime(), vehicleId = MOTOR))
        }
        store.refreshTimeReminders()
    }

    suspend fun add(c: CreateVehicleCommand) = db.withTransaction {
        check(db.snapshots().get(c.vehicleId) == null)
        val row = VehicleSnapshotEntity(c.vehicleId, c.type.name, c.alias, 1, 1,
            c.initialPanelM, c.anchorId, c.initialPanelM, c.observedAtUtc, c.sourceId,
            null, null, null, System.currentTimeMillis())
        check(db.snapshots().applyIfNewer(row))
        LocalTripStore(db).confirmDeviceSource(row.vehicleId, c.sourceId)
    }

    suspend fun schedule(c: CreateScheduleCommand) = db.withTransaction {
        val row = requireNotNull(db.snapshots().get(c.vehicleId))
        check(row.activeCycleId == null && row.version == c.baseVersion)
        val target = c.intervalM?.let { OdometerMath.computeDueMeters(requireNotNull(c.servicePanelM), it) }
        val date = c.intervalMonths?.let {
            OdometerMath.addCalendarMonths(LocalDate.parse(requireNotNull(c.serviceDate)), it).toString()
        }
        check(db.snapshots().applyIfNewer(row.copy(version = row.version + 1,
            activeCycleId = c.cycleId, dueM = target, dueDate = date, cycleZone = c.zone)))
    }

    companion object {
        private const val CAR = "00000000-0000-4000-8000-000000000001"
        private const val MOTOR = "00000000-0000-4000-8000-000000000002"
        @Volatile private var instance: DeviceGarage? = null
        fun get(context: Context): DeviceGarage = instance ?: synchronized(this) {
            instance ?: DeviceGarage(context.applicationContext).also { instance = it }
        }
    }
}
