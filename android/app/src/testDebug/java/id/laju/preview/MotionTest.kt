package id.laju.preview

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Calm-motion contract: every curve borrowed from ScreenBench must reach its
// target without passing it (no bounce) and without going backwards (no flicker).
class MotionTest {
    private fun samples(spec: AnimationSpec<Float>): List<Float> {
        val anim = TargetBasedAnimation(spec, Float.VectorConverter, 0f, 1f)
        val end = anim.durationNanos
        return (0..400).map { anim.getValueFromNanos(end * it / 400) }
    }

    private fun assertCalm(name: String, values: List<Float>) {
        values.zipWithNext().forEachIndexed { i, (a, b) ->
            assertTrue("$name goes backwards at sample $i ($a -> $b)", b >= a - 1e-4f)
        }
        assertTrue("$name overshoots: max ${values.max()}", values.max() <= 1f + 1e-4f)
        assertEquals("$name must end on target", 1f, values.last(), 1e-3f)
    }

    @Test fun easeNeverOvershoots() {
        // ScreenBench --ease cubic-bezier(.16,1,.3,1)
        val curve = (0..1000).map { Ease.transform(it / 1000f) }
        assertCalm("Ease", curve)
    }

    @Test fun everyTweenIsCalm() {
        listOf(Motion.Screen, Motion.Tab, Motion.Lens, Motion.Vehicle, Motion.Reveal, Motion.Digit,
            Motion.Press, Motion.Sheet, Motion.SheetOut, Motion.Ring, Motion.Collapse, Motion.Dialog)
            .forEach { assertCalm("tween $it ms", samples(ease(it))); assertCalm("fade $it ms", samples(fade(it))) }
    }

    @Test fun lensSpringIsCriticallyDamped() {
        val values = samples(lensSpring())
        assertCalm("Lens spring", values)
        val settle = TargetBasedAnimation(lensSpring<Float>(), Float.VectorConverter, 0f, 1f).durationNanos / 1_000_000
        assertTrue("Lens spring settles in $settle ms", settle in 250..700)
    }

    @Test fun gaugeNeedleNeverOvershoots() {
        assertCalm("Gauge spring", samples(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 120f)))
    }

    @Test fun durationsMatchTheBrief() {
        // Page 180–220, tab 100–150, press 80–120, vehicle 150–200, dialog 150–200.
        assertTrue(Motion.Screen in 180..220)
        assertTrue(Motion.Tab in 100..150)
        assertTrue(Motion.Press in 80..120)
        assertTrue(Motion.Vehicle in 150..200)
        assertTrue(Motion.Dialog in 150..200)
        assertTrue(Motion.Stretch < Motion.Lens)
    }
}
