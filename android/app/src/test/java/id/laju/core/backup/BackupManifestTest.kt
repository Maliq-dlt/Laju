package id.laju.core.backup

import id.laju.core.database.OutboxEntity
import id.laju.core.database.ReminderLocalEntity
import id.laju.core.database.TripLocalEntity
import id.laju.core.database.VehicleSnapshotEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class BackupManifestTest {
    private val owner = "11111111-1111-4111-8111-111111111111"
    private val vehicle = "3c496636-0c5e-4fdc-975d-5d343994e788"
    private val now = 1_800_000_000_000L
    private fun body(id: String, m: Int) =
        """{"trip_id":"$id","source_id":"99d93358-b5a4-47df-bec4-8be897e32a52","cycle_id":null,"anchor_id":"36a3e09d-076c-4599-9cf4-f85f9b681c73","started_at":"2026-12-14T01:00:00Z","ended_at":"2026-12-14T01:03:00Z","duration_s":180,"distance_m":$m,"peak_kmh":48.00,"accepted_points":181,"gap_s":0,"quality":"GOOD","filter_version":"gps-1"}"""

    private val sent = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val pending = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val manifest = BackupManifest(
        exportId = "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
        createdAtUtc = "2026-12-15T00:00:00Z",
        ownerId = owner,
        appVersion = "0.1",
        vehicles = listOf(
            VehicleSnapshotEntity(vehicle, "MOTOR", "Motor", 3, 2, 998_000, "36a3e09d-076c-4599-9cf4-f85f9b681c73", 998_000,
                "2026-12-01T00:00:00Z", "99d93358-b5a4-47df-bec4-8be897e32a52", null, null, null, now),
        ),
        trips = listOf(
            TripLocalEntity(sent, vehicle, body(sent, 1_000), 1_000, "GOOD", "DONE", appliedSeq = 2, createdAtMs = 1),
            TripLocalEntity(pending, vehicle, body(pending, 2_000), 2_000, "GOOD", "PENDING", createdAtMs = 2),
        ),
        outbox = listOf(
            OutboxEntity(pending, vehicle, "SUBMIT_TRIP", body(pending, 2_000), "dddddddd-dddd-4ddd-8ddd-dddddddddddd", "PENDING", createdAtMs = 2),
        ),
        reminders = listOf(ReminderLocalEntity(vehicle, "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", true, null, 3)),
    )
    private val json = BackupManifestCodec.encode(manifest)

    @Test fun roundTrip_preservesIdsAndFrozenBodies() {
        val restoredQueue = manifest.outbox.map { it.copy(lastError = BackupManifestCodec.RESTORED_UNVERIFIED) }
        assertEquals(manifest.copy(outbox = restoredQueue), BackupManifestCodec.decode(json, owner, now))
    }

    @Test fun rejects_otherOwner_unknownField_brokenReferences() {
        invalid { BackupManifestCodec.decode(json, "22222222-2222-4222-8222-222222222222", now) }
        invalid { BackupManifestCodec.decode(JSONObject(json).put("token", "x").toString(), owner, now) }
        invalid { BackupManifestCodec.decode(json.replace(body(pending, 2_000).let(JSONObject::quote).drop(1).dropLast(1), "{}"), owner, now) }
        val outboxWithoutTrip = JSONObject(json).apply { getJSONArray("trips").remove(1) }
        invalid { BackupManifestCodec.decode(outboxWithoutTrip.toString(), owner, now) }
        val pendingWithoutQueue = JSONObject(json).apply { getJSONArray("outbox").remove(0) }
        invalid { BackupManifestCodec.decode(pendingWithoutQueue.toString(), owner, now) }
        val floatDistance = JSONObject(json).apply { getJSONArray("trips").getJSONObject(0).put("distance_m", 1000.5) }
        invalid { BackupManifestCodec.decode(floatDistance.toString(), owner, now) }
        invalid { BackupManifestCodec.decode("not json", owner, now) }
    }

    @Test fun restorePlan_cleanDevice_thenTwice_thenConflict() {
        val first = RestorePlan.plan(manifest, emptyMap(), emptyMap())
        assertEquals(RestorePlan.Summary(newTrips = 2, duplicateTrips = 0, conflictTrips = 0, queuedForSync = 1), first.summary)

        val afterFirst = manifest.trips.associate { it.tripId to it.canonicalBody }
        val keys = manifest.outbox.associate { it.eventId to it.idempotencyKey }
        assertEquals(RestorePlan.Summary(0, 2, 0, 0), RestorePlan.plan(manifest, afterFirst, keys).summary)

        val divergent = mapOf(sent to body(sent, 999)) // same identity, different content: never overwrite
        val plan = RestorePlan.plan(manifest, divergent, emptyMap())
        assertEquals(listOf(sent), plan.conflictTripIds)
        assertEquals(listOf(pending), plan.newTrips.map { it.tripId })
    }

    @Test fun restorePlan_unsentTripWhoseKeyIsTaken_isHeldAsConflict() {
        val plan = RestorePlan.plan(manifest, emptyMap(), mapOf("ffffffff-ffff-4fff-8fff-ffffffffffff" to "dddddddd-dddd-4ddd-8ddd-dddddddddddd"))
        assertEquals(listOf(pending), plan.conflictTripIds)
        assertEquals(listOf(sent), plan.newTrips.map { it.tripId })
    }

    @Test fun csv_hasHeaderAndOneRowPerTrip() {
        val lines = BackupManifestCodec.tripsCsv(manifest.trips).trim().lines()
        assertEquals(3, lines.size)
        assertEquals("$sent,$vehicle,2026-12-14T01:00:00Z,2026-12-14T01:03:00Z,180,1000,48.00,GOOD,DONE", lines[1])
    }

    private fun invalid(block: () -> Unit) {
        try {
            block()
            fail("expected INVALID_CONTENT")
        } catch (e: BackupException) {
            assertEquals(BackupException.Reason.INVALID_CONTENT, e.reason)
        }
    }
}
