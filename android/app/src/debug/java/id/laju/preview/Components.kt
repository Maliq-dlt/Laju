package id.laju.preview

import id.laju.R

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.laju.core.domain.DistanceUnit
import id.laju.core.domain.OdometerMath
import id.laju.core.domain.ServiceCountdown
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

// ---------- Typography: Manrope for headings, Inter for text (preview.css) ----------
@OptIn(ExperimentalTextApi::class)
private fun family(id: Int, vararg weights: Int) = FontFamily(weights.map { weight ->
    Font(id, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
})
private val inter = family(R.font.inter, 400, 500, 550, 600)
internal val manrope = family(R.font.manrope, 600, 650, 700, 800)
private fun style(px: Int, line: Int, weight: Int, heading: Boolean = false, track: Float? = null) = TextStyle(
    fontFamily = if (heading) manrope else inter, fontSize = px.sp, lineHeight = line.sp,
    letterSpacing = ((track ?: if (heading) -0.055f else -0.02f) * px).sp,
    fontWeight = FontWeight(weight), fontFeatureSettings = if (heading) null else "tnum",
)
internal val Display = style(34, 39, 650, true)       // h1
internal val Title = style(26, 30, 650, true)         // h2 in sheets
internal val Section = style(20, 26, 650, true, -0.035f)
internal val Hero = style(32, 38, 600, track = -0.04f) // .sheet b
internal val Speed = style(56, 58, 600, track = -0.055f)
internal val Metric = style(23, 29, 600, track = -0.05f)
internal val Body = style(16, 24, 400)
internal val Strong = style(16, 24, 550)
internal val Label = style(14, 20, 500)
internal val Small = style(13, 19, 400, track = -0.01f)
internal val ActionStyle = style(16, 22, 550)
internal val BrandStyle = TextStyle(fontFamily = manrope, fontWeight = FontWeight(800), fontSize = 23.sp,
    lineHeight = 23.sp, letterSpacing = (-0.06f * 23).sp)

// ---------- Colour access ----------
internal val LocalPalette = staticCompositionLocalOf { StudioDay }
internal val palette: StudioPalette @Composable get() = LocalPalette.current
internal val ink: Color @Composable get() = Color(palette.onSurface)
internal val subdued: Color @Composable get() = Color(palette.onSurfaceMuted)
internal val accent: Color @Composable get() = Color(palette.primary)
internal val paper: Color @Composable get() = Color(palette.surface)
internal val base: Color @Composable get() = Color(palette.background)
internal val line: Color @Composable get() = Color(palette.outlineSubtle)
internal val wideText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.22f

// ---------- Formatting ----------
internal fun digits(n: Long) = NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID")).format(n)
internal fun distanceNumber(m: Long) = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID")).apply {
    maximumFractionDigits = 3
}.format(m / 1000.0)
@Composable internal fun km(m: Long) = s(R.string.km, distanceNumber(m))
@Composable internal fun countdown(left: Long?): String = when (val d = OdometerMath.serviceCountdown(left)) {
    ServiceCountdown.Due -> s(R.string.due)
    ServiceCountdown.NotScheduled -> s(R.string.unscheduled)
    is ServiceCountdown.Left -> s(if (d.unit == DistanceUnit.M) R.string.left_m else R.string.left_km, digits(d.amount))
    is ServiceCountdown.Overdue -> s(if (d.unit == DistanceUnit.M) R.string.over_m else R.string.over_km, digits(d.amount))
}
@Composable internal fun durationLabel(seconds: Int): String {
    if (seconds < 60) return s(R.string.seconds_value, seconds.toString())
    if (seconds >= 3600) return elapsedClock(seconds)
    val minutes = androidx.compose.ui.res.pluralStringResource(R.plurals.minutes_value, seconds / 60, seconds / 60)
    return if (seconds % 60 == 0) minutes else minutes + " " + s(R.string.seconds_value, (seconds % 60).toString())
}

// ---------- Glass recipe (.glass in preview.css) ----------
internal fun Modifier.glass(fill: Color, edge: Color, shape: androidx.compose.ui.graphics.Shape, shadowColor: Color,
    elevation: Dp = 10.dp) = this
    .shadow(elevation, shape, ambientColor = shadowColor, spotColor = shadowColor)
    .background(fill, shape)
    .border(1.dp, edge, shape)

@Composable internal fun Glyph(id: Int, tint: Color = ink, size: Int = 22, description: String? = null) {
    Icon(painterResource(id), description, Modifier.size(size.dp), tint)
}

// Round 48dp control. glass = true gives the header bell treatment.
@Composable internal fun RoundAction(icon: Int, label: String, glass: Boolean = true, tint: Float = 0f, click: () -> Unit) {
    val shape = CircleShape
    val mod = if (glass) Modifier.glass(Color(palette.glass), Color(palette.glassEdge), shape, Color(palette.shadow), 6.dp)
        else Modifier
    Box(Modifier.magnetic().size(48.dp).then(mod).clip(shape)
        .tonalClick(if (glass) Color.Transparent else ink.copy(alpha = tint), ink, true, click),
        contentAlignment = Alignment.Center) { FadeGlyph(icon, ink, 21, label) }
}

// ---------- Headings. In a sheet the title sits next to the close button (.top) ----------
internal val LocalSheetClose = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable internal fun Heading(text: String, sub: String? = null) {
    val close = LocalSheetClose.current
    if (close != null) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text, Modifier.weight(1f).semantics { heading() }, color = ink, style = Title)
                RoundAction(R.drawable.ic_x, s(R.string.close), glass = false, tint = .06f, click = close)
            }
            if (sub != null) Text(sub, color = subdued, style = Body)
        }
    } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text, Modifier.semantics { heading() }, color = ink, style = Display)
        if (sub != null) Text(sub, color = subdued, style = Body)
    }
}

@Composable internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(palette.list)).then(modifier)
        .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

// .primary: graphite gradient pill. Secondary: quiet text button (.text).
@Composable internal fun Action(
    title: String, icon: Int? = null, primary: Boolean = true, enabled: Boolean = true,
    click: () -> Unit,
) {
    val shape = RoundedCornerShape(40.dp)
    val strong = primary && enabled
    val color = when {
        strong -> Color(palette.onPrimary)
        enabled -> ink
        else -> subdued.copy(alpha = .7f)
    }
    val surface = when {
        strong -> Modifier.shadow(5.dp, shape, ambientColor = Color(palette.shadow), spotColor = Color(palette.shadow))
            .background(Brush.verticalGradient(listOf(Color(palette.primaryTop), Color(palette.primaryBottom))), shape)
        primary -> Modifier.background(Color(palette.segment), shape)
        else -> Modifier
    }
    Row(Modifier.then(if (enabled) Modifier.magnetic() else Modifier).fillMaxWidth().heightIn(min = if (primary) 56.dp else 48.dp).then(surface).clip(shape)
        .tonalClick(Color.Transparent, color, enabled, click).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
        if (icon != null) Glyph(icon, color, 19)
        Text(title, Modifier.weight(1f, false), color, style = if (primary) ActionStyle else Label.copy(fontSize = 15.sp),
            textAlign = TextAlign.Center)
    }
}

// Hold to Confirm (ScreenBench #34): a flat fill grows left to right while held.
// Release early and it drains back. When full, the pill collapses into a round
// check badge (eased, no elastic snap) and then confirms. Talkback gets a click.
@Composable internal fun HoldAction(title: String, hint: String, icon: Int, enabled: Boolean = true, confirm: () -> Unit) {
    val duration = motion(Motion.Hold)
    val progress = remember { Animatable(0f) }
    val collapse = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(40.dp)
    val fg = Color(palette.onPrimary)
    val folding = motion(Motion.Collapse)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
      BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val full = maxWidth
        Box(Modifier.width(full - (full - 56.dp) * collapse.value).height(56.dp).testTag("hold")
            .shadow(if (enabled) 5.dp else 0.dp, shape, ambientColor = Color(palette.shadow), spotColor = Color(palette.shadow))
            .background(if (enabled) Brush.verticalGradient(listOf(Color(palette.primaryTop), Color(palette.primaryBottom)))
                else Brush.verticalGradient(listOf(Color(palette.segment), Color(palette.segment))), shape)
            .clip(shape)
            .drawBehind { drawRect(fg.copy(alpha = .16f), size = size.copy(width = size.width * progress.value)) }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (enabled) onClick(title) { confirm(); true } else disabled()
            }
            .pointerInput(enabled, duration) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    if (duration == 0) { if (tryAwaitRelease()) confirm(); return@detectTapGestures }
                    val job = scope.launch {
                        progress.animateTo(1f, tween((duration * (1f - progress.value)).toInt()))
                        collapse.animateTo(1f, ease(folding))
                        // Stay as a check badge while the next screen fades in;
                        // snapping back to a full dark pill would flash.
                        confirm()
                    }
                    tryAwaitRelease()
                    if (job.isActive) {
                        job.cancel()
                        scope.launch { progress.animateTo(0f, ease(150)) }
                    }
                })
            }, contentAlignment = Alignment.Center) {
            if (collapse.value > .5f) Glyph(R.drawable.ic_check, fg, 22)
            else Row(Modifier.graphicsLayer { alpha = 1f - collapse.value * 2f }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Glyph(icon, if (enabled) fg else subdued, 19)
                Text(title, color = if (enabled) fg else subdued, style = ActionStyle, maxLines = 1)
            }
        }
      }
        if (enabled) Text(hint, color = subdued, style = Small, textAlign = TextAlign.Center)
    }
}

@Composable internal fun RowItem(
    icon: Int, title: String, subtitle: String? = null, value: String? = null, active: Boolean = false,
    action: (() -> Unit)? = null,
) {
    val modifier = if (action != null) Modifier.clickable(role = Role.Button, onClick = action) else Modifier
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(12.dp)).then(modifier)
        .semantics(mergeDescendants = true) { if (active) selected = true }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Glyph(icon, ink, 22)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = ink, style = Strong)
            if (subtitle != null) Text(subtitle, color = subdued, style = Small)
            if (value != null && wideText) Text(value, color = ink, style = Strong)
        }
        if (value != null && !wideText) RollText(value, Strong, ink, Modifier.widthIn(max = 132.dp), TextAlign.End)
        if (active || action != null) Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            Swap(active) { on ->
                if (on) Glyph(R.drawable.ic_check_circle_fill, ink, 22) else Glyph(R.drawable.ic_caret_right, subdued, 16)
            }
        }
    }
}

// .line: label left in muted ink, value right in ink.
@Composable internal fun PairLine(key: String, value: String, tone: Color = ink, live: Boolean = false) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}
    if (wideText || value.length > 26) {
        Column(modifier.padding(vertical = 6.dp)) {
            Text(key, color = subdued, style = Label)
            Text(value, color = tone, style = Strong)
        }
    } else Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(key, Modifier.weight(1f), color = subdued, style = Body)
        if (live) Text(value, color = tone, style = Strong.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.widthIn(max = 190.dp), textAlign = TextAlign.End)
        else RollText(value, Strong, tone, Modifier.widthIn(max = 190.dp), TextAlign.End)
    }
}

@Composable internal fun Notice(message: String, icon: Int = R.drawable.ic_info, warning: Boolean = false) {
    val color = if (warning) Color(palette.warning) else ink
    Row(Modifier.fillMaxWidth().background(color.copy(alpha = if (warning) .09f else .05f), RoundedCornerShape(18.dp))
        .semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Glyph(icon, color, 20)
        Text(message, Modifier.weight(1f), color = if (warning) color else ink, style = Label)
    }
}

@Composable internal fun Rule() = HorizontalDivider(color = line)

// .list: translucent white block, 24dp corners.
@Composable internal fun StudioList(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(palette.list))
        .padding(horizontal = 18.dp, vertical = 4.dp), content = content)
}

@Composable internal fun ServiceMeter(v: Vehicle, showLabel: Boolean = false) {
    val fraction = v.serviceProgress ?: return
    val label = s(R.string.meter_position, km(v.estimate - v.panel), km(requireNotNull(v.interval)))
    if (showLabel) Text(label, Modifier.clearAndSetSemantics { }, style = Label, color = subdued)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color(palette.segment)).semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
    }) {
        // Fills once when shown and glides to new values (Liquid Progress Ring, linear form).
        val fill = remember { Animatable(0f) }
        val duration = motion(Motion.Ring)
        LaunchedEffect(fraction, duration) { fill.animateTo(fraction, ease(duration)) }
        Box(Modifier.fillMaxWidth(fill.value.coerceIn(0f, 1f)).fillMaxHeight().background(ink, CircleShape))
    }
}

// Liquid Progress Ring (ScreenBench #77), calm variant: one ink arc that fills once.
@Composable internal fun ServiceRing(v: Vehicle, centre: String, caption: String) {
    val fraction = v.serviceProgress ?: return
    val duration = motion(Motion.Ring)
    val sweep = remember(v.panel, v.interval) { Animatable(if (duration == 0) fraction else 0f) }
    LaunchedEffect(fraction, duration) { sweep.animateTo(fraction, tween(duration, easing = Ease)) }
    val track = Color(palette.segment)
    val arc = ink
    val label = s(R.string.meter_position, km(v.estimate - v.panel), km(requireNotNull(v.interval)))
    Box(Modifier.size(196.dp).semantics(mergeDescendants = true) {
        contentDescription = "$centre. $label"
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
    }.drawBehind {
        val stroke = 12.dp.toPx()
        val inset = stroke / 2
        val arcSize = size.copy(width = size.width - stroke, height = size.height - stroke)
        drawArc(track, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        drawArc(arc, 135f, 270f * sweep.value, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(centre, Modifier.padding(horizontal = 30.dp), color = ink, style = if (centre.length > 12) Section else Metric, textAlign = TextAlign.Center)
            Text(caption, color = subdued, style = Small, textAlign = TextAlign.Center)
        }
    }
}

// Lens Segment (ScreenBench #41) / .filter in preview.css: the white lens moves
// on the same critically damped spring as the navigation lens and stretches a
// little along its path.
@Composable internal fun Options(labels: List<String>, current: Int, enabled: Boolean = true, select: (Int) -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    if (wideText) {
        Column(Modifier.fillMaxWidth().selectableGroup().background(Color(palette.segment), shape).padding(4.dp)) {
            labels.forEachIndexed { i, label -> SegmentChoice(label, i == current, enabled, Modifier.fillMaxWidth(), true) { select(i) } }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup().background(Color(palette.segment), shape).padding(4.dp)) {
        val width = maxWidth / labels.size
        val offset by animateDpAsState(width * current.coerceAtLeast(0), lens(), label = "segment")
        if (current >= 0) Box(Modifier.offset { IntOffset(offset.roundToPx(), 0) }.width(width).height(48.dp)
            .shadow(2.dp, RoundedCornerShape(24.dp), ambientColor = Color(palette.shadow), spotColor = Color(palette.shadow))
            .background(paper, RoundedCornerShape(24.dp)))
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, label -> SegmentChoice(label, i == current, enabled, Modifier.weight(1f), false) { select(i) } }
        }
    }
}

@Composable private fun SegmentChoice(label: String, on: Boolean, enabled: Boolean, modifier: Modifier, fill: Boolean, select: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
        .then(if (fill && on) Modifier.background(paper) else Modifier)
        .selectable(on, enabled = enabled, role = Role.RadioButton, onClick = select).padding(6.dp, 8.dp),
        contentAlignment = Alignment.Center) {
        val tone by androidx.compose.animation.animateColorAsState(if (on) ink else subdued, fade(motion(Motion.Tab)), label = "segmentText")
        Text(label, color = tone, style = if (on) Label.copy(fontWeight = FontWeight.SemiBold) else Label,
            textAlign = TextAlign.Center)
    }
}
