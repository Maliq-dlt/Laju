package id.laju.preview

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import id.laju.core.data.*
import id.laju.core.database.*
import id.laju.core.domain.tracking.*
import id.laju.core.model.ServiceDraftInput
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.UUID

// Run only in the Android test APK. Every run creates two isolated, disposable Room files.
class RoomIntegrationRunner : Instrumentation() {
    private var samples: Bundle? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        samples = arguments?.takeIf { it.getString("action") == "seedTestGarage" }
        start()
    }

    override fun onStart() {
        samples?.let {
            waitForIdleSync() // Wait for LajuApp.onCreate to restore the authenticated test session.
            val (code, result) = SampleGarageRunner(targetContext, it).run()
            finish(code, result)
            return
        }
        val a = UUID.randomUUID().toString()
        val b = UUID.randomUUID().toString()
        val result = Bundle()
        val ok = runCatching {
            runBlocking { withTimeout(30000) { exercise(a,b) } }
        }
        for (id in listOf(a,b)) targetContext.deleteDatabase(LajuDatabase.fileNameFor(id))
        result.putString("stream", ok.exceptionOrNull()?.let { "FAIL " + it.stackTraceToString().take(1300) }
            ?: "PASS Room U04 U08 U16 U43 U52; 998 + 2 km, single trip, single reminder, draft after reopen")
        finish(if (ok.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,result)
    }

    private suspend fun exercise(a: String, b: String) {
        val id = UUID.randomUUID().toString()
        val source = UUID.randomUUID().toString()
        val cycle = UUID.randomUUID().toString()
        val snap = VehicleSnapshotEntity(id,"MOTOR","Yamaha NMAX 155",1,1,998000,
            UUID.randomUUID().toString(),900000,"2026-12-14T01:00:00Z",source,cycle,1000000,null,0)
        val other = snap.copy(vehicleId = UUID.randomUUID().toString(),type = "CAR",alias = "Toyota Innova Zenix",
            activeCycleId = null,dueM = null)
        var db = LajuDatabase.open(targetContext,a)
        val env = object : SyncEnvironment {
            override val apiBaseUrl = "https://example.invalid"
            override val apiKey: String? = null
            override fun accessTokenFor(ownerId: String): String? = null
            override fun isSignedIn(ownerId: String) = false
            override fun database(ownerId: String): LajuDatabase { check(ownerId == a); return db }
            override fun requestSync(ownerId: String) = error("Offline test")
        }
        try {
            db.snapshots().applyIfNewer(snap)
            db.snapshots().applyIfNewer(other)
            val store = LocalTripStore(db)
            val repo = AccountRepository(env,a)
            check(repo.fleet().first().single { it.live?.id == id }.left == 2000L)
            check(store.start(id,1,0) == LocalTripStore.StartResult.NotThisDevicesSource)
            store.confirmDeviceSource(id,source)
            val row = (store.start(id,1,0) as LocalTripStore.StartResult.Started).session
            check(store.start(id,2,0) == LocalTripStore.StartResult.SessionAlreadyOpen)
            val trip = TripFinal(TripFinalQuality.GOOD,1L,180,2000,48.0,180,0,false)
            check(store.finish(row,trip,Instant.parse("2026-12-15T01:00:00Z")) == LocalTripStore.FinishResult.Committed)
            val input = ServiceDraftInput(id,1000000,"2026-12-15T02:00:00Z","2026-12-15","Ganti oli")
            check(repo.save(input,cycle) is CloudCommands.DraftResult.Saved)
            check(repo.save(input,cycle) is CloudCommands.DraftResult.AlreadyOpen)
            db.close()
            db = LajuDatabase.open(targetContext,a)
            val reopened = AccountRepository(env,a)
            val fleet = reopened.fleet().first()
            val motor = fleet.single { it.live?.id == id }
            check(motor.estimate == 1000000L && motor.official == 998000L && motor.due && motor.events.size == 1)
            val link = requireNotNull(motor.live)
            check(link.cycle == cycle && motor.draft?.job == "Ganti oli")
            check(reopened.commands.commitServiceDraft(link.draft!!.serviceId) == CloudCommands.Result.PendingTripsFirst)
            check(fleet.single { it.live?.id == other.vehicleId }.estimate == 998000L)
            val rows = db.backup().exportData()
            check(rows.reminders.size == 1 && rows.outbox.size == 1)
            val isolated = LajuDatabase.open(targetContext,b)
            try { check(isolated.backup().exportData().vehicles.isEmpty()) } finally { isolated.close() }
        } finally { db.close() }
    }
}
