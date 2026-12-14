package id.laju.feature

import android.content.Context
import id.laju.R
import id.laju.core.domain.DistanceUnit
import id.laju.core.domain.OdometerMath
import id.laju.core.domain.ServiceCountdown
import id.laju.core.model.VehicleType
import java.text.NumberFormat
import java.util.Locale

// User-facing text from string resources (DESIGN §4.1); the domain returns numbers and states only.
// ponytail: number grouping pinned to id-ID because Indonesian is the only shipped language; switch to the
// resolved resource locale when English (F15, P1) lands.
private val grouping = NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID"))

fun Context.odometerText(meters: Long): String =
    getString(R.string.distance_km, grouping.format(OdometerMath.wholeKm(meters)))

fun Context.countdownText(remainingM: Long?): String = when (val c = OdometerMath.serviceCountdown(remainingM)) {
    ServiceCountdown.NotScheduled -> getString(R.string.schedule_unset)
    ServiceCountdown.Due -> getString(R.string.countdown_due)
    is ServiceCountdown.Left -> getString(
        if (c.unit == DistanceUnit.M) R.string.countdown_left_m else R.string.countdown_left_km,
        grouping.format(c.amount),
    )
    is ServiceCountdown.Overdue -> getString(
        if (c.unit == DistanceUnit.M) R.string.countdown_overdue_m else R.string.countdown_overdue_km,
        grouping.format(c.amount),
    )
}

fun Context.vehicleTypeText(type: VehicleType): String =
    getString(if (type == VehicleType.MOTOR) R.string.vehicle_motor else R.string.vehicle_car)
