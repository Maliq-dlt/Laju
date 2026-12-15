package id.laju.preview

import com.sun.net.httpserver.HttpServer
import id.laju.core.auth.AuthResult
import id.laju.core.auth.GoTrueClient
import id.laju.core.model.*
import id.laju.core.network.LajuApiClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

// Client contract only. No Supabase credentials, external network or real vehicle data.
class ApiContractTest {
    private data class Request(val path: String, val method: String, val body: String,
        val key: String?, val auth: String?, val apiKey: String?)

    @Test fun loginCreateRetryReadAndRejectedSession() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val requests = CopyOnWriteArrayList<Request>()
        val owner = "00000000-0000-4000-8000-000000000001"
        val input = CreateVehicleCommand(VehicleType.MOTOR,"Yamaha NMAX 155",998000,"2026-12-14T01:00:00Z")
        val snapshot = """{"vehicle_id":"${input.vehicleId}","type":"MOTOR","alias":"Yamaha NMAX 155",
            "version":1,"event_seq":1,"estimate_m":998000,"anchor_id":"${input.anchorId}","anchor_panel_m":998000,
            "anchor_seq":1,"anchor_effective_at":"2026-12-14T01:00:00Z","active_source_id":"${input.sourceId}",
            "cycle":null,"reminder_state":"NONE"}"""
        server.createContext("/") { e ->
            val h = e.requestHeaders
            requests.add(Request(e.requestURI.toString(),e.requestMethod,e.requestBody.bufferedReader().use { it.readText() },
                h.getFirst("Idempotency-Key"),h.getFirst("Authorization"),h.getFirst("apikey")))
            val (status,body) = when (requests.size) {
                1 -> 200 to """{"access_token":"fixture","refresh_token":"fixture-refresh","expires_in":1800,"user":{"id":"$owner"}}"""
                2 -> 503 to """{"error":{"code":"UNAVAILABLE","retryable":true}}"""
                3 -> 200 to """{"result":"ACCEPTED","applied_version":1}"""
                4 -> 200 to """{"items":[$snapshot],"next_cursor":null}"""
                5 -> 200 to """{"snapshot":$snapshot}"""
                6 -> 409 to """{"error":{"code":"STALE_VERSION","retryable":false}}"""
                else -> 401 to """{"error":{"code":"AUTH_REQUIRED","retryable":false}}"""
            }
            val bytes = body.toByteArray()
            e.sendResponseHeaders(status,bytes.size.toLong())
            e.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:" + server.address.port
            val auth = GoTrueClient(url,"public-test")
            val signed = auth.signIn("demo@example.invalid","fixture") as AuthResult.Ok
            val api = LajuApiClient("$url/functions/v1/api-v1",{ signed.tokens.accessToken },"public-test")
            assertTrue((api.createVehicle(input) as ApiOutcome.Failure).error.retryable)
            assertTrue(api.createVehicle(input) is ApiOutcome.Success)
            val actual = (api.listVehicles() as ApiOutcome.Success).data.items.single()
            assertEquals(input.initialPanelM,actual.estimateM)
            assertEquals(input.vehicleId,actual.vehicleId)
            assertEquals(actual,(api.getVehicle(input.vehicleId) as ApiOutcome.Success).data)
            val schedule = CreateScheduleCommand(actual.vehicleId,actual.version,ScheduleMode.DISTANCE,
                servicePanelM = 900000, intervalM = 100000)
            assertEquals(409,(api.createSchedule(schedule) as ApiOutcome.Failure).error.httpStatus)
            assertEquals(401,(api.listServices(actual.vehicleId) as ApiOutcome.Failure).error.httpStatus)
            assertEquals("/auth/v1/token?grant_type=password",requests.first().path)
            assertTrue(requests.all { it.apiKey == "public-test" })
            assertTrue(requests.drop(1).all { it.auth == "Bearer fixture" && it.path.startsWith("/functions/v1/api-v1/v1/vehicles") })
            assertEquals(requests[1],requests[2])
            assertEquals(input.idempotencyKey,requests[2].key)
            assertFalse(JSONObject(requests[2].body).has("owner_id"))
            assertEquals(100000,JSONObject(requests[5].body).getInt("interval_m"))
        } finally { server.stop(0) }
    }
}
