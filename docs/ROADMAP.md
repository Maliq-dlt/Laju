# LAJU — Engineering Roadmap & Delivery Plan

**Versi:** 3.0  
**Tanggal:** 14 Desember 2026  
**Status:** Rencana implementasi; seluruh pekerjaan dan pengujian aktual belum diverifikasi  
**Target:** Android native · MVP privat · Offline-first · Rp0 dalam batas layanan gratis  
**Posisi:** Dokumen 08/10 — LAJU Master Development Blueprint

> LAJU tidak dianggap selesai ketika berhasil dikompilasi. LAJU dianggap siap dirilis ketika perjalanan nyata dapat direkam, dipulihkan, disinkronkan tanpa duplikasi, dan menghasilkan pengingat servis yang benar, dengan bukti keamanan, akurasi, aksesibilitas, dan pemulihan data.

## 0. Kontrak dokumen

Roadmap ini mengatur **urutan pengerjaan, dependensi, deliverable, prioritas, bukti kelulusan, dan keputusan go/no-go**. Tidak menggantikan spesifikasi teknis atau mengubah target penerimaan.

| Sumber V3 | Otoritas yang digunakan |
|---|---|
| `PRD.md` §4, §7–8, §14–17 | Lingkup P0/P1/P2, F01–F15, U01–U54, N01–N14, gate GATE-0–5 |
| `ARCHITECTURE.md` §1, §4–11 | ADR, batas modul, schema, kontrak API, rekonsiliasi, gate G1–G7 |
| `PRD.md` §10 dan `TESTING.md` | Reference-first, UI01–UI10, token, state, motion, UX01–UX20 |
| `TRACKING_ENGINE.md` §3–15 | Algoritma gps-1, TE01–TE35, lifecycle, fixture, pengujian lapangan |
| `SECURITY.md` §3–14 | Trust boundaries, SG0–SG6, ST01–ST42, release hardening, backup dan recovery |
| `REFERENCES.md` §6–13 | G-R01–G-R08, REF01–REF24, audit upstream, provenance, fallback |
| `TESTING.md` §11–14 | Definisi evidence, environment, release gate terpadu dan register 189 kriteria |

`AGENTS.md` (root) dan `docs/OPERATIONS.md` kini tersedia; status pekerjaan aktual per paket dicatat di `docs/IMPLEMENTATION_STATUS.md`. V2 menyebut OpenAPI, SQL, BPMN, HTML, CSV pendamping; artefak asli tersebut belum diaudit ulang dalam pekerjaan ini. Jangan menjadikannya kontrak V3 tanpa verifikasi dan revisi.

Jika ada konflik, ikuti otoritas dokumen per domain; catat ADR dan dampak terhadap PRD/test IDs. Jangan memutuskan perubahan lingkup diam-diam. Seluruh estimasi waktu dan work package di sini adalah usulan perencanaan, bukan hasil pengukuran produktivitas tim.

## 1. Strategi delivery

### 1.1 Satu fondasi, satu vertical slice

Gunakan kandidat Vectura Garage hanya setelah hard gate audit; fallback Android Architecture Templates resmi Google jika tidak layak. Now in Android, OpenTracks, Traccar, dan referensi lainnya bukan kumpulan repo yang harus dilebur. Reuse selektif, dengan lisensi dan asal kode tercatat.

Baseline: Kotlin + Compose, Room, StateFlow, Coroutines, Hilt, WorkManager, FLP foreground service; Ktor/OkHttp; Supabase Edge Functions TypeScript/Deno, PostgreSQL dan Auth. Tidak ada Rust/Node server mandiri, peta wajib, AI internal, atau dua tracker pada MVP. Versi stabil dan minimum OS baru dikunci setelah audit kompatibilitas. Keputusan yang membutuhkan ADR mengikuti ARCHITECTURE, bukan selera agent.

Bangun satu alur lengkap lebih dulu: motor 998 km → perjalanan sintetis 2 km → estimasi lokal 1.000 km dan pengingat sementara → transaksi server sekali → servis pada 1.000 km → target 1.100 km. Mobil pembanding tidak berubah. Kembangkan vertical slice tersebut menjadi alur fisik, sinkronisasi yang tahan gangguan, UI premium dan recovery. Jangan membuat semua layar kosong atau semua endpoint sekaligus.

### 1.2 Prioritas rilis

| Lingkup | Keputusan |
|---|---|
| P0 / S01–S10 / F01–F14 | Wajib untuk MVP privat: akun, garasi, tracking, recovery, jadwal jarak/waktu, servis/koreksi, sync, privacy/backup/deletion, design/accessibility, security/release |
| P1 / S11 / F15 | Statistik mingguan dan bahasa Inggris; kerjakan setelah P0 stabil. Jika ditunda, tandai UX19 dan tes F15 terkait NOT_APPLICABLE dengan alasan yang disetujui |
| P2 / S12–S14 | Multi-komponen, peta/GPX, OBD2, push jarak jauh, iOS; tidak masuk jadwal MVP tanpa perubahan lingkup |

Demo akademik boleh berupa subset P0 dan ditandai **PROTOTYPE**, bukan MVP lengkap. Tidak boleh memakai shortcut yang mengorbankan isolasi data, validasi server, integritas transaksi atau keselamatan berkendara.

## 2. Dependency graph dan critical path

```mermaid
flowchart TD
  A[GATE-0: audit dan fondasi] --> B[GATE-1: domain dan Room]
  A --> C[Spike Auth dan PostgreSQL role/pool]
  A --> D[Referensi UI dan token]
  B --> E[GATE-2: reducer dan GPS fisik]
  B --> F[Outbox dan kontrak API]
  C --> F
  E --> G[GATE-3: sync end-to-end]
  F --> G
  D --> H[UI states dan aksesibilitas]
  B --> H
  E --> H
  G --> I[GATE-4: backup, restore, deletion dan UX]
  H --> I
  E --> J[Pengukuran lapangan dan tuning]
  G --> K[Uji abuse dan recovery jaringan]
  I --> L[GATE-5: signed release dan keputusan rilis]
  J --> L
  K --> L
```

Critical path operasional adalah audit/build → domain/persistence → recorder + transaksi sinkronisasi → recovery/UX → release. Jalur cloud dan desain dapat dikerjakan paralel dengan core lokal; tidak boleh diaktifkan sebelum gate masing-masing lulus. Uji lapangan dimulai segera setelah recorder aman, bukan menunggu minggu terakhir. Rekonsiliasi membership, revocation, enkripsi backup, dan kompatibilitas upstream adalah spike risiko tinggi yang harus diuji sejak awal. Bila berjalan sendiri, lakukan serial berdasarkan dependensi; tidak ada asumsi paralelisme developer dan AI.

## 3. Tahapan kerja, estimasi dan kapasitas

Satuan **person-day (PD)**: satu hari kerja efektif seorang kontributor, asumsi perencanaan sekitar 6 jam fokus. Estimasi mencakup coding, review, dokumentasi dan tes terkait; bukan durasi kalender, bukan harga layanan, dan bukan janji. Kalender disusun setelah kapasitas nyata diketahui.

| Fase | Hasil utama | PD usulan | Dependensi |
|---|---|---:|---|
| R0 | Audit starter, spike risiko, reproducible baseline | 4–6 | Dokumen V3 |
| R1 | Core domain, Room, vault, proyeksi lokal | 7–10 | R0 |
| R2 | Tracking reducer, service, recovery, uji fisik awal | 9–13 | R1 |
| R3 | Auth, Edge API, database, sync, rate limit | 11–16 | R1 + spike R0; integrasi final R2 |
| R4 | UX lengkap, backup, restore, deletion | 10–15 | R1–R3; desain awal paralel |
| R5 | Field benchmark, security regression, release | 8–12 | R2–R4; persiapan sejak R0 |
| **Total baseline P0** | **Tanpa P1/P2** | **49–72** | Semua gate |
| Cadangan risiko (~20%, dibulatkan ke atas) | Rework, dependency/SDK, OEM, pool, restore | 10–15 | Sesuai risiko |
| **Total rencana** | **Estimasi kasar** | **59–87** | Re-estimasi setelah R0/R2 |

Untuk 1 developer dengan 5 PD/minggu, rentang kapasitas kasar 12–18 minggu kerja; jika hanya 2 PD/minggu, 30–44 minggu. Untuk 4 orang dengan 20 hari efektif tersedia 80 PD teoritis, tetapi review, jadwal kuliah, skill, akses perangkat dan critical path mengurangi kapasitas efektif. Empat minggu tidak dijamin cukup untuk rilis V3; jangan memaksakan target itu. Aktivitas berkendara untuk field test, pending service provider dan review tidak selalu dapat diparalelkan.

### 3.1 Pembagian tanggung jawab

| Role | Ownership | Review silang |
|---|---|---|
| PO / QA | Scope, manual kendaraan, fixture, traceability, keputusan rilis | Memeriksa bukti dari semua role |
| Android UI | Design system, state rendering, navigasi, accessibility | Integrasi domain dan tracking |
| Android core / tracking | Domain, Room, service, GPS, outbox lokal | Backend dan security |
| Backend / security | Auth, DB roles, migrations, Edge API, rate limit, CI security | Core/QA; tidak menyetujui keamanan sendiri tanpa review |

Pada proyek pribadi, pemilik dapat memegang semua role tetapi melakukan review terpisah dari sesi coding, menggunakan bukti otomatis dan checklist. AI adalah pembantu implementasi, bukan pemilik release key, administrator production, atau pemberi persetujuan rilis. Pekerjaan keamanan berisiko tinggi harus mendapat review manusia yang kompeten; jika tidak tersedia, catat keterbatasan dan jangan membuat klaim assurance berlebihan.

## 4. R0 — Foundation, upstream audit dan risk spikes

**Gate keluar:** GATE-0 / G1 / SG0 / G-R01–G-R08. **Owner:** seluruh role; PO memutuskan basis setelah audit.

| WP | Pekerjaan dan output | Syarat selesai |
|---|---|---|
| R0.1 | Inventaris tujuh spesifikasi, ADR, test register, environment dev/test/release; identifikasi konflik dan source artifacts V2 | Daftar sumber dan keputusan tertulis; tidak mengklaim artefak yang belum diperiksa |
| R0.2 | Audit kandidat Vectura di lingkungan terisolasi tanpa credential; pin SHA, periksa lisensi, Gradle wrapper, scripts, manifest, egress, dependency | Bukti G-R01–08, scorecard jika semua hard gate lulus; fallback bila gagal |
| R0.3 | Build asli sebelum adaptasi; tentukan JDK/SDK/AGP/Kotlin/KSP/Room/Compose yang kompatibel; audit minSdk 26 vs kebutuhan upstream | Build/lint/test baseline, dependency graph, Android support matrix, hasil smoke test |
| R0.4 | Tetapkan repo privat, package identity, CI dasar, secret scanning, test variant dan konfigurasi signing test | Build reproduktif tanpa secret produksi, CI log, dependency locks dan license inventory |
| R0.5 | Spike Supabase test/local: token nyata, role nonprivileged, transaction-scoped identity, pool reuse A/B/no-context/rollback, Data API exposure | Bukti kelayakan atau blocker cloud; tidak beralih ke service role untuk runtime |
| R0.6 | Spike vault/Keystore, auth recovery Rp0, backup profile, permissions; cek kapasitas perangkat dan distribusi APK | Risk register dan owner; belum menyatakan recovery/security lulus penuh |
| R0.7 | Pilih referensi UI03/UI05/UI07, tentukan review workflow, theme token dasar; siapkan fixture dan manual kendaraan | Referensi jelas, tidak menyalin aset proprietary; rencana field test aman |

Timebox kandidat codebase sekitar dua hari kerja untuk keputusan awal sesuai REFERENCES. Jika bukti tidak lengkap, status bukan PASS; gunakan starter resmi untuk prototype lokal sambil menyelesaikan audit dasar starter. Jangan menghabiskan sprint mengubah upstream Android 10+ agar Android 8 berjalan tanpa alasan produk. Jika minSdk berubah, review D06 dan dokumentasikan perangkat yang tidak lagi didukung.

Perintah audit/build mengikuti REFERENCES §8, setelah inspeksi skrip. Jalankan task yang benar-benar tersedia; jangan mengarang nama variant atau module. Contoh Windows dari root Android, setelah wrapper dan lingkungan dipercaya:

```powershell
.\gradlew.bat projects
.\gradlew.bat tasks --all
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
```

**Deliverables:** keputusan base + SHA, ADR yang relevan, baseline build log, compatibility matrix, threat model awal, dependency/license inventory, CI dasar, rencana perangkat dan jadwal. REF01–08/15/17–18/21 relevan pada gate ini; sisa REF berjalan sepanjang proyek. Jika cloud spike gagal, pekerjaan lokal boleh berjalan sebagai prototype; GATE-3 tetap tertutup.

## 5. R1 — Local core dan business domain

**Gate keluar:** GATE-1 / G2 / SG1. **Owner:** Android core dan UI. Gunakan fixture test eksplisit, bukan bypass autentikasi pada release.

| WP | Pekerjaan dan output | Syarat selesai |
|---|---|---|
| R1.1 | Pure Kotlin domain: meter integer, estimasi, anchor, jadwal jarak/waktu, cycle, service dan koreksi, kalender | Unit oracle PRD §8, FX01–FX09 sesuai TESTING; input invalid ditolak |
| R1.2 | Schema Room per akun, foreign key/constraints, migration export, transactional repository dan local outbox | Tidak ada akses silang atau data orphan; transaksi rollback dan migration test |
| R1.3 | Garasi motor/mobil, source aktif, dashboard projection, lokal vs synced, pengingat provisional/official | Motor 998→1.000 km fixture, mobil tetap; no double-count, reminder offline |
| R1.4 | Riwayat, pencatatan servis/koreksi sebagai draf sesuai PRD; jangan mengubah cycle resmi offline | Target/preview konsisten, histori perjalanan tidak ditulis ulang, stale operation tidak dipaksakan |
| R1.5 | Session vault dan account partition, logout/lock, preferensi DataStore, backup OS policy | SG1; akun B tidak melihat cache A; recovery key invalidation ditangani |
| R1.6 | Compose design system dasar, theme System/Light/Dark, UI01–03 preview, state contract | Token Strive, tidak hardcode style; state snapshot fixture tidak memakai API atau GPS nyata |

**Demo internal:** tanpa cloud, gunakan fixture yang jelas diberi label sintetis. Simulasikan perjalanan selesai, proyeksi, pengingat sementara, serta draf servis. Target servis baru resmi dibuktikan pada fixture domain dan integrasi R3, bukan mengesahkan draf lokal secara diam-diam. Buktikan kalender jatuh tempo tanpa jarak tambahan dan satu reminder per cycle.

**Testing:** UNIT, S2, FX01–FX09, U IDs relevan F02/F07/F08/F09/F10/F11; migration, rollback, invalid state, privacy dan local isolation. GATE-1 bukan kelulusan seluruh F01/F06 atau pengesahan server.

## 6. R2 — Native tracking engine

**Gate keluar:** GATE-2 / G5 awal. **Owner:** Android core/QA. Satu recorder, satu reducer, satu sumber aktif; tidak ada tracking otomatis sepanjang hari.

| WP | Pekerjaan dan output | Syarat selesai |
|---|---|---|
| R2.1 | Pure reducer gps-1, clock abstraction, sample validation, geodesic, drift/gap handling, statistik dan rounding | TE01–TE18; synthetic fixtures dan invariants; tidak menambah jarak pada gap |
| R2.2 | FLP adapter + foreground service; izin presisi, start dari layar aktif, notification, stop/cutoff, generation | TE19–TE24/29–30 sesuai relevansi; satu subscription, tidak ada raw location setelah stop |
| R2.3 | Durable checkpoint (baseline 5 s), review partial, atomic finalize trip/outbox, process death/reboot recovery | Finalized commit tetap; tidak menyambung koordinat atau clock lama; disk failure dan stop ganda diuji |
| R2.4 | UI04–06: wait/fix, live metrics, weak GPS, offline, recovery; StateFlow dan smoothing visual terpisah | UX06–10/15/20 relevan; callback-to-frame awal, tidak ada jarak dari animasi |
| R2.5 | Uji motor/mobil awal: izin, layar terkunci, stop-go, diam, battery saver, process kill dan penempatan ponsel | Bukti perangkat fisik, catat gap/galat/timeout; tidak mengoperasikan ponsel saat kendaraan bergerak |
| R2.6 | Evaluasi sampling 1 s vs 2 s bila kapasitas cukup; adaptif hanya setelah pembuktian, version filter bila perubahan | Tidak mengaktifkan Kalman/map matching atau native JNI tanpa bukti kebutuhan dan ADR |

Gunakan WGS84 dan aturan TRACKING_ENGINE, termasuk monotonic time, kualitas sampel, threshold dan gap. Raw GPS diproses di memori; MVP tidak menyimpan atau mengunggah jejak koordinat. Jangan mengambil angka dari UI untuk menghitung odometer. Jangan mengejar angka update 120 Hz untuk sensor; refresh UI dan frekuensi sensor berbeda.

**Deliverables:** reducer source + fixtures, FLP adapter, service lifecycle, Room checkpoint/finalize, recording UI, evidence fisik awal N01–04/N06/N07/N09. TE25–28/34 dan validasi cloud dilanjutkan R3. Target benchmark final di R5; jangan menandai PASS dari satu perjalanan.

## 7. R3 — Cloud identity, transactional API dan synchronization

**Gate keluar:** GATE-3 / G3–G4 / SG2–SG4. **Owner:** Backend/security dan Android core. Boleh mulai setelah R1 dan spike awal layak; integrasi perjalanan nyata menunggu R2. Tidak ada akses database bisnis langsung dari aplikasi.

| WP | Pekerjaan dan output | Syarat selesai |
|---|---|---|
| R3.1 | Local/test Supabase, private provisioning, JWT verify, MFA TOTP, session revocation dan fresh auth contract | Negative token cases, session check dan recovery sesuai SECURITY; bukan login palsu |
| R3.2 | PostgreSQL schema, migrations, private roles/grants, RLS, transaction-scoped owner, Data API dibatasi | Uji real role dan pool A/B/no-context/rollback, no privileged runtime shortcut |
| R3.3 | Edge Functions dan OpenAPI sesuai ARCHITECTURE: schema validation, ownership, vehicle/source/cycle/anchor invariants, idempotency | POST perjalanan dan servis atomik; changed-body key reuse konflik; fixture kontrak lulus |
| R3.4 | Reconcile membership, snapshot/version, event identity dan conflict response | Respons hilang setelah commit tidak menjumlahkan ulang pending event; snapshot lama tidak menimpa hasil baru |
| R3.5 | WorkManager persistent outbox, atomic claim/recovery, backoff, retry semantics, auth refresh dan account binding | 401/409/422/429/5xx sesuai kontrak, tidak ada infinite retry atau cross-account send |
| R3.6 | Atomic rate limiter, payload/pagination/timeout, quota control, privacy-safe logs, offline degradation | ST terkait abuse/DB/API, tidak mengunggah GPS mentah; uji kuota lokal yang sah |
| R3.7 | Integrasi resmi: trip, reminder, read status, service/correction, source transfer dan stale operation handling | Demo 998→1.000→1.100, retry setelah response loss, dua klien, rollback, akun A/B |

**Syarat keras:** Cloud hanya dibuka jika JWT/identity, actual role/pool, isolation, authorization, ledger/idempotency dan quota baseline benar. Jika provider/test unavailable, gunakan mock contract untuk pengembangan UI dengan label jelas, bukan release yang menonaktifkan RLS. Uji concurrent duplicate dan rollback sungguhan; fake SQL fixture tidak membuktikan hosted PostgreSQL.

**Testing mapping:** U01–03/U17–23/U40–43/U46–47/U51/U54, TE25–28/34, ST auth/DB/API yang berlaku, N05 awal, N08/N12. Daftar ini adalah fokus, bukan pengganti register lengkap. Lakukan contract diff Android/TypeScript/PostgreSQL bila payload atau enum berubah. Tidak menggunakan credential produksi di CI atau agent.

## 8. R4 — UX lengkap, portability dan recovery

**Gate keluar:** GATE-4 / SG5. **Owner:** UI/QA + backend/security. Desain awal dapat berjalan paralel sejak R0; finalisasi bergantung pada state dan kontrak aktual.

| WP | Pekerjaan dan output | Syarat selesai |
|---|---|---|
| R4.1 | Review referensi UI01–UI10, tokens LAJU Signature, Phosphor assets resmi, bundled Manrope/Inter dengan lisensi | Reference log, token snapshot dan contrast check; UI tidak menyalin proprietary assets |
| R4.2 | Semua screen states: normal, empty, offline, error, weak GPS, permission, recovery, sync conflict | UX01–18/20 applicable; no flicker/blank-on-refresh; navigation tidak menggandakan recorder |
| R4.3 | Motion, haptic, TalkBack, font scaling, reduced motion, ukuran touch target, Indonesia localization | N10 dan usability N11; 4/5 peserta memahami kendaraan/status dalam 5 s |
| R4.4 | Ekspor JSON/CSV dan backup portable terenkripsi sesuai SECURITY §10; parsing bounds dan key policy | Salah password/tamper tidak memutasi data; tidak menyertakan token/secret/koordinat mentah |
| R4.5 | Restore dry-run, dedup ID, reconcile, rollback, clean-device test; recovery akun dan key invalidation | N14; restore dua kali tidak menggandakan event; cloud outage tidak mengunci data yang sah |
| R4.6 | Hapus akun/data dengan fresh auth dan durable/resumable workflow; status transparan, logout dan cache lock | F13, security tests, no cross-account data; gagal sebagian tidak dilaporkan selesai |
| R4.7 | Opsional setelah P0 stabil: F15 statistik mingguan dan Inggris | Review scope; UX19 applicable jika dirilis; tidak mengubah unit/data resmi |

**Deliverables:** UI state matrix, design review log, asset provenance, accessibility evidence, backup format vectors sintetis, restore report, deletion evidence dan incident rehearsal. Enkripsi backup bukan sekadar ZIP berpassword; ikuti profile LAJU-BACKUP-1 dan uji interoperabilitas sebelum menyatakan selesai. Jangan memakai production account untuk uji restore/destructive deletion.

## 9. R5 — Verification, release hardening dan final decision

**Gate keluar:** GATE-5 / G6–G7 / SG6. **Owner:** PO/QA, review semua role. Pekerjaan tes berjalan kontinu sejak awal; fase ini menyelesaikan pengukuran dan regression untuk kandidat release tertentu.

| WP | Pekerjaan dan output | Syarat selesai |
|---|---|---|
| R5.1 | Bekukan schema/API/filter version dan dependency; jalankan seluruh test register applicable | Bukti U/N/TE/ST/UX/REF per ID, commit/env; tidak ada blocker yang disembunyikan |
| R5.2 | Benchmark fisik GPS, baterai, native rendering, startup dan API | Protokol N01–N09 dan TESTING §8; laporkan gagal/timeout, cold/warm, hasil terpisah |
| R5.3 | Security regression: MobSF APK, ZAP API milik sendiri di lingkungan berizin, OSV/Gitleaks, RLS/abuse/restore | N13, ST applicable, review temuan critical/high sesuai SECURITY; tidak ada secret di APK/repo |
| R5.4 | Signed non-debuggable APK, R8, signing verification, update/migration smoke dan data recovery | Certificate fingerprint dan APK hash tercatat, key privat dijaga; test release bukan hanya debug |
| R5.5 | Free-tier review, quota degradation, offline fallback, backup/recovery rehearsal, support/runbook | N12/N14, OPERATIONS.md aktual sebelum rilis; tidak mengaktifkan billing otomatis |
| R5.6 | Demo dan release review: evidence bundle, notes, known limitations, approval manusia | Semua P0 wajib lulus; jika belum, label PROTOTYPE atau NO-GO, bukan MVP |

**Field-test capacity:** N06 minimal 5 perjalanan × ≥10 km per jenis kendaraan/kondisi, sehingga minimal 100 km motor+mobil per kondisi; dua konfigurasi penuh minimal 200 km per kondisi. N07 tiga pasangan sesi 60 menit per perangkat = 6 jam observasi jika serial. N01 30 run/perangkat; N02 30 run per cold/warm condition; N03 ≥300 sampel; N04 10 iterasi; N05 200 unggahan dengan 10 klien pada data terpisah dan pacing sesuai quota SECURITY. Gunakan rute acuan independen atau panel dengan resolusi tercatat. Jangan menguji beban produksi atau sengaja berkendara dalam situasi berbahaya. Bila kapasitas kurang, status NOT_RUN/BLOCKED dan lingkup rilis tetap terbatas.

**Target bukan hasil:** p95 touch ≤100 ms, first fix median ≤5 s/p95 ≤15 s pada kondisi uji, sample-to-frame p95 ≤250 ms, N04 frameOverrunMs p95 ≤0 pada API 31+, N05 server ≤300 ms/klien ≤1,5 s setelah warm-up, N06 median galat ≤5%, N07 drift ≤30 m/10 menit dan tambahan ≤5 pp/jam. Target jank <1% adalah sasaran tambahan sesuai PRD, tidak menggantikan N04. Gunakan metode dan disposition TESTING, bukan pengurangan sampel agar terlihat lulus.

## 10. Rencana milestone akademik empat minggu (opsional)

Alternatif jika tim perlu memenuhi jadwal V2 20 hari kerja efektif. Target adalah demo yang dapat ditelusuri, bukan janji MVP. Usulan ini menggunakan empat role; jika tim sendiri, kurangi cakupan demo atau perpanjang kalender. P0 yang belum dikerjakan tetap tercatat sebagai backlog rilis, bukan dihapus.

| Hari | Core/tracking | Backend/security | UI/QA dan evidence |
|---|---|---|---|
| 1–2 | Audit base dan fixture domain | Spike role/pool, threat model | Referensi layar, acceptance register |
| 3–5 | Room, garasi, local reminder | Auth test, schema, transaksi minimum | Beranda, garasi, demo domain |
| 6–10 | GPS reducer/service, checkpoint | API trips, idempotency, RLS | UI tracking states, fisik awal |
| 11–15 | Outbox/reconcile, history | Service/cycle, conflict, rate limit | Offline→online, review/error, integration test |
| 16–18 | Field tests dan perbaikan | Negative API tests, quota | Accessibility, demo, bukti benchmark |
| 19–20 | Freeze demo build | Review secret, scope dan keterbatasan | Gladi, presentasi, register NOT_RUN |

Demo empat menit mempertahankan PRD §16.2: motor 998 km dan mobil pembanding; simulasi 2 km/180 s luring; reconnect + retry dan satu reminder resmi; tambah 3 km; servis pada 1.003 km → target 1.103 km; mobil tetap; kondisi kalender terpisah dan bukti fisik. Jika API belum lulus gate, tunjukkan simulasi eksplisit, bukan membuka cloud tidak aman. Backup, deletion, regression dan semua target yang belum terbukti tetap menghalangi klaim MVP privat.

## 11. Workflow harian dan aturan integrasi

### 11.1 Ticket contract

Satu ticket harus memiliki tujuan kecil, referensi section dan test ID, dependensi, expected behavior, file/modul yang terdampak, perubahan keamanan/data, bukti akhir dan rollback/forward-fix. Hindari PR raksasa yang mengganti desain, tracking, schema dan backend sekaligus. Nomor WP di roadmap bukan test ID baru; tautkan ke register TESTING tanpa menduplikasi oracle.

```markdown
### R2.3 — Atomic finalization
Owner: Android core
Depends on: R1.2, R2.1, R2.2
Source: TRACKING_ENGINE §9; ARCHITECTURE §6; TESTING §5
Tests: pilih TE/U/N IDs yang benar dari register sebelum coding
Expected: trip + outbox commit atomik; stop ulang tidak menambah event
Evidence: command, exit code, commit, test report, recovery trace sanitasi
Status: TODO
Blocker: none recorded
```

Contoh di atas adalah template ticket, bukan bukti implementasi. Jangan mengisi test ID dengan tebakan; baca register aktual.

### 11.2 Git, CI dan review

1. Mulai dari baseline yang lulus dan branch kerja pendek. Catat commit upstream serta atribusi; jangan membawa secret/signing/endpoint upstream.
2. Tulis/identifikasi regression test sebelum perubahan; implementasi minimal, lint/test/build sesuai modul dan variant.
3. Gunakan CI GitHub Actions dalam kuota gratis: unit/lint, contract/SQL tests bila env tersedia, secret/dependency scan. Jalankan emulator, benchmark fisik dan scan berat lokal jika kuota terbatas. CI yang skip tidak menjadi PASS.
4. Review diff terhadap PRD/ADR, manifest, permission, egress, dependency dan schema; perubahan berisiko memerlukan review manusia. Jangan menjalankan upstream workflow tanpa audit.
5. Merge setelah gate ticket, simpan hasil aktual. Perubahan schema wajib migration + forward-fix/rollback strategy dan urutan deploy kompatibel. Jangan reset database berisi data pengguna.
6. Pada kegagalan, catat reproduksi, fix dan test terkait. Rerun tidak menghapus bukti FAIL awal. Perubahan yang memengaruhi release evidence menandai hasil lama superseded.

Gunakan branch protection bila tersedia pada paket repo yang dipilih; bila fitur berbayar atau tidak tersedia, gunakan review/checklist lokal dan workflow disiplin tanpa menjanjikan enforcement platform. Jangan memperluas akses AI untuk mengatasi keterbatasan paket gratis.

## 12. Gate dashboard dan traceability

| Gate | Arsitektur | Security | Referensi/test focus | Status awal |
|---|---|---|---|---|
| GATE-0 | G1 | SG0 | G-R01–08; REF01–08/15/17–18/21 | NOT_RUN |
| GATE-1 | G2 | SG1 | UNIT/S2/FX01–09, local core | NOT_RUN |
| GATE-2 | G5 awal | Local hardening berlanjut | TE suite, UX06–10/15/20, N01–04/06/07/09 awal | NOT_RUN |
| GATE-3 | G3/G4 | SG2–SG4 | U01–03/17–23/40–43/46–47/51/54, ST auth/DB/API | NOT_RUN |
| GATE-4 | Recovery/UX integration | SG5 | UX01–18/20, DR, N10/N11/N14 | NOT_RUN |
| GATE-5 | G6/G7 | SG6 | Semua U01–54, N01–14, TE/ST/UX/REF applicable | NOT_RUN |

Pemetaan ini mengikuti TESTING §13; tidak mengganti register. Total 189 entri: 54 U, 14 N, 35 TE, 42 ST, 20 UX, 24 REF; entri dapat beririsan dalam satu test run. P1/P2 yang tidak dirilis hanya boleh NOT_APPLICABLE bila sesuai register dan scope yang disetujui. N04 target tambahan dilaporkan terpisah. Jangan menyatakan 90% test pass cukup untuk MVP P0.

Gunakan `evidence/<release-or-commit>/manifest.json`, `acceptance.csv`, `metrics.csv`, `defects.csv` dan folder bukti sesuai TESTING §12. Simpan commit SHA, APK hash, variant, migration version, filter version, environment, timestamps dan device. Evidence sintetis/STATIC_CHECK/DOCUMENT_REVIEW berbeda dari DEVICE_TEST. Jangan mencantumkan data pengguna asli atau secret. Status resmi mengikuti NOT_RUN/PASS/FAIL/BLOCKED/NOT_APPLICABLE/FLAKY dari TESTING. Status pekerjaan terpisah: TODO, IN_PROGRESS, REVIEW, BLOCKED, DONE. DONE tidak berarti semua release tests PASS.

## 13. Risk register dan prosedur unblock

| Risiko | Trigger | Mitigasi/keputusan | Owner |
|---|---|---|---|
| Vectura tidak build/kompatibel | Hard gate gagal; rework lebih besar daripada reuse | Timebox dua hari, fallback starter resmi setelah audit | Core/PO |
| Versi SDK/library konflik | Build matrix gagal atau minSdk berubah | Pilih versi stabil kompatibel; ADR jika scope perangkat berubah | Core |
| Pool/RLS tidak aman | A/B/no-context leak atau role bypass | Block cloud, revisi adapter/role dan tes aktual; prototype lokal saja | Backend |
| MFA/recovery tidak bisa Rp0 | SMTP/operator/provider belum terbukti | Private provisioning, verifikasi recovery; jangan mengaktifkan billing tanpa izin | Backend/PO |
| GPS drift/under-count | N06/N07/N09 gagal | Simpan evidence, tune profile, filter version baru dan regression | Tracking |
| OEM membunuh foreground service | Sesi terputus di layar terkunci | Checkpoint/review, dokumentasikan batas device; jangan menjanjikan always-on | Tracking |
| Event ganda/konflik | N08 atau membership test gagal | Block release, perbaiki transaction/reconcile, ulangi concurrency test | Core/backend |
| Backup/keystore gagal | Restore clean device, key invalidation atau wrong-password gagal | Block P0, perbaiki recovery, jangan plaintext fallback | Security |
| Kuota/cloud outage | 429, pause atau provider terms berubah | Offline degrade, backoff, circuit breaker dan export; cek kuota sebelum hosted test | Backend |
| UI terasa generic/jank | Review referensi, accessibility atau frame target gagal | Review token/state dan profiling; jangan menambah animasi atau dependency tanpa alasan | UI |
| Lisensi/provenance tidak lengkap | SHA/license/asset tidak terverifikasi | Block reuse, replace dengan implementasi independen yang sah | PO/core |
| AI membuat security shortcut | Test dihapus, secret bocor, auth bypass | Hentikan merge, review diff, revoke credential bila perlu, regression | Semua |
| Jadwal tidak cukup | Critical path tertunda atau field tests belum lengkap | Tunda P1/P2, demo berlabel prototype, re-estimasi; jangan memotong P0 silently | PO |

Untuk setiap blocker: catat ID/owner, dampak gate, bukti, pilihan mitigasi dan keputusan berikutnya. Lanjutkan pekerjaan yang tidak bergantung pada blocker; jangan mengulang riset tanpa timebox atau memasukkan teknologi alternatif sembarangan. Jika perubahan menyentuh keputusan D01–D12 PRD, rujuk ADR dan revisi dokumen pemilik domain. Tidak ada kewajiban menambah layanan berbayar.

## 14. Release policy dan handoff operasi

Tiga status output:

- **PROTOTYPE:** subset fitur, fixture/simulasi, daftar gate belum lulus, tidak dipasarkan sebagai MVP aman atau akurat.
- **MVP_PRIVATE:** seluruh P0 dan gate wajib lulus dengan signed APK, bukti aktual, recovery dan biaya terkendali; pemilik menyetujui release.
- **NO-GO:** kegagalan integritas, kebocoran, masalah auth, critical/high yang memblokir menurut SECURITY, kehilangan data, atau bukti wajib belum tersedia untuk klaim rilis. Jangan membagikan release sebagai siap pakai.

Sebelum release, OPERATIONS.md harus memuat provisioning aktual, configuration/secret ownership, quota, backup/restore drill, incident response, key custody, update/rollback dan deletion. AGENTS.md harus memuat batas tindakan AI, source authority, workflow test dan human approval. Kedua dokumen belum dibuat oleh roadmap ini. Catat versi Android yang benar-benar diuji dan aturan distribusi privat yang berlaku; jangan menjanjikan kompatibilitas atau biaya selamanya.

Setelah MVP, prioritas maintenance adalah bug/security dan portability sebelum fitur baru. Review dependency/kuota/provider policy sebelum upgrade; lakukan backup dan migration test. P1 dapat dipromosikan setelah P0 stabil; P2 butuh scope baru. Tidak ada automatic production deployment hanya karena CI hijau.

## 15. Definition of Ready, Definition of Done, dan keputusan terbuka

**Ready:** sumber PRD/technical spec jelas, dependency siap, expected test diketahui, fixture/permission tersedia, risiko dan scope tidak ambigu. Jika belum ready, buat spike terukur, bukan menebak implementasi.

**Done:** output tersedia, test relevan lulus pada lingkungan yang dicatat, no regression pada scope terdampak, migration/provenance/ADR lengkap, failure states dapat dipahami, dan bukti review tersedia. Untuk release, semua applicable P0 wajib PASS serta blocker keamanan ditutup sesuai SECURITY. Build sukses saja bukan Done. Tidak boleh menyulap status NOT_RUN menjadi PASS.

| Keputusan terbuka | Ditutup pada | Evidence |
|---|---|---|
| D03/D06 base, minSdk, private distribution | R0 (distribusi recheck R5) | SHA, build matrix, actual device, aturan distribusi |
| D09 auth recovery, retensi, quota, backup | R0 spike; R3/R4/R5 final | Runtime proof, recovery/restore, operations config |
| D10 kapasitas dan jadwal | R0 dan re-estimasi R2 | Availability tim, hasil spike, actual throughput |
| D11 manual kendaraan dan field reference | R0 persiapan, R2/R5 validasi | Identitas model/manual, rute/panel, kondisi uji |
| D12 artefak V2 | R0 inventaris; R3 kontrak aktual | Artefak asli jika tersedia, diff V3, test | 
| GPS tuning dan UI references | R2/R4/R5 | Fixture/regression, device benchmark, UX evidence |

### 15.1 Langkah pertama setelah blueprint lengkap

Mulai R0.1; baca PRD, ARCHITECTURE, SECURITY, REFERENCES dan TESTING sebelum clone/build. Tentukan kapasitas nyata, audit kandidat dan spike berisiko; laporkan hasil sebelum memutuskan base. Jangan memulai semua modul sekaligus. Setelah gate R0, pilih ticket R1.1 dan tulis fixture domain. Dokumentasikan setiap keputusan; selesaikan satu vertical slice sebelum memperluas scope.

### 15.2 Batas bukti dokumen

Roadmap disusun dari tujuh Markdown V3 yang tersedia dan rencana akademik V2 sebagaimana dirujuk PRD. Estimasi 49–72 PD + cadangan 10–15 PD, urutan WP, dan pembagian kapasitas adalah usulan baru; belum dikonfirmasi oleh tim dan belum diukur. Tidak ada repo upstream yang di-clone, APK yang dibangun, server yang diprovisikan, atau pengujian aplikasi yang dijalankan oleh dokumen ini. Gate tetap NOT_RUN. Dokumen berikutnya: `AGENTS.md`, kemudian `OPERATIONS.md`.
