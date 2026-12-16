# Strive · Status implementasi LAJU

**16 Desember 2026 · Prototipe** · [PR #1](https://github.com/Maliq-dlt/Laju/pull/1) dan perbaikan di [b4e1105](https://github.com/Maliq-dlt/Laju/commit/b4e1105).

Android menjalankan Strive di varian `debug`. Versi iOS menampilkan demo web lokal. [Perbandingan fitur](../README.md) menjelaskan batas setiap platform. Belum ada keputusan rilis untuk GATE-0 sampai GATE-5.

`[x]` berarti implementasi tersedia pada lingkup yang disebut, `[~]` berarti sebagian, `[ ]` berarti belum tersedia. Bukti pengujian dicatat terpisah.

## 1. Hasil verifikasi lokal

| Perintah | Lingkungan | Hasil |
|---|---|---|
| `check.ps1 -Android` · backend | Deno, PostgreSQL 17, GoTrue dan PostgREST dalam Docker lokal | Format, lint dan pemeriksaan tipe lulus. 2 suite, 20 langkah, 0 gagal. |
| `check.ps1 -Android` · Android | SDK API 37, Gradle 9.8.0, verifikasi dependensi ketat | Build debug berhasil. Laporan JVM memuat 80 tes, 0 gagal dan 0 dilewati. Gradle menggunakan kembali hasil tes saat verifikasi dokumentasi. Lint mencatat 0 error dan 11 peringatan. |
| `node --test ios-preview/demo-auth.test.cjs` | Node.js | 3 tes lulus untuk pemisahan profil dan alur masuk atau daftar. |

Lihat [validasi awal Strive](STRIVE_FINAL_VALIDATION_2026-12-16.md) untuk hasil pada revisi sebelumnya dan [CI backend](https://github.com/Maliq-dlt/Laju/actions/runs/49694200764) untuk perbaikan berikutnya. Verifikasi hosted, perangkat fisik, akurasi GPS, konsumsi daya, build Xcode dan pengujian rilis masih terbuka.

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
- [x] **Hapus akun:** API mencatat `PENDING` dan mengunci akun; operator menjalankan purge → `DATA_PURGED`, hapus Auth identity → `CONFIRMED` (ADR-0002, OPERATIONS §13). Tombstone tanpa PII memblok token lama
- [ ] **BE:** deploy ke Supabase hosted, provisioning `laju_runtime`, uji pool hosted (butuh izin pemilik)
- [ ] **BE:** jadwal `cleanup_expired_operational_rows` (fungsi sudah ada, penjadwalnya belum)
- [x] **BE:** CI GitHub Actions dasar (`.github/workflows/ci.yml`, read-only `GITHUB_TOKEN`, nol secret produksi, pinned action SHA sesuai SECURITY §8.3)

## 3. Android core (`android/app/src/main/java/id/laju/`)

- [x] `core.model` — model domain murni (tanpa Android/HTTP)
- [x] `core.domain.OdometerMath` — rumus PRD §8 (B01, B03–B06, bulan kalender, plausibilitas, format "1 m lagi")
- [x] `core.domain.Repositories` — kontrak `VehicleRepository`, `TripRepository`, `SyncCoordinator`
- [x] `core.network.LajuApiClient` — client HTTPS-only, tanpa redirect, Idempotency-Key, pemetaan error
- [x] Manifest aman: `allowBackup=false`, cleartext dilarang. Izin lokasi hanya foreground (coarse/fine, FGS location, notifikasi); **tanpa** `ACCESS_BACKGROUND_LOCATION` (TRACKING_ENGINE §3)
- [x] `core.designsystem.LajuTokens` dan `feature.UiStates` (kontrak state, fixture sintetis)
- [x] Client mencakup **19/19** operasi OpenAPI. Perintah tulis memakai objek perintah (`core.model.Commands`) yang membawa ID + Idempotency-Key sendiri: ulangi dengan objek yang sama, server tidak akan menerapkan dua kali
- [x] Pagination: `listVehicles`/`listTrips` mengembalikan `Page(items, nextCursor)`
- [x] `core.domain.tracking.Gps1` — reducer `gps-1` deterministik murni Kotlin (gate identitas/umur/monotonik/mock/akurasi/gap/lompatan, klasifikasi gerak, kualitas GOOD/PARTIAL/INVALID, checkpoint tanpa koordinat, `recover()`) — 19 replay test
- [x] `core.database.LajuDatabase` (R1.2) — Room, **satu file DB per akun** (`laju-<sha256>.db`): `vehicle_snapshot`, `trip_session` (checkpoint), `trip_local` (immutable), `outbox` (lease), `reminder_local` (unik per kendaraan+siklus). Finalisasi trip + outbox + status sesi dalam **satu transaksi**; satu sesi aktif per perangkat (compare-and-set); snapshot hanya diganti oleh versi yang lebih baru. Tabel `device_source` (A08): HP hanya boleh merekam jika `active_source_id` kendaraan = source milik HP ini
- [x] `core.data.CanonicalTripPayload` — body JSON kanonik dibekukan saat finalisasi; retry mengirim byte yang sama + Idempotency-Key yang sama
- [x] `core.data.LocalTripStore` — siklus sesi (mulai → checkpoint → selesai/review/buang), pemulihan setelah proses mati (jadi PARTIAL untuk direview, tidak menyambung otomatis), proyeksi `estimasi lokal = snapshot resmi + trip yang belum tercakup`, pengingat provisional berbasis jarak
- [x] Pengingat provisional berbasis **waktu** (F07): aturan sama dengan server (`tanggal hari ini di zona siklus >= due_date`), zona siklus kini disimpan di snapshot, dijalankan saat app dibuka dan setelah tiap sinkron; satu pengingat per siklus, tidak pernah dobel dengan yang resmi
- [x] Reconcile berbasis membership (F06, U40): sebelum mengirim ulang kiriman yang hasilnya tidak pasti (pernah dicoba atau hasil restore), drainer bertanya ke server. Sudah diterapkan dengan isi sama → DONE tanpa request kedua; ID sama isi beda → CONFLICT; belum ada → kirim seperti biasa. Pembanding isi = `payload_hash` server, direplikasi di `TripPayloadHash` dan dicek silang dengan vector dari kode server
- [x] Draf servis offline (F08, U52): `CloudCommands.saveServiceDraft` (lokal, satu draf terbuka per kendaraan, tidak menutup siklus resmi) dan `commitServiceDraft` (trip harus tuntas → reconcile apakah servis sudah tercatat → validasi ulang siklus → kirim dengan ID dan Idempotency-Key tetap). Siklus berubah → `DraftOutdated` untuk direview pemilik, tidak dipindah diam-diam
- [x] Pemulihan sesi saat app dibuka (F05): `LajuApp` menjalankan pemulihan sekali per akun per proses lewat `SessionRecovery` (dikunci bersama tombol Start, jadi sesi yang baru dibuka tidak pernah dianggap yatim)
- [x] Hapus data lokal (F13, SECURITY §11): `SessionManager.wipeLocalData` menghapus DB, token, dan kunci Keystore akun di HP ini saja; ditolak saat merekam; data yang belum terkirim hanya dibuang dengan persetujuan eksplisit; tidak mengklaim data cloud ikut terhapus
- [x] `core.data.OutboxSync` (R3.5) — `OutboxDrainer` + `OutboxSyncWorker` (WorkManager, unik per akun): klaim dengan lease, 401/403 → tahan antrean, 409/404 → konflik, 400/413/422 → ditolak, 429/5xx/offline → backoff (30 s … 6 j, hormati Retry-After), refresh snapshot setelah sukses + `refreshGarage()` menarik semua snapshot kendaraan (mengikuti `next_cursor`)
- [~] `core.location.TripRecorderService` (R2.2–R2.3) — satu foreground service `location`, Fused Location 1 Hz / min 500 ms, reducer serial, checkpoint ±5 s, stop = lepas sensor lalu finalisasi. **Belum diuji di perangkat fisik** (TE lifecycle, layar mati, izin dicabut, daya)
- [~] `core.auth` (R1.5) — `GoTrueClient` mendukung email dan Google PKCE sesuai konfigurasi server. Pendaftaran produksi tetap tertutup. Setelah `/v1/me` mengonfirmasi akun aktif, `SessionVault` menyimpan sesi, email dan penanda proyek dengan kunci Keystore. Garasi lokal dapat dibuka kembali tanpa jaringan. Pencabutan akun di server baru bisa diperiksa saat terhubung. Logout mengunci data lokal dan mempertahankan antrean akun.
- [x] `core.data.CloudCommands` — daftar kendaraan (perangkat ini jadi writer source), transfer source (reauth password → bukti sekali pakai), jadwal, servis, koreksi odometer, baca/evaluasi pengingat, minta hapus akun. Servis/koreksi **ditolak lokal** (`PendingTripsFirst`) selama masih ada trip yang belum terkirim atau sesi belum direview kendaraan itu (PRD F08/F11). Setiap sukses langsung menarik snapshot resmi ke Room
- [x] `core.backup` (R4.4–R4.5) — `BackupEnvelope` = profil `LAJU-BACKUP-1` (SECURITY §10.2) persis: header 49 byte sebagai AAD, PBKDF2-HMAC-SHA256 600.000 iterasi, salt 16, nonce 12, AES-256-GCM; passphrase ≥16 karakter, ≤1024 byte, tidak di-trim; salah sandi dan file dirusak menghasilkan error yang sama. **Diverifikasi silang** dengan vector independen dari Python `cryptography`/OpenSSL. `BackupManifest` = parser ketat (allowlist field, UUID, enum, angka bulat, referensi silang, owner harus sama). `RestorePlan`/`BackupDao.restore` = pratinjau tanpa menulis + merge dalam **satu transaksi Room**: ID/body/Idempotency-Key dipertahankan, trip sama = duplikat dilewati, ID sama isi beda = konflik (tidak ditimpa), restore dua kali tidak menambah apa pun, snapshot tidak pernah dimundurkan. Tidak berisi token, koordinat mentah, checkpoint sesi, maupun writer source (perangkat baru tetap harus transfer source, A08). `BackupService` = ekspor terenkripsi, JSON polos, CSV trip, pratinjau, restore. **FE:** baca/tulis file lewat SAF, tampilkan peringatan UI10 untuk ekspor polos

## 4. Fitur Android debug

| ID | Implementasi | Batas atau pengujian berikutnya |
|---|---|---|
| F01–F02 | Masuk, profil dan garasi per akun | Tanpa konfigurasi Supabase, login dinonaktifkan. Uji email, Google dan pembukaan ulang saat offline di proyek uji. |
| F03–F05 | Pemilihan kendaraan, izin lokasi, rekaman GPS, checkpoint dan tinjauan sesi terputus | Uji layar terkunci, pencabutan izin, proses mati dan perangkat sumber di lapangan. Selesaikan sesi yang menunggu tinjauan sebelum memulai lagi. |
| F06 | Outbox, WorkManager dan rekonsiliasi berdasarkan identitas perjalanan | Uji respons hilang, percobaan ulang dan pergantian akun di perangkat. |
| F07–F09 | Pengingat, draf servis offline, riwayat perjalanan dan servis | Draf tidak menutup siklus resmi. Riwayat cloud perlu dimuat ulang dan daftar servis masih satu halaman. |
| F10–F11 | Izin lokasi saat merekam dan koreksi odometer dengan alasan serta konfirmasi | Periksa alur izin ditolak dan koreksi saat perjalanan belum tersinkron. |
| F12–F13 | Logika backup, pemulihan, penghapusan akun dan data lokal di lapisan inti | Alur pemilihan berkas lewat SAF dan konfirmasi penghapusan di UI masih perlu diselesaikan dan diuji. |
| F14–F15 | Tema, gerakan antarlayar dan statistik berdasarkan perjalanan yang dimuat | Lanjutkan uji TalkBack, teks 200%, gerakan terbatas dan kelengkapan data. Bahasa Inggris masih P1. |

## 5. Panduan pengembangan

- [Panduan Android](../android/STRIVE.md) mencakup konfigurasi lokal, build debug dan skenario uji. [Kode Compose](../android/app/src/debug/java/id/laju/preview/) memakai `AccountModel` dan `AccountRepository` untuk menghubungkan layar dengan layanan inti.
- [Pratinjau iPhone](../ios-preview/README.md) memakai aset Android dengan data sintetis. Uji alur di Safari dan Xcode secara terpisah.
- [Kontrak API](../contracts/openapi.yaml), [keputusan teknis C09–C10](CONFLICT_RESOLUTION.md) dan [pengujian UX01–UX20](TESTING.md) tetap berlaku. Animasi tidak boleh mengubah jarak, durasi, kecepatan atau ambang servis.

## 6. Riwayat audit 14–15 Desember 2026

Temuan dan tindak lanjut di bawah mendahului integrasi Strive. Untuk kondisi terkini, gunakan bagian 1–5.

| # | Tingkat | Temuan | Status |
|---|---|---|---|
| A1 | Mayor | `LajuApiClient` crash (exception lolos) jika body bukan JSON (mis. HTML 502 dari gateway) atau enum tak dikenal | **Diperbaiki:** dikembalikan sebagai `INVALID_RESPONSE` |
| A2 | Mayor | Tidak ada unit test Kotlin; `testDebugUnitTest` lulus kosong | **Diperbaiki:** 53 unit test JVM. DAO Room belum diuji (butuh instrumented test + perangkat) |
| A3 | Mayor | Purge hapus akun tidak pernah berjalan (status berhenti di `PENDING`), dan FK `accounts → auth.users` membuat Auth identity tidak bisa dihapus sama sekali | **Diperbaiki:** migrasi `20261215000000_account_purge.sql` (fungsi operator-only, idempoten, kunci akun→kendaraan, menolak role tanpa BYPASSRLS agar tidak "sukses" menghapus 0 baris); FK diganti trigger validasi; diuji di PostgreSQL lokal |
| A4 | Minor | `next_cursor` dibuang oleh client, halaman berikutnya tak bisa diambil | **Diperbaiki:** `Page<T>` |
| A5 | Minor | Repository bersifat blocking; memanggilnya di main thread memicu `NetworkOnMainThreadException` | **Diperbaiki:** semua jalur layar lewat `CloudCommands` (suspend, IO), termasuk `read { … }` untuk daftar; `LajuApiClient` langsung hanya untuk worker |
| A6 | Minor | Teks tampilan Indonesia di-hardcode di `OdometerMath.format*` (domain), bukan string resource | **Diperbaiki:** domain mengembalikan `ServiceCountdown` (aturan FX07 tetap diuji), teks dari `strings.xml` lewat `feature/DisplayText.kt` |
| A7 | Minor | Komentar `normalizePath` mengklaim mendukung `/functions/v1/api-v1/v1/...`; dengan prefix itu route tidak cocok | **Diperbaiki di A33** |
| A8 | Dok | `AGENTS.md §14` dan `ROADMAP.md` masih menyebut OPERATIONS "pending"; checklist R0 tidak diperbarui | **Diperbaiki** |
| A9 | Dok | Penyimpangan Ktor→HttpURLConnection dan Compose→Views tidak tercatat | **Dicatat** sebagai C09 (OPEN) dan C10 (PARTIAL: Room sudah, Compose/Hilt belum) |
| A10 | Proses | Base OSS02 ditandai "APPROVED" di `UPSTREAM_REGISTER.md`; AGENTS §3 mensyaratkan persetujuan pemilik | Perlu konfirmasi pemilik |
| A11 | Mayor | Sesi yatim setelah proses mati tidak pernah dipulihkan | **Diperbaiki:** dipulihkan saat start-up (`SessionRecovery`, A26) dan sebelum setiap Start; `SyncEnvironment` terpasang lewat `SessionManager` (R1.5) |
| A14 | Mayor | Dua HP dengan akun sama bisa merekam kendaraan yang sama (melanggar A08) | **Diperbaiki:** `device_source` otomatis disimpan oleh `CloudCommands.createVehicle` & `transferSource` saat sukses; `LocalTripStore.startSession` memblokir perangkat non-pemilik source |
| A15 | Mayor | Snapshot kendaraan tidak pernah diisi sebelum trip pertama, jadi rekam tidak bisa dimulai | **Diperbaiki:** `refreshGarage()` di worker |
| A16 | Mayor | Android 14+: `startForeground(location)` tanpa izin → crash | **Diperbaiki:** cek izin sebelum start + tangkap `SecurityException` |
| A17 | Minor | Event GPS dan tick bisa diproses bersilangan saat checkpoint menulis DB | **Diperbaiki:** `Mutex` adil per event |
| A18 | Minor | Pengingat provisional siklus lama tidak terhapus; kolom `server_time` berisi jam HP | **Diperbaiki:** dibersihkan saat snapshot baru; kolom diganti `fetched_at_ms` |
| A12 | Minor | Play Services Location berlisensi proprietary (Android SDK License); perangkat tanpa Google Play services tidak bisa merekam | Dicatat di `UPSTREAM_REGISTER.md`; sesuai baseline FLP |
| A13 | Proses | Checksum dependensi baru ditulis Gradle dari repositori resmi via HTTPS (trust on first use), belum dicek tanda tangan PGP | Dicatat |
| A19 | Mayor | Status trip dan baris outbox diubah dalam dua tulisan terpisah: crash di antaranya membuat trip tetap PENDING padahal sudah DONE di server | **Diperbaiki:** `OutboxDao.settleTrip` satu transaksi, dan tidak menulis apa pun bila lease sudah diambil drainer lain |
| A20 | Minor | Logout menutup database Room sementara worker/perintah bisa masih memakainya (crash "closed database") | **Diperbaiki:** database tidak ditutup; isolasi lewat file per akun + token hanya untuk akun aktif |
| A21 | Minor | Cek `isSignedIn` bisa tertahan selama refresh token berjalan di jaringan | **Diperbaiki:** dibaca tanpa lock (`@Volatile`) |
| A22 | Minor | Restore bisa memasukkan pengingat provisional dari siklus yang sudah ditutup; trip PENDING tanpa antrean tidak akan pernah terkirim | **Diperbaiki:** pengingat difilter ke siklus aktif; trip seperti itu ditolak parser / ditahan sebagai konflik |
| A23 | Proses | Uji JVM butuh `org.json` asli (android.jar hanya stub) | `org.json:json:20260814` hanya `testImplementation` (Public Domain, tidak masuk APK), checksum dicek ke Maven Central |
| A24 | Keputusan | Hook keamanan menyarankan PBKDF2-SHA384/512 | **Tetap SHA-256 / 600.000 iterasi** karena dikunci oleh profil `LAJU-BACKUP-1` (SECURITY §10.2). Mengganti algoritma = profil baru (`LAJU-BACKUP-2`) + ADR |
| A25 | Mayor | Trip yang sudah diterapkan server tetapi responsnya hilang dihitung dua kali di estimasi lokal (snapshot baru + masih PENDING) sampai kiriman ulang berhasil | **Diperbaiki:** reconcile membership sebelum kirim ulang (F06) |
| A26 | Minor | Pemulihan sesi hanya berjalan saat Start ditekan; menjalankannya saat app dibuka tanpa penguncian bisa salah menganggap sesi baru sebagai sesi yatim | **Diperbaiki:** `SessionRecovery` (mutex per proses) |
| A27 | Minor | Logout meninggalkan kunci Keystore sesi | **Diperbaiki:** kunci ikut dihapus, dibuat ulang saat login berikutnya |
| A28 | Keputusan | Skema Room diubah tanpa menaikkan versi (tambah `cycle_zone`, tabel `service_draft`) | Aman karena belum pernah dirilis/terpasang; **wajib** pakai `Migration` mulai rilis pertama |
| A29 | Batas | Draf servis tidak ikut backup `LAJU-BACKUP-1` | Disengaja (draf berumur pendek, belum resmi); tambahkan bila pemilik memintanya |
| A30 | Mayor | Error saat pemulihan sesi waktu app dibuka (mis. disk penuh) tidak tertangkap, jadi app crash di setiap kali dibuka | **Diperbaiki:** `CoroutineExceptionHandler` di scope start-up; pemulihan diulang sebelum Start |
| A31 | Minor | Draf servis yang CONFLICT/REJECTED tidak bisa dihapus; respons 409 dari kiriman lama yang tertunda bisa dicap konflik padahal sudah tercatat | **Diperbaiki:** `discardServiceDraft` (hanya yang terbukti tidak ada di server) + reconcile ulang saat 409 |
| A32 | Mayor | Pengingat resmi dari server tidak pernah disimpan ke Room: provisional tidak pernah naik jadi resmi (PRD §7.5) dan HP kedua tidak melihat pengingat jarak | **Diperbaiki:** `applyServer` menyimpan snapshot + pengingat resmi siklus aktif dalam satu transaksi, mempertahankan tanda "dibaca" lokal |
| A33 | Mayor | Path `/functions/v1/api-v1/v1/...` dipotong di `/v1/` pertama sehingga jadi rute salah (404) di gateway yang meneruskan prefiks lengkap | **Diperbaiki:** hanya prefiks mount yang dikenal yang dibuang; uji regresi routing |
| A34 | Mayor | Klien API tidak mengirim header `apikey` (GoTrue mengirim); gateway hosted bisa menolak | **Diperbaiki:** publishable key (publik, bukan rahasia) dikirim di setiap request |
| A35 | Mayor | Hapus data lokal menutup/menghapus DB sementara worker sinkron mungkin masih berjalan (crash atau DB kosong dibuat ulang) | **Diperbaiki:** DB dikunci dari pembukaan ulang, tunggu worker benar-benar berhenti (maks 10 dtk), kalau tidak → `TryAgain` tanpa menghapus apa pun |
| A36 | Minor | Trip PARTIAL yang diterima dari review masuk antrean tanpa menjadwalkan sinkron (baru terkirim saat app dibuka lagi) | **Diperbaiki:** `CloudCommands.acceptReview` menjadwalkan unggah |
| A37 | Minor | Stop yang datang saat Start masih menulis DB bisa berhenti duluan lalu Start tetap mendaftarkan GPS | **Diperbaiki:** Start/Stop diserialkan dengan mutex `lifecycle` |
| A38 | Minor | `refreshTimeReminders` menghitung baris yang sebenarnya dilewati IGNORE | **Diperbaiki:** pakai rowId insert |
| A39 | Minor | Pengingat resmi (`provisional = 0`) siklus lama tertinggal di `reminder_local` dan tetap muncul di `observeReminders` setelah servis menutup siklus | **Diperbaiki:** `deleteStaleReminders` membersihkan seluruh reminder siklus non-aktif, `observeReminders` & `BackupDao.restore` difilter ke `active_cycle_id` |
