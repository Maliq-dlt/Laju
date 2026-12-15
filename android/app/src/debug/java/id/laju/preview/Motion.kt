package id.laju.preview

import id.laju.R

import android.animation.ValueAnimator
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics

// Motion tokens taken from ScreenBench Studio (screenbench.dev/studio/#motion)
// and made calm for Strive: same curves and spring frequency, but never an
// overshoot, flash or loop. Motions used:
// #09 Liquid Tab Pill and #79 Magnetic Glass Dock  -> navigation lens
// #41 Lens Segment                                  -> filters and choices
// #08 Odometer Counter                              -> odometer digits on vehicle change
// #26 Text Reveal                                   -> vehicle name on vehicle change
// #34 Hold to Confirm                               -> service confirmation
// #77 Liquid Progress Ring                          -> service reminder ring
// #22 Copy Button                                   -> tonal press feedback
// #19 Magnetic Button                               -> buttons lean toward a hovering cursor
// #04 Magnetic Dock + #79 Magnetic Glass Dock       -> navigation dock magnifies under cursor/finger
// #60 Live Metric Delta                             -> changing figures lift out, new ones rise in
// #61 Analog Spring Gauge + #59 Scrubbing Sparkline -> statistics
// #37 Optics Toggle                                 -> switches (thumb glides, track fades)
internal object Motion {
    const val Charge = 920
    const val Open = 880
    const val Screen = 220   // page and sheet content crossfade
    const val Tab = 140      // tab crossfade
    const val Travel = 360   // shared-axis position, independent of opacity
    const val Lens = 320     // segment and dot travel
    const val Stretch = 140  // Liquid Tab Pill: lens stretches for 140ms, then settles
    const val Vehicle = 200  // vehicle photo crossfade
    const val Reveal = 220   // Text Reveal: name rises 8dp and fades in
    const val Digit = 230    // Odometer Counter: each digit rolls
    const val DigitStep = 12 // Odometer Counter: stagger between digits
    const val Press = 100    // tonal press + .975 scale, hover tone in
    const val Release = 220  // tone fades back out after hover or press
    const val Sheet = 310    // sheet rise (@keyframes rise)
    const val SheetOut = 200 // sheet exit (dialog range 150–200)
    const val ScrimOut = 120 // backdrop leaves a little ahead of the sheet
    const val Scrim = 200    // backdrop fade
    const val Ring = 600     // one-off progress ring fill
    const val Hold = 900     // hold to confirm
    const val Collapse = 260 // Hold to Confirm: pill collapses to a check badge
    const val Dialog = 180   // confirmation dialog fade
    const val Toast = 2600   // toast pill stays, then fades
}

// ScreenBench --ease: cubic-bezier(.16,1,.3,1). Decelerates, never overshoots.
// ScreenBench --spring (cubic-bezier(.34,1.56,.64,1)) overshoots 10% and is not used.
internal val Ease = CubicBezierEasing(.16f, 1f, .3f, 1f)

// ScreenBench springs run at w = 15 rad/s (stiffness w^2 = 225) with damping .56,
// which bounces. Strive keeps the frequency and raises damping to 1 (critical).
internal const val LensStiffness = 225f
internal fun <T> lensSpring(): AnimationSpec<T> = spring(dampingRatio = 1f, stiffness = LensStiffness)
internal fun <T> ease(ms: Int, delay: Int = 0): FiniteAnimationSpec<T> =
    if (ms <= 0) snap() else tween(ms, delay, Ease)

// Opacity uses CSS "ease" (cubic-bezier(.25,.1,.25,1)) as ScreenBench does for
// opacity (Text Reveal: "opacity .35s ease"). It starts gently, so a fade never
// pops in its first frame the way the movement curve would.
private val TravelCurve = CubicBezierEasing(.30f, .08f, .28f, 1f)
internal fun <T> travel(ms: Int): FiniteAnimationSpec<T> =
    if (ms <= 0) snap() else tween(ms, easing = TravelCurve)

internal val FadeEase = CubicBezierEasing(.25f, .1f, .25f, 1f)
internal fun <T> fade(ms: Int, delay: Int = 0): FiniteAnimationSpec<T> =
    if (ms <= 0) snap() else tween(ms, delay, FadeEase)
@Composable internal fun <T> lens(): AnimationSpec<T> = ease(motion(Motion.Lens))

internal val LocalReduce = staticCompositionLocalOf { false }
@Composable internal fun motion(ms: Int) =
    if (LocalReduce.current || !ValueAnimator.areAnimatorsEnabled()) 0 else ms

// Tonal press with a tiny .975 scale, the only physical response in the app.
@Composable internal fun Modifier.tonalClick(bg: Color, fg: Color, enabled: Boolean, click: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val over by source.collectIsHoveredAsState()
    val duration = motion(Motion.Press)
    val mix = when { !enabled -> 0f; down -> .10f; over -> .05f; else -> 0f }
    val tone by animateColorAsState(lerp(bg, fg, mix), fade(if (mix > 0f) duration else motion(Motion.Release)), label = "press")
    val scale by animateFloatAsState(if (down && enabled && duration > 0) .975f else 1f, ease(duration), label = "scale")
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .background(tone).hoverable(source, enabled).clickable(source, null, enabled, role = Role.Button, onClick = click)
}

// Page transition for every screen inside the sheet. Fade-through with a small
// shared-axis drift: going deeper the new page drifts in from the right (about
// 5% of the width), going back it comes from the left. The sheet height follows with the
// same curve. The outgoing page keeps its own frozen data; live data such as GPS
// updates on the same page never animate (0 ms).
@Composable internal fun PageFade(current: PreviewState, change: Change, modifier: Modifier,
    content: @Composable BoxScope.(PreviewState, Change) -> Unit) {
    val screen = motion(Motion.Screen)
    val distanceTime = motion(Motion.Travel)
    AnimatedContent(current, modifier, contentKey = { it.page to it.confirmed }, transitionSpec = {
        if (screen == 0) (EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(false) { _, _ -> snap() })
        else {
            val back = targetState.page != initialState.page && targetState.page == initialState.returnPage
            val dir = if (back) -1 else 1
            // Fade old text early so the two pages do not remain superimposed.
            (fadeIn(fade(screen)) + slideInHorizontally(travel(distanceTime)) { dir * it / 20 })
                .togetherWith(fadeOut(fade(screen * 2 / 3)) + slideOutHorizontally(travel(distanceTime)) { -dir * it / 32 })
                .using(SizeTransform(clip = false) { _, _ -> travel(distanceTime) })
        }
    }, label = "page") { shown ->
        val active = (shown.page to shown.confirmed) == (current.page to current.confirmed)
        Box(if (active) Modifier else Modifier.clearAndSetSemantics { }) {
            content(shown, if (active) change else { _ -> })
        }
    }
}
