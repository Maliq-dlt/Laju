# Strive · Android dan Supabase

## Membuka aplikasi
Ketuk Play untuk membuka Strive. Login pertama memerlukan koneksi. Aplikasi memeriksa pemilik dan status ACTIVE lewat GET /v1/me sebelum menyimpan sesi dan memulai sinkronisasi. Pada proyek produksi, pendaftaran tetap ditutup dan akun dibuat pengelola melalui prosedur di docs/OPERATIONS.md. Overlay lokal yang disetujui pemilik menyediakan pendaftaran email dengan konfirmasi untuk uji terpisah. Login Google memerlukan provider aktif dan izin redirect aplikasi untuk strive://auth/callback dengan parameter state per percobaan. GoTrue menambahkan code ke URL tersebut. Jika browser ditutup, pilih Batalkan login Google untuk mencoba lagi. Lihat Pengaturan → Profil saya untuk memeriksa email yang digunakan masuk dan jumlah kendaraan. Keluar dari akun melalui Pengaturan.

Tanpa konfigurasi Supabase, APK tetap di layar masuk dan isian dinonaktifkan. Jangan mengganti APK GPS lokal di HP utama jika masih memerlukan akses ke rekamannya. Data lama tidak dihapus atau dipindahkan. Gunakan emulator terpisah untuk pengujian. Demo interaktif dengan data sintetis tersedia terpisah di Strive-Offline.html. Jangan masukkan email atau kata sandi pribadi di demo.

Setelah login berhasil, email dan penanda proyek disimpan di sesi terenkripsi yang sama. Garasi dapat dibuka kembali tanpa internet di perangkat, akun, dan proyek tersebut. Sesi lama tanpa penanda memerlukan satu kali login ulang. Logout mengunci data dan mempertahankan antrean lokal. Saat offline, aplikasi belum dapat mengetahui pencabutan akun. Penolakan sesi atau akun nonaktif saat memperbarui garasi mengharuskan login ulang. Tombol untuk menghentikan rekaman tersedia bila aplikasi dibuka kembali saat perjalanan aktif.

1. Tambah kendaraan atau pilih dari garasi. Ketuk kartunya untuk membuka detail. Tombol kembali mengarah ke Garasi.
2. Geser foto untuk berganti kendaraan dan geser di luar foto untuk berpindah tab. Ketuk lonceng untuk melihat pengingat servis.
3. Ketika berhenti di tempat terbuka pilih Mulai perjalanan dan berikan izin lokasi presisi. Kunci layar saat berkendara dan hentikan hanya saat sudah berhenti aman.
4. Periksa ringkasan di Riwayat dan status sinkronisasi. Rekaman yang terputus dapat membutuhkan peninjauan.

Ekstrak ZIP ke folder pendek dan buka folder **Strive** di Android Studio. Gunakan Gradle Wrapper 9.8.0, JDK lengkap dengan jlink, SDK Android 37 dan Build Tools 36.0.0. Pilih modul **app** dan varian **debug**. Hubungkan HP Android 8 atau lebih baru dengan Debugging USB atau pilih emulator, lalu tekan Run. Gunakan GPS fisik untuk uji lapangan. Mode akun memerlukan Google Play Services. Matikan Debugging USB setelah selesai.

## Mengaktifkan akun nanti

1. Gunakan proyek uji milik tim. Proyek harus sudah memiliki migrasi, role runtime, Supabase Auth dengan akun uji tertutup, dan Edge Function **api-v1** dari repositori tim. Database PostgreSQL kosong saja belum cukup. Rincian penyiapan server ada di docs/OPERATIONS.md di repositori. Paket ini tidak menjalankan migrasi atau deploy.
2. Ambil Project URL dan Publishable key dari pengaturan Supabase. Isi dua properti berikut dalam **%USERPROFILE%\.gradle\gradle.properties** pada komputer pengembang (atau gradle.properties di Gradle User Home jika diubah). Ganti kedua contoh sebelum menyimpan. Jangan menaruhnya di Git.

```properties
laju.supabaseUrl=https://REFERENSI-PROYEK.supabase.co
laju.supabasePublishableKey=sb_publishable_GANTI_DENGAN_KUNCI_PUBLIK
```

3. URL hanya berisi alamat proyek. Aplikasi menambahkan /auth/v1 dan /functions/v1/api-v1. Gunakan publishable key baru. Jangan masukkan service_role, kunci sb_secret, kata sandi database, token akun atau URL koneksi PostgreSQL.
4. Sync Gradle, lalu Run ulang **app/debug**. APK yang sudah dipasang tidak membaca properti komputer secara otomatis. Saat konfigurasi aktif, aplikasi meminta login. Data demo tidak tersedia dalam mode akun. Gunakan emulator berbeda bila berganti proyek.
5. Untuk build dari PowerShell di direktori proyek, jalankan perintah berikut. Build awal perlu koneksi internet untuk dependensi.

```powershell
.\gradlew.bat --no-daemon --dependency-verification=strict :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

APK berada di app/build/outputs/apk/debug/app-debug.apk. Varian release tetap mengikuti implementasi tim sebelumnya.

## Skenario verifikasi di proyek uji

- Masuk dengan akun uji. Tambahkan Yamaha NMAX 155 sebagai motor, isi odometer 998 km. Buat jadwal jarak dengan servis terakhir 900 km dan interval 100 km. Pastikan sisa 2 km. Tambahkan mobil dan periksa bahwa kedua odometer terpisah. Foto adalah ilustrasi berdasarkan jenis, bukan foto yang diunggah.
- Buka akun yang sama di perangkat uji kedua untuk memeriksa data server. Perangkat kedua tidak otomatis berhak merekam kendaraan pertama. Akun berbeda harus mempunyai garasi terpisah.
- Mulai perjalanan di perangkat sumber setelah memberikan izin lokasi presisi. Hentikan setelah berhenti dengan aman. Data aktual bergantung pada GPS. Periksa riwayat dan status sinkronisasi. Jangan memasukkan angka demo sebagai perjalanan nyata.
- Simpan draf servis saat luring. Buka ulang aplikasi. Pastikan target belum berubah. Setelah tersambung dan perjalanan tersinkron, buka kembali draf dan konfirmasi. Periksa catatan pada Riwayat → Servis dan target baru. Jika jaringan terputus, gunakan **Kirim ulang perubahan** di sesi yang sama. Setelah aplikasi dimulai ulang periksa hasil sinkronisasi sebelum membuat kendaraan atau koreksi lagi.
- Koreksi odometer memerlukan alasan dan konfirmasi. Membaca pengingat tidak menutup jadwal. Data akun dan antrean tetap dipisahkan oleh Room dan SessionManager tim.
- Riwayat server ditampilkan dari hasil API, dilengkapi perjalanan lokal. Detail riwayat cloud perlu dimuat ulang setelah aplikasi ditutup. Klien tim saat ini mengembalikan satu halaman daftar servis. Statistik didasarkan pada perjalanan yang berhasil dimuat. Pemesanan bengkel dan entri manual perjalanan simulasi tidak mempunyai endpoint bisnis tersendiri. Mode akun hanya menampilkan fitur yang didukung.

## Pemeriksaan lokal tanpa akun

Tes kontrak HTTP memakai loopback JVM dan respons sintetis. Tes Android berikut menggunakan dua file Room acak khusus pengujian di emulator dan membersihkannya setelah selesai. Jalankan hanya di emulator uji. Ganti SERIAL dengan serial emulator.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am instrument -w id.laju.prototype.test/id.laju.preview.RoomIntegrationRunner
```

## Data contoh untuk proyek uji privat

Hanya jalankan pada proyek uji baru yang disetujui pemilik. Gunakan metode provisioning di docs/OPERATIONS.md §3–5 repositori tim. Pastikan role laju_runtime sudah dibuat sebelum tiga migrasi, Auth menggunakan ES256 dan signup tertutup. Atur LAJU_RUNTIME_DB_URL serta LAJU_AUTH_ISSUER di Edge, pastikan kunci publik untuk panggilan Auth oleh Edge tersedia, deploy api-v1 dan siapkan akun Auth uji yang dipetakan ke laju_private.accounts. Tidak ada kata sandi atau kunci DB dalam APK.

1. Bangun ulang dengan dua properti proyek uji. Jalankan pada emulator uji. Masuk ke akun uji khusus dan pastikan garasi kosong.
2. APK instrumentasi terpisah memeriksa bahwa URL dan ID pengguna uji sesuai dengan sesi yang aktif. Operator harus memasukkan origin tanpa garis miring akhir dan UUID akun uji yang ditentukan sebelumnya. Jangan memakai akun atau proyek produksi.
3. Dari direktori Android jalankan perintah berikut. Ganti SERIAL, ORIGIN_UJI dan UUID_UJI. Tidak ada token yang diminta.

```powershell
.\gradlew.bat --no-daemon --dependency-verification=strict :app:assembleDebugAndroidTest
adb -s SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am instrument -w -e action seedTestGarage -e testOrigin ORIGIN_UJI -e testOwner UUID_UJI id.laju.prototype.test/id.laju.preview.RoomIntegrationRunner
```

4. Buka ulang aplikasi. Garasi berisi Toyota Innova Zenix 18.752 km dengan target 20.000 km serta Yamaha NMAX 155 998 km dengan target 1.000 km. Tidak ada perjalanan GPS buatan. Pengisian mengikuti API dan izin masing-masing akun. Setiap operasi berdiri sendiri. Bila terputus, periksa hasil dan jalankan kembali pada akun serta perangkat yang sama. Proses melanjutkan contoh yang belum lengkap dan berhenti bila ada kendaraan di luar contoh. Jangan hapus data pengguna.
5. Akun lain tetap kosong dan dapat menambahkan kendaraan lewat formulir. Hapus APK instrumentasi dari emulator setelah pengujian. Proyek aplikasi utama tidak memuat alat pengisian contoh ini.

## Batas pengujian

Tanggal 15 Desember 2026, klien Strive dan backend tim diuji dengan emulator API 36, PostgreSQL 17, GoTrue dan PostgREST sementara dalam Docker lokal. Salinan uji terpisah dengan ID id.laju.looptest menggunakan HTTPS loopback, sertifikat uji terbatas pada 127.0.0.1 dan adb reverse. Layanan uji memakai handler api-v1 asli. APK uji dan kode sumber untuk hosted tidak menyertakan konfigurasi loopback. Tidak ada server pengujian yang dibiarkan terbuka. Pengujian hosted dan rilis bertanda tangan masih diperlukan.

## Status peninjauan

Pengujian jalan dilaporkan pemilik untuk versi GPS sebelumnya. Verifikasi akun online, perangkat fisik dan baterai masih terbuka untuk revisi ini. Tidak ada push sebelum tinjauan pemilik.
