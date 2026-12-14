package id.laju.core.data

import id.laju.core.domain.tracking.TripFinal
import id.laju.core.domain.tracking.TripFinalQuality
import id.laju.core.model.ApiErrorEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OutboxAndPayloadTest {
    private fun err(status: Int, code: String = "X", retryAfter: Int? = null) =
        ApiErrorEnvelope(status, code, "k", status >= 500, "r", retryAfter)

    @Test fun authFailures_holdQueue_withoutConsumingAttempts() {
        val d = OutboxPolicy.onFailure(err(401, "AUTH_REQUIRED"), attempts = 3, nowMs = 0, jitter01 = 0.0)
        assertEquals(OutboxState.HOLD_AUTH, d.state)
        assertFalse(d.countsAsAttempt)
    }

    @Test fun staleOrMismatch_isConflict_neverRetried() {
        listOf("STALE_ANCHOR", "STALE_CYCLE", "SOURCE_REVOKED", "OVERLAP", "IDEMPOTENCY_MISMATCH", "EVENT_MISMATCH").forEach {
            assertEquals(OutboxState.CONFLICT, OutboxPolicy.onFailure(err(409, it), 0, 0, 0.0).state)
        }
    }

    @Test fun validation_isRejected() {
        assertEquals(OutboxState.REJECTED, OutboxPolicy.onFailure(err(422, "IMPLAUSIBLE_SPEED"), 0, 0, 0.0).state)
    }

    @Test fun transient_backsOffExponentially_andHonoursRetryAfter() {
        val first = OutboxPolicy.onFailure(err(503), attempts = 0, nowMs = 1_000, jitter01 = 1.0)
        assertEquals(OutboxState.RETRY, first.state)
        assertEquals(1_000 + 30_000L, first.retryAtMs)
        assertEquals(60_000L, OutboxPolicy.backoffMs(attempts = 1, jitter01 = 1.0))
        assertEquals(OutboxPolicy.MAX_BACKOFF_MS, OutboxPolicy.backoffMs(attempts = 50, jitter01 = 1.0))
        val limited = OutboxPolicy.onFailure(err(429, "RATE_LIMITED", retryAfter = 600), 0, 0, 0.0)
        assertEquals(600_000L, limited.retryAtMs)
        val offline = OutboxPolicy.onFailure(err(0, "NETWORK_UNAVAILABLE"), 2, 0, 0.5)
        assertTrue(offline.retryAtMs!! in 60_000L..120_000L)
    }

    private val identity = SessionIdentity(
        tripId = "5264cfe6-7977-46b7-b9c6-18ff3fe48040",
        vehicleId = "3c496636-0c5e-4fdc-975d-5d343994e788",
        sourceId = "99d93358-b5a4-47df-bec4-8be897e32a52",
        cycleId = "c3a76da2-84ea-4c92-9bd0-380df62b4511",
        anchorId = "36a3e09d-076c-4599-9cf4-f85f9b681c73",
    )

    @Test fun canonicalPayload_matchesSharedFixture() {
        val final = TripFinal(TripFinalQuality.GOOD, 0, 180, 2_000, 48.0, 181, 0, false)
        val (summary, json) = CanonicalTripPayload.build(identity, final, Instant.parse("2026-12-14T01:00:00.700Z"))
        assertEquals("2026-12-14T01:03:00Z", summary.endedAtUtc)
        assertEquals(40.0, summary.averageKmh, 1e-9)
        assertEquals(
            "{\"trip_id\":\"5264cfe6-7977-46b7-b9c6-18ff3fe48040\",\"source_id\":\"99d93358-b5a4-47df-bec4-8be897e32a52\"," +
                "\"cycle_id\":\"c3a76da2-84ea-4c92-9bd0-380df62b4511\",\"anchor_id\":\"36a3e09d-076c-4599-9cf4-f85f9b681c73\"," +
                "\"started_at\":\"2026-12-14T01:00:00Z\",\"ended_at\":\"2026-12-14T01:03:00Z\",\"duration_s\":180," +
                "\"distance_m\":2000,\"peak_kmh\":48.00,\"accepted_points\":181,\"gap_s\":0,\"quality\":\"GOOD\"," +
                "\"filter_version\":\"gps-1\"}",
            json,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidTrip_neverBuildsPayload() {
        CanonicalTripPayload.build(identity, TripFinal(TripFinalQuality.INVALID, null, 0, 0, null, 0, 0, false), Instant.EPOCH)
    }
}
