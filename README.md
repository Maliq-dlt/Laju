# Strive

Catat perjalanan motor atau mobil, lihat estimasi odometer, dan pantau kapan kendaraan perlu diservis berdasarkan jarak atau waktu. **Strive masih dalam tahap prototipe.** Nama LAJU tetap digunakan pada repositori, paket Android dan kontrak API.

## Android dan iOS

Keduanya memakai empat tab yang sama, yaitu Beranda, Garasi, Riwayat dan Pengaturan. Foto Innova dan NMAX, font serta ikon berasal dari aset Android. Kesamaan tampilan di perangkat fisik belum diuji.

| Fitur | Android · Kotlin dan Compose (debug) | iPhone · Safari atau SwiftUI dengan WKWebView |
|---|---|---|
| Akun | Email dan Google PKCE sesuai konfigurasi Supabase | Profil simulasi tanpa koneksi ke penyedia akun |
| Garasi | Room per akun, bisa dibuka offline setelah login terverifikasi | Data contoh selama halaman terbuka |
| Perjalanan | GPS, layanan latar depan dan pemulihan sesi | Simulasi tanpa sensor |
| Servis dan riwayat | Pengingat, draf offline, riwayat dan sinkronisasi melalui WorkManager | Jadwal dan riwayat contoh tanpa sinkronisasi atau notifikasi sistem |

## Coba demo tanpa akun

Jalankan dari root repositori dengan Node.js.

```powershell
node ios-preview/prepare.mjs
node ios-preview/build-offline.mjs
Start-Process .\ios-preview\Strive-Offline.html
```

Di halaman demo, pilih **Play**, lalu **Isi akun contoh** dan **Masuk**. Semua data hanya sintetis dan tidak dikirim ke server. Untuk Safari iPhone di Wi-Fi privat, ikuti panduan [ios-preview/README.md](ios-preview/README.md).

## Jalankan Android

Buka [android/](android/) di Android Studio. Pilih modul `app` dan varian `debug` untuk menjalankan Strive di emulator atau perangkat Android 8 ke atas. Layar Strive berada di [sumber debug](android/app/src/debug/java/id/laju/preview/). Varian rilis belum memuat antarmuka ini.

Tanpa konfigurasi Supabase, isian login dinonaktifkan. Ikuti [panduan Android](android/STRIVE.md) untuk mengatur `laju.supabaseUrl` dan `laju.supabasePublishableKey` di luar Git, lalu build ulang. Login pertama memerlukan internet dan verifikasi akun aktif melalui `/v1/me`. Logout mengunci data lokal dan mempertahankan antrean sinkronisasi.

## Verifikasi

Jalankan dari root repositori. Pilih salah satu perintah PowerShell sesuai cakupan yang diperlukan.

```powershell
# Backend lokal dengan Docker Desktop dan Deno 2.9.9
powershell -NoProfile -File .\check.ps1

# Backend sekaligus build debug, lint dan tes JVM Android
powershell -NoProfile -File .\check.ps1 -Android

# Pratinjau web
node --check ios-preview/web/app.js
node --test ios-preview/demo-auth.test.cjs
```

Android memerlukan JDK 17 atau lebih baru, SDK API 37 dan Build Tools 36.0.0. Proyek menyertakan Gradle Wrapper 9.8.0. Lihat [hasil verifikasi dan batas pengujian](docs/IMPLEMENTATION_STATUS.md).

## Panduan kontributor

- [Android](android/app/src/main/java/id/laju/) memuat logika odometer, GPS, sesi, penyimpanan lokal dan sinkronisasi.
- [Backend Supabase](supabase/) memakai PostgreSQL 17, Auth dan Edge Functions. Lihat [kontrak API](contracts/openapi.yaml) dan [prosedur operasional](docs/OPERATIONS.md).
- [Kebutuhan produk](docs/PRD.md), [arsitektur](docs/ARCHITECTURE.md), [pengujian](docs/TESTING.md) dan [keamanan](docs/SECURITY.md) menjelaskan persyaratan proyek.
- [Lisensi pihak ketiga](THIRD_PARTY_NOTICES.md) dan [atribusi aset Strive](android/STRIVE_NOTICES.md) mencatat sumber yang digunakan.
