# LAJU — Operations, Deployment & Lifecycle Runbook V3.0

**Dokumen 10/10 · Master Development Blueprint · 14 Desember 2026**  
**Status:** spesifikasi operasional dan prosedur yang harus dibuktikan; belum ada deployment, akun production, APK release, atau hasil recovery drill yang diperiksa.  
**Target:** MVP Android privat, offline-first, layanan bulanan wajib Rp0, satu backend Supabase Edge Functions (TypeScript/Deno), PostgreSQL, Supabase Auth.

## 0. Kontrak dokumen

OPERATIONS.md mengatur provisioning, maintenance, distribusi, backup, pemulihan, deletion, cost control, dan respons insiden. Dokumen ini tidak mengganti kontrak domain atau menambah fitur P0 secara diam-diam. Baca bersama PRD §9/13/14/16, ARCHITECTURE §2/7–11, SECURITY §3/5/8–13, TESTING §10–14, ROADMAP R0–R5, serta AGENTS §8/10–13. Seluruh status gate mengikuti dokumen asal. V2 dan artefak simulator bukan konfigurasi deployment V3.

- **LOCKED:** satu backend serverless, private schema dan RLS, local-first untuk akun yang sebelumnya sah, summary-only cloud, signed APK privat, registrasi tertutup, no paid fallback otomatis.
- **BASELINE:** angka retensi, interval backup, RPO/RTO, jadwal review, konfigurasi retry di bawah adalah usulan operasional. Ukur dan dokumentasikan sebelum rilis; jangan dianggap SLA.
- **VERIFY:** kuota dashboard, SMTP, session revocation, connection pool, signing, Android compatibility, restore Auth, dan status developer verification wajib diuji pada lingkungan sebenarnya.
- **NOT_RUN:** tidak ada perintah provisioning, migrasi, restore, load test, pengubahan akun atau deploy yang dijalankan saat penulisan dokumen.

Owner menyetujui setiap perubahan production, biaya, kredensial, distribusi, deletion dan tindakan irreversibel. AI coding agent hanya boleh menyiapkan perubahan dan menjalankan pengujian lokal yang diizinkan. Tidak ada keharusan menggunakan sistem monitoring, secrets manager, scheduler atau layanan berbayar tambahan.

## 1. Operating model dan lingkungan

```mermaid
flowchart LR
  U[Owner / pengguna] --> A[Signed APK]
  A --> R[(Room per akun)]
  A --> K[Android Keystore]
  R --> B[Portable encrypted backup / SAF]
  A -->|HTTPS / JWT| E[Supabase Edge Functions]
  A --> I[Supabase Auth]
  E -->|TLS / restricted role| P[(Private PostgreSQL)]
  O[Owner / operator] --> D[Dashboard dan quota]
  O --> C[Local CI / GitHub Actions]
  C -->|Reviewed release only| E
  P -->|Manual logical export| X[Encrypted operator backup]
  B --> S[Salinan terpisah milik pengguna]
```

| Lingkungan | Fungsi | Batas operasional |
|---|---|---|
| LOCAL | Android emulator/ponsel debug, Supabase CLI lokal, synthetic fixtures | Tidak ada secret production; reset hanya DB disposable yang telah diverifikasi |
| TEST | Stack lokal atau project uji terpisah bila kuota tersedia | Bukan tempat data perjalanan pribadi; load dan security test hanya target yang diizinkan |
| PRODUCTION | Satu project Free privat, signed APK release, akun allowlist | Tidak digunakan untuk destructive tests, debug fixture, atau scanner otomatis |
| RECOVERY | Database/perangkat bersih, lingkungan terisolasi | Restore diuji tanpa mengarahkan APK produksi ke target pemulihan |

**Tanggung jawab:** owner memegang dashboard, akun admin dan signing key; developer mengerjakan perubahan pada branch; reviewer memeriksa migrasi/security dan evidence; operator menjalankan runbook yang disetujui. Satu orang boleh merangkap, tetapi tetap menggunakan checklist dan memisahkan akun/credential operasional dari aplikasi. Jika memungkinkan, satu reviewer independen memeriksa release. Tidak menambah administrator hanya untuk menerima email Auth.

**Service state:** HEALTHY, DEGRADED, LOCAL_ONLY, RECOVERING, MAINTENANCE, INCIDENT. Ini status operasi, bukan pengganti state machine trip/sync. Bila cloud down, pengguna yang telah memiliki sesi lokal sah masih dapat membuka garasi, merekam, menyimpan ringkasan dan menerima reminder provisional. Login pertama, reauth cloud, konfirmasi servis/koreksi dan penghapusan cloud tetap menunggu koneksi. Tidak ada mode guest baru, tidak ada status commit palsu.

## 2. Infrastruktur Rp0 dan quota baseline

Rujukan publik diperiksa 14 Desember 2026 (lihat §15). Angka bukan entitlement akun yang telah diperiksa. Dashboard organisasi/project dan ketentuan saat provisioning mengendalikan keputusan. Jangan menambahkan kartu pembayaran, mengaktifkan upgrade atau paid add-on sebagai syarat MVP.

| Resource | Free baseline yang didokumentasikan | Kebijakan LAJU |
|---|---|---|
| Supabase project | Hingga 2 project Free aktif pada batas penyedia | Gunakan 1 production; project kedua hanya jika benar-benar perlu dan tersedia |
| Database | 500 MB/project | Summary-only, bounded logs, indeks seperlunya; review ukuran sebelum perubahan |
| Auth | 50.000 MAU | Akun privat, bukan target skala pengguna; batas email dan MFA tetap diperiksa |
| Edge Functions | 500.000 invocation/bulan | Hindari polling terus-menerus; sync batch kecil sesuai kontrak |
| Egress | 5 GB uncached + 5 GB cached/bulan | Data privat no-store; rencanakan terhadap kuota uncached, bukan menjumlahkan keduanya untuk data pribadi |
| Free project pause | Aktivitas rendah selama 7 hari | Pemulihan melalui dashboard; tidak membuat fake keep-alive |
| Backup provider | Free tidak menyediakan backup otomatis yang dapat diandalkan pengguna | Manual logical dump dan backup portabel aplikasi, restore drill |
| GitHub Free | Private repo; included compute $12/bulan, artifacts 500 MB, cache 10 GB/repo menurut dokumentasi billing saat ini | $12 adalah allowance, bukan anggaran bayar; kira-kira 2.000 menit runner Linux 2-core pada tarif $0.006/menit bila hanya resource itu yang dipakai |
| Development / release | Android Studio, SDK, open-source, existing hardware | Build dan test lokal; periksa lisensi tooling dan distribusi Android |

Tidak memasang Redis, VM, database tambahan, paid SMTP, domain custom, map tiles berbayar, push provider, hosted LLM, analytics eksternal, PITR atau log drain berbayar. Docker/Supabase CLI hanya untuk local tooling, bukan layanan cloud wajib. Pengeluaran perangkat, perjalanan uji, internet/listrik yang sudah dimiliki dan kemungkinan publikasi luas tidak termasuk klaim Rp0.

### 2.1 Forecast dan batas penggunaan

Gunakan angka pengukuran nyata dari dashboard, bukan jumlah pengguna teoritis sebagai jaminan kapasitas. `invocations = trips × calls_per_trip + auth-independent reads + service/correction/evaluation calls + retries + traffic lain yang dihitung provider`. Auth requests tidak otomatis sama dengan Edge invocation; periksa metrik masing-masing. Egress adalah byte respons dan lalu lintas yang ditagih, bukan hanya ukuran JSON trip. `database growth = current_bytes - previous_bytes`, termasuk event ledger, receipt, indexes, audit/quota dan overhead; DELETE tidak selalu menurunkan ukuran fisik segera.

Contoh estimasi sintetis: 1 pemilik × 4 perjalanan/hari × 30 hari = 120 trip/bulan. Asumsi 10 invocation/trip (termasuk reconcile, read dan retry normal) + 600 invocation tambahan = 1.800/bulan (0,36% dari 500.000). Asumsi 2 KiB per trip summary = 240 KiB/bulan sebelum indeks, event ledger, service records dan database overhead. Ini bukan kapasitas aktual; 10 pemilik dengan pola identik dapat mencapai 18.000 invocation jika seluruh overhead linier. Satu serangan dapat membuat estimasi normal tidak berlaku.

| Threshold | Tindakan operator | Perilaku aplikasi |
|---|---|---|
| <70% | Review mingguan, periksa growth trend | Normal |
| ≥70% | Identifikasi resource dan estimasi sisa periode | Tidak mengubah business semantics |
| ≥85% | Kurangi refresh/prefetch non-esensial, periksa anomali, prioritaskan pending event | Data lokal tetap tersedia; jelaskan keterlambatan |
| ≥95% / restricted | Owner dapat menutup operasi cloud secara terencana, ekspor bila tersedia; review plan tanpa upgrade otomatis | LOCAL_ONLY atau DEGRADED; outbox tetap utuh |

Threshold untuk ukuran database mengacu pada batas ukuran, bukan reset bulanan. GitHub storage dan compute dihitung menurut billing cycle; penghapusan artifact tidak membatalkan accrued usage. Gunakan dashboard aktual dan anggaran $0 untuk overage bila pengaturan itu tersedia; bila akun memiliki metode bayar, verifikasi penghentian usage secara eksplisit. Jangan mengandalkan peringatan email sebagai hard cap. Bila kuota CI habis, jalankan suite yang sama secara lokal, lampirkan bukti, jangan mark PASS job yang dilewati.

## 3. Provisioning awal — owner-operated

### 3.1 Preflight

- Selesaikan R0/GATE-0: audit kandidat, SHA upstream, lisensi, build matrix Android, dependency lock/verification, ADR dan threat model. Jangan clone lalu deploy aplikasi upstream tanpa audit.
- Pastikan repository privat, review akses collaborator, MFA TOTP untuk operator, recovery codes disimpan offline. Pemilik memiliki akses ke semua akun; jangan memakai akun sementara AI.
- Inventaris project ref, region, API version, schema version, CLI/SDK/Gradle/JDK/Deno yang benar-benar diuji, package ID dan signing fingerprint. Jangan mengisi nilai yang belum ada dengan tebakan.
- Konfirmasi Free tier, billing limits, project region berdasarkan latensi/ketersediaan dan privasi, TLS, Auth redirect allowlist, kebijakan retention provider dan verifikasi developer Android. Simpan tanggal dan bukti tanpa secret.

### 3.2 Urutan setup

| Langkah | Tindakan | Bukti / stop condition |
|---|---|---|
| P01 | Buat project Supabase Free secara manual; gunakan region yang disetujui | Plan dan project ref benar; tidak ada add-on |
| P02 | Setup local Supabase CLI dan Docker/container runtime sesuai lisensi; pin versi | Local tests dapat diulang, production URL tidak dipakai |
| P03 | Buat migration SQL dan role/grants melalui reviewed code | Local PostgreSQL tests lulus, migration ledger tercatat |
| P04 | Private business schema, Data API bisnis dinonaktifkan, RLS dan role non-owner tanpa BYPASSRLS | U01/U03 dan ST terkait lulus pada pool aktual; no direct CRUD |
| P05 | Configure Auth signup/anonymous/provider yang tidak digunakan menjadi nonaktif; MFA dan recovery flow | Akun A/B uji terisolasi, email flow benar-benar bekerja atau owner recovery disetujui |
| P06 | Set Edge secret dan endpoint, JWT issuer/aud/JWKS, session status gate, quota | Token invalid, session revoked, wrong owner ditolak; tidak memakai service_role untuk CRUD |
| P07 | Deploy migration dan Edge Functions yang direview ke target uji/production terotorisasi | Smoke test, rollback/forward-fix plan, backup sebelum perubahan |
| P08 | Provision akun privat, build APK signed, uji install/update dan restore | Owner sign-off dan gate rilis; jangan sebut MVP bila masih NOT_RUN |

### 3.3 Configuration register (bukan file secret)

| Nama logis | Lokasi | Klasifikasi |
|---|---|---|
| PROJECT_REF, public Auth/Edge URL, publishable key | Build config/environment yang dipisah | Public identifier, tetap verifikasi target |
| API version, supported client version, schema version | Config + contract | Nonsecret; perubahan terencana |
| Expected issuer, audience, JWKS URL | Edge config | Integrity-sensitive; tidak berasal dari body request |
| Runtime DB connection credential | Edge secret store | Secret; role terbatas, TLS, tidak ke APK/CI PR |
| Session-check capability, admin deletion credential | Isolated owner/admin workflow sesuai SECURITY | Secret, bukan bagian role CRUD |
| Migration credential | Password manager owner, temporary operator environment | Privileged; tidak persisten di CI biasa |
| APK keystore, key alias, key password | Offline encrypted storage milik owner | Signing secret; tidak Git, tidak artifact |
| Backup passphrase | Pemilik backup, password manager atau salinan offline | Tidak di server, bukan token aplikasi |

Nama variabel konkret mengikuti implementasi yang disetujui. Gunakan `.env.example` hanya dengan placeholder aman; `.env*`, dumps, keystore, mapping sensitif dan local properties dikecualikan dari Git. Public key bukan otorisasi. Jangan membagikan project secrets melalui chat, screenshot, prompt, issue atau log. Pada Windows, jangan menaruh DSN/password literal dalam PowerShell history atau command argument yang mudah terlihat; pakai fasilitas credential aman yang sesuai tool, scoped environment dan sesi operator tepercaya, lalu bersihkan. Jangan menjalankan `--debug` pada command yang dapat merekam secret.

### 3.4 Perintah lokal dan batas deploy

Contoh (setelah project benar-benar memiliki konfigurasi Supabase/Gradle, cek `--help` dan task aktual; ini bukan perintah yang sudah dijalankan):

```powershell
# dari root LAJU; periksa branch, diff dan target sebelum command
 git status --short
 supabase --version
 supabase start
 supabase db reset --local # hanya database lokal disposable dengan fixture sintetis
 supabase test db         # jika pgTAP suite tersedia
# dari android/
 .\gradlew.bat assembleDebug testDebugUnitTest lintDebug
 .\gradlew.bat connectedDebugAndroidTest
```

Untuk production, operator melakukan `supabase link --project-ref <APPROVED_REF>` (bila diperlukan workflow CLI), review daftar migration, menjalankan dry run bila didukung versi yang dipin, lalu `supabase db push` dan `supabase functions deploy <FUNCTION_NAME> --project-ref <APPROVED_REF>` hanya dengan change approval. Jangan copy-paste command template tanpa substitusi target. Pastikan CLI tidak menyasar project lain, tidak mengirim `.env` atau secret dalam artifact, dan tidak memakai `--no-verify-jwt` sebagai solusi error gateway. SECURITY §3.2 mengatur pengecualian verifier; wajib proof negatif, bukan bypass. Jika tooling/provider berubah, review official CLI help dan buat ADR sebelum perubahan.

## 4. Authentication, session dan account support

**Provisioning:** signup publik dinonaktifkan di provider. Owner membuat akun via dashboard/admin flow terpisah; pengguna menentukan password unik melalui proses aman yang telah diuji. Jangan mengirim password bersama, menggunakan default password atau membuat endpoint publik create user. Aktifkan TOTP untuk operator dan pemilik utama sesuai SECURITY. Simpan recovery material secara privat, bukan di backup aplikasi. Account state ACTIVE dan session_id yang masih sah diverifikasi pada tiap business request; JWT access token baseline 30 menit, clock skew maksimum 30 detik, refresh single-flight. Gateway saja atau `getClaims()` saja tidak membuktikan revocation. Jalankan U51, U54 dan ST yang relevan pada hosted configuration.

| Kasus | Runbook |
|---|---|
| Login gagal normal | Cek koneksi, status provider, clock, akun dan status MFA; jangan mencatat password atau token |
| Email reset/invite tidak terkirim | Periksa limit Auth dan SMTP resmi; default SMTP punya batas penerima/pengiriman. Gunakan owner recovery terverifikasi bila telah diuji; jangan menjanjikan reset email yang tidak berjalan |
| Kehilangan MFA | Verifikasi identitas melalui prosedur privat yang disetujui sebelum perubahan faktor; revoke sesi terdampak, audit dan enroll ulang; tanpa bypass endpoint |
| Perangkat hilang | Revoke sesi sesuai provider, uji business request lama ditolak, tandai sumber bila perlu. Jangan menjanjikan remote wipe pada perangkat offline |
| Token expired saat offline | Jangan hapus histori. Local authorization sesuai PRD; tahan outbox; refresh/reauth ketika online |
| Logout offline | Kunci cache akun, hentikan worker, pertahankan outbox terlindungi; tidak mengklaim server revoke berhasil |
| Pindah perangkat | Login sah, sync/reconcile; source transfer explicit fresh auth, review pending pada perangkat lama. Jangan mengubah event ID atau mengunggah lewat akun lain |

Jangan memakai TOTP secret sebagai recovery password. `recent_auth=true` dari client tidak sah; operasi sensitif membutuhkan proof sesuai SECURITY, bukan sekadar JWT baru hasil refresh. Jika session check atau fresh-auth flow tidak dapat dibuktikan di tier/runtime aktual, release blocker atau ADR + persetujuan risiko eksplisit sesuai SECURITY; jangan diam-diam mengubah U51 menjadi PASS.

## 5. Database dan Edge runtime operations

Gunakan migration versioned sebagai sumber schema, bukan edit dashboard tanpa rekam jejak. Runtime role tidak boleh memiliki table owner/superuser/BYPASSRLS; business Data API tidak boleh menjadi jalur alternatif. SQL berparameter, identity diikat dalam transaksi, fail closed pada konteks hilang. Uji pool reuse setelah commit dan rollback serta concurrency dengan akun A/B. Connection pool mode, IPv4/IPv6, prepared statement support dan TLS wajib dicocokkan dengan driver Deno aktual. Jangan mengatasi masalah koneksi dengan memindahkan kredensial DB ke APK.

**Migration protocol:** (1) owner menyetujui change + blast radius + backup, (2) review SQL/grants/RLS, (3) jalankan old→new migration lokal dan DR10, (4) uji backward-compatible client / version gate, (5) freeze write jika diperlukan, (6) apply sekali ke target terverifikasi, (7) inspect migration ledger/schema dan smoke tests, (8) reopen dengan observasi. Prefer expand→migrate→contract: kolom baru kompatibel, backfill terukur, client baru, baru hentikan format lama setelah data dan backlog diperiksa. Tidak drop tabel/field ledger untuk memperbaiki bug. Jika SQL sudah commit dan tidak kompatibel dengan backend lama, forward-fix lebih aman daripada revert buta.

| Baseline dari SECURITY §5 | Nilai |
|---|---:|
| Body / pagination | 32 KiB; 50 default, 100 maksimum |
| Read / write | 60 / 20 per menit per akun |
| Trip submit | 10/menit per akun, sublimit write |
| Reconcile | 15/menit; 100 ID/request |
| Deletion/source transfer | 3/15 menit per akun per class |
| Statement / lock timeout | 5 s / 2 s |
| Edge total deadline | target bounded 10 s, bukan limit provider |
| Local uploads | 1 sender/owner/vehicle, maksimum 2 vehicle aktif per akun per perangkat |

Quota atomik berbasis DB UTC, terpisah dari business transaction, bucket cleanup terukur. Uji bahwa rate limit tidak melewatkan biaya pada rollback. Application rate limit tidak menghentikan DDoS volumetrik sebelum invocation provider. Jangan menjalankan scanner atau k6 terhadap Free production; uji terisolasi dengan izin. Rollback transaksi saat timeout; jangan retry mutasi dengan key baru. Pertahankan `event_id`, canonical body, hash, idempotency key dan immutable result metadata. Reconcile membaca snapshot + membership konsisten. Receipt expired tidak berarti event baru.

## 6. Availability, retry dan cloud pause

| Kondisi | Respons client | Respons operator |
|---|---|---|
| No network / 503 | Status luring atau tertunda; simpan local event dan reminder provisional | Cek provider status; tidak memaksa logout atau clear data |
| 401 | Refresh sekali jika sesuai; berhenti ketika gagal | Verifikasi session/account status; jangan meminta token lewat chat |
| 403 / 404 | Hentikan operasi terkait, reauth/review; tidak mencoba ID lain | Cek otorisasi dengan test account, jangan bypass RLS |
| 409 | Hold untuk review; reconcile, jangan rewrite ID/hash | Periksa stale source/cycle/anchor/version atau mismatch |
| 413 / 422 | Permanent hingga perbaikan sah, outbox tetap dapat ditinjau | Review schema/fixture, bukan menaikkan limit sembarangan |
| 429 | Hormati Retry-After; persisted backoff | Bedakan backlog sah dan abuse |
| Project paused | Tampilkan last sync, provisional data, manual retry | Resume melalui dashboard; uji migration, Auth, Edge, RLS, reconcile sebelum reopen |

**Usulan retry operational:** exponential backoff dengan jitter dan cap 6 jam pada coordinator; misalnya base 30 detik × 2^attempt, jitter acak pada rentang yang dibatasi; jangan mengurangi Retry-After provider sekalipun lebih panjang dari cap lokal. WorkManager mengikuti penjadwalan Android yang tidak exact; persisted retry_at menjadi guard pada semua jalur, termasuk tombol coba lagi. Satu immediate attempt pada kondisi jaringan kembali hanya bila gate retry memperbolehkan. Setelah 5 kegagalan berturut-turut tampilkan perlu perhatian; tidak menghapus event, hentikan percobaan agresif dan kembali ke schedule konservatif. Angka ini usulan yang diuji terhadap backlog dan tidak menggantikan SECURITY limits.

**Resume checklist:** catat waktu, sumber gangguan dan last successful sync; pastikan project ref tidak berubah; verifikasi schema, grants/RLS, Edge config dan session status; jalankan fixture akun uji dan request berulang; buka kembali cloud sync secara bertahap; reconcile pending membership sebelum apply snapshot. Jangan membuat fake traffic untuk mencegah pause. Provider mendokumentasikan pemulihan Free project dalam jendela satu tahun dari pause pada saat penelusuran; tetap jangan menunda backup atau menganggap restore provider pasti tersedia.

## 7. Backup policy, retention dan data ownership

LAJU memiliki dua jalur backup yang berbeda. **Backup portabel aplikasi** melindungi histori dan pending event pengguna; **backup operator database** melindungi cloud ledger dan konfigurasi yang diperlukan untuk pemulihan. Sinkronisasi bukan backup: kesalahan, deletion atau korupsi dapat ikut tersinkron. Git hanya menyimpan kode/schema, bukan data pemilik. Free tier tidak memiliki jaminan backup/PITR yang diperlukan untuk menjadikan cloud satu-satunya salinan.

### 7.1 Jadwal dan target recovery (usulan baseline)

| Data | Frekuensi | Salinan / retensi | Penanggung jawab |
|---|---|---|---|
| Backup aplikasi `LAJU-BACKUP-1` | Mingguan dan sebelum pindah perangkat/update berisiko; setelah perjalanan penting bila perlu | 4 salinan mingguan + 3 bulanan bergilir, di luar perangkat | Pemilik data |
| Logical cloud export | Mingguan, sebelum migration/deletion yang membutuhkan backup sesuai consent, dan sebelum pindah provider | 4 mingguan + 3 bulanan; encrypted at rest | Owner/operator |
| Config dan migration code | Tiap perubahan disetujui | Git privat, tag release, salinan repo terpisah | Developer/owner |
| Signing key dan recovery material | Saat dibuat/rotasi; cek triwulanan | Dua salinan terenkripsi terpisah, akses owner | Owner |
| Restore drill | Sebelum MVP, sesudah perubahan format/schema, tiap 3 bulan selama penggunaan | Bukti sintetis/sanitized, bukan file backup pribadi di Git | Owner/QA |

Target RPO (maksimum kehilangan data yang ditoleransi dalam desain) **≤7 hari** untuk kehilangan perangkat/cloud total dengan backup mingguan yang benar-benar dilakukan; target RTO (waktu pemulihan fungsi) **≤1 hari** untuk perangkat pengganti siap dan backup valid, dan **≤2 hari** untuk pemulihan cloud sederhana dengan akses operator serta provider tersedia. Ini sasaran perencanaan proyek pribadi, bukan janji. Data final yang sudah commit ke Room harus selamat dari process death/reboot biasa (N09); kehilangan sejak checkpoint aktif diukur terpisah. Data yang dibuat setelah backup terakhir dan hanya ada pada perangkat rusak bisa hilang. RTO tidak dihitung seolah koneksi/akun/provider pasti tersedia; laporkan durasi aktual, downtime eksternal dan kegagalan. Jangan menganggap backup terbaru valid hanya berdasarkan timestamp.

Gunakan prinsip 3-2-1 sejauh resource tersedia: data aktif + dua salinan independen, minimal dua media/lokasi berbeda, satu terpisah dari perangkat utama. Misalnya laptop terenkripsi dan drive eksternal yang sudah dimiliki; penyimpanan cloud personal opsional hanya dengan persetujuan dan kuota cukup, file tetap terenkripsi sebelum upload. Jangan mensyaratkan pembelian perangkat. Jika tidak memiliki media kedua, dokumentasikan risiko nyata alih-alih mengklaim 3-2-1 terpenuhi. Jangan menyimpan passphrase bersama file backup tanpa proteksi tambahan.

### 7.2 Portable backup dan ekspor

Ikuti SECURITY §10: `LAJU-BACKUP-1`, PBKDF2-HMAC-SHA256 600.000 iterasi, salt acak 16 byte, AES-256-GCM dengan nonce 12 byte/tag 16 byte, header canonical AAD 49 byte (verifikasi dari literal), cap plaintext 16 MiB. Jangan membuat format crypto alternatif dalam script operasi. Simpan backup melalui SAF setelah konfirmasi pengguna; gunakan passphrase unik panjang dan tidak disimpan server. Tidak ada token, MFA secret, raw route, server secret, debug fixture atau private logs dalam payload. JSON/CSV plain text hanya ekspor eksplisit dengan peringatan, bukan alternatif otomatis ketika encryption gagal. Jika storage penuh/limit format tercapai, tampilkan alasan dan rancang perubahan versi yang disetujui; jangan truncate diam-diam.

Checklist operator/pemilik: buat file; catat export_id, versi, tanggal, ukuran dan checksum SHA-256 file ciphertext (checksum untuk mendeteksi perubahan, bukan pengganti AEAD atau autentikasi); buka melalui jalur verifikasi yang diizinkan; konfirmasi bahwa salinan kedua benar-benar dapat diakses. Jangan menyertakan passphrase atau isi backup dalam manifest. File mentah yang tidak berhasil ditulis tidak disebut backup sukses. Tulis ke tujuan sementara atau file baru, verifikasi selesai, jangan overwrite satu-satunya salinan yang valid; cleanup file parsial semampunya sesuai SAF dan keterbatasan provider penyimpanan.

Restore clean device: login sah dahulu (login pertama tetap online); pilih file melalui SAF, verifikasi header, AEAD dan schema; preview jumlah baru/duplicate/conflict; merge atomic Room; pertahankan ID, canonical hashes, owner, source/cycle/anchor dan pending event; reconcile cloud sebelum status resmi berubah. Wrong password/tag/owner/version/oversize menolak tanpa mutasi. Jika perangkat baru memerlukan owner identity yang tidak lagi ada, jalankan migrasi identitas terpisah yang direview; jangan edit owner_id di file atau melewati autentikasi. Tidak semua backup dapat dipulihkan tanpa provider identitas: ini residual risk yang harus dicatat dan diuji.

### 7.3 Logical cloud backup

Dokumentasi Supabase menyediakan `db dump` dan runbook backup/restore. Default dump tidak mencakup semua konfigurasi atau data Auth/storage; cek flag dan cakupan versi CLI yang dipin. Ekspor paling tidak schema/migrations, custom roles/grants, data private business schema, immutable event ledger + hash/result metadata, receipt yang masih berlaku, account/owner relationships, dan deletion state. Jangan membuat salinan `auth` secara sembarangan: credential verifier, MFA dan user identity sensitif. Jika migrasi Auth memang memerlukan data tersebut, gunakan prosedur resmi, privilege minimum yang cukup, consent/approval owner dan penyimpanan terenkripsi ketat; jangan memindahkan session lama untuk menghindari revocation. Jika tidak mengekspor identity, dokumentasikan dependensi pemulihan dan uji pemetaan akun secara eksplisit. Auth config, signing keys, Edge secrets, function code, extensions, redirect policy dan migration history mungkin perlu reconfigure terpisah. Tidak ada Storage object wajib di MVP; jika fitur tambahan menggunakannya, ekspor object dan metadata secara terpisah.

Prosedur operator:

1. Verifikasi source project ref, akses privileged sementara, storage tujuan terenkripsi, ruang cukup, dan versi tool. Gunakan credential aman; jangan log DSN. Catat awal/akhir backup, schema version, commit, source dan row-count/ledger high watermark yang disanitasi.
2. Untuk snapshot lintas tabel/artefak, gunakan consistent logical export yang didukung versi provider/driver. Bila role/schema/data diambil dalam beberapa proses, lakukan maintenance window tanpa mutasi cloud (termasuk admin deletion, migration dan source transfer) dan verifikasi high watermark awal/akhir. Jika berubah, backup tidak dianggap konsisten. Catat pengguna tetap bisa merekam lokal.
3. Gunakan `supabase db dump` atau `pg_dump` melalui koneksi resmi sesuai dokumentasi. Untuk CLI, review cakupan `--role-only`, schema default, `--data-only`, filter schema dan migration history. Jangan menyalin contoh password literal/connection string ke shell history. Lihat [Backup and Restore using the CLI](https://supabase.com/docs/guides/platform/migrating-within-supabase/backup-restore); operator memilih exact command setelah version/target review. Tidak menjalankan restore ke production yang sedang aktif.
4. Encrypt salinan SQL/manifest segera di storage yang aman; SQL dump dapat memuat data pribadi, password verifier atau role metadata. Hindari plaintext di shared/download folder, CI artifact dan backup OS tak terkontrol. Gunakan alat enkripsi terpercaya yang telah diuji, misalnya encrypted volume yang sudah tersedia atau `age` (opsional, setelah audit). Tidak mengharuskan library baru dalam APK. Verifikasi integritas ciphertext; hapus temporary plaintext sesuai kemampuan storage, jangan menjanjikan secure erase absolut pada SSD.
5. Restore ke RECOVERY disposable yang terisolasi, cek schema, ownership, grants, RLS, event uniqueness, akun A/B, auth/session, stale client dan backup manifest. Backup sukses hanya setelah restore drill relevan lulus. Jaga production tidak dapat menerima traffic dari target recovery.

### 7.4 Retention dan cleanup register

| Dataset | Retensi baseline | Cleanup / pengecualian |
|---|---|---|
| Histori bisnis, event ledger, canonical hash | Selama akun/data diperlukan | Hapus melalui authorized deletion; jangan TTL uniqueness untuk event masih relevan |
| Koordinat mentah | Hanya sementara dalam sesi aktif; tidak ada histori route MVP | Buang ketika tidak dibutuhkan; tidak dikirim cloud/log/backup |
| Checkpoint | Selama sesi/pemulihan belum tuntas | Setelah finalization commit dan recovery aman; jangan hapus pending |
| Pending/held outbox | Hingga committed, review atau keputusan pengguna yang sah | Tidak auto-delete karena umur/gagal sync |
| Completed outbox | 30 hari setelah reconcile (usulan) | Boleh prune hanya bila ledger/receipt/immutable ID dan data bisnis cukup untuk dedup serta audit; verifikasi restore |
| Request receipt lengkap | 30 hari (SECURITY baseline) | Preserve event ID/hash/result metadata selama bisnis memerlukannya; cleanup tidak boleh menjadikan retry lama event baru |
| Quota buckets | Maksimum 48 jam baseline | Cleanup bounded, UTC DB time, jangan hapus bucket aktif |
| Log aplikasi security | 14 hari baseline | Provider log mengikuti tier; bukti insiden minimum dengan akses ketat dan alasan retensi |
| Data uji akademik | Paling lambat 30 hari setelah penilaian, setelah bukti diperlukan tersedia | Hapus test accounts/data; simpan report sanitized |
| Backup bergilir | 4 mingguan + 3 bulanan sebagai default | Hapus salinan kedaluwarsa setelah validasi salinan yang masih diperlukan, hormati deletion dan ketentuan retensi |
| CI reports | 7 hari default untuk job rutin, 30 hari untuk evidence rilis yang disanitasi (usulan) | Simpan bukti rilis penting offline bila perlu; tidak ada token/data asli |

Cleanup memakai maintenance command owner atau pekerjaan lokal bounded yang disetujui; tidak memerlukan cron berbayar. Lakukan dry-run count + selection predicate, batch kecil, catat jumlah, uji batas tanggal, backup yang sesuai jika perlu. Jangan gunakan `TRUNCATE`, full reset atau wildcard deletion untuk cleanup. Periksa data yang masih referenced. Catat retensi provider aktual dan pengecualian insiden; jangan mengklaim seluruh salinan langsung terhapus jika masih berada di backup/provider logs. Retensi bukan izin menyimpan data di luar tujuan PRD.

## 8. Disaster recovery dan portability

### 8.1 Matriks skenario

| Skenario | Prioritas pemulihan | Recovery path |
|---|---|---|
| App process death / reboot | Data final utuh, checkpoint aktif jujur | Room recovery, no synthetic segment, U35/N09 |
| App update gagal | Pertahankan data dan key | Fix release dengan signature sama; migration test, jangan uninstall sembarang |
| Device hilang/rusak | Cabut sesi dan pulihkan histori | Revoke, login perangkat baru, cloud sync + backup portable, source transfer terotorisasi |
| Keystore invalidated | Lindungi token/data | Reauth atau portable backup; tidak mengganti key diam-diam lalu hapus DB |
| Cloud pause/limit | Lokal terus berjalan | §6 resume + reconcile; no fake keep-alive |
| DB rusak / migration salah | Cegah mutasi baru | Freeze cloud, preserve evidence, restore target terpisah atau forward fix |
| Provider ditutup/berubah harga | Portabilitas dan kendali biaya | Backup, pilih target yang disetujui, validasi auth/roles/ledger, signed config update |
| Akun dihapus | Jangan resurrect | Deletion ledger/status dan filter backup; tidak pulihkan akun lama tanpa review dan dasar sah |
| Signing key hilang/bocor | Integrity update | §10.4; restore data/strategi distribusi sah, bukan sideload APK palsu |

### 8.2 Restore cloud runbook

Tetapkan incident/maintenance ID, owner, last known good commit dan snapshot. Bekukan mutasi server dengan jalur maintenance yang fail closed; aplikasi dapat tetap merekam lokal. Catat titik cut-off dan high watermark. Pilih backup valid dan ukur RPO yang mungkin terlewat. Jangan mengembalikan backup lama langsung menimpa cloud sehat; lakukan restore ke target baru/terisolasi, version/extension compatibility, reconfigure Auth, secrets, private schema/RLS, roles dan functions. Jangan mengaktifkan business API sebelum semua kontrol tersedia.

Validasi: jumlah dan relasi kendaraan/anchor/cycle/trip/service/adjustment, event ID/hash uniqueness, terminal deletion status, receipt semantics, no cross-owner, session revocation, fresh-auth proof, quota atomic dan snapshot membership. PostgreSQL integrity check saja tidak cukup. Jalankan DR02–DR10 dan regression yang terdampak pada target yang diizinkan. Pastikan tidak mengekspor session/kredensial lama tanpa review; provisioning ulang mungkin diperlukan. Jika owner identity berubah, gunakan approved mapping dan migration report, jangan reassign berdasarkan email saja.

Saat cutover, dokumentasikan endpoint/issuer/project ref, schema/API version dan client upgrade compatibility. Distribusikan APK baru yang ditandatangani bila build config berubah. Jangan membuat APK menerima URL arbitrary dari pengguna. Pastikan target lama berhenti menerima mutasi sebelum target baru dibuka; hindari split brain. Review semua pending event termasuk yang sudah commit setelah backup. Reconcile dengan canonical hash/ID dan bukti yang tersedia. Jika ledger backup tidak mencakup commit yang pernah terjadi dan tidak ada bukti independen, tahan kasus ambigu untuk review panel fisik; jangan re-upload semua histori atau menyatakan zero loss. Ukur RPO/RTO aktual, minta approval owner, baru reopen. Simpan laporan tanpa data sensitif.

### 8.3 Exit plan tanpa vendor lock-in

Portabilitas dasar: SQL migrations + portable JSON/CSV + encrypted backup + source code serverless dan OpenAPI, seluruhnya milik owner sesuai lisensi. Pemindahan Supabase ke deployment PostgreSQL/Auth lain tidak otomatis: issuer, account ID, refresh/MFA, provider-specific privileges, session check dan Deno runtime perlu diganti/diuji melalui ADR, bukan sekadar mengubah URL. Gunakan one active backend; tidak membangun multi-cloud sekarang. Jika tidak ada opsi Rp0 yang layak, mode lokal bagi akun sebelumnya tetap menjadi fallback sementara. Full local-only mode tanpa cloud identity memerlukan perubahan PRD dan migrasi yang menjaga akses sah, tidak boleh dijadikan bypass autentikasi. Pemulihan pada perangkat baru tanpa jaringan/identity provider tidak dijanjikan oleh MVP.

## 9. Observability, incident detection dan privacy

Tidak ada external analytics wajib. Gunakan dashboard Supabase/GitHub, laporan lokal dan log allowlist SECURITY §9. Minimal fields: timestamp UTC, environment, app/API version, opaque request_id, endpoint class, status, safe error code, latency bucket, quota outcome, count metadata. Tidak ada raw coordinate, token, password, MFA, request body/notes, backup key, full IP rutin atau SQL stack trace sensitif. Provider bisa memiliki retensi berbeda; dokumentasikan bukan menyatakan zero logs. Pseudonym masih dapat menjadi data pribadi; akses operator dibatasi. Log security aplikasi baseline 14 hari, jangan menghabiskan database untuk mengejar retensi jika tier tidak mendukung log retention yang sama; gunakan evidence minimal lokal terenkripsi bila diperlukan.

| Indikator | Pemicu baseline (evaluasi) | Tindakan |
|---|---|---|
| Quota | 70/85/95% seperti §2 | Review, degrade, suspend cloud jika disetujui |
| 401/403 atau 404 tidak biasa | Lonjakan terhadap baseline/keluhan berulang | Cek auth, security log, revoke sesi bila perlu |
| 409 | Konflik meningkat atau event mismatch | Review ledger, version, anchor/source; tidak silent overwrite |
| 429/503 | Berulang atau backlog terus tumbuh | Cek provider/quota, backoff, freeze mutasi jika perlu |
| 5xx / latency | N05 meleset pada benchmark; error berulang saat smoke | Bedakan cold start, pool contention, auth dan jaringan |
| Cross-owner / secret leak | Satu kejadian terkonfirmasi atau indikasi kuat | SEV-0, suspend affected operations, rotate/review |
| Data hilang/duplikasi | Satu kejadian yang tidak bisa dijelaskan | SEV-0, freeze writes, preserve ledger |
| Backup gagal | Satu jadwal terlewat/gagal verifikasi | Buat ulang, jangan overwrite valid backup; tandai RPO meningkat |

Tidak ada target alert real-time 24/7 atau paging enterprise. Owner review dashboard mingguan dan sebelum/sesudah release; jika insiden, cek selama proses pemulihan. Jadwal ini bukan otomasi yang sudah dibuat. Jika notifikasi usage bawaan tersedia tanpa biaya, owner boleh mengaktifkannya setelah verifikasi. Aplikasi tidak mengirim telemetry hanya untuk monitoring quota.

## 10. APK signing, distribusi privat dan update

### 10.1 Jalur distribusi Rp0 di Indonesia

Android Developer Verification mulai diberlakukan pada 30 September 2026 untuk wilayah awal termasuk Indonesia, dengan rincian enforcement bergantung perangkat bersertifikasi dan jalur distribusi. Dokumentasi resmi limited distribution menyediakan pilihan tanpa biaya bagi penggunaan kecil/personal, hingga 50 perangkat spesifik menurut FAQ saat diperiksa. LAJU menggunakan jalur ini sebagai kandidat default jika sesuai kondisi pemilik. Jangan menyamakan APK privat dengan otomatis bebas ketentuan. Verifikasi aktual Android Developer Console, package registration, signing ownership, eligibility, kuota perangkat dan pengalaman instalasi pada perangkat target sebelum release; jika berubah, owner menilai ulang tanpa melakukan bypass. Ini bukan status registrasi LAJU dan bukan jaminan gratis untuk publikasi luas. Play Store bukan syarat MVP. Rujukan §15.

### 10.2 Signing key custody

- Owner membuat release key melalui Android Studio atau tool resmi dengan algoritma yang sesuai Android signing baseline; package ID stabil dan tidak memakai debug key upstream. Verifikasi bahwa package tidak bertabrakan dan memang dimiliki owner. `versionCode` naik monoton untuk update biasa; `versionName` memberi versi manusia.
- Simpan keystore + alias/password secara terpisah dan terenkripsi, dua salinan yang telah diuji dapat dibuka. Catat certificate SHA-256 fingerprint pada release register; fingerprint bukan private key. Jangan taruh keystore, signing properties atau password di repo/CI artifact/cloud drive publik/AI prompt. Backup aplikasi tidak memuat signing key.
- Gunakan owner-operated signing lokal; jangan memberi production key kepada coding agent. CI membangun debug/unsigned artifact yang sesuai pipeline, release signed non-debuggable dihasilkan pada workstation tepercaya dari commit yang direview. Jangan mengklaim reproducible byte-identical build tanpa bukti. Catat SDK/build-tools/JDK, dependency lock, commit dan hash artifact.

### 10.3 Release build checklist

```powershell
# contoh; sesuaikan task dan lokasi aktual proyek yang telah diverifikasi
.\gradlew.bat assembleRelease
# jalankan apksigner dari Android SDK Build Tools yang dipin
apksigner verify --verbose --print-certs <SIGNED_RELEASE.apk>
Get-FileHash -Algorithm SHA256 -LiteralPath <SIGNED_RELEASE.apk>
```

`assembleRelease` belum tentu menghasilkan APK signed bila signing config belum ada. Gunakan jalur signing resmi dan owner, jangan memasukkan password ke command history. `apksigner` hanya contoh perintah verifikasi; cek manifest merged, `debuggable=false`, R8 rules/hasil shrinking, exported component, backup exclusions, TLS release, permission lokasi, no debug/mock/test fixture, no server secret. Uji pada perangkat clean install dan upgrade dari versi sebelumnya dengan package/signature sama. MobSF/OSV/Gitleaks/ZAP local sesuai TESTING/SECURITY; jangan upload APK privat ke scanner publik tanpa approval. Uji first login, offline tracking, reconcile, reminder, restore, deletion dan supported Android versions.

Distribusikan signed APK hanya melalui lokasi yang dikendalikan owner; sertakan versi, release notes, checksum SHA-256, signing fingerprint dan verified package ID lewat channel tepercaya. Private GitHub release opsional apabila akses/kuota sesuai; jangan membuat repo publik untuk memudahkan distribusi. Pengguna membandingkan checksum dan sumber; tidak diminta menonaktifkan perlindungan Android. Tidak ada self-updater yang download/execute binary secara diam-diam. Jika update manual, tampilkan instruksi backup dan expected data migration; jangan mendorong uninstall/reinstall sebagai default.

### 10.4 Rollback dan key incident

Rollback APK berbeda dengan rollback server. Android biasanya tidak menerima versi lebih rendah; Room downgrade dapat kehilangan data. Prefer forward-fix dengan versionCode lebih tinggi, signature sama, migration kompatibel. Jangan enable destructive migration untuk memudahkan downgrade. Jika rollback server, pastikan schema kompatibel dan ledger tetap utuh; jika tidak, lakukan forward-fix yang ditest. Freeze affected cloud operations bila perlu, local core tetap tersedia sesuai PRD. Jangan menghapus DB untuk mengembalikan versi UI.

Kehilangan signing key dapat membuat update biasa untuk package yang sama tidak mungkin. Jika bocor, hentikan distribusi dan review status verification/signing; jangan sekadar membuat key baru dan memaksa update tidak sah. Android key rotation/migration bergantung signing scheme, OS, akses key lama dan jalur distribusi; operator mengikuti prosedur resmi yang berlaku serta menguji perangkat target. Jika harus package baru, lakukan approved portable data/identity migration dan komunikasi eksplisit, bukan uninstall tanpa backup. Catat dampak ke perangkat lama dan jangan menjanjikan recovery universal.

## 11. CI/CD, dependency lifecycle dan maintenance cadence

GitHub Actions adalah quality gate, bukan deployment permission. Gunakan private repo, `permissions: contents: read` default, pin action/lockfile, review supply chain, no production secrets di PR, no `pull_request_target` yang menjalankan untrusted PR code. Branch protection/required check jika plan mendukung; jika tidak, owner menjalankan review manual yang terdokumentasi. Self-hosted runner opsional hanya jika operator memahami isolasi; jangan menjalankan PR untrusted pada workstation yang memiliki production key. Local Windows build/test menjadi fallback tanpa cloud CI. Jangan menonaktifkan test untuk menjaga kuota.

| Cadence | Pekerjaan | Hasil |
|---|---|---|
| Setiap perubahan | Unit/lint/affected regression, secret/dependency check, diff review | Bukti sesuai TESTING |
| Mingguan | Quota, error, backup, pending sync, security advisories | Operations log; tindakan bila threshold tercapai |
| Bulanan | Review dependency dan lisensi, platform policy, rotate bila ada alasan, audit akses | Patch plan, lockfile diff, review RLS/role jika berubah |
| Triwulanan | Restore drill, signing key recovery check, account/MFA recovery review, disk/backup retention | RPO/RTO aktual, DR evidence |
| Sebelum setiap release | Full relevant P0, hosted smoke, APK audit, physical benchmark, migration and rollback plan | Owner approval atau NO-GO |
| Saat incident/advisory kritis | Containment + patch prioritas; verifikasi dampak dependency aktual | Incident record, reviewed forward fix |

Dependency update: identifikasi versi terpasang dan affected component, advisory/maintainer provenance, license, patch availability. Lakukan update terkecil yang memitigasi masalah, uji compile/functional/security/migration dan benchmark bila tracking/UI terdampak. Jangan upgrade semua library ke terbaru sekaligus. Patch critical/high ditinjau segera saat diketahui; target triase dalam 24 jam pada jam operasional pemilik (usulan, bukan SLA). Jika belum dapat dimitigasi, block release/disable affected cloud route sesuai SECURITY. Jangan menyatakan scanner hijau berarti aman. Dokumentasikan exception yang dibolehkan SECURITY dan owner approval; tanpa silent suppressions.

## 12. Incident response — runbook operasional

| Severity | Contoh | Prioritas |
|---|---|---|
| SEV-0 | Cross-owner access, signing/admin key leak, ledger corruption, data loss kritis | Hentikan operasi terdampak segera setelah diketahui; no release |
| SEV-1 | Abuse menghabiskan kuota, auth outage, DB migration gagal, kehilangan backup utama | Degrade/freeze cloud, preserve data, recovery terukur |
| SEV-2 | Bug non-critical, UI issue, retry lambat, report rutin | Triage, patch terencana |

Tidak ada coverage 24/7; waktu respons dimulai saat operator mengetahui insiden. Jangan menggunakan AI untuk melakukan serangan balasan atau mengeksplorasi sistem pihak lain. Langkah umum:

1. **Detect & classify:** catat incident_id, waktu UTC, versi, endpoint class, scope dan bukti minimum; bedakan dugaan vs konfirmasi.
2. **Contain:** suspend affected endpoint/role atau revoke sesi/key, bila diperlukan freeze cloud mutasi. Pertahankan local recording/outbox bila aman. Jangan menghapus ledger atau langsung rollback tanpa memahami migration.
3. **Preserve:** amankan sanitized logs, relevant commit, DB metadata, event ID/hash dan evidence; hindari raw payload, credentials atau data lain yang tidak perlu. Simpan backup sesuai kewenangan.
4. **Eradicate:** patch penyebab, rotate compromised secret, audit privilege, update lockfile/config, cek persistence/replay. Untuk APK/secret leak, menghapus dari Git terbaru tidak mencabut credential yang sudah bocor.
5. **Recover:** uji affected ST/U/DR/TE, A/B access isolation, session/revoke, rollback/reconcile; restore jika perlu. Owner menyetujui reopen setelah gate lulus. Jangan menutup insiden hanya karena app dapat login kembali.
6. **Communicate & learn:** beri informasi yang jujur kepada pengguna terdampak, tindakan pemulihan dan batas bukti. Evaluasi kewajiban privasi/hukum yang berlaku bila ada insiden data; dokumen ini tidak menyatakan kepatuhan hukum otomatis. Tulis corrective actions, penanggung jawab, dan regression test.

### 12.1 Playbook spesifik

**API abuse:** lihat pola gateway/function invocations, egress, quota DB dan session account; jangan mengandalkan IP saja. Rate limit di server, revoke akun compromised, kurangi reads non-esensial, suspend route sementara atas approval. Provider traffic tetap dapat menghabiskan free quota sebelum business guard. Jangan menambah layanan berbayar tanpa izin atau menurunkan RLS/auth untuk menghemat biaya. Reopen setelah smoke dan quota review.

**Data corruption/duplicate distance:** freeze write kendaraan/akun terdampak bila dapat dilakukan aman; simpan event IDs, hashes, receipt, anchor/cycle/seq dan snapshot. Reproduce dengan fixture, U17/U19/U40/U45/U52; perbaikan melalui reviewed transaction atau correction audit sesuai PRD, bukan UPDATE odometer langsung tanpa alasan/trace. Jangan mengubah histori immutable. Reconcile client yang masih memiliki pending event.

**Credential leak:** identifikasi key scope (APK public identifier berbeda dari secret), revoke/rotate runtime DB credential dan provider token sesuai blast radius; periksa akses log dan CI. Pastikan role lama tidak dapat digunakan, secret baru tidak bocor, uji session/account A/B. Signing key incident mengikuti §10.4. Jangan meminta pengguna mengirim OTP/password ke operator.

## 13. Account deletion, data removal dan offboarding

PRD F13/U50, ARCHITECTURE §8 dan SECURITY §11 mengatur deletion. Local wipe dan cloud deletion berbeda. Pengguna bisa meminta penghapusan secara eksplisit; bila offline, tampilkan pending atau lakukan local wipe dengan konfirmasi dan keputusan atas pending outbox/backup, tidak menyatakan cloud telah dihapus. Fresh proof online dan stable deletion_id wajib sebelum cloud mutation; tidak mempercayai field dari client.

Urutan cloud: (1) authorize owner + fresh auth/aal2 bila wajib; (2) atomically mark DELETING dan durable job/status; (3) block seluruh business mutation segera, recheck account lock sebelum commit; (4) hapus data terkait, grants/storage jika ada melalui admin path terpisah; (5) verifikasi pre-final completion yang bisa dilaporkan, lalu hapus Auth identity terakhir; (6) catat bukti operator minimal dan aman, cegah old outbox resurrect. Resume idempotent bila terjadi gangguan; jangan membuka kembali account DELETING karena retry gagal. Jika polling tidak mungkin setelah identity dihapus, jangan menyimpulkan sukses dari 401; gunakan verified pre-final status dan konfirmasi owner yang disetujui. Tidak ada remote wipe yang dijamin saat offline.

**Prosedur operator (ADR-0002, migrasi `20261215000000_account_purge.sql`).** Jalankan dengan role operator (superuser/BYPASSRLS), bukan `laju_runtime`, dan jangan pakai service role untuk CRUD bisnis:
1. `select * from laju_private.purge_pending_account_deletions(10);` (atau `purge_deleting_account('<owner uuid>')`) → status `DATA_PURGED`. Aman diulang.
2. Hapus Auth identity lewat Supabase Dashboard/Admin API.
3. `select * from laju_private.confirm_account_deletion('<owner uuid>');` → `CONFIRMED`. Catat hanya `deletion_id`, waktu, dan hasil sebagai bukti; jangan catat email.
Tombstone akun (UUID + status) sengaja disimpan agar token lama tetap ditolak dan penyelesaian dapat dibuktikan.

**Deletion dan backup:** beritahu pemilik bahwa backup/user export yang tersimpan di luar aplikasi tidak otomatis hilang. Identifikasi salinan operator yang berisi data dihapus, batasi akses dan tangani sesuai kebijakan serta kewajiban yang berlaku; jangan menyimpan salinan baru yang tidak perlu. Jika immutable/rotating backup tidak dapat menghapus per-record langsung, catat batas retensi aktual, buat deletion exclusion register minimal dengan akses terbatas dan prosedur restore yang memastikan data/identity dihapus tidak kembali aktif. Jangan memulihkan backup lama tanpa menerapkan deletion status setelah snapshot dan memverifikasi data tidak kembali tersedia. Retensi register dan detail provider harus disetujui sebelum rilis, bukan penyimpanan identitas permanen tanpa dasar. Akun baru dengan email sama tetap subject baru, restore lama tidak otomatis dipindahkan.

Offboarding project: backup yang diizinkan, ekspor data kepada owner, freeze cloud, batalkan akses collaborator/credential, pastikan tidak ada penggunaan berbayar, konfirmasi penghentian provider hanya setelah backup valid dan owner approval. Jangan menghapus project/akun GitHub atau signing key hanya karena aplikasi tidak lagi dikembangkan.

## 14. Operational acceptance gates dan evidence templates

Register berikut adalah checklist operasi pelengkap, bukan perubahan terhadap 189 kriteria TESTING. Semua item **NOT_RUN** pada saat dokumen dibuat. Referensi ID digunakan untuk membuktikan gate yang sudah ada; tidak menghitung duplikat sebagai pengujian baru yang independen.

| ID | Gate | Bukti lulus | Referensi |
|---|---|---|---|
| OP01 | Free plan | Screenshot/record sanitized quota & billing, no required payment/add-on | N12, GATE-0/5 |
| OP02 | Env separation | Project refs, local fixture, no prod secret in CI/debug | GATE-0/3, U47/U48 |
| OP03 | Auth provisioning | Closed signup, MFA, recovery route tested | U01/U51/U54 |
| OP04 | DB deploy | Reviewed migration, restricted role, RLS/pool tests A/B | U01–U03, N08 |
| OP05 | Quota degradation | Offline core, backoff, reconcile under 429/503/pause | N12, U40–U42 |
| OP06 | Backup application | Wrong key/tamper rejected; clean device and double import verified | N14, U44, DR01–DR08 |
| OP07 | Backup operator | Consistent snapshot, encrypted separate copy, restore drill | DR02/DR10, N14 |
| OP08 | Retention cleanup | Pending/ledger not lost, old retry still dedup, no raw GPS | U17/U19/U33, N08 |
| OP09 | APK distribution | Current policy/registration verified, package/signature/version/checksum | U47, N13 |
| OP10 | Update safety | Clean install, old→new migration, backward compatible or version gate | DR10, N09 |
| OP11 | Security incident drill | Simulated revoke/contain/reopen with preserved outbox and evidence | U51, SG gates |
| OP12 | Deletion | Durable workflow, backup restore exclusion, no resurrection | U50, DR09 |
| OP13 | Recovery access | Operator MFA, key custody, fresh proof and recovery tested | U54, DR07 |
| OP14 | Release approval | Applicable P0 PASS and all mandatory gates closed, owner approval | GATE-5/R5, N01–N14 |

Do not mark PASS from reading this document. `PROTOTYPE` allowed only per ROADMAP with known limitations and no claim of production-ready. `MVP_PRIVATE` requires OP applicable evidence + all applicable P0 gates from TESTING/SECURITY/PRD. `NO-GO` if missing evidence blocks release, high/critical finding unresolved, data corruption/leak, auth recovery unproven, deployment cost risk or distribution eligibility unclear. Approval does not waive mandatory security requirements.

### 14.1 Required registers (create only during actual implementation)

Suggested paths under approved repository structure; don't create empty duplicates now. All entries omit passwords, tokens, private coordinates, real email and actual backup content.

```yaml
# release-evidence template (example only, all values pending)
release_id: PENDING
commit_sha: PENDING
app_version: PENDING
version_code: PENDING
api_schema_version: PENDING
migration_head: PENDING
package_id: PENDING
apk_sha256: PENDING
signing_certificate_sha256: PENDING
verified_android_devices: []
provider_plan_and_date: PENDING
backup_restore_evidence: PENDING
applicable_test_evidence: []
open_blockers: []
status: NOT_RUN
owner_approval: PENDING
```

```yaml
# weekly operations review template
review_at_utc: PENDING
project_ref_alias: PENDING
quota:
  database_bytes: null
  edge_invocations_period: null
  uncached_egress_bytes: null
  auth_mau: null
  ci_included_compute_consumed: null
last_valid_backup_at: PENDING
last_restore_drill_at: PENDING
measured_rpo: null
measured_rto: null
pending_incidents: []
retention_cleanup_review: PENDING
next_action: PENDING
```

Incident register: incident_id, detected_at UTC, confirmed/ suspected, severity, affected version/scope, containment, sanitized evidence, change/ADR, recovery result, applicable test IDs, owner approval, follow-up. Backup manifest: backup_id, type, created_at, schema/app version, source alias, encrypted file SHA-256, measured size, separate copy verified, restore status/date; no credentials. Configuration register: environment, public identifiers, owner of each secret (never value), last rotation date, expiry/trigger, permission scope. Keep private data in owner-controlled encrypted storage, not repo artifact. Records created at implementation, not fictitious receipts.

## 15. Referensi resmi, open decisions dan handoff

External source snapshot (14 Desember 2026; verify at provisioning and release):

- [Supabase Pricing](https://supabase.com/pricing) — free quota dan plan; [database-only cost](https://supabase.com/kb/faqs/platform/database-only-cost) — project count; [egress FAQ](https://supabase.com/kb/faqs/platform/egress-cost) — cached/uncached allowance; [Edge Functions pricing](https://supabase.com/docs/guides/functions/pricing) — invocation allowance.
- [Free project pausing](https://supabase.com/docs/guides/platform/free-project-pausing) — activity policy dan restore window; [Free plan backups](https://supabase.com/kb/faqs/platform/free-plan-backups) — manual backup; [Database backups](https://supabase.com/docs/guides/platform/backups) — logical export recommendation; [Backup/Restore CLI](https://supabase.com/docs/guides/platform/migrating-within-supabase/backup-restore) dan [CLI Reference](https://supabase.com/docs/reference/cli/introduction) — scope, commands, configuration limitations.
- [Supabase production checklist](https://supabase.com/docs/guides/deployment/going-into-prod) — production setup constraints; detail JWT/SMTP/RLS mengikuti referensi SECURITY dan ARCHITECTURE yang wajib dicek lagi saat implementasi.
- [GitHub Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions) — current included compute allowance, metering dan storage. Catat perubahan dari istilah historis 2.000 menit menjadi allowance $12 yang ekuivalen hanya pada tarif runner Linux 2-core saat ini; dashboard akun adalah bukti final.
- [Android developer verification — limited distribution](https://developer.android.com/developer-verification/guides/limited-distribution), [FAQ](https://developer.android.com/developer-verification/guides/faq), [Android Developers overview](https://developer.android.com/developer-verification) — applicability Indonesia, package registration, private distribution options; [Android app signing](https://developer.android.com/studio/publish/app-signing) dan [apksigner](https://developer.android.com/tools/apksigner) — referensi prosedur implementasi signing yang harus diikuti sesuai versi SDK.

| Open decision | Penutupan / bukti |
|---|---|
| Actual project ref, region, billing settings, limits, provider log retention | R0 setup oleh owner; OP01/OP02 |
| Package ID, actual signing material, private verification eligibility/device list | R0 review dan R5 install/update; OP09/OP13 |
| SMTP dan account/MFA recovery, online revocation & fresh proof | R3 hosted tests; OP03/OP13, U51/U54 |
| Cloud restore identity and deletion exclusion, consistent export coverage | R4/R5 restore drill, OP07/OP12, DR02–DR10 |
| Backup cap 16 MiB, passphrase UTF-8 interop, KDF latency, retention & RPO/RTO | R4 benchmark dan owner review, OP06/OP07 |
| Actual usage, retry tuning, maintenance schedule dan access ownership | R3/R5 measurement, OP05/OP08 |
| Version compatibility, device OS baseline, upstream codebase | R0 audit dan R5 verification; REFERENCES/TESTING |

**Handoff:** dengan OPERATIONS.md, sepuluh dokumen V3 tersedia sebagai blueprint. Pernyataan 'OPERATIONS pending' dalam AGENTS §14 dan ROADMAP merupakan snapshot historis saat dokumen tersebut dibuat, bukan instruksi untuk membuat ulang dokumen; tidak ada perubahan scope atau codebase karena penyelesaian ini. Letakkan AGENTS.md di root dan sembilan dokumen lainnya di `docs/` pada repository target yang sebenarnya; jangan memindahkan file di repo tanpa memeriksa struktur aktual. Mulai R0.1 sesuai ROADMAP/AGENTS: audit kandidat upstream dan lingkungan lokal, bukan langsung deploy, tidak memulai seluruh modul sekaligus. Catat ADR, evidence dan status gate. Rilis bukan tahap yang telah selesai hanya karena dokumentasi lengkap.

**Batas bukti:** dokumen ini disusun dari sembilan Markdown V3 yang tersedia serta dokumentasi publik yang disebutkan. Policy interval backup, retention completed outbox/CI, retry, severity, RPO/RTO dan checklist OP adalah usulan baru untuk menutup gap operasi. Tidak ada akses ke dashboard akun pengguna, tidak ada provisioning, signing, restore drill, audit source code aktual, atau test fisik. Semua kondisi ini harus diverifikasi sebelum klaim MVP siap dipakai. Anggaran Rp0 adalah target dalam batas free tier dan jalur distribusi yang memenuhi ketentuan; bukan jaminan availability, keamanan absolut atau free tier selamanya.
