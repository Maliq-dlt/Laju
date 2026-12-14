package id.laju.app

import android.app.Application
import android.util.Log
import id.laju.BuildConfig
import id.laju.core.auth.AuthState
import id.laju.core.auth.GoTrueClient
import id.laju.core.auth.SessionManager
import id.laju.core.data.LajuRuntime
import id.laju.core.data.LocalTripStore
import id.laju.core.data.SessionRecovery
import id.laju.core.domain.tracking.Gps1Reducer
import id.laju.core.location.AndroidGeodesic
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Composition root (ARCHITECTURE §5: app owns wiring). Backend endpoints come from Gradle properties
 * `laju.supabaseUrl` / `laju.supabasePublishableKey` (never committed). Without them the app runs local-only.
 */
class LajuApp : Application() {
    var session: SessionManager? = null
        private set

    /**
     * Process-wide scope for short start-up housekeeping; never for GPS (that is the foreground service).
     * A failure here must not crash every app start: it is logged (no data) and retried by the recorder,
     * which runs the same recovery before each Start.
     */
    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.w("LAJU", "start-up housekeeping failed: ${e.javaClass.simpleName}")
        },
    )

    override fun onCreate() {
        super.onCreate()
        val url = BuildConfig.SUPABASE_URL
        val key = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        if (url.isBlank() || key.isBlank()) return
        val manager = SessionManager(
            context = this,
            auth = GoTrueClient(url, key),
            apiBaseUrl = url.trimEnd('/') + "/functions/v1/api-v1",
            apiKey = key,
        )
        manager.restore()
        session = manager
        LajuRuntime.sync = manager

        // F05/F07 on every app start, offline too: a trip left by a dead process becomes a review item, and
        // reminders whose date has arrived appear without waiting for the network.
        val owner = when (val s = manager.state.value) {
            is AuthState.SignedIn -> s.ownerId
            is AuthState.SignInRequired -> s.ownerId
            AuthState.SignedOut -> null
        } ?: return
        appScope.launch {
            val store = LocalTripStore(manager.database(owner))
            SessionRecovery.recover(owner, store, Gps1Reducer(AndroidGeodesic), onlyOnce = true)
            store.refreshTimeReminders()
        }
    }
}
