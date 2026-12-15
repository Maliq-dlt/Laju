package id.laju.preview

import id.laju.R

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

import id.laju.core.domain.OdometerMath
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale

@Composable internal fun ManualTrip(state: PreviewState, set: Change) {
    var meters by rememberSaveable { mutableStateOf("2000") }
    var minutes by rememberSaveable { mutableStateOf("3") }
    var ago by rememberSaveable { mutableStateOf("0") }
    val offset = ago.toLongOrNull() ?: -1
    val next = state.enterTrip(meters.toIntOrNull() ?: 0, minutes.toIntOrNull() ?: 0, offset)
    Heading(s(R.string.custom_trip), vehicleName(state.index))
    Field(s(R.string.meters), meters, true) { meters = it }
    Field(s(R.string.minutes), minutes, true) { minutes = it }
    Field(s(R.string.ago), ago, true) { ago = it }
    if (next !== state) {
        PairLine(s(R.string.trip_day), state.v.today.minusDays(offset).pretty())
        PairLine(s(R.string.device), km(next.v.estimate))
    } else Notice(s(R.string.trip_invalid), R.drawable.ic_warning_circle, true)
    Action(s(R.string.trip_save), R.drawable.ic_check, enabled = next !== state) { set(next) }
}

internal data class Totals(val meters: Long, val seconds: Int, val count: Int) {
    fun value(metric: Int): Double = when (metric) {
        0 -> meters.toDouble()
        1 -> seconds.toDouble()
        2 -> count.toDouble()
        else -> if (seconds == 0) 0.0 else meters * 3.6 / seconds
    }
}

internal fun PreviewState.series(end: LocalDate, days: Int): List<Totals> {
    val trips = historyVehicle.events.filter { it.type == Category.TRIP && !it.failed } +
        if (historyVehicle.legacyHistory) listOf(Item(Category.TRIP, true, 12400, seconds = 1440, day = demoStart.minusDays(1))) else emptyList()
    val grouped = trips.groupBy { it.day }
    return List(days) { i ->
        val items = grouped[end.minusDays((days - 1 - i).toLong())].orEmpty()
        Totals(items.sumOf { it.meters }, items.sumOf { it.seconds }, items.size)
    }
}

private fun List<Totals>.total() = Totals(sumOf { it.meters }, sumOf { it.seconds }, sumOf { it.count })

@Composable internal fun speedText(meters: Long, seconds: Int): String {
    if (seconds <= 0 || meters <= 0) return s(R.string.unavailable)
    val value = if (meters <= Int.MAX_VALUE) OdometerMath.computeAverageKmh(meters.toInt(), seconds)
        else meters * 3.6 / seconds
    return NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID")).apply {
        maximumFractionDigits = 1
    }.format(value) + " " + s(R.string.speed_unit)
}

@Composable private fun Totals.label(metric: Int) = when (metric) {
    0 -> measuredDistance(meters)
    1 -> durationLabel(seconds)
    2 -> androidx.compose.ui.res.pluralStringResource(R.plurals.times, count, count)
    else -> speedText(meters, seconds)
}

// Statistics: Analog Spring Gauge (ScreenBench #61) on top, Scrubbing Sparkline
// (#59) below, figures change with Live Metric Delta (#60). Every motion is
// calm: the needle sits on a critically damped spring (ScreenBench lets it
// overshoot and wobble; Strive does not), the line draws once from left to
// right, and the scrub guide glides to the nearest day.
@Composable internal fun Statistics(state: PreviewState, set: Change) {
    val end = state.historyVehicle.today
    val days = state.statsDays
    val first = end.minusDays(days - 1L)
    val metric = state.metric
    val durations = listOf(7, 30, 90)
    val labels = listOf(s(R.string.distance_label), s(R.string.elapsed), s(R.string.count), s(R.string.average))
    val all = remember(end, days, state.historyVehicle, state.historyIndex) { state.series(end, days * 2) }
    val current = all.takeLast(days)
    val old = all.take(days)
    val bucket = when (days) { 7 -> 1; 30 -> 3; else -> 9 }
    val bars = current.chunked(bucket).map { it.total() }
    val prior = old.chunked(bucket).map { it.total() }
    var point by rememberSaveable(days, state.historyIndex) { mutableIntStateOf(-1) }
    Heading(s(R.string.statistics), vehicleName(state.historyIndex))
    Options(durations.map { androidx.compose.ui.res.pluralStringResource(R.plurals.range_days, it, it) }, durations.indexOf(days)) {
        set(state.copy(statsDays = durations[it]))
    }

    if (all.none { it.count > 0 }) {
        Panel {
            Text("Belum ada perjalanan", style = Section, color = ink)
            Text("Pilih rentang waktu lain atau selesaikan perjalanan untuk melihat jarak, durasi, dan kecepatan rata-rata.",
                style = Body, color = subdued)
        }
        Action(s(R.string.history), R.drawable.ic_clock_counter_clockwise, false) { set(state.copy(page = Page.HISTORY)) }
        return
    }

    // ---- Analog Spring Gauge ----
    val now = current.total().value(metric)
    val before = old.total().value(metric)
    val scale = niceCeiling(maxOf(now, before, 1.0) * 1.2)
    val scaleText = run {
        when (metric) {
            0 -> measuredDistance(scale.toLong())
            1 -> durationLabel(scale.toInt())
            2 -> androidx.compose.ui.res.pluralStringResource(R.plurals.times, scale.toInt(), scale.toInt())
            else -> NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID")).format(scale) + " " + s(R.string.speed_unit)
        }
    }
    Panel {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SpringGauge((now / scale).toFloat(), (before / scale).toFloat(), state.compare,
                current.total().label(metric) + ", " + s(R.string.gauge_caption, scaleText))
        }
        Column(Modifier.fillMaxWidth().offset(y = (-18).dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            RollText(current.total().label(metric), Title, ink)
            RollText(labels[metric] + " · " + s(R.string.gauge_caption, scaleText), Small, subdued)
            val delta = when {
                before == 0.0 && now == 0.0 -> s(R.string.delta_same)
                before == 0.0 -> s(R.string.delta_new)
                else -> {
                    val pct = ((now - before) / before * 100).let { kotlin.math.round(it).toInt() }
                    when {
                        pct > 0 -> s(R.string.delta_up, pct.toString())
                        pct < 0 -> s(R.string.delta_down, (-pct).toString())
                        else -> s(R.string.delta_same)
                    }
                }
            }
            Box(Modifier.padding(top = 4.dp).border(1.dp, line, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 5.dp)) {
                RollText(delta, Small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), ink)
            }
        }
    }

    // ---- Scrubbing Sparkline ----
    Panel {
        val from = if (point < 0) first else first.plusDays(point.toLong() * bucket)
        val until = if (point < 0) end else from.plusDays(bucket - 1L)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s(R.string.trend), Modifier.weight(1f), style = Section, color = ink)
            RoundAction(R.drawable.ic_caret_left, s(R.string.previous_range), glass = false, tint = .05f) {
                point = if (point <= 0) bars.lastIndex else point - 1
            }
            Spacer(Modifier.width(6.dp))
            RoundAction(R.drawable.ic_caret_right, s(R.string.next_range), glass = false, tint = .05f) {
                point = if (point == bars.lastIndex) -1 else point + 1
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RollText((bars.getOrNull(point) ?: current.total()).label(metric), Metric, ink)
            RollText(if (from == until) from.pretty() else s(R.string.date_range, from.pretty(), until.pretty()), Small, subdued,
                Modifier.padding(bottom = 4.dp).clickable(onClickLabel = s(R.string.show_all)) { point = -1 })
        }
        Sparkline(bars.map { it.value(metric).toFloat() }, prior.map { it.value(metric).toFloat() }, state.compare,
            point, listOf(days, metric, state.historyIndex)) { point = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(first.pretty(), color = subdued, style = Small, modifier = Modifier.weight(1f))
            Text(end.pretty(), color = subdued, style = Small, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
        Text(s(R.string.scrub_hint), color = subdued, style = Small)
        Reveal(state.compare) { PairLine(s(R.string.before_period), (prior.getOrNull(point) ?: old.total()).label(metric)) }
    }
    StudioList {
        labels.forEachIndexed { i, name ->
            RowItem(listOf(R.drawable.ic_path, R.drawable.ic_clock_counter_clockwise, R.drawable.ic_calendar_blank,
                R.drawable.ic_speedometer_fill)[i], name, value = current.total().label(i), active = i == metric) {
                set(state.copy(metric = i))
            }
        }
        Rule()
        RowItem(R.drawable.ic_arrows_clockwise, s(R.string.compare), active = state.compare) {
            set(state.copy(compare = !state.compare))
        }
    }
    Action(s(R.string.history), R.drawable.ic_clock_counter_clockwise, false) { set(state.copy(page = Page.HISTORY)) }
}

private fun niceCeiling(x: Double): Double {
    val exp = kotlin.math.floor(kotlin.math.log10(x))
    val unit = Math.pow(10.0, exp)
    val f = x / unit
    val nice = when { f <= 1 -> 1.0; f <= 2 -> 2.0; f <= 2.5 -> 2.5; f <= 5 -> 5.0; else -> 10.0 }
    return nice * unit
}

// 224° dial like ScreenBench's gauge (-112°..+112° from straight up). Ink arc
// and needle only, ticks every 10%, a hollow marker for the previous period.
@Composable private fun SpringGauge(fraction: Float, prior: Float, showPrior: Boolean, description: String) {
    val needle = remember { Animatable(0f) }
    val calm = motion(Motion.Lens) > 0
    LaunchedEffect(fraction, calm) {
        val target = fraction.coerceIn(0f, 1f)
        if (calm) needle.animateTo(target, androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 120f))
        else needle.snapTo(target)
    }
    val markerAlpha by androidx.compose.animation.core.animateFloatAsState(if (showPrior) 1f else 0f, fade(motion(Motion.Screen)), label = "prior")
    val track = Color(palette.segment)
    val arc = ink
    val muted = subdued
    val hub = paper
    androidx.compose.foundation.Canvas(Modifier.size(232.dp, 150.dp).semantics { contentDescription = description }) {
        val stroke = 12.dp.toPx()
        val r = size.width / 2f - stroke
        val c = androidx.compose.ui.geometry.Offset(size.width / 2f, r + stroke)
        val box = androidx.compose.ui.geometry.Size(r * 2, r * 2)
        val topLeft = androidx.compose.ui.geometry.Offset(c.x - r, c.y - r)
        val cap = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawArc(track, 158f, 224f, false, topLeft, box, style = cap)
        drawArc(arc, 158f, 224f * needle.value, false, topLeft, box, style = cap)
        for (t in 0..10) {
            val a = Math.toRadians(158.0 + 22.4 * t)
            val outer = r - stroke * 1.1f
            val inner = outer - if (t % 5 == 0) 10.dp.toPx() else 5.dp.toPx()
            drawLine(muted.copy(alpha = .55f), c + polar(a, inner), c + polar(a, outer), 1.5.dp.toPx())
        }
        if (markerAlpha > 0f) {
            val a = Math.toRadians(158.0 + 224.0 * prior.coerceIn(0f, 1f))
            drawCircle(hub, 6.dp.toPx(), c + polar(a, r), alpha = markerAlpha)
            drawCircle(muted, 6.dp.toPx(), c + polar(a, r), alpha = markerAlpha,
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        val a = Math.toRadians(158.0 + 224.0 * needle.value)
        drawLine(arc, c - polar(a, 10.dp.toPx()), c + polar(a, r - stroke * 2.4f), 3.dp.toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(arc, 7.dp.toPx(), c)
        drawCircle(hub, 3.dp.toPx(), c)
    }
}

private fun polar(rad: Double, len: Float) =
    androidx.compose.ui.geometry.Offset((kotlin.math.cos(rad) * len).toFloat(), (kotlin.math.sin(rad) * len).toFloat())

// Smooth curve through each day (bucket) with a soft ink area. Drag, tap or
// hover with a cursor to scrub: a guide line and dot glide to the nearest day.
@Composable private fun Sparkline(values: List<Float>, prior: List<Float>, showPrior: Boolean, point: Int, key: Any,
    pick: (Int) -> Unit) {
    val draw = remember(key) { Animatable(0f) }
    val duration = motion(Motion.Ring)
    LaunchedEffect(key, duration) { draw.animateTo(1f, ease(duration)) }
    val guide = remember { Animatable(-1f) }
    val glide = motion(Motion.Press) + 40
    LaunchedEffect(point, values.size, duration) {
        val target = if (point < 0) -1f else point.toFloat()
        if (duration == 0 || guide.value < 0f || target < 0f) guide.snapTo(target) else guide.animateTo(target, ease(glide))
    }
    val priorAlpha by androidx.compose.animation.core.animateFloatAsState(if (showPrior) 1f else 0f, fade(motion(Motion.Screen)), label = "priorLine")
    val peak = (values + if (showPrior) prior else emptyList()).maxOrNull()?.coerceAtLeast(1f) ?: 1f
    val ink = ink
    val muted = subdued
    val paperColor = paper
    val pickNow by rememberUpdatedState(pick)
    val count = values.size
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(132.dp)
        .pointerInput(count) {
            fun nearest(x: Float) = ((x / size.width) * (count - 1)).let { kotlin.math.round(it).toInt() }.coerceIn(0, count - 1)
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull() ?: continue
                    val mouseMove = ch.type == androidx.compose.ui.input.pointer.PointerType.Mouse &&
                        e.type == androidx.compose.ui.input.pointer.PointerEventType.Move
                    if (ch.pressed || mouseMove) {
                        pickNow(nearest(ch.position.x))
                        if (ch.pressed && kotlin.math.abs(ch.position.x - ch.previousPosition.x) > 0f) ch.consume()
                    }
                }
            }
        }) {
        if (count < 2) return@Canvas
        val top = 10.dp.toPx(); val bottom = size.height - 6.dp.toPx()
        fun at(list: List<Float>, i: Int) = androidx.compose.ui.geometry.Offset(
            size.width * i / (count - 1), bottom - (bottom - top) * (list[i] / peak).coerceIn(0f, 1f))
        fun curve(list: List<Float>) = androidx.compose.ui.graphics.Path().apply {
            moveTo(at(list, 0).x, at(list, 0).y)
            for (i in 1 until count) {
                val a = at(list, i - 1); val b = at(list, i); val mid = (a.x + b.x) / 2
                cubicTo(mid, a.y, mid, b.y, b.x, b.y)
            }
        }
        for (g in 0..2) {
            val y = top + (bottom - top) * g / 2f
            drawLine(muted.copy(alpha = .14f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 1.dp.toPx())
        }
        clipRect(right = size.width * draw.value) {
            if (priorAlpha > 0f && prior.size == count) drawPath(curve(prior), muted, alpha = .7f * priorAlpha,
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
            val line = curve(values)
            val area = androidx.compose.ui.graphics.Path().apply {
                addPath(line); lineTo(size.width, bottom); lineTo(0f, bottom); close()
            }
            drawPath(area, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(ink.copy(alpha = .16f), ink.copy(alpha = 0f)), top, bottom))
            drawPath(line, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        val g = guide.value
        if (g >= 0f) {
            val i0 = kotlin.math.floor(g).toInt().coerceIn(0, count - 1); val i1 = (i0 + 1).coerceAtMost(count - 1)
            val f = g - i0
            val p0 = at(values, i0); val p1 = at(values, i1)
            val x = p0.x + (p1.x - p0.x) * f; val y = p0.y + (p1.y - p0.y) * f
            drawLine(ink.copy(alpha = .35f), androidx.compose.ui.geometry.Offset(x, top - 6.dp.toPx()), androidx.compose.ui.geometry.Offset(x, bottom), 1.dp.toPx())
            drawCircle(ink.copy(alpha = .12f), 11.dp.toPx(), androidx.compose.ui.geometry.Offset(x, y))
            drawCircle(paperColor, 6.dp.toPx(), androidx.compose.ui.geometry.Offset(x, y))
            drawCircle(ink, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(x, y))
        }
    }
}
