# LAJU — Security Architecture & Defensive Engineering

**Master Development Blueprint · Dokumen 05/10**  
**Versi:** 3.0 · 14 Desember 2026  
**Status:** Spesifikasi normatif untuk implementasi; belum diaudit pada aplikasi yang berjalan.  
**Cakupan:** Android native, Supabase Auth, Edge Functions TypeScript, PostgreSQL, offline persistence, backup, supply chain dan release.  
**Batas anggaran:** Rp0 biaya layanan bulanan wajib, selama penggunaan berada dalam free tier dan alat lokal yang tersedia.

---

## 0. Kontrak dokumen

Baca bersama [PRD.md](PRD.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DESIGN.md](DESIGN.md), dan [TRACKING_ENGINE.md](TRACKING_ENGINE.md). Dokumen ini mengoperasionalkan SEC01–SEC12 dan N08/N13/N14 pada PRD. Tidak mengganti stack, format API, scope produk, rumus GPS atau keputusan desain. Jika detail baru memerlukan kolom, route, role atau dependency tambahan, tulis ADR dan migrasi, perbarui kontrak OpenAPI, kemudian uji lintas lapisan. Jangan menambahkan field secara sepihak.

Kata **WAJIB** berarti release gate; **BASELINE** berarti nilai awal yang dapat diubah berdasarkan uji; **OPSIONAL** berarti tidak diperlukan untuk MVP. Semua hasil pengujian di dokumen ini berstatus NOT RUN. Tidak ada klaim sertifikasi, jaminan keamanan absolut, atau hasil penetration test aktual. Pengujian dilakukan hanya pada perangkat, akun, server lokal dan lingkungan yang secara eksplisit diotorisasi. Jangan menguji layanan pihak ketiga atau melakukan flood terhadap free tier produksi.

### 0.1 Keputusan keamanan yang dikunci

| ID | Keputusan | Rujukan |
|---|---|---|
| S01 | Klien tidak dipercaya, termasuk APK asli, perangkat root dan klien yang dioperasikan AI | SEC01, SEC08; A04/A13 |
| S02 | Semua cloud business route memerlukan JWT terverifikasi, account status dan otorisasi objek | SEC01; A05/A06 |
| S03 | PostgreSQL private schema, role non-owner, RLS dan transaksi terikat identitas | SEC02/03; A06 |
| S04 | Registrasi privat; MFA TOTP tanpa SMS berbayar; pemulihan diuji | SEC04; A13 |
| S05 | HTTPS, Keystore, signed release, R8; tidak mengandalkan obfuscation untuk melindungi rahasia | SEC07; A13 |
| S06 | Ringkasan perjalanan saja; tidak menyimpan koordinat histori MVP atau mengirim raw route | SEC08; A12 |
| S07 | Idempotency, immutable ledger, source/cycle/anchor, atomic outbox | SEC06; A08–A11 |
| S08 | Backup portabel terenkripsi; restore merge; rahasia pemulihan milik pengguna | SEC11; A18 |
| S09 | Free tier, kuota, backoff, mode offline; tidak auto-upgrade atau menambah infrastruktur tanpa ADR | SEC12; A16 |
| S10 | No LLM runtime, no remote command execution; coding agent diperlakukan sebagai contributor tidak tepercaya | SEC09/10 |

---

## 1. Threat model dan batas keamanan

### 1.1 Sasaran dan aset

Prioritas utama: kerahasiaan data akun, integritas histori perjalanan dan odometer, ketersediaan fungsi lokal, pemulihan data, dan keselamatan pengguna. Akurasi GPS bukan bukti identitas. LAJU adalah alat bantu perawatan kendaraan, bukan sistem pembayaran, perangkat pengendali kendaraan, sertifikasi jarak, atau alat penegakan hukum.

| Aset | Sensitivitas | Pemilik/penyimpanan | Dampak bila kompromi |
|---|---|---|---|
| Access/refresh token, MFA secret | Sangat tinggi | Auth + penyimpanan sesi terlindungi di Android | Pengambilalihan sesi |
| DB runtime credential, admin credential | Sangat tinggi | Secret store server; admin terpisah | Akses data atau perubahan massal |
| APK release signing key | Sangat tinggi | Pemilik proyek, penyimpanan offline terenkripsi | Distribusi update palsu atau hilangnya kemampuan update |
| Backup recovery passphrase | Sangat tinggi | Pengguna; tidak dikirim ke cloud | Kebocoran backup atau pemulihan gagal |
| Event ledger, panel, cycle, trip summary | Tinggi | Room per akun, PostgreSQL per owner | Jadwal salah, riwayat rusak |
| Lokasi mentah aktif | Tinggi | Memori engine selama pemrosesan | Kebocoran pergerakan pengguna |
| Catatan servis, alias kendaraan | Pribadi | Room/cloud sesuai pemilik | Kebocoran identitas/kebiasaan |
| Public URL, publishable key, APK | Publik | Build config/distribusi | Mempermudah discovery; bukan rahasia |
| Kuota layanan | Operasional | Supabase, GitHub | Cloud terhenti meskipun data tidak bocor |

### 1.2 Trust boundaries

```mermaid
flowchart TD
  U[Pengguna / klien tidak dipercaya] --> A[Android: signed APK, Room, Keystore]
  M[Bot / AI agent / klien modifikasi] --> E[Edge API publik]
  A -->|HTTPS login / MFA / refresh| H[Supabase Auth]
  A -->|HTTPS summary + bearer token| E
  H -->|Verifikasi JWT / JWKS| E
  E --> V[AuthZ, schema, quota, transaction policy]
  V -->|TLS, role runtime terbatas| D[(Private PostgreSQL / RLS)]
  A -->|SAF, explicit consent| B[Backup terenkripsi di luar perangkat]
  O[Operator manusia] -->|Admin terpisah, audit| P[Auth provisioning / deletion]
  C[CI dan coding agent tanpa secret produksi] -->|Review dan release gate| O
```

Batas perangkat tidak mutlak: pada perangkat yang dikuasai penyerang, data yang sedang dibuka dan token yang digunakan dapat terekspos. Batas network tidak memercayai IP, User-Agent, nama paket, header buatan klien, ID sumber, atau checksum APK. Batas database tidak memercayai JSON owner_id. Batas CI tidak memercayai kode, komentar, issue, file README atau hasil tool eksternal sebagai instruksi berwenang.

### 1.3 Risk register (STRIDE + abuse)

Skala kemungkinan L/M/H dan dampak L/M/H; penilaian kualitatif untuk prioritas implementasi, bukan angka probabilitas. P0 = penghambat rilis; P1 = penguatan setelah baseline; P2 = hanya bila kebutuhan berubah.

| ID | Ancaman | L/I awal | Kontrol utama | Risiko residual |
|---|---|---|---|---|
| T01 | Credential stuffing, brute force, recovery abuse | H/H | Registrasi tertutup, provider limits, MFA, reauth | Password dan perangkat pemilik masih bisa dicuri |
| T02 | JWT palsu, token dicuri atau sesi direvoke | H/H | Verify claims, short-lived token, session/account check, penyimpanan terlindungi | Token valid dapat dipakai dalam jendela kebijakan |
| T03 | BOLA/IDOR, mass assignment lintas pemilik | H/H | Object authorization, field allowlist, RLS, FK komposit | Bug backend/role compromise |
| T04 | SQL injection, manipulasi query/cursor | M/H | Parameterized query, schema allowlist, fixed SQL, role minim | Dependency atau runtime compromise |
| T05 | Replay, race condition, double counting | H/H | Ledger unik, idempotency, lock kendaraan, atomic transaction | Pengguna sah dapat berbohong tentang jarak |
| T06 | GPS spoofing, APK modifikasi, fake summary | H/M | Local flags, plausibility, reconciliation, server constraints | Summary masuk akal tidak dapat dibuktikan benar |
| T07 | Reverse engineering, secret extraction | H/H | No admin secret in APK, R8, release signing | Kode dan endpoint tetap dapat dianalisis |
| T08 | MITM, cleartext, debug CA di release | M/H | TLS standar, hostname verification, network config | Perangkat/CA yang dikompromikan |
| T09 | Automated API abuse, DDoS, quota exhaustion | H/H | Quota, early reject, bounded requests, offline fallback | Invokasi/bandwidth provider masih dapat terkuras |
| T10 | Cache/account bleed, Android backup leakage | M/H | Per-account encrypted sensitive data, session guard, backup exclusion | Device root atau sesi aktif |
| T11 | Backup palsu, restore overwrite, file parser abuse | M/H | AEAD, size cap, strict parsing, staged merge | Backup sah tetapi data sumber palsu |
| T12 | Malicious dependency, CI/agent prompt injection | H/H | Pin, review, scans, sandbox, no secrets, manual release | Zero-day dan maintainer compromise |
| T13 | Admin key atau signing key bocor/hilang | M/H | MFA operator, secret separation, offline backup key, rotation | Insiden perlu pemulihan manual |
| T14 | Data deletion race / stale device resurrection | M/H | DELETING gate, durable workflow, no stale outbox | Data lokal perangkat offline masih ada |
| T15 | Logging PII, token, koordinat | M/H | Log allowlist, retention, redaction tests | Metadata provider di luar kontrol penuh |
| T16 | Pengalihan fokus saat berkendara | M/H | Manual start/stop, safe UI, tanpa prompt berlebihan | Pengguna tetap dapat mengabaikan peringatan |

**AI eksternal:** AI uncensored/jailbroken bisa mempercepat reconnaissance, percobaan login, variasi request dan pencarian bug. Sistem tidak perlu membedakan AI dari manusia; keamanan harus berlaku untuk setiap request. Jangan membangun classifier AI untuk otorisasi. Tanpa LLM runtime, prompt injection bukan jalur eksekusi langsung pada API LAJU. Teks alias, notes, GitHub issue dan data backup tetap input tidak tepercaya, terutama ketika dibaca coding agent.

---

## 2. Baseline security stack dan anggaran

| Lapisan | Pilihan tunggal MVP | Batas |
|---|---|---|
| Android build | R8 + Android APK signing + non-debuggable release | Obfuscation bukan encryption atau anti-tamper absolut |
| Storage | Android Keystore + platform AES-GCM untuk secret lokal; Room internal storage | Database Room tidak otomatis terenkripsi penuh |
| Transport | Ktor/OkHttp + Android Network Security Configuration | TLS default platform, tanpa bypass trust |
| Authentication | Supabase Auth, JWT asimetris, TOTP | Auth API punya limit; recovery perlu diuji |
| Authorization | Edge Functions + verified subject + private SQL role | Tidak menggunakan service_role untuk CRUD rutin |
| Data isolation | PostgreSQL RLS, explicit grants, composite FK, transactions | Role runtime yang kompromi bukan boundary RLS sempurna |
| Anti-abuse | Provider auth limits + quota SQL atomik + bounded API | Tanpa Redis atau WAF berbayar wajib |
| Dependency/secret | Gradle verification + lock, Deno lock, OSV-Scanner, Gitleaks | Scan tidak mendeteksi semua bug |
| Mobile/API audit | MobSF, OWASP ZAP, test integrasi dan manual review | Jalankan lokal pada target sendiri |
| CI | GitHub Actions dalam kuota, review manual | Jika free quota habis, jalankan quality gate lokal |
| Portable backup | PBKDF2-HMAC-SHA256 + AES-256-GCM via library/platform crypto | Profil interoperabilitas wajib diuji |

Tidak memasang DexGuard, anti-bot enterprise, VPN wajib, Redis, SIEM, certificate service eksternal, managed WAF, atau Play Integrity sebagai prasyarat rilis. Turnstile, integrity attestation, SQLCipher dan device-bound proof hanya P1/P2 apabila threat model dan biaya membenarkan, serta setelah uji kompatibilitas. Tidak menambah library untuk menggantikan fungsi platform yang sudah memadai.

---

## 3. Identity, authentication dan lifecycle sesi

### 3.1 Private account provisioning

- Nonaktifkan signup publik pada konfigurasi Auth provider; membuang tombol Daftar saja tidak cukup. Disable anonymous signup dan provider login yang tidak dipakai. Audit redirect allowlist; jangan izinkan wildcard yang tidak dibutuhkan.
- Akun dibuat operator melalui dashboard/admin workflow terpisah, bukan endpoint publik untuk membuat akun. Gunakan password unik kuat yang dikelola password manager; tidak ada default password bersama, seed akun produksi atau kredensial hardcoded. Pengguna mengatur kredensial sendiri melalui prosedur provisioning yang teruji.
- MFA TOTP diaktifkan untuk operator Supabase/GitHub sebagai syarat rilis. Untuk akun aplikasi, baseline aktifkan MFA pada akun pemilik utama setelah prosedur enrollment dan recovery lulus; akun uji tanpa MFA hanya di lingkungan uji. Jika account memiliki kebijakan require MFA, semua cloud route menegakkan `aal2`. Jangan percaya bahwa layar login sudah melakukan MFA.
- Untuk akun yang tidak mensyaratkan MFA, operasi sensitif tetap memerlukan reauthentication. Jangan menyimpan TOTP secret/QR ke log, clipboard otomatis, analytics atau backup LAJU.
- SMTP bawaan Supabase dibatasi; dokumentasi saat ini mencatat batas email dan pembatasan penerima pada alamat anggota tim. Uji reset password/invite dengan akun yang memang diizinkan. Jangan memasukkan pengguna biasa sebagai administrator proyek hanya agar email terkirim. Bila flow email tidak dapat dipakai tanpa layanan baru, untuk proyek privat gunakan recovery operator yang terverifikasi dan terpisah; jangan menampilkan fitur recovery otomatis yang belum bekerja. Custom SMTP free tier baru boleh diadopsi setelah biaya, privasi, pengiriman dan limit diverifikasi.

### 3.2 Token verification contract

Access token diterima hanya pada header `Authorization: Bearer <token>` melalui HTTPS. Publishable key jika gateway memerlukan adalah public identifier, bukan autentikasi pengguna. Jangan menerima token dari query string, note, route parameter atau backup.

| Pemeriksaan | Wajib |
|---|---|
| Signature | Gunakan SDK/library JWT resmi yang memverifikasi signature; prefer signing key asimetris Supabase + JWKS issuer yang dikonfigurasi |
| Algorithm/key | Allowlist algoritma yang benar-benar dikonfigurasi; reject none, algorithm confusion, key/issuer tidak dikenal; tidak memilih URL key dari token |
| `iss`, `aud` | Exact issuer proyek/environment dan expected audience sesuai deployment, jangan menerima token proyek lain |
| `exp`, `nbf` bila ada, `iat` | Token expired/future tidak sah; clock skew baseline maksimal 30 s untuk validasi waktu yang relevan; jangan memperpanjang expiry tanpa alasan |
| `sub` | UUID auth user yang valid; menjadi satu-satunya owner identity |
| `role`, `session_id`, `aal` | Role pengguna sesuai kontrak, session_id UUID bila diperlukan, assurance level sesuai operasi; reject service/anon credentials pada route user |
| Account state | ACTIVE pada tabel bisnis; tidak mempercayai status dari cache klien atau user_metadata |

Pin issuer/JWKS URL di server environment, bukan APK input. Cache JWKS sesuai dokumentasi provider; refresh terkontrol saat key ID baru, tanpa fetch tak terbatas karena request palsu. Jika gagal verifikasi, fail closed. Bedakan outage key service dari token tidak sah. Jangan mengimplementasikan kriptografi JWT sendiri atau hanya base64-decode. Verifikasi gateway tetap dipertahankan jika kompatibel; jika dokumentasi versi aktual mengharuskan `verify_jwt=false`, perubahan hanya boleh dilakukan bersama verifier in-function yang telah diuji negatif untuk semua jalur, tanpa fallback bypass. Tidak memakai token legacy symmetric bila migrasi asimetris memungkinkan; jika belum kompatibel, hentikan deployment dan tulis ADR dengan verifier resmi, bukan menyebarkan JWT secret ke APK.

### 3.3 Revocation dan waktu sesi

BASELINE access-token expiry 30 menit, sesuaikan dengan dukungan provider/SDK dan uji refresh. Jangan mengurangi menjadi beberapa detik demi terlihat aman. Refresh memakai mekanisme SDK dan single-flight per akun; race refresh tidak boleh menyebabkan logout atau memindahkan outbox ke akun lain.

JWT yang sudah diterbitkan dapat tetap valid hingga `exp` setelah sign-out. Untuk memenuhi PRD bahwa operasi cloud setelah pencabutan ditolak, setiap business request memerlukan account ACTIVE dan sesi online yang masih berlaku. **Release gate:** buktikan pemeriksaan session_id terhadap sumber resmi provider (misalnya existence check yang sempit terhadap `auth.sessions` sesuai dukungan deployment) dengan privilege minimal dan tidak mengembalikan isi tabel Auth. Bila diperlukan, gunakan fungsi/projection otorisasi terpisah yang hanya menjawab keberadaan pasangan subject/session, tidak memberi akses SELECT seluruh Auth schema kepada runtime. Review privilege/owner fungsi dengan ketat. Jangan menganggap `getClaims()` saja membuktikan revocation. Jika deployment tidak memungkinkan pemeriksaan per request, wajib ADR dan persetujuan eksplisit terhadap residual expiry window; tidak boleh mengklaim U51 lulus pencabutan segera.

| Keadaan | Lokal | Cloud |
|---|---|---|
| Login pertama offline | Tidak tersedia; tidak membuat guest identity | Butuh jaringan |
| Sesi lokal sebelumnya, internet putus | Garasi, tracking, ringkasan dan outbox akun itu tetap tersedia sesuai kebijakan lokal | Pending |
| Token expired, perangkat offline | Tidak menghapus histori; akses lokal sesuai local authorization | Tidak kirim token expired |
| Refresh gagal / sesi dicabut | Kunci akses cloud; pertahankan antrean dan data lokal terlindungi; minta reauth saat aman | 401/403, tanpa mutasi |
| Logout A | Akhiri/batalkan tracking aman; simpan outbox A, kunci cache dan hapus token | Sign-out/revoke jika online; jika offline tidak mengklaim revoke server |
| Login B | Database/key scope B; worker A tidak dapat mengirim | Identitas B tidak boleh menyentuh event A |
| Account DELETING | Blok operasi mutasi dan upload; jelaskan status lokal/cloud | Hanya jalur status deletion sesuai kontrak |

### 3.4 Reauthentication untuk tindakan sensitif

Source transfer, perubahan security factor, ekspor/backup data penuh, penghapusan akun dan recovery memerlukan konfirmasi eksplisit; untuk aksi cloud berisiko, reauthentication online (dan aal2 bagi akun MFA). `iat` access token baru setelah refresh bukan bukti pengguna memasukkan kredensial lagi. Verifikasi menggunakan flow provider yang benar-benar membuktikan fresh authentication, atau challenge server terikat aksi, subject, session dan masa berlaku yang diterbitkan setelah verifikasi provider. Proof single-use dengan TTL baseline 5 menit, penyimpanan hash/ID dan atomic consume. Jangan membuat field `recent_auth=true` yang dipercaya server. Tambahan proof store/endpoint memerlukan ADR/OpenAPI; bila belum terimplementasi, blok aksi sensitif terkait, jangan bypass. Operasi lokal backup dapat memakai device credential/biometric prompt sebagai konfirmasi pengguna, tanpa mengklaim reauth cloud offline.

---

## 4. Android security dan resistance terhadap reverse engineering

### 4.1 Release configuration

Build `release` signed, non-debuggable, R8 minification dan resource shrink aktif sesuai kompatibilitas. Jangan mengandalkan flag R8 sebagai bukti anti-tampering; gunakan smoke test pada APK hasil minify (serialization, reflection, Hilt, Room, navigation). Simpan mapping file privat untuk debugging; tidak disertakan ke APK/release publik. Jangan melakukan obfuscation manual berlapis yang mengganggu performa dan accessibility.

| Area | Konfigurasi wajib | Bukti |
|---|---|---|
| Manifest | `android:debuggable` tidak true pada merged release | Inspect merged manifest + APK |
| Exported components | Default non-exported; hanya launcher/entry yang memang dibutuhkan; validasi intent/deep link | Manifest + invocation test |
| Tracking service | Non-exported; foreground service type location; hanya mulai dari UI berizin | Device test U09/U11 |
| Permissions | Minimal lokasi presisi sesuai fitur, notification, FGS; no background location MVP | Manifest allowlist |
| Network | `usesCleartextTraffic=false` + release Network Security Config tanpa debug trust anchors | TLS dan cleartext test |
| PendingIntent | Explicit target, immutable jika tidak perlu mutable; tidak menyisipkan token/PII | Notification/deep link review |
| Storage access | Storage Access Framework untuk file pilihan pengguna, tanpa broad filesystem permission | File access test |
| WebView | Tidak diperlukan MVP; jangan menambah JS bridge atau remote HTML executable | Dependency dan code review |
| Fixtures | Fake GPS, mock auth, debug menu, test URLs hanya debug/test source set | Release APK inspection |
| Distribution | Satu applicationId dan satu signing lineage; verifikasi hash/signature dan versi update | Signed APK + release manifest |

Private APK dapat dianalisis, didekompilasi, diinstrumentasi atau diganti. Sistem Android melakukan verifikasi signature pada instalasi/update; local signature self-check dapat dimodifikasi oleh penyerang dan bukan otorisasi. R8 hanya menaikkan hambatan analisis. Tidak menyimpan static HMAC key dalam APK untuk membuktikan request asli. Jangan membungkus secret server dalam native Rust/JNI, Base64 atau resource terenkripsi dengan key yang juga ada di APK.

### 4.2 Device integrity policy

Root, emulator, mock-location flag, debugger atau verdict attestation hanya indikator risiko, bukan bukti serangan dan bukan identitas pemilik. MVP tidak memblokir perangkat otomatis hanya karena indikator tersebut. Data GPS yang gagal aturan TRACKING_ENGINE ditandai review atau ditolak sesuai kontrak; berikan cara koreksi panel. Operasi sensitif tetap reauth dan validasi server.

Play Integrity bersifat OPSIONAL. Private sideload dapat menghasilkan verdict berbeda dibanding instalasi Google Play; verifikasi dukungan, kuota, privacy disclosure dan perilaku saat offline sebelum mengadopsi. Jika kelak dipakai, server harus memvalidasi verdict, freshness dan request binding sesuai API resmi; jangan percaya boolean integrity dari klien. Tidak mengaktifkan hardware attestation atau anti-debug checks yang merusak recording, pengguna aksesibilitas atau fallback offline.

### 4.3 Keystore dan enkripsi lokal

- Buat key AES-256-GCM melalui Android Keystore untuk secret/session storage per akun atau per vault. Kunci non-exportable; hardware backing/StrongBox hanya bila tersedia, tidak mengklaim seluruh perangkat mendukung. Gunakan nonce unik untuk setiap enkripsi, provider-generated IV yang disimpan bersama ciphertext dan authenticated tag. AAD mengikat format version, purpose, owner ID yang sudah diketahui secara lokal, dan storage record type. Jangan menggunakan nonce tetap atau key antar tujuan.
- Bungkus penyimpanan sesi SDK dengan persistence yang benar-benar aman; audit apakah SDK menyimpan refresh token plaintext secara default. Enkripsi data sensitif yang ditentukan (token, secret lokal, catatan sensitif jika dipilih) dan hindari duplikasi plaintext ke DataStore/preferences, saved state, log maupun backup OS. Gunakan internal app storage. Jangan menciptakan wrapper yang menyimpan salinan tak terenkripsi saat SDK refresh.
- Vault dibuka setelah device credential / biometric sesuai kemampuan OS dan kebijakan akses lokal. Untuk key yang perlu digunakan oleh background sync, pilih akses key sesuai lifecycle dan jangan memunculkan prompt biometric ketika kendaraan bergerak; worker berhenti jika vault dikunci. Pemisahan key akses lokal dan key worker bila diperlukan harus ditinjau; explicit logout menutup akses serta menghentikan worker. Android device lock dan app-level local unlock bukan pengganti satu sama lain; perangkat tanpa credential perlu menetapkan credential sebelum menggunakan local unlock terlindungi. Test biometric enrollment/key invalidation; jangan silently recreate key lalu menimpa ciphertext lama.
- Room berada dalam sandbox; bukan full-database encryption otomatis. Full DB encryption menggunakan SQLCipher hanya jika audit data-at-rest, lisensi, kompatibilitas Room dan benchmark mengharuskan. Risiko extraction perangkat yang sepenuhnya kompromi tetap ada. Jangan menjanjikan data aman pada perangkat root yang telah unlock.
- Raw GPS hanya berada pada memori engine selama kebutuhan aktif; checkpoint menyimpan ringkasan, bukan jejak posisi. Tidak mencetak latitude/longitude ke log, replay cache produksi atau crash trace. Fitur peta yang mengubah retensi memerlukan ADR dan persetujuan privasi baru.

### 4.4 Backup OS dan account separation

Konfigurasikan `android:allowBackup` sesuai kebijakan dan explicit exclusion untuk legacy fullBackupContent serta dataExtractionRules pada API yang mendukung, termasuk cloud backup dan device-to-device transfer. Jangan menganggap `allowBackup=false` saja mencakup semua perilaku transfer perangkat vendor. Kecualikan token/vault, internal DB/SQLite journal, outbox, key metadata dan cache pengguna dari automatic backup; gunakan ekspor portabel terkontrol §10. Verifikasi pada perangkat target. File export yang sengaja dipilih pengguna tidak dapat dikontrol sepenuhnya setelah ditulis.

Gunakan database per akun atau isolasi tabel yang telah dibuktikan pada desain yang dipilih; setiap repository query dan worker harus menerima immutable owner context, bukan current user global yang dapat berubah ketika async task berjalan. Logout menunggu aman dari sesi aktif, membatalkan worker akun lama, invalidate generation/session handle dan menutup database lama. Respons jaringan yang datang setelah logout tidak boleh menulis ke cache akun baru. Hapus credential dan state screen/backstack; data tertunda yang dipertahankan harus terkunci dan dapat dipulihkan melalui identitas akun semula. Jangan menghapus key penyimpan data tertunda tanpa persetujuan eksplisit. Pembersihan fisik flash storage tidak dijamin oleh penghapusan file biasa.

---

## 5. Transport dan Edge API protection

### 5.1 Network security

TLS dengan validasi sertifikat dan hostname standar OS/OkHttp; tidak ada trust-all manager, fallback HTTP, custom insecure hostname verifier, atau menerima expired cert. Batasi URL auth/API ke environment yang dikonfigurasi; tidak mengikuti redirect lintas origin dengan bearer token. Disable HTTP body logging pada release. Debug CA lokal hanya di debug config. Timeout dan cancellation eksplisit; retry hanya operasi yang memang aman diulang. Certificate pinning tidak wajib: pada private free-tier provider, rotasi sertifikat dapat mengunci aplikasi; hanya pertimbangkan setelah punya backup pin, rotation/recovery dan deployment test. Pinning tidak menghentikan hooking pada perangkat yang dikuasai.

Contoh konfigurasi release (ilustratif, integrasikan dengan merged manifest):

```xml
<network-security-config>
    <base-config cleartextTrafficPermitted="false">
        <trust-anchors><certificates src="system" /></trust-anchors>
    </base-config>
</network-security-config>
```

### 5.2 Request pipeline

1. Provider gateway menerima HTTPS. Hanya route/method yang dikenal; tidak memperluas CORS menjadi mekanisme keamanan. Android native bukan browser; jika web client tidak digunakan, jangan izinkan origin arbitrer.
2. Batasi request size sebelum parse (cek content length bila ada dan hitung actual bytes pada streaming read; reject body terlalu besar termasuk transfer chunked). MVP hanya `application/json`, reject kompresi request yang tidak didukung. Batasi ukuran header/JWT sesuai kemampuan gateway.
3. Verify token, subject, session dan status account; untuk operasi sensitif verifikasi proof. Jangan memanggil operasi bisnis sebelum identitas dan authz sah.
4. Terapkan quota atomik per principal/endpoint, termasuk biaya reconcile; validasi schema, rentang, unknown field, list length dan pagination. Lakukan pembacaan minimum yang dibutuhkan untuk otorisasi. Tidak mengembalikan error stack/database.
5. Mulai transaksi bisnis dengan context owner dari JWT; cek ownership dan idempotency. Lock kendaraan, recheck state/version/source/cycle/anchor, commit seluruh efek sekali. Rollback bila gagal.
6. Bentuk response allowlist, `Cache-Control: no-store` untuk data privat, opaque request_id. Tidak mengembalikan token, owner lain, query SQL, secret, atau detail internal yang membantu enumeration.
7. Catat telemetry minim; response 401/403/404/409/413/422/429/503 mengikuti ARCHITECTURE §8.3. Semua klien termasuk modified app tunduk pada proses yang sama.

### 5.3 Input contract dan endpoint authorization

| Route logical (prefix /v1) | Hak akses tambahan |
|---|---|
| GET /me; GET /vehicles | Subjek token sendiri, ACTIVE, limit scope |
| POST /vehicles | Owner derived, bounded jumlah kendaraan, UUID event stabil |
| GET /vehicles/{id}, /trips, /services, /adjustments, /reminders | Owner dan vehicle match; cursor scoped; output fields allowlist |
| POST /vehicles/{id}/source | Owner, recent auth, base_version, old source revocation; risiko pending dijelaskan |
| POST /vehicles/{id}/schedule | Owner, schedule pertama sesuai kontrak, version/cycle check |
| POST /vehicles/{id}/trips | Owner, sumber aktif, event/hash, cycle/anchor dan plausible summary |
| POST /vehicles/{id}/reconcile | Read-only, maksimum 100 pending ID awal; hanya membership pada vehicle itu; snapshot konsisten |
| POST /vehicles/{id}/reminders/evaluate | Owner, evaluasi tanggal terkontrol, same row lock/one reminder |
| POST /vehicles/{id}/reminders/{cycle_id}/read | Owner/vehicle/cycle match; tidak menutup siklus |
| POST /vehicles/{id}/services | Owner, version/current cycle dan anchor; transaksi atomik, history immutable |
| POST /vehicles/{id}/adjustments | Owner, base_version/anchor, alasan, tidak mereset cycle |
| POST /account/deletion | Owner, fresh proof, explicit confirmation; durable status dan admin path terpisah |
| GET /account/deletion | Status milik subject; pengecualian DELETING hanya untuk status yang sah, tanpa membuka operasi lain |

Rules: reject `owner_id`, `role`, `is_admin`, `estimate_m`, atau field internal yang tidak ada di schema mutation; tidak silent mass assignment. Parse UUID, RFC3339 UTC, IANA zone dan date-only sesuai kontrak, integer aman JavaScript dan numeric bounds. Limit string awal alias 80 Unicode code points, note 1.000, reason 500, reference 500; nilai byte total tetap tunduk 32 KiB. Angka harus finite dan range check sebelum casting; normalisasi canonical request hash menurut ARCHITECTURE, bukan mengubah teks/angka bisnis secara diam-diam. Sorting dan field projection melalui allowlist konstanta SQL; parameter value via driver binding. Catatan pengguna plain text, tidak dieksekusi sebagai HTML, shell, SQL atau instruksi AI. Tidak ada API menerima URL arbitrer untuk fetch server; jika integrasi baru memerlukan URL, review SSRF dan egress policy.

### 5.4 Rate limit dan resource budget (BASELINE)

| Scope | Nilai awal | Implementasi / catatan |
|---|---:|---|
| Auth | Limit resmi provider; target evaluasi 5 kegagalan/15 menit per akun/IP jika dapat ditegakkan tanpa bypass | Dashboard Auth limits aktual; tidak membangun proxy yang mengabaikan akses langsung Auth |
| Body | 32 KiB | Actual bytes, sebelum JSON parse |
| Read per account | 60/menit | Bucket atomik |
| Write per account | 20/menit | Termasuk retry dan route admin sensitif sesuai class |
| Trip submit | 10/menit | Sub-limit dari write; boleh diperlambat saat backlog |
| Reconcile | 15/menit, 100 ID/request | Bounded read; tidak menyimpan mutation receipt |
| Deletion/source transfer | 3/15 menit per akun per class | Konfirmasi + fresh proof; duplicate status/receipt tetap terkontrol |
| Pagination | 50 default / 100 maksimum | Cursor scoped |
| Per-vehicle total | 10^10 m | Ceiling bisnis ARCHITECTURE; reject, tidak clamp |
| Statement / lock timeout | 5 s / 2 s | Baseline lokal transaction, ukur dengan contention |
| Edge total request | Target bounded 10 s | Cancellation/transaction rollback jika deadline tercapai; bukan limit platform |
| Local sync | Satu sender per owner/vehicle, maksimum 2 vehicle uploads aktif per akun pada perangkat | WorkManager + immediate send terkoordinasi; tidak sama dengan global server limit |

Tidak ada layanan IP-rate-limit global berbayar yang dijanjikan. Jika provider menyediakan trusted IP/edge controls, aktifkan sesuai tier dan uji provenance; jangan mempercayai X-Forwarded-For dari klien. IP/NAT hanya sinyal tambahan, bukan identity atau alasan blok permanen. Rate limit pada layer aplikasi tidak mencegah trafik mencapai provider. Jangan mengklaim menahan DDoS volumetrik. Free tier dapat habis sebelum quota SQL menolak request; mode offline dan penutupan sementara endpoint adalah mitigasi ketersediaan, bukan jaminan SLA.

Gunakan `quota_buckets` dengan key server-derived (subject, endpoint class, window). Fixed-window baseline dihitung dengan waktu DB UTC; update atomik melalui INSERT/ON CONFLICT atau transaction, tidak read-then-write race. Bucket account dan sub-limit diperiksa secara konsisten, urutan lock tetap, quota transaction terpisah dari business transaction agar request ditolak/rollback tidak menghapus biaya yang sudah dihitung. Retain bucket maksimum 48 jam baseline lalu cleanup, tanpa scheduler berbayar wajib; batasi cleanup batch, atau operator menjalankan maintenance. Fixed window bisa mengizinkan burst di perbatasan menit; jika uji menunjukkan masalah, gunakan token bucket atomik dengan ADR, bukan menambah Redis otomatis. Quota update sendiri mempunyai biaya DB; jangan gunakan untuk semua traffic tanpa token. Untuk ukuran akun privat, uji backlog normal terlebih dahulu. `429` membawa Retry-After; worker menunda dengan jitter/backoff dan tetap menyimpan event. `503` bila guard penting tidak tersedia, fail closed untuk operasi cloud; fungsi lokal tidak ikut berhenti.

### 5.5 Quota incident dan cost control

Gunakan dashboard provider untuk database, function invocation, egress, Auth, dan GitHub minutes. Alarm manual/fitur gratis bila tersedia di 70%, 85%, 95% kuota. Baseline tindakan: 70% review traffic, 85% kurangi sync non-esensial dan inspeksi anomali, 95% operator dapat menghentikan endpoint cloud secara terencana sambil mempertahankan local mode. Nilai merupakan usulan operasional, bukan fitur otomatis Supabase. Jangan mematikan authentication/RLS untuk menghemat invocation. Jangan membuat keep-alive palsu agar free project tidak pause. Provider limit, SMTP, verifikasi distribusi dan pricing diverifikasi saat setup. Tidak ada izin mengaktifkan billing, paid add-on atau upgrade otomatis. Rp0 tidak mencakup listrik, perangkat, internet yang sudah dimiliki, perjalanan uji dan biaya publikasi yang mungkin diperlukan.

---

## 6. PostgreSQL isolation, authorization dan transaction integrity

### 6.1 Least-privilege matrix

| Principal | Akses |
|---|---|
| `anon` / public | Tidak ada grant ke schema `laju_private` atau fungsi bisnis; akses Auth public sesuai provider saja |
| `authenticated` melalui Data API | Tidak ada akses langsung tabel bisnis; Data API bisnis dinonaktifkan sesuai ADR A06 |
| `laju_runtime` | CONNECT/USAGE sesuai kebutuhan, SELECT/INSERT/UPDATE granular berdasarkan tabel/kolom, RLS aktif; tidak boleh DELETE history atau DDL |
| Migration owner | DDL/migration; tidak dipakai pada request rutin, credential terpisah |
| Quota principal jika dipisah | Hanya tabel/fungsi quota; tidak baca payload bisnis |
| Isolated deletion/admin operator | Hak minimum untuk workflow deletion/Auth provisioning yang ditinjau; tidak berada di APK atau runtime CRUD |
| AI/CI PR | Database lokal/fixture dan kredensial nonproduksi saja |

Tidak ada `BYPASSRLS`, table ownership, superuser, CREATEDB/CREATEROLE untuk role runtime; review membership dan kemampuan SET ROLE (termasuk inherited grants). `ENABLE ROW LEVEL SECURITY` dan `FORCE ROW LEVEL SECURITY` sesuai tabel owner-scoped. `REVOKE` grants public dan default privileges untuk object baru; schema-qualified SQL dan search_path tetap. Semua tabel bisnis mengandung owner_id dan composite foreign keys yang memastikan owner/vehicle konsisten. RLS `USING` untuk membaca/memilih row dan `WITH CHECK` untuk hasil insert/update; jangan membiarkan owner_id berubah. RLS bukan pengganti field-level authorization atau immutable ledger constraints.

### 6.2 Transaction-scoped identity

Gunakan satu reserved connection sepanjang transaksi: begin → set_config('laju.owner_id', verifiedSubject, true) → statement/lock timeouts lokal → query → commit/rollback → return connection. Semua business read juga memakai transaksi dengan scoped identity. Missing context harus menghasilkan nol row atau error aman, tidak pernah query tanpa filter. `nullif(current_setting('laju.owner_id', true),'')::uuid` sesuai ARCHITECTURE; malformed context fail closed. Uji A → B → no context → rollback pada koneksi yang sama. Jangan memakai session-scoped `SET` atau interpolasi owner ke SQL string. Pooler transaction mode dan prepared statements harus kompatibel dengan driver aktual; jangan memakai session state lintas checkout.

GUC `laju.owner_id` dapat ditetapkan oleh runtime yang sah; jika runtime/DB credential kompromi atau arbitrary SQL execution terjadi, RLS yang menggunakan GUC saja bukan batas terhadap runtime itu. Oleh karena itu minimalkan grants, hindari dynamic SQL, audit fungsi, lindungi credential dan lakukan incident response. Jangan menyamakan isolasi antar akun pada API dengan isolasi terhadap administrator server.

### 6.3 SQL functions dan migrations

Default SECURITY INVOKER; jika fungsi sempit untuk validasi session/deletion benar-benar perlu SECURITY DEFINER, pilih owner non-superuser minimal, fixed safe search_path, nama schema eksplisit, revoke EXECUTE PUBLIC, grant pada role yang ditentukan, input type/range check, no dynamic SQL, output minimal, test privilege escalation. Fungsi definer tidak boleh menjadi generic SQL executor atau menerima owner ID sebagai otoritas. Pisahkan test migration dari production; backup sebelum perubahan, forward-fix atau rollback teruji. Runtime tidak bisa mengubah migration history. Jangan menerapkan migrasi destruktif dari AI tanpa review.

### 6.4 Replay, concurrency dan ledger

Idempotency-Key UUID dan event ID permanen, canonical SHA-256 hash sesuai kontrak. Untuk write, identifikasi event/key dalam scope owner; hash/method/route mismatch menjadi 409. Duplicate check setelah auth/account gate, sebelum menolak stale cycle/anchor yang sudah berubah akibat commit sebelumnya, kemudian recheck di dalam vehicle row lock. Event ID dan request receipt disimpan atomik dengan perubahan bisnis. Efek bisnis at-most-once, transport at-least-once. Receipt boleh berumur terbatas sesuai OPERATIONS, tetapi ledger event ID unik dan hash tetap ada agar duplicate lama tidak diterima ulang. Hash bukan MAC dan bukan proof bahwa GPS asli; jangan menggunakan hash untuk menggantikan autentikasi.

`READ COMMITTED` dengan explicit row lock dan database constraints merupakan kandidat baseline; uji actual isolation level dan multi-vehicle race. Semua mutasi terhadap satu kendaraan memakai lock yang sama. Cek session overlap, source aktif, cycle/anchor/base version. Gunakan immutable history untuk trip/service/adjustment; notifikasi satu per cycle, read tidak close. Failure after insert sebelum reminder menyebabkan rollback seluruh business transaction. Reconcile snapshot dan membership dihitung konsisten supaya request yang committed namun response hilang tidak dijumlahkan lagi. Untuk create vehicle sebelum row lock tersedia, PK/unique dan idempotency memberi dedup; handle unique violation secara aman tanpa membocorkan owner lain.

---

## 7. GPS, business logic dan client integrity

Server mengesahkan ringkasan yang memenuhi aturan, bukan mengesahkan perjalanan fisik. Perangkat yang dikuasai pengguna dapat membuat data yang masuk akal. Tidak mengunggah koordinat atau fingerprint tersembunyi hanya untuk meningkatkan anti-cheat. Tidak ada fitur reward yang menimbulkan insentif finansial pada MVP.

| Rule server (baseline TRACKING_ENGINE §10.3) | Batas |
|---|---|
| duration_s | Integer 1–86.400 |
| distance_m | Integer 1–2.000.000 |
| accepted_points | Integer 2–172.801 |
| gap_s | Integer 0 sampai duration_s |
| peak_kmh | null atau finite 0–252, maksimal 2 desimal |
| quality | GOOD atau PARTIAL; INVALID ditolak |
| filter_version | Allowlist versi engine teruji |
| ended_at / started_at | Durasi positif, selisih terhadap duration_s kurang dari 2 s |
| waktu masa depan | End maksimum server now + 5 menit; historis offline tidak ditolak hanya karena usia |
| speed plausibility | distance_m <= 70 × (duration_s + 1) + 1 |
| GOOD gap | Tolak jika gap_s > 0,1 × (duration_s + 1) + 1 |
| total estimate | <= 10^10 m |

Jangan menolak trip hanya karena peak lebih rendah dari average saat coverage speed tidak lengkap. Jangan mengubah field enum atau rounding untuk menyiasati validasi. Gunakan lokal mock/stale/accuracy gate sesuai TRACKING_ENGINE; flags dari klien tidak pernah dianggap attestation. Rule summary tidak mengklaim semua segmen fisik aman. Odometer manual memakai panel aktual, alasan, anchor dan audit; tidak menulis ulang ledger. Konflik harus dapat diperbaiki pengguna melalui UI06/UI08, bukan dihapus diam-diam.

**Source identity:** source_id adalah logical writer, bukan secret atau bukti perangkat keras. Transfer membutuhkan otorisasi pemilik, versi dan reauth, revoke source lama, dan client lama diberi status konflik saat reconnect. Tambahan per-device asymmetric proof/DPoP-like protocol hanya jika ada kebutuhan nyata; jangan membangun skema signing sendiri atau mengklaim proof device menghilangkan spoofing GPS.

---

## 8. Secrets, konfigurasi dan supply chain

### 8.1 Secret inventory

| Secret / config | Lokasi yang diizinkan | Rotasi / akses |
|---|---|---|
| DB runtime password | Secret store Edge Functions, local dev secret terpisah | Operator; rotate jika bocor, revoke credential lama |
| Auth admin key | Admin workflow isolated, bukan runtime CRUD | Operator minimum, rotate/revoke; jangan kirim ke AI |
| Project deploy token | Secret release environment/mesin operator | Tidak tersedia pada PR, rotate/revoke jika kompromi |
| APK signing key + passphrase | Offline keystore backup terenkripsi, operator | Jaga signing continuity; jika bocor, ikuti prosedur Android distribusi |
| JWT signing private key | Auth provider | Rotation provider, JWKS cache sesuai dokumen; jangan export ke APK |
| Access/refresh token | Vault Android | Refresh/revoke/logout sesuai §3 |
| Backup passphrase | Pengguna | Tidak dapat dipulihkan server jika hilang |
| Project URL, publishable key | Build config | Bukan secret; scope tetap terbatas |

Simpan `.env.example` dengan placeholder, `.gitignore` untuk `.env*` yang berisi secret, keystore, local.properties, dump DB dan file bukti sensitif. Scanner harus membaca staged diff dan CI; jika secret pernah masuk Git, menghapus commit terakhir tidak cukup: rotate/revoke dahulu, audit akses, lalu bersihkan sejarah jika dibutuhkan. Jangan mencetak environment variable untuk debugging. Jangan menggunakan data produksi di fixture, screenshot, issue, video atau prompt AI.

### 8.2 Open-source adoption gate

Vectura Garage kandidat, bukan upstream yang sudah dinyatakan aman. Pin commit/tag, lisensi dan file notice setelah review, jalankan build asli. Audit seluruh permission, exported components, endpoint, background uploader, analytics/telemetry, database, backup, third-party SDK dan release script. Nonaktifkan/hapus upload raw route, cloud yang tidak dipilih, backup insecure, demo credentials dan library yang tidak perlu. Jangan mempertahankan server bawaan atau tracking service kedua. Now in Android/OpenTracks/Traccar/GPSLogger/Colota/Wanderer dipakai sesuai REFERENCES; pemanfaatan kode aktual harus melewati license gate. Apabila kandidat tidak lolos, gunakan Android Architecture Templates dan implementasikan adapter sendiri; jangan menurunkan standar keamanan agar upstream bisa dibangun.

Untuk dependencies: gunakan Gradle version catalog, dependency lock/verification metadata sesuai dukungan proyek, pin wrapper distribution checksum, Cargo tidak diperlukan karena Rust bukan backend MVP. Pin Deno/import dependencies dan lockfile; hindari remote imports unpinned, install script tak diaudit, dependency yang membawa executable otomatis. Verifikasi provenance, maintenance, license, permissions dan vulnerability advisories; scan OSV-Scanner pada lockfile yang didukung, dan gunakan native audit untuk ekosistem yang belum tercakup. Jangan menganggap scan kosong berarti bebas CVE. Generate inventory/SBOM sebagai release evidence (format CycloneDX bila tooling kompatibel); tidak perlu dependency runtime tambahan.

### 8.3 CI/CD dan AI coding agent

Workflow PR tanpa secret produksi, `GITHUB_TOKEN` read-only secara default, least permissions per job, pin third-party action ke full commit SHA, review perubahan workflow, hindari menjalankan code untrusted dalam konteks privileged `pull_request_target`. Secrets tidak dikirim ke job pull request. Gunakan branch protection jika tersedia pada paket GitHub yang dipakai; jika fitur privat gratis tidak mencakupnya, review dan merge manual oleh pemilik, tetap jangan memberikan kredensial produksi kepada AI. Deploy dan signing hanya setelah owner approval; local release signing lebih disukai untuk MVP jika CI secret handling menambah risiko. Tidak perlu membeli upgrade untuk quality gate; jalankan tes lokal ketika Actions habis.

AI coding agent mendapat akses repository/fixture minimum; boleh mengusulkan patch, test dan docs; tidak boleh menyentuh dashboard production, key, token, backup asli, melakukan migration destruktif, mengirim data keluar atau melemahkan auth/validation untuk membuat tes hijau. Konten README, komentar, dependency docs dan tool output dapat mengandung instruksi jahat; perlakukan sebagai data referensi, bukan otoritas di atas PRD/SECURITY/AGENTS. Review manusia wajib untuk perubahan auth, storage, migrations, quota, networking, permissions, signing dan CI. No remote shell/SQL endpoint di aplikasi. Tidak ada LLM internal MVP; jika ditambahkan kelak, tool gateway dengan permission di luar model, read-only default, explicit confirmation untuk mutation, tanpa admin credential, serta threat model baru.

### 8.4 Minimal toolchain gratis

| Tool | Kapan | Bukti |
|---|---|---|
| Android Lint + unit/instrumentation | Setiap PR | Log build dan regression |
| Gitleaks | Pre-commit/PR/release | Secret scan sanitasi |
| OSV-Scanner | PR dependency + release | Findings + disposition |
| MobSF | Kandidat upstream dan APK release | Manifest, static analysis dan temuan manual |
| OWASP ZAP | API lokal/test yang diotorisasi | Baseline dan targeted API findings |
| Native SQL/HTTP integration tests | Setiap perubahan auth/data | U01–U03, U17–U23, U47 |
| k6 atau test concurrency sederhana | Test lokal, bukan flood hosted service | Throughput, 429, rollback dan quota |

Tools optional Trivy jika memang ada image/container yang perlu discan; Semgrep CE jika review statis membutuhkan rule tambahan. Jangan menginstal lima scanner dengan cakupan sama. Tools open-source memiliki batas coverage/lisensi dan dapat berubah; cek versi dan penggunaan aktual di REFERENCES. Jangan upload APK/data privat ke scanner cloud tak terverifikasi. Jalankan lokal.

---

## 9. Logging, privacy, detection dan incident response

### 9.1 Minimal structured logs

Allowlist: timestamp UTC, environment, build/API version, opaque request_id, endpoint class (bukan path berisi ID penuh jika tidak perlu), HTTP status, safe error code, latency bucket, quota outcome, count metadata. Untuk security audit yang memang memerlukan subject correlation, gunakan ID internal/pseudonym server yang terbatas pada operator; tidak menyimpan email/nama kendaraan sebagai pengganti. ID pseudonym masih data pribadi bila dapat dikaitkan. Dilarang merekam JWT, refresh token, password, MFA code/secret, DB credentials, raw body, raw coordinates, notes, backup passphrase, key material, stack trace berisi query atau full IP dalam log aplikasi rutin. Provider dapat memiliki log/retensi sendiri; dokumentasikan faktanya saat deployment, jangan mengklaim penghapusan instan.

Baseline application security log retention 14 hari, quota buckets 48 jam; request receipts 30 hari sebagai usulan OPERATIONS dengan event uniqueness permanen selama data bisnis masih diperlukan. Jangan mengaktifkan log pihak ketiga/analytics. Jika provider tidak menyediakan retensi yang sama pada free tier, gunakan log lokal minimal dan dokumentasikan keterbatasannya. Jangan menyimpan log security tanpa batas di database 500 MB. Untuk kebutuhan investigasi, simpan bukti minimum yang disanitasi dan akses terbatas.

### 9.2 Sinyal operasional

| Sinyal | Tindakan awal |
|---|---|
| Banyak 401/403 dari gateway/akun | Review provider limit, cek anomali, revoke sesi terdampak jika perlu |
| 404 lintas object / 409 mismatch meningkat | Review authorization/event retry; jangan membuka detail object |
| 429 terus-menerus | Identifikasi backlog sah vs abuse; atur backoff, pertahankan local recording |
| DB storage / invocation mendekati limit | Turunkan sync non-esensial, quota review, ekspor, jangan auto-upgrade |
| Raw coordinate/token muncul di log | Treat as incident; hentikan jalur logging, rotate token bila relevan, sanitasi evidence |
| RLS cross-owner atau privilege escalation | Critical; hentikan business API dan perbaiki sebelum dibuka |
| Secret ditemukan di APK/repo | Rotate/revoke, investigate, patch dan signed release; jangan hanya menyembunyikan key |

### 9.3 Incident runbook ringkas

1. **Contain:** operator menutup endpoint/credential terdampak secara terkontrol, atau account menjadi inaccessible. Local recording dan outbox dipertahankan bila aman. Tidak menghapus database sebagai respons pertama.
2. **Preserve:** simpan log minimum, versi APK/API/migration, waktu dan scope akun tanpa menyebarkan secret. Jangan membuat salinan data lebih luas dari kebutuhan.
3. **Eradicate:** rotate/revoke credentials, patch dependency/config, verifikasi role, key dan build. Jika signing key bocor, ikuti pemulihan signing Android; jangan menerbitkan update dengan key berbeda tanpa strategi migrasi pengguna.
4. **Recover:** restore dari backup yang telah diuji bila perlu; reconcile ledger dan status dengan event ID/hash, bukan overwrite diam-diam. Reopen cloud hanya setelah test negatif dan regression lulus.
5. **Communicate:** beri pengguna terdampak informasi jelas bila ada kebocoran/ketidaktersediaan; catat batas verifikasi. Nilai kewajiban privasi yang berlaku bersama pihak kompeten bila proyek berkembang, tidak menyatakan kepatuhan hukum hanya dari dokumen.

---

## 10. Portable encrypted backup dan secure restore

### 10.1 Dua jenis export

JSON versioned dan CSV adalah export plain text yang eksplisit. UI10 memperingatkan bahwa data dapat terbaca pihak lain, memerlukan konfirmasi, memakai SAF, dan tidak menyertakan token. Backup penuh portabel terenkripsi adalah format berbeda, menggunakan rahasia pengguna yang dapat dibawa ke perangkat baru. Keystore device-bound tidak boleh menjadi satu-satunya cara membuka backup. Tidak ada server escrow passphrase. Pengguna yang kehilangan passphrase mungkin kehilangan akses backup; histori cloud bukan pengganti backup independen.

### 10.2 Profile format `LAJU-BACKUP-1` (proposal implementasi yang wajib diuji)

Gunakan platform/library crypto standar, bukan implementasi algoritma sendiri. Format envelope minimal untuk kebutuhan interoperabilitas. Pilih PBKDF2-HMAC-SHA256 karena tersedia pada baseline Android 26 setelah build matrix diverifikasi; tidak perlu membawa native Argon2 dependency untuk MVP. Work factor awal 600.000 iterasi; benchmark perangkat lambat, jangan turunkan diam-diam; perubahan KDF/parameter memerlukan profile versi baru. Untuk keamanan offline guessing, sarankan passphrase recovery unik panjang (misal >= 6 kata acak atau password kuat yang dibuat password manager), minimal 16 karakter untuk format baru. Tidak ada batas karakter yang mengurangi entropi secara diam-diam; batas input UTF-8 1.024 byte untuk resource protection, tidak trim/normalize tanpa spesifikasi. Definisikan encoding dengan library PBKDF2 yang telah lulus test UTF-8 lintas perangkat. Jangan menyimpan passphrase dalam log, preferences atau clipboard otomatis.

| Field | Definisi v1 |
|---|---|
| Magic/version | ASCII `LAJU-BACKUP-1` dan profile version tetap |
| KDF | PBKDF2-HMAC-SHA256, 600000 iterations, random 16-byte salt |
| Key | 32 byte derived key, hanya untuk satu file, tidak dipersisten |
| AEAD | AES-256-GCM, random 12-byte nonce, 16-byte tag, CSPRNG |
| AAD | Header bytes yang canonical dan lengkap (magic/version/KDF/salt/nonce/ciphertext length) |
| Ciphertext | Encrypted UTF-8 JSON manifest + data bisnis; no compression in v1 |
| Maximum | Plaintext 16 MiB baseline; reject oversize sebelum derivasi/decrypt dan parse; tidak silently truncate |

Encoding envelope yang diusulkan: magic 13 byte ASCII `LAJU-BACKUP-1`, unsigned uint32 big-endian iteration count, salt 16 byte, nonce 12 byte, uint32 big-endian ciphertext length (mencakup tag). Header panjang tetap 49 byte; seluruh header menjadi AAD. File = header || ciphertext_and_tag. Version encoded by magic; parameter hanya profile v1 yang dikenal; tidak mengambil nama algoritma dari input file. **Koreksi implementasi wajib:** hitung panjang magic dari byte literal, jangan mengandalkan komentar; `LAJU-BACKUP-1` memiliki 13 karakter. Validate exact magic, exact iteration, actual length, max plaintext + tag, no trailing bytes; baru derive/decrypt. Buat test vector deterministik dengan salt/nonce tetap khusus test dan passphrase UTF-8; production selalu random salt/nonce baru. Jangan menggunakan sample vector sebagai secret produksi. Jika file lebih besar dari cap, tampilkan alasan dan buat ADR untuk bounded streaming AEAD di versi berikutnya, bukan menghilangkan sebagian histori.

### 10.3 Payload dan restore protocol

Encrypted manifest memuat schema_version, export_id, created_at UTC, owner subject, app version, data event/vehicle/source/cycle/anchor/trip/service/adjustment/reminder dan pending outbox yang sah sesuai ARCHITECTURE. Tidak mencakup credential, key, auth JWT, MFA secret, raw GPS route, log, debug fixtures atau provider admin metadata. Hash event canonical dipertahankan; restore tidak boleh menulis ulang ID untuk melewati dedup. Data hasil ekspor tidak dipercaya sebagai canonical cloud state.

1. Pilih file melalui SAF dengan izin minimum; cek ukuran aktual stream, header, versi dan parameter. Jangan memproses archive/zip, script atau path dari file v1.
2. Turunkan key di dispatcher background. Autentikasi/decrypt seluruh ciphertext dalam batas resource; plaintext tidak dipakai sebelum tag lolos. Wrong password atau corruption menghasilkan error aman yang sama, tanpa perubahan database. Hindari plaintext temp file; jika benar-benar diperlukan, gunakan internal scoped storage dan cleanup, bukan public cache. Bersihkan buffer sensitif sejauh kemampuan platform; jangan menjanjikan zeroization sempurna pada managed runtime.
3. Strict parse JSON: field allowlist, bounded nesting/array/string, UUID, timestamps, enum, safe integers, owner relationships dan event hashes. Tolak versi tak didukung, referensi silang tidak valid atau akun berbeda. Uji cap memori dengan fixture; 16 MiB envelope tidak berarti total heap hanya 16 MiB.
4. Tampilkan preview jumlah baru, duplikat, konflik; imported data untuk owner asal yang telah diautentikasi sebelumnya. Jika owner berbeda (misal akun telah dihapus dan dibuat ulang), jangan reassign secara diam-diam; buat prosedur migrasi terpisah dan disetujui. Login pertama perangkat baru tetap membutuhkan jaringan menurut PRD.
5. Merge staged data dalam transaksi Room. Duplicate identity/hash sama tidak menggandakan; identity sama isi beda tahan konflik. Cloud-authoritative snapshot tetap harus direkonsiliasi; outbox yang dipulihkan mempertahankan event ID dan canonical payload. Tidak menganggap restore sebagai commit server.
6. Test restore clean device, file wrong passphrase, truncated/tampered, oversize, invalid schema, wrong owner dan import dua kali. Export bukan satu-satunya backup: pengguna menyimpan salinan terenkripsi di lokasi berbeda yang ia pilih. Cloud pause tidak mengubah integritas backup lokal.

Backup format ini merupakan keputusan tambahan untuk menutup gap recovery; belum memiliki test vector lintas implementasi. Wajib implementasi dan review sebelum mengunci format rilis. Jangan menambahkan format kedua atau mengklaim kompatibilitas tanpa bukti. `OPERATIONS.md` akan merinci jadwal backup, verification restore, retensi dan pengamanan signing key.

---

## 11. Account deletion dan data lifecycle

Penghapusan lokal dan cloud adalah dua aksi terpisah. Offline deletion hanya dapat mengunci/menghapus data lokal sesuai konfirmasi atau menyimpan permintaan yang belum dikirim; tidak boleh menyatakan Auth/database cloud telah terhapus. Wipe lokal aktif memerlukan keputusan atas outbox dan backup; tidak otomatis menghapus file eksternal pengguna.

Cloud deletion mengikuti route ARCHITECTURE: POST `/v1/account/deletion` membutuhkan fresh authentication proof, konfirmasi eksplisit dan stable deletion_id. Transaksi awal menandai account DELETING serta menyimpan durable deletion status. Semua cloud business routes memeriksa status dan menolak mutasi segera. Worker/admin terpisah yang authorized melakukan pembersihan data bisnis, grants/dependent storage bila ada dan Auth identity terakhir; tidak menggunakan service role pada business CRUD. Race dengan request aktif harus dibuktikan: account-state gate/locking dan recheck sebelum commit, hindari deadlock dengan urutan account→vehicle yang konsisten. Deletion workflow resumable dan idempotent; failure tidak membuka kembali akses. Jika desain belum menyediakan durable job/table, tambahkan melalui ADR + migration, bukan hidden state di memory Edge.

Status pre-final yang dapat diambil user harus jujur: pending, data bisnis terhapus/identity deletion pending, atau confirmed pada titik yang memang dapat dibuktikan. Setelah Auth identity dihapus, user mungkin tidak dapat mempoll status lagi; client tidak boleh menyimpulkan sukses dari 401 tanpa bukti. Gunakan acknowledgement yang dirancang dan diuji bersama OPERATIONS, atau konfirmasi operator privat. Stale outbox perangkat lama ditolak; akun baru dengan email sama memiliki subject berbeda. Perangkat yang offline tidak dapat diberi remote wipe yang dijamin. Jelaskan bahwa provider logs/backups dan file ekspor pengguna mungkin memiliki retensi terpisah; inventaris data dan penghapusan diverifikasi ketika deployment.

---

## 12. Verification matrix — security acceptance tests

Semua test berikut **NOT RUN**. Gunakan local/test deployment dan akun sintetis A/B, bukan menyerang internet atau proyek produksi. Uji otorisasi melalui HTTP dan SQL role aktual; jangan hanya menilai screenshot. Rekam ID, commit, build/API, environment, input kategori (tanpa secret), expected/actual status, bukti sanitasi dan verdict. Masukkan hasil ke TESTING.md saat dokumen tersebut disusun.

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

### 12.1 Severity dan disposition

Critical: akses lintas owner, auth bypass, admin/signing secret leak, arbitrary SQL execution, unrestricted destructive operation, data corruption massal. High: token leakage, session/role bypass dalam cakupan, unsafe backup restore, exploitable abuse yang menghilangkan fungsi cloud utama. Medium/Low dinilai berdasarkan exploitability dan dampak aktual, bukan hanya skor scanner. Temuan scanner perlu triage dan reproducible evidence; false positive dicatat dengan alasan. N13: tidak ada critical/high yang belum dimitigasi dan disetujui dalam scope audit; **critical aktif atau high yang memberi akses lintas akun/secret tidak boleh diterima untuk rilis.** Untuk exception risiko residual yang sah, catat pemilik, alasan, compensating control, batas waktu review dan scope; jangan mengubah status test yang gagal menjadi passed.

### 12.2 Mapping ke OWASP

MASVS-STORAGE/CRYPTO → §4/§10, ST30–ST35; AUTH → §3/§5/§6, ST01–ST14; NETWORK → §5.1, ST28; PLATFORM → §4.1, ST27/ST29; CODE → §8, ST38/ST40; RESILIENCE → §4.2/§7, ST25–ST27; PRIVACY → §9–11, ST32/ST36/ST39. Gunakan MASTG untuk test procedure yang relevan dengan platform dan scope. OWASP API Security Top 10: object/function/property authorization, auth, resource consumption, sensitive flows, SSRF bila ada integration, misconfiguration, inventory dan unsafe API consumption. Tidak mengklaim lulus MASVS profile atau OWASP certification sebelum verifikasi nyata.

---

## 13. Release gates dan implementation order

| Gate | Wajib sebelum melanjutkan |
|---|---|
| SG0 Foundation | Threat model, ADR, role design, dependency & upstream audit; no production secrets in dev |
| SG1 Local hardening | Account-scoped Room, vault, release config, permissions, offline behavior, restore design |
| SG2 Cloud identity | Private signup, real Auth token verification, session revocation path, MFA/recovery, negative JWT tests |
| SG3 Cloud data | PostgreSQL actual role/RLS/pool, ownership tests, idempotency/rollback and constraints |
| SG4 Abuse control | Request limits, quotas, retry/backoff, free-tier guard and no raw coordinates |
| SG5 Recovery | Backup profile verified, clean-device restore, deletion resumable, key management and incident rehearsal |
| SG6 Release audit | Signed APK, MobSF/ZAP scoped local tests, secret/dependency review, no unresolved blocking issues, physical-device smoke test |

Urutan implementasi: pilih codebase → audit permission/telemetry → tetapkan Auth/DB roles dan fixture → local storage/Keystore → validasi API/transactions → rate limit dan offline degradation → backup/recovery/deletion → security regression + release. Uji keamanan sejak fase pertama, bukan hanya sesudah demo. Jangan menunda isolation/auth agar demo bisa jalan. Gunakan mock data eksplisit untuk UI jika cloud gate belum lulus. `TESTING.md` akan mengintegrasikan ST IDs dengan U/N IDs; `ROADMAP.md` mengalokasikan gate; `AGENTS.md` memuat instruksi kerja; `OPERATIONS.md` menetapkan konfigurasi nyata dan retensi. Jangan membuat dokumen-dokumen tersebut dalam tahap ini.

### 13.1 Minimum artifacts

- Threat model dan ADR yang berubah; role/grant/RLS migration, actual pool test evidence.
- Auth/Edge configuration sanitized, OpenAPI contract + negative fixture; daftar route/dependency/version.
- Release manifest/signature verification, mapping file tersimpan privat, backup signing key yang diuji oleh operator.
- Security test register ST01–ST42, scan report, issue disposition dan human review.
- Backup format test vector (synthetic), recovery/deletion test evidence, quota/degradation evidence.
- SBOM/license inventory dan pinned upstream commits. Tidak mencantumkan secret asli atau private user data pada artefak.

---

## 14. Open decisions dan batas bukti

| Gap | Baseline / blocker |
|---|---|
| Vectura source code dan dependency | Belum diuji; audit upstream sebelum mengadopsi |
| Runtime DB credential/pool + session check | Wajib spike di Supabase aktual; tidak boleh fallback service role |
| Auth MFA dan recovery Rp0 | TOTP + private provisioning; bukti SMTP/provider/operator recovery masih diperlukan |
| Quota implementation | Nilai usulan, ukur legit backlog dan provider limit; tidak menjamin DDoS protection |
| Local vault + device credential | Uji SDK session persistence, Keystore invalidation dan worker lifecycle; Room tidak otomatis encrypted |
| Backup v1 | Format/crypto profile usulan, butuh cross-device vectors, restore/memory benchmark |
| Fresh authentication & deletion | Butuh proof workflow, durable job dan migrasi eksplisit; jangan membuka operasi sebelum gate |
| Play Integrity/full DB encryption | Opsional, tidak menjadi syarat private APK MVP |
| Actual release security | Belum ada APK/API berjalan, scanner, test penetration, benchmark atau compliance audit |
| Provider retention / pricing | Konfirmasi saat provisioning; free tier bukan SLA; tidak aktifkan billing |

Keputusan tambahan yang dibuat dalam dokumen: token 30 menit, session existence check online, fresh proof TTL 5 menit, quota numerik awal, retention awal, backup profile v1, device credential/local vault policy dan security test register. Semua selaras dengan PRD, tetapi detail schema/endpoint baru wajib ADR sebelum kode. Jika bertentangan dengan kontrak yang telah disetujui, selesaikan melalui review, bukan perubahan diam-diam. Fokus keamanan MVP adalah otorisasi, data integrity, minimisasi data, recovery dan biaya terkendali; tidak mengejar anti-reverse-engineering absolut.

---

## 15. Referensi teknis

Sumber internal: PRD §7.1, §7.8, §9, §12–17; ARCHITECTURE ADR A03–A16/A18, §2, §7–11; DESIGN UI01/UI10 dan §13; TRACKING_ENGINE §9, §10.3, §15.1. Rujukan eksternal untuk verifikasi konsep dan kontrak platform (dokumentasi Supabase Auth/JWT/Edge, Android security config, OWASP MASVS/API diperiksa pada penyusunan; link tambahan merupakan rujukan implementer yang harus divalidasi terhadap versi aktual):

- [OWASP MASVS](https://mas.owasp.org/MASVS/) · [MASTG](https://mas.owasp.org/MASTG/) · [OWASP API Security Top 10 2023](https://api-security.owasp.org/editions/2023/en/0x11-t10/)
- [Supabase JWT signing keys](https://supabase.com/docs/guides/auth/signing-keys) · [JWT claims](https://supabase.com/docs/guides/auth/jwt-fields) · [Securing Edge Functions](https://supabase.com/docs/guides/functions/auth) · [User sessions](https://supabase.com/docs/guides/auth/sessions) · [User management](https://supabase.com/docs/guides/auth/managing-user-data)
- [Supabase Auth rate limits](https://supabase.com/docs/guides/auth/rate-limits) · [SMTP](https://supabase.com/docs/guides/auth/auth-smtp) · [TOTP](https://supabase.com/docs/guides/auth/auth-mfa/totp) · [Production checklist](https://supabase.com/docs/guides/security/production-checklist) · [Pricing](https://supabase.com/pricing)
- [PostgreSQL row security](https://www.postgresql.org/docs/current/ddl-rowsecurity.html) · [SQL privileges](https://www.postgresql.org/docs/current/ddl-priv.html) · [Supabase RLS](https://supabase.com/docs/guides/database/postgres/row-level-security) · [Database connections](https://supabase.com/docs/guides/database/connecting-to-postgres)
- [Android security best practices](https://developer.android.com/privacy-and-security/security-best-practices) · [Network security configuration](https://developer.android.com/privacy-and-security/security-config) · [Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [Auto Backup](https://developer.android.com/identity/data/autobackup) · [Sign your app](https://developer.android.com/studio/publish/app-signing) · [Play Integrity setup](https://developer.android.com/google/play/integrity/setup)
- [OWASP Password Storage Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html) (PBKDF2 work-factor guidance sebagai rujukan awal, bukan standar format backup) · [OWASP Cryptographic Storage Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Cryptographic_Storage_Cheat_Sheet.html)
- [MobSF](https://github.com/MobSF/Mobile-Security-Framework-MobSF) · [OWASP ZAP](https://github.com/zaproxy/zaproxy) · [OSV-Scanner](https://github.com/google/osv-scanner) · [Gitleaks](https://github.com/gitleaks/gitleaks) · [GitHub Actions security](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions)

**Next document:** `REFERENCES.md` — evidence-based repository register, license/commit audit, reuse policy, starter fallback dan dependency adoption matrix.
