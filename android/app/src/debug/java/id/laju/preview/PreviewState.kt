package id.laju.preview

import id.laju.R

import id.laju.core.domain.OdometerMath
import id.laju.feature.SyntheticPreviewFixtures
import java.io.Serializable
import java.time.LocalDate
import id.laju.core.model.TripQuality

// Debug-only presentation model. No repository, sensor, background job or network.
internal enum class Page { HOME, GARAGE, HISTORY, SETTINGS, INTRO, PREPARE, RECORD, REVIEW,
    SUMMARY, REMINDER, SERVICE, CONFIRM, SYNC, DETAIL, SCHEDULE, PRIVACY, SHOP, BOOK, ORDER, STATS, MANUAL, DATE, ADD, CORRECT, TRANSFER, VEHICLE, PROFILE }
internal enum class ThemeMode { SYSTEM, LIGHT, DARK }
internal enum class Signal { GOOD, WEAK, INTERRUPTED, DENIED }
internal enum class Category { TRIP, SERVICE }
internal data class Item(
    val type: Category,
    val synced: Boolean,
    val meters: Long,
    val partial: Boolean = false,
    val job: String = "",
    val date: String = "",
    val previous: Long = 0,
    val reason: String = "",
    val day: LocalDate = demoStart,
    val seconds: Int = 180,
    val manual: Boolean = false,
    val archive: Boolean = false,
    val receipt: Order? = null,
    val next: Long? = null,
    val eventId: String = "",
    val instant: Long = 0,
    val peak: Double? = null,
    val failed: Boolean = false,
) : Serializable {
    val countsAsTrip get() = type == Category.TRIP && !failed
}

internal data class Vehicle(
    val official: Long,
    val panel: Long,
    val interval: Long?,
    val anchor: Long,
    val events: List<Item> = emptyList(),
    val read: Boolean = false,
    val draft: Draft? = null,
    val lastService: LocalDate = demoStart.minusDays(12),
    val today: LocalDate = demoStart,
    val months: Int = 6,
    val triggered: LocalDate? = null,
    val order: Order? = null,
    val cycle: Int = 0,
    val legacyHistory: Boolean = false,
    val live: LiveVehicle? = null,
) : Serializable {
    val waiting get() = events.filter { !it.synced && !it.failed }
    val estimate get() = live?.estimate ?: OdometerMath.computeLocalEstimate(official, waiting.map { it.meters })
    val target get() = if (live != null) live.target else interval?.let { OdometerMath.computeDueMeters(panel, it) }
    val left get() = target?.let { OdometerMath.computeRemainingMeters(it, estimate) }
    val deadline get() = if (live != null) live.deadline else interval?.let { OdometerMath.addCalendarMonths(lastService, months) }
    val timeDue get() = live?.timeDue ?: (deadline?.let { today >= it } == true)
    val scheduled get() = if (live != null) live.cycle != null else interval != null
    val due get() = triggered != null || timeDue || left?.let { it <= 0 } == true
    fun evaluate() = if (triggered == null && due) copy(triggered = today) else this
    // Only the length of the visual scale is bounded. The signed countdown is unchanged.
    val serviceProgress get() = interval?.takeIf { it > 0 }?.let {
        ((estimate - panel).toDouble() / it).coerceIn(0.0, 1.0).toFloat()
    }
    fun sync() = if (waiting.isEmpty()) this else copy(
        official = estimate, events = events.map { it.copy(synced = true) },
    )

    fun finishTrip(online: Boolean, partial: Boolean): Vehicle {
        val distance = SyntheticPreviewFixtures.sampleTrips.first().distanceM.toLong()
        val trip = Item(Category.TRIP, online, distance, partial, day = today)
        return copy(
            official = if (online) official + distance else official,
            events = listOf(trip) + events,
        ).evaluate()
    }
}

internal data class Draft(
    val km: String,
    val job: String = "",
    val reason: String = "",
    val day: LocalDate = demoStart,
    val bookingId: Int? = null,
    val date: String = day.pretty(),
) : Serializable {
    val meters get() = km.toLongOrNull()?.takeIf { it in 0..9_999_999 }?.times(1000)
    fun validFor(v: Vehicle): Boolean {
        val panel = meters ?: return false
        val step = v.interval ?: return false
        return panel >= v.anchor && panel + step <= OdometerMath.MAX_VEHICLE_METERS &&
            job.isNotBlank() && (panel == v.estimate || reason.isNotBlank())
    }
}

private fun initialGarage() = listOf(SyntheticPreviewFixtures.motor, SyntheticPreviewFixtures.car).map {
    Vehicle(it.estimateM, it.cycle?.servicePanelM ?: it.anchorPanelM, it.cycle?.intervalM, it.anchorPanelM, legacyHistory = it == SyntheticPreviewFixtures.motor)
}

// Keep the original pair as the unit-test oracle only. The app starts with the
// two sample vehicles, each with its own demo service cycle.
internal fun studioStart(): PreviewState {
    val innova = Vehicle(18752000, 17000000, 3000000, 17000000, lastService = LocalDate.of(2026, 7, 18),
        events = listOf(archiveTrip(12400, 1116), archiveTrip(28600, 2340, 1), archiveTrip(8600, 903, 2)))
    val nmax = Vehicle(998000, 900000, 100000, 900000, lastService = LocalDate.of(2026, 6, 24),
        events = listOf(archiveTrip(2000, 180).copy(synced = false))).evaluate()
    return PreviewState(garage = listOf(innova, nmax))
}

internal fun PreviewState.neighbour(step: Int) = Math.floorMod(index + step, garage.size)
private fun archiveTrip(meters: Long, seconds: Int, days: Long = 0) =
    Item(Category.TRIP, true, meters, day = demoStart.minusDays(days), seconds = seconds, archive = true)

internal data class PreviewState(
    val page: Page = Page.HOME,
    val garage: List<Vehicle> = initialGarage(),
    val index: Int = 0,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val reduce: Boolean = false,
    val online: Boolean = false,
    val signal: Signal = Signal.GOOD,
    val recording: Boolean = false,
    val review: Boolean = false,
    val category: Category = Category.TRIP,
    val historyIndex: Int = index,
    val reminderFrom: Page = Page.HOME,
    val prepareFrom: Page = Page.HOME,
    val selected: Int = 0,
    val detailId: String = "",
    val edit: Draft? = null,
    val returnPage: Page = Page.HOME,
    val confirmed: Boolean = false,
    val nextId: Int = 101,
    val selectedId: Int = 0,
    val shopFrom: Page = Page.HOME,
    val scheduleFrom: Page = Page.HOME,
    val statsDays: Int = 7,
    val metric: Int = 0,
    val compare: Boolean = true,
    val oldestFirst: Boolean = false,
) : Serializable {
    val v get() = garage[index]
    val historyVehicle get() = garage[historyIndex]
    // Reuse the same row IDs for the tab count, visible list and detail screen.
    // Only the sample motor has records predating the demo session.
    fun historyRows(type: Category): List<Int> = buildList {
        historyVehicle.events.forEachIndexed { i, item -> if (item.type == type) add(i) }
        if (historyVehicle.legacyHistory) add(if (type == Category.TRIP) -1 else -2)
    }
    val locked get() = recording || review
    val current get() = if (review) Page.REVIEW else if (recording) Page.RECORD else Page.PREPARE

    fun update(value: Vehicle) = copy(garage = garage.mapIndexed { i, old -> if (i == index) value.evaluate() else old })
    fun schedule() = copy(page = Page.SCHEDULE, scheduleFrom = page)
    fun shop() = copy(page = Page.SHOP, shopFrom = page)
    fun openOrder(id: Int) = copy(page = Page.ORDER, selectedId = id)
    fun advance(days: Long): PreviewState {
        if (locked || days !in 0L..365L) return this
        return copy(garage = garage.map { it.copy(today = it.today.plusDays(days)).evaluate() })
    }
    fun book(day: LocalDate, job: String): PreviewState {
        if (page != Page.BOOK || locked || v.order != null || v.draft != null || job.isBlank() ||
            v.interval == null || day !in v.today..v.today.plusDays(365)) return this
        val order = Order(nextId, index, v.cycle, day, job)
        return update(v.copy(order = order)).copy(nextId = nextId + 1).openOrder(order.id)
    }
    fun progress(from: Stage, to: Stage): PreviewState {
        val order = v.order ?: return this
        if (locked || page != Page.ORDER || order.id != selectedId || order.vehicle != index ||
            order.cycle != v.cycle || order.stage != from || !order.allows(to, v.today)) return this
        return update(v.copy(order = order.copy(stage = to)))
    }
    fun enterTrip(meters: Int, minutes: Int, ago: Long): PreviewState {
        if (page != Page.MANUAL || locked || ago !in 0L..180L || minutes !in 1..1440 ||
            meters !in 1..1_500_000 || !OdometerMath.isTripPlausible(meters, minutes * 60, 0, TripQuality.GOOD) ||
            v.estimate + meters > OdometerMath.MAX_VEHICLE_METERS) return this
        val trip = Item(Category.TRIP, online, meters.toLong(), day = v.today.minusDays(ago),
            seconds = minutes * 60, manual = true)
        return update(v.copy(official = v.official + if (online) meters else 0,
            events = listOf(trip) + v.events)).copy(page = Page.SUMMARY, selected = 0, confirmed = false)
    }
    fun pick(i: Int) = if (locked || i !in garage.indices) this else copy(
        index = i, historyIndex = i, page = Page.HOME,
    )
    fun inspectVehicle(i: Int) = if (locked || i !in garage.indices || page != Page.GARAGE) this
        else pick(i).copy(page = Page.VEHICLE)
    fun history() = copy(page = Page.HISTORY, historyIndex = index)
    fun statistics() = copy(page = Page.STATS, returnPage = page,
        historyIndex = if (page == Page.HISTORY) historyIndex else index)
    fun filterHistory(i: Int) = if (locked || i !in garage.indices) this else copy(historyIndex = i)
    fun detail(i: Int) = copy(page = Page.DETAIL, detailId = (if (page == Page.HISTORY) historyVehicle else v).events.getOrNull(i)?.eventId.orEmpty(), selected = i, returnPage = page, confirmed = false)
    fun reminder() = copy(page = Page.REMINDER, reminderFrom = page)
    fun prepareTrip() = if (locked) this else copy(
        page = Page.PREPARE, prepareFrom = page, index = if (page == Page.HISTORY) historyIndex else index,
    )
    fun connect(value: Boolean) = copy(online = value, garage = if (value) garage.map { it.sync() } else garage)
    fun start() = if (locked || signal == Signal.DENIED || v.estimate + 2000 > OdometerMath.MAX_VEHICLE_METERS) this else copy(page = Page.RECORD, recording = true)
    fun stop(): PreviewState {
        if (!recording) return this
        return if (signal == Signal.INTERRUPTED) copy(recording = false, review = true, page = Page.REVIEW)
        else finish(false)
    }
    private fun finish(partial: Boolean) = update(v.finishTrip(online, partial)).copy(
        recording = false, review = false, page = Page.SUMMARY, selected = 0, category = Category.TRIP,
    )
    fun accept() = if (review) finish(true) else this
    fun openService(): PreviewState {
        if (locked || !v.scheduled) return this
        if (v.live != null) return copy(page = Page.SERVICE, returnPage = page)
        val order = v.order
        if (order != null && (page != Page.ORDER || selectedId != order.id || order.stage != Stage.VERIFIED)) {
            return shop().openOrder(order.id)
        }
        val form = v.draft ?: Draft((v.estimate / 1000).toString(), order?.job.orEmpty(),
            day = v.today, bookingId = order?.id)
        return copy(edit = form, page = Page.SERVICE, returnPage = page)
    }
    private fun matchesOrder(form: Draft): Boolean {
        val order = v.order ?: return form.bookingId == null
        return order.id == form.bookingId && order.stage == Stage.VERIFIED && order.cycle == v.cycle &&
            order.vehicle == index && order.job == form.job && order.day <= form.day
    }
    fun store(): PreviewState {
        val input = edit ?: return this
        if (!input.validFor(v) || !matchesOrder(input) || locked || page != Page.SERVICE) return this
        return if (!online || v.waiting.isNotEmpty()) update(v.copy(draft = input)).copy(
            page = Page.REMINDER, edit = null,
            reminderFrom = if (returnPage == Page.REMINDER) reminderFrom else Page.HOME,
        ) else copy(page = Page.CONFIRM)
    }
    fun confirm(): PreviewState {
        val input = edit ?: return this
        if (page != Page.CONFIRM || !online || locked || v.waiting.isNotEmpty() || !input.validFor(v) || !matchesOrder(input)) return this
        val panel = input.meters ?: return this
        val target = OdometerMath.computeDueMeters(panel, requireNotNull(v.interval))
        val record = Item(Category.SERVICE, true, panel, job = input.job, date = input.date,
            previous = v.estimate, reason = input.reason, day = input.day, next = target,
            receipt = v.order?.copy(stage = Stage.DONE))
        return update(v.copy(
            official = panel, panel = panel, anchor = panel, read = false, draft = null, events = listOf(record) + v.events,
            lastService = input.day, cycle = v.cycle + 1, order = null, triggered = null,
        )).copy(page = Page.DETAIL, returnPage = Page.HOME, selected = 0, edit = null, confirmed = true)
    }
    fun back() = when (page) {
        Page.VEHICLE -> copy(page = Page.GARAGE)
        Page.PROFILE -> copy(page = Page.SETTINGS)
        Page.ADD, Page.CORRECT, Page.TRANSFER -> copy(page = returnPage)
        Page.REMINDER -> copy(page = reminderFrom)
        Page.PREPARE -> copy(page = prepareFrom)
        Page.CONFIRM -> copy(page = Page.SERVICE)
        Page.SERVICE, Page.DETAIL, Page.SYNC, Page.PRIVACY -> copy(page = returnPage, confirmed = false, edit = null)
        Page.INTRO, Page.DATE -> copy(page = Page.SETTINGS)
        Page.STATS -> copy(page = returnPage)
        Page.MANUAL -> copy(page = Page.HISTORY)
        Page.ORDER, Page.BOOK -> copy(page = Page.SHOP)
        Page.SHOP -> copy(page = shopFrom)
        Page.SCHEDULE -> copy(page = scheduleFrom)
        else -> copy(page = Page.HOME)
    }
}
