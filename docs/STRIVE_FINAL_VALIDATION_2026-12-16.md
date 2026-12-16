# Strive · Validasi akhir UI, autentikasi, dan pratinjau

> Catatan historis dari [PR #1](https://github.com/Maliq-dlt/Laju/pull/1). Lihat [status implementasi](IMPLEMENTATION_STATUS.md) untuk hasil setelah integrasi.

Tanggal validasi: 16 Desember 2026
Branch kerja: `Juan/Strive`
Ruang lingkup: klien Android debug, pratinjau Safari/iOS lokal, dan dokumentasi Sprint 1–4.

## 1. Keputusan produk yang divalidasi

- Nama produk pada UI adalah **Strive**. Laras dan Runut disatukan sebagai satu aplikasi.
- Layar pembuka memakai latar hitam, logo dan wordmark putih, tanpa foto kendaraan. Ketukan Play mengisi cincin sampai 100%, lalu membuka aplikasi dari pusat tombol dengan kurva monoton. Reduced motion melewati pembuka tanpa menahan akses.
- Foto kendaraan tetap aset nyata yang sudah dipilih, yaitu Toyota Innova Zenix dan Yamaha NMAX 155. Tidak ada foto Porsche, foto generatif, atau aset remote.
- UI dan motion memakai adaptasi hasil UI Claude Code, aset `design test.zip`, dan referensi ScreenBench, Visual Explorer, UI Arc/Kobra, serta 21st Play. Tidak ada kode atau artwork dari situs referensi yang disalin. Tim tidak menggunakan pedoman visual lama.
- Gerak halaman memakai shared-axis pendek, fade-through, dan perpindahan foto yang mengikuti posisi. Kurva tidak overshoot. Tidak ada blink, bounce dekoratif, rotasi paksa, atau telemetry palsu. Reduced motion didukung di Android dan web.
- Profil memakai slide vertikal khusus. Motion ini dipisahkan dari flight/zoom foto kendaraan. Detail kendaraan dibuka dari kartu Garasi, notifikasi dari lonceng, dan tombol kembali mempertahankan konteks sebelumnya.
- Login sebelum Garasi wajib. Email/password yang tidak terdaftar ditolak. Pendaftaran email meminta nama tampilan, email, kata sandi minimal 8 karakter, konfirmasi, dan konfirmasi email pada server. Google memakai PKCE dan deep link `strive://auth/callback`.
- Setelah login, klien memanggil `GET /v1/me` dan hanya membuka Garasi jika owner sesuai dan status `ACTIVE`. Profil menampilkan email sesi serta jumlah kendaraan. Logout mengunci kembali aplikasi.
- Supabase Auth, PostgreSQL, Room, GPS, outbox, API `api-v1`, migrasi canonical, dan business invariant backend dipertahankan. Overlay signup hanya untuk proyek lokal atau proyek uji yang disetujui.

## 2. Sprint 1–4

### Sprint 1 · fondasi dan konteks

- Menetapkan tujuan pencatatan perjalanan, odometer, servis berkala, Garasi, Riwayat, Pengaturan, dan integrasi bengkel.
- Menjaga kontrak backend tim sebagai sumber data. Tidak menambah server kedua, database kedua, atau engine GPS kedua.
- Menetapkan aset foto kendaraan, font lokal, ikon resmi yang sudah dicatat lisensinya, dan palet Strive.

### Sprint 2 · alur kendaraan dan pencatatan

- Menyelesaikan alur Beranda, Garasi, detail kendaraan, jadwal servis, Pengingat, Bengkel, Statistik, Riwayat, dan mode perekaman yang mengikuti layanan GPS yang sudah ada.
- Menjaga pengukuran bisnis dalam meter, detik, dan timestamp UTC. Motion presentasi tidak memengaruhi nilai GPS atau ledger.
- Memastikan data kendaraan dan jadwal terpisah berdasarkan akun.

### Sprint 3 · premium motion dan aksesibilitas

- Menambahkan pembuka hitam, progress ring, pembukaan lingkaran, perpindahan tab mengikuti sentuhan, perpindahan foto terpadu dengan nama kendaraan, dan feedback tekan ikon yang tonal.
- Menahan transformasi kecil pada tombol, tanpa spring overshoot. Mendukung skala teks, target sentuh 48 dp, status semantik, dan reduced motion.
- Membuat pratinjau Safari melalui HTTP Wi-Fi privat dan salinan HTML mandiri.

### Sprint 4 · akun dan validasi lintas platform

- Menambahkan login email, daftar email, verifikasi sesi melalui `GET /v1/me`, login Google PKCE, profil, dan logout di APK debug.
- Menambahkan simulasi login email dan Google yang sepenuhnya lokal pada pratinjau HTML. Data akun, garasi, dan jadwal tiap profil dipisahkan di memori dan hilang saat reload.
- Menyiapkan proyek SwiftUI/WKWebView untuk pratinjau iOS. Build iPhone tetap membutuhkan Mac, Xcode, dan penandatanganan Apple.

## 3. Berkas yang berubah

- UI debug dan motion berada di `android/app/src/debug`.
- Auth additive berada di `android/app/src/main/java/id/laju/core/auth/GoTrueClient.kt`, `SessionManager.kt`, dan `Pkce.kt`.
- Overlay lokal berada di `supabase/config.signup-preview.toml` dan `supabase/local-signup-preview.sql`.
- Pratinjau web berada di `ios-preview/web`, generator mandiri di `ios-preview/build-offline.mjs`, dan proyek iOS di `ios-preview/StrivePreview.xcodeproj`.
- Dokumentasi visual dan provenance berada di `docs/design/references/Strive-Integrasi.md` serta catatan lisensi di aset Android/web.

## 4. Verifikasi yang benar-benar dijalankan

| Pemeriksaan | Perintah atau lingkungan | Hasil |
|---|---|---|
| JavaScript syntax |`node --check web/app.js` dan`node --check web/demo-auth.js` | PASS |
| Auth demo |`node --test demo-auth.test.cjs` | PASS, 3 tes, 0 gagal |
| Android unit test | `:app:testDebugUnitTest` | PASS, 76 tes, 0 gagal, 0 error, 0 skipped |
| Android debug APK | `:app:assembleDebug` | PASS |
| Android lint | `:app:lintDebug` | PASS, 0 error, 3 warning non-blocking (2 dependency update notices, 1 UseKtx suggestion) |
| Offline HTML |`node build-offline.mjs` | PASS, berkas mandiri dibuat |
| Whitespace | `git diff --check` | PASS |
| Backend diff audit | `git diff --name-only` dan status folder migrasi/API | Tidak ada perubahan pada `supabase/functions`, migrasi canonical, `core/data`, `core/database`, atau `core/location` |

Perintah Android yang dipakai dengan dependency verification strict, Gradle offline, JDK 26, SDK lokal, dan satu worker adalah:

```powershell
.\gradlew.bat --offline --dependency-verification=strict --max-workers=1 --no-daemon `
  '-Pkotlin.compiler.execution.strategy=in-process' `
  '-Dorg.gradle.jvmargs=-Xmx2g -XX:MaxMetaspaceSize=1g -XX:ActiveProcessorCount=4 -Dfile.encoding=UTF-8' `
  :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

## 5. Skenario pratinjau yang harus diperiksa pemilik

1. Play → tunggu 100% → lihat pembukaan pusat tombol.
2. Login salah → tetap di login dan mendapat pesan umum.
3. Daftar email contoh → kembali ke login → login dengan akun baru.
4. Login Google Nadia → masuk. Pilih Bima → daftar akun contoh → masuk.
5. Pengaturan → Profil saya → periksa slide vertikal, metode masuk, kendaraan, dan tombol keluar.
6. Lonceng → Notifikasi → atur jadwal → kembali.
7. Garasi → pilih Innova atau NMAX → detail membesar dari kartu → kembali ke Garasi.
8. Beranda → geser foto atau gunakan panah → nama, foto, dan indikator berpindah bersama.
9. Geser tab pendek dan lambat → gerak dibatalkan. Aktifkan reduced motion → perpindahan langsung tanpa dekorasi.

## 6. Batasan yang masih terbuka

- Project Supabase online belum tersambung. Login email online, konfirmasi email, GET `/v1/me`, Google OAuth nyata, RLS, dan pendaftaran pada provider belum diuji hosted.
- `supabase/config.toml` produksi tetap menutup signup. Overlay lokal tidak boleh disalin ke produksi tanpa review operator, migrasi, rollback, dan pengujian keamanan.
- GPS fisik telah dilaporkan berhasil pada versi sebelumnya oleh pemilik. Revisi ini belum mengukur konsumsi baterai atau benchmark frame pada perangkat fisik.
- Pratinjau iPhone Safari dapat dibuka lewat Wi-Fi privat. Build native dan pemasangan iPhone belum dilakukan karena memerlukan Mac/Xcode dan signing Apple.
- TalkBack, VoiceOver, Macrobenchmark, jaringan buruk, process death, dan pengujian hosted belum dijalankan pada sesi ini. Smoke test DOM melalui browser tidak dihitung sebagai PASS karena tab browser yang tersedia masih menunjuk ke salinan lama dan server Wi-Fi privat tidak aktif saat validasi.

## 7. Artefak

Artefak unduhan terbaru dibuat di folder lokal `Hasil-UI-LAJU/Strive-Akun`. Folder tersebut berisi APK debug, HTML mandiri, source Android Studio, source/pratinjau iOS, panduan, laporan pengujian, bukti, dan checksum SHA-256. Artefak ini adalah build debug untuk ditinjau, bukan rilis bertanda tangan.
