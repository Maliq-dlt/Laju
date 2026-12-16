package id.laju.preview

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.laju.R
import id.laju.core.database.ServiceDraftState
import id.laju.core.location.TripRecorderService
import id.laju.core.model.*
import java.time.*
import java.util.Locale

// api-v1 accepts UTC timestamps with at most six fractional digits.
internal fun observationTime(now: Instant = Instant.now()) =
    now.truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString()

@Composable internal fun Entry(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
        androidx.compose.ui.graphics.Color(palette.heroTop), base))).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(R.drawable.strive_logo, ink, 32)
                Text("Strive", style = BrandStyle, color = ink)
            }
            content()
        }
    }
}

@Composable private fun Input(title: String, value: String, kind: KeyboardType = KeyboardType.Text,
    max: Int = 80, onChange: (String) -> Unit) {
    val secret = kind == KeyboardType.Password
    OutlinedTextField(value, { if (it.length <= max) onChange(it) }, Modifier.fillMaxWidth(),
        label = { Text(title, style = Label) }, shape = RoundedCornerShape(20.dp), singleLine = true,
        textStyle = Body, keyboardOptions = KeyboardOptions(keyboardType = kind),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}

@Composable internal fun SignIn(model: AccountModel) = Entry {
    val context = LocalContext.current
    var register by rememberSaveable { mutableStateOf(false) }
    var displayName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    Spacer(Modifier.height(36.dp))
    Glyph(R.drawable.ic_lock_key, ink, 38)
    Heading(if (register) "Buat akun Strive" else "Masuk ke Strive",
        if (register) "Daftarkan email, konfirmasi dari kotak masuk, lalu masuk ke garasi Anda."
        else "Gunakan email yang sudah terdaftar untuk membuka garasi Anda.")
    if (!model.configured) {
        Notice("Koneksi akun belum dikonfigurasi. Garasi terkunci. Jangan masukkan kredensial di versi ini.", warning = true)
        OutlinedTextField("", {}, Modifier.fillMaxWidth(), enabled = false, label = { Text("Email") })
        OutlinedTextField("", {}, Modifier.fillMaxWidth(), enabled = false, label = { Text("Kata sandi") })
        Action("Masuk", enabled = false) {}
        Action("Lanjutkan dengan Google", primary = false, enabled = false) {}
        AccessHelp(register) { register = !register }
        return@Entry
    }
    if (model.oauthBusy) {
        androidx.activity.compose.BackHandler { model.cancelGoogle() }
        Notice("Selesaikan login di browser atau batalkan untuk mencoba lagi.")
        Action("Batalkan login Google", primary = false) { model.cancelGoogle() }
        return@Entry
    }
    if (register) Input("Nama tampilan", displayName, max = 48) { displayName = it }
    Input("Email", email, KeyboardType.Email, 254) { email = it }
    Input("Kata sandi", password, KeyboardType.Password, 512) { password = it }
    if (register) Input("Konfirmasi kata sandi", confirmation, KeyboardType.Password, 512) { confirmation = it }
    model.registrationMessage?.let { Notice(it) }
    model.error?.let { Notice(it, warning = true) }
    Action(if (register) {
        if (model.registering) "Mendaftarkan…" else "Daftar"
    } else if (model.signing) "Memeriksa akun…" else "Masuk", R.drawable.ic_arrow_right,
        enabled = !model.signing && !model.registering && email.contains('@') && password.isNotEmpty() &&
            (!register || displayName.isNotBlank() && password == confirmation && password.length >= 8)) {
        if (register) model.register(email, password, confirmation, displayName) else model.login(email, password)
        password = ""
        confirmation = ""
    }
    Action("Lanjutkan dengan Google", primary = false,
        enabled = !model.signing && !model.registering) { model.beginGoogle(context) }
    AccessHelp(register) { register = !register }
}

@Composable private fun AccessHelp(register: Boolean, toggle: () -> Unit) {
    Action(if (register) "Sudah punya akun? Masuk" else "Belum punya akun? Daftar", primary = false, click = toggle)
    Text(if (register) "Email harus dikonfirmasi sebelum login. Google juga harus diaktifkan pada provider proyek."
        else "Email atau Google yang belum terdaftar tidak dapat membuka aplikasi.", style = Small, color = subdued)
}

internal val LocalProfile = compositionLocalOf<VerifiedProfile?> { null }

@Composable internal fun ProfilePanel(state: PreviewState) {
    val profile = LocalProfile.current ?: return
    Heading("Profil saya")
    Panel {
        Text("Email masuk", style = Small, color = subdued)
        Text(profile.email, style = Strong, color = ink)
        Rule()
        PairLine("Status akun", if (state.online) "Aktif" else "Terakhir terverifikasi")
        PairLine("Kendaraan", state.garage.size.toString())
    }
    Notice("Garasi, riwayat, dan jadwal servis terhubung ke akun ini.")
}

@Composable internal fun AccountStatus(a: AccountController) {
    if (!a.deviceOnly && !a.signed) Notice("Sesi berakhir. Data lokal tetap ada. Keluar lalu masuk kembali untuk sinkronisasi.")
    if (a.busy || (a.refreshing && a.ui.page == Page.SYNC)) Text(if (a.busy) "Memproses…" else "Memperbarui data…",
        style = Small, color = subdued, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    a.message?.let { msg ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(msg, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = Label, color = ink)
            if (!a.canRetry) RoundAction(R.drawable.ic_x, "Tutup pesan", false) { a.message = null }
        }
    }
    if (a.canRetry) Action("Kirim ulang perubahan", R.drawable.ic_arrows_clockwise,
        enabled = !a.busy && a.signed && !a.ui.locked) { a.repeatSend() }
}

@Composable internal fun FirstVehicle(a: AccountController) = Entry {
    if (a.deviceOnly) {
        Heading("Garasi", if (a.loading) "Membuka penyimpanan perangkat…" else "Garasi belum tersedia.")
        AccountStatus(a)
        return@Entry
    }
    LocalProfile.current?.let { Text(it.email, style = Label, color = subdued) }
    Heading("Garasi", if (a.loading || a.refreshing) "Memeriksa kendaraan tersimpan…"
        else if (a.ui.online) "Tambahkan kendaraan pertama Anda." else "Data akun belum tersedia di perangkat.")
    AccountStatus(a)
    if (!a.loading && !a.refreshing && a.signed) AddVehicle(a)
    if (!a.refreshing) Action("Perbarui garasi", R.drawable.ic_arrows_clockwise, false, a.signed && !a.busy) { a.refresh() }
    Action("Keluar", primary = false, enabled = !a.busy) { a.logout() }
}

@Composable private fun AddVehicle(a: AccountController) {
    var type by remember { mutableIntStateOf(0) }
    var alias by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf("") }
    val meters = parseKm(panel)
    Options(listOf("Mobil", "Motor"), type) { type = it }
    // These are representative photos by vehicle type, not user-uploaded assets.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(androidx.compose.ui.res.painterResource(if (type == 0) R.drawable.innova else R.drawable.nmax),
            "Contoh tampilan kendaraan", Modifier.fillMaxWidth().height(144.dp))
    }
    Text("Foto ilustrasi sesuai jenis kendaraan", style = Small, color = subdued)
    Input("Nama kendaraan", alias) { alias = it }
    Input("Odometer awal (km)", panel, KeyboardType.Decimal) { panel = it }
    Text("Contoh 18752 atau 18752,5 km. Tanpa pemisah ribuan.", style = Small, color = subdued)
    Action("Simpan kendaraan", R.drawable.ic_check,
        enabled = meters != null && alias.isNotBlank() && a.ready()) {
        a.create(CreateVehicleCommand(if (type == 0) VehicleType.CAR else VehicleType.MOTOR,
            alias.trim(), requireNotNull(meters), observationTime()))
    }
}

private fun AccountController.ready() = (deviceOnly || signed) && !busy && !canRetry && !ui.locked && !starting

@Composable internal fun AccountSettings(state: PreviewState, set: Change) {
    val a = LocalAccount.current ?: return
    Heading("Pengaturan", vehicleName(state.index))
    LocalProfile.current?.let { profile ->
        StudioList {
            RowItem(R.drawable.ic_shield_check, "Profil saya", profile.email) {
                set(state.copy(page = Page.PROFILE))
            }
        }
    }
    StudioList {
        if (a.deviceOnly) RowItem(R.drawable.ic_device_mobile, "GPS perangkat", "Ringkasan tersimpan hanya di HP ini") {
            set(state.copy(page = Page.SYNC, returnPage = Page.SETTINGS))
        } else RowItem(R.drawable.ic_cloud_check, "Sinkronisasi", if (state.online) "Terakhir terhubung" else "Periksa koneksi") {
            set(state.copy(page = Page.SYNC, returnPage = Page.SETTINGS))
        }
        Rule()
        RowItem(R.drawable.ic_shield_check, "Privasi dan lisensi") {
            set(state.copy(page = Page.PRIVACY, returnPage = Page.SETTINGS))
        }
    }
    Text("Tampilan", style = Section, color = ink)
    Options(listOf("Sistem", "Terang", "Gelap"), state.theme.ordinal) { set(state.copy(theme = ThemeMode.entries[it])) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .clickable(role = Role.Switch) { set(state.copy(reduce = !state.reduce)) }
        .semantics { stateDescription = if (state.reduce) "Aktif" else "Nonaktif" },
        verticalAlignment = Alignment.CenterVertically) {
        Text("Kurangi gerakan", Modifier.weight(1f), color = ink, style = Strong)
        CalmSwitch(state.reduce)
    }
    if (a.deviceOnly) {
        Action("Lihat demo dengan data contoh", R.drawable.ic_play, primary = false, click = LocalToggleDemo.current)
        return
    }
    var ask by remember { mutableStateOf(false) }
    Action("Keluar dari akun", primary = false, enabled = !state.locked && !a.busy) { ask = true }
    if (ask) ConfirmDialog("Keluar dari akun?", "Antrean dan draf tetap disimpan untuk akun ini di perangkat.",
        "Keluar", { ask = false }) { ask = false; a.logout() }
}

@Composable internal fun AccountSheet(a: AccountController, state: PreviewState, set: Change) {
    val v = state.v
    val live = v.live ?: return
    val active = a.ui.page == state.page && a.ui.garage.getOrNull(a.ui.index)?.live?.id == live.id
    if (active && state.page != Page.RECORD) AccountStatus(a)
    key(live.id, state.page) {
        when (state.page) {
            Page.ADD -> { Heading("Tambah kendaraan"); AddVehicle(a) }
            Page.SCHEDULE -> ScheduleForm(a, v, live)
            Page.CORRECT -> CorrectForm(a, v, live)
            Page.SERVICE -> ServiceForm(a, v, live)
            Page.REMINDER, Page.SHOP -> {
                Heading(if (state.page == Page.SHOP) "Bengkel" else "Pengingat servis", live.name)
                if (state.page == Page.SHOP) Text("Catat servis yang sudah dilakukan. Pemesanan ke bengkel belum tersedia.",
                    style = Body, color = subdued)
                if (v.serviceProgress != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ServiceRing(v, remaining(v), "Interval " + km(requireNotNull(v.interval)))
                } else Text(remaining(v), style = Hero, color = ink)
                Panel {
                    PairLine("Di perangkat", km(v.estimate))
                    PairLine(if (a.deviceOnly) "Odometer awal" else "Tersinkron", km(v.official))
                    v.target?.let { PairLine("Target servis", km(it)) }
                    v.deadline?.let { PairLine("Batas waktu", it.pretty()) }
                }
                if (v.due && live.provisional) Notice("Pengingat sementara berdasarkan data perangkat.")
                if (!v.scheduled) Action("Atur servis berkala", R.drawable.ic_calendar_blank) { set(state.schedule()) }
                else Action(if (live.draft == null) "Catat servis" else "Tinjau draf servis", R.drawable.ic_wrench) {
                    set(state.openService())
                }
                if (!a.deviceOnly) {
                    if (v.due && !v.read && !live.provisional) Action("Tandai dibaca", primary = false,
                        enabled = a.ready()) { a.readReminder(live) }
                    if (v.due && live.provisional) Action("Sinkronkan", primary = false,
                        enabled = a.ready() && !a.refreshing) {
                        if (v.waiting.isEmpty()) a.evaluate(live) else a.refresh()
                    }
                    Action("Koreksi odometer", primary = false) { set(state.copy(page = Page.CORRECT, returnPage = state.page)) }
                }
            }
            Page.SYNC -> {
                if (a.deviceOnly) Heading("Di perangkat", "Rekaman GPS tersimpan di HP ini dan tidak diunggah.")
                else Heading("Sinkronisasi", "Data lokal dan data terakhir dari server")
                state.garage.forEach { car ->
                    Panel {
                        Text(car.live!!.name, style = Section, color = ink)
                        PairLine("Di perangkat", km(car.estimate))
                        if (a.deviceOnly) {
                            PairLine("Odometer awal", km(car.official))
                            PairLine("Perjalanan", car.events.count { it.countsAsTrip }.toString())
                        } else {
                            PairLine("Tersinkron", km(car.official))
                            PairLine("Menunggu", car.waiting.size.toString())
                        }
                        if (car.events.any { it.failed }) Notice("Ada perjalanan yang ditolak atau berkonflik.", warning = true)
                        if (car.live.draft != null) Text("Ada draf servis", style = Label, color = subdued)
                    }
                }
                if (!a.deviceOnly) Action("Sinkronkan sekarang", R.drawable.ic_arrows_clockwise,
                    enabled = a.signed && !a.refreshing && !a.busy) { a.refresh() }
            }
            Page.PREPARE -> Prepare(a, state, live, set)
            Page.TRANSFER -> Transfer(a, live)
            Page.RECORD -> Recording(live)
            Page.REVIEW -> Review(a, live)
            Page.DETAIL -> {
                val car = if (state.returnPage == Page.HISTORY) state.historyVehicle else v
                val item = car.events.find { it.eventId == state.detailId }
                Heading(if (item?.type == Category.SERVICE) "Detail servis" else "Detail perjalanan", car.live?.name)
                if (item == null) Notice("Data ini sudah berubah. Buka kembali riwayat.")
                else Panel {
                    PairLine("Tanggal", item.day.pretty())
                    if (item.type == Category.SERVICE) {
                        PairLine("Pekerjaan", item.job)
                        PairLine("Panel", km(item.meters))
                        if (item.reason.isNotBlank()) PairLine("Catatan", item.reason)
                        item.next?.let { PairLine("Target berikutnya", km(it)) }
                    } else {
                        val start = Instant.ofEpochMilli(item.instant).atZone(ZoneId.systemDefault())
                        val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
                        PairLine("Mulai", time.format(start))
                        PairLine("Selesai", time.format(start.plusSeconds(item.seconds.toLong())))
                        PairLine("Jarak", measuredDistance(item.meters))
                        PairLine("Durasi", durationLabel(item.seconds))
                        PairLine("Rata-rata", speedText(item.meters,item.seconds))
                        PairLine("Puncak", item.peak?.let { formatSpeed(it) } ?: "—")
                        PairLine("Kualitas", if (item.partial) "Sebagian" else "Baik")
                        PairLine("Status", when { a.deviceOnly -> "Tersimpan di HP"; item.failed -> "Perlu ditinjau"; item.synced -> "Tersinkron"; else -> "Menunggu" })
                    }
                }
            }
            Page.STATS -> { a.historyStatus?.let { Notice(it) }; Statistics(state, set) }
            Page.PRIVACY -> About(state,set)
            else -> Heading("Strive")
        }
    }
}

@Composable private fun ScheduleForm(a: AccountController, v: Vehicle, live: LiveVehicle) {
    Heading("Servis berkala", live.name)
    if (v.scheduled) { Notice("Jadwal sudah aktif. Buka kembali pengingat."); return }
    var mode by remember { mutableIntStateOf(0) }
    val distance = mode != 1
    val time = mode != 0
    var last by remember { mutableStateOf("") }
    var step by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var months by remember { mutableStateOf("") }
    val limit = if (a.deviceOnly) v.estimate else v.official
    val panel = if (distance) parseKm(last)?.takeIf { it <= limit } else null
    val interval = if (distance) parseKm(step)?.takeIf { it in 1..1000000000L } else null
    val day = if (time) validDate(date, v.today) else null
    val count = if (time) months.toIntOrNull()?.takeIf { it in 1..120 } else null
    Options(listOf("Jarak", "Waktu", "Keduanya"), mode) { mode = it }
    if (distance) {
        PairLine(if (a.deviceOnly) "Odometer perangkat" else "Odometer resmi", km(limit))
        Input("Panel saat servis terakhir (km)", last, KeyboardType.Decimal) { last = it }
        Input("Interval servis (km)", step, KeyboardType.Decimal) { step = it }
        if (last.isNotBlank() && panel == null) Notice("Panel harus antara nol dan odometer saat ini.")
        if (panel != null && interval != null) PairLine("Target", km(panel + interval))
    }
    if (time) {
        Input("Tanggal servis (YYYY-MM-DD)", date) { date = it }
        Input("Interval 1–120 bulan", months, KeyboardType.Number) { months = it }
        if (date.isNotBlank() && day == null) Notice("Isi tanggal yang valid hingga hari ini.")
        if (day != null && count != null) PairLine("Servis berikutnya", day.plusMonths(count.toLong()).pretty())
    }
    val valid = (!time || (day != null && count != null)) &&
        (!distance || (interval != null && panel != null && panel + interval <= 10000000000L))
    Action("Simpan jadwal", R.drawable.ic_check, enabled = a.ready() && valid) {
        a.schedule(CreateScheduleCommand(live.id, live.version, ScheduleMode.entries[mode],
            panel, day?.toString(), interval, count, zone = ZoneId.systemDefault().id))
    }
}

private fun validDate(text: String, today: LocalDate) =
    runCatching { LocalDate.parse(text) }.getOrNull()?.takeIf { it <= today && it.year >= 1900 }

@Composable private fun CorrectForm(a: AccountController, v: Vehicle, live: LiveVehicle) {
    Heading("Koreksi odometer", live.name)
    var panel by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    val meters = parseKm(panel)
    PairLine("Estimasi perangkat", km(v.estimate))
    Input("Panel aktual (km)", panel, KeyboardType.Decimal) { panel = it }
    Input("Alasan koreksi", reason, max = 500) { reason = it }
    var command by remember { mutableStateOf<CorrectOdometerCommand?>(null) }
    Action("Periksa koreksi", enabled = a.ready() && meters != null && reason.isNotBlank()) {
        command = CorrectOdometerCommand(live.id,live.version,requireNotNull(meters),observationTime(),reason.trim())
    }
    command?.let { c ->
        ConfirmDialog("Konfirmasi koreksi", "Panel baru " + km(c.panelM) + ". Riwayat lama tetap tersimpan. " + c.reason,
            "Konfirmasi", { command = null }) { command = null; a.correct(c) }
    }
}

@Composable private fun ServiceForm(a: AccountController, v: Vehicle, live: LiveVehicle) {
    val draft = live.draft
    Heading(if (draft == null) "Catat servis" else "Tinjau draf servis", live.name)
    if (draft != null) {
        Panel {
            PairLine("Pekerjaan", draft.workType)
            PairLine("Tanggal", draft.serviceDate)
            PairLine("Panel aktual", km(draft.panelM))
            PairLine("Estimasi", km(v.estimate))
            draft.notes?.let { PairLine("Catatan", it) }
            v.interval?.let { PairLine("Target berikutnya", km(draft.panelM + it)) }
        }
        if (draft.cycleId != live.cycle || draft.state != ServiceDraftState.DRAFT)
            Notice("Draf ini perlu diperiksa. Siklus berubah atau server menolak data.", warning = true)
        else {
            if (a.deviceOnly) Notice("Draf tersimpan hanya di HP ini. Konfirmasi resmi memerlukan akun terhubung.")
            else Notice("Konfirmasi akan menutup siklus servis setelah semua perjalanan tersinkron.")
            var approve by remember { mutableStateOf(false) }
            if (!a.deviceOnly) Action("Konfirmasi servis", enabled = a.ready() && v.waiting.isEmpty()) { approve = true }
            if (approve) ConfirmDialog("Simpan servis?", draft.workType + " · " + km(draft.panelM),
                "Simpan ke server", { approve = false }) { approve = false; a.commit(draft.serviceId) }
        }
        var discard by remember { mutableStateOf(false) }
        if (draft.baseVersion == null || draft.state != ServiceDraftState.DRAFT) {
            Action("Hapus draf", primary = false, enabled = !a.busy) { discard = true }
            if (discard) ConfirmDialog("Hapus draf?", "Draf di perangkat ini akan dihapus.", "Hapus",
                { discard = false }) { discard = false; a.discard(draft.serviceId) }
        }
        return
    }
    var panel by remember { mutableStateOf("") }
    var day by remember { mutableStateOf(v.today.toString()) }
    var job by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    val cycle = remember { live.cycle }
    val meters = parseKm(panel)
    val date = validDate(day, v.today)
    PairLine("Estimasi", km(v.estimate))
    Input("Odometer aktual (km)", panel, KeyboardType.Decimal) { panel = it }
    Input("Tanggal servis (YYYY-MM-DD)", day) { day = it }
    Input("Pekerjaan", job, max = 120) { job = it }
    Input("Catatan", notes, max = 1000) { notes = it }
    if (date == null) Notice("Periksa tanggal servis.")
    if (meters != null && meters != v.estimate) Notice("Nilai panel berbeda. Jelaskan selisih pada catatan.")
    if (cycle != live.cycle) Notice("Siklus berubah. Buka ulang formulir ini.")
    Action("Simpan draf", R.drawable.ic_check, enabled = !a.busy && job.isNotBlank() &&
        date != null && meters != null && (meters == v.estimate || notes.isNotBlank()) && cycle != null && cycle == live.cycle) {
        a.save(ServiceDraftInput(live.id,requireNotNull(meters),observationTime(),
            requireNotNull(date).toString(),job.trim(),notes.trim().ifBlank { null }),cycle)
    }
}

@Composable private fun Prepare(a: AccountController, state: PreviewState, live: LiveVehicle, set: Change) {
    val context = LocalContext.current
    Heading("Persiapan perjalanan", live.name)
    VehicleArt(state.index, Modifier.fillMaxWidth().heightIn(max = 136.dp))
    if (!live.writer) {
        Notice("Kendaraan ini direkam dari perangkat lain. Alihkan sumber sebelum mulai.")
        Action("Alihkan ke perangkat ini", enabled = a.ready()) {
            set(state.copy(page = Page.TRANSFER, returnPage = Page.PREPARE))
        }
        return
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) a.start(context,live.id)
        else a.message = "Izinkan lokasi presisi saat aplikasi digunakan. Jika izin diblokir, buka pengaturan perangkat."
    }
    Notice("Gunakan saat berhenti di tempat aman. Perekaman memerlukan lokasi presisi dan layanan lokasi yang aktif.", R.drawable.ic_map_pin)
    if (a.deviceOnly) Notice("Jarak, waktu dan kecepatan diukur dari GPS. Ringkasan disimpan hanya di HP ini.")
    else if (!a.signed) Notice("Masuk kembali untuk merekam.")
    Action(if (a.starting) "Menyiapkan GPS…" else "Mulai perjalanan", R.drawable.ic_play_fill, enabled = a.ready()) {
        val location = context.getSystemService(android.location.LocationManager::class.java)
        val on = runCatching { location?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) == true }.getOrDefault(false)
        when {
            !on -> a.message = "Aktifkan GPS di pengaturan perangkat."
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ->
                a.start(context,live.id)
            else -> permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }
}

@Composable private fun Transfer(a: AccountController, live: LiveVehicle) {
    Heading("Alihkan sumber GPS", live.name)
    Notice("Sinkronkan semua perjalanan di perangkat lama terlebih dahulu. Rekaman yang belum dikirim berisiko konflik.", warning = true)
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    Input("Kata sandi akun", password, KeyboardType.Password, 512) { password = it }
    Action("Tinjau pengalihan", enabled = password.isNotEmpty() && a.ready()) { confirm = true }
    if (confirm) ConfirmDialog("Jadikan sumber aktif?", "Perangkat lama tidak lagi dapat merekam kendaraan ini.",
        "Saya paham, alihkan", { confirm = false }) {
        confirm = false
        a.transfer(TransferSourceCommand(live.id,live.version,true),password)
        password = ""
    }
}

private fun formatSpeed(speed: Double) = String.format(Locale.forLanguageTag("id-ID"), "%.1f km/jam", speed)

internal fun id.laju.core.location.RecorderSnapshot.currentKmh(): Double? {
    if (!recording || waitingForFix || gpsWeak) return null
    return liveSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }?.times(3.6)
}

internal fun elapsedClock(seconds: Int) = String.format(Locale.ROOT, "%02d:%02d:%02d",
    seconds / 3600, seconds / 60 % 60, seconds % 60)

@Composable internal fun measuredDistance(meters: Long) =
    if (meters < 1000) "${digits(meters)} m" else km(meters)

@Composable private fun Recording(live: LiveVehicle) {
    val rec by TripRecorderService.snapshot.collectAsStateWithLifecycle()
    val speed = rec.currentKmh()
    val seconds = (rec.elapsedNs / 1_000_000_000L).toInt().coerceAtLeast(0)
    val meters = id.laju.core.domain.OdometerMath.finalizeDistanceMeters(rec.distanceM)
    Text(live.name, style = Section, color = ink)
    val status = when {
        rec.waitingForFix -> "Menunggu lokasi akurat"
        rec.gpsWeak -> "Sinyal GPS lemah"
        speed == null -> "Kecepatan GPS belum tersedia"
        else -> "GPS aktif"
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(status, style = Label, color = subdued)
        Spacer(Modifier.height(12.dp))
        Text(speed?.let { String.format(Locale.forLanguageTag("id-ID"), "%.1f", it) } ?: "—",
            style = (if (wideText) Hero else Speed).copy(fontFeatureSettings = "tnum"), color = ink)
        Text("km/jam", style = Strong, color = subdued)
    }
    StudioList {
        PairLine("Jarak", measuredDistance(meters), live = true)
        Rule()
        PairLine("Durasi", elapsedClock(seconds), live = true)
        Rule()
        PairLine("Rata-rata", if (seconds > 0 && meters > 0) formatSpeed(rec.distanceM * 3_600_000_000.0 / rec.elapsedNs) else "—", live = true)
    }
    if (rec.lastOutcome == "checkpoint_failed") Text("Belum bisa menyimpan progres. Periksa ruang penyimpanan setelah berhenti.",
        style = Small, color = ink)
    Text("Gunakan ponsel hanya saat kendaraan berhenti.", style = Small, color = subdued)
}

@Composable private fun Review(a: AccountController, live: LiveVehicle) {
    val row = a.session ?: return
    Text("Perjalanan terputus", style = Title, color = ink)
    Text(live.name, style = Body, color = subdued)
    row.reviewDistanceM?.let {
        PairLine("Jarak terukur", km(it.toLong()))
        Action("Simpan perjalanan sebagian", enabled = !a.busy) { a.review(row.tripId,true) }
    }
    var ask by remember { mutableStateOf(false) }
    Action("Buang rekaman", primary = false, enabled = !a.busy) { ask = true }
    if (ask) ConfirmDialog("Buang rekaman?", "Jarak ini tidak akan ditambahkan.", "Buang", { ask = false }) {
        ask = false; a.review(row.tripId,false)
    }
}
