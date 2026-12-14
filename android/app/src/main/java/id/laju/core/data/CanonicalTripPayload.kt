package id.laju.core.data

import id.laju.core.domain.OdometerMath
import id.laju.core.domain.tracking.FILTER_VERSION_GPS1
import id.laju.core.domain.tracking.TripFinal
import id.laju.core.model.SyncStatus
import id.laju.core.model.TripSummary
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Identity locked when the session starts (TRACKING_ENGINE §2); never follows later UI changes. */
data class SessionIdentity(
    val tripId: String,
    val vehicleId: String,
    val sourceId: String,
    val cycleId: String?,
    val anchorId: String,
)

private val UUID_RE = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

/**
 * Builds the immutable POST /v1/vehicles/{id}/trips body exactly once, at finalisation (§9.3).
 * The stored string is what the outbox sends on every retry; it is never rebuilt from mutable state.
 * Manual JSON on purpose: every value is a validated UUID, ISO instant, enum or number, so no escaping
 * is needed and the output is byte-stable across Android versions.
 */
object CanonicalTripPayload {
    fun build(identity: SessionIdentity, final: TripFinal, startedAtUtc: Instant): Pair<TripSummary, String> {
        val quality = requireNotNull(final.quality.toPayload()) { "INVALID trips never reach the outbox" }
        listOfNotNull(identity.tripId, identity.sourceId, identity.anchorId, identity.cycleId, identity.vehicleId)
            .forEach { require(UUID_RE.matches(it)) { "Identity must be lowercase UUIDs" } }
        require(OdometerMath.isTripPlausible(final.distanceM, final.durationS, final.gapS, quality)) {
            "Summary violates the shared plausibility contract"
        }
        val started = startedAtUtc.truncatedTo(ChronoUnit.SECONDS)
        val ended = started.plusSeconds(final.durationS.toLong()) // duration is monotonic, never wall clock
        val summary = TripSummary(
            tripId = identity.tripId,
            sourceId = identity.sourceId,
            cycleId = identity.cycleId,
            anchorId = identity.anchorId,
            startedAtUtc = started.toString(),
            endedAtUtc = ended.toString(),
            durationS = final.durationS,
            distanceM = final.distanceM,
            averageKmh = OdometerMath.computeAverageKmh(final.distanceM, final.durationS),
            peakKmh = final.peakKmh,
            acceptedPoints = final.acceptedPoints,
            gapS = final.gapS,
            quality = quality,
            filterVersion = FILTER_VERSION_GPS1,
            syncStatus = SyncStatus.PENDING,
        )
        return summary to toJson(summary)
    }

    fun toJson(t: TripSummary): String = buildString {
        fun str(v: String?) = if (v == null) "null" else "\"$v\""
        append('{')
        append("\"trip_id\":").append(str(t.tripId))
        append(",\"source_id\":").append(str(t.sourceId))
        append(",\"cycle_id\":").append(str(t.cycleId))
        append(",\"anchor_id\":").append(str(t.anchorId))
        append(",\"started_at\":").append(str(t.startedAtUtc))
        append(",\"ended_at\":").append(str(t.endedAtUtc))
        append(",\"duration_s\":").append(t.durationS)
        append(",\"distance_m\":").append(t.distanceM)
        append(",\"peak_kmh\":").append(t.peakKmh?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "null")
        append(",\"accepted_points\":").append(t.acceptedPoints)
        append(",\"gap_s\":").append(t.gapS)
        append(",\"quality\":").append(str(t.quality.name))
        append(",\"filter_version\":").append(str(t.filterVersion))
        append('}')
    }
}
