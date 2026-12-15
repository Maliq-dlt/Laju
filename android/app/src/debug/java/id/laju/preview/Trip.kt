package id.laju.preview

import id.laju.R

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.laju.feature.SyntheticPreviewFixtures
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider

// Recording sheet from design test.zip: centred speed, then plain lines.
// Values change instantly (0 ms); there is no counting animation.
@Composable private fun TripFigures(hasSignal: Boolean) {
    val example = SyntheticPreviewFixtures.sampleTrips.first()
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (hasSignal) digits(example.averageKmh.toLong()) else s(R.string.unavailable),
                Modifier.alignByBaseline(), style = Speed, color = ink)
            Text(s(R.string.speed_unit), Modifier.alignByBaseline(), style = Section, color = ink)
        }
        Text(s(if (hasSignal) R.string.sim_only else R.string.no_speed), color = subdued, style = Small, textAlign = TextAlign.Center)
    }
    StudioList {
        PairLine(s(R.string.distance), km(example.distanceM.toLong()))
        Rule()
        PairLine(s(R.string.elapsed), s(R.string.duration))
    }
}

@Composable internal fun Trip(state: PreviewState, set: Change, compactRecording: Boolean) {
    val signal = state.signal
    val weak = signal == Signal.WEAK
    val denied = signal == Signal.DENIED
    if (state.page == Page.PREPARE) {
        Heading(s(R.string.prepare))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(vehicleName(state.index), style = Strong, color = ink)
                Text(km(state.v.estimate), style = Label, color = subdued)
            }
            if (!wideText) VehicleArt(state.index, Modifier.widthIn(max = 132.dp).heightIn(max = 76.dp))
        }
        Panel {
            PairLine(s(R.string.scenario), s(R.string.sim_trip))
            Rule()
            Text(s(R.string.gps_demo), style = Strong, color = ink)
            Options(listOf(s(R.string.good), s(R.string.weak), s(R.string.interrupted)),
                if (denied) -1 else signal.ordinal) { set(state.copy(signal = Signal.entries[it])) }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(denied, role = Role.Switch) {
                set(state.copy(signal = if (it) Signal.DENIED else Signal.GOOD))
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s(R.string.permission), Modifier.weight(1f), style = Label, color = ink)
                CalmSwitch(denied)
            }
        }
        Swap(denied) { d ->
            if (d) Notice(s(R.string.permission_hint), R.drawable.ic_warning_circle, true)
            else Notice(s(R.string.prepare_hint))
        }
        Action(s(R.string.begin), R.drawable.ic_play_fill, enabled = !denied) { set(state.start()) }
        Action(s(R.string.cancel), primary = false) { set(state.back()) }
    } else if (state.page == Page.RECORD) {
        Heading(s(R.string.recording), vehicleName(state.index) + " · " + s(if (weak) R.string.gps_weak else R.string.gps_good) +
            " · " + s(if (state.online) R.string.online else R.string.offline))
        TripFigures(!weak)
        Reveal(weak) { Notice(s(R.string.frozen), R.drawable.ic_warning_circle, true) }
        Text(s(R.string.safety), color = subdued, style = Label)
    } else {
        var dropping by rememberSaveable { mutableStateOf(false) }
        Heading(s(R.string.review_title), vehicleName(state.index))
        Notice(s(R.string.review_info), R.drawable.ic_warning_circle, true)
        Panel {
            PairLine(s(R.string.valid_part), km(2_000))
            PairLine(s(R.string.valid_duration), s(R.string.three_min))
            PairLine(s(R.string.gap), s(R.string.no_data))
        }
        Action(s(R.string.save_valid), R.drawable.ic_check) { set(state.accept()) }
        Action(s(R.string.discard), R.drawable.ic_trash, false) { dropping = true }
        if (dropping) ConfirmDialog(s(R.string.discard_title), s(R.string.discard_body),
            s(R.string.discard), { dropping = false }) {
            dropping = false
            set(state.copy(review = false, page = Page.HOME))
        }
    }
}

@Composable internal fun ConfirmDialog(title: String, message: String, ok: String, dismiss: () -> Unit, confirm: () -> Unit) {
    val duration = motion(Motion.Dialog)
    Dialog(onDismissRequest = dismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setWindowAnimations(0)
            window?.setGravity(android.view.Gravity.BOTTOM)
        }
        val opacity = remember(duration) { Animatable(if (duration > 0) 0f else 1f) }
        LaunchedEffect(duration) { if (duration > 0) opacity.animateTo(1f, fade(duration)) }
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = opacity.value }
            .background(paper, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = Section, color = ink)
            Text(message, style = Body, color = subdued)
            Action(ok, click = confirm)
            Action(s(R.string.cancel), primary = false, click = dismiss)
        }
    }
}

@Composable internal fun EventRow(state: PreviewState, index: Int, item: Item, set: Change) {
    val trip = item.type == Category.TRIP
    val label = if (trip) s(R.string.trip) else item.job
    val desc = if (item.failed) "Perlu ditinjau" else if (!item.synced) s(R.string.queued) else if (trip) item.day.pretty() else item.date
    RowItem(if (trip) R.drawable.ic_path else R.drawable.ic_wrench, label, desc, km(item.meters)) {
        set(state.detail(index))
    }
}

@Composable internal fun InitialRow(state: PreviewState, set: Change, id: Int) {
    if (id == -1) {
        RowItem(R.drawable.ic_path, s(R.string.trip), s(R.string.prior_trip), s(R.string.prior_dist)) {
            set(state.detail(id))
        }
    } else {
        RowItem(R.drawable.ic_wrench, s(R.string.oil), s(R.string.prior_service), km(900000)) {
            set(state.detail(id))
        }
    }
}

// .filter in preview.css with the sliding segment lens. Counts stay in the label.
@Composable private fun HistoryTabs(current: Category, rows: Map<Category, List<Int>>, choose: (Category) -> Unit) {
    val labels = Category.entries.map { type ->
        s(if (type == Category.TRIP) R.string.trip else R.string.service_type) + " · " + digits(rows.getValue(type).size.toLong())
    }
    Options(labels, current.ordinal) { choose(Category.entries[it]) }
}

@Composable internal fun History(state: PreviewState, set: Change) {
    Heading(s(R.string.history))
    LocalAccount.current?.historyStatus?.let { Text(it, color = subdued, style = Small) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    // .switch: vehicle name with a caret, opens the other vehicles inline.
    Row(Modifier.clip(RoundedCornerShape(16.dp)).heightIn(min = 48.dp)
        .clickable(enabled = !state.locked, role = Role.Button) { choosing = !choosing }.padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(vehicleName(state.historyIndex), color = ink, style = Strong)
        if (!state.locked) {
            val turn by androidx.compose.animation.core.animateFloatAsState(if (choosing) 180f else 0f, ease(motion(Motion.Lens)), label = "caret")
            Box(Modifier.graphicsLayer { rotationZ = turn }) { Glyph(R.drawable.ic_caret_down, ink, 16) }
        }
    }
    Reveal(choosing && !state.locked) { StudioList {
        state.garage.indices.filter { it != state.historyIndex }.forEach { i ->
            RowItem(vehicleIcon(i), vehicleName(i)) {
                choosing = false
                set(state.filterHistory(i))
            }
        }
    } }
    if (state.locked) Notice(s(R.string.locked), R.drawable.ic_lock_key)
    val vehicle = state.historyVehicle
    val rows = remember(state.historyIndex, vehicle.events) { Category.entries.associateWith(state::historyRows) }
    HistoryTabs(state.category, rows) { set(state.copy(category = it)) }
    val ordered = rows.getValue(state.category).sortedByDescending { id ->
        vehicle.events.getOrNull(id)?.day ?: demoStart.minusDays(if (id == -1) 1 else 12)
    }
    val visible = if (state.oldestFirst) ordered.reversed() else ordered
    if (visible.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(vehicleIcon(state.historyIndex), subdued, 36)
            Text(s(if (vehicle.events.isEmpty()) R.string.empty_history else R.string.empty_type),
                color = subdued, style = Body, textAlign = TextAlign.Center)
        }
    } else StudioList {
        visible.forEachIndexed { position, id ->
            key(state.historyIndex, vehicle.events.getOrNull(id)?.eventId?.takeIf { it.isNotEmpty() } ?: id) {
                if (position > 0) Rule()
                if (id < 0) InitialRow(state, set, id)
                else EventRow(state, id, vehicle.events[id], set)
            }
        }
    }
    if (visible.size > 1) RowItem(R.drawable.ic_arrows_clockwise,
        s(if (state.oldestFirst) R.string.sort_new else R.string.sort_old)) { set(state.copy(oldestFirst = !state.oldestFirst)) }
    if (state.category == Category.TRIP && !state.locked) {
        StudioList {
            RowItem(R.drawable.ic_path, s(R.string.statistics)) { set(state.copy(page = Page.STATS)) }
            if (vehicle.live == null) Rule()
            if (vehicle.live == null) RowItem(R.drawable.ic_pencil_simple, s(R.string.custom_trip)) {
                set(state.copy(page = Page.MANUAL, index = state.historyIndex))
            }
        }
        val label = if (state.historyIndex == state.index) s(R.string.start)
            else s(R.string.use_vehicle, vehicleName(state.historyIndex))
        Action(label, R.drawable.ic_play, false) { set(state.prepareTrip()) }
    }
}

@Composable internal fun Detail(state: PreviewState, set: Change) {
    val prior = state.selected < 0
    val vehicleIndex = if (state.page == Page.DETAIL && state.returnPage == Page.HISTORY)
        state.historyIndex else state.index
    val vehicle = state.garage[vehicleIndex]
    val item = vehicle.events.getOrNull(state.selected)
    val service = if (prior) state.selected == -2 else item?.type == Category.SERVICE
    val summary = state.page == Page.SUMMARY
    val title = when {
        state.confirmed -> s(R.string.service_done)
        service -> s(R.string.detail_service)
        summary -> s(R.string.summary)
        else -> s(R.string.detail_trip)
    }
    Heading(title, vehicleName(vehicleIndex))
    val synced = item?.synced != false
    if (summary || state.confirmed) Notice(s(if (synced) R.string.saved_demo else
        R.string.saved_device), R.drawable.ic_check_circle)
    Panel {
        if (service) {
            val panel = if (prior) 900000L else requireNotNull(item).meters
            Text(if (prior) s(R.string.oil) else requireNotNull(item).job, color = ink, style = Section)
            PairLine(s(R.string.date), if (prior) s(R.string.prior_service) else requireNotNull(item).date)
            PairLine(s(R.string.panel), km(panel))
            PairLine(s(R.string.new_target), km(if (prior) 1000000L else requireNotNull(item?.next)))
            if (!prior && item != null && item.reason.isNotBlank()) {
                PairLine(s(R.string.delta), km(panel - item.previous))
                PairLine(s(R.string.reason), item.reason)
            }
        } else {
            Text(if (prior) s(R.string.prior_dist) else km(requireNotNull(item).meters), color = ink, style = Hero)
            val manual = item?.manual == true
            PairLine(s(R.string.time), when {
                prior -> s(R.string.prior_time)
                manual || item?.archive == true -> requireNotNull(item).day.pretty()
                else -> requireNotNull(item).day.pretty() + " · 08.00–08.03"
            })
            PairLine(s(R.string.elapsed), if (prior) s(R.string.mins24) else durationLabel(requireNotNull(item).seconds))
            PairLine(s(R.string.average), if (prior) s(R.string.speed_val, 31) else speedText(requireNotNull(item).meters, item.seconds))
            PairLine(s(R.string.peak), if (prior || manual || item?.archive == true) s(R.string.unavailable) else s(R.string.speed_val, 48))
            PairLine(s(R.string.quality), s(if (manual) R.string.manual else if (item?.partial == true) R.string.partial else R.string.good))
            if (!summary) PairLine(s(R.string.source), s(R.string.this_demo))
        }
        if (!summary && !state.confirmed) {
            Rule()
            PairLine(s(R.string.status), s(if (synced) R.string.official else R.string.queued))
        }
    }
    if (summary || state.confirmed) {
        PairLine(s(R.string.device), km(state.v.estimate))
        PairLine(s(R.string.official), km(state.v.official))
        Text(remaining(state.v), color = ink, style = Section)
    }
    Action(s(R.string.done), R.drawable.ic_check) { set(state.back()) }
    if (summary && state.v.due) Action(s(R.string.view_reminder), R.drawable.ic_bell, false) { set(state.reminder()) }
}
