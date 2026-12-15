package id.laju.preview

import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.saveable.Saver
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.laju.R

internal val LocalOpening = compositionLocalOf { false }
internal val OpeningCurve = CubicBezierEasing(.26f, .05f, .39f, 1f)

// The aperture leads the content. The last part of the zoom coasts to rest.
private val DashboardCurve = CubicBezierEasing(.31f, 0f, .51f, 1f)
internal fun dashboardProgress(time: Float) = DashboardCurve.transform(time)
internal fun dashboardScale(time: Float) = .34f + .66f * dashboardProgress(time)

internal fun coverRadius(width: Float, height: Float, x: Float, y: Float) =
    kotlin.math.hypot(maxOf(x, width - x), maxOf(y, height - y)) + 2f

// A visual entry gesture only. Never gate a running recorder or an interrupted journey.
@Composable internal fun StartScreen(window: Window, skip: Boolean, content: @Composable () -> Unit) {
    var entered by rememberSaveable { mutableStateOf(skip) }
    var charging by rememberSaveable { mutableStateOf(false) }
    val duration = motion(Motion.Charge)
    val revealDuration = motion(Motion.Open)
    val progress = rememberSaveable(
        saver = Saver<Animatable<Float, AnimationVector1D>, Float>(save = { it.value }, restore = { Animatable(it) })
    ) { Animatable(0f) }
    val reveal = rememberSaveable { mutableFloatStateOf(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var dial by remember { mutableStateOf(Offset.Zero) }
    val lightBackground by remember { derivedStateOf { reveal.floatValue > .65f } }
    val view = LocalView.current
    val darkIcons = (skip || entered || lightBackground) && palette == StudioDay
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }
    LaunchedEffect(charging, duration, skip) {
        if (skip || (charging && duration == 0)) {
            entered = true
        } else if (charging && !entered) {
            val remaining = (duration * (1f - progress.value)).toInt()
            progress.animateTo(1f, tween(remaining, easing = LinearEasing))
            // Show the completed ring for a frame, then start the reveal immediately.
            // A slow first draw must not skip the entire reveal on a cold GPU.
            var elapsed = reveal.floatValue
            var previous = withFrameNanos { it }
            while (elapsed < 1f) {
                val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
                if (scale == 0f) break
                val current = withFrameNanos { it }
                val deltaMs = (current - previous).coerceIn(0L, 40_000_000L) / 1_000_000f
                previous = current
                elapsed = (elapsed + deltaMs / (revealDuration * scale)).coerceAtMost(1f)
                reveal.floatValue = elapsed
            }
            entered = true
        }
    }
    val covering = !skip && !entered
    Box(Modifier.fillMaxSize().background(Color.Black).onGloballyPositioned { origin = it.positionInRoot() }) {
        // Keep the destination laid out at its final size throughout the reveal.
        // Fill the aperture even while the scaled page is narrower than its diameter.
        val backdrop = Brush.verticalGradient(0f to Color(palette.heroTop), .62f to Color(palette.heroBottom))
        val destination = if (covering) Modifier.clearAndSetSemantics { }.graphicsLayer {
            val t = reveal.floatValue
            val remaining = 1f - dashboardProgress(t)
            val center = dial - origin
            scaleX = dashboardScale(t)
            scaleY = scaleX
            // Place the vehicle near the dial, then settle to the native layout.
            translationX = (center.x - size.width * .5f) * remaining
            translationY = (center.y - size.height * .45f) * remaining
        } else Modifier
        Box(Modifier.fillMaxSize().background(backdrop).then(destination)) {
            CompositionLocalProvider(LocalOpening provides covering) { content() }
        }
        if (covering) {
            val name = stringResource(R.string.enter_strive)
            // Replace pixels only within the black layer. The white disk becomes
            // transparent early, before the circle approaches the screen edges.
            Box(Modifier.matchParentSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawBehind {
                    drawRect(Color.Black)
                    val t = reveal.floatValue
                    if (t > 0f) {
                        val center = dial - origin
                        val end = coverRadius(size.width, size.height, center.x, center.y)
                        val start = 63.dp.toPx()
                        val radius = start + (end - start) * OpeningCurve.transform(t)
                        val white = 1f - OpeningCurve.transform((t / .18f).coerceIn(0f, 1f))
                        drawCircle(Color.White.copy(alpha = white), radius, center, blendMode = BlendMode.Src)
                        // A single soft rim follows the expanding edge and dissolves.
                        val edge = (1f - t) * (1f - white)
                        drawCircle(Color.White.copy(alpha = .19f * edge), radius - 2.dp.toPx(),
                            center, style = Stroke(4.dp.toPx()))
                    }
                }
                .pointerInput(Unit) {
                    // Shield underlying controls even on a second tap during the reveal.
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                })
            Column(Modifier.fillMaxSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = 1f - OpeningCurve.transform((reveal.floatValue / .18f).coerceIn(0f, 1f))
            }.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(R.drawable.strive_logo), null, Modifier.size(54.dp, 36.dp), Color.White)
                    Text(stringResource(R.string.app_name), color = Color.White, maxLines = 1,
                        style = if (wideText) BrandStyle.copy(lineHeight = 30.sp)
                            else BrandStyle.copy(fontSize = 42.sp, lineHeight = 52.sp, letterSpacing = (-2.1).sp))
                }
                Spacer(Modifier.height(72.dp))
                val color = Color.White
                val inverse = Color.Black
                val percent by remember { derivedStateOf { (progress.value * 100).toInt() } }
                Box(Modifier.size(190.dp).clip(CircleShape)
                    .onGloballyPositioned {
                        dial = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
                    }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                        enabled = !charging, role = Role.Button, onClickLabel = name) {
                        if (duration == 0) entered = true else charging = true
                    }
                    .semantics {
                        contentDescription = name
                        if (charging) progressBarRangeInfo = ProgressBarRangeInfo(percent / 100f, 0f..1f)
                    }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = 5.dp.toPx()
                        val r = size.minDimension / 2 - 17.dp.toPx()
                        repeat(60) { step ->
                            rotate(6f * step) {
                                val len = if (step % 5 == 0) 7.dp.toPx() else 3.dp.toPx()
                                drawLine(color.copy(alpha = if (step % 5 == 0) .46f else .20f),
                                    Offset(center.x, 2.dp.toPx()), Offset(center.x, 2.dp.toPx()+len), 1.4.dp.toPx(), StrokeCap.Round)
                            }
                        }
                        drawCircle(color.copy(alpha = .10f), r, style = Stroke(w))
                        if (progress.value > 0f) drawArc(color, -90f, 360f * progress.value, false,
                            Offset(center.x-r,center.y-r), androidx.compose.ui.geometry.Size(r*2,r*2),
                            style = Stroke(w,cap = StrokeCap.Round))
                    }
                    Box(Modifier.size(126.dp).background(color, CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (charging) Text("$percent%", maxLines = 1, color = inverse, style = if (wideText) Strong else Hero,
                            modifier = Modifier.clearAndSetSemantics { })
                        else Icon(painterResource(R.drawable.ic_play_fill), null,
                            Modifier.size(48.dp).offset(x = (-2).dp), tint = inverse)
                    }
                }
            }
        }
    }
}
