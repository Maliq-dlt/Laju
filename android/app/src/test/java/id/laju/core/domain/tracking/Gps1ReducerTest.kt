package id.laju.core.domain.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

// Synthetic replay only (TRACKING_ENGINE §12): fake planar geodesic, 1e-5 degree = 1 m.
class Gps1ReducerTest {
    // Rounded to 1 µm so degree<->metre float noise cannot flip exact-boundary fixtures (TE06).
    private val geo = GeodesicDistance { a, b ->
        Math.round(hypot(a.latitude - b.latitude, a.longitude - b.longitude) * 1e11) / 1e6
    }
    private val reducer = Gps1Reducer(geo)
    private val sec = 1_000_000_000L

    private fun fix(
        t: Double,
        northM: Double,
        acc: Double = 5.0,
        speed: Double? = null,
        ageS: Double = 0.0,
        gen: Long = 1,
        lat: Double = northM * 1e-5,
        mock: Boolean = false,
    ): EngineEvent {
        val ns = (t * sec).toLong()
        return EngineEvent.Fix(
            GpsSample(gen, lat, 0.0, ns, ns + (ageS * sec).toLong(), acc, speed, speed?.let { 0.5 }, mock),
        )
    }

    private fun run(events: List<EngineEvent>): Pair<TrackerState, List<EngineEffect>> {
        var state = TrackerState(generation = 1)
        val effects = mutableListOf<EngineEffect>()
        for (e in events) {
            val tr = reducer.reduce(state, e)
            state = tr.state
            effects += tr.effects
        }
        return state to effects
    }

    private fun finish(effects: List<EngineEffect>) = effects.filterIsInstance<EngineEffect.Finish>().single().result

    private fun stop(t: Double) = EngineEvent.Stop((t * sec).toLong())

    /** Steady drive: 2 km in 180 s, provider speed 40/3 m/s (48 km/h). */
    private fun drive(fromS: Int = 0, toS: Int = 180, speed: Double? = 40.0 / 3) =
        (fromS..toS).map { fix(it.toDouble(), it * 2000.0 / 180, speed = speed) }

    @Test fun canonicalDrive_seedsOnConfirmation_noBackfill_peak48_good() {
        val (_, fx) = run(drive() + stop(180.0))
        val r = finish(fx)
        assertEquals(TripFinalQuality.GOOD, r.quality)
        assertEquals(180, r.durationS)
        // First 11.1 m before motion is confirmed is intentionally not backfilled (§5.3 undercount bias).
        assertEquals(1_989, r.distanceM)
        assertEquals(48.0, r.peakKmh!!, 1e-9)
        assertEquals(0, r.gapS)
    }

    @Test fun te01_cachedFixRejected_clockStartsAtFreshFix() {
        val (s, _) = run(listOf(fix(0.0, 0.0, ageS = 8.0), fix(1.0, 0.0)))
        assertEquals(1L * sec, s.startElapsedNs)
        assertEquals(1, s.rejected[RejectReason.STALE_OR_FUTURE])
    }

    @Test fun te02_accuracyBoundary() {
        val (s, _) = run(listOf(fix(0.0, 0.0, acc = 25.01), fix(1.0, 0.0, acc = 25.0)))
        assertEquals(1, s.rejected[RejectReason.ACCURACY])
        assertEquals(1, s.acceptedPoints)
    }

    @Test fun te03_duplicateAndBackwardTimestampsRejected() {
        val (s, _) = run(listOf(fix(5.0, 0.0), fix(5.0, 1.0), fix(4.0, 2.0)))
        assertEquals(2, s.rejected[RejectReason.NON_MONOTONIC])
        assertEquals(1, s.acceptedPoints)
    }

    @Test fun te04_nanAndOutOfRangeRejectedWithoutMutation() {
        val (s, _) = run(listOf(fix(0.0, 0.0, lat = Double.NaN), fix(1.0, 0.0, lat = 91.0)))
        assertEquals(2, s.rejected[RejectReason.SHAPE])
        assertNull(s.startElapsedNs)
        assertNull(s.lastStructuralNs)
    }

    @Test fun te05_te06_jumpGate() {
        val base = listOf(fix(0.0, 0.0, speed = 20.0), fix(1.0, 20.0, speed = 20.0))
        val (rejected, _) = run(base + fix(2.0, 91.0, speed = 20.0)) // 71 m in 1 s
        assertEquals(1, rejected.rejected[RejectReason.JUMP])
        val (accepted, _) = run(base + fix(2.0, 90.0, speed = 20.0)) // exactly 70 m in 1 s
        assertNull(accepted.rejected[RejectReason.JUMP])
        assertEquals(70.0, accepted.distanceAccumulatorM, 1e-6)
    }

    @Test fun te07_stationaryJitterNotAccumulated() {
        val (s, _) = run(listOf(fix(0.0, 0.0, speed = 0.2), fix(1.0, 1.0, speed = 0.2), fix(2.0, 0.5, speed = 0.2)))
        assertEquals(MotionState.STATIONARY, s.motion)
        assertEquals(0.0, s.distanceAccumulatorM, 0.0)
    }

    @Test fun te08_leavingStationary_seedsAtConfirmation() {
        val still = listOf(fix(0.0, 0.0, speed = 0.2), fix(1.0, 0.0, speed = 0.2), fix(2.0, 0.0, speed = 0.2))
        val go = listOf(fix(3.0, 5.0, speed = 5.0), fix(4.0, 10.0, speed = 5.0), fix(5.0, 15.0, speed = 5.0))
        val (s, _) = run(still + go)
        assertEquals(MotionState.MOVING, s.motion)
        assertEquals(5.0, s.distanceAccumulatorM, 1e-6) // only 4 s -> 5 s, nothing backfilled from rest
    }

    @Test fun te10_gap16sOf120s_isPartial_noBridgingDistance() {
        val before = (0..35).map { fix(it.toDouble(), it * 10.0, speed = 10.0) }
        val after = (51..120).map { fix(it.toDouble(), it * 10.0, speed = 10.0) }
        val (s, fx) = run(before + after + stop(120.0))
        val r = finish(fx)
        assertEquals(16, r.gapS)
        assertEquals(TripFinalQuality.PARTIAL, r.quality)
        assertTrue(s.distanceAccumulatorM < 120 * 10.0 - 160.0) // the 160 m jump across the gap is never added
    }

    @Test fun te11_te12_gapBoundaries() {
        val exactly10 = (0..30).map { fix(it.toDouble(), it * 10.0, speed = 10.0) } +
            (40..120).map { fix(it.toDouble(), it * 10.0, speed = 10.0) }
        assertEquals(0, finish(run(exactly10 + stop(120.0)).second).gapS)

        val twelve = (0..30).map { fix(it.toDouble(), it * 10.0, speed = 10.0) } +
            (42..120).map { fix(it.toDouble(), it * 10.0, speed = 10.0) }
        val r = finish(run(twelve + stop(120.0)).second)
        assertEquals(12, r.gapS)
        assertEquals(TripFinalQuality.GOOD, r.quality) // exactly 10% is not partial by ratio alone
    }

    @Test fun te14_noProviderSpeed_peakNull_distanceFromDisplacement() {
        val r = finish(run(drive(speed = null) + stop(180.0)).second)
        assertNull(r.peakKmh)
        assertEquals(1_978, r.distanceM) // moving confirmed on the 3-point window, seeded at t = 2 s
        assertEquals(TripFinalQuality.GOOD, r.quality)
    }

    @Test fun te16_tail30sAfterLastFixIsGap() {
        val r = finish(run(drive(toS = 150) + stop(180.0)).second)
        assertEquals(30, r.gapS)
        assertEquals(180, r.durationS)
    }

    @Test fun te17_roundsOnceAtFinalisation() {
        val events = (0..11).map { fix(it.toDouble(), if (it <= 1) 0.0 else (it - 1) * 0.49, speed = 1.6) }
        val (s, fx) = run(events + stop(11.0))
        assertEquals(4.9, s.distanceAccumulatorM, 1e-6)
        assertEquals(5, finish(fx).distanceM)
    }

    @Test fun te18_stopWithoutFix_isInvalid() {
        assertEquals(TripFinalQuality.INVALID, finish(run(listOf(stop(30.0))).second).quality)
    }

    @Test fun te20_doubleStopAndLateCallback_singleFinish() {
        val (s, fx) = run(drive() + stop(180.0) + stop(181.0) + fix(182.0, 2100.0, speed = 13.0))
        assertEquals(1, fx.filterIsInstance<EngineEffect.Finish>().size)
        assertEquals(181, s.acceptedPoints)
    }

    @Test fun staleGenerationIgnored() {
        val (s, _) = run(listOf(fix(0.0, 0.0, gen = 2)))
        assertNull(s.startElapsedNs)
    }

    @Test fun te13_mockForcesReviewAndBreaksContinuity() {
        val events = drive(toS = 60) + fix(61.0, 700.0, speed = 13.0, mock = true) + drive(fromS = 62)
        val r = finish(run(events + stop(180.0)).second)
        assertEquals(TripFinalQuality.PARTIAL, r.quality)
        assertTrue(r.reviewRequired)
    }

    @Test fun te21_recoveryUsesCheckpointOnly_partial() {
        val (_, fx) = run(drive(toS = 100))
        val cp = fx.filterIsInstance<EngineEffect.Checkpoint>().last().checkpoint
        val r = reducer.recover(cp)
        assertEquals(TripFinalQuality.PARTIAL, r.quality)
        assertEquals((cp.checkpointElapsedNs / sec).toInt(), r.durationS)
        assertTrue(r.distanceM <= 1_112)
    }

    @Test fun property_gapWithinDuration_andCheckpointsEvery5s() {
        val (_, fx) = run(drive() + stop(180.0))
        val r = finish(fx)
        assertTrue(r.gapS in 0..r.durationS)
        val cps = fx.filterIsInstance<EngineEffect.Checkpoint>()
        assertTrue(cps.size in 36..38)
    }
}
