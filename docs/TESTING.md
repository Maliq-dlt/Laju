# LAJU — Testing, Verification & Release Quality Specification

**Versi:** 3.0 · **Dokumen:** 07/10 · **Tanggal:** 14 Desember 2026  
**Platform:** Android native · **Backend:** Supabase Edge Functions + PostgreSQL  
**Status:** Rencana pengujian normatif; belum merupakan laporan hasil pengujian aplikasi.  
**Acuan:** [PRD.md](PRD.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DESIGN.md](DESIGN.md), [TRACKING_ENGINE.md](TRACKING_ENGINE.md), [SECURITY.md](SECURITY.md), [REFERENCES.md](REFERENCES.md).

> **Prinsip:** build hijau bukan bukti produk siap rilis. LAJU baru dianggap memenuhi spesifikasi setelah integritas data, keamanan, pengalaman offline, ketepatan tracking, aksesibilitas, pemulihan dan kualitas rilis dibuktikan pada lingkungan yang relevan. Tidak ada skor rata-rata yang dapat menutupi kegagalan keamanan atau duplikasi odometer.

## 0. Kontrak dokumen dan batas bukti

Dokumen ini menjembatani kebutuhan produk dengan prosedur eksekusi QA dan quality gate. PRD memegang definisi kebutuhan F/N/B/SEC/U; ARCHITECTURE memegang kontrak API dan data; TRACKING_ENGINE memegang matematika dan TE; DESIGN memegang UX; SECURITY memegang ST; REFERENCES memegang REF. TESTING tidak mengganti aturan tersebut. Jika terdapat konflik, catat ADR, pemilik keputusan, dampak test, dan perbarui dokumen sumber; jangan mengubah assertion untuk menutupi konflik.

- U01–U54: acceptance produk; N01–N14: target nonfungsional; TE01–TE35: tracking; ST01–ST42: keamanan; UX01–UX20: UX; REF01–REF24: adopsi sumber. UX19/F15 bersyarat P1. Sebuah eksekusi dapat menjadi bukti beberapa ID jika seluruh assertion terkait benar-benar diuji. Jumlah ID bukan jumlah test case otomatis unik.
- Seluruh status awal `NOT_RUN`; audit dokumen dan perhitungan statis yang sudah tercatat bukan hasil APK, server atau perangkat. Jangan mengubah status menjadi PASS berdasarkan uraian, mock, atau screenshot saja.
- Ambang eksperimen `gps-1`, quota, minimum SDK, dan kompatibilitas upstream tetap memerlukan verifikasi. Tidak ada klaim perlindungan absolut terhadap AI, anti-reverse-engineering atau DDoS. Tidak ada test load terhadap produksi atau sistem pihak lain tanpa izin.
- Target biaya tambahan Rp0: tooling lokal/open-source dan free tier dalam batas kebijakan aktual. Perangkat, listrik, koneksi, biaya distribusi dan kuota aktual merupakan kendala operasional. Jika kuota tidak memadai, pindahkan pengujian berat ke lingkungan lokal, bukan menaikkan paket otomatis.

## 1. Strategi pengujian dan tanggung jawab

### 1.1 Risk-based test layers

| Suite | Tujuan dan alat | Lingkungan | Bukti utama |
|---|---|---|---|
| S0 Static | Gradle lint, dependency graph, manifest, license, OSV, Gitleaks, review boundary | Lokal/CI | Log, inventaris, temuan dan disposition |
| S1 Domain | JUnit, Kotlin coroutines test, fake clock/distance, seeded property checks | JVM lokal | JUnit XML, seed, fixture |
| S2 Local data | Room instrumented tests, migration test, outbox, backup crypto, transaction | Emulator + perangkat | DB assertions, schema history, recovery trace |
| S3 Server | Deno tests, PostgreSQL SQL/pgTAP, RLS, pool dan constraint | Supabase lokal + test deployment | Test result, sanitized DB diff, HTTP status |
| S4 Contract & sync | OpenAPI/JSON schema, fake HTTP server, network fault injection, reconciliation | Lokal/emulator/test API | Canonical request, fixture/hash, retry/ledger evidence |
| S5 UX & lifecycle | Compose UI Test, TalkBack, UI Automator/ADB bila perlu | Emulator + fisik | Semantic assertions, video, screenshot |
| S6 Performance & field | Macrobenchmark, Perfetto, JankStats (diagnostik), GNSS dan baterai | Fisik, test API/local load | Raw metrics, CSV, trace, failure counts |
| S7 Security & release | MobSF, OWASP ZAP, signature check, Auth/SQL negative tests, restore | Signed test APK, test deployment | Scan report, manual verification, release decision |

Prioritaskan S1–S4 agar perubahan matematika, transaksi, dan kontrak dapat diuji cepat sebelum integrasi UI. Tes emulator membuktikan perilaku Android tertentu tetapi tidak membuktikan GPS, baterai, thermal atau kelancaran fisik. Mock backend membuktikan reaksi klien, bukan RLS atau token verification. Gunakan satu engine tracking dan jalur data yang dipilih; tes harus ikut jalur produksi, bukan menguji implementasi alternatif yang tidak digunakan.

### 1.2 Prioritas, severity dan disposition

| Kelas | Contoh | Keputusan |
|---|---|---|
| P0 blocker | Akses silang akun, secret bocor, mutasi parsial, meter ganda, restore merusak histori, rekaman final hilang, API authorization bypass | Stop merge/release; perbaiki dan ulangi suite terkait |
| P0 functional | Tracking gagal, offline tidak bisa merekam, pengingat salah siklus, tombol inti tidak dapat diakses | Block rilis penuh; demo dibatasi dan diberi label prototipe |
| P1 important | Statistik tambahan, English, optimasi nonkritis | Tunda fitur P1 bila belum lulus; jangan mengiklankannya |
| P2 polish | Spacing kecil, microcopy nonkritis tanpa misleading state | Catat dan prioritaskan; tidak membenarkan pelanggaran aksesibilitas |

Gunakan severity SECURITY §12.1 untuk temuan keamanan; P0/P1 di atas adalah prioritas kualitas, bukan CVSS. Critical aktif atau high yang membuka akses silang/secret tidak boleh diterima. Exception residual hanya dengan alasan, compensating control, pemilik, batas waktu, scope dan persetujuan eksplisit. Hasil FAIL tetap FAIL, sekalipun terdapat exception. Untuk developer tunggal, pemilik melakukan review terpisah dan meminta peninjauan anggota tim bila perubahan menyentuh auth, crypto atau ledger; AI bukan approver independen.

## 2. Lingkungan, test matrix dan isolasi data

### 2.1 Environment contract

| Environment | Penggunaan | Batas |
|---|---|---|
| JVM/unit | Domain dan pure reducer | Tidak akses jaringan, Android Context atau jam nyata |
| Android debug/test | Fake LocationSource, test clock, mock HTTP, Room in-memory/on-disk | Provider sintetis hanya build test; tidak boleh terbawa release |
| Supabase local | PostgreSQL, Auth, Edge Functions, fault injection, beban dan rollback | Docker/local data disposable; reset hanya database test |
| Hosted test | Validasi JWT provider, pool behavior, HTTPS, quota, cold start | Akun A/B sintetis dan project nonproduksi, tanpa admin key pada APK |
| Physical release-like | Signed test APK, profileable benchmark, GPS dan UI | Build sama secara fungsional dengan release, tanpa debug bypass |
| Production | Setelah gate rilis | Smoke terbatas, akun sah, no destructive/load/scan testing |

Jangan memakai project pribadi yang berisi riwayat nyata untuk reset atau OWASP ZAP. Jika hanya tersedia satu hosted project, gunakan project itu sebagai staging **sebelum** ada data produksi; setelah ada data nyata, jalankan pengujian destruktif hanya lokal atau pada project test terpisah. A/B bukan role admin; admin provisioning menggunakan kanal terisolasi. Jangan menaruh password/MFA seed di test fixture yang masuk git.

### 2.2 Device and version matrix

Minimum OS adalah kandidat API 26 dari PRD, bukan hasil kompatibilitas. Vectura Garage mendokumentasikan baseline berbeda; keputusan adopsi perlu G-R03. Uji pada minimum yang akhirnya dinyatakan didukung, Android 12+ untuk frame overrun, serta versi target/current yang kompatibel. Jangan mengubah minSdk tanpa ADR dan pembaruan dokumentasi. Gunakan dua perangkat fisik minimum, termasuk kelas menengah; emulator mengisi cakupan OS dan ukuran layar, bukan pengganti fisik.

| Dimensi | Cakupan minimum |
|---|---|
| OS | API minimum aktual; API 31+; target SDK yang dikunci; perubahan permission/foreground service sesuai OS |
| Device | Fisik kelas menengah + satu perangkat lain, sebaiknya OEM berbeda; catat RAM, model, refresh rate, OS dan GMS |
| UI | 360 dp, ukuran umum, orientasi yang didukung, text scale 100%/200%, system/light/dark, reduced motion |
| Permission | Precise, approximate, denied, revoked, GPS off, notification denied; tidak ada GMS bila dinyatakan didukung atau tampil batas dukungan |
| Connectivity | Online, offline, latency, timeout, response loss after commit, 429/503, token expired, cloud pause |
| Lifecycle | Cold/warm start, rotation, back, lock screen, OS kill, reboot, battery saver, account switch |
| Data | Kosong, satu kendaraan, multi-vehicle, backlog, history panjang, pending/conflict, corrupted import |

Catat actual device/OS/refresh rate dan build; hindari kombinasi penuh kartesian yang tidak perlu. Gunakan pairwise untuk konfigurasi biasa, namun kombinasi risiko wajib: logout A + worker aktif + B login; service + screen lock + offline; response lost + process restart + reconcile; restore + stale source/anchor; deletion + pending event.

## 3. Fixture, oracle dan determinisme

### 3.1 Seed fixture bersama

`contracts/fixtures/` menyimpan data sintetis dengan `schema_version`, identitas stabil, clock eksplisit UTC, kalender dan hasil yang diharapkan. Contoh payload di ARCHITECTURE §8 adalah acuan wire; generate fixture valid sesuai OpenAPI V3 yang akan dibuat, bukan V2. Jangan memakai koordinat rumah atau token asli. Fixture terpisah untuk tiap kasus agar tidak bergantung urutan eksekusi.

| Fixture | Input | Oracle |
|---|---|---|
| FX01 base | A: motor 998.000 m, servis 900.000 m, interval 100.000 m; B: kendaraan terpisah | A target 1.000.000 m; sisa 2.000 m; B tetap |
| FX02 offline | FX01 + 2.000 m/180 s, event T1 | resmi 998.000; lokal 1.000.000; rata-rata 40 km/jam; satu provisional reminder |
| FX03 committed | T1 diterima; response hilang; retry lima kali; reconcile | resmi/lokal 1.000.000; satu trip, satu ledger effect, satu reminder |
| FX04 next | Tambahan 3.000 m; servis 1.003.000 m | sebelum servis lewat 3.000 m; target baru 1.103.000 m |
| FX05 early | Fixture sendiri, panel 998.000 m | target 1.098.000 m |
| FX06 correction | Estimasi 1.003.000; actual 1.002.000; anchor fisik 998.000 | selisih −1.000; anchor baru; histori dan target tetap; 997.000 ditolak |
| FX07 threshold | Sisa 2.000 m; tambah 1.999 lalu 1 m | `1 m lagi`, kemudian `Saatnya servis` |
| FX08 calendar | 31 Jan 2026 + 1 bulan; Asia/Jakarta | 28 Feb 2026; timezone perangkat berubah tidak mengubah due_date |
| FX09 leap | 31 Jan 2028 + 1 bulan | 29 Feb 2028 |
| FX10 gap | 16 s/120 s, 12 s/120 s | 13,33% partial; tepat 10% tidak partial berdasarkan rasio saja |
| FX11 implausible | 50.000 m/10 s | 18.000 km/jam; 422; nol efek bisnis |
| FX12 rounded | 10 segmen lolos masing-masing 0,49 m | 4,9 → 5 m saat finalisasi, bukan 0 |

Gunakan oracle independen: integer meter, kalender dengan expected date eksplisit, hitung dengan rumus tertulis, query state DB setelah operasi. Jangan menyalin fungsi produksi ke expected output. Untuk generated/property test, simpan seed dan urutan event minimal yang mereproduksi kegagalan. Untuk float, toleransi didefinisikan sebelum run; uang tidak relevan, meter final harus sama persis. Bedakan equality domain dari formatting locale Indonesia/Inggris.

### 3.2 Model test data dan lifecycle

Buat akun A/B dengan UUID test berbeda; A mempunyai motor dan mobil dengan sumber, cycle, anchor berbeda. Buat snapshot stale dan current. Set initial conditions sebelum tiap test; gunakan transaksi fixture yang bersih atau database/schema ephemeral. Restore fixture tanpa identity production. Buat fake clock monotonic, wall clock, dispatcher/scheduler, fake distance calculator dan location provider melalui interface. Tidak ada `Thread.sleep` sebagai pengganti synchronization; gunakan virtual time, latch/barrier atau await condition dengan deadline.

Data test cloud dibersihkan sesuai kebijakan PRD; usulan maksimum 30 hari setelah penilaian hanya berlaku untuk data uji yang tidak lagi diperlukan. Bukti agregat dapat disimpan tanpa identitas pribadi. Jangan memasukkan crash dump mentah, bearer token, raw coordinate, note pribadi atau file backup asli ke CI artifact.

## 4. Native unit test — business logic dan tracking

### 4.1 Domain business assertions

| Test group | Assertions utama |
|---|---|
| UNIT-ODOM | B01–B10, round sekali, integer overflow, nonnegative, anchor semantics, immutable trip history |
| UNIT-SCHED | Jarak/waktu/gabungan, inclusive due date, akhir bulan/leap year, timezone, interval invalid, tanpa jadwal |
| UNIT-REM | Satu siklus satu pengingat, mark-read tidak close, provisional vs official, koreksi proyeksi |
| UNIT-SVC | Servis dini/terlambat, stale cycle/version, pending outbox menahan finalisasi, koreksi panel tidak reset target |
| UNIT-PROJ | Accepted ID membership, pending eligible vs conflict, active session terpisah, snapshot monotonic |
| UNIT-FMT | Locale, null vs zero, km/m dan tanda lewat; format tidak menjadi input perhitungan |
| UNIT-REDUCER | TE01–TE18, TE23, TE33–TE35; timestamp, stationary, gap, peak, rounding, event cutoff |
| UNIT-AUTH | Single-flight refresh, logout/cancellation, akun terikat pada worker, no stale callback |

Property minimum: event stream sama menghasilkan output sama; accumulator nonnegatif; gap tidak melebihi durasi; peak valid tidak turun dalam satu sesi; event setelah stop tidak berpengaruh; duplicate event tidak mengubah hasil; tampilan smoothing tidak masuk payload; operasi kendaraan A tidak mengubah B. Generate input batas dan urutan legal/ilegal secara terkontrol. Simpan minimal satu regression test untuk setiap bug P0/P1. Coverage line/branch adalah diagnostik; usulan awal domain ≥85% line dan ≥75% branch bila alat mendukung, bukan jaminan benar. Jangan menambah target coverage yang memaksa test kosong; seluruh invarian wajib lebih penting daripada persentase.

### 4.2 Contoh test konseptual (adaptasikan nama kelas aktual)

```kotlin
@Test fun lostResponseDoesNotDoubleCountProjection() = runTest {
    val event = fixtureTripT1 // 2000 m, stable UUID
    val before = fixtureSnapshot998km
    assertEquals(1_000_000L, project(before, pending = listOf(event)).estimateM)
    val after = fixtureSnapshot1000kmWithAppliedT1
    assertEquals(1_000_000L, project(after, pending = listOf(event)).estimateM)
}
```

Contoh ini bukan source yang sudah dikompilasi. Fixture `after` harus berisi membership APPLIED dari snapshot konsisten (atau representasi domain yang setara). Jangan memasukkan hanya `estimateM` dan menyimpulkan T1 pasti sudah tersinkron. Test kedua dengan NOT_FOUND, event sudah konflik, hash mismatch dan stale version; periksa hasil status dan projection eligibility.

## 5. Room, lifecycle dan integrasi offline

### 5.1 Transaction and migration

- Uji DAO constraints dengan SQLite/Room aktual, termasuk foreign key, duplicate PK, owner scope, invalid enum, integer bounds. In-memory DB cocok untuk operasi biasa; crash/reboot dan migration wajib memakai DB on-disk.
- Finalization menulis ringkasan, outbox dan perubahan state dalam transaksi. Inject exception test-only di setiap batas penulisan. Assertion: sebelum commit tidak ada perubahan parsial; setelah commit satu final dan satu outbox meski proses mati sebelum UI refresh.
- Ekspor schema Room tiap versi. MigrationTestHelper atau mekanisme yang cocok dengan versi Room yang dipilih: dari tiap versi yang pernah didistribusikan menuju current; seed old data termasuk pending trip, service/adjustment dan dua akun. Verifikasi isi, FK, IDs, event hash, status, calendar zone, encrypted field compatibility, index, dan jumlah baris. Jangan menggunakan destructive migration untuk rilis.
- Uji keystore invalidation, backup OS exclusion, device lock/reboot, storage penuh, write failure, database unavailable. UI tidak boleh mengklaim tersimpan saat commit gagal. Jangan hapus vault untuk memaksa aplikasi kembali normal; gunakan jalur recovery terdokumentasi.

### 5.2 Recorder state machine dan callback lifecycle

Gunakan state PRD §6.1 dan mapping ARCHITECTURE; status tracking, sync dan quality terpisah. Buat transition test untuk setiap edge sah dan larangan transisi (misalnya IDLE→COMPLETED tanpa sesi). Uji Start/Stop bersamaan, callback setelah cutoff, generation lama setelah profile change, permission dicabut, OS kill, process restart, rotation dan battery saver. Hanya satu subscription aktif; waktu dihitung monotonic. Setelah reboot jangan menghubungkan lokasi sesi lama dengan baru. Stop tanpa fix atau segmen sah tidak menciptakan perjalanan yang menambah meter.

### 5.3 Network fault matrix

| ID | Kondisi | Assertion |
|---|---|---|
| INT01 | Offline sebelum start, kendaraan sudah terdaftar | Rekam, final, provisional reminder; tidak memerlukan API |
| INT02 | Timeout sebelum request sampai | Retry menggunakan body/key/ID yang sama, tidak membuat trip baru |
| INT03 | Commit terjadi, response drop | Reconcile membership; snapshot tidak menggandakan proyeksi; retry hasil idempotent |
| INT04 | Restart setelah claim outbox | Recovery claim sesuai lease; satu sender per owner/vehicle |
| INT05 | 401 refresh race | Refresh single-flight; setelah gagal auth gate; pending A tetap |
| INT06 | 429/503 + Retry-After | Backoff bounded, tidak tight loop; state pending dapat dipahami |
| INT07 | 409 stale anchor/cycle/source/version | Hold/review; jangan regenerate IDs atau rewrite payload untuk memaksa sukses |
| INT08 | 422 invalid/413 | Permanent rejection sampai tindakan valid; tidak retry tanpa perubahan yang disetujui |
| INT09 | Older snapshot tiba sesudah newer | Abaikan versi basi; tidak rollback proyeksi |
| INT10 | Multi-batch reconcile version berbeda | Retry bounded/consistent snapshot; jangan menggabungkan membership yang tidak konsisten |
| INT11 | Logout A + callback/worker terlambat + login B | No cross-account writes, cache flash atau upload menggunakan token B |
| INT12 | Cloud pause/quota selama perjalanan | Core offline tetap berjalan; tidak upgrade otomatis, tampil status |

Mock HTTP server dapat dipakai untuk fault deterministik. Untuk INT03, jalankan pula integrasi server/database nyata test-only: commit kemudian proxy/harness menutup response; uji server state sebelum reconnect. Jangan menganggap timeout selalu berarti rollback. Retry tidak boleh mengganti idempotency key; jika user mengoreksi data, jalur operasi baru mengikuti kontrak, bukan replay yang dimodifikasi.

## 6. Backend, kontrak API dan PostgreSQL

### 6.1 Contract test

Generate OpenAPI V3 dari ARCHITECTURE §8, validasi schema, security scheme, contoh response/error, limits, dan compatibility. Tidak ada file OpenAPI baru yang diklaim sudah tersedia melalui dokumen ini. Setiap route diuji success, missing/invalid auth, wrong owner, malformed input, unsupported field, relevant boundary, error envelope, dan mutasi DB. Read-only reconcile POST harus tidak menulis receipt/ledger bisnis; test rate limit tetap berlaku. Pastikan request ID tidak membocorkan user identity. Untuk route opsional tidak berlaku, tandai `NOT_APPLICABLE` dengan alasan yang disetujui; jangan sekadar skip.

| Route family | Uji inti |
|---|---|
| /v1/me | Account state, version, invalid/revoked JWT |
| /v1/vehicles | List A/B, create event, valid alias/source/anchor, duplication |
| /vehicles/{id} + /source + /schedule | Ownership, snapshot, stale version, transfer, first schedule, date boundaries |
| /trips | Strict payload, summary plausibility, overlap, immutable ID, history pagination |
| /reconcile | 100 ID cap, consistent snapshot/ledger, NOT_FOUND semantics, no ownership oracle |
| /reminders, /evaluate, /{cycle_id}/read | One per cycle, time trigger, read not close, repeated evaluate |
| /services, /adjustments | Atomic anchor/cycle, stale/conflict, audit reason, retry and history |
| /v1/account/deletion | Fresh proof, explicit confirmation, DELETING gate, resumable, final provider deletion |

Route relatif di atas mengikuti prefix kendaraan di ARCHITECTURE. Status code persis dan payload final mengikuti OpenAPI; contoh test tidak boleh memperlonggar kontrak. Uji response type, unknown/missing field, null vs zero, uppercase enums, UTC timestamps, date-only timezone, cursor scope dan JSON canonical hash dengan key order berbeda. Uji batas safe integer sesuai schema; reject nonfinite, overflow dan field asing sebelum mutasi.

### 6.2 Database integration — real role, real transactions

Gunakan migrations yang sama dengan release di PostgreSQL lokal; ulangi pool dan RLS pada Supabase test environment. pgTAP opsional jika tersedia/diizinkan, SQL assertion biasa cukup. Test tidak boleh hanya berjalan dengan role owner/superuser yang bypass RLS. Seed via setup role, eksekusi business path via operational role tanpa BYPASSRLS, lalu verifikasi efek via auditor test yang terpisah. Tanpa konteks owner, fail closed atau tidak ada row; test setiap tabel, function dan composite FK. Pastikan runtime role tidak bisa mengubah grants, menjalankan arbitrary admin function, atau membaca secret. Periksa `PUBLIC` EXECUTE dan Data API exposure. Gunakan connection reuse aktual (A → B → tanpa context → A) termasuk rollback, timeout, pool reconnect. Jangan mengandalkan session-wide SET; identity scoped transaction.

### 6.3 Concurrency dan fault injection

| ID | Run plan | Pass oracle |
|---|---|---|
| DB01 | Dua request T1 identik, barrier start, independent connections | Tepat satu ledger/trip effect; estimate berubah sekali; satu reminder |
| DB02 | Event sama key berbeda isi sama, lalu isi berbeda | Dedup payload identik, konflik payload berbeda, no extra effect |
| DB03 | Key sama berbeda path/body | 409 tanpa mutasi |
| DB04 | Dua trip sah tidak overlap dari anchor/cycle sama | Masing-masing diterapkan sekali bila kontrak mengizinkan; no lost update |
| DB05 | Dua trip overlap | Tidak keduanya diterima; constraint/lock bekerja |
| DB06 | Fault setelah insert sebelum reminder/receipt | Seluruh transaksi rollback; retry valid dapat sukses |
| DB07 | Service vs late trip, kedua urutan lock | Tidak menambahkan meter yang tercakup anchor baru; stale conflict; audit trail utuh |
| DB08 | Koreksi vs trip/transfer, stale base version | Anchor dan source konsisten; old event perlu review, bukan rebase diam-diam |
| DB09 | Snapshot/reconcile dibaca saat commit | Snapshot dan membership satu consistent view; no double projection |
| DB10 | Receipt retention habis, replay ID lama | Ledger permanen masih mencegah efek ganda |
| DB11 | Duplicate service/read/evaluate | Satu closure/cycle, mark read tidak menutup, alert tidak duplikat |
| DB12 | Concurrent quota requests/failed transaction | Batas atomik, 429; business rollback tidak membuka bypass quota |

Ulangi race dengan kedua kemungkinan urutan, minimal 20 pengulangan untuk masing-masing race P0 sebagai baseline usulan, lalu stress lokal dengan seed tercatat. Barrier memastikan overlap nyata, bukan sequential loop yang menyamar sebagai concurrency. Set timeout agar CI tidak menggantung. Verifikasi delta tabel, version/event_seq, meter, cycle, anchor, reminder dan receipt; jangan puas dengan HTTP 200 saja. Deadlock/serialization failure perlu jalur penanganan sesuai error contract tanpa menukar identity event.

## 7. UI/UX, accessibility dan safety

Gunakan DESIGN §7–§12 sebagai acceptance oracle, bukan screenshot referensi aplikasi lain yang harus ditiru piksel demi piksel. Jalankan Compose semantic tests untuk kontrol dan status, screenshot comparison terkontrol untuk visual regression, serta review manual pada perangkat. Screenshot golden adalah baseline milik LAJU setelah review, bukan screenshot Strava/Apple. Font bundling, icon assets, token palette dan motion sesuai DESIGN. Screenshot test tool tambahan opsional setelah kompatibilitas disetujui; jangan menambah dependency berat hanya untuk satu tes.

| Layar | Bukti utama |
|---|---|
| UI01 Auth | Error, offline first login, session gate, MFA/recovery, focus |
| UI02 Garasi | Empty, invalid form, vehicle switch, active session locked |
| UI03 Beranda | 998→1.000 local vs official, stale/offline, due/overdue/no schedule, quick comprehension |
| UI04 Persiapan | Precise/approximate/denied, GPS off, waiting fix, cancel |
| UI05 Rekaman | State freshness, null speed, weak GPS, screen lock/reopen, no distractive motion |
| UI06 Ringkasan | Partial review, save fail, pending, retry, sync rejected/confirmed |
| UI07 Pengingat | One cycle, read remains active, local provisional and official dedup |
| UI08 Servis/koreksi | Preview/draft, pending block, confirmation discrepancy, conflict retained |
| UI09 Riwayat | Empty/list, paging, vehicle isolation, labels and units, optional chart accessibility |
| UI10 Pengaturan | Theme/system, locale, logout, backup wrong password, delete status, no fake success |

Uji theme changes, cold startup, repeated refresh, reconnect, navigation back, rotation dan rapid tap menggunakan data tetap. Capture video/frame sequence untuk flicker; satu screenshot statis tidak cukup. Teks 200% dan 360 dp: informasi utama terbaca, tindakan dapat dicapai melalui scrolling yang wajar, tidak overlap, tidak bergantung warna. TalkBack: label ikon, heading, fokus setelah dialog, status penting diumumkan tanpa spam tiap update GPS. Reduced motion/animation scale 0 tidak mengubah domain. Semua area sentuh minimal 48 dp; uji contrast rendered: normal ≥4,5:1, besar ≥3:1, essential UI components ≥3:1. Haptic tidak menjadi satu-satunya petunjuk. Perekaman aman: tidak ada prompt, leaderboard, iklan, atau interaksi yang mendorong pengemudi menyentuh layar saat bergerak; lakukan uji manual ketika berhenti atau dengan pengamat yang tidak mengganggu pengemudi.

### 7.1 Usability N11

Rekrut lima calon pengguna, termasuk variasi usia/pengalaman dan target Gen Z, tanpa memaksakan klaim representativitas. Berikan fixture dashboard yang sama, tanpa tutorial atau cue. Mulai timer ketika layar stabil; minta sebutkan kendaraan dan status servis. Lulus bila ≥4/5 benar dalam lima detik. Simpan jawaban, waktu, hambatan, perubahan desain; jangan mengganti peserta gagal secara diam-diam. Uji ulang dengan kelompok baru bila perubahan signifikan agar learning effect tidak membuat angka tampak lebih baik. Catat consent dan tanpa data identitas yang tidak diperlukan.

## 8. Benchmark native dan GPS field protocol

### 8.1 Definisi statistik

`p95 = sorted[ceil(0.95*n)-1]` (nearest-rank, indeks nol). Laporkan n, median (rata-rata dua nilai tengah bila genap), p95/p99, min/max dan jumlah kegagalan. Jangan gabungkan p95 antarperangkat. Latency memakai clock monoton; jika tidak ada frame/fix, tandai timeout/censored, jangan hapus atau isi nol. Untuk N02 laporkan persentase fix ≤5 s dan ≤15 s dari seluruh percobaan; target tidak boleh dianggap lulus bila penghapusan timeout menentukan hasil. Jika pengamatan tersensor membuat percentile tak dapat ditentukan, status belum terbukti. Release profileable tanpa debug overhead; versi, temperatur, charge, mode daya, jaringan dan refresh rate dicatat.

| Metric | Start → end / prosedur | Sampel / target |
|---|---|---|
| N01 | Touch Mulai → frame pertama waiting status; izin siap | 30/device; p95 ≤100 ms |
| N02 | Request start → fix lolos filter; open sky; cold/warm terpisah | 30/kondisi; median ≤5 s, p95 ≤15 s, timeout dilaporkan |
| N03 | Callback fix layak → frame yang memuat nilai yang diperbarui; sensor age terpisah | ≥300 sampel layak; p95 ≤250 ms |
| N04 | FrameTimingMetric pada API 31+; recording dan history scroll terpisah | 10 iterasi release; p95 frameOverrunMs ≤0, p99; target tambahan jank <1% |
| N05 | Warm API handler time dan HTTP client end-to-end; cold start terpisah | 200 unggahan, 10 client data terpisah; p95 server ≤300 ms, client ≤1,5 s |
| N06 | Independent reference vs distance_m | ≥5 trip × ≥10 km per jenis/kondisi; median absolute error ≤5% tiap jenis |
| N07 | Stationary drift + tracking minus control battery consumption | ≤30 m/10 min; ≤5 pp/jam, 3 pasangan 60 min/device |
| N09 | Commit durable after process death/reboot; recovery interval | Final committed data tetap; checkpoint baseline 5 s; ukur actual lost interval |

Baseline Profiles: benchmark sebelum dan sesudah di perangkat dan skenario setara; gunakan hasil untuk optimasi startup/critical path. Jangan mengaktifkan frame rate paksa atau meningkatkan frekuensi lokasi hanya untuk angka benchmark. Anggaran frame 60/90/120 Hz ≈16,67/11,11/8,33 ms adalah konteks, bukan jaminan refresh aktual. Jank denominator = jumlah frame yang dievaluasi oleh metode yang dideklarasikan; untuk target tambahan, gunakan definisi jank yang konsisten (mis. frameOverrunMs >0 pada scope FrameTimingMetric) dan sebutkan. Perfetto marker `sampleReceived`, `reducerApplied`, `statePublished`, `frameRendered`; `emit` bukan frame rendered. Laporan p99 untuk n kecil perlu interpretasi hati-hati.

### 8.2 GPS field matrix

Gunakan protokol TRACKING_ENGINE §13. Kondisi fisik: ruang terbuka, motor, mobil, stop-go, urban canyon/terowongan jika aman dan alami, diam, layar terkunci, offline dan battery saver/OEM. Prioritaskan rute biasa yang aman; untuk situasi ekstrem gunakan fixture. Posisikan ponsel stabil, catat placement dan kondisi; tidak mengoperasikan ponsel sambil mengemudi.

Acuan independen: rute terukur atau odometer fisik dengan resolusi dicatat. GPS yang diuji tidak menjadi satu-satunya acuan bagi dirinya sendiri. Untuk reference >0:

```text
signed_error_pct = 100 * (app_m - ref_m) / ref_m
absolute_error_pct = abs(signed_error_pct)
MAE_m = sum(abs(app_m - ref_m)) / n
bias_pct = sum(signed_error_pct) / n
coverage_proxy = 1 - gapNs / durationNs
```

Coverage proxy bukan ukuran akurasi. Invalid trips tetap dihitung sebagai kegagalan recording dan dilaporkan; tidak dipakai sebagai jarak sukses semu. Sajikan error, bias, maksimum, distribusi, gap, jumlah valid/partial/invalid, dan acuan per jenis/kondisi. Satu kondisi dengan motor+mobil membutuhkan minimal 100 km (5×10 km tiap jenis); perbandingan dua profil sampling membutuhkan 200 km per kondisi. Mulai baseline 1 Hz, bandingkan 2 s dan adaptif hanya jika ada bukti. Jangan mengklaim perbaikan karena grafik lebih halus. Threshold berubah → filter_version baru, fixture regression, ADR, jangan reprocess histori lama.

### 8.3 Daya dan thermal

Untuk setiap perangkat lakukan tiga pasang tracking vs control masing-masing 60 menit. Usahakan kondisi sebanding (rute/gerak, layar terkunci, mode jaringan, suhu, battery saver, aplikasi background, penempatan, level baterai). Rotasi urutan agar bias panas/waktu berkurang. Tanpa charger selama run; catat interupsi dan kegagalan OS. `extra_pp_per_hour = (start_tracking-end_tracking)/hours_tracking - (start_control-end_control)/hours_control`. Contoh sintetis 8 pp vs 4 pp selama 1 jam → tambahan 4 pp/jam. Laporkan semua pasangan, median, range; target tambahan ≤5 pp/jam. Protokol membutuhkan enam jam observasi per device jika dijalankan berurutan, bukan janji durasi pekerjaan. Catat resolusi indikator baterai dan thermal status. Batterystats/Perfetto sebagai diagnosis; tidak mengganti kontrol. Drift diam menggunakan meter, bukan persentase.

### 8.4 API performance tanpa menghabiskan free tier

N05: 200 trip sah dan 10 client pada data terpisah, warm-up terpisah dan dicatat. Gunakan synthetic IDs, kendaraan terpisah dan clock deterministic. Benchmark handler dan HTTP e2e; cold start diukur terpisah, termasuk setelah idle bila relevan. Beban utama dijalankan lokal dengan k6 atau harness sederhana. Untuk claim hosted performance, ulangi di test deployment yang diizinkan dalam batas free tier. Rate limit SECURITY (trip 10/menit/akun, write 20/menit/akun) tetap aktif; pace setiap akun agar tidak melanggar kuota, misal 10 akun ×20 unggahan dibagi ≥2 menit dengan margin. Catat durasi, concurrency aktual dan request mix; jangan menyatakan 10 concurrent saturation bila pacing tidak menghasilkannya. Uji burst/429 terpisah lokal. Jangan melakukan denial-of-service, bypass rate limiter atau load produksi. Laporkan p95 success, error counts, throttled requests, cold latency dan budget; jika hosted test tidak terlaksana, target hosted berstatus belum terbukti.

## 9. Security verification & adversarial regression

Threat model dari SECURITY tetap sumber utama. Uji authorized dalam lab sendiri, anggap APK, endpoint dan dokumentasi diketahui penyerang. Automated negative tests menggantikan kebutuhan memakai AI uncensored; tidak perlu menyewa layanan serangan atau mengunggah source code privat ke scanner online.

- Auth: private signup, issuer/audience/signature/expiry/subject, MFA AAL, fresh proof, revoke path, token refresh race, provider SMTP/MFA recovery. Test JWT valid dari test provider; invalid tokens sintetis. Logout tidak diasumsikan langsung mematikan JWT; periksa session gate dan residual window sebagaimana SECURITY. Jangan memasukkan credential ke laporan.
- API: strict JSON, max 32 KiB actual bytes termasuk chunked, page 50/100 max, reconcile 100 IDs dan 15/min, read 60/min, write 20/min, trip 10/min, deletion/source 3/15 min per class; baseline lock 2 s, statement 5 s, request target 10 s. Uji exact boundary dan +1, concurrent quota, retry-after, no identity oracle. Provider limits aktual harus divalidasi; rate limit app bukan volumetric DDoS guarantee.
- DB: ST09–ST14, ST19–ST24 dan DB suite §6. Tidak ada direct Data API business access atau admin key untuk routine operations. Verifikasi unauthorized read/write/delete melalui route dan DB role aktual.
- APK: release signed non-debuggable, R8, no test provider/debug UI, minimal exported components, permission audit, no cleartext, invalid cert fail closed, token tidak diteruskan pada redirect lintas host. MobSF lokal untuk analisis; manual confirm finding; obfuscation bukan authorization. R8 mapping disimpan privat untuk diagnosis.
- Local: Keystore/vault, account-scoped DB, no cache flash, backup OS exclusion, encryption/authenticated restore; root/integrity signal hanya sinyal tambahan, bukan bukti pasti. Mock GPS tidak membuktikan lintasan sebenarnya; server memeriksa kewajaran ringkasan.
- Supply chain: Gitleaks, OSV-Scanner, dependency verification, pinned CI actions, lisensi, manifest dan network egress. Jangan menjalankan skrip upstream atau dependency tidak diaudit dengan secret produksi. Temuan false positive perlu bukti; scanner tidak menjadi sertifikasi.

OWASP ZAP: mulai passive scan terhadap test API yang diizinkan; active scan hanya lokal/nonproduksi dengan scope host/path eksplisit, kredensial akun sintetis, limit dan penghentian yang jelas. Jangan menyertakan route admin/destructive tanpa fixture disposable. Uji authorization terpisah menggunakan A/B karena scanner umum tidak membuktikan business logic. Gunakan MobSF offline bila memungkinkan; scan report privat, sanitize sebelum dibagikan. Security findings wajib diregresi setelah fix. Lihat ST01–ST42 pada lampiran.

## 10. Backup, migration, deletion dan disaster-recovery exercise

`LAJU-BACKUP-1` mengikuti SECURITY §10: proposal v1 PBKDF2-HMAC-SHA256 600.000 iterasi, salt 16 byte, AES-256-GCM nonce 12 byte/tag 16 byte, canonical AAD, cap plaintext 16 MiB. Gunakan test vector deterministik hanya test, salt/nonce acak baru produksi. Sebelum mengunci format, verifikasi panjang magic, header, UTF-8 passphrase lintas implementasi dan resource limits. Jangan membuat algoritma crypto sendiri. Header 49 byte sesuai definisi saat ini, actual length dihitung dari byte literal. Uji incorrect passphrase/corrupt tag menghasilkan pesan aman yang sama, tidak memproses plaintext sebelum autentikasi.

| ID | Exercise | Hasil wajib |
|---|---|---|
| DR01 | Export JSON/CSV eksplisit, inspect synthetic fixture | Format portable; tidak ada token, key, raw route, private log |
| DR02 | Encrypted export + restore pada perangkat bersih setelah auth sesuai PRD | Histori, vehicle, pending event, ID/hash dan relationships utuh; snapshot direconcile |
| DR03 | Import dua kali | Identical ID/hash dedup; different hash conflict, tidak overwrite |
| DR04 | Wrong password, truncated/tampered header/ciphertext/tag, extra bytes | Fail closed; DB sebelum/sesudah identik |
| DR05 | Oversize, invalid KDF/version, invalid JSON/references, wrong owner | Bounded reject; tidak reassign owner atau derivasi tak terbatas |
| DR06 | Kill saat restore/migration, disk failure | Staged import atomic; tidak ada data separuh, recovery jujur |
| DR07 | Key invalidated/ponsel rusak | Recovery dari backup portable; tidak mengandalkan Keystore lama |
| DR08 | Cloud pause dan restore lokal untuk akun yang sebelumnya sah | Core lokal sesuai kebijakan; cloud confirmation tidak dipalsukan; login pertama tetap memerlukan jaringan |
| DR09 | Delete offline → online → interruption/retry | Pending jujur; DELETING access denied; data/auth dihapus menurut workflow; old outbox tidak resurrect |
| DR10 | Server migration lama→baru + client versi sebelumnya | Kontrak kompatibel atau explicit version gate; data/event ID tidak hilang |

Untuk restore clean device, gunakan test account dan file backup yang benar-benar dibuka di perangkat target. Verifikasi jumlah/peristiwa, hash canonical, snapshot, pending queue, satu siklus per kendaraan, histori immutable, dan akses akun B. Jangan menganggap decrypt sukses sama dengan restore sukses. Catat RPO/RTO aktual sebagai pengukuran, bukan SLA; OPERATIONS.md akan menetapkan kebijakan operasional. Deletion terakhir auth identity dapat menghilangkan kemampuan polling status; uji protocol pre-final confirmation dan status jujur, jangan mengklaim provider retention nol tanpa bukti.

## 11. CI/CD dan automated quality gate

Gunakan GitHub Actions free tier dengan local-first testing. CI tidak memerlukan secret production. Atur minimum `permissions: contents: read`, pin action dan dependency setelah audit, cancel superseded runs untuk PR biasa, tetapi jangan membatalkan migration/release yang sedang berlangsung. Branch protection/required checks jika tersedia pada plan repo; bila tidak, gunakan prosedur manual dengan evidence dan review sebelum merge. Jangan menggunakan `pull_request_target` untuk menjalankan kode PR tidak dipercaya dengan secret. Signed release dan deployment memerlukan approval manusia; signing key tidak berada di source atau artifact publik.

| Trigger | Suite wajib | Catatan |
|---|---|---|
| Tiap perubahan lokal | Domain unit, format/lint terkait, fixture regression | Cepat; no live cloud |
| Pull request | Build debug, unit/lint, schema/contract, secret/dependency scan, affected integration | Failure blocks merge, test skip terlihat |
| PR schema/auth/tracking | S2–S4 relevant, actual PostgreSQL local, migration, security negative test, affected TE/ST | Tidak boleh hanya mock |
| Main / manual | Full local integration, emulator instrumented, dependency/license inventory | Jadwalkan sesuai kuota; simpan report |
| Release candidate | Signed APK audit, full P0, physical benchmark, restore, hosted test, UX review | Manual gate; release config and commit fixed |
| Setelah dependency update | Scan, build, affected regression, migration bila perlu | Provenance dan compatibility gate REFERENCES |

Perintah awal (contoh, nama module/task disesuaikan setelah codebase dipilih; jalankan `gradlew tasks --all` untuk memastikan):

```powershell
# Windows, dari folder android
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat connectedDebugAndroidTest
# benchmark module: gunakan task yang tersedia di project, release/profileable variant
```

```bash
# Linux/macOS/CI dari android/
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
# Dari root repo, setelah local Supabase/CLI tersedia dan dikonfigurasi
supabase start
# Reset HANYA local disposable DB; jangan gunakan --linked atau production URL.
supabase db reset --local
supabase test db
# Deno test dijalankan dengan permission minimum sesuai adapter/fixture.
```

`supabase test db` digunakan bila setup pgTAP tersedia; jika tidak, jalankan SQL integration harness ekuivalen. Perintah bukan workflow yang sudah diuji; sesuaikan versi CLI/Gradle dan path. Hosted tests dijalankan terpisah dengan test credentials yang terisolasi. Jika runner emulator mahal/kuota habis, jalankan lokal dan lampirkan bukti yang sama; tidak mencatat PASS dari job yang tidak berjalan. Cache dependency tidak boleh menyimpan key/secret. Export JUnit XML, lint report, sanitized logs, DB assertion output, macrobenchmark JSON dan evidence manifest. Review artifacts sebelum upload agar tidak mengandung data sensitif.

## 12. Traceability, evidence dan defect management

### 12.1 Status model

| Status | Arti |
|---|---|
| NOT_RUN | Belum dijalankan pada build/env yang dimaksud |
| PASS | Seluruh assertion dan evidence valid pada scope yang tercatat |
| FAIL | Satu atau lebih expected tidak terpenuhi |
| BLOCKED | Prasyarat/env tidak tersedia; alasan dan tindak lanjut tercatat |
| NOT_APPLICABLE | Di luar scope yang disetujui, misalnya UX19 ketika F15 ditunda |
| FLAKY | Hasil inkonsisten; bukan PASS; perlu reproduksi dan perbaikan |

Tidak mengganti FAIL dengan PASS setelah rerun tanpa sebab. Simpan hasil awal dan ulang, test seed, perbaikan commit, dan issue link. PASS pada debug tidak otomatis PASS pada signed release; PASS pada local SQL tidak otomatis PASS hosted pool. Setelah perubahan code/config/SDK/DB terkait, tandai bukti lama superseded dan ulangi suite terdampak. Coverage wajib dihitung per ID dan environment, bukan jumlah report. `pass_rate = PASS / required_applicable` dengan NOT_RUN/BLOCKED/FLAKY tetap di denominator. Untuk release P0 diperlukan seluruh wajib lulus, tidak sekadar threshold 90%.

### 12.2 Evidence layout (usulan; tidak perlu membuat folder kosong)

```text
evidence/
  <release-or-commit>/
    manifest.json
    acceptance.csv
    metrics.csv
    defects.csv
    unit/ local-db/ api/ security/ ux/ tracking/ recovery/
```

Manifest mengikat commit SHA, build variant/APK SHA-256, signing certificate fingerprint (publik), toolchain lock, database migration version, API version, filter version, test environment, device OS, timezone, tester role, run timestamps, artifact hashes dan known limitations. Jangan menyimpan private signing key atau raw credential. Evidence dari upstream audit dan static design contrast diberi label `DOCUMENT_REVIEW`, `STATIC_CHECK` atau `SIMULATION`, bukan `DEVICE_TEST`.

```csv
test_id,run_id,commit,build,environment,device_or_db,fixture_id,expected,actual,status,evidence_path,defect_id,tested_at,tester_role
U17,R-example,<sha>,<variant>,local-test,<db>,FX03,one_effect,,NOT_RUN,,,,
```

```csv
metric_id,run_id,commit,device,os,condition,profile,n,failed_or_timeout,unit,median,p95,p99,min,max,threshold,status,evidence_path
N02,R-example,<sha>,<model>,<os>,open_sky_cold,gps-1,0,0,ms,,,,,,median5000_p9515000,NOT_RUN,
```

`TRACKING_ENGINE.md` §13.5 tetap memegang CSV tracking khusus. Tambahkan file raw numbers untuk benchmark; jangan menulis angka ilustrasi sebagai measurement. Defect minimal: ID, severity, requirement/test, build, reproducible steps, expected/actual, evidence sanitasi, owner, mitigation, fix commit, regression ID, status. Tidak memasukkan catatan pribadi peserta atau koordinat nyata.

## 13. Integrated release gate dan regression policy

| PRD gate | Bukti dari dokumen lain | Kondisi lulus |
|---|---|---|
| GATE-0 Foundation | G1; SG0; G-R01–G-R08; REF01–08/15/17–18/21 | Codebase dan lisensi diputuskan; reproducible build; threat model dan dependency review; fallback bila gagal |
| GATE-1 Local core | G2; SG1; UNIT, S2, FX01–FX09 | Local garasi/jadwal/odometer/reminder; atomic data; offline dan invalid states |
| GATE-2 Tracking | G5 awal; TE suite; UX06–10/15/20; N01–04/06/07/09 awal | Reducer, permission, single service, recovery; data GPS fisik awal; final target pada gate release |
| GATE-3 Cloud | G3/G4; SG2–SG4; ST auth/DB/API; U01–03/U17–23/U40–43/U46–47/U51/U54 | Actual role/RLS/pool, JWT, idempotency, fault/concurrency, quotas; no raw GPS upload |
| GATE-4 UX & data | SG5; UX01–18/20; DR suite; N10/N11/N14 | Referensi/UI state lengkap, accessibility, encrypted restore, deletion/recovery |
| GATE-5 Release | G6/G7; SG6; seluruh U01–54, N01–14, TE/ST/UX/REF applicable | Signed APK, no blocking defects, actual measurements, operational fallback, documented decision |

Ini pemetaan bukan pengganti gate sumber. REF checklist berlaku sepanjang lifecycle, bukan hanya Foundation. UX19/F15 wajib jika dirilis; jika tidak, NOT_APPLICABLE dengan catatan. N04 target tambahan jank <1% dipisah dari syarat p95; laporkan miss dan lakukan disposition sesuai PRD. Gate rilis memerlukan evidence lengkap, bukan penilaian dokumen. Pengujian performance/GPS yang tidak terlaksana membatasi klaim dan status rilis; tidak boleh diubah menjadi passed. Risiko critical/high sesuai SECURITY tetap blocker. Lakukan ulang smoke setelah release configuration atau signing berubah, dan setelah database migration. Bila scope hanya demo akademik, tandai prototipe dan tampilkan daftar gate yang belum lulus.

### 13.1 Demo dan final smoke

Demo empat menit dari PRD §16.2 memakai FX01–FX04, offline→online, retry, satu reminder, servis baru, mobil tidak berubah; beri label sintetis dan tunjukkan hasil fisik terpisah. Tambahkan fixture kalender dan keadaan error. Setelah instalasi signed APK di perangkat bersih: login test, buat/pilih kendaraan, mulai/stop nyata ketika aman, offline, reconnect, validasi history/reminder, logout/login B, ekspor/restore test dan verifikasi no token/raw GPS log. Jangan memaksakan semua run panjang dalam demo singkat; bukti lengkap tersedia terpisah.

### 13.2 Guardrails AI coding agent

AI membaca dokumen sumber dan TESTING sebelum perubahan. Tentukan test IDs affected sebelum coding; tulis expected failure atau regression test, implementasikan perbaikan minimal, jalankan suite, dan laporkan perintah/hasil aktual. Tidak boleh: menghapus test, melonggarkan assertion, memalsukan sensor/benchmark release, menambah fallback auth tidak aman, memakai admin role untuk membuat test hijau, menonaktifkan RLS, mengubah fixture oracle agar cocok dengan bug, atau mengakses production credentials. Jika test tidak dapat dijalankan, sebutkan blocker dan status NOT_RUN/BLOCKED. AI tidak membuat keputusan final release atau mengubah scope tanpa pemilik. Aturan ini akan dilengkapi oleh AGENTS.md.

## 14. Register acceptance — snapshot normatif V3

Lampiran di bawah diambil dari dokumen sumber pada saat penyusunan agar ID dan expected result dapat diperiksa dari satu tempat. Semua status tetap NOT_RUN; register sumber tetap otoritatif. Perubahan ID atau oracle harus dilakukan pada sumber dan disinkronkan, tidak hanya pada TESTING. Mapping N di §8 dan lampiran N berlaku bersama; suite baru INT/DB/DR/UNIT merupakan prosedur tambahan, bukan perubahan kebutuhan produk.

### 14.1 Produk — U01–U54

Sumber: `PRD.md`. Status awal seluruh kasus: **NOT_RUN**.

| ID | Uji wajib | Ekspektasi |
|---|---|---|
| U01 | Akun B mengakses seluruh route kendaraan A | 404 atau penolakan yang tidak mengungkap kepemilikan; tanpa mutasi |
| U02 | Token kedaluwarsa/invalid | Refresh sesuai kebijakan; 401 bila invalid; outbox akun asal tetap ada |
| U03 | Koneksi pool A, B dan tanpa konteks, termasuk rollback | Isolasi per transaksi; tidak ada kebocoran konteks |
| U04 | Daftar motor 998 km, servis 900 km, interval 100 km | Target 1.000 km, sisa 2 km |
| U05 | Kendaraan tanpa jadwal | Perjalanan menambah estimasi; status jadwal kosong |
| U06 | Jadwal pertama dibuat ketika sudah lewat target | Satu pengingat; retry tidak menggandakan |
| U07 | Meter negatif, interval nol, servis di atas panel awal | Ditolak tanpa penulisan sebagian |
| U08 | Ganti kendaraan/sumber atau mulai sesi kedua saat merekam | Ditolak; identitas sesi tidak berubah |
| U09 | Izin ditolak/perkiraan/GPS mati | Riwayat tersedia, jarak tidak bertambah, petunjuk pemulihan |
| U10 | Posisi historis lalu posisi segar | Tunggu fix layak; posisi lama tidak masuk jarak |
| U11 | Rekam 15 menit layar terkunci | Selagi OS mengizinkan, sesi berjalan; sensor berhenti setelah akhir |
| U12 | Sampel duplikat, mundur, lonjakan, akurasi buruk | Tidak menambah jarak palsu; patokan tidak tercemar |
| U13 | Jeda 16 s dalam sesi 120 s | Celah 13,33%; tinjau sesuai ambang awal V2 10%; tidak mengarang segmen |
| U14 | Kecepatan puncak tidak tersedia | Rata-rata dihitung; puncak null/“—” |
| U15 | Process death/reboot | Checkpoint terputus tersedia; tidak membuat segmen lintas reboot |
| U16 | Selesai 2 km/180 s offline dari 998 km, buka kembali | Resmi 998 km, lokal 1.000 km, satu outbox, pengingat sementara |
| U17 | Respons hilang setelah commit, retry 5 kali | Resmi 1.000 km, satu perjalanan, satu pengingat, tidak ada alert duplikat |
| U18 | Kunci sama, isi/jalur berbeda | 409; tidak ada mutasi |
| U19 | ID peristiwa sama dengan kunci baru | Isi identik dedup; isi berbeda konflik |
| U20 | Permintaan serentak dan sesi tumpang tindih | Maksimum satu efek untuk duplikat; salah satu sesi irisan ditolak |
| U21 | Kegagalan setelah insert sebelum pengingat | Rollback semua mutasi; retry sah dapat berhasil |
| U22 | Sumber dicabut, siklus basi, nilai mustahil | 409/422 sesuai kontrak; odometer tidak berubah |
| U23 | 429, 503, 422 dan restart | Backoff/Retry-After; penolakan permanen tidak diulang terus |
| U24 | Tambah 1.999 m lalu 1 m dari sisa 2.000 m | 1 m lagi lalu jatuh tempo |
| U25 | Lewat 3 km lalu baca pengingat | Pengingat tetap aktif |
| U26 | Notifikasi ditolak | Status pengingat dalam aplikasi tetap ada |
| U27 | Servis 1.000 km dikirim dua kali | Satu servis, siklus baru target 1.100 km |
| U28 | Servis dini 998 km atau terlambat 1.003 km | Target 1.098 atau 1.103 km sesuai fixture |
| U29 | Panel 1.002 km vs estimasi 1.003 km, lalu panel 997 km | Selisih −1 km perlu alasan; 997 km di bawah anchor 998 km ditolak |
| U30 | Draf servis dengan antrean, kiriman siklus lama dari perangkat lain | Finalisasi ditahan; kiriman basi konflik tanpa tambahan meter |
| U31 | Versi basi atau servis penutup tanpa siklus | Tolak, refresh, draf tidak hilang |
| U32 | Beralih motor ke mobil | Data dan status mobil tidak berubah |
| U33 | Periksa APK, API, log dan cache antar akun | Tidak ada admin secret, koordinat mentah cloud/log, atau cache silang |
| U34 | Layar 360 dp, text scale 200%, TalkBack, light/dark | Fungsi terbaca dan dapat diakses |
| U35 | Rotasi/back/reconnect ketika merekam | Tidak ada sesi, upload atau pengingat duplikat |
| U36 | Manual pabrikan motor dan mobil | Sumber model/tanggal/interval tercatat, atau label simulasi/masukan pemilik |
| U37 | Uji 5 pengguna pada Beranda | ≥ 4 memahami kendaraan dan status servis dalam 5 detik |
| U38 | Gabungan waktu dan jarak, keduanya tercapai | Satu pengingat per siklus; baca tidak menutup |
| U39 | 31 Januari + 1 bulan; pindah zona waktu | Tanggal 28 Februari pada nonkabisat; tanggal target stabil |
| U40 | Snapshot server mencakup trip yang responsnya hilang | Proyeksi perangkat tidak menjumlahkan trip dua kali |
| U41 | Pengingat sementara kemudian trip ditolak | Data resmi tetap; proyeksi dan pengingat sementara dikoreksi |
| U42 | Cloud pause atau kuota habis selama perjalanan | Rekam/simpan lokal, proyeksi tersedia, retry tidak agresif |
| U43 | Logout A dengan outbox, login B | Peringatan; data A terkunci; tidak ada unggah dengan identitas B |
| U44 | Backup terenkripsi, restore perangkat baru, impor dua kali | Data lengkap yang sah; tidak ada token/duplikasi; password salah gagal aman |
| U45 | Koreksi panel tanpa servis | Anchor berubah; target servis dan histori tetap; trip lama tidak ditambahkan lagi |
| U46 | Pindah sumber dengan trip dari perangkat lama | Hanya sumber baru berwenang; trip basi perlu tinjauan |
| U47 | APK release, validasi JWT, payload oversized, request spam | Non-debuggable dan signed; token invalid ditolak; pembatasan sumber daya bekerja |
| U48 | Periksa dependency, secret dan lisensi | Bukti scan/review; tidak ada temuan kritis/tinggi terbuka yang tidak dimitigasi |
| U49 | Reduced motion, refresh berulang, live speed | Tidak ada bounce berlebihan/flicker; penghalusan tidak mengubah statistik resmi |
| U50 | Hapus akun/data ketika offline dan kemudian online | Status penghapusan jujur; proses cloud terkonfirmasi; tidak ada unggah ulang dari outbox lama |
| U51 | Login pertama offline, sesi lama offline, revoke online | Login pertama membutuhkan jaringan; data lokal sesuai kebijakan; operasi cloud ditolak jika revoke |
| U52 | Draf servis offline dan preview target | Draf tersimpan; siklus resmi tetap; commit setelah antrean selesai dan validasi ulang |
| U53 | Simulasi GPS palsu/tidak masuk akal pada fixture pengujian | Ringkasan mustahil ditolak; sinyal mock tidak diperlakukan sebagai bukti absolut |
| U54 | Pengujian degradasi SMTP/pemulihan MFA | Jalur pemulihan teruji atau batas jelas; tidak mengandalkan pengiriman email yang belum diverifikasi |

### 14.2 Nonfungsional — N01–N14

Sumber: `PRD.md`. Status awal seluruh kasus: **NOT_RUN**.

| ID | Indikator | Target penerimaan / metode |
|---|---|---|
| N01 | Respons tombol | p95 ≤ 100 ms dari sentuhan Mulai ke status Mencari lokasi; 30 percobaan per perangkat dengan izin siap |
| N02 | Posisi awal | Median ≤ 5 s dan p95 ≤ 15 s di ruang terbuka; 30 percobaan per kondisi cold/warm; catat timeout |
| N03 | Sampel ke tampilan | p95 ≤ 250 ms dari callback sampel layak ke frame pertama yang memuat pembaruan; ≥ 300 sampel; umur sensor dilaporkan terpisah |
| N04 | Kelancaran UI | Target p95 frameOverrunMs ≤ 0 pada Android 12+; pantau p99 dan target jank < 1% sebagai sasaran tambahan pada skenario utama; 10 iterasi build rilis |
| N05 | API dan jaringan | Setelah warm-up: p95 server ≤ 300 ms, p95 klien ≤ 1,5 s; 200 unggahan, 10 klien pada data terpisah; cold start dilaporkan terpisah |
| N06 | Akurasi jarak | Median galat ≤ 5% per jenis kendaraan pada rute acuan ≥ 10 km, minimal 5 perjalanan per jenis/kondisi; laporkan galat maksimum, celah dan resolusi panel |
| N07 | Drift dan daya | Drift diam ≤ 30 m per 10 menit di ruang terbuka; tambahan konsumsi ≤ 5 poin persentase per jam dibanding kontrol, 3 pasang sesi 60 menit per perangkat |
| N08 | Integritas | Nol duplikasi, mutasi parsial atau akses silang dalam rangkaian uji wajib |
| N09 | Recovery | Data final yang telah commit lokal tetap ada setelah process death/reboot; checkpoint interval awal 5 s saat rekaman, uji kehilangan sejak checkpoint terakhir |
| N10 | Aksesibilitas | Text scaling 200%, TalkBack, contrast target, 48 dp, reduced motion, layar 360 dp; fungsi inti tetap dapat digunakan |
| N11 | Usability | Minimal 4 dari 5 pengguna dapat menyebut kendaraan dan status servis dalam 5 detik |
| N12 | Biaya dan degradasi | Operasi lokal tetap bekerja ketika free tier pause, jaringan putus atau kuota habis; tidak ada biaya tambahan wajib |
| N13 | Keamanan rilis | Nol temuan kritis/tinggi yang belum dimitigasi dan disetujui dalam cakupan audit; nol server secret di APK/repo; test A/B lulus |
| N14 | Portabilitas | Backup berhasil dipulihkan pada perangkat bersih; impor berulang tidak menggandakan peristiwa; backup salah password ditolak tanpa mutasi |

### 14.3 Tracking — TE01–TE35

Sumber: `TRACKING_ENGINE.md`. Status awal seluruh kasus: **NOT_RUN**.

| ID | Skenario | Hasil wajib | PRD |
|---|---|---|---|
| TE01 | Cached fix 8 s, lalu fix baru | Fix lama ditolak, durasi baru mulai pada fix layak | U10 |
| TE02 | Akurasi 25 m / 25,01 m | Tepat batas diterima, lebih ditolak | U12 |
| TE03 | Duplikat timestamp, mundur, masa depan | Tidak menambah jarak/peak atau menggeser anchor | U12 |
| TE04 | NaN, infinity, latitude 91 | Ditolak tanpa mutasi | U12/U53 |
| TE05 | Segmen 71 m dalam 1 s | Ditolak; anchor baik tetap | U12 |
| TE06 | Segmen tepat 70 m / 1 s | Lolos gate speed; masih mengikuti classifier | U12 |
| TE07 | 3 titik diam, speed 0,2 m/s, spread dalam uncertainty | STATIONARY, tidak menjumlah jitter | N07 |
| TE08 | Keluar diam, 2 speed valid ≥1,5 | Seed pada titik konfirmasi; tanpa backfill | N06 |
| TE09 | Low-speed stop-go, titik di bawah deadband | Tidak hitung ganda, akumulasi net saat layak; ukur bias | N06 |
| TE10 | Fix detik 35 → 51 dalam trip 120 s | Gap 16 s = 13,33%; partial; tidak menambah garis penghubung | U13 |
| TE11 | Gap persis 10 s tanpa explicit loss | Tidak otomatis putus karena threshold >10; gate lainnya berlaku | U13 |
| TE12 | Gap 12 s/120 s | Tepat 10%; tidak partial karena rasio saja | U13 |
| TE13 | Provider loss lalu mock lalu fix baru | Union gap, reset seed, review wajib; tidak double count | U53 |
| TE14 | Speed null sepanjang 2 km/180 s | Average 40, peak null | U14 |
| TE15 | Speed valid 48 km/jam, lalu invalid/outlier | Peak tetap 48, live “—” ketika invalid | U14/U49 |
| TE16 | Stop 30 s setelah terakhir fix | Tail gap 30 s; tidak menambah jarak | U13 |
| TE17 | 10 segmen 0,49 m yang telah lolos filter | D=4,9 m → final 5 m, bukan 0 | B01 |
| TE18 | Start tanpa fix lalu stop | Invalid/discard, tidak membuat outbox | U10/U15 |
| TE19 | Rotasi dan dua Start | Satu subscription dan trip ID | U08/U35 |
| TE20 | Double stop + callback late | Satu final, callback setelah cutoff diabaikan | U17/U35 |
| TE21 | Crash sebelum checkpoint berikut | Review checkpoint lama, tidak mengisi jarak hilang | U15/N09 |
| TE22 | Crash setelah transaksi final commit | Completed dan satu outbox dipulihkan | U16/U21 |
| TE23 | Wall clock mundur 1 jam | Durasi tetap monoton; UTC dari anchor, flag bila perlu | U15 |
| TE24 | Reboot lalu fix baru | Tidak menyambung sesi lama; review dan sesi baru | U15 |
| TE25 | GPS-only offline, trip 2 km dari 998 | Proyeksi 1.000, reminder sementara, cloud tetap 998 | U16 |
| TE26 | Retry 5 kali setelah server commit | Satu event, odometer 1.000, satu reminder | U17/U40 |
| TE27 | 1.999 m lalu 1 m terhadap target sisa 2.000 m | Sisa 1 m kemudian jatuh tempo | U24 |
| TE28 | 50 km dalam 10 s | 18.000 km/jam, server 422, tanpa mutasi | U22/U53 |
| TE29 | Mock location flagged pada release | Segmen ditahan, review bila ada bagian sah | U53 |
| TE30 | Account switch saat callback tertunda | Callback lama tidak mengubah DB akun baru | U43 |
| TE31 | Reduced motion, speed update/stale | Statistik dan jarak identik; tanpa flicker | U49 |
| TE32 | Disk failure / queue overflow | Error/review terlihat; tidak klaim sukses atau menghubungkan gap | N09 |
| TE33 | Antimeridian, koordinat sama, near pole | Geodesic finite, simetris dalam toleransi, zero untuk titik sama | B01 |
| TE34 | Rounding duration, ratio di batas, max API payload | Client/server sama-sama menerima nilai sah dan menolak nilai invalid | U22 |
| TE35 | Sampling profile change | Satu provider aktif, generation lama ditolak, tidak reset durasi | N06/N07 |

### 14.4 Security — ST01–ST42

Sumber: `SECURITY.md`. Status awal seluruh kasus: **NOT_RUN**.

| Test | Skenario defensif | Hasil yang diharapkan | PRD |
|---|---|---|---|
| ST01 | Public signup langsung ke Auth saat ditutup | Ditolak; tidak ada user baru | SEC04/U47 |
| ST02 | Password/MFA flow valid, salah, expired | Hanya sesi valid sesuai kebijakan | SEC01/U02/U54 |
| ST03 | Recovery privat dan SMTP unavailable | Tidak membuka akun tanpa verifikasi; batas ditampilkan | SEC04/U54 |
| ST04 | JWT invalid signature, wrong issuer/audience, expired | 401; nol mutasi | SEC01/U02/U47 |
| ST05 | Token anon/admin pada user route, subject invalid | Ditolak | SEC01/U47 |
| ST06 | Signout/revoke dengan token lama masih hidup | Session gate menolak sesuai kontrak; expiry residual dilaporkan bila ADR | SEC01/U51 |
| ST07 | Akun MFA hanya aal1 | Operasi yang mensyaratkan aal2 ditolak | SEC01/U47 |
| ST08 | Fresh proof palsu, expired, reuse untuk aksi berbeda | Ditolak, proof tidak dapat dipakai ulang | SEC01/U50 |
| ST09 | A/B seluruh read/write route lintas owner | 404/deny, tidak ada kebocoran/mutasi | SEC01/U01 |
| ST10 | Field owner_id/role/estimate_m tambahan | 400/422, tanpa assignment | SEC05/U47 |
| ST11 | Source/cycle/anchor milik vehicle lain | Ditolak FK/authorization | SEC02/U22/U46 |
| ST12 | Runtime role akses tanpa owner context | Nol row atau fail closed | SEC02/U03 |
| ST13 | Pooled connection A→B→no context, rollback | Tidak ada context leak | SEC02/U03 |
| ST14 | Role grants, public EXECUTE, Data API exposure | Tidak ada akses bisnis langsung/role escalation | SEC02/03/U01 |
| ST15 | Input teks/query/cursor invalid pada fixture | Ditolak/treated literal, tidak ada SQL execution | SEC05/U47 |
| ST16 | Oversized/chunked payload, invalid JSON, malformed number | 413/400/422 sesuai kontrak sebelum mutasi | SEC04/05/U47 |
| ST17 | Pagination dan reconcile list melebihi cap | Reject/bounded sesuai kontrak | SEC04/U47 |
| ST18 | Quota concurrency pada endpoint lokal | Atomic limit, 429 + Retry-After; no quota rollback bypass | SEC04/U23/U47 |
| ST19 | Lost response after commit; retry 5 kali | Satu ledger/trip/odometer/reminder | SEC06/U17 |
| ST20 | ID/key sama dan payload berubah | 409; no mutation | SEC06/U18/U19 |
| ST21 | Concurrent write dan overlapping trip | No duplicate; constraints/lock bekerja | SEC06/U20 |
| ST22 | Inject fault setelah insert sebelum reminder (test-only) | Full rollback, retry sah berhasil | SEC06/U21 |
| ST23 | Receipt dihapus menurut retensi; replay event lama | Dedup via permanent ledger | SEC06/U19 |
| ST24 | Stale source/anchor/cycle setelah transfer/service | Conflict; tidak menambah jarak | SEC06/U22/U30/U46 |
| ST25 | Summary impossible, invalid gap/version, boundary values | 422/konflik sesuai kontrak, rollback | SEC08/U53 |
| ST26 | Mock/stale GPS fixture dan device integrity unavailable | Review/deny sesuai tracking; local UI tetap aman | SEC08/U53 |
| ST27 | Inspect signed release manifest, minified APK | Non-debuggable; no test provider, no admin secret | SEC07/U33/U47 |
| ST28 | Invalid TLS cert, cleartext, redirect lintas host | Fail closed; tidak bocor bearer token | SEC07/U47 |
| ST29 | Exported component, intent/deep link salah akun | Tidak membuka/mutasi data yang tidak sah | SEC07/U33 |
| ST30 | Logout A, worker in-flight, login B | No cross-account data/upload/cache flash | SEC07/U43 |
| ST31 | Key invalidation, device lock/reboot | Data terlindungi; recovery jelas, no silent overwrite | SEC07/11/U44 |
| ST32 | OS backup/transfer dan file export inspection | Vault/token/DB excluded sesuai kebijakan; user export explicit | SEC07/11/U33 |
| ST33 | Backup correct passphrase, clean device, import dua kali | Merge sah, no duplicate; no auth secret | SEC11/U44 |
| ST34 | Wrong password, tampered/truncated header/tag, unsupported version | No plaintext use, no mutation | SEC11/U44 |
| ST35 | Oversize backup, invalid schema/cross-owner restore | Bounded rejection; no overwrite | SEC11/U44 |
| ST36 | Offline deletion dan online interrupted deletion/retry | Honest status; access denied while DELETING; no resurrection | SEC01/11/U50 |
| ST37 | Cloud unavailable/quota habis | Local core berfungsi; backoff, pending status, tidak auto-pay | SEC12/U42 |
| ST38 | Gitleaks/dependency/license/CI permissions review | No secret, review high/critical, no PR production secrets | SEC09/10/U48 |
| ST39 | Logging requests/error/backup/recovery | No token, raw location atau personal notes | SEC05/07/U33 |
| ST40 | AI-generated change mencoba bypass auth/test atau tambah dependency | Review gate menolak; no privileged agent action | SEC10/U48 |
| ST41 | User correction manual yang sah + replay | Anchor/history aman; no cycle reset | SEC06/U45 |
| ST42 | Refresh race dan network drop dengan outbox | Single-flight, owner binding dan no duplicate | SEC01/06/U02/U43 |

### 14.5 UX — UX01–UX20

Sumber: `DESIGN.md`. Status awal seluruh kasus: **NOT_RUN**.

| ID | Skenario | Kriteria penerimaan | Trace |
|---|---|---|---|
| UX01 | Beranda first-use, 5 peserta | ≥4/5 menyebut kendaraan dan status servis dalam 5 detik | N11/U37 |
| UX02 | 360 dp, text 200%, semua layar | Tidak ada fungsi inti terpotong atau CTA tak terjangkau | N10/U34 |
| UX03 | TalkBack, keyboard, modal, back | Urutan logis, label jelas, fokus tidak hilang | N10/U34 |
| UX04 | Light/Dark/System dan contrast audit rendered | Teks ≥4.5:1 normal, ≥3:1 besar, kontrol penting ≥3:1; status tidak hanya warna | N10/U34 |
| UX05 | Cold start/theme change, refresh dan rotate | Tidak ada blank flash yang dapat direproduksi pada flow normal; jika terjadi catat dan perbaiki | N04/U35/U49 |
| UX06 | Mulai dengan izin siap 30 kali/device | p95 respons ≤100 ms; status waiting jelas sebelum fix | N01 |
| UX07 | Fix dingin/hangat, GPS lemah | Median ≤5 s/p95 ≤15 s di ruang terbuka sebagai target; kondisi lambat jujur | N02/U09/U10/U12 |
| UX08 | ≥300 sampel layak, layar aktif | Callback ke frame pembaruan p95 ≤250 ms; age/lag terpisah | N03 |
| UX09 | Macrobenchmark build rilis, ≥10 iterasi per skenario | p95 frameOverrunMs ≤0 pada API 31+; p99 dan jank dilaporkan, target jank <1% | N04 |
| UX10 | Animation scale 0, rapid nav, repeat tap | Gerak dikurangi/instan; tidak ada bounce berlebih, sesi ganda atau action ganda | U08/U35/U49 |
| UX11 | Offline 998 km + 2 km | Lokal 1.000 km, resmi 998 km, pengingat sementara jelas | U16/U40 |
| UX12 | Sync confirmation/rejection | Tidak ada double count/alert; alasan proyeksi berubah terlihat | U17/U41 |
| UX13 | Servis offline/draf, conflict | Preview diberi label; siklus resmi tetap hingga commit | U30/U31/U52 |
| UX14 | Izin notifikasi ditolak | Pengingat dalam aplikasi tetap dapat digunakan | U26 |
| UX15 | Weak GPS, null speed, process death | Null ≠ 0, tidak mengarang jarak, review checkpoint tersedia | U13–U15 |
| UX16 | Logout A/login B/deep link lama | Tidak ada flash atau cache silang, auth gate bekerja | U33/U43 |
| UX17 | Backup/restore/deletion | Dampak jelas, tidak mengklaim keberhasilan palsu, password salah tidak mutasi | U44/U50 |
| UX18 | Date/month boundary, combined schedule | Nilai sisa meter tepat, tanggal stabil, satu pengingat | U24/U38/U39 |
| UX19 | P1 statistik dan English (jika dirilis) | Agregat konsisten, label periode/unit benar, screen reader memahami chart | F15 |
| UX20 | Layar terkunci, low battery, return to active session | Service tetap pemilik sesi selama OS mengizinkan; tidak membuat sesi baru | U11/U35/N07 |

### 14.6 Referensi — REF01–REF24

Sumber: `REFERENCES.md`. Status awal seluruh kasus: **NOT_RUN**.

| ID | Skenario | Kriteria lulus |
|---|---|---|
| REF01 | Canonical remote | URL, commit SHA, tag/branch dan tanggal dapat dilacak |
| REF02 | License root/file | Lisensi sesuai setiap file/library/aset yang digunakan |
| REF03 | Transitive inventory | Tidak ada dependency/asset tidak dikenal atau tanpa disposition |
| REF04 | Upstream build | Build asli dan unit/lint dilaporkan tanpa bypass |
| REF05 | API minimum | Test pada minimum OS yang dipilih, ADR bila perubahan |
| REF06 | Original release smoke | Signed test build dapat dijalankan tanpa secret production |
| REF07 | Permissions | Tidak ada permission tambahan tanpa kebutuhan/approval |
| REF08 | Network egress | Tidak ada endpoint upstream, telemetry atau koordinat mentah yang dikirim tanpa izin |
| REF09 | One location service | Tidak ada dua service/subscription/engine saat rekam |
| REF10 | Distance and cycle | Fixture LAJU lulus setelah reuse/migrasi |
| REF11 | HTTP stack | Tidak ada dua jalur client untuk operasi bisnis yang sama |
| REF12 | Account isolation | RLS/owner scope, local account separation dan logout lulus |
| REF13 | UI ownership | Semua layar memakai token, font, icon dan motion yang ditetapkan |
| REF14 | Reference record | Dua referensi aktual per layar final, keputusan adaptasi tercatat |
| REF15 | Asset rights | Tidak membawa logo, screenshot, font atau ilustrasi tanpa izin |
| REF16 | Backup | Format backup dan recovery sesuai SECURITY, bukan insecure upstream export |
| REF17 | Codebase fallback | Alasan accept/reject kandidat dan effort comparison tercatat |
| REF18 | Toolchain pinning | Version catalog/lock, checksums, CI pin dan dependency graph tersedia |
| REF19 | Security scans | Scan/review temuan sesuai SECURITY, tidak upload data privat |
| REF20 | Cost gate | Tidak ada wajib paid component; hosted quota/fallback terdokumentasi |
| REF21 | Reproducible handoff | Anggota lain dapat clone LAJU dan build dari petunjuk tertulis |
| REF22 | Agent compliance | Tidak menggabungkan repo, mengubah lisensi atau menambah dependency tanpa approval |
| REF23 | Update regression | Update upstream melewati review provenance, migration dan test terdampak |
| REF24 | Distribution notices | Paket distribusi memenuhi atribusi dan kewajiban lisensi terverifikasi |

## 15. Referensi implementasi dan keputusan terbuka

Referensi berikut telah digunakan sebagai bagian dari spesifikasi sebelumnya; halaman tidak diperiksa ulang dalam penyusunan TESTING ini. Verifikasi versi aktual dan kompatibilitas sebelum implementasi:

- [Android testing](https://developer.android.com/training/testing) · [Compose testing](https://developer.android.com/develop/ui/compose/testing) · [Room migration](https://developer.android.com/training/data-storage/room/migrating-db-versions).
- [Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) · [Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics) · [Perfetto](https://perfetto.dev/).
- [Supabase local development](https://supabase.com/docs/guides/local-development) · [PostgreSQL row security](https://www.postgresql.org/docs/current/ddl-rowsecurity.html) · [OpenAPI](https://spec.openapis.org/oas/v3.1.1.html).
- [OWASP MASVS](https://mas.owasp.org/MASVS/) · [MASTG](https://mas.owasp.org/MASTG/) · [API Security](https://owasp.org/www-project-api-security/) · [MobSF](https://github.com/MobSF/Mobile-Security-Framework-MobSF) · [ZAP](https://www.zaproxy.org/).
- [OSV-Scanner](https://github.com/google/osv-scanner) · [Gitleaks](https://github.com/gitleaks/gitleaks) · [k6](https://github.com/grafana/k6) · [GitHub Actions](https://docs.github.com/actions).

| Open item | Bukti untuk menutup |
|---|---|
| Codebase dan minimum Android | Audit Vectura/fallback, original build, actual compatibility |
| OpenAPI V3 dan migration final | Generate contract, validate, implement real API and PostgreSQL tests |
| Perangkat fisik dan rute acuan | Model/OS/GMS, test consent, independent reference, results N01–N07/N09 |
| Provider quotas/session/SMTP/MFA | Test deployment, observed behavior dan documented fallback |
| Backup interoperability | Test vectors, clean-device restore, migration and resource profiling |
| UX screenshots dan motion | Actual rendered light/dark, TalkBack, frame evidence, usability |
| License, APK security and dependency scan | Pinned source, report, disposition and signed release evidence |
| Operations/Roadmap | Alokasi test capacity, retention, release and rollback plan pada dokumen berikutnya |

**Status akhir dokumen:** rencana dan register telah disusun, bukan hasil eksekusi. Tidak ada APK, integration suite, migrations V3 aktual, source code aplikasi atau data benchmark yang diuji dalam pembuatan file ini. Parameter tambahan (coverage diagnostik, pengulangan race, contoh pacing, test environment dan evidence layout) adalah usulan implementasi yang dapat diubah melalui review tanpa mengurangi kriteria PRD. Seluruh target P0 dan batas keamanan tetap berlaku.

Dokumen berikutnya: `ROADMAP.md`, untuk mengalokasikan implementasi dan quality gates berdasarkan dependensi, kapasitas tim serta bukti pengujian yang dibutuhkan.
