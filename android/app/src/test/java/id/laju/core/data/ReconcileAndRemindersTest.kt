package id.laju.core.data

import id.laju.core.domain.OdometerMath
import id.laju.core.model.ServiceDraftInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ReconcileAndRemindersTest {
    private fun body(cycle: String?, peak: String, quality: String, gap: Int) =
        """{"trip_id":"bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb","source_id":"99d93358-b5a4-47df-bec4-8be897e32a52",""" +
            """"cycle_id":${cycle?.let { "\"$it\"" } ?: "null"},"anchor_id":"36a3e09d-076c-4599-9cf4-f85f9b681c73",""" +
            """"started_at":"2026-12-14T01:00:00Z","ended_at":"2026-12-14T01:03:00Z","duration_s":180,"distance_m":2000,""" +
            """"peak_kmh":$peak,"accepted_points":181,"gap_s":$gap,"quality":"$quality","filter_version":"gps-1"}"""

    /** Expected values printed by supabase/functions/_shared/validation.ts sha256Hex (Deno 2.9.9). */
    @Test fun payloadHash_matchesServerImplementation() {
        assertEquals(
            "d7cfb346c9c0d12e1c942e090740a6078845331a22a4537d420e93b6b981ae86",
            TripPayloadHash.of(body(null, "48.00", "GOOD", 0)),
        )
        assertEquals(
            "62a6b50f11e7a7aa22acc8b152930dca0da3ff9d79cc7c1f41db3e9ea807697b",
            TripPayloadHash.of(body("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", "47.35", "PARTIAL", 12)),
        )
        assertEquals(
            "61e7f11483a9a2f07016d8c7c239ba8deb443e845feeaa14b6218e8b84d67356",
            TripPayloadHash.of(body(null, "null", "GOOD", 0)),
        )
    }

    @Test fun payloadHash_changesWithContent() {
        val a = TripPayloadHash.of(body(null, "48.00", "GOOD", 0))
        assertFalse(a == TripPayloadHash.of(body(null, "48.01", "GOOD", 0)))
    }

    @Test fun timeDue_usesCycleZoneMidnight() {
        val ms = { iso: String -> Instant.parse(iso).toEpochMilli() }
        // 2026-12-15 starts at 17:00Z the day before in Asia/Jakarta (UTC+7).
        assertFalse(OdometerMath.isTimeDue("2026-12-15", "Asia/Jakarta", ms("2026-12-14T16:59:59Z")))
        assertTrue(OdometerMath.isTimeDue("2026-12-15", "Asia/Jakarta", ms("2026-12-14T17:00:00Z")))
        assertTrue(OdometerMath.isTimeDue("2026-12-15", "Asia/Jakarta", ms("2027-03-01T00:00:00Z")))
        assertFalse(OdometerMath.isTimeDue("2026-12-15", "UTC", ms("2026-12-14T17:00:00Z")))
        assertFalse(OdometerMath.isTimeDue("2026-12-15", "Not/AZone", ms("2027-01-01T00:00:00Z")))
        assertFalse(OdometerMath.isTimeDue(null, "Asia/Jakarta", ms("2027-01-01T00:00:00Z")))
        assertFalse(OdometerMath.isTimeDue("2026-02-31", "Asia/Jakarta", ms("2027-01-01T00:00:00Z")))
    }

    @Test fun serviceDraftInput_rejectsOutOfContractValues() {
        val ok = ServiceDraftInput("3c496636-0c5e-4fdc-975d-5d343994e788", 1_000_000, "2026-12-15T02:00:00Z", "2026-12-15", "Ganti oli")
        assertEquals("Ganti oli", ok.workType)
        listOf<() -> Unit>(
            { ok.copy(workType = " ") },
            { ok.copy(panelM = -1) },
            { ok.copy(serviceDate = "2026-13-01") },
            { ok.copy(observedAtUtc = "kemarin") },
            { ok.copy(nextIntervalMonths = 0) },
            { ok.copy(notes = "x".repeat(1001)) },
        ).forEach { build ->
            try {
                build()
                error("accepted invalid draft")
            } catch (_: IllegalArgumentException) {
            } catch (_: java.time.DateTimeException) {
            }
        }
    }
}
