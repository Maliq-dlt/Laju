package id.laju.core.domain

import id.laju.core.model.TripQuality
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

// Deterministic business rules matching PRD §8.1–8.3 and FX01–FX12.
// Pure Kotlin: zero Android, Room, Compose, or network dependencies.
object OdometerMath {
    const val MAX_VEHICLE_METERS: Long = 10_000_000_000L
    const val MAX_TRIP_DISTANCE_M: Int = 2_000_000
    const val MAX_TRIP_DURATION_S: Int = 86_400

    // B01: single final rounding from high-precision Double accumulator.
    fun finalizeDistanceMeters(accumulatedMeters: Double): Long {
        require(accumulatedMeters.isFinite() && accumulatedMeters >= 0.0) {
            "Accumulated meters must be finite and non-negative"
        }
        return floor(accumulatedMeters + 0.5).roundToLong()
    }

    // B03: official snapshot + eligible un-covered local pending trips.
    fun computeLocalEstimate(officialEstimateM: Long, pendingEligibleMeters: List<Long>): Long {
        require(officialEstimateM >= 0L) { "Official estimate cannot be negative" }
        var total = officialEstimateM
        for (m in pendingEligibleMeters) {
            require(m > 0L) { "Pending trip meters must be positive" }
            total += m
            require(total <= MAX_VEHICLE_METERS) { "Vehicle odometer ceiling exceeded" }
        }
        return total
    }

    // B04: target distance = last service panel + positive interval.
    fun computeDueMeters(servicePanelM: Long, intervalM: Long): Long {
        require(servicePanelM >= 0L && intervalM > 0L) { "Invalid service schedule meters" }
        val due = servicePanelM + intervalM
        require(due <= MAX_VEHICLE_METERS) { "Target meters exceed vehicle ceiling" }
        return due
    }

    // B05: remaining = due - estimate (0 = due, negative = overdue).
    fun computeRemainingMeters(dueM: Long, estimateM: Long): Long = dueM - estimateM

    // B06: average km/h = 3.6 * distance_m / duration_s (duration includes stops).
    fun computeAverageKmh(distanceM: Int, durationS: Int): Double {
        require(distanceM > 0 && durationS > 0) { "Distance and duration must be positive" }
        return (3.6 * distanceM.toDouble()) / durationS.toDouble()
    }

    // PRD §8.2 & FX08/FX09: calendar month addition clamped to month end (e.g. Jan 31 + 1m -> Feb 28/29).
    /**
     * Same rule as the server (idempotency.ts evaluateReminder): due when today's date in the cycle's zone
     * is on or after the due date. False for a missing/invalid date or zone (never a guessed reminder).
     */
    fun isTimeDue(dueDate: String?, zone: String?, nowMs: Long): Boolean {
        if (dueDate == null || zone == null) return false
        return try {
            !java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneId.of(zone)).toLocalDate().isBefore(LocalDate.parse(dueDate))
        } catch (_: java.time.DateTimeException) {
            false
        }
    }

    fun addCalendarMonths(serviceDate: LocalDate, months: Int): LocalDate {
        require(months in 1..120) { "Interval months must be within 1..120" }
        val targetYm = YearMonth.of(serviceDate.year, serviceDate.monthValue).plusMonths(months.toLong())
        val clampedDay = minOf(serviceDate.dayOfMonth, targetYm.lengthOfMonth())
        return LocalDate.of(targetYm.year, targetYm.monthValue, clampedDay)
    }

    // SECURITY §7 / FX11 plausibility check mirroring server rules.
    fun isTripPlausible(
        distanceM: Int,
        durationS: Int,
        gapS: Int,
        quality: TripQuality,
    ): Boolean {
        if (distanceM !in 1..MAX_TRIP_DISTANCE_M) return false
        if (durationS !in 1..MAX_TRIP_DURATION_S) return false
        if (gapS !in 0..durationS) return false
        if (distanceM.toLong() > 70L * (durationS.toLong() + 1L) + 1L) return false
        if (quality == TripQuality.GOOD && gapS.toDouble() > 0.1 * (durationS + 1) + 1.0) {
            return false
        }
        return true
    }

    /** Whole kilometers for display; floored, so a panel never shows more than was driven. */
    fun wholeKm(meters: Long): Long = meters / 1000L

    // DESIGN §4.1 & FX07: 1..999 m stays in meters (never rounded to 0 km); 0 means service is due now.
    // Display text lives in string resources (feature/DisplayText.kt), not in the domain.
    fun serviceCountdown(remainingM: Long?): ServiceCountdown {
        if (remainingM == null) return ServiceCountdown.NotScheduled
        if (remainingM == 0L) return ServiceCountdown.Due
        val m = abs(remainingM)
        val unit = if (m < 1000L) DistanceUnit.M else DistanceUnit.KM
        val amount = if (unit == DistanceUnit.M) m else m / 1000L
        return if (remainingM > 0L) ServiceCountdown.Left(amount, unit) else ServiceCountdown.Overdue(amount, unit)
    }
}

enum class DistanceUnit { M, KM }

sealed interface ServiceCountdown {
    data object NotScheduled : ServiceCountdown
    data object Due : ServiceCountdown
    data class Left(val amount: Long, val unit: DistanceUnit) : ServiceCountdown
    data class Overdue(val amount: Long, val unit: DistanceUnit) : ServiceCountdown
}
