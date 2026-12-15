# Strive · Integrasi Android debug · 15 Desember 2026

Sumber tampilan adalah proyek pemilik Strive-App (Claude Code, 0.5) dan tangkapan layar di Hasil-UI-LAJU/Strive-0.5. Beranda, tab, foto, formulir, lembar detail dan statistik mengadaptasi UI tersebut. Acuan gerak [ScreenBench](https://screenbench.dev/studio/#motion) mengikuti Motion.kt dan Interaction.kt milik pemilik. Identitas dari design test.zip. Rincian aset di android/STRIVE_NOTICES.md. Perubahan integrasi memisahkan demo tanpa konfigurasi dari akun, menyesuaikan tinggi foto di layar pendek dan membatasi pergeseran konten tab. Tidak ada dependensi atau izin baru. Uji visual pada emulator, menunggu tinjauan pemilik.

R1.3–R1.5, R2.4, F01–09, F11 dan statistik. UI aktif berada di android/app/src/debug. android/preview adalah arsip demo terdahulu yang tidak dipakai oleh modul app. Kontrak tetap milik api-v1, tidak ada penulisan langsung ke tabel. Lihat android/STRIVE.md. Validasi hosted dan GPS fisik tetap terbuka.
