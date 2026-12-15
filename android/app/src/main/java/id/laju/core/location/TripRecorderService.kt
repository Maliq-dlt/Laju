package id.laju.core.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import id.laju.BuildConfig
import id.laju.R
import id.laju.core.data.LajuRuntime
import id.laju.core.data.LocalTripStore
import id.laju.core.data.OutboxSyncWorker
import id.laju.core.data.SessionRecovery
import id.laju.core.database.TripSessionEntity
import id.laju.core.domain.tracking.EngineEffect
import id.laju.core.domain.tracking.EngineEvent
import id.laju.core.domain.tracking.GeodesicDistance
import id.laju.core.domain.tracking.Gps1Reducer
import id.laju.core.domain.tracking.GpsSample
import id.laju.core.domain.tracking.TrackerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/** Production geodesic (TRACKING_ENGINE §4.1): Android's WGS84 ellipsoid. The only active engine. */
val AndroidGeodesic = GeodesicDistance { a, b ->
    val out = FloatArray(1)
    Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, out)
    out[0].toDouble()
}

/** What the UI may observe. Official numbers only; any visual smoothing happens in the UI layer. */
data class RecorderSnapshot(
    val tripId: String? = null,
    val recording: Boolean = false,
    val waitingForFix: Boolean = false,
    val gpsWeak: Boolean = false,
    val distanceM: Double = 0.0,
    val elapsedNs: Long = 0,
    val liveSpeedMps: Double? = null,
    val lastOutcome: String? = null,
)

/**
 * The single foreground location service (ARCHITECTURE A-baseline, TRACKING_ENGINE §3). Start only from a
 * visible screen after the owner taps Start; manual stop. No WorkManager GPS loop, one active subscription.
 */
class TripRecorderService : Service() {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val engine = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + engine)

    // limitedParallelism alone lets events interleave at suspension points (checkpoint writes);
    // the fair mutex keeps reduce + effects of each event strictly in arrival order (TRACKING_ENGINE §3.1).
    private val order = Mutex()

    // Start and Stop run one at a time, so a Stop that arrives while Start is still in the database waits
    // for it and then ends that session (instead of stopping first and letting Start register GPS after).
    private val lifecycle = Mutex()
    private val reducer = Gps1Reducer(AndroidGeodesic)

    private var store: LocalTripStore? = null
    private var ownerId: String? = null
    private var session: TripSessionEntity? = null
    private var state: TrackerState? = null
    private var startedAtUtc: Instant? = null
    private var revision = 0L
    private var generation = 0L
    private var ticker: Job? = null
    @Volatile private var callback: LocationCallback? = null
    @Volatile private var nativeListener: LocationListener? = null
    private var failure: String? = null
    private var checkpointFailed = false
    private val manager by lazy { getSystemService(LocationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // Foreground promotion must happen promptly after startForegroundService.
                if (!startInForeground()) {
                    publish(RecorderSnapshot(lastOutcome = "permission_missing"))
                    stopSelf()
                    return START_NOT_STICKY
                }
                val owner = intent.getStringExtra(EXTRA_OWNER)
                val vehicle = intent.getStringExtra(EXTRA_VEHICLE)
                scope.launch { lifecycle.withLock { withStorageGuard { begin(owner, vehicle) } } }
            }
            ACTION_STOP -> scope.launch { lifecycle.withLock { withStorageGuard { finish() } } }
        }
        return START_NOT_STICKY // after process death, recovery happens through the checkpoint, never resumes
    }

    private suspend fun withStorageGuard(action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: android.database.SQLException) {
            // Never report success or delete a previous checkpoint on a failed transaction.
            session = null
            state = null
            publish(RecorderSnapshot(lastOutcome = "storage_failed"))
            stopNow()
        }
    }

    private suspend fun begin(owner: String?, vehicle: String?) {
        if (session != null) return // duplicate Start (rotation, double tap): same session (TE19)
        val env = LajuRuntime.sync
        // Device tests use an isolated Room file only in an unconfigured debug build.
        val local = BuildConfig.DEBUG && BuildConfig.SUPABASE_URL.isEmpty() && env == null && owner == DEVICE_ONLY
        if (owner == null || vehicle == null || !hasFinePermission() ||
            (!local && (env == null || !env.isSignedIn(owner)))) {
            publish(RecorderSnapshot(lastOutcome = "start_unavailable"))
            stopNow()
            return
        }
        val tripStore = if (local) deviceStore?.invoke() else LocalTripStore(requireNotNull(env).database(owner))
        if (tripStore == null) {
            publish(RecorderSnapshot(lastOutcome = "start_unavailable"))
            stopNow()
            return
        }
        // Any live session left in Room belongs to a dead process: turn it into a review item first (§9.2).
        SessionRecovery.recover(owner, tripStore, reducer, onlyOnce = false)
        generation = SystemClock.elapsedRealtimeNanos()
        when (val r = tripStore.start(vehicle, generation, bootCount())) {
            is LocalTripStore.StartResult.Started -> {
                startedAtUtc = null
                revision = 0
                failure = null
                checkpointFailed = false
                store = tripStore
                ownerId = owner
                session = r.session
                state = TrackerState(generation = generation)
                publish(RecorderSnapshot(tripId = r.session.tripId, recording = true, waitingForFix = true))
                ticker = scope.launch {
                    while (isActive) {
                        delay(1_000)
                        dispatch(EngineEvent.Tick(SystemClock.elapsedRealtimeNanos()))
                    }
                }
                requestUpdates(local)
            }
            else -> {
                publish(RecorderSnapshot(lastOutcome = r::class.simpleName))
                stopNow()
            }
        }
    }

    @Suppress("MissingPermission") // checked in hasFinePermission() before every request
    private suspend fun requestUpdates(local: Boolean) {
        if (local && GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) != ConnectionResult.SUCCESS) {
            requestDeviceGps()
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .setMaxUpdateAgeMillis(0L)
            .setMaxUpdateDelayMillis(0L)
            .build()
        val gen = generation
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val received = SystemClock.elapsedRealtimeNanos()
                // Copy immutable DTOs immediately; sort a batch by elapsed time (§3.1). Never log locations.
                val samples = result.locations.map { it.toSample(gen, received) }.sortedBy { it.elapsedNs }
                val origin = this
                scope.launch { samples.forEach { if (callback === origin) dispatch(EngineEvent.Fix(it)) } }
            }

            override fun onLocationAvailability(availability: LocationAvailability) {
                if (!availability.isLocationAvailable) {
                    val at = SystemClock.elapsedRealtimeNanos()
                    val origin = this
                    scope.launch { if (callback === origin) dispatch(EngineEvent.ContinuityLost(at)) }
                }
            }
        }
        callback = cb
        fun unavailable() {
            scope.launch {
                lifecycle.withLock {
                    if (session != null && generation == gen && callback === cb) {
                        // A failed registration never started a subscription.
                        callback = null
                        withStorageGuard { if (local && hasFinePermission()) requestDeviceGps() else providerFailed() }
                    }
                }
            }
        }
        try {
            LocationServices.getFusedLocationProviderClient(this)
                .requestLocationUpdates(request, cb, Looper.getMainLooper())
                .addOnFailureListener { unavailable() }
                .addOnCanceledListener { unavailable() }
        } catch (_: RuntimeException) {
            unavailable()
        }
    }

    // Only for an unconfigured debug device. Same timestamps, quality gates and reducer as FLP.
    @Suppress("MissingPermission")
    private suspend fun requestDeviceGps() {
        check(BuildConfig.DEBUG && ownerId == DEVICE_ONLY && callback == null && nativeListener == null)
        val gen = generation
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val sample = location.toSample(gen, SystemClock.elapsedRealtimeNanos())
                val origin = this
                scope.launch { if (nativeListener === origin) dispatch(EngineEvent.Fix(sample)) }
            }
            override fun onProviderDisabled(provider: String) {
                val at = SystemClock.elapsedRealtimeNanos()
                val origin = this
                scope.launch { if (nativeListener === origin) dispatch(EngineEvent.ContinuityLost(at)) }
            }
            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("Legacy Android callback")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        val registered = runCatching {
            check(hasFinePermission() && manager.isProviderEnabled(LocationManager.GPS_PROVIDER))
            nativeListener = listener
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
        }.isSuccess
        if (!registered) providerFailed()
    }

    private suspend fun providerFailed() {
        failure = "provider_unavailable"
        finish()
    }

    private suspend fun dispatch(event: EngineEvent) = order.withLock { dispatchLocked(event) }

    private suspend fun dispatchLocked(event: EngineEvent) {
        val current = state ?: return
        val s = session ?: return
        val tr = reducer.reduce(current, event)
        state = tr.state
        val firstFixNs = tr.state.startElapsedNs
        if (startedAtUtc == null && firstFixNs != null) {
            // §2.1: pair wall clock with monotonic time once, at the first qualified fix.
            val ageNs = SystemClock.elapsedRealtimeNanos() - firstFixNs
            startedAtUtc = Instant.now().minusNanos(ageNs)
        }
        for (effect in tr.effects) when (effect) {
            is EngineEffect.Checkpoint -> runCatching {
                store?.checkpoint(s, ++revision, startedAtUtc, effect.checkpoint)
            }.also { checkpointFailed = it.isFailure } // §9.2 disk error
            is EngineEffect.Finish -> complete(s, effect)
        }
        if (tr.effects.none { it is EngineEffect.Finish }) publish(snapshotOf(tr.state))
    }

    private suspend fun finish() {
        if (session == null) {
            stopNow()
            return
        }
        removeUpdates() // barrier: stop accepting callbacks first
        dispatch(EngineEvent.Stop(SystemClock.elapsedRealtimeNanos()))
    }

    private suspend fun complete(s: TripSessionEntity, effect: EngineEffect.Finish) {
        val outcome = store?.finish(s, effect.result, startedAtUtc)
        publish(RecorderSnapshot(tripId = s.tripId, lastOutcome = failure ?: outcome?.let { it::class.simpleName }))
        if (outcome is LocalTripStore.FinishResult.Committed) {
            ownerId?.takeUnless { it == DEVICE_ONLY }?.let { OutboxSyncWorker.schedule(this, it) }
        }
        session = null
        state = null
        stopNow()
    }

    private fun snapshotOf(st: TrackerState) = RecorderSnapshot(
        tripId = session?.tripId,
        recording = true,
        waitingForFix = st.startElapsedNs == null,
        gpsWeak = st.gpsWeak || st.continuityBroken,
        lastOutcome = if (checkpointFailed) "checkpoint_failed" else null,
        distanceM = st.distanceAccumulatorM,
        elapsedNs = st.startElapsedNs?.let { SystemClock.elapsedRealtimeNanos() - it } ?: 0,
        liveSpeedMps = st.liveSpeedMps,
    )

    private fun removeUpdates() {
        ticker?.cancel()
        val fused = callback
        val native = nativeListener
        callback = null
        nativeListener = null
        if (fused != null) runCatching { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(fused) }
        if (native != null) runCatching { manager.removeUpdates(native) }
    }

    private fun stopNow() {
        removeUpdates()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        removeUpdates() // sensors stop with the session (F10)
        scope.cancel()
        super.onDestroy()
    }

    private fun hasFinePermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun bootCount() = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** False when the location permission is missing: Android 14+ throws instead of starting. */
    private fun startInForeground(): Boolean {
        if (!hasFinePermission()) return false
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.recording_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.recording_notification_title))
            .setContentText(getString(R.string.recording_notification_text))
            .setSmallIcon(android.R.drawable.ic_menu_mylocation) // ponytail: swap for the approved Phosphor icon (R4.1)
            .setOngoing(true)
            .build()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) { // e.g. ForegroundServiceStartNotAllowedException from background
            false
        }
    }

    companion object {
        internal const val DEVICE_ONLY = "strive-device-only"
        @Volatile internal var deviceStore: (() -> LocalTripStore)? = null
        const val ACTION_START = "id.laju.action.START_TRIP"
        const val ACTION_STOP = "id.laju.action.STOP_TRIP"
        const val EXTRA_OWNER = "owner_id"
        const val EXTRA_VEHICLE = "vehicle_id"
        private const val CHANNEL_ID = "trip_recording"
        private const val NOTIFICATION_ID = 1001

        private val _snapshot = MutableStateFlow(RecorderSnapshot())
        val snapshot: StateFlow<RecorderSnapshot> = _snapshot.asStateFlow()
        private fun publish(s: RecorderSnapshot) { _snapshot.value = s }

        /**
         * Call from a visible screen after the owner taps Start (foreground-start restriction).
         * Returns false without starting when precise location is not granted: ask for it first.
         */
        fun start(context: Context, ownerId: String, vehicleId: String): Boolean {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
            context.startForegroundService(
                Intent(context, TripRecorderService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_OWNER, ownerId)
                    .putExtra(EXTRA_VEHICLE, vehicleId),
            )
            return true
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TripRecorderService::class.java).setAction(ACTION_STOP))
        }
    }
}

private fun Location.toSample(generation: Long, receivedElapsedNs: Long) = GpsSample(
    generation = generation,
    latitude = latitude,
    longitude = longitude,
    elapsedNs = elapsedRealtimeNanos,
    receivedElapsedNs = receivedElapsedNs,
    accuracyM = if (hasAccuracy()) accuracy.toDouble() else Double.NaN, // NaN is rejected by the shape gate
    speedMps = if (hasSpeed()) speed.toDouble() else null,
    speedAccuracyMps = if (hasSpeedAccuracy()) speedAccuracyMetersPerSecond.toDouble() else null,
    mock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else @Suppress("DEPRECATION") isFromMockProvider,
)
