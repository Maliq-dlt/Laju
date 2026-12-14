package id.laju.core.domain

import id.laju.core.model.TripQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Oracle values mirror contracts/fixtures/maintenance.json (shared with the Supabase suite).
// Never edit an expected value to make code pass.
class OdometerMathTest {

    @Test fun fx01_motor998_service900_interval100_leaves2km() {
        val due = OdometerMath.computeDueMeters(servicePanelM = 900_000, intervalM = 100_000)
        assertEquals(1_000_000L, due)
        assertEquals(2_000L, OdometerMath.computeRemainingMeters(due, estimateM = 998_000))
    }

    @Test fun fx02_offline2kmTrip_localProjectionAndAverage() {
        assertEquals(1_000_000L, OdometerMath.computeLocalEstimate(998_000, listOf(2_000L)))
        assertEquals(40.0, OdometerMath.computeAverageKmh(distanceM = 2_000, durationS = 180), 1e-9)
    }

    @Test fun serviceAtTarget_nextDue1100km() {
        assertEquals(1_100_000L, OdometerMath.computeDueMeters(1_000_000, 100_000))
    }

    @Test fun fx04_overdue3km() {
        assertEquals(-3_000L, OdometerMath.computeRemainingMeters(1_000_000, 1_003_000))
        assertEquals(1_103_000L, OdometerMath.computeDueMeters(1_003_000, 100_000))
        assertEquals(ServiceCountdown.Overdue(3, DistanceUnit.KM), OdometerMath.serviceCountdown(-3_000))
    }

    @Test fun fx07_precisionThreshold_1999mThen1m() {
        var remaining = 2_000L
        remaining -= 1_999
        assertEquals(1L, remaining)
        assertEquals(ServiceCountdown.Left(1, DistanceUnit.M), OdometerMath.serviceCountdown(remaining))
        remaining -= 1
        assertEquals(ServiceCountdown.Due, OdometerMath.serviceCountdown(remaining))
    }

    @Test fun fx08_jan31PlusOneMonth_clampsToFeb28() {
        assertEquals(LocalDate.of(2026, 2, 28), OdometerMath.addCalendarMonths(LocalDate.of(2026, 1, 31), 1))
    }

    @Test fun fx09_leapYear_clampsToFeb29() {
        assertEquals(LocalDate.of(2028, 2, 29), OdometerMath.addCalendarMonths(LocalDate.of(2028, 1, 31), 1))
    }

    @Test fun b01_roundsOnceHalfUp() {
        assertEquals(2_000L, OdometerMath.finalizeDistanceMeters(1_999.5))
        assertEquals(1_999L, OdometerMath.finalizeDistanceMeters(1_999.49))
    }

    @Test fun fx11_plausibility_mirrorsServer() {
        assertTrue(OdometerMath.isTripPlausible(2_000, 180, 0, TripQuality.GOOD))
        // 70 m/s ceiling: 70 * (180 + 1) + 1 = 12_671 m
        assertTrue(OdometerMath.isTripPlausible(12_671, 180, 0, TripQuality.PARTIAL))
        assertFalse(OdometerMath.isTripPlausible(12_672, 180, 0, TripQuality.PARTIAL))
        // GOOD allows gap <= 10% (+1 s quantisation): 0.1 * 181 + 1 = 19.1 s
        assertTrue(OdometerMath.isTripPlausible(2_000, 180, 19, TripQuality.GOOD))
        assertFalse(OdometerMath.isTripPlausible(2_000, 180, 20, TripQuality.GOOD))
    }

    @Test(expected = IllegalArgumentException::class)
    fun localEstimate_rejectsNonPositivePendingTrip() {
        OdometerMath.computeLocalEstimate(998_000, listOf(0L))
    }
}
