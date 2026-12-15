package id.laju.preview

import id.laju.R

import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LocalFleet = compositionLocalOf<List<Vehicle>> { emptyList() }
@Composable internal fun vehicleName(i: Int) = LocalFleet.current.getOrNull(i)?.live?.name ?: s(if (i == 0) R.string.innova else R.string.nmax)
@Composable internal fun vehicleKind(i: Int) = s(if (!isMotor(i)) R.string.kind_car else R.string.kind_motor)
@Composable internal fun remaining(v: Vehicle) =
    if (v.timeDue) s(R.string.due) else if (v.left == null && v.scheduled) v.deadline?.pretty() ?: s(R.string.schedule) else countdown(v.left)

@Composable internal fun isMotor(i: Int) = LocalFleet.current.getOrNull(i)?.live?.motor ?: (i == 1)
@Composable internal fun vehicleIcon(i: Int) = if (isMotor(i)) R.drawable.ic_motorcycle else R.drawable.ic_car

// .stat in preview.css: small label with icon and caret, large value, muted detail.
@Composable private fun Stat(modifier: Modifier, icon: Int, name: String, value: String, detail: String, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 6.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Glyph(icon, ink.copy(alpha = .85f), 16)
            Text(name, Modifier.weight(1f, false), style = Small.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = ink.copy(alpha = .85f), maxLines = 1)
            Glyph(R.drawable.ic_caret_right, subdued, 12)
        }
        RollText(value, Metric.copy(fontSize = if (value.length > 13) 19.sp else 24.sp), ink)
        RollText(detail, Small, subdued)
    }
}

@Composable private fun Stats(state: PreviewState, set: Change) {
    val v = state.v
    val recent = v.events.withIndex().filter { it.value.type == Category.TRIP && !it.value.failed }.maxByOrNull { it.value.day }
    val seeded = v.legacyHistory && (recent == null || recent.value.day < demoStart.minusDays(1))
    @Composable fun Service(mod: Modifier) = Stat(mod, R.drawable.ic_wrench, s(R.string.next_service),
        if (!v.scheduled) s(R.string.schedule) else remaining(v),
        when {
            v.timeDue -> s(R.string.by_date)
            v.due -> s(if (v.waiting.isEmpty()) R.string.active else R.string.provisional_basis)
            v.deadline != null -> s(R.string.deadline_or, requireNotNull(v.deadline).pretty())
            v.scheduled -> "Berdasarkan jarak"
            else -> s(R.string.unscheduled)
        }) { set(if (!v.scheduled && !state.locked) state.schedule() else state.reminder()) }
    @Composable fun Trip(mod: Modifier) {
        val item = recent?.value
        Stat(mod, R.drawable.ic_path, if (LocalAccount.current?.deviceOnly == true) "Terakhir" else s(R.string.latest_drive),
            when { seeded -> s(R.string.prior_dist); item != null -> measuredDistance(item.meters); else -> s(R.string.empty_distance) },
            when { seeded -> s(R.string.mins24); item != null -> durationLabel(item.seconds); else -> s(R.string.history) }) {
            set(when { seeded -> state.detail(-1); recent != null -> state.detail(recent.index); else -> state.history() })
        }
    }
    if (wideText) Column { Service(Modifier.fillMaxWidth()); Rule(); Trip(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
        Service(Modifier.weight(1f))
        VerticalDivider(Modifier.padding(vertical = 8.dp), color = line)
        Trip(Modifier.weight(1f).padding(start = 10.dp))
    }
}

// Quiet glass shortcut used under the main action.
@Composable private fun Shortcut(icon: Int, label: String, modifier: Modifier, click: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Row(modifier.magnetic().heightIn(min = 52.dp).glass(Color(palette.glass), Color(palette.glassEdge), shape, Color(palette.shadow), 4.dp)
        .clip(shape).tonalClick(Color.Transparent, ink, true, click).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Glyph(icon, ink, 19)
        Text(label, color = ink, style = Label, maxLines = 1)
    }
}

@Composable internal fun Home(state: PreviewState, set: Change, gutter: Dp) {
    val v = state.v
    VehicleHeader(state, set)
    Stats(state, set)
    Reveal(LocalAccount.current?.deviceOnly != true && v.waiting.isNotEmpty()) { Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .clickable(role = Role.Button) { set(state.copy(page = Page.SYNC, returnPage = Page.HOME)) }
        .padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Glyph(R.drawable.ic_cloud_slash, ink, 18)
        Text(s(R.string.pending_line, km(v.estimate - v.official), km(v.official)), Modifier.weight(1f), style = Small, color = ink)
        Glyph(R.drawable.ic_caret_right, subdued, 14)
    } }
    // The action block changes with the vehicle (service due or not): it fades
    // and resizes instead of jumping.
    val mode = when { state.locked -> 0; (v.due || v.draft != null) && v.order == null -> 1; else -> 2 }
    Swap(mode) { m ->
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (m) {
                0 -> Action(s(if (state.review) R.string.review else R.string.resume), R.drawable.ic_navigation_arrow_fill) {
                    set(state.copy(page = state.current))
                }
                1 -> {
                    Action(s(if (v.draft != null) R.string.open_draft else R.string.service), R.drawable.ic_wrench) { set(state.openService()) }
                    Action(s(R.string.start), R.drawable.ic_play_fill, primary = false) { set(state.prepareTrip()) }
                }
                else -> Action(s(R.string.start), R.drawable.ic_play_fill) { set(state.prepareTrip()) }
            }
        }
    }
    if (!state.locked) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Shortcut(R.drawable.ic_wrench, s(R.string.workshop), Modifier.weight(1f)) { set(state.shop()) }
            Shortcut(R.drawable.ic_timer, s(R.string.statistics), Modifier.weight(1f)) { set(state.statistics()) }
        }
        v.order?.let { order ->
            StudioList { RowItem(R.drawable.ic_wrench, order.job, s(R.string.order_line, order.id, s(order.stage.label))) {
                set(state.shop().openOrder(order.id))
            } }
        }
    }
}

// Garage cards from design test.zip: photo on top, name with check, estimate and countdown.
@Composable internal fun Garage(state: PreviewState, set: Change) {
    if (state.v.live != null && !state.locked) Action("Tambah kendaraan", R.drawable.ic_car) { set(state.copy(page = Page.ADD, returnPage = Page.GARAGE)) }
    Heading(s(R.string.garage), s(if (state.locked) R.string.locked else R.string.choose_hint))
    val source = LocalSource.current
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        state.garage.indices.forEach { i ->
            val v = state.garage[i]
            val active = i == state.index
            val shape = RoundedCornerShape(24.dp)
            val edge by androidx.compose.animation.animateColorAsState(if (active) ink else Color(palette.glassEdge),
                fade(motion(Motion.Lens)), label = "cardEdge")
            val weight by androidx.compose.animation.core.animateDpAsState(if (active) 2.dp else 1.dp, ease(motion(Motion.Lens)), label = "cardWeight")
            var card by remember { mutableStateOf(Rect.Zero) }
            Column(Modifier.fillMaxWidth().clip(shape).background(Color(palette.list))
                .onGloballyPositioned { card = it.boundsInRoot() }
                .border(weight, edge, shape)
                .clickable(enabled = !state.locked, role = Role.Button) {
                    source.bounds = card
                    source.page = Page.VEHICLE
                    set(state.inspectVehicle(i))
                }
                .padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(palette.heroTop), Color(palette.heroBottom))))
                    .padding(horizontal = 12.dp, vertical = 8.dp)) { Studio(i, 168.dp) }
                Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(vehicleName(i), Modifier.weight(1f, false), color = ink, style = Section)
                    androidx.compose.animation.AnimatedVisibility(active,
                        enter = fadeIn(fade(motion(Motion.Reveal))) + scaleIn(ease(motion(Motion.Reveal)), initialScale = .7f),
                        exit = fadeOut(fade(motion(Motion.Tab)))) { Glyph(R.drawable.ic_check_circle, ink, 20, s(R.string.active_vehicle)) }
                }
                RollText(vehicleKind(i) + " · " + km(v.estimate) + " · " + remaining(v), Small, subdued, Modifier.padding(horizontal = 20.dp))
                ServiceMeterRow(v)
            }
        }
    }
    StudioList {
        RowItem(R.drawable.ic_wrench, if (state.v.live != null) "Servis berkala" else s(R.string.workshop_queue), if (state.v.live != null) vehicleName(state.index) else s(R.string.demo_shop), action = if (state.locked) null else ({ set(state.shop()) }))
        Rule()
        if (!state.locked && !state.v.scheduled) RowItem(R.drawable.ic_calendar_blank, s(R.string.schedule)) { set(state.schedule()) }
        else RowItem(R.drawable.ic_bell, s(R.string.view_reminder), vehicleName(state.index)) { set(state.reminder()) }
    }
}

@Composable internal fun GarageDetail(state: PreviewState, set: Change) {
    val v = state.v
    Heading(vehicleName(state.index), vehicleKind(state.index))
    Studio(state.index, 210.dp)
    Panel {
        PairLine("Odometer", km(v.estimate))
        Rule()
        PairLine("Servis berikutnya", if (v.scheduled) remaining(v) else "Belum diatur")
        v.target?.let { PairLine("Target servis", km(it)) }
        v.deadline?.let { PairLine("Batas waktu", it.pretty()) }
        if (v.serviceProgress != null) ServiceMeter(v)
    }
    Action(if (v.scheduled) "Lihat pengingat" else "Atur jadwal servis", R.drawable.ic_wrench) {
        set(if (v.scheduled) state.reminder() else state.schedule())
    }
    Action("Kembali ke garasi", R.drawable.ic_car, primary = false) { set(state.back()) }
}

@Composable private fun ServiceMeterRow(v: Vehicle) {
    if (v.serviceProgress == null) return
    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) { ServiceMeter(v) }
}

// Reminder sheet: ring (Liquid Progress Ring, calm), facts, then actions.
@Composable internal fun Reminder(state: PreviewState, set: Change) {
    val v = state.v
    Heading(s(R.string.reminder), vehicleName(state.index))
    if (v.interval != null) Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        ServiceRing(v, remaining(v), s(R.string.ring_caption, km(requireNotNull(v.interval))))
    } else Text(remaining(v), color = ink, style = Hero)
    StudioList {
        v.target?.let { PairLine(s(R.string.target), km(it)); Rule() }
        if (v.deadline != null) { PairLine(s(R.string.due_day), requireNotNull(v.deadline).pretty()); Rule() }
        PairLine(s(R.string.device), km(v.estimate))
        Rule()
        PairLine(s(R.string.official), km(v.official))
        if (v.due) {
            Rule()
            PairLine(s(R.string.status), s(if (v.waiting.isNotEmpty()) R.string.provisional else R.string.active))
            Rule()
            PairLine(s(R.string.trigger), (v.triggered ?: v.today).pretty())
        }
    }
    if (v.due) RollText(s(if (v.read) R.string.read_explain else R.string.unread_explain), Small, subdued)
    Reveal(LocalAccount.current?.deviceOnly != true && v.waiting.isNotEmpty()) { Notice(if (v.due) s(R.string.local_basis) else s(R.string.pending, km(v.estimate - v.official)),
        R.drawable.ic_cloud_slash, true) }
    Reveal(v.draft != null) { Notice(s(R.string.draft_saved), R.drawable.ic_pencil_simple) }
    if (state.locked) Action(s(if (state.review) R.string.review else R.string.resume)) { set(state.copy(page = state.current)) }
    else if (v.interval != null) {
        Action(s(if (v.order != null) R.string.track_order else if (v.draft == null) R.string.service else R.string.open_draft),
            R.drawable.ic_wrench) { set(state.openService()) }
        if (v.order == null && v.draft == null) Action(s(R.string.book), R.drawable.ic_calendar_blank, primary = false) {
            set(state.shop().copy(page = Page.BOOK))
        }
        Reveal(v.due && !v.read) { Action(s(R.string.mark_read), R.drawable.ic_check, primary = false) {
            set(state.update(v.copy(read = true)))
        } }
        Action(s(R.string.edit_schedule), R.drawable.ic_calendar_blank, primary = false) { set(state.schedule()) }
    } else Action(s(R.string.schedule)) { set(state.schedule()) }
    if (!state.online && (v.draft != null || v.waiting.isNotEmpty())) {
        Action(s(R.string.sync_preview), R.drawable.ic_arrows_clockwise, primary = false) {
            set(state.copy(page = Page.SYNC, returnPage = Page.REMINDER))
        }
    }
}
