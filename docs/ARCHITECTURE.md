# LAJU — Software Architecture & Technical Specification

**Version:** 3.0 · 14 Desember 2026  
**Status:** Proposed implementation baseline; belum diuji pada codebase atau infrastruktur aktual  
**Companion:** `PRD.md` V3.0 (normatif untuk kebutuhan produk)  
**Scope:** Android native · offline-first · private MVP · target biaya Rp0  
**Audience:** Android engineer, backend engineer, QA, security reviewer, AI coding agent

> Every kilometer matters. Arsitektur harus mempertahankan data pengguna dan tetap berguna ketika GPS, jaringan, proses Android atau cloud mengalami gangguan.

## 0. Kontrak dokumen

Dokumen ini menetapkan keputusan arsitektur, batas modul, protokol data, transaksi, dan strategi integrasi. Ia menggantikan pilihan backend Rust pada PRD V2 sesuai keputusan V3. `PRD.md` tetap menjadi sumber kebenaran atas F01–F15, B01–B10, U01–U54 dan batas MVP. Algoritma lokasi mendetail masuk `TRACKING_ENGINE.md`, visual masuk `DESIGN.md`, prosedur kriptografi dan hardening masuk `SECURITY.md`. Jangan menyatakan fitur selesai hanya karena spesifikasi ini tersedia.

**MUST** = wajib; **SHOULD** = default dengan justifikasi jika menyimpang; **MAY** = opsional; **TBD** = wajib memperoleh bukti sebelum release gate terkait. Contoh SQL, Kotlin dan JSON adalah rancangan kontrak, bukan kode produksi yang sudah dites. Versi dependency ditentukan oleh hasil build; tidak ada instruksi memakai alpha atau melakukan upgrade massal.

## 1. Architecture decision records (ADR)

| ADR | Keputusan | Konsekuensi / alternatif yang ditolak |
|---|---|---|
| A01 | Android Kotlin + Jetpack Compose | Akses langsung ke Android location, service dan lifecycle. Tidak menambah Flutter/RN/JS bridge untuk tracking. |
| A02 | Modular monolith, UDF, repository boundary | Satu aplikasi dan satu pipeline data; hindari microservices dan modul berlebihan. |
| A03 | Room adalah source of truth untuk UI | Data UI selalu dibaca lokal; cloud hanya mengesahkan data bersama. |
| A04 | PostgreSQL adalah canonical cloud authority | Tidak menganggap input GPS sebagai bukti perjalanan fisik; hanya menerima ringkasan yang memenuhi aturan. |
| A05 | Supabase Edge Functions TypeScript (Edge/Deno) | Tidak ada server Rust/Axum, Rails atau Node.js terpisah untuk MVP. Node hanya tooling bila perlu. |
| A06 | Direct PostgreSQL melalui role terbatas, Data API bisnis dinonaktifkan | Tidak memakai service_role untuk CRUD bisnis. Validasi SQL pool menjadi release gate. |
| A07 | Satu native foreground location service | WorkManager hanya sinkronisasi/pemeriksaan, tidak menjalankan GPS terus-menerus. |
| A08 | Manual start/stop; satu logical writer source per vehicle | Perangkat lain read-only untuk tracking hingga transfer sumber online disahkan. |
| A09 | Transactional outbox + stable UUID + idempotency + atomic receipts | Pengiriman at-least-once, efek bisnis at-most-once; retry tidak menambah odometer. |
| A10 | Perjalanan final layak diproyeksikan offline | Pengingat sementara lokal; draf servis/koreksi tidak menutup siklus resmi sampai commit online. |
| A11 | Jarak integer meter, durasi integer detik, UTC untuk histori; kalender lokal tetap untuk jadwal | Hindari floating point pada ledger dan konversi zona waktu yang menggeser tanggal. |
| A12 | Cloud hanya menerima summary; tidak menyimpan rute mentah | Peta/GPX/OBD2 bukan syarat MVP. Jangan mengaktifkan uploader SDK pihak ketiga. |
| A13 | Private APK, closed registration, R8 + signed release | Tidak menjanjikan APK anti-reverse-engineering absolut. Semua otorisasi di server. |
| A14 | Vectura Garage kandidat codebase; fallback starter resmi Android | Audit dulu, jangan otomatis clone lalu menggabungkan proyek lain. |
| A15 | Satu HTTP stack Ktor/OkHttp | Retrofit bawaan kandidat boleh bertahan selama audit; migrasi terukur sebelum menetapkan stack final, jangan memelihara dua jalur. |
| A16 | Free-tier serverless + export/restore mandiri | Cloud boleh pause atau tidak tersedia; local core tetap berjalan. Tidak ada paid dependency wajib. |
| A17 | Custom LAJU design system di atas Compose | Material 3 sebagai primitive bila sesuai, Compose Unstyled hanya bila dibutuhkan. TweakCN adalah referensi token, bukan runtime. |
| A18 | Restore adalah merge tervalidasi, bukan overwrite cloud | Event ID dan hash dipertahankan. Data belum terverifikasi tidak dinyatakan tersinkron. |

Perubahan ADR membutuhkan catatan alasan, dampak ke PRD, migration plan, rollback, pengujian dan review manusia. Simpan `docs/adr/NNNN-title.md` ketika keputusan berubah. Jangan diam-diam mengubah scope atau menambahkan server kedua.

## 2. System context dan deployment topology

```mermaid
flowchart LR
  P[Pengguna] --> A[LAJU Android APK]
  G[Android Location Provider] --> A
  A --> R[(Room / SQLite)]
  A --> K[Android Keystore]
  A --> N[Notifikasi lokal]
  A --> B[Backup melalui Storage Access Framework]
  A -->|Login refresh MFA| S[Supabase Auth]
  A -->|HTTPS JSON Bearer JWT| E[Edge Functions]
  S -->|JWKS / verifikasi identitas| E
  E -->|TLS role DB terbatas| D[(PostgreSQL private schema)]
  E --> Q[Quota / minimal audit]
  D --> E
  E --> A
```

| Boundary | Boleh | Tidak boleh |
|---|---|---|
| Android ↔ OS | Lokasi, notification, Keystore, file picker | Mengabaikan permission, rekam otomatis tanpa pengguna |
| Android ↔ Auth | Login/refresh/recovery; publishable key jika SDK perlu | Secret administrator atau kredensial DB |
| Android ↔ Edge | Bearer access token, ringkasan dan event | Koordinat mentah, owner_id sebagai otoritas, SQL bebas |
| Edge ↔ PostgreSQL | Role runtime terbatas, SQL parameterized, transaction scoped owner | Role owner/superuser/BYPASSRLS, dynamic SQL dari input |
| CI/CD ↔ production | Deployment eksplisit dengan kredensial terbatas | Akses production pada pull request/agent tidak dipercaya |
| Backup ↔ perangkat | File terpilih pengguna, format versi dan proteksi portabel | Token sesi, kunci DB server, silent overwrite |

Tidak diperlukan domain kustom, VM, Redis, Kafka, Kubernetes, real-time socket, push notification ataupun hosted LLM. Gunakan HTTPS/subdomain provider. Auth tetap satu-satunya layanan identitas eksternal. Cloud tidak terlibat pada loop GPS maupun render UI.

### 2.1 Environment

- **local:** emulator/ponsel + Supabase CLI lokal atau PostgreSQL lokal dan auth test adapter; fixture sintetis; tidak memakai secret produksi.
- **test:** instance terisolasi jika kuota memungkinkan; bila tidak, gunakan stack lokal untuk CI dan akun uji yang secara eksplisit dipisah pada proyek privat. Jangan melakukan destructive test di production.
- **production:** satu proyek Supabase Free, private invite-only user list; endpoint HTTPS; signed APK.
- Pisahkan build variant `debug` dan `release`; synthetic location source hanya di debug/test. Pastikan `release` tidak memuat fixture, debug menu, verbose HTTP body logging, atau endpoint uji.
- URL publik, publishable key, build number boleh menjadi build configuration; secret DB dan auth admin tidak boleh masuk APK, Gradle property yang di-commit, crash log atau AI prompt.

## 3. Dependency baseline dan version gate

| Layer | Pilihan | Penggunaan |
|---|---|---|
| Build | Gradle Kotlin DSL + Wrapper + version catalog | Reproducible build, JDK sesuai AGP yang dipilih |
| Language | Kotlin stable | JVM/Android native; AGP built-in Kotlin hanya bila kompatibel |
| UI | Compose BOM, Foundation, Material 3 | Custom token dan primitive; tidak menyalin desain default |
| Navigation | Navigation 3 | Typed destination, satu back stack; gate kompatibilitas |
| State | ViewModel, StateFlow, lifecycle-compose | Lifecycle-aware UI, single event owner |
| DI | Hilt + KSP | Constructor injection; service/worker injection melalui mekanisme resmi |
| Database | Room + SQLite | Schema export, migration, transaction; pilih Room stable yang terbukti kompatibel |
| Preferences | DataStore | Theme, locale, preference non-secret |
| Location | Fused Location Provider | Request awal 1 Hz; Android LocationManager adapter opsional non-GMS |
| Background | Android foreground service + WorkManager | Service untuk rekam; Worker untuk sync/time evaluation |
| Network | Ktor Client + OkHttp engine + kotlinx.serialization | Shared config auth, timeout, JSON, redacted logging |
| Auth | Supabase Kotlin client (auth-only) | Storage sesi yang telah diaudit; jangan aktifkan client Data API untuk bisnis |
| Backend | Supabase Edge runtime + TypeScript | Router tipis; validasi ketat; PostgreSQL transaction service |
| DB driver | PostgreSQL driver yang didukung Edge runtime | TLS certificate validation; transaction pooling compatibility gate |
| Chart | Vico jika F15 dipilih | Ringkasan agregat; bukan sumber hitungan ledger |
| Icons/font | Phosphor SVG terpilih, Inter/Manrope bundled | Tidak perlu remote font atau icon CDN |
| Motion | Compose Animation | Easing terkendali, reduced motion |
| Testing | JUnit, coroutine test, Room migration tests, Compose UI Test, Macrobenchmark, Perfetto | Test deterministik dan perangkat nyata |
| CI | GitHub Actions, Gitleaks, OSV-Scanner | Free quota; test berat lokal bila kuota habis |

MinSdk 26 kandidat dari PRD, bukan jaminan library terbaru mendukungnya. Pilih targetSdk/compileSdk stabil sesuai kebijakan distribusi dan kompatibilitas. Lock `libs.versions.toml`, Gradle Wrapper checksum, dependency verification metadata, Deno lockfile jika didukung toolchain, dan versi CLI dalam CI. Jangan mencampur Room major versions atau compiler Kotlin/KSP yang tidak kompatibel. Simpan hasil resolved dependency graph. Verify license transitive, known vulnerability, release notes. Repo lockfile tidak berarti kode aman; review update.

**Compatibility gate:** clean checkout → build debug → unit/lint → signed test release → instrumented test pada API minimum dan versi target → validate Edge local deployment dan DB connection transaction. Jika satu komponen gagal, pin versi stabil yang cocok atau gunakan alternatif yang disetujui, bukan menonaktifkan validasi. Tidak ada angka versi presisi yang dinyatakan sudah diverifikasi dalam dokumen ini.

## 4. Repo adoption strategy

| Kandidat / sumber | Cara digunakan | Gate |
|---|---|---|
| [Vectura Garage](https://github.com/fearmikey/Vectura-Garage) | Kandidat fondasi kendaraan, Room, maintenance, UI shell | Periksa repo aktual, commit, LICENSE, build, permission, dependency, schema, test, data flow dan tracking. Lisensi/fitur sebelumnya hanya hasil telaah awal. |
| [Android Architecture Templates](https://github.com/android/architecture-templates) | Fallback bila Vectura gagal audit | Pin template commit dan pastikan build bersih |
| [Now in Android](https://github.com/android/nowinandroid) | Pattern offline-first, testing, modularisasi | Ambil konsep/komponen sesuai lisensi; bukan seluruh news app |
| [OpenTracks](https://codeberg.org/OpenTracksApp/OpenTracks) | Referensi perhitungan dan tracking | Audit file dan lisensi yang akan direuse; uji terhadap fixture LAJU |
| [Traccar Client SDK](https://github.com/traccar/traccar-client-sdk) | Referensi background GPS | SDK tidak otomatis digunakan; tolak jika mengirim raw location, membuat service kedua atau sulit dipisahkan |
| [GPSLogger](https://github.com/mendhak/gpslogger), [Colota](https://github.com/dietrichmax/colota) | Referensi perilaku, battery, retry | Tidak menyalin kode copyleft ke distribusi privat tanpa review kewajiban lisensi |
| [LubeLogger](https://github.com/hargata/lubelog) | Referensi domain maintenance | Tidak membawa runtime/backend aplikasi tersebut |
| [Wanderer](https://github.com/open-wanderer/wanderer) | Referensi UX histori | Tidak menggabungkan Flutter/AGPL codebase |

### 4.1 Audit sebelum memilih base

1. Clone pada sandbox tanpa secret; catat commit SHA, sumber remote, LICENSE dan NOTICE; review dependency/submodule/build script sebelum menjalankan.
2. Jalankan build dan test yang tersedia tanpa memodifikasi repository. Simpan log, device/version, permission manifest, dependency graph.
3. Petakan setiap fitur terhadap F01–F15. Uji GPS saat layar terkunci, crash, DB migration, satu sumber lokasi, offline, service lifecycle, dan kemungkinan koordinat keluar dari perangkat.
4. Review export components, logging, auth, network, backup, encryption, signing, analytics, dangerous permissions, serta data/telemetry default.
5. Estimasi reuse bersih dibanding rework; adopsi hanya jika build reproducible, lisensi kompatibel, jalur data dapat dibatasi, dan fitur inti lebih murah diadaptasi daripada dibuat ulang.
6. Jika gagal, gunakan template resmi dan implementasi domain sendiri. Jangan menghabiskan seluruh sprint memperbaiki proyek asing.

Catat provenance per file/library: URL, commit, lisensi, bagian yang disalin atau hanya dipelajari, modifikasi, review. Pertahankan notice atribusi. `REFERENCES.md` menyimpan register rinci. Tidak ada klaim repository telah diaudit/di-clone/di-build dalam pekerjaan dokumen ini.

## 5. Repository layout dan boundaries

```text
LAJU/
  android/
    app/                         # composition root, nav host, lifecycle
    core/
      model/                     # pure Kotlin IDs, enums, value types
      domain/                    # use case dan aturan bisnis deterministik
      database/                  # Room entities, DAO, migration
      data/                      # repositories, projections, outbox
      network/                   # HTTP, DTO, auth adapter
      location/                  # native provider, foreground service adapter
      security/                  # session protection, key interface, backup adapter
      designsystem/              # tokens, primitives, typography, motion
    feature/
      auth/ dashboard/ garage/ tracking/ maintenance/ history/ settings/
    benchmark/                   # macrobenchmark dan baseline profiles
    gradle/libs.versions.toml
  supabase/
    config.toml
    functions/
      api-v1/                    # route dispatch, business API
      _shared/                   # identity, validation, database, errors, quota
    migrations/                 # ordered SQL migrations
    tests/                      # pgTAP atau SQL integration tests
  contracts/
    openapi.yaml
    schemas/
    fixtures/                    # shared input/expected-output, no personal data
  docs/
    adr/ PRD.md ARCHITECTURE.md DESIGN.md TRACKING_ENGINE.md SECURITY.md
    REFERENCES.md TESTING.md ROADMAP.md OPERATIONS.md
  .github/workflows/
  AGENTS.md README.md LICENSE NOTICE THIRD_PARTY_NOTICES.md
```

Folder di atas adalah batas konseptual; mulai dengan beberapa Gradle modules (`app`, `core:model`, `core:domain`, `core:data`, `core:location`, `core:designsystem`) dan feature packages. Pecah Gradle modules hanya bila build time, ownership atau isolation membenarkan. Jangan membuat modul kosong sekadar memenuhi diagram. Struktur aktual codebase terpilih boleh berbeda jika dependency direction sama.

```mermaid
flowchart TD
 App --> Feature
 Feature --> DS[Design system]
 Feature --> Domain
 Feature --> Repo[Repository interfaces]
 Repo --> Domain
 Data[Data implementations] --> Repo
 Data --> DB[Room]
 Data --> Net[Network adapter]
 Loc[Location service/adapter] --> Domain
 Loc --> Repo
 Sec[Security adapters] --> Data
 Domain --> Model[Pure model]
```

- Domain dan model tidak mengimpor Android Context, Compose, Room, Ktor atau Supabase. Domain menerima `Clock`, `MonotonicClock`, `DistanceCalculator` dan repository interface melalui DI.
- Feature tidak mengakses DAO, JWT atau HTTP client langsung. ViewModel menggabungkan Flow dari repository menjadi immutable UiState; action masuk melalui typed intent.
- App composition root memegang routing, DI, auth gate, notification deep link, locale/theme; tidak memegang aturan odometer.
- Database entity, domain model dan DTO dipisahkan; mapping eksplisit, field transport tidak dipakai sebagai domain authority.
- Tidak ada circular dependency. Gunakan dispatcher injection, structured concurrency; hindari `GlobalScope`, thread blocking di main, dan per-event allocation berlebihan.

### 5.1 Interface domain inti (konseptual)

```kotlin
interface TripRepository {
    fun observeActive(): Flow<ActiveTrip?>
    suspend fun start(vehicleId: VehicleId): StartResult
    suspend fun finish(sessionId: TripId): FinishResult
    suspend fun review(sessionId: TripId, acceptPartial: Boolean): ReviewResult
}
interface VehicleRepository {
    fun observeVehicle(id: VehicleId): Flow<VehicleProjection?>
    suspend fun saveDraft(input: VehicleDraft): DraftId
    suspend fun requestSync(vehicleId: VehicleId)
}
interface SyncCoordinator {
    suspend fun drain(owner: AccountId, vehicle: VehicleId): SyncResult
    suspend fun reconcile(owner: AccountId, vehicle: VehicleId)
}
```

`LocationRecorder` service memegang lifecycle sesi, bukan Compose. API untuk start harus transactional compare-and-set terhadap active session. UI event duplicate tidak boleh membuat sesi lain. Semua hasil error merupakan sealed outcome dengan recoverability dan message key, bukan raw exception. Detail filter dan sampling berada di dokumen tracking.

## 6. Local data architecture

### 6.1 Room schema

Gunakan database terisolasi per akun (nama/path berasal dari hash opaque ID tervalidasi) dan satu account manager mengendalikan handle DB. Saat akun berganti, hentikan worker akun sebelumnya, tutup handle, clear in-memory state, lalu buka database akun baru. Background worker membawa account ID, memverifikasi akun/session sebelum upload dan sebelum persist response. Jangan sekadar menambahkan filter UI ke DB yang menyimpan semua akun tanpa boundary. Backup OS mengecualikan database dan token sensitif; backup portabel dilakukan dengan mekanisme eksplisit. Enkripsi database penuh dievaluasi di SECURITY.md sesuai threat model, bukan klaim default Room terenkripsi.

| Tabel lokal | Kunci / field inti | Aturan |
|---|---|---|
| vehicle_snapshot | vehicle_id, owner, version, anchor_m, estimate_m, active_source, active_cycle, anchor_seq, server_time | Snapshot resmi monotonic per vehicle |
| source_snapshot | source_id, vehicle, active, revoked_at | Sumber lokal yang terakhir disahkan |
| cycle_snapshot | cycle_id, vehicle, ordinal, mode, interval_m/months, due_m/date, zone, status | Jadwal cloud terakhir |
| trip_session | trip_id, vehicle, source, cycle, state, checkpoint, distance accumulator, monotonic duration, quality | Satu sesi aktif global; no raw route history |
| trip_local | trip_id, canonical payload, digest, quality, sync_state, server_event_seq? | Immutable setelah dikirim; review sebelum final |
| outbox | event_id, vehicle, ordinal, command, canonical body, hash, key, state, attempts, retry_at, lease_id/expiry | Durable, unique event; satu claim atomik |
| event_receipt | event_id, request hash, result, applied_seq, server_version | Bukti coverage snapshot |
| reminder_local | vehicle, cycle, business_state, provisional, read_at, delivery_state | Unique per cycle; status delivery terpisah |
| service_draft | draft_id, vehicle, base_version, cycle, panel_m, date, reason, payload, state | Draf tidak mengubah snapshot |
| adjustment_draft | draft_id, vehicle, base_version, panel_m, observed_at, reason | Sama; revalidation online |
| history_cache | entity ID/type, vehicle, server seq, immutable fields | Merge by identity; pagination |
| sync_meta | vehicle, last_success, high_watermark, next_retry, last_error | Status UI dan recovery |

DataStore: theme, locale, reduced motion preference (jangan override OS), pilihan kendaraan yang tervalidasi. Token dan backup keys tidak masuk DataStore biasa. Hindari dua sumber utama state.

### 6.2 Local transaction and session recovery

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> WAITING_FIX
 WAITING_FIX --> RECORDING: fix valid
 WAITING_FIX --> CANCELLED
 WAITING_FIX --> INTERRUPTED: process death
 RECORDING --> FINALIZING: stop
 RECORDING --> INTERRUPTED: failure
 FINALIZING --> COMPLETED: valid & durable
 FINALIZING --> REVIEW_REQUIRED: partial
 FINALIZING --> DISCARDED: no valid segment
 INTERRUPTED --> REVIEW_REQUIRED
 INTERRUPTED --> DISCARDED
 REVIEW_REQUIRED --> COMPLETED: accept valid portion
 REVIEW_REQUIRED --> DISCARDED
```

Checkpoint target awal tiap 5 detik, saat stop dan transition penting, dilakukan di luar main thread. Simpan jarak berpresisi tinggi internal yang dapat diserialisasi tanpa kehilangan invariant, total durasi monoton, statistik yang dibutuhkan, kualitas dan filter version. Patokan koordinat terakhir hanya di memori; jangan menyambung lintasan setelah reboot/process death. Jika crash saat FINALIZING, recovery membaca apakah trip_local/outbox sudah ada. Jika belum, gunakan checkpoint untuk review; jika ada, mark completed. Finalization transaction: unique trip → ringkasan immutable → outbox → status sesi completed → proyeksi dapat diamati. Crash di antara operasi rollback semuanya.

### 6.3 Proyeksi lokal

`estimate_device_m = snapshot.estimate_m + sum(pending eligible trip distance_m not covered by snapshot)`.

- Eligible = final, GOOD atau PARTIAL yang dikonfirmasi, tidak invalid/rejected/conflict, sumber/siklus/anchor sesuai, dan belum covered. Session aktif selalu terpisah.
- Server receipt dengan `applied_seq <= snapshot.event_seq` berarti event sudah tercakup. Jika receipt menunjukkan sequence lebih baru dari snapshot, ambil snapshot baru; jangan menghitung efek dua kali atau menghilangkannya sementara tanpa status.
- Untuk pending yang statusnya belum jelas karena respons hilang, **jangan** memakai snapshot tanpa hasil membership check atas event tersebut. Endpoint reconcile mengembalikan snapshot dan status semua pending ID yang diminta pada satu consistent read. Jika daftar lebih besar dari limit batch, pecah per kendaraan; final snapshot diterapkan hanya setelah coverage lengkap untuk seluruh pending set pada cutoff lokal; perubahan set memicu rekonsiliasi ulang.
- `CONFLICT`/`REJECTED` dikeluarkan dari proyeksi otomatis; UI menampilkan selisih dan alasan. Jika data resmi lebih baru menutup siklus atau revoke sumber, pending lama ditahan untuk review, bukan dialihkan ke siklus baru.
- Cache snapshot, receipt dan status outbox diperbarui atomik. Flow UI membaca satu consistent projection dari Room; jangan memperbarui angka melalui callback jaringan terpisah.

## 7. Cloud relational model

Gunakan schema `laju_private` tidak diekspos Data API; `auth.users` adalah identitas eksternal. Semua entitas bisnis mengandung `owner_id`; primary/unique dan foreign key memastikan owner dan vehicle konsisten. Diagram menunjukkan relasi konseptual, bukan migration yang siap dieksekusi.

```mermaid
erDiagram
 ACCOUNT ||--o{ VEHICLE : owns
 VEHICLE ||--o{ SOURCE : has
 VEHICLE ||--o{ CYCLE : has
 VEHICLE ||--o{ EVENT : ledger
 VEHICLE ||--o{ ANCHOR : reconciles
 EVENT ||--o| TRIP : details
 EVENT ||--o| SERVICE : details
 EVENT ||--o| ADJUSTMENT : details
 SOURCE ||--o{ TRIP : records
 CYCLE ||--o{ TRIP : associates
 CYCLE ||--o| REMINDER : triggers
 CYCLE ||--o| SERVICE : closes
 ACCOUNT ||--o{ REQUEST_RECEIPT : retries
```

### 7.1 Table contract

| Table | PK dan field utama | Constraints / index |
|---|---|---|
| accounts | owner_id UUID (auth subject), status, created_at | ACTIVE/DELETING; canonical status cloud; deletion orchestration |
| vehicles | owner_id, vehicle_id; type, alias, anchor_id, estimate_m bigint, version bigint, event_seq bigint, archived_at | PK(owner,vehicle); nonnegative; version dan seq monotonic |
| sources | owner, vehicle, source_id, created_at, revoked_at | FK vehicle; partial unique(owner,vehicle) where revoked_at null |
| cycles | owner, vehicle, cycle_id UUID, ordinal, mode, service_panel_m, service_date, interval_m, interval_months, due_m, due_date, zone, reference, status | Unique ordinal per vehicle; partial unique ACTIVE; check mode fields; NULL allowed for missing dimension only |
| events | owner, event_id UUID, vehicle, event_seq, kind, payload_hash, recorded_at | PK(owner,event_id); unique(owner,vehicle,event_seq); immutable accepted event ledger |
| anchors | owner, vehicle, anchor_id UUID, panel_m, covers_event_seq, effective_at, kind, event_id | Monotonic sequence; FK same vehicle; records manual adjustment/registration/service |
| trips | owner, vehicle, event_id/trip_id, source_id, cycle_id nullable, started_at, ended_at, duration_s, distance_m, peak_kmh nullable, accepted_points, gap_s, quality, filter_version | FK event, source, cycle with owner/vehicle; index vehicle/start; validated interval |
| reminders | owner, vehicle, cycle_id, reason mask, created_at, read_at, closed_at, trigger_m/date | PK(owner,vehicle,cycle); one per cycle; closed immutable except audited admin process |
| services | owner, vehicle, event_id/service_id, closed_cycle_id, new_cycle_id, service_date, panel_m, before_m, reason, work_type, notes | Unique closed cycle; new cycle references same vehicle; history immutable |
| adjustments | owner, vehicle, event_id, before_m, after_m, observed_at, reason, anchor_id | Immutable; no cycle reset |
| request_receipts | owner, idempotency_key, method, route, request_hash, event_id nullable, response/status, created_at | PK(owner,key); index created_at for controlled retention |
| quota_buckets | owner_id, endpoint_class (`read`/`write`/`trip`/`reconcile`/`source_transfer`/`account_deletion`/`reauth`), window_start, hit_count | Atomic increment, per-class windows, expiry cleanup; no business mutation access from client |
| reauth_challenges | owner_id, challenge_id, session_id, action, proof_hash, created_at, expires_at, consumed_at | Single-use 5-min proof per ADR-0001 & SECURITY §3.4; immutable-consume trigger |
| account_deletions | owner_id, deletion_id, status (`PENDING`/`DATA_PURGED`/`CONFIRMED`), requested_at, updated_at | Durable deletion workflow per ADR-0001 & SECURITY §11 |

FK examples use `(owner_id,vehicle_id,source_id)` to prevent referencing a source of another vehicle even if UUID is known. Set `ON DELETE` policy explicitly; history is normally immutable/archived, account deletion cascades only as part of authorized workflow. Avoid physical deletion of individual event rows that still participate in dedup or odometer. Index foreign keys and owner-scoped pagination. Use integer meter with a conservative business ceiling (proposed 10^10 m vehicle total), JS safe integer validation, SQL bigint check; avoid accepting arbitrary bigint JSON numeric outside safe range. All timestamps `timestamptz`; date-only `date`; zone IANA allowlist/validation. `peak_kmh` finite and bounded, optional fixed precision; display rounding separate.

### 7.2 Invariants and transaction locking

- Every write uses explicit transaction on one reserved connection; no detached async queries inside transaction. Use transaction-local owner context and rollback finally. Never rely on session state across pool checkouts.
- All writes affecting one vehicle, including source transfer, schedule, service, adjustment, and time reminder, acquire same vehicle row lock. Duplicate event/key check must precede stale cycle rejection; recheck after lock to handle races. Creation is serialized by unique key/owner scope; account deletion uses account lock before vehicle locks. Fixed order: owner deletion guard → request claim → vehicle (sorted ID if multi) → event/cycle/reminder. No network IO while holding DB locks.
- Enforce overlapping trip check under vehicle lock: intervals `[started_at, ended_at)` intersect if new start is before old end and new end after old start. End exactly equal next start allowed. Query index and tests; optional PostgreSQL exclusion constraint if supported and needed, not a substitute for validation.
- `event_seq` increments on accepted event per vehicle; `version` increments on any observable mutation (including reminder/read). Event seq never reuses numbers. A time-only reminder/read may change version without increasing event_seq; use event receipt membership, not version alone, to detect trip coverage.
- Anchor stores last trusted physical panel and `covers_event_seq`. Current estimate = anchor panel + accepted trips whose seq exceeds anchor coverage. Maintain cached estimate in same transaction; test against ledger recomputation. Service and correction create anchor covering all accepted events at commit. To avoid stale/backdated panel double count, require panel observation not preceding the end of any accepted trip it covers; reject/require reconciliation if delayed service has subsequent trips. This conservative MVP restriction is a clarification of PRD, not silent retroactive arithmetic.
- New trips cannot have interval preceding/overlapping latest anchor effective timestamp or source activation, or use revoked source/old cycle. When no cycle exists, `cycle_id=null` is valid until a schedule is created; pending no-cycle trip from before new cycle is reviewed rather than silently reassigned.
- Acknowledging reminder never closes it. A confirmed reminder remains ACTIVE until service even when correction lowers estimate; provisional local reminder may be removed when its basis is rejected.
- Event IDs survive request receipt cleanup and restore. Persist canonical event hash and enough immutable result metadata to return accepted status on retry even if old full response expired. Never allow old event to mutate again because TTL ended.

### 7.3 RLS / runtime role skeleton

Migration role owns schema/tables; runtime role has LOGIN only if required, no owner/superuser/create role/BYPASSRLS, limited GRANTs. Keep `search_path` fixed; schema-qualify SQL. Revoke public privileges on private schema and functions. Use `ENABLE ROW LEVEL SECURITY` and `FORCE ROW LEVEL SECURITY` where appropriate. Owner policies must apply to SELECT/INSERT/UPDATE/DELETE and use `WITH CHECK`; table-specific GRANTs prevent unnecessary mutation of immutable history. Quota role if separate must not access business tables. Do not expose SQL functions to anonymous/public roles.

```sql
-- Illustrative only; test with actual runtime role and connection pool.
ALTER TABLE laju_private.vehicles ENABLE ROW LEVEL SECURITY;
ALTER TABLE laju_private.vehicles FORCE ROW LEVEL SECURITY;
CREATE POLICY vehicle_owner ON laju_private.vehicles
  FOR ALL TO laju_runtime
  USING (owner_id = nullif(current_setting('laju.owner_id', true), '')::uuid)
  WITH CHECK (owner_id = nullif(current_setting('laju.owner_id', true), '')::uuid);
-- At start of EVERY business transaction, including reads:
-- SELECT set_config('laju.owner_id', $1, true);
```

Owner ID comes from verified JWT subject, never a JSON field. Missing context returns no rows; malformed context fails closed. This GUC is not a security boundary against a compromised runtime role or arbitrary SQL injection: parameterize all SQL, restrict grants, and keep server credentials private. Verify actual Supabase connection/pool mode and driver support (prepared statements may require configuration for transaction poolers). Test account A → B → missing context → rollback on same pooled connection. Do not deploy if role can bypass RLS or connection semantics cannot be demonstrated. Alternative design needs ADR (e.g., narrow RPC with verified user identity); no service-role fallback for normal API.

## 8. API contract v1

Base URL: provider Edge endpoint with logical prefix `/v1` (deployment-specific function path resolved via build config). Content-Type `application/json`, HTTPS only. Bearer access token for business routes. Auth endpoints provided by Supabase, not copied into business API. JSON strict allowlist, reject unknown mutation fields, typed UUIDs, finite numbers, ISO UTC timestamps, date-only calendar fields, bounded arrays and strings. Wire `schema_version=1` where export/event evolves; API incompatible changes use new path/version. Server never echoes token or SQL exception. Use UUID event IDs generated once locally and Idempotency-Key UUID for every business mutation; a GET has no mutation except separately explicit time evaluation. Limit body 32 KiB initially, page limit 50 default/100 max, cursor opaque validated and scoped to owner/vehicle. Limits below are proposed and tested with real backlog before release.

| Method | Logical route | Input / effect | PRD |
|---|---|---|---|
| POST | /v1/auth/reauth | action (`SOURCE_TRANSFER`/`ACCOUNT_DELETION`), password; verify credentials online with GoTrue & issue single-use 5-min `reauth_proof` (ADR-0001, SECURITY §3.4) | F01/F03/F13 |
| GET | /v1/me | Account state, supported API/schema version | F01 |
| GET | /v1/vehicles | Paginated authorized vehicles | F02 |
| POST | /v1/vehicles | event_id, vehicle_id, type, alias, initial_panel_m, observed_at, source_id; create vehicle/source/anchor | F02 |
| GET | /v1/vehicles/{id} | Snapshot, active source/cycle, reminder, version/seq | F02/F07 |
| POST | /v1/vehicles/{id}/source | event_id, new_source_id, base_version, explicit acknowledgement of old pending risk; revoke prior source | F03 |
| POST | /v1/vehicles/{id}/schedule | event_id, cycle_id, base_version, mode, interval fields, service panel/date/zone, reference; first schedule only | F02/F07 |
| GET | /v1/vehicles/{id}/trips | Cursor, date filter; immutable trip summaries | F09 |
| POST | /v1/vehicles/{id}/trips | Stable trip_id, source_id, cycle_id nullable, anchor_id, summary fields | F04–F06 |
| POST | /v1/vehicles/{id}/reconcile | Read-only bounded pending IDs; consistent snapshot and membership | F06 |
| POST | /v1/vehicles/{id}/reminders/evaluate | event_id or idempotency key; explicitly evaluate date trigger and return snapshot | F07 |
| GET | /v1/vehicles/{id}/reminders | Current + paginated closed | F07 |
| POST | /v1/vehicles/{id}/reminders/{cycle_id}/read | event_id; mark read without close | F07 |
| GET | /v1/vehicles/{id}/services | Paginated history | F09 |
| POST | /v1/vehicles/{id}/services | service_id, cycle_id, new_cycle_id, base_version, panel_m, observed_at, service_date, work_type, notes, next intervals | F08 |
| GET | /v1/vehicles/{id}/adjustments | Paginated audit trail | F11 |
| POST | /v1/vehicles/{id}/adjustments | adjustment_id, anchor_id, base_version, panel_m, observed_at, reason | F11 |
| POST | /v1/account/deletion | deletion_id, recent auth proof, explicit confirmation; start controlled deletion | F13 |
| GET | /v1/account/deletion | status while authorized; finalize/local cleanup protocol | F13 |

Read-only reconcile POST does not change business data or require persistent mutation receipt; rate limited and bounded. Optional registration/source/maintenance fields are finalized in OpenAPI, not inferred from UI. Account recovery and MFA use verified provider workflows. Deletion uses isolated administrative path/credential (not runtime CRUD role), durable job/status, immediate business access deny, removal of data, auth identity deletion last; after auth identity disappears client may no longer poll, so provide confirmed pre-final completion status and document provider retention. Retry safe and no old outbox upload after deletion. Deletion workflow and recovery gates detailed in SECURITY/OPERATIONS.

### 8.1 Trip request and result examples

```json
{
  "trip_id": "5264cfe6-7977-46b7-b9c6-18ff3fe48040",
  "source_id": "99d93358-b5a4-47df-bec4-8be897e32a52",
  "cycle_id": "c3a76da2-84ea-4c92-9bd0-380df62b4511",
  "anchor_id": "36a3e09d-076c-4599-9cf4-f85f9b681c73",
  "started_at": "2026-12-14T01:00:00Z",
  "ended_at": "2026-12-14T01:03:00Z",
  "duration_s": 180,
  "distance_m": 2000,
  "peak_kmh": 48,
  "accepted_points": 181,
  "gap_s": 0,
  "quality": "GOOD",
  "filter_version": "gps-1"
}
```

```json
{
  "result": "ACCEPTED",
  "event_id": "5264cfe6-7977-46b7-b9c6-18ff3fe48040",
  "applied_seq": 3,
  "applied_version": 5,
  "distance_m": 2000,
  "average_kmh": 40.0,
  "estimate_after_m": 1000000,
  "reminder_cycle_id": "c3a76da2-84ea-4c92-9bd0-380df62b4511",
  "snapshot_refresh_required": true
}
```

Canonical mutation result records the original outcome, not a promise of latest vehicle state. Duplicate returns original semantic result, with optional replay metadata outside hashed response; client reconciles latest snapshot. A POST response is not applied as latest snapshot if pending membership unknown. HTTP 201 for creation, 200 for operations/reconcile; idempotent response preserves original status where receipt available.

### 8.2 Reconcile request / response

```json
{
  "known_version": 4,
  "pending_event_ids": ["5264cfe6-7977-46b7-b9c6-18ff3fe48040"]
}
```

```json
{
  "snapshot": {
    "version": 5, "event_seq": 3, "estimate_m": 1000000,
    "anchor_id": "36a3e09d-076c-4599-9cf4-f85f9b681c73",
    "anchor_seq": 1, "cycle_id": "c3a76da2-84ea-4c92-9bd0-380df62b4511",
    "due_m": 1000000, "due_date": null,
    "reminder_state": "ACTIVE"
  },
  "membership": [{
    "event_id": "5264cfe6-7977-46b7-b9c6-18ff3fe48040",
    "status": "APPLIED", "applied_seq": 3
  }],
  "server_time": "2026-12-14T01:04:00Z"
}
```

Actual snapshot also returns owner-scoped vehicle/source/cycle fields needed by UI. Read using single consistent snapshot transaction (e.g. REPEATABLE READ, no business writes) for both membership and state; if using multiple batches, require identical vehicle version/seq or retry boundedly. `NOT_FOUND` means not accepted as of this snapshot, not rejected or proof no in-flight commit. Membership queried only for authorized vehicle; cross-owner IDs treated as missing. Include hash/version comparison as needed to detect mismatched restored IDs. Never leak whether an ID exists for another owner.

### 8.3 Error envelope

```json
{"error":{"code":"STALE_CYCLE","message_key":"sync.review_cycle","retryable":false,"request_id":"opaque-correlation-id"}}
```

| HTTP | Meaning | Android behavior |
|---|---|---|
| 400 | MALFORMED_JSON, invalid key/path | Permanent; developer/user-safe error |
| 401 | AUTH_REQUIRED, invalid/expired/revoked session | Refresh once if appropriate; preserve account outbox; auth gate |
| 403 | ACCOUNT_DISABLED, MFA_REQUIRED, action not allowed | Stop mutation, reauth/review; not ownership oracle |
| 404 | Resource absent or not accessible | No probing information; review local record |
| 409 | IDEMPOTENCY_MISMATCH, STALE_CYCLE, STALE_ANCHOR, STALE_VERSION, SOURCE_REVOKED, OVERLAP, EVENT_MISMATCH | Hold for review; refresh snapshot; no automatic rewrite |
| 413 | PAYLOAD_TOO_LARGE | Permanent until client fixes request |
| 422 | INVALID_DISTANCE, INVALID_DATE, invalid quality, incomplete schedule | User-safe validation; no mutation |
| 429 | RATE_LIMITED | Retry-After, backoff; not infinite loop |
| 500/503 | Transient server/unavailable | Same immutable key/body retry; respect Retry-After |

OpenAPI file is a subsequent implementation artifact to generate and validate against this table; old V2 OpenAPI is not assumed compatible. Add error schema, security scheme, limits, example fixtures and contract test before backend UI integration.

## 9. Synchronization protocol and failure recovery

```mermaid
sequenceDiagram
 participant U as Android UI
 participant R as Room / outbox
 participant W as Sync coordinator
 participant E as Edge Function
 participant P as PostgreSQL
 U->>R: Finalize trip + outbox atomically
 R-->>U: Local estimate / provisional reminder
 W->>R: Claim pending event
 W->>E: Immutable request + JWT + idempotency key
 E->>P: Verify owner, lock vehicle, validate, write event and receipt
 P-->>E: Commit
 E-->>W: Original semantic result (may be lost)
 W->>E: Reconcile pending IDs and vehicle state
 E->>P: Consistent read
 P-->>E: Snapshot and membership
 E-->>W: Canonical state + membership
 W->>R: Apply snapshot and resolve pending atomically
 R-->>U: Updated estimate and reminder state
```

| Condition | Required behavior |
|---|---|
| Offline | Finalize locally, show pending, do not block history or provisional reminder |
| Response lost after commit | Retry same immutable request or reconcile membership; never add accepted event twice |
| Concurrent workers | Unique work per account/vehicle plus atomic lease/claim; server constraints remain final guard |
| Token expires | Refresh once with single-flight coordination; hold queue when reauthentication required |
| 429 / unavailable | Respect Retry-After; exponential backoff with jitter and capped interval; resume on eligible connectivity |
| Conflict or invalid event | Persist reason, keep original event, expose review; no silent rebase or new idempotency key |
| Process death | Recover persisted lease/checkpoint, never synthesize missing movement |
| Logout / account switch | Cancel work, isolate DB, prevent late response crossing account boundary |
| Cloud paused or exhausted | Local core continues; expose last sync, manual retry, export; no paid fallback |

Server reminders are derived from authoritative cycle state. Local provisional reminders must share a stable logical identity (vehicle, cycle, reminder type) with the confirmed reminder so confirmation does not produce a second audible alert. Notification cancellation and recreation are driven by committed state; delivery is best-effort, not an exactly-once guarantee. Calendar reminders are reconciled on startup, date/zone changes and eligible WorkManager runs; background scheduling is not exact. Service and corrections remain drafts until authoritative confirmation, preserving pending trips and their review state.

## 10. Security and cost boundaries

- Authenticate using verified JWT claims and account status; authorize every object and operation server-side; never derive owner from request body. Apply RLS and least privilege even when middleware succeeds. Keep auth administration isolated from business runtime.
- Enforce schema and content-type validation, 32 KiB body budget as an initial configurable ceiling, bounded lists, pagination, query/statement timeouts, concurrency limits, and per-account endpoint quotas. Validate limits against legitimate offline backlog. Unauthorized traffic may still consume provider invocation quota; do not claim application rate limits eliminate DDoS or guarantee availability.
- Use TLS with verified certificates, release signing, non-debuggable build, R8, scoped exports and Android Keystore-backed session protection. Treat root, modified APK and mock locations as risk signals, never as proof of identity. No static shared signing secret embedded in APK. No custom cryptography or certificate bypass.
- Keep raw location out of cloud, traces and analytics. Restrict log fields to operational status, opaque correlation IDs and safe counters. Separate environments, credentials and test data. Enable private registration and recovery workflows.
- Free tier is a deployment constraint, not an SLA: monitor database size, bandwidth, function invocations, auth and CI quota. Use default provider endpoint; avoid paid add-ons, always-on compute and paid map tiles. Confirm current limits before provisioning; do not authorize billing changes automatically.
- Backup is user-controlled portable export with authenticated encryption for sensitive full backups (format/version/KDF specified in SECURITY.md). A device-bound key alone cannot restore on a new device. JSON/CSV exports require explicit user action and privacy warning; imports stage and validate ownership, IDs, schema version and event hashes before merging. Never overwrite authoritative cloud state from a local file.

## 11. Verification gates and engineering artifacts

| Gate | Required evidence |
|---|---|
| G1 — Codebase | Candidate builds unmodified; pinned commit, license inventory, dependency tree, permission/telemetry audit; choose starter fallback if unsuitable |
| G2 — Native core | Unit tests for deterministic domain rules; Room migration and transactional outbox tests; offline dashboard and recording verified |
| G3 — Cloud isolation | Real PostgreSQL role/RLS and pool reuse tests across two owners including rollback/no-context; direct Data API and privileged access paths checked |
| G4 — Transaction integrity | Parallel duplicate requests, changed body with same ID, rollback, response loss, late service/trip, stale anchor and reconciliation membership tests |
| G5 — Mobile integration | Physical-device locked-screen recording, process death, permission revocation, restart and network transitions; no raw GPS upload |
| G6 — Release hardening | Signed non-debuggable APK, dependency/secret scan, static APK analysis, authorized API security testing, restore exercise, quota review |
| G7 — Performance | Macrobenchmark and Perfetto on representative devices; PRD metrics and GPS field evidence recorded; failures and limitations disclosed |

Required implementation artifacts: version catalog and dependency locks; migrations with rollback/forward-fix strategy; generated OpenAPI with contract fixtures; local development setup; repeatable CI tasks; test data and evidence; software/license inventory; ADR history. Do not merge a breaking schema change without tested migration and compatible client/server deployment sequence. Preserve event identities through migrations. Feature flags may disable optional functionality but must not bypass validation or authorization.

## 12. References and unresolved validation

- Android architecture: https://developer.android.com/topic/architecture/recommendations
- Offline-first: https://developer.android.com/topic/architecture/data-layer/offline-first
- Android foreground services: https://developer.android.com/develop/background-work/services/fgs
- Google Android reference implementation: https://github.com/android/nowinandroid
- Supabase Edge Functions: https://supabase.com/docs/guides/functions
- Supabase database connections: https://supabase.com/docs/guides/database/connecting-to-postgres
- PostgreSQL RLS: https://www.postgresql.org/docs/current/ddl-rowsecurity.html
- OWASP MASVS: https://mas.owasp.org/MASVS/
- OWASP API Security: https://owasp.org/API-Security/

The referenced upstream repositories and library versions are candidates until commit, license, build and integration verification. The database and API examples are specifications, not deployed migrations or executed tests. Supabase runtime/pool compatibility, quotas, physical GPS accuracy, supported OS and actual APK resilience remain release gates. No production credential or service has been provisioned by this document. `DESIGN.md` is the next companion; subsequent documents refine their own domains without silently overriding PRD or these ADRs.
