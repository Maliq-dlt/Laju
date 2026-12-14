package id.laju.core.domain.tracking

import id.laju.core.model.TripQuality
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// TRACKING_ENGINE §5–6: deterministic `gps-1` reducer. Pure Kotlin, no I/O, no Android.
// Coordinates live only in memory (anchor/window); TrackerCheckpoint never carries them (§9.1).

const val FILTER_VERSION_GPS1 = "gps-1"
private const val NS = 1_000_000_000L

data class GeoPoint(val latitude: Double, val longitude: Double)

fun interface GeodesicDistance {
    fun meters(a: GeoPoint, b: GeoPoint): Double
}

/** Immutable copy of one platform fix (§2). Speed fields are null when the provider did not measure them. */
data class GpsSample(
    val generation: Long,
    val latitude: Double,
    val longitude: Double,
    val elapsedNs: Long,
    val receivedElapsedNs: Long,
    val accuracyM: Double,
    val speedMps: Double?,
    val speedAccuracyMps: Double?,
    val mock: Boolean,
)

sealed interface EngineEvent {
    data class Fix(val sample: GpsSample) : EngineEvent
    data class Tick(val elapsedNs: Long) : EngineEvent
    data class ContinuityLost(val elapsedNs: Long) : EngineEvent
    data class Stop(val cutoffNs: Long) : EngineEvent
}

/** §5.1 baseline. Hypotheses to validate in the field, not proven accuracy. */
data class Gps1Policy(
    val maxAccuracyM: Double = 25.0,
    val maxSpeedMps: Double = 70.0,
    val maxSpeedAccuracyMps: Double = 2.0,
    val maxSampleAgeNs: Long = 5 * NS,
    val gapLimitNs: Long = 10 * NS,
    val weakAfterNs: Long = 5 * NS,
    val checkpointEveryNs: Long = 5 * NS,
    val stationarySpeedMps: Double = 0.8,
    val movingSpeedMps: Double = 1.5,
    val deadbandHoldNs: Long = 10 * NS,
)

enum class MotionState { UNKNOWN, STATIONARY, MOVING }

enum class RejectReason { SHAPE, STALE_OR_FUTURE, NON_MONOTONIC, MOCK, ACCURACY, JUMP }

/** In-memory only; never persisted, logged or uploaded. */
data class QualifiedFix(val point: GeoPoint, val elapsedNs: Long, val accuracyM: Double, val speedMps: Double?)

data class TrackerState(
    val generation: Long,
    val stopped: Boolean = false,
    val startElapsedNs: Long? = null,
    val lastStructuralNs: Long? = null,
    val lastQualifiedNs: Long? = null,
    val lastCheckpointNs: Long? = null,
    val motion: MotionState = MotionState.UNKNOWN,
    val distanceAccumulatorM: Double = 0.0,
    val acceptedPoints: Int = 0,
    val positiveSegments: Int = 0,
    val peakSpeedMps: Double? = null,
    val liveSpeedMps: Double? = null,
    val closedGapNs: Long = 0,
    val openGapStartNs: Long? = null,
    val continuityBroken: Boolean = false,
    val reviewRequired: Boolean = false,
    val gpsWeak: Boolean = false,
    val rejected: Map<RejectReason, Int> = emptyMap(),
    val lastQualified: QualifiedFix? = null,
    val anchor: QualifiedFix? = null,
    val window: List<QualifiedFix> = emptyList(),
) {
    fun toCheckpoint(elapsedNs: Long) = TrackerCheckpoint(
        generation = generation,
        startElapsedNs = startElapsedNs,
        checkpointElapsedNs = elapsedNs,
        distanceAccumulatorM = distanceAccumulatorM,
        peakSpeedMps = peakSpeedMps,
        acceptedPoints = acceptedPoints,
        positiveSegments = positiveSegments,
        closedGapNs = closedGapNs,
        openGapStartNs = openGapStartNs,
        lastQualifiedNs = lastQualifiedNs,
        reviewRequired = reviewRequired,
    )

}

/** Durable, coordinate-free summary (§9.1). */
data class TrackerCheckpoint(
    val generation: Long,
    val startElapsedNs: Long?,
    val checkpointElapsedNs: Long,
    val distanceAccumulatorM: Double,
    val peakSpeedMps: Double?,
    val acceptedPoints: Int,
    val positiveSegments: Int,
    val closedGapNs: Long,
    val openGapStartNs: Long?,
    val lastQualifiedNs: Long?,
    val reviewRequired: Boolean,
)

/** Final summary. INVALID results must never reach trip_local/outbox (§9.3). */
data class TripFinal(
    val quality: TripFinalQuality,
    val startElapsedNs: Long?,
    val durationS: Int,
    val distanceM: Int,
    val peakKmh: Double?,
    val acceptedPoints: Int,
    val gapS: Int,
    val reviewRequired: Boolean,
)

enum class TripFinalQuality {
    GOOD, PARTIAL, INVALID;

    fun toPayload(): TripQuality? = when (this) {
        GOOD -> TripQuality.GOOD
        PARTIAL -> TripQuality.PARTIAL
        INVALID -> null
    }
}

sealed interface EngineEffect {
    data class Checkpoint(val checkpoint: TrackerCheckpoint) : EngineEffect
    data class Finish(val result: TripFinal) : EngineEffect
}

data class Transition(val state: TrackerState, val effects: List<EngineEffect> = emptyList())

class Gps1Reducer(
    private val geodesic: GeodesicDistance,
    private val policy: Gps1Policy = Gps1Policy(),
) {
    fun reduce(state: TrackerState, event: EngineEvent): Transition = when (event) {
        is EngineEvent.Fix -> onFix(state, event.sample)
        is EngineEvent.Tick -> onTick(state, event.elapsedNs)
        is EngineEvent.ContinuityLost -> onContinuityLost(state, event.elapsedNs)
        is EngineEvent.Stop -> onStop(state, event.cutoffNs, interrupted = false)
    }

    /** Process death / reboot (§9.2): duration and tail end at the last durable checkpoint. */
    fun recover(cp: TrackerCheckpoint): TripFinal {
        val state = TrackerState(
            generation = cp.generation,
            startElapsedNs = cp.startElapsedNs,
            lastQualifiedNs = cp.lastQualifiedNs,
            distanceAccumulatorM = cp.distanceAccumulatorM,
            peakSpeedMps = cp.peakSpeedMps,
            acceptedPoints = cp.acceptedPoints,
            positiveSegments = cp.positiveSegments,
            closedGapNs = cp.closedGapNs,
            openGapStartNs = cp.openGapStartNs,
            reviewRequired = cp.reviewRequired,
        )
        return (onStop(state, cp.checkpointElapsedNs, interrupted = true).effects.single() as EngineEffect.Finish).result
    }

    private fun reject(state: TrackerState, reason: RejectReason) =
        Transition(state.copy(rejected = state.rejected + (reason to (state.rejected[reason] ?: 0) + 1)))

    private fun onFix(state: TrackerState, s: GpsSample): Transition {
        // 1. Identity / cutoff: late callbacks from an old subscription or after Stop are ignored.
        if (state.stopped || s.generation != state.generation) return Transition(state)

        // 2. Shape and age. Rejections here never move the structural watermark.
        val shapeOk = s.latitude.isFinite() && s.longitude.isFinite() && s.accuracyM.isFinite() &&
            s.latitude in -90.0..90.0 && s.longitude in -180.0..180.0 && s.accuracyM > 0.0
        if (!shapeOk) return reject(state, RejectReason.SHAPE)
        val age = s.receivedElapsedNs - s.elapsedNs
        if (age < 0 || age > policy.maxSampleAgeNs) return reject(state, RejectReason.STALE_OR_FUTURE)
        if (state.lastStructuralNs != null && s.elapsedNs <= state.lastStructuralNs) {
            return reject(state, RejectReason.NON_MONOTONIC)
        }
        var st = state.copy(lastStructuralNs = s.elapsedNs)

        // 3. Quality. Mock breaks continuity and forces review; never accumulates.
        if (s.mock) {
            st = breakContinuity(st).copy(reviewRequired = true)
            return reject(st, RejectReason.MOCK)
        }
        if (s.accuracyM > policy.maxAccuracyM) return reject(st, RejectReason.ACCURACY)

        val speed = s.speedMps?.takeIf {
            it.isFinite() && it in 0.0..policy.maxSpeedMps &&
                s.speedAccuracyMps != null && s.speedAccuracyMps.isFinite() &&
                s.speedAccuracyMps in 0.0..policy.maxSpeedAccuracyMps
        }
        val fix = QualifiedFix(GeoPoint(s.latitude, s.longitude), s.elapsedNs, s.accuracyM, speed)

        // First qualified fix starts the trip clock (guard on startElapsedNs, never lastQualified).
        if (st.startElapsedNs == null) {
            st = st.copy(startElapsedNs = s.elapsedNs, gpsWeak = false, liveSpeedMps = speed)
            return seed(st, fix).let { Transition(it.copy(lastCheckpointNs = s.elapsedNs), listOf(checkpoint(it, s.elapsedNs))) }
        }

        // 4. Gap: > limit or explicit loss -> close gap, reseed, add no distance across it.
        val lastNs = st.lastQualifiedNs!!
        if (st.continuityBroken || s.elapsedNs - lastNs > policy.gapLimitNs) {
            val gapStart = st.openGapStartNs ?: lastNs
            st = st.copy(
                closedGapNs = st.closedGapNs + (s.elapsedNs - gapStart),
                openGapStartNs = null,
                continuityBroken = false,
                gpsWeak = false,
                liveSpeedMps = speed,
            )
            st = seed(st, fix)
            return Transition(st.copy(lastCheckpointNs = s.elapsedNs), listOf(checkpoint(st, s.elapsedNs)))
        }

        // 5. Jump gate against last qualified fix and the segment anchor.
        val prev = st.lastQualified!!
        if (implausible(prev, fix) || st.anchor?.let { implausible(it, fix) } == true) {
            return reject(st, RejectReason.JUMP)
        }

        // 6. Motion classification and segment commit (§5.3).
        val window = (st.window + fix).takeLast(3)
        st = st.copy(
            acceptedPoints = st.acceptedPoints + 1,
            lastQualifiedNs = s.elapsedNs,
            gpsWeak = false,
            liveSpeedMps = speed,
        ).copy(lastQualified = fix, window = window)

        st = when {
            stationaryEvidence(window) -> st.copy(motion = MotionState.STATIONARY).copy(anchor = fix)
            movingEvidence(window) && st.motion != MotionState.MOVING ->
                st.copy(motion = MotionState.MOVING).copy(anchor = fix) // seed, no backfill
            st.motion == MotionState.MOVING -> commitSegment(st, fix)
            else -> st.copy(anchor = fix) // uncertain while not moving: freeze
        }

        // 7. Peak only from moving, or low speed while stationary; held until motion is confirmed.
        if (speed != null && (st.motion == MotionState.MOVING ||
                (st.motion == MotionState.STATIONARY && speed <= policy.stationarySpeedMps))
        ) {
            st = st.copy(peakSpeedMps = max(st.peakSpeedMps ?: 0.0, speed))
        }

        return checkpointIfDue(st, s.elapsedNs)
    }

    private fun commitSegment(st: TrackerState, fix: QualifiedFix): TrackerState {
        val anchor = st.anchor ?: return st.copy(anchor = fix)
        val seg = geodesic.meters(anchor.point, fix.point)
        if (!seg.isFinite() || seg < 0.0) return st.copy(anchor = fix)
        val fast = fix.speedMps != null && fix.speedMps >= policy.movingSpeedMps
        val deadband = max(3.0, 0.5 * combined(anchor, fix))
        return when {
            fast || seg > deadband -> st.copy(
                distanceAccumulatorM = st.distanceAccumulatorM + seg,
                positiveSegments = st.positiveSegments + if (seg > 0.0) 1 else 0,
            ).copy(anchor = fix)
            fix.elapsedNs - anchor.elapsedNs > policy.deadbandHoldNs -> st.copy(anchor = fix) // reset, no invented distance
            else -> st // hold anchor to collect net displacement
        }
    }

    private fun stationaryEvidence(w: List<QualifiedFix>): Boolean {
        if (w.size < 3 || w.any { it.speedMps == null || it.speedMps > policy.stationarySpeedMps }) return false
        var spread = 0.0
        var rMax = 0.0
        for (i in w.indices) for (j in i + 1 until w.size) {
            spread = max(spread, geodesic.meters(w[i].point, w[j].point))
            rMax = max(rMax, combined(w[i], w[j]))
        }
        return spread <= max(3.0, rMax)
    }

    private fun movingEvidence(w: List<QualifiedFix>): Boolean {
        val lastTwo = w.takeLast(2)
        if (lastTwo.size == 2 && lastTwo.all { it.speedMps != null && it.speedMps >= policy.movingSpeedMps }) return true
        if (w.size < 3) return false
        val net = geodesic.meters(w.first().point, w.last().point)
        val dtS = (w.last().elapsedNs - w.first().elapsedNs).toDouble() / NS
        return dtS > 0 && net > max(5.0, combined(w.first(), w.last())) && net / dtS >= policy.stationarySpeedMps
    }

    private fun implausible(a: QualifiedFix, b: QualifiedFix): Boolean {
        val dtS = (b.elapsedNs - a.elapsedNs).toDouble() / NS
        val d = geodesic.meters(a.point, b.point)
        return !d.isFinite() || dtS <= 0 || d / dtS > policy.maxSpeedMps
    }

    private fun combined(a: QualifiedFix, b: QualifiedFix) = sqrt(a.accuracyM * a.accuracyM + b.accuracyM * b.accuracyM)

    private fun seed(st: TrackerState, fix: QualifiedFix) = st.copy(
        motion = MotionState.UNKNOWN,
        acceptedPoints = st.acceptedPoints + 1,
        lastQualifiedNs = fix.elapsedNs,
    ).copy(lastQualified = fix, anchor = fix, window = listOf(fix))

    private fun breakContinuity(st: TrackerState): TrackerState {
        if (st.startElapsedNs == null) return st // waiting time before the first fix is not a gap
        return st.copy(
            continuityBroken = true,
            openGapStartNs = st.openGapStartNs ?: st.lastQualifiedNs ?: st.startElapsedNs,
            motion = MotionState.UNKNOWN,
            liveSpeedMps = null,
        ).copy(anchor = null, window = emptyList())
    }

    private fun onContinuityLost(state: TrackerState, elapsedNs: Long): Transition {
        if (state.stopped || state.startElapsedNs == null) return Transition(state)
        val st = breakContinuity(state)
        return Transition(st.copy(lastCheckpointNs = elapsedNs), listOf(checkpoint(st, elapsedNs)))
    }

    private fun onTick(state: TrackerState, elapsedNs: Long): Transition {
        if (state.stopped || state.startElapsedNs == null) return Transition(state)
        val since = elapsedNs - (state.lastQualifiedNs ?: state.startElapsedNs)
        var st = state
        if (since > policy.weakAfterNs) st = st.copy(gpsWeak = true, liveSpeedMps = null)
        if (since > policy.gapLimitNs && st.openGapStartNs == null) st = st.copy(openGapStartNs = st.lastQualifiedNs)
        return checkpointIfDue(st, elapsedNs)
    }

    private fun onStop(state: TrackerState, cutoffNs: Long, interrupted: Boolean): Transition {
        if (state.stopped) return Transition(state) // double stop: exactly one Finish
        val stopped = state.copy(stopped = true)
        val start = state.startElapsedNs
            ?: return Transition(stopped, listOf(EngineEffect.Finish(invalid(state, null))))

        val cutoff = max(cutoffNs, state.lastQualifiedNs ?: start)
        val durationNs = cutoff - start
        val tailStart = state.openGapStartNs ?: state.lastQualifiedNs ?: start
        val tailNs = cutoff - tailStart
        val tailIsGap = state.openGapStartNs != null || state.continuityBroken || tailNs > policy.gapLimitNs
        val gapNs = min(state.closedGapNs + if (tailIsGap) tailNs else 0L, durationNs)

        val durationS = (durationNs / NS).toInt()
        val distanceM = floor(state.distanceAccumulatorM + 0.5).toLong()
        val valid = state.positiveSegments > 0 && state.acceptedPoints >= 2 &&
            distanceM in 1..2_000_000 && durationS >= 1 && durationS <= 86_400
        val quality = when {
            !valid -> TripFinalQuality.INVALID
            interrupted || state.reviewRequired || gapNs * 10 > durationNs -> TripFinalQuality.PARTIAL
            else -> TripFinalQuality.GOOD
        }
        val result = TripFinal(
            quality = quality,
            startElapsedNs = start,
            durationS = durationS,
            distanceM = if (valid) distanceM.toInt() else 0,
            peakKmh = state.peakSpeedMps?.let { floor(it * 3.6 * 100 + 0.5) / 100 },
            acceptedPoints = state.acceptedPoints,
            gapS = (gapNs / NS).toInt(),
            reviewRequired = quality == TripFinalQuality.PARTIAL,
        )
        return Transition(stopped, listOf(EngineEffect.Finish(result)))
    }

    private fun invalid(state: TrackerState, start: Long?) = TripFinal(
        TripFinalQuality.INVALID, start, 0, 0, null, state.acceptedPoints, 0, false,
    )

    private fun checkpoint(st: TrackerState, elapsedNs: Long) = EngineEffect.Checkpoint(st.toCheckpoint(elapsedNs))

    private fun checkpointIfDue(st: TrackerState, elapsedNs: Long): Transition {
        val last = st.lastCheckpointNs
        if (last != null && elapsedNs - last < policy.checkpointEveryNs) return Transition(st)
        return Transition(st.copy(lastCheckpointNs = elapsedNs), listOf(checkpoint(st, elapsedNs)))
    }
}
