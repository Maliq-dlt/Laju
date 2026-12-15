package id.laju.preview

import android.app.Activity
import android.content.Context
import android.os.Bundle
import id.laju.app.LajuApp
import id.laju.core.auth.AuthState
import id.laju.core.data.CloudCommands
import id.laju.core.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.UUID

// Test APK only. The operator must explicitly identify both the test origin and the
// already signed-in test user. No session token, password or privileged account is accepted.
internal class SampleGarageRunner(private val targetContext: Context, private val args: Bundle) {
    fun run(): Pair<Int, Bundle> {
        val result = runCatching {
            runBlocking(Dispatchers.IO) { withTimeout(90000) { seed() } }
        }
        val message = if (result.isSuccess) "PASS dua kendaraan dan dua jadwal terverifikasi"
            else {
                val problem = result.exceptionOrNull()
                val line = problem?.stackTrace?.firstOrNull { it.fileName == "SampleGarageRunner.kt" }?.lineNumber
                "STOP ${problem?.javaClass?.simpleName} (langkah $line). Periksa akun, proyek, garasi dan koneksi."
            }
        return Pair(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream", message) })
    }

    private data class Sample(val type: VehicleType, val name: String, val meter: Long, val last: Long, val interval: Long)

    private suspend fun seed() {
        val sessions = checkNotNull((targetContext.applicationContext as LajuApp).session)
        val owner = (sessions.state.value as AuthState.SignedIn).ownerId
        check(args.getString("testOwner") == owner)
        check(sessions.isSignedIn(owner))
        check(args.getString("testOrigin") + "/functions/v1/api-v1" == sessions.apiBaseUrl)
        val cloud = CloudCommands(sessions, owner)
        val me = cloud.read { getAccount() }.value()
        check(me.ownerId == owner && me.accountStatus == AccountStatus.ACTIVE)
        val samples = listOf(
            Sample(VehicleType.CAR, "Toyota Innova Zenix", 18752000, 17000000, 3000000),
            Sample(VehicleType.MOTOR, "Yamaha NMAX 155", 998000, 900000, 100000),
        ).associateBy { UUID.nameUUIDFromBytes("strive-test-v1/$owner/${it.type}".toByteArray()).toString() }
        val existing = cloud.read { listVehicles() }.value()
        // Resume an interrupted setup only when every existing row belongs to this fixture.
        check(existing.nextCursor == null && existing.items.all { it.vehicleId in samples })
        for ((id, sample) in samples) {
            if (existing.items.none { it.vehicleId == id }) {
                val command = CreateVehicleCommand(sample.type, sample.name, sample.meter,
                    me.serverTimeUtc, vehicleId = id, sourceLabel = "Strive uji")
                check(cloud.createVehicle(command) is CloudCommands.Result.Done)
            }
            val row = cloud.read { getVehicle(id) }.value()
            check(row.type == sample.type && row.alias == sample.name && row.estimateM == sample.meter)
            if (row.cycle == null) {
                check(row.version == 1L)
                val schedule = CreateScheduleCommand(id, row.version, ScheduleMode.DISTANCE,
                    servicePanelM = sample.last, intervalM = sample.interval,
                    reference = "Strive uji", referenceKind = ReferenceKind.SIMULATION)
                check(cloud.createSchedule(schedule) is CloudCommands.Result.Done)
            }
        }
        val saved = cloud.read { listVehicles() }.value()
        check(saved.nextCursor == null && saved.items.size == 2)
        for ((id, sample) in samples) {
            val row = saved.items.single { it.vehicleId == id }
            check(row.cycle?.referenceKind == ReferenceKind.SIMULATION)
            check(row.cycle.intervalM == sample.interval && row.dueM == sample.last + sample.interval)
            check(row.estimateM == sample.meter && row.remainingM == row.dueM - sample.meter)
        }
    }

    private fun <T> ApiOutcome<T>.value() = (this as ApiOutcome.Success).data
}
