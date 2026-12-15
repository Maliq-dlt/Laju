package id.laju.preview

import id.laju.core.domain.tracking.*
import id.laju.core.location.RecorderSnapshot
import org.junit.Assert.*
import org.junit.Test

class DriveDisplayTest {
    @Test fun liveSpeedFollowsAcceptedFixesAndClearsWhenStale() {
        val reducer = Gps1Reducer(GeodesicDistance { a,b -> kotlin.math.abs(a.longitude - b.longitude) * 100000 })
        var state = TrackerState(generation = 5)
        val speeds = listOf(40.0, 60.0, 70.0, 0.0)
        for ((i, speed) in speeds.withIndex()) {
            val t = (i + 1) * 1_000_000_000L
            val sample = GpsSample(5, 0.0, i * .00015, t, t, 4.0, speed / 3.6, .5, false)
            state = reducer.reduce(state, EngineEvent.Fix(sample)).state
            val ui = RecorderSnapshot(recording = true, liveSpeedMps = state.liveSpeedMps)
            assertEquals(speed, requireNotNull(ui.currentKmh()), 1e-6)
        }
        state = reducer.reduce(state, EngineEvent.Tick(10_000_000_000L)).state
        assertTrue(state.gpsWeak)
        assertNull(RecorderSnapshot(recording = true, liveSpeedMps = state.liveSpeedMps).currentKmh())
    }

    @Test fun noInventedReadings() {
        val sample = RecorderSnapshot(recording = true, liveSpeedMps = 19.4)
        assertNull(sample.copy(recording = false).currentKmh())
        assertNull(sample.copy(waitingForFix = true).currentKmh())
        assertNull(sample.copy(gpsWeak = true).currentKmh())
        listOf(null, -1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach {
            assertNull(sample.copy(liveSpeedMps = it).currentKmh())
        }
        assertEquals("00:00:09", elapsedClock(9))
        assertEquals("01:04:05", elapsedClock(3845))
    }

    @Test fun statsBackKeepsOriginAndWeightedSpeeds() {
        val home = studioStart()
        assertEquals(Page.HOME,home.statistics().back().page)
        assertEquals(Page.HISTORY,home.history().statistics().back().page)
        assertEquals(36.0,Totals(100,10,1).value(3),0.00001)
    }
}
