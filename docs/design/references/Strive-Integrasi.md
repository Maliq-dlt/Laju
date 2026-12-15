# Strive · Integrasi Android debug · 15 Desember 2026

Sumber tampilan adalah proyek pemilik Strive-App (Claude Code, 0.5) dan tangkapan layar di Hasil-UI-LAJU/Strive-0.5. Beranda, tab, foto, formulir, lembar detail dan statistik mengadaptasi UI tersebut. Acuan gerak [ScreenBench](https://screenbench.dev/studio/#motion) mengikuti Motion.kt dan Interaction.kt milik pemilik. Identitas dari design test.zip. Rincian aset di android/STRIVE_NOTICES.md. Perubahan integrasi memisahkan demo tanpa konfigurasi dari akun, menyesuaikan tinggi foto di layar pendek dan membatasi pergeseran konten tab. Tidak ada dependensi atau izin baru. Uji visual pada emulator, menunggu tinjauan pemilik.

R1.3–R1.5, R2.4, F01–09, F11 dan statistik. UI aktif berada di android/app/src/debug. android/preview adalah arsip demo terdahulu yang tidak dipakai oleh modul app. Kontrak tetap milik api-v1, tidak ada penulisan langsung ke tabel. Lihat android/STRIVE.md. Validasi hosted dan GPS fisik tetap terbuka.

## Strive GPS · 15 Desember 2026

Acuan pembuka adalah contoh React HoldToConfirm dari pemilik dan palet StudioDay/StudioNight proyek Strive-App. Interaksi Android diadaptasi ke Compose dengan satu ketukan, cincin 1,8 s dan perpindahan tanpa pantulan. Pembuka dilewati selama rekaman dan peninjauan. Acuan kedua adalah layar kendaraan Strive dari design test.zip yang diadaptasi oleh Claude Code. Foto Innova dan NMAX serta navigasi dipertahankan. Tidak mengambil aset baru atau memasang dependensi Android baru.

R2, F03–F07, TE19. APK debug tanpa konfigurasi memakai Room khusus perangkat serta izin lokasi yang telah ada. FLP tetap diutamakan. Jika Google Play Services tidak tersedia atau registrasi gagal pada mode perangkat, LocationManager.GPS_PROVIDER memasok sampel ke layanan dan reducer gps-1 yang sama. Tidak ada perubahan kebijakan pengukuran, migrasi, kontrak server, atau pengiriman dari database perangkat. Pengujian lapangan masih diperlukan.
