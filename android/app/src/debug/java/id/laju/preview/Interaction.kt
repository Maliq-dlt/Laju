package id.laju.preview

import id.laju.R

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Calm indication. Replaces Material's ripple everywhere (clickable, selectable,
// toggleable): a flat ink tone that fades in on hover (cursor), focus (keyboard)
// and press, and fades out slower. No ripple wave, no flash.
// ---------------------------------------------------------------------------
internal class CalmIndication(private val tone: Color, private val reduce: Boolean) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = CalmNode(interactionSource, tone, reduce)
    override fun equals(other: Any?) = other is CalmIndication && other.tone == tone && other.reduce == reduce
    override fun hashCode() = tone.hashCode() * 31 + reduce.hashCode()
}

private class CalmNode(val source: InteractionSource, val tone: Color, val reduce: Boolean) :
    Modifier.Node(), DrawModifierNode {
    private val level = Animatable(0f)
    override fun onAttach() {
        coroutineScope.launch {
            var hovered = false; var focused = false; var pressed = 0
            source.interactions.collect { event ->
                when (event) {
                    is HoverInteraction.Enter -> hovered = true
                    is HoverInteraction.Exit -> hovered = false
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is PressInteraction.Press -> pressed++
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed = (pressed - 1).coerceAtLeast(0)
                }
                val target = when { pressed > 0 -> .10f; focused -> .08f; hovered -> .05f; else -> 0f }
                launch {
                    level.animateTo(target, if (reduce) snap() else fade(if (target > level.value) Motion.Press else Motion.Release))
                    invalidateDraw()
                }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        val a = level.value
        if (a > 0f) drawRect(tone.copy(alpha = a))
    }
}

// ---------------------------------------------------------------------------
// Magnetic Button (ScreenBench #19), calm: while a mouse cursor hovers, the
// control leans a little toward it (ScreenBench pulls 0.42, Strive 0.06 and at
// most 3dp) on the critically damped lens spring, then settles back. Touch
// input is ignored so scrolling never shifts buttons.
// ---------------------------------------------------------------------------
@Composable internal fun Modifier.magnetic(max: Dp = 3.dp): Modifier {
    val off = motion(Motion.Lens) == 0
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val limit = with(androidx.compose.ui.platform.LocalDensity.current) { max.toPx() }
    if (off) return this
    return this
        .pointerInput(limit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.type != PointerType.Mouse) continue
                    val target = when (event.type) {
                        PointerEventType.Exit -> Offset.Zero
                        PointerEventType.Enter, PointerEventType.Move -> {
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val d = (change.position - c) * .06f
                            Offset(d.x.coerceIn(-limit, limit), d.y.coerceIn(-limit, limit))
                        }
                        else -> continue
                    }
                    scope.launch { pull.animateTo(target, lensSpring()) }
                }
            }
        }
        .graphicsLayer { translationX = pull.value.x; translationY = pull.value.y }
}

// Hover tracking for any composable (mouse only). Returns the cursor position or null.
@Composable internal fun Modifier.hoverPosition(onMove: (Offset?) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull() ?: continue
            if (change.type != PointerType.Mouse) continue
            when (event.type) {
                PointerEventType.Exit -> onMove(null)
                PointerEventType.Enter, PointerEventType.Move -> onMove(change.position)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Reveal: content that appears or disappears (notices, inline lists, hints)
// fades in while its height opens. Never pops.
// ---------------------------------------------------------------------------
@Composable internal fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    val open = motion(Motion.Screen)
    val close = motion(Motion.SheetOut)
    AnimatedVisibility(visible,
        enter = fadeIn(fade(open, open / 4)) + expandVertically(ease(open), expandFrom = Alignment.Top),
        exit = fadeOut(fade(close)) + shrinkVertically(ease(close), shrinkTowards = Alignment.Top)) { content() }
}

// Swaps between two contents (notices, button sets, icons) with an overlapping
// fade and a smooth size change.
@Composable internal fun <T> Swap(state: T, content: @Composable (T) -> Unit) {
    val duration = motion(Motion.Screen)
    AnimatedContent(state, transitionSpec = {
        // Incoming fades in first; the outgoing stays nearly opaque underneath and
        // leaves late, so a dark button never gives way to the bright backdrop.
        fadeIn(fade(duration)).togetherWith(fadeOut(fade(duration * 3 / 5, duration * 2 / 5)))
            .using(SizeTransform(clip = false) { _, _ -> ease(duration) })
    }, label = "swap") { content(it) }
}

// Icons that change state (outline -> fill, cloud on/off, check) crossfade.
@Composable internal fun FadeGlyph(id: Int, tint: Color = ink, size: Int = 22, description: String? = null) {
    val tone by animateColorAsState(tint, fade(motion(Motion.Tab)), label = "glyphTone")
    val duration = motion(Motion.Tab)
    AnimatedContent(id, transitionSpec = {
        fadeIn(fade(duration)).togetherWith(fadeOut(fade(duration / 2, duration / 2)))
            .using(SizeTransform(clip = false) { _, _ -> snap() })
    }, label = "glyph") { Glyph(it, tone, size, description) }
}

// ---------------------------------------------------------------------------
// Live Metric Delta (ScreenBench #60), calm: when a figure changes the old value
// lifts 6dp and fades out while the new one rises in. No spring, no green flash.
// ---------------------------------------------------------------------------
@Composable internal fun RollText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier,
    align: TextAlign? = null) {
    val duration = motion(Motion.Reveal)
    AnimatedContent(text, modifier, transitionSpec = {
        (fadeIn(fade(duration)) + slideInVertically(ease(duration)) { it / 4 })
            .togetherWith(fadeOut(fade(duration / 2)) + slideOutVertically(ease(duration)) { -it / 4 })
            .using(SizeTransform(clip = false) { _, _ -> ease(duration) })
    }, label = "metric") { Text(it, color = color, style = style, textAlign = align) }
}

// ---------------------------------------------------------------------------
// Calm switch, after Optics Toggle (ScreenBench #37) without the liquid wobble:
// the thumb glides on the lens spring, the track tone fades.
// ---------------------------------------------------------------------------
@Composable internal fun CalmSwitch(checked: Boolean) {
    val travel by animateDpAsState(if (checked) 20.dp else 0.dp, lens(), label = "thumb")
    val track by animateColorAsState(if (checked) ink else Color(palette.segment), fade(motion(Motion.Tab)), label = "track")
    val knob by animateColorAsState(if (checked) Color(palette.onPrimary) else paper, fade(motion(Motion.Tab)), label = "knob")
    Box(Modifier.size(52.dp, 32.dp).background(track, CircleShape).semantics {
        role = Role.Switch
        toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
    }.padding(4.dp)) {
        Box(Modifier.offset { IntOffset(travel.roundToPx(), 0) }.size(24.dp)
            .shadow(if (checked) 0.dp else 2.dp, CircleShape)
            .background(knob, CircleShape))
    }
}
