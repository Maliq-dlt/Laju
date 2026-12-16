package id.laju.preview

import id.laju.R

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Real photographs (Wikimedia Commons, CC BY-SA 4.0). Only the background was
// removed, so the whole body, wheels and mirrors stay visible (ContentScale.Fit).
@Composable internal fun vehiclePhoto(index: Int) = if (!isMotor(index)) R.drawable.innova else R.drawable.nmax

@Composable internal fun VehicleArt(index: Int, modifier: Modifier) {
    Image(painterResource(vehiclePhoto(index)), null, modifier.aspectRatio(1.92f), contentScale = ContentScale.Fit)
}

// A quiet studio floor: a soft light pool and a contact shadow under the tyres.
private fun Modifier.studioFloor(light: Color, shadow: Color) = drawBehind {
    drawOval(Brush.radialGradient(listOf(light, Color.Transparent), Offset(size.width / 2, size.height * .55f),
        size.width * .55f), topLeft = Offset(-size.width * .05f, size.height * .05f),
        size = Size(size.width * 1.1f, size.height * .95f))
    val w = size.width * .74f
    drawOval(Brush.radialGradient(listOf(shadow, Color.Transparent), Offset(size.width / 2, size.height * .9f), w / 2),
        topLeft = Offset((size.width - w) / 2, size.height * .84f), size = Size(w, size.height * .12f))
}

@Composable private fun StudioFloor(height: Dp, content: @Composable () -> Unit) {
    val light = Color.White.copy(alpha = if (palette.dark) .06f else .55f)
    val shadow = Color.Black.copy(alpha = if (palette.dark) .45f else .16f)
    Box(Modifier.fillMaxWidth().height(height).studioFloor(light, shadow), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable private fun StudioPhoto(index: Int) {
    Image(painterResource(vehiclePhoto(index)), null,
        Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 6.dp), contentScale = ContentScale.Fit)
}

@Composable internal fun Studio(index: Int, height: Dp) {
    StudioFloor(height) { StudioPhoto(index) }
}

// Home hero from design test.zip: name, estimate, photo, arrows with dots.
@Composable internal fun VehicleHeader(state: PreviewState, set: Change) {
    val i = state.index
    val locked = state.locked
    var direction by remember { mutableIntStateOf(1) }
    fun select(step: Int) {
        direction = step
        set(state.pick(state.neighbour(step)))
    }
    val heightPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val compact = with(androidx.compose.ui.platform.LocalDensity.current) { heightPx.toDp() <= 840.dp }
    val photo = remember { SwipeMotion(i) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 18.dp).semantics(mergeDescendants = true) {},
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Share the photo's drag and settle clock, including partial and cancelled swipes.
            Box(Modifier.fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
                for (n in listOf(photo.from, photo.to).distinct()) {
                    if (n !in state.garage.indices) continue
                    key(n) {
                        Text(vehicleName(n), Modifier.fillMaxWidth().graphicsLayer {
                            val d = titleOffset(if (photo.from == n) -photo.fraction else 1f - photo.fraction)
                            translationY = photo.direction * d * size.height
                            alpha = 1f - .65f * kotlin.math.abs(d)
                        }.then(if (n == i) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics { }),
                            style = Display, textAlign = TextAlign.Center, color = ink)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(if (locked) R.drawable.ic_lock_key else R.drawable.ic_gauge, ink, 18)
                OdometerText(km(state.v.estimate), Label, ink)
                val fromZero = LocalAccount.current?.deviceOnly == true && state.v.official == 0L
                Text(" · " + if (fromZero) "Jarak tercatat" else s(R.string.estimate), style = Label, color = ink)
            }
        }
        val photo = remember { SwipeMotion(i) }
        val canChange = !locked && LocalAccount.current?.starting != true
        StudioFloor(if (compact) 176.dp else 232.dp) {
            SwipePages(i, state.garage.size, canChange, photo, Modifier.fillMaxSize(),
                loop = true, step = direction, select = { set(state.pick(it)) }) { index, _ ->
                StudioPhoto(index)
            }
        }
        if (!locked && state.garage.size > 1) Row(Modifier.width(184.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Arrow(R.drawable.ic_caret_left, s(R.string.previous)) { select(-1) }
            Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.garage.size > 4) Text("${i + 1} / ${state.garage.size}", style = Label, color = subdued)
                else state.garage.indices.forEach { n ->
                    val stretch = animateFloatAsState(if (n == i) 1f else 0f, lens(), label = "dot")
                    val tone by animateColorAsState(if (n == i) ink else ink.copy(alpha = .29f), fade(motion(Motion.Lens)), label = "dotTone")
                    Canvas(Modifier.size(18.dp, 7.dp)) {
                        val width = size.height + (size.width - size.height) * stretch.value
                        drawRoundRect(tone, Offset((size.width - width) / 2, 0f), Size(width, size.height),
                            androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                    }
                }
            }
            Arrow(R.drawable.ic_caret_right, s(R.string.next)) { select(1) }
        }
    }
}

@Composable private fun Arrow(icon: Int, name: String, click: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center) { Glyph(icon, ink, 18, name) }
}

// Odometer Counter (ScreenBench #08), calm: each digit rolls on its own wheel
// with a 40ms stagger and the ScreenBench ease (no spring overshoot). Wheels are
// matched from the right, so 18.752 -> 1.000 rolls the last four digits.
@Composable internal fun OdometerText(text: String, style: TextStyle, color: Color) {
    val duration = motion(Motion.Digit)
    val digits = text.count { it.isDigit() }
    Row(Modifier.clearAndSetSemantics { contentDescription = text }) {
        var seen = 0
        text.forEachIndexed { at, ch ->
            // One call site with movable keys: a digit keeps its wheel even when
            // separators shift (18.752 -> 1.000).
            val fromRight = if (ch.isDigit()) digits - 1 - seen++ else -1
            key(if (ch.isDigit()) "d$fromRight" else "s$at$ch") {
                if (fromRight < 0) Text(ch.toString(), style = style, color = color)
                else {
                    val target = (ch - '0').toFloat()
                    val roll by animateFloatAsState(target, ease(duration, fromRight * Motion.DigitStep), label = "digit")
                    DigitWheel(if (duration == 0) target else roll, style, color)
                }
            }
        }
    }
}

@Composable private fun DigitWheel(position: Float, style: TextStyle, color: Color) {
    val lower = kotlin.math.floor(position).toInt().coerceIn(0, 9)
    val fraction = position - lower
    Box(Modifier.clipToBounds()) {
        Text("0", style = style, color = Color.Transparent) // reserves one digit cell
        Text(lower.toString(), Modifier.graphicsLayer { translationY = -fraction * size.height }, style = style, color = color)
        if (fraction > 0f) Text((lower + 1).coerceAtMost(9).toString(),
            Modifier.graphicsLayer { translationY = (1f - fraction) * size.height }, style = style, color = color)
    }
}
