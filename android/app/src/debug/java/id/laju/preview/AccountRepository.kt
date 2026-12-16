package id.laju.preview

import androidx.room.withTransaction
import id.laju.core.data.*
import id.laju.core.database.*
import id.laju.core.domain.OdometerMath
import id.laju.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.time.*

internal fun parseKm(input: String): Long? {
    val value = input.trim()
    if (!Regex("[0-9]{1,8}(,[0-9]{1,3})?").matches(value)) return null
    return value.replace(',', '.').toBigDecimal().movePointRight(3).longValueExact()
        .takeIf { it in 0..OdometerMath.MAX_VEHICLE_METERS }
}

internal data class LiveVehicle(
    val id: String, val name: String, val motor: Boolean, val version: Long, val writer: Boolean,
    val cycle: String?, val target: Long?, val deadline: LocalDate?, val timeDue: Boolean,
    val estimate: Long, val provisional: Boolean, val draft: ServiceDraftEntity?,
)

private fun String.localDay() = Instant.parse(this).atZone(ZoneId.systemDefault()).toLocalDate()

private fun TripLocalEntity.asRow(): Item {
    val body = JSONObject(canonicalBody)
    val start = body.getString("started_at")
    return Item(Category.TRIP, syncState == TripSyncState.DONE, distanceM.toLong(),
        partial = quality == "PARTIAL", day = start.localDay(), seconds = body.getInt("duration_s"),
        eventId = tripId, instant = Instant.parse(start).toEpochMilli(),
        peak = if (body.isNull("peak_kmh")) null else body.getDouble("peak_kmh"),
        failed = syncState == TripSyncState.REJECTED || syncState == TripSyncState.CONFLICT)
}

// API history supplies display rows only. The odometer always comes from the transactional Room projection.
internal fun project(
    row: VehicleSnapshotEntity, uncovered: Long, reminder: ReminderLocalEntity?, draft: ServiceDraftEntity?,
    source: String?, history: List<Item>, trips: List<TripLocalEntity>, cycle: ServiceCycle? = null,
): Vehicle {
    val estimate = OdometerMath.computeLocalEstimate(row.estimateM, listOf(uncovered).filter { it > 0 })
    val zone = row.cycleZone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    val date = row.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val live = LiveVehicle(row.vehicleId, row.alias, row.type == "MOTOR", row.version,
        source != null && row.activeSourceId == source, row.activeCycleId, row.dueM, date,
        OdometerMath.isTimeDue(row.dueDate, row.cycleZone, System.currentTimeMillis()),
        estimate, reminder?.provisional != false, draft)
    val items = (history + trips.map { it.asRow() }).distinctBy { it.type to it.eventId }
        .sortedByDescending { it.instant }
    return Vehicle(row.estimateM, cycle?.servicePanelM ?: row.anchorPanelM,
        cycle?.intervalM, row.anchorPanelM, events = items, read = reminder?.readAtUtc != null,
        draft = draft?.let { Draft(distanceNumber(it.panelM), it.workType, it.notes.orEmpty(), LocalDate.parse(it.serviceDate)) },
        triggered = reminder?.let { Instant.ofEpochMilli(it.createdAtMs).atZone(zone).toLocalDate() },
        today = LocalDate.now(zone), live = live)
}

internal fun PreviewState.rebind(fleet: List<Vehicle>): PreviewState {
    fun locate(i: Int) = fleet.indexOfFirst { it.live?.id == garage.getOrNull(i)?.live?.id }.coerceAtLeast(0)
    return copy(garage = fleet, index = locate(index), historyIndex = locate(historyIndex))
}

internal class ReadFailure(val status: Int) : Exception()
private fun <T> ApiOutcome<T>.checked() = when (this) {
    is ApiOutcome.Success -> data
    is ApiOutcome.Failure -> throw ReadFailure(error.httpStatus)
}

internal suspend fun <T> historyPages(fetch: suspend (String?) -> ApiOutcome<id.laju.core.model.Page<T>>): List<T> {
    val rows = mutableListOf<T>()
    var cursor: String? = null
    repeat(100) {
        val page = fetch(cursor).checked()
        rows += page.items
        cursor = page.nextCursor ?: return rows
    }
    throw ReadFailure(0)
}

internal class AccountRepository(private val sessions: SyncEnvironment, val owner: String) {
    private val db by lazy { sessions.database(owner) }
    private val store by lazy { LocalTripStore(db) }
    val commands = CloudCommands(sessions, owner)
    private val history = MutableStateFlow<Map<String, List<Item>>>(emptyMap())
    private val cycles = MutableStateFlow<Map<String, ServiceCycle>>(emptyMap())

    fun unresolved() = flow { emitAll(db.tracking().observeUnresolved()) }.flowOn(Dispatchers.IO)
    fun fleet(): Flow<List<Vehicle>> = flow {
        val changes = db.invalidationTracker.createFlow("vehicle_snapshot", "trip_local", "reminder_local",
            "service_draft", "device_source")
        emitAll(combine(changes, history, cycles) { _, events, schedules ->
            val rows = db.withTransaction {
                val rows = db.backup().exportData()
                val byVehicle = rows.trips.groupBy { it.vehicleId }
                rows.vehicles.map { v ->
                    val id = v.vehicleId
                    val reminder = rows.reminders.find { it.vehicleId == id && it.cycleId == v.activeCycleId }
                    val uncovered = db.projection().uncoveredMeters(id, v.eventSeq)
                    val source = db.snapshots().deviceSource(id)
                    val open = db.serviceDrafts().openFor(id)
                    // Keep parsing out of the transaction. Rejected drafts stay visible until reviewed.
                    suspend {
                        val draft = open ?: db.serviceDrafts().observe(id).first()
                            .firstOrNull { it.state == ServiceDraftState.CONFLICT || it.state == ServiceDraftState.REJECTED }
                        project(v, uncovered, reminder, draft, source, events[id].orEmpty(), byVehicle[id].orEmpty(),
                            schedules[id]?.takeIf { it.cycleId == v.activeCycleId })
                    }
                }
            }
            rows.map { it() }
        })
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    suspend fun refresh() {
        store.refreshTimeReminders()
        sessions.requestSync(owner)
        var cursor: String? = null
        repeat(20) {
            val result = commands.read { listVehicles(cursor = cursor) }
            if (result is ApiOutcome.Failure && sessions is id.laju.core.auth.SessionManager &&
                (result.error.httpStatus == 401 || result.error.code in setOf("ACCOUNT_DISABLED", "ACCOUNT_DELETING"))) {
                sessions.requireLogin(owner)
            }
            val page = result.checked()
            page.items.forEach { db.snapshots().applyServer(it, System.currentTimeMillis()) }
            cycles.update { it + page.items.mapNotNull { v -> v.cycle?.let { c -> v.vehicleId to c } } }
            cursor = page.nextCursor ?: return
        }
        throw ReadFailure(0)
    }

    suspend fun history(id: String) {
        val trips = historyPages { cursor -> commands.read { listTrips(id, cursor = cursor) } }
        val items = trips.map { t ->
            Item(Category.TRIP, true, t.distanceM.toLong(), partial = t.quality == TripQuality.PARTIAL,
                day = t.startedAtUtc.localDay(), seconds = t.durationS, eventId = t.tripId,
                instant = Instant.parse(t.startedAtUtc).toEpochMilli(), peak = t.peakKmh)
        } + historyPages { cursor -> commands.read { listServices(id, cursor = cursor) } }.map { s ->
            Item(Category.SERVICE, true, s.panelM, job = s.workType, date = s.serviceDate,
                previous = s.beforeM, reason = s.notes.orEmpty(), day = LocalDate.parse(s.serviceDate),
                next = s.nextDueM, eventId = s.serviceId, instant = Instant.parse(s.observedAtUtc).toEpochMilli())
        }
        history.update { it + (id to items) }
    }

    suspend fun review(id: String, keep: Boolean): Boolean {
        val session = db.tracking().session(id) ?: return false
        if (session.state !in listOf(SessionState.INTERRUPTED, SessionState.REVIEW_REQUIRED)) return false
        if (keep) return commands.acceptReview(id)
        store.discardReview(id)
        return true
    }

    suspend fun save(input: ServiceDraftInput, expectedCycle: String?) = db.withTransaction {
        if (expectedCycle == null || db.snapshots().get(input.vehicleId)?.activeCycleId != expectedCycle)
            CloudCommands.DraftResult.NoActiveCycle
        else commands.saveServiceDraft(input)
    }
}
