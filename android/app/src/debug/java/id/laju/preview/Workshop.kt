package id.laju.preview

import id.laju.R

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

import java.io.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal val demoStart: LocalDate = LocalDate.of(2026, 12, 14)
private val formatter = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.forLanguageTag("id-ID"))
internal fun LocalDate.pretty(): String = format(formatter)

internal enum class Stage(val label: Int) {
    REQUEST(R.string.requested), SCHEDULED(R.string.scheduled), WORK(R.string.in_shop),
    CHECK(R.string.qc), VERIFIED(R.string.verify), DONE(R.string.completed)
}

internal data class Order(
    val id: Int, val vehicle: Int, val cycle: Int, val day: LocalDate, val job: String,
    val stage: Stage = Stage.REQUEST,
) : Serializable {
    fun allows(next: Stage, today: LocalDate) = when (stage) {
        Stage.REQUEST -> next == Stage.SCHEDULED
        Stage.SCHEDULED -> next == Stage.WORK && day <= today
        Stage.WORK -> next == Stage.CHECK
        Stage.CHECK -> next == Stage.VERIFIED || next == Stage.WORK
        Stage.VERIFIED, Stage.DONE -> false
    }
}

@Composable internal fun Workshop(state: PreviewState, set: Change) {
    val v = state.v
    val jobs = state.garage.flatMap { listOfNotNull(it.order) + it.events.mapNotNull(Item::receipt) }
        .sortedByDescending { it.id }
    when (state.page) {
        Page.DATE, Page.BOOK -> {
            val booking = state.page == Page.BOOK
            Heading(s(if (booking) R.string.book else R.string.simulation_day), if (booking) vehicleName(state.index) else v.today.pretty())
            var days by rememberSaveable { mutableStateOf(if (booking) "0" else "1") }
            val offset = days.toLongOrNull()?.takeIf { it in 0..365 }
            val kinds = listOf(s(R.string.periodic), s(R.string.oil_filter), s(R.string.brakes), s(R.string.tires))
            var kind by rememberSaveable { mutableIntStateOf(0) }
            if (booking) {
                Text(s(R.string.service_kind), style = Section, color = ink)
                StudioList {
                    kinds.forEachIndexed { i, name ->
                        RowItem(R.drawable.ic_wrench, name, active = i == kind) { kind = i }
                    }
                }
            }
            Field(s(R.string.days_after), days, true, if (offset == null) s(R.string.day_error) else null) { days = it }
            if (offset != null) PairLine(s(if (booking) R.string.appointment else R.string.simulation_day),
                v.today.plusDays(offset).pretty())
            Action(s(if (booking) R.string.book else R.string.clock_move), R.drawable.ic_calendar_blank,
                enabled = offset != null && !state.locked) {
                if (offset != null) set(if (booking) state.book(v.today.plusDays(offset), kinds[kind])
                    else state.advance(offset).back())
            }
            Notice(s(R.string.demo_shop))
        }
        Page.ORDER -> {
            val order = jobs.firstOrNull { it.id == state.selectedId } ?: return
            val vehicle = state.garage[order.vehicle]
            val receipt = vehicle.events.firstOrNull { it.receipt?.id == order.id }
            Heading(s(R.string.ticket, order.id), vehicleName(order.vehicle))
            Box(Modifier.fillMaxWidth().height(126.dp), contentAlignment = Alignment.Center) {
                VehicleArt(order.vehicle, Modifier.heightIn(max = 126.dp))
            }
            Panel {
                Text(order.job, style = Section, color = ink)
                PairLine(s(R.string.appointment), order.day.pretty())
                PairLine(s(R.string.status), s(order.stage.label), accent)
                if (receipt != null) {
                    PairLine(s(R.string.date), receipt.date)
                    PairLine(s(R.string.panel), km(receipt.meters))
                    PairLine(s(R.string.new_target), km(requireNotNull(receipt.next)))
                } else PairLine(s(R.string.device), km(vehicle.estimate))
            }
            fun move(stage: Stage) = set(state.progress(order.stage, stage))
            // Each workshop step fades into the next instead of swapping buttons in place.
            Swap(order.stage to (order.day > v.today)) { _ -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.locked) Notice(s(R.string.locked))
            else when (order.stage) {
                Stage.REQUEST -> Action(s(R.string.accept), R.drawable.ic_check) { move(Stage.SCHEDULED) }
                Stage.SCHEDULED -> if (order.day > v.today) {
                    PairLine(s(R.string.simulation_day), v.today.pretty())
                    Action(s(R.string.goto_day), R.drawable.ic_calendar_blank) {
                        set(state.advance(ChronoUnit.DAYS.between(v.today, order.day)))
                    }
                } else Action(s(R.string.begin_job), R.drawable.ic_wrench) { move(Stage.WORK) }
                Stage.WORK -> Action(s(R.string.inspect), R.drawable.ic_arrow_right) { move(Stage.CHECK) }
                Stage.CHECK -> {
                    Action(s(R.string.verify), R.drawable.ic_check_circle) { move(Stage.VERIFIED) }
                    Action(s(R.string.redo), R.drawable.ic_arrow_counter_clockwise, false) { move(Stage.WORK) }
                }
                Stage.VERIFIED -> {
                    if (!state.online) {
                        Notice(s(R.string.need_online), R.drawable.ic_wifi_slash, true)
                        Action(s(R.string.sync_preview), R.drawable.ic_arrows_clockwise) {
                            set(state.copy(page = Page.SYNC, returnPage = Page.ORDER))
                        }
                    }
                    Action(s(R.string.review_job), R.drawable.ic_check, state.online) { set(state.openService()) }
                }
                Stage.DONE -> Action(s(R.string.history), R.drawable.ic_clock_counter_clockwise) {
                    set(state.history().copy(category = Category.SERVICE))
                }
            }
            } }
        }
        else -> {
            Heading(s(R.string.workshop), s(R.string.demo_shop))
            if (!state.locked) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(vehicleName(state.index), Modifier.weight(1f), style = Section, color = ink)
                    RoundAction(R.drawable.ic_caret_right, s(R.string.next)) {
                        val next = state.neighbour(1)
                        set(state.copy(index = next, historyIndex = next))
                    }
                }
                when {
                    v.order != null -> Action(s(R.string.track_order), R.drawable.ic_wrench) { set(state.openOrder(v.order.id)) }
                    v.interval == null -> Action(s(R.string.schedule), R.drawable.ic_calendar_blank) { set(state.schedule()) }
                    v.draft != null -> Action(s(R.string.open_draft), R.drawable.ic_pencil_simple) { set(state.openService()) }
                    else -> Action(s(R.string.book), R.drawable.ic_calendar_blank) { set(state.copy(page = Page.BOOK)) }
                }
            }
            Text(s(R.string.workshop_queue), style = Section, color = ink)
            if (jobs.isEmpty()) Notice(s(R.string.empty_jobs))
            else {
                var query by rememberSaveable { mutableStateOf("") }
                var filter by rememberSaveable { mutableIntStateOf(0) }
                val statuses = listOf(null, Stage.REQUEST, Stage.SCHEDULED, Stage.WORK, Stage.CHECK, Stage.DONE)
                val labels = statuses.map { s(it?.label ?: R.string.queue_all) }
                Field(s(R.string.search), query) { query = it }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    labels.chunked(3).forEachIndexed { row, choices ->
                        Options(choices, filter - row * 3) { filter = row * 3 + it }
                    }
                }
                val names = state.garage.indices.map { vehicleName(it) }
                val matches = jobs.filter {
                    val status = if (it.stage == Stage.VERIFIED) Stage.CHECK else it.stage
                    (filter == 0 || status == statuses[filter]) &&
                        (names[it.vehicle] + " #" + it.id + " " + it.job).contains(query.trim(), ignoreCase = true)
                }
                if (matches.isEmpty()) Text(s(R.string.none), style = Body, color = subdued)
                StudioList {
                    matches.forEachIndexed { index, job ->
                        if (index > 0) Rule()
                        RowItem(vehicleIcon(job.vehicle), names[job.vehicle],
                            "#${job.id} · ${job.job} · ${job.day.pretty()}", s(job.stage.label)) {
                            set(state.copy(index = job.vehicle, historyIndex = job.vehicle).openOrder(job.id))
                        }
                    }
                }
            }
        }
    }
}
