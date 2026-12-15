# Strive · Android dan Supabase

## Membuka aplikasi
APK Strive-debug.apk adalah build debug tanpa konfigurasi. Tanda **Demo** di sebelah logo menunjukkan data contoh selama sesi. Semua simulasi (termasuk antrean bengkel) terpisah dari akun, tidak dikirim dan tidak dimigrasikan. Untuk menguji tampilan, coba Garasi, Riwayat, Bengkel, Statistik dan Pengaturan → Kurangi gerakan. Aplikasi memakai ID tim id.laju.prototype. Jika HP sudah memiliki build bertanda tangan lain, gunakan emulator baru agar data lama tidak hilang.

Ekstrak ZIP ke folder pendek dan buka folder **Strive** di Android Studio. Gunakan Gradle Wrapper 9.8.0, JDK lengkap dengan jlink, SDK Android 37 dan Build Tools 36.0.0. Pilih modul **app** dan varian **debug**. Hubungkan HP Android 8 atau lebih baru dengan Debugging USB atau pilih emulator, lalu tekan Run. Untuk merekam, pilih perangkat dengan Google Play Services. Matikan Debugging USB setelah selesai.

## Mengaktifkan akun nanti

1. Gunakan proyek uji milik tim. Proyek harus sudah memiliki migrasi, role runtime, Supabase Auth dengan akun uji tertutup, dan Edge Function **api-v1** dari repositori tim. Database PostgreSQL kosong saja belum cukup. Rincian penyiapan server ada di docs/OPERATIONS.md di repositori. Paket ini tidak menjalankan migrasi atau deploy.
2. Ambil Project URL dan Publishable key dari pengaturan Supabase. Isi dua properti berikut dalam **%USERPROFILE%\.gradle\gradle.properties** pada komputer pengembang (atau gradle.properties di Gradle User Home jika diubah). Ganti kedua contoh sebelum menyimpan. Jangan menaruhnya di Git.

```properties
laju.supabaseUrl=https://REFERENSI-PROYEK.supabase.co
laju.supabasePublishableKey=sb_publishable_GANTI_DENGAN_KUNCI_PUBLIK
```

3. URL hanya berisi alamat proyek. Aplikasi menambahkan /auth/v1 dan /functions/v1/api-v1. Gunakan publishable key baru. Jangan masukkan service_role, kunci sb_secret, kata sandi database, token akun atau URL koneksi PostgreSQL.
4. Sync Gradle, lalu Run ulang **app/debug**. APK yang sudah dipasang tidak membaca properti komputer secara otomatis. Saat konfigurasi aktif, aplikasi meminta login. Data demo tidak tersedia dalam mode akun. Jika perlu kembali ke demo, hapus hanya dua baris tersebut dan bangun ulang. Gunakan emulator berbeda bila berganti proyek.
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

Tanggal 15 Desember 2026, klien Strive dan backend tim diuji dengan emulator API 36, PostgreSQL 17, GoTrue dan PostgREST sementara dalam Docker lokal. Salinan uji terpisah dengan ID id.laju.looptest menggunakan HTTPS loopback, sertifikat uji terbatas pada 127.0.0.1 dan adb reverse. Layanan uji memakai handler api-v1 asli. APK demo dan kode sumber untuk hosted tidak menyertakan konfigurasi loopback. Tidak ada server pengujian yang dibiarkan terbuka. Pengujian hosted dan rilis bertanda tangan masih diperlukan.
