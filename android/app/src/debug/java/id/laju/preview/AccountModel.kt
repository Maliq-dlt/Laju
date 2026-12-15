package id.laju.preview

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import id.laju.app.LajuApp
import id.laju.core.auth.*
import id.laju.core.data.CloudCommands
import id.laju.core.data.SyncEnvironment
import id.laju.core.database.SessionState
import id.laju.core.database.TripSessionEntity
import id.laju.core.location.TripRecorderService
import id.laju.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

internal val LocalAccount = compositionLocalOf<AccountController?> { null }

internal data class VerifiedProfile(val owner: String, val email: String)
internal fun activeProfile(owner: String, email: String, info: AccountInfo?): VerifiedProfile? =
    if (info?.ownerId == owner && info.accountStatus == AccountStatus.ACTIVE)
        VerifiedProfile(owner, email.trim()) else null

internal class AccountModel(app: Application) : AndroidViewModel(app) {
    private val sessions = (app as LajuApp).session
    val configured = sessions != null
    val recording = TripRecorderService.snapshot.map { it.recording }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, TripRecorderService.snapshot.value.recording)
    val account = MutableStateFlow<AccountController?>(null)
    // This gate is deliberately not restored from disk or saved instance state.
    var profile by mutableStateOf<VerifiedProfile?>(null)
        private set
    var signing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var registering by mutableStateOf(false)
        private set
    var registrationMessage by mutableStateOf<String?>(null)
        private set
    var oauthBusy by mutableStateOf(false)
        private set
    private var pendingPkce: PkceState? = null
    init {
        // A restored session alone never opens the garage. Attach a controller only
        // after /me confirms the identity, or to stop an already running recorder.
        if (!configured && recording.value) {
            val device = DeviceGarage.get(app)
            account.value = AccountController(device, TripRecorderService.DEVICE_ONLY, viewModelScope) { }
        }
        sessions?.let { manager ->
            viewModelScope.launch {
                manager.state.collect { auth ->
                    val owner = (auth as? AuthState.SignedIn)?.ownerId
                    if (profile?.owner != owner) profile = null
                    if (owner != account.value?.owner && !recording.value) {
                        account.value?.close()
                        account.value = null
                    }
                    if (recording.value && owner != null && account.value == null) attach(owner)
                    account.value?.signed = auth is AuthState.SignedIn
                }
            }
        }
    }
    private fun attach(owner: String) {
        if (account.value?.owner == owner) return
        account.value?.close()
        account.value = AccountController(requireNotNull(sessions), owner, viewModelScope, ::logout)
    }
    fun login(email: String, password: String) {
        val manager = sessions ?: return
        if (signing || profile != null || recording.value || account.value?.ui?.recording == true) return
        signing = true
        error = null
        viewModelScope.launch {
            try {
                error = when (val result = manager.signIn(email.trim(), password)) {
                    is SessionManager.SignInResult.SignedIn -> {
                        val owner = result.ownerId
                        val verified = CloudCommands(manager, owner).read { getAccount() }
                        val info = (verified as? ApiOutcome.Success)?.data
                        val identity = activeProfile(owner, email, info)
                        if (identity != null && manager.isSignedIn(owner)) {
                            attach(owner)
                            profile = identity
                            null
                        } else {
                            manager.signOut()
                            "Akun belum dapat diverifikasi. Periksa koneksi atau hubungi pengelola Strive."
                        }
                    }
                    SessionManager.SignInResult.InvalidCredentials -> "Email atau kata sandi tidak sesuai."
                    SessionManager.SignInResult.RecordingActive -> "Akhiri perjalanan lebih dahulu."
                    SessionManager.SignInResult.Unavailable -> "Belum bisa masuk. Periksa koneksi lalu coba lagi."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Sesi belum dapat dibuka di perangkat ini." }
            finally { signing = false }
        }
    }

    fun register(email: String, password: String, confirmation: String) {
        val manager = sessions ?: return
        if (registering || signing || recording.value || password.length < 8 || password != confirmation) return
        registering = true
        registrationMessage = null
        error = null
        viewModelScope.launch {
            try {
                when (manager.signUp(email.trim(), password)) {
                    SessionManager.SignUpResult.NeedsConfirmation -> {
                        registrationMessage = "Pendaftaran diterima. Konfirmasi email Anda, lalu masuk dengan kata sandi tersebut."
                    }
                    SessionManager.SignUpResult.SignedIn -> {
                        registrationMessage = "Akun aktif. Masuk kembali setelah profil selesai disiapkan oleh pengelola."
                    }
                    SessionManager.SignUpResult.Rejected -> error = "Pendaftaran belum tersedia atau data sudah digunakan."
                    SessionManager.SignUpResult.Unavailable -> error = "Belum bisa mendaftarkan akun. Periksa koneksi lalu coba lagi."
                    SessionManager.SignUpResult.RecordingActive -> error = "Akhiri perjalanan lebih dahulu."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Pendaftaran belum dapat diproses." }
            finally { registering = false }
        }
    }

    /** Starts OAuth in the system browser. The provider and redirect allowlist stay server-side. */
    fun beginGoogle(context: Context) {
        val manager = sessions ?: run { error = "Koneksi akun belum dikonfigurasi."; return }
        if (oauthBusy || signing || recording.value) return
        val pkce = Pkce.new()
        pendingPkce = pkce
        oauthBusy = true
        error = null
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(manager.googleAuthorizeUrl(pkce))))
        }.onFailure {
            oauthBusy = false
            pendingPkce = null
            error = "Browser akun tidak dapat dibuka di perangkat ini."
        }
    }

    fun consumeGoogleCallback(uri: Uri?) {
        val pkce = pendingPkce ?: return
        val code = uri?.getQueryParameter("code")
        val state = uri?.getQueryParameter("state")
        pendingPkce = null
        oauthBusy = false
        if (code.isNullOrBlank() || state.isNullOrBlank()) {
            error = uri?.getQueryParameter("error_description") ?: "Login Google dibatalkan."
            return
        }
        viewModelScope.launch {
            try {
                when (val result = requireNotNull(sessions).completeGoogle(code, pkce.verifier, state, pkce.state)) {
                    is SessionManager.SignInResult.SignedIn -> verifySignedIn(result.ownerId, "Google")
                    SessionManager.SignInResult.InvalidCredentials -> error = "Login Google belum dapat diverifikasi."
                    SessionManager.SignInResult.Unavailable -> error = "Login Google belum tersedia. Periksa provider dan redirect URL."
                    SessionManager.SignInResult.RecordingActive -> error = "Akhiri perjalanan lebih dahulu."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Login Google belum dapat diselesaikan." }
        }
    }

    private suspend fun verifySignedIn(owner: String, email: String) {
        val manager = requireNotNull(sessions)
        val response = CloudCommands(manager, owner).read { getAccount() }
        val identity = activeProfile(owner, email, (response as? ApiOutcome.Success)?.data)
        if (identity != null && manager.isSignedIn(owner)) {
            attach(owner)
            profile = identity
        } else {
            manager.signOut()
            error = "Akun Google belum mempunyai profil Strive aktif."
        }
    }
    private fun logout() {
        val current = account.value ?: return
        if (signing || current.busy || current.ui.locked) return
        signing = true
        current.busy = true
        viewModelScope.launch {
            try {
                profile = null
                if (sessions?.signOut() == false) current.message = "Akhiri perjalanan lebih dahulu."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { current.message = "Belum dapat keluar. Coba lagi." }
            finally { signing = false; current.busy = false }
        }
    }
}

// This controller belongs to exactly one account and survives configuration changes.
// Navigation is retained by ID across reordering. No preview state is sent to the server.
internal class AccountController(
    private val sessions: SyncEnvironment,
    val owner: String,
    parent: CoroutineScope,
    val logout: () -> Unit,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val repo = AccountRepository(sessions, owner)
    private val commands = repo.commands
    val deviceOnly = sessions is DeviceGarage
    var signed by mutableStateOf(sessions.isSignedIn(owner))
    var ui by mutableStateOf(PreviewState(garage = emptyList()))
        private set
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var refreshing by mutableStateOf(false)
    var session by mutableStateOf<TripSessionEntity?>(null)
    var starting by mutableStateOf(false)
    var stopping by mutableStateOf(false)
    var historyStatus by mutableStateOf<String?>(null)
    private var historyJob: Job? = null
    private var activeHistory: String? = null
    private var selectOnArrival: String? = null
    private var navigationVersion = 0L
    private var retry by mutableStateOf<(suspend () -> CloudCommands.Result)?>(null)
    val canRetry get() = retry != null
    private var retryTarget: String? = null
    private var retryPage = Page.HOME
    fun close() { scope.cancel() }

    init {
        scope.launch {
            if (sessions is DeviceGarage) {
                try { withContext(Dispatchers.IO) { sessions.prepare() } }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    loading = false
                    message = "Garasi lokal tidak tersedia. Periksa ruang penyimpanan dan buka kembali aplikasi."
                    return@launch
                }
            }
            repo.fleet().catch { message = "Garasi belum dapat dibaca. Buka kembali aplikasi."; loading = false }
                .collect { fleet ->
                    ui = ui.rebind(fleet)
                    loading = false
                    selectOnArrival?.let { wanted ->
                        val pos = fleet.indexOfFirst { it.live?.id == wanted }
                        if (pos >= 0 && !ui.locked) { ui = ui.pick(pos); selectOnArrival = null }
                    }
                    followRecorder()
                    loadHistory()
                }
        }
        scope.launch {
            repo.unresolved().catch { message = "Status rekaman belum dapat dibaca." }
                .collect { session = it; followRecorder() }
        }
        scope.launch {
            TripRecorderService.snapshot.collect { rec ->
                if (rec.recording) {
                    starting = false
                    followRecorder()
                } else if (starting && rec.lastOutcome != null) {
                    starting = false
                    message = if (rec.lastOutcome == "storage_failed") "Penyimpanan belum tersedia. Periksa ruang di perangkat."
                        else "Rekaman belum dimulai. Periksa izin GPS dan sumber perangkat."
                } else if (ui.recording || stopping) {
                    stopping = false
                    ui = ui.copy(recording = false, page = Page.HOME)
                    message = when (rec.lastOutcome) {
                        "provider_unavailable" -> "GPS belum tersedia. Periksa izin lokasi presisi dan aktifkan GPS perangkat."
                        "storage_failed" -> "Penyimpanan gagal. Periksa ruang di perangkat dan buka ulang untuk meninjau rekaman."
                        "Committed" -> "Perjalanan tersimpan di perangkat."
                        "NeedsReview" -> "Tinjau perjalanan sebelum disimpan."
                        else -> "Perjalanan tidak disimpan karena data belum cukup."
                    }
                    followRecorder()
                }
            }
        }
        refresh()
    }

    private fun followRecorder() {
        val row = session
        val rec = TripRecorderService.snapshot.value
        val pos = ui.garage.indexOfFirst { it.live?.id == row?.vehicleId }
        if (row != null && pos >= 0) {
            val review = row.state == SessionState.REVIEW_REQUIRED || row.state == SessionState.INTERRUPTED
            val recording = rec.recording && row.tripId == rec.tripId
            if ((recording || review) && (recording != ui.recording || review != ui.review || pos != ui.index)) {
                ui = ui.copy(page = if (review) Page.REVIEW else Page.RECORD, recording = recording,
                    review = review, index = pos, historyIndex = pos)
                return
            }
        }
        if (ui.review && row == null) ui = ui.copy(review = false, page = Page.HOME)
    }

    fun navigate(next: PreviewState) {
        if (!scope.isActive || ui.locked || starting || next.garage !== ui.garage) return
        // A pending write may finish in the background. Never pull the user out of a newer screen.
        navigationVersion++
        selectOnArrival = null
        ui = next
        loadHistory()
    }

    private fun loadHistory(force: Boolean = false) {
        val i = if (ui.page == Page.HISTORY || ui.page == Page.STATS) ui.historyIndex else ui.index
        val id = ui.garage.getOrNull(i)?.live?.id ?: return
        if (!signed || (!force && activeHistory == id)) return
        activeHistory = id
        historyJob?.cancel()
        historyJob = scope.launch {
            historyStatus = "Memuat riwayat…"
            try {
                withContext(Dispatchers.IO) { repo.history(id) }
                historyStatus = null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { historyStatus = "Riwayat cloud belum lengkap. Coba sinkronkan kembali." }
        }
    }

    fun refresh() {
        if (refreshing || !signed) return
        if (!canRetry) message = null
        refreshing = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { repo.refresh() }
                ui = ui.copy(online = true)
                loadHistory(true)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                ui = ui.copy(online = false)
                message = if (e is ReadFailure && e.status == 401) "Sesi berakhir. Masuk kembali."
                    else "Belum bisa memperbarui garasi. Data lokal tetap tersedia."
            } finally { refreshing = false }
        }
    }

    private fun runAction(block: suspend () -> Unit) {
        if (busy || ui.recording || starting || !scope.isActive) return
        busy = true
        message = null
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                message = if (deviceOnly) "Belum bisa menyimpan. Periksa ruang penyimpanan perangkat."
                    else "Proses belum terkonfirmasi. Periksa sinkronisasi sebelum mengulang."
            }
            finally { busy = false }
        }
    }

    // Retain the immutable command and its idempotency key on a transport failure.
    private fun submit(page: Page, select: String? = null, call: suspend () -> CloudCommands.Result) {
        if (!signed) { message = "Masuk kembali sebelum mengirim data."; return }
        if (retry != null && retry !== call) { message = "Selesaikan pengiriman sebelumnya lebih dahulu."; return }
        val origin = navigationVersion
        runAction {
            val result = withContext(Dispatchers.IO) { call() }
            retry = null
            when (result) {
                is CloudCommands.Result.Done -> {
                    ui = ui.copy(online = true)
                    if (origin == navigationVersion && !ui.locked) {
                        selectOnArrival = select
                        val arrived = ui.garage.indexOfFirst { it.live?.id == select }
                        ui = ui.copy(page = page)
                        if (arrived >= 0) { ui = ui.pick(arrived); selectOnArrival = null }
                    }
                    refresh()
                    message = "Perubahan diterima server."
                }
                CloudCommands.Result.PendingTripsFirst -> message = "Sinkronkan atau tinjau perjalanan lebih dahulu."
                CloudCommands.Result.DraftOutdated -> message = "Siklus servis sudah berubah. Periksa draf kembali."
                is CloudCommands.Result.Failed -> {
                    val e = result.error
                    if (e.retryable || e.httpStatus == 0) {
                        retry = call
                        retryPage = page
                        retryTarget = select
                        ui = ui.copy(online = false)
                        message = "Pengiriman belum terkonfirmasi. Ulangi dengan data yang sama."
                    } else message = when (e.httpStatus) {
                        409 -> "Data berubah. Sinkronkan dan periksa kembali."
                        401,403 -> "Akses tidak tersedia. Periksa akun dan masuk kembali."
                        400,422 -> "Data ditolak. Periksa nilai dan tanggal yang dimasukkan."
                        else -> "Server menolak perubahan. Data belum disimpan."
                    }
                }
            }
        }
    }
    fun repeatSend() { retry?.let { submit(retryPage, retryTarget, it) } }
    private fun saveOnDevice(id: String, write: suspend () -> Unit) = runAction {
        val origin = navigationVersion
        withContext(Dispatchers.IO) { write() }
        if (origin == navigationVersion && !ui.locked) {
            ui = ui.copy(page = Page.HOME)
            val pos = ui.garage.indexOfFirst { it.live?.id == id }
            if (pos >= 0) ui = ui.pick(pos) else selectOnArrival = id
        }
        message = "Tersimpan di perangkat."
    }
    fun create(c: CreateVehicleCommand) {
        if (sessions is DeviceGarage) saveOnDevice(c.vehicleId) { sessions.add(c) }
        else submit(Page.HOME, c.vehicleId) { commands.createVehicle(c) }
    }
    fun schedule(c: CreateScheduleCommand) {
        if (sessions is DeviceGarage) saveOnDevice(c.vehicleId) { sessions.schedule(c) }
        else submit(Page.HOME) { commands.createSchedule(c) }
    }
    fun correct(c: CorrectOdometerCommand) = submit(Page.HOME) { commands.correctOdometer(c) }
    fun commit(id: String) = submit(Page.HOME) { commands.commitServiceDraft(id) }
    fun evaluate(v: LiveVehicle) {
        val event = UUID.randomUUID().toString()
        val key = UUID.randomUUID().toString()
        submit(Page.HOME) { commands.evaluateReminders(v.id, event, key) }
    }
    fun readReminder(v: LiveVehicle) {
        val cycle = v.cycle ?: return
        val event = UUID.randomUUID().toString()
        val key = UUID.randomUUID().toString()
        submit(Page.HOME) { commands.markReminderRead(v.id, cycle, event, key) }
    }
    fun transfer(command: TransferSourceCommand, password: String) = runAction {
        val origin = navigationVersion
        val result = withContext(Dispatchers.IO) { commands.transferSource(command, password) }
        if (result is CloudCommands.Result.Done) {
            if (origin == navigationVersion && !ui.locked) ui = ui.copy(page = Page.HOME)
            message = "Perangkat ini menjadi sumber rekaman."
            refresh()
        } else message = "Pengalihan belum terkonfirmasi. Perbarui garasi dan periksa akses."
    }
    fun save(input: ServiceDraftInput, cycle: String?) = runAction {
        message = when (withContext(Dispatchers.IO) { repo.save(input, cycle) }) {
            is CloudCommands.DraftResult.Saved -> if (deviceOnly) "Draf tersimpan di perangkat." else "Draf tersimpan di perangkat. Konfirmasi untuk mengirim."
            CloudCommands.DraftResult.AlreadyOpen -> "Masih ada draf untuk kendaraan ini."
            CloudCommands.DraftResult.NoActiveCycle -> "Periksa jadwal servis dan siklus aktif."
        }
    }
    fun discard(id: String) = runAction {
        message = if (withContext(Dispatchers.IO) { commands.discardServiceDraft(id) }) "Draf dihapus."
            else "Status draf perlu dikonfirmasi dengan server."
    }
    fun review(id: String, keep: Boolean) = runAction {
        message = if (withContext(Dispatchers.IO) { repo.review(id,keep) }) {
            if (keep) "Perjalanan sebagian tersimpan." else "Rekaman dibuang."
        } else "Periksa kembali status perjalanan."
    }
    fun start(context: Context, id: String) {
        if ((!deviceOnly && !signed) || busy || ui.locked || starting || ui.page != Page.PREPARE || ui.v.live?.id != id) return
        starting = true
        message = null
        if (!runCatching { TripRecorderService.start(context, owner, id) }.getOrDefault(false)) {
            starting = false
            message = "Belum bisa mulai. Periksa izin lokasi presisi."
        } else scope.launch {
            delay(10000)
            if (starting && !TripRecorderService.snapshot.value.recording) {
                starting = false
                message = "GPS belum dapat dimulai. Periksa izin dan status layanan lokasi."
            }
        }
    }
    fun stop(context: Context) {
        if (stopping || !ui.recording) return
        stopping = true
        runCatching { TripRecorderService.stop(context) }.onFailure {
            stopping = false
            message = "Belum dapat menghentikan rekaman. Coba lagi."
        }
    }
}
