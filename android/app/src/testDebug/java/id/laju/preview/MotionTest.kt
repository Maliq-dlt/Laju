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

    @Test fun openingReachesEveryCornerFromTheActualDial() {
        for ((width, height) in listOf(360f to 800f, 844f to 390f, 1024f to 1024f)) {
            val x = width * .42f
            val y = height * .64f
            val radius = coverRadius(width, height, x, y)
            val farthest = kotlin.math.hypot(width - x, y)
            assertEquals(farthest + 2f, radius, .01f)
        }
    }

    @Test fun playExpandsContinuouslyWithoutReversing() {
        val samples = (0..1000).map { OpeningCurve.transform(it / 1000f) }
        assertEquals(0f, samples.first(), .0001f)
        assertCalm("Opening", samples)
        assertTrue(samples.zipWithNext().all { (a, b) -> b - a < .005f })
    }

    @Test fun openingLeadsTheDashboardAndCoastsToRest() {
        assertEquals(1800, Motion.Charge + Motion.Open)
        val p = (0..1000).map { dashboardProgress(it / 1000f) }
        assertCalm("Cushioned landing", p)
        assertTrue(p[300] < OpeningCurve.transform(.30f))
        assertTrue(p[900] > .96f)
        assertTrue(p.zipWithNext().maxOf { (a,b) -> b-a } < .002f)
    }

    @Test fun swipeIsContinuousAndStopsAtTheEdge() {
        assertEquals(0f, swipeFraction(0f, 360f), 0f)
        assertEquals(.5f, swipeFraction(180f, 360f), .001f)
        assertEquals(-1f, swipeFraction(-510f, 360f), 0f)
        assertEquals(0f, swipeFraction(55f, 0f), 0f)
        assertTrue(!commitSwipe(.07f, 0f))
        assertTrue(commitSwipe(.4f, 0f))
        assertTrue(commitSwipe(.12f, 1.5f))
        assertTrue(!commitSwipe(.12f, -1.5f))
    }

    @Test fun dashboardGrowsWithTheAperture() {
        val scale = (0..1000).map { dashboardScale(it / 1000f) }
        assertEquals(.34f, scale.first(), .001f)
        assertCalm("Dashboard zoom", scale)
        assertTrue(scale[350] in .40f.. .80f)
        assertCalm("Travel", samples(travel(Motion.Travel)))
        assertEquals(1f, samples(travel(0)).last(), .001f)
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

    @Test fun titleFollowsPhotoAndReversesWithoutOverlapping() {
        val progress = (0..400).map { it / 400f }
        assertCalm("Vehicle title", progress.map { titleOffset(it) })
        assertCalm("Page depth", progress.map { layerDepth(it) })
        progress.forEach {
            assertEquals(1f, titleOffset(it) + titleOffset(1f-it), .001f)
            assertEquals(-titleOffset(it), titleOffset(-it), .001f)
        }
    }

    @Test fun garageDetailsReturnToGarageAndRespectRecording() {
        val state = studioStart().copy(page = Page.GARAGE)
        for (i in state.garage.indices) {
            val detail = state.inspectVehicle(i)
            assertEquals(Page.VEHICLE, detail.page)
            assertEquals(i, detail.index)
            assertEquals(Page.GARAGE, detail.back().page)
            assertTrue(state.garage === detail.garage)
        }
        val recording = state.copy(recording = true)
        assertEquals(recording, recording.inspectVehicle(1))
        assertEquals(state, state.inspectVehicle(-1))
    }

    @Test fun loginNeedsAnActiveMatchingDatabaseIdentity() {
        val email = " test@example.invalid "
        val info = id.laju.core.model.AccountInfo("a", id.laju.core.model.AccountStatus.ACTIVE, "aal1", "v1", 1, "")
        assertEquals(null, activeProfile("a", email, null))
        assertEquals(null, activeProfile("b", email, info))
        assertEquals(null, activeProfile("a", email, info.copy(accountStatus = id.laju.core.model.AccountStatus.DELETING)))
        assertEquals("test@example.invalid", activeProfile("a", email, info)?.email)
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
