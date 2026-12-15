package id.laju.preview

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun swipeFraction(dx: Float, width: Float) =
    if (width <= 0f) 0f else (dx / width).coerceIn(-1f, 1f)

// Velocity in screen widths per second. A very short or reversed swipe is not a fling.
internal fun commitSwipe(distance: Float, speed: Float) =
    abs(distance) >= .29f || (abs(distance) >= .075f && distance * speed > 0f && abs(speed) >= .85f)

internal fun layerDepth(distance: Float): Float {
    val d = abs(distance).coerceIn(0f, 1f)
    return d * d * (3f - 2f * d)
}

// The two names share a clipped line and always remain exactly one line apart.
internal fun titleOffset(offset: Float) = kotlin.math.sign(offset) * layerDepth(offset)

private val Coast = CubicBezierEasing(.22f, .52f, .27f, 1f)
private val Glide = CubicBezierEasing(.32f, .02f, .19f, 1f)

/** Visual offset only. The owning screen remains the sole authority for selected items. */
@Stable internal class SwipeMotion(initial: Int) {
    var from by mutableIntStateOf(initial)
    var to by mutableIntStateOf(initial)
    var direction by mutableIntStateOf(1)
    var fraction by mutableFloatStateOf(0f)
    var settling: Job? = null
    val position get() = from + (to - from) * fraction

    fun rest(index: Int) {
        from = index
        to = index
        fraction = 0f
    }

    suspend fun settle(end: Float, ms: Int, dragged: Boolean) {
        val length = abs(end - fraction)
        if (ms == 0 || length < .001f) fraction = end
        else animate(fraction, end, animationSpec = tween(
            (ms * (.45f + .55f * length)).toInt(),
            easing = if (dragged) Coast else Glide
        )) { value, _ -> fraction = value }
    }
}

@Composable internal fun SwipePages(
    selected: Int, count: Int, enabled: Boolean, motionState: SwipeMotion,
    modifier: Modifier = Modifier, loop: Boolean = false, step: Int = 0,
    select: (Int) -> Unit, content: @Composable BoxScope.(Int, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val onSelect by rememberUpdatedState(select)
    val duration = motion(if (loop) 560 else 470)
    val m = motionState
    LaunchedEffect(selected, count, enabled, duration) {
        m.settling?.cancel()
        if (!enabled || duration == 0 || m.from !in 0 until count || m.to !in 0 until count) {
            m.rest(selected)
        } else if (selected == m.from) {
            if (m.to != selected) m.settling = scope.launch {
                m.settle(0f, duration, true)
                m.rest(selected)
            }
        } else {
            if (m.to != selected) {
                if (m.fraction > .5f) m.rest(m.to) else m.rest(m.from)
                m.direction = if (loop && step != 0) step else if (selected > m.from) 1 else -1
                m.to = selected
            }
            m.settling = scope.launch {
                m.settle(1f, duration, false)
                m.rest(selected)
            }
        }
    }
    Box(modifier.clipToBounds().pointerInput(selected, count, enabled, duration) {
        if (!enabled || count < 2) return@pointerInput
        val velocity = VelocityTracker()
        var dx = 0f
        fun release(cancel: Boolean) {
            val distance = swipeFraction(dx, size.width.toFloat())
            val speed = velocity.calculateVelocity().x / size.width.coerceAtLeast(1)
            val accept = !cancel && m.to != selected && commitSwipe(distance, speed)
            val destination = if (accept) m.to else selected
            m.settling = scope.launch {
                m.settle(if (accept) 1f else 0f, duration, true)
                m.rest(destination)
                if (accept) onSelect(destination)
            }
        }
        detectHorizontalDragGestures(
            onDragStart = {
                velocity.resetTracking()
                m.settling?.cancel()
                // Pick up an interrupted animation from its displayed position.
                if (m.to == selected && m.from != selected) {
                    m.to = m.from
                    m.from = selected
                    m.direction = -m.direction
                    m.fraction = 1f - m.fraction
                }
                dx = -m.direction * m.fraction * size.width
            },
            onDragCancel = { release(true) },
            onDragEnd = { release(false) }
        ) { change, amount ->
            change.consume()
            velocity.addPosition(change.uptimeMillis, change.position)
            dx += amount
            val direction = if (dx < 0) 1 else -1
            val target = selected + direction
            m.direction = direction
            m.to = if (loop) Math.floorMod(target, count) else target.coerceIn(0, count - 1)
            m.fraction = if (m.to == selected || duration == 0) 0f else abs(swipeFraction(dx, size.width.toFloat()))
        }
    }) {
        for (index in listOf(m.from, m.to).distinct()) {
            if (index !in 0 until count) continue
            key(index) {
                val active = index == selected
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val offset = if (m.from == index) -m.fraction else 1f - m.fraction
                    val depth = layerDepth(offset)
                    // Keep the two silhouettes apart. Recede slightly as the next one enters.
                    translationX = m.direction * offset * size.width * (if (loop) .95f else .96f)
                    translationY = size.height * depth * (if (loop) .035f else .018f)
                    scaleX = 1f - depth * (if (loop) .18f else .08f)
                    scaleY = scaleX
                    alpha = 1f - (if (loop) .70f else .56f) * depth
                }.then(if (active) Modifier else Modifier.clearAndSetSemantics { })) {
                    content(index, active)
                }
            }
        }
    }
}
