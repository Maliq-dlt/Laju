package id.laju.preview

import org.junit.Assert.*
import org.junit.Test
import id.laju.core.database.*
import id.laju.core.model.*

class AccountProjectionTest {
    private val motor = VehicleSnapshotEntity("m","MOTOR","NMAX",2,5,998000,"a",900000,
        "2026-12-14T01:00:00Z","s","c",1000000,null,0)
    private fun trip(status: String, seq: Long?) = TripLocalEntity("t","m",
        """{"duration_s":180,"started_at":"2026-12-14T01:00:00Z"}""",2000,"GOOD",status,seq,null,0)
    @Test fun serviceAndRejectedTripsDoNotCountAsTravel() {
        val events = listOf(Item(Category.TRIP, true, 2000), Item(Category.SERVICE, true, 1000000),
            Item(Category.TRIP, false, 150, failed = true))
        assertEquals(1, events.count { it.countsAsTrip })
    }

    @Test fun timestampsStayWithinApiPrecision() {
        val instant = java.time.Instant.parse("2026-12-14T01:00:00.123456789Z")
        assertEquals("2026-12-14T01:00:00.123Z", observationTime(instant))
    }
    @Test fun decimalKmIsExact() {
        assertEquals(1234567L, parseKm("1234,567"))
        assertEquals(0L,parseKm("0"))
        listOf("0.5","-2","1,0001","1e5","10000000,001","").forEach { assertNull(parseKm(it)) }
    }
    @Test fun garageUsesProjectionAndIdentityNotOrder() {
        val local = project(motor,2000,null,null,"s",emptyList(),listOf(trip("PENDING",null)))
        assertEquals(1000000L,local.estimate)
        assertEquals(998000L,local.official)
        assertTrue(local.due)
        assertEquals(180,local.events.single().seconds)
        val official = project(motor.copy(eventSeq=6,estimateM=1000000),0,null,null,"s",
            local.events.map { it.copy(synced=true) },listOf(trip("DONE",6)))
        assertEquals(1000000L,official.estimate)
        assertEquals(1,official.events.size)
        assertTrue(official.waiting.isEmpty())
        val car = project(motor.copy(vehicleId="b",type="CAR",alias="Innova",activeCycleId=null,dueM=null),
            0,null,null,null,emptyList(),emptyList())
        assertFalse(car.due)
        assertFalse(car.live!!.writer)
        val ui=PreviewState(garage=listOf(local,car),index=1,historyIndex=0)
        val next=ui.rebind(listOf(car,local))
        assertEquals("b",next.v.live!!.id)
        assertEquals("m",next.historyVehicle.live!!.id)
    }
    @Test fun timeOnlyDoesNotInventDistanceOrDeadline() {
        val v=project(motor.copy(dueM=null,dueDate="2001-01-01",cycleZone="Asia/Jakarta"),
            0,null,null,null,emptyList(),emptyList())
        assertTrue(v.due)
        assertNull(v.left)
        assertEquals("2001-01-01",v.deadline.toString())
    }
}
