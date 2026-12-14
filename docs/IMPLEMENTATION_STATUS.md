# LAJU — Implementation Status & Frontend Handoff Checklist

**Diperbarui:** 15 Desember 2026 · **Cabang:** `feature/r1-android-data` (di atas audit `450c1dd`)
**Status keseluruhan:** **PROTOTYPE.** Backend cloud (R3) sudah berjalan dan teruji lokal. Sisi Android kini punya lapisan data lokal (Room + outbox + WorkManager) dan engine `gps-1` + foreground service, belum ada UI dan belum diuji di perangkat. GATE-0 sampai GATE-5 belum lulus.

Legenda: `[x]` selesai dan ada bukti · `[~]` sebagian · `[ ]` belum. Penanda **FE** = tugas tim frontend, **BE** = tugas backend/pemilik.

## 1. Bukti verifikasi yang benar-benar dijalankan

| Perintah | Lingkungan | Hasil |
|---|---|---|
| `check.ps1` (deno fmt, lint, check, `deno task test`) | Docker lokal: PostgreSQL 17, GoTrue, PostgREST (image di-pin digest) | **PASS** — 2 suite, 19 langkah, 0 gagal |
| `check.ps1 -Android` (`assembleDebug lintDebug testDebugUnitTest`, dependency verification strict), 15 Des | JDK Android Studio, SDK API 37 lokal | **PASS** — 35 unit test JVM (OdometerMath 10, Gps1Reducer 19, Outbox/Payload 6), 0 gagal; lint 0 error (8 warning lama: versi baru tersedia, ikon aplikasi) |
| `gitleaks git .` | Riwayat git lokal | Tidak ada kebocoran |
| `gitleaks dir android/app/src`, `gitleaks dir docs`, 15 Des | Working tree | Tidak ada kebocoran |

Belum dijalankan: perangkat fisik (termasuk semua uji lifecycle/lapangan `gps-1` dan DAO Room), instrumented test, Supabase hosted, MobSF/ZAP, benchmark.

## 2. Backend Supabase (`supabase/`) — R3

- [x] Skema privat `laju_private`, composite FK, constraint bisnis (meter integer, plausibilitas trip, mode jadwal)
- [x] RLS + `FORCE RLS` di semua tabel; role `laju_runtime` tanpa DELETE, tanpa BYPASSRLS
- [x] Identitas owner per transaksi (`set_config('laju.owner_id', …, true)`); uji pool reuse A → B → tanpa konteks
- [x] Verifikasi JWT ES256 via JWKS + cek sesi online ke GoTrue `/user` (token yang sudah logout ditolak)
- [x] Registrasi tertutup (ST01); akun dibuat oleh operator
- [x] Idempotency-Key + identitas event: retry 5× tidak menggandakan meter; payload beda = 409
- [x] Trip: cek source aktif, anchor, cycle, overlap, batas kecepatan 70 m/s, aturan gap GOOD/PARTIAL
- [x] Pengingat: satu per siklus (jarak/waktu digabung), "dibaca" ≠ "selesai"
- [x] Servis: tutup siklus sekali, target berikutnya, tolak tanggal mundur/masa depan
- [x] Koreksi panel: alasan wajib, tolak panel di bawah anchor fisik, histori trip tidak diubah
- [x] Reconcile berbasis identitas event (REPEATABLE READ)
- [x] Reauth sekali pakai, terikat sesi dan aksi (ADR-0001) untuk transfer source dan hapus akun
- [x] Kuota atomik di DB per kelas endpoint (429 + Retry-After)
- [x] Validasi ketat: field tak dikenal ditolak, batas ukuran body (413), envelope error standar
- [x] Log operasional tanpa token/PII/koordinat
- [x] Kontrak `contracts/openapi.yaml` (19 operasi) + fixture `contracts/fixtures/maintenance.json`
- [~] **Hapus akun:** API hanya mencatat `PENDING` dan mengunci akun. **BE:** belum ada proses purge yang mengubah status ke `DATA_PURGED`/`CONFIRMED` (runbook OPERATIONS belum diterapkan)
- [ ] **BE:** deploy ke Supabase hosted, provisioning `laju_runtime`, uji pool hosted (butuh izin pemilik)
- [ ] **BE:** jadwal `cleanup_expired_operational_rows` (fungsi sudah ada, penjadwalnya belum)
- [ ] **BE:** CI GitHub Actions (R0.4) belum ada

## 3. Android core (`android/app/src/main/java/id/laju/`)

- [x] `core.model` — model domain murni (tanpa Android/HTTP)
- [x] `core.domain.OdometerMath` — rumus PRD §8 (B01, B03–B06, bulan kalender, plausibilitas, format "1 m lagi")
- [x] `core.domain.Repositories` — kontrak `VehicleRepository`, `TripRepository`, `SyncCoordinator`
- [x] `core.network.LajuApiClient` — client HTTPS-only, tanpa redirect, Idempotency-Key, pemetaan error
- [x] Manifest aman: `allowBackup=false`, cleartext dilarang. Izin lokasi hanya foreground (coarse/fine, FGS location, notifikasi); **tanpa** `ACCESS_BACKGROUND_LOCATION` (TRACKING_ENGINE §3)
- [x] `core.designsystem.LajuTokens` dan `feature.UiStates` (kontrak state, fixture sintetis)
- [~] Client baru mencakup sebagian endpoint: me, vehicles, trips, reminders, services, adjustments, reconcile, status hapus akun. **Belum:** create vehicle, schedule, service, adjustment, source transfer, reauth, reminder read/evaluate, request deletion
- [x] Pagination: `listVehicles`/`listTrips` mengembalikan `Page(items, nextCursor)`
- [x] `core.domain.tracking.Gps1` — reducer `gps-1` deterministik murni Kotlin (gate identitas/umur/monotonik/mock/akurasi/gap/lompatan, klasifikasi gerak, kualitas GOOD/PARTIAL/INVALID, checkpoint tanpa koordinat, `recover()`) — 19 replay test
- [x] `core.database.LajuDatabase` (R1.2) — Room, **satu file DB per akun** (`laju-<sha256>.db`): `vehicle_snapshot`, `trip_session` (checkpoint), `trip_local` (immutable), `outbox` (lease), `reminder_local` (unik per kendaraan+siklus). Finalisasi trip + outbox + status sesi dalam **satu transaksi**; satu sesi aktif per perangkat (compare-and-set); snapshot hanya diganti oleh versi yang lebih baru. Tabel `device_source` (A08): HP hanya boleh merekam jika `active_source_id` kendaraan = source milik HP ini
- [x] `core.data.CanonicalTripPayload` — body JSON kanonik dibekukan saat finalisasi; retry mengirim byte yang sama + Idempotency-Key yang sama
- [x] `core.data.LocalTripStore` — siklus sesi (mulai → checkpoint → selesai/review/buang), pemulihan setelah proses mati (jadi PARTIAL untuk direview, tidak menyambung otomatis), proyeksi `estimasi lokal = snapshot resmi + trip yang belum tercakup`, pengingat provisional berbasis jarak
- [~] Pengingat provisional berbasis **waktu** belum ada (butuh zona/tanggal siklus di snapshot lokal, R1.3)
- [x] `core.data.OutboxSync` (R3.5) — `OutboxDrainer` + `OutboxSyncWorker` (WorkManager, unik per akun): klaim dengan lease, 401/403 → tahan antrean, 409/404 → konflik, 400/413/422 → ditolak, 429/5xx/offline → backoff (30 s … 6 j, hormati Retry-After), refresh snapshot setelah sukses + `refreshGarage()` menarik semua snapshot kendaraan (mengikuti `next_cursor`)
- [~] `core.location.TripRecorderService` (R2.2–R2.3) — satu foreground service `location`, Fused Location 1 Hz / min 500 ms, reducer serial, checkpoint ±5 s, stop = lepas sensor lalu finalisasi. **Belum diuji di perangkat fisik** (TE lifecycle, layar mati, izin dicabut, daya)
- [ ] Session vault/Keystore, login, logout (R1.5) — belum ada. `LajuRuntime.sync` (`SyncEnvironment`) masih `null`, jadi worker menahan antrean dan service menolak mulai sampai login tersambung
- [ ] Backup terenkripsi, ekspor JSON/CSV, restore (R4.4–R4.5) — belum ada

## 4. Status fitur PRD (F01–F15)

| ID | Fitur | Backend | Android | Catatan |
|---|---|---|---|---|
| F01 | Akun & identitas | [x] | [ ] | UI login, vault sesi, isolasi cache per akun |
| F02 | Garasi | [x] | [~] | Client: list/get saja |
| F03 | Persiapan perjalanan | — | [~] | Kunci kendaraan/source/siklus/anchor + satu sesi aktif sudah ada; layar pilih kendaraan & alur izin belum |
| F04 | Tracking offline | — | [~] | Engine `gps-1` + service siap; layar rekam & uji lapangan belum |
| F05 | Pemulihan sesi | — | [~] | Checkpoint 5 s + `recoverAfterProcessDeath()` siap; layar review belum, harus dipanggil saat app start |
| F06 | Sinkronisasi aman | [x] | [~] | Outbox + WorkManager siap; butuh login (R1.5) untuk benar-benar mengirim; reconcile berbasis membership belum dipakai worker |
| F07 | Pengingat | [x] | [~] | Provisional berbasis jarak ada; berbasis waktu belum |
| F08 | Pencatatan servis | [x] | [ ] | Draf offline + commit |
| F09 | Riwayat | [x] | [~] | Client list ada, layar belum |
| F10 | Privasi & kontrol | [x] | [~] | Izin foreground saja, koordinat tidak disimpan/dikirim/di-log; layar izin & penjelasan belum |
| F11 | Koreksi odometer | [x] | [ ] | |
| F12 | Portabilitas & recovery | — | [ ] | `LAJU-BACKUP-1` |
| F13 | Kelola akun/data | [~] | [ ] | Purge server belum ada |
| F14 | Preferensi tampilan | — | [~] | Token light/dark ada; Compose, TalkBack, text scaling belum |
| F15 | Statistik/Inggris (P1) | — | [ ] | Setelah P0 |

## 5. Checklist tim frontend (urut sesuai ROADMAP)

Baca dulu: `docs/DESIGN.md` (token, UI01–UI10, UX01–UX20), `contracts/openapi.yaml`, `feature/UiStates.kt`.

1. [~] **Keputusan pemilik:** Room, coroutines, WorkManager, Play Services Location, JUnit **sudah disetujui dan terpasang** (15 Des). Compose, Hilt, Ktor/OkHttp, kotlinx.serialization **belum** — setujui dulu lalu jalankan Gradle dengan `--write-locks --write-verification-metadata sha256`. Build memakai verifikasi strict, jadi library baru gagal tanpa langkah ini. Lihat C09/C10 di `CONFLICT_RESOLUTION.md`
2. [ ] R1.6 — Ganti `MainActivity` (Views) dengan Compose + tema System/Light/Dark dari `LajuTokens`; font Manrope/Inter bundled; ikon Phosphor resmi
3. [~] R1.2 — Room per akun + outbox transaksional **sudah ada** (`core.database`, `core.data`). UI tinggal mengamati `Flow` (`LocalTripStore.observeLocalEstimate`, `TripRecorderService.snapshot`, `OutboxDao.observeQueued`); jangan panggil `LajuApiClient` langsung dari layar
4. [ ] R1.3–R1.4 — Garasi, dashboard (resmi vs lokal), riwayat, form servis/koreksi sebagai draf
5. [ ] R1.5 — Login, vault sesi (Keystore), logout dengan kontrol antrean
6. [ ] R2.4 — Layar rekam: tunggu GPS, metrik live, GPS lemah, offline, pemulihan. Engine siap: mulai dengan `TripRecorderService.start(context, ownerId, vehicleId)` **dari layar yang terlihat** setelah izin diberikan, berhenti dengan `stop(context)`, amati `TripRecorderService.snapshot`
7. [ ] R4.2–R4.3 — Semua state (kosong, loading, error, offline, izin, konflik), TalkBack, text scaling 200%, touch target 48 dp, reduced motion
8. [ ] Catat referensi UI di `docs/design/references/UIxx.md` sebelum layar final (folder belum ada)
9. [ ] Semua teks di `strings.xml` bahasa Indonesia; jangan hardcode string di Kotlin

Aturan yang tidak boleh dilanggar: animasi UI tidak boleh mengubah angka resmi (jarak, durasi, rata-rata); jangan menambah HTTP stack kedua; jangan menampilkan "Saatnya servis" sebelum sisa benar-benar 0 m. Sesi yang menunggu review (`REVIEW_REQUIRED`) **memblokir** perekaman baru sampai pemilik memilih simpan (`acceptReview`) atau buang (`discardReview`); layar review wajib ada sebelum layar rekam dirilis.

## 6. Celah yang diketahui (hasil audit 14 Des 2026)

| # | Tingkat | Temuan | Status |
|---|---|---|---|
| A1 | Mayor | `LajuApiClient` crash (exception lolos) jika body bukan JSON (mis. HTML 502 dari gateway) atau enum tak dikenal | **Diperbaiki:** dikembalikan sebagai `INVALID_RESPONSE` |
| A2 | Mayor | Tidak ada unit test Kotlin; `testDebugUnitTest` lulus kosong | **Diperbaiki:** 35 unit test JVM (OdometerMath FX01–FX11, reducer `gps-1`, kebijakan outbox, payload kanonik). DAO Room belum diuji (butuh instrumented test + perangkat) |
| A3 | Mayor | Purge hapus akun tidak pernah berjalan (status berhenti di `PENDING`) | Terbuka (BE) |
| A4 | Minor | `next_cursor` dibuang oleh client, halaman berikutnya tak bisa diambil | **Diperbaiki:** `Page<T>` |
| A5 | Minor | Repository bersifat blocking; memanggilnya di main thread memicu `NetworkOnMainThreadException` | Terbuka, selesai saat migrasi `suspend` (C10) |
| A6 | Minor | Teks tampilan Indonesia di-hardcode di `OdometerMath.format*` (domain), bukan string resource | Terbuka |
| A7 | Minor | Komentar `normalizePath` mengklaim mendukung `/functions/v1/api-v1/v1/...`; dengan prefix itu route tidak cocok. Runtime Supabase membuang prefix tersebut, jadi aman saat deploy | Catatan |
| A8 | Dok | `AGENTS.md §14` dan `ROADMAP.md` masih menyebut OPERATIONS "pending"; checklist R0 tidak diperbarui | **Diperbaiki** |
| A9 | Dok | Penyimpangan Ktor→HttpURLConnection dan Compose→Views tidak tercatat | **Dicatat** sebagai C09 (OPEN) dan C10 (PARTIAL: Room sudah, Compose/Hilt belum) |
| A10 | Proses | Base OSS02 ditandai "APPROVED" di `UPSTREAM_REGISTER.md`; AGENTS §3 mensyaratkan persetujuan pemilik | Perlu konfirmasi pemilik |
| A11 | Mayor | Sesi yatim setelah proses mati tidak pernah dipulihkan | **Diperbaiki:** dipanggil di awal setiap Start. `SyncEnvironment` (login) masih terbuka → R1.5 |
| A14 | Mayor | Dua HP dengan akun sama bisa merekam kendaraan yang sama (melanggar A08) | **Diperbaiki:** `device_source`; **FE/BE:** panggil `LocalTripStore.confirmDeviceSource()` setelah create-vehicle/transfer source sukses (endpoint client belum ada) |
| A15 | Mayor | Snapshot kendaraan tidak pernah diisi sebelum trip pertama, jadi rekam tidak bisa dimulai | **Diperbaiki:** `refreshGarage()` di worker |
| A16 | Mayor | Android 14+: `startForeground(location)` tanpa izin → crash | **Diperbaiki:** cek izin sebelum start + tangkap `SecurityException` |
| A17 | Minor | Event GPS dan tick bisa diproses bersilangan saat checkpoint menulis DB | **Diperbaiki:** `Mutex` adil per event |
| A18 | Minor | Pengingat provisional siklus lama tidak terhapus; kolom `server_time` berisi jam HP | **Diperbaiki:** dibersihkan saat snapshot baru; kolom diganti `fetched_at_ms` |
| A12 | Minor | Play Services Location berlisensi proprietary (Android SDK License); perangkat tanpa Google Play services tidak bisa merekam | Dicatat di `UPSTREAM_REGISTER.md`; sesuai baseline FLP |
| A13 | Proses | Checksum dependensi baru ditulis Gradle dari repositori resmi via HTTPS (trust on first use), belum dicek tanda tangan PGP | Dicatat |
