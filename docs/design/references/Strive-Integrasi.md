# Strive · Integrasi Android debug · 15 Desember 2026

Sumber tampilan adalah proyek pemilik Strive-App (Claude Code, 0.5) dan tangkapan layar di Hasil-UI-LAJU/Strive-0.5. Beranda, tab, foto, formulir, lembar detail dan statistik mengadaptasi UI tersebut. Acuan gerak [ScreenBench](https://screenbench.dev/studio/#motion) mengikuti Motion.kt dan Interaction.kt milik pemilik. Identitas dari design test.zip. Rincian aset di android/STRIVE_NOTICES.md. Perubahan integrasi memisahkan demo tanpa konfigurasi dari akun, menyesuaikan tinggi foto di layar pendek dan membatasi pergeseran konten tab. Tidak ada dependensi atau izin baru. Uji visual pada emulator, menunggu tinjauan pemilik.

R1.3–R1.5, R2.4, F01–09, F11 dan statistik. UI aktif berada di android/app/src/debug. android/preview adalah arsip demo terdahulu yang tidak dipakai oleh modul app. Kontrak tetap milik api-v1, tidak ada penulisan langsung ke tabel. Lihat android/STRIVE.md. Validasi hosted dan GPS fisik tetap terbuka.

## Strive GPS · 15 Desember 2026

Acuan pembuka adalah contoh React HoldToConfirm dari pemilik dan palet StudioDay/StudioNight proyek Strive-App. Interaksi Android diadaptasi ke Compose dengan satu ketukan, cincin 1,8 s dan perpindahan tanpa pantulan. Pembuka dilewati selama rekaman dan peninjauan. Acuan kedua adalah layar kendaraan Strive dari design test.zip yang diadaptasi oleh Claude Code. Foto Innova dan NMAX serta navigasi dipertahankan. Tidak mengambil aset baru atau memasang dependensi Android baru.

R2, F03–F07, TE19. APK debug tanpa konfigurasi memakai Room khusus perangkat serta izin lokasi yang telah ada. FLP tetap diutamakan. Jika Google Play Services tidak tersedia atau registrasi gagal pada mode perangkat, LocationManager.GPS_PROVIDER memasok sampel ke layanan dan reducer gps-1 yang sama. Tidak ada perubahan kebijakan pengukuran, migrasi, kontrak server, atau pengiriman dari database perangkat. Pengujian lapangan masih diperlukan.

## Revisi pembuka · menunggu tinjauan pemilik

R4.2 · N10 · U49. Sesuai arahan pemilik, pembuka Android memakai hitam murni dengan logo Strive putih, tanpa foto kendaraan atau teks tambahan. Logo menggunakan bentuk yang sudah ada di strive_logo.xml. Layar sistem Android 12+ juga menggunakan latar hitam dan versi putih dari tanda Strive. Ketukan tunggal mengisi cincin searah jarum jam selama 1,8 detik. Setelah 100%, lingkaran tombol Play membuka beranda dari pusat tombol hingga sudut terjauh. Durasi nominal satu detik dengan kurva monoton cubic-bezier(.40,0,.32,1). Animasi sistem yang dinonaktifkan melewati pengisian. Sesi perekaman aktif tetap melewati pembuka.

Uji jalan GPS di HP fisik dilaporkan berhasil oleh pemilik untuk versi sebelumnya. Belum ada pengukuran konsumsi baterai atau pembandingan akurasi perangkat yang terukur. Tidak ada perubahan pada jalur perekaman.

## Play dan pratinjau Safari · 15 Desember 2026

R4.2–R4.3, N10, U49, UX05 dan UX10. Menunggu tinjauan pemilik.

- [21st.dev](https://21st.dev/community/components?q=Play+button), web. Hasil Apple play button dari Reuno UI menjadi acuan untuk ikon tunggal di dalam tombol bundar. Ikon Phosphor Play yang sudah ada dipakai tanpa kode pihak ketiga tambahan.
- Strive Android, layar pembuka dan beranda dari adaptasi lokal design test.zip. Foto Innova dan NMAX tetap di dalam aplikasi. Pertahankan StudioDay dan StudioNight, Manrope serta Inter. Hindari kilatan putih satu layar, pantulan dan pembesaran seluruh foto. Pada skala teks besar, tab tetap memiliki nama aksesibilitas dan memakai ikon lebih besar.
- Pemilik memilih pratinjau Safari melalui Wi-Fi privat untuk Windows dan iPhone. Folder ios-preview hanya berisi pratinjau terpisah di luar P0, tanpa data akun, penyimpanan perjalanan, izin GPS, perubahan backend atau dependensi aplikasi baru. Lihat README di folder tersebut. APK dan pratinjau belum disetujui untuk publikasi.

## Revisi gerak · 15 Desember 2026

R4.2–R4.3, N10, U49, UX05, UX10. Pengguna melaporkan layar web tertahan setelah Play dan pergantian konten terasa terputus. Android dan pratinjau web ditinjau terpisah.

- [ScreenBench Studio](https://screenbench.dev/studio/#motion), web. Liquid Progress Ring, Liquid Tab Pill, Text Reveal dan Cover Flow menjadi acuan kesinambungan posisi. Hindari pantulan, perspektif ekstrem dan rotasi gambar.
- [Visual Explorer Motion](https://visualexplorer.app/?brief=kind%3AMotion%40Motion), web. Katalog Motion dan tampilan Playful Motion Experiment memberi acuan fokus pada satu lingkaran. Hindari pengulangan dekoratif dan distorsi teks. Tidak ada kode atau media yang disalin.
- Lingkaran 1,8 detik membuka halaman yang ikut membesar dari skala 0,34 ke 1 selama 1,08 detik. Gerak masuk halaman dan kendaraan berlangsung sekitar 360 ms. Logo, warna, foto dan isi dashboard dipertahankan. Di web, tab tujuan dan tab asal tampil bersama selama perpindahan. Jika browser menghentikan pembuka, tampilkan tujuan yang sudah tersedia. Pada mode gerak terbatas, masuk langsung. Menunggu tinjauan pemilik.

## Gerakan mengikuti sentuhan · 15 Desember 2026

R4.3, N10, U49, UX05 dan UX10. Revisi atas permintaan pemilik. Aplikasi tetap memakai Compose dan aset lokal. Tidak ada komponen eksternal baru. Menunggu tinjauan pemilik.

- [ScreenBench](https://screenbench.dev/studio/#motion), web. Pola Swipe Action dan Liquid Tab Pill untuk menyelaraskan perpindahan konten dan penanda tab. Hindari lentingan dan rotasi kartu.
- [Arc UI Motion](https://uiarc.dev/docs/motion), web. Perlambatan tanpa melewati tujuan dan dukungan reduced motion. Gunakan dua kurva monoton terpisah untuk lingkaran dan beranda.
- [Kobra Image Gallery](https://kobra.systems/components/image-gallery), [Visual Explorer Motion](https://visualexplorer.app/?brief=kind%3AMotion%40Motion) dan [21st Play](https://21st.dev/community/components?q=Play+button) ditinjau untuk galeri, urutan gerak dan fokus pada satu tombol. Tidak menyalin kode atau aset. Profiles Gallery digunakan untuk menilai relevansi logo saja.
- Pengisian 920 ms, pembukaan 880 ms. Gelombang tipis mengikuti tepi lingkaran satu kali. Zoom mengikuti sedikit di belakang. Perubahan tab dan kendaraan mempertimbangkan arah, jarak serta kecepatan saat dilepas. Geseran pendek yang lambat dibatalkan. Tidak memengaruhi pengukuran GPS atau kontrak data.

## Profil dan gerak antarlayar · R4.3

UI01–03, UI07, N10, U49, UX05, UX10 dan ST01. Melanjutkan acuan ScreenBench untuk progres bersama serta Kobra untuk galeri di atas. Nama dan foto mengikuti satu posisi geser. Detail Garasi dan pengingat muncul dari kartu dan lonceng. Penutupan detail kembali ke Garasi. Perubahan hanya pada klien dan pratinjau, tanpa pustaka tambahan.

Persetujuan pemilik meminta login sebelum akses utama dan simulasi yang terpisah. Di Android, email yang berhasil masuk hanya dipakai sebagai label profil di memori. Supabase Auth mengelola identitas. GET /v1/me harus mengembalikan pemilik yang cocok dan status ACTIVE sebelum klien membuka layar data. Pendaftaran tetap tertutup. Verifikasi awal setelah proses baru memerlukan koneksi. Pengujian hosted dan tinjauan pemilik masih diperlukan.

## Validasi akun dan profil · R4.3

Fitur login dan profil mengikuti keputusan pemilik pada 16 Desember 2026. APK debug menyediakan email/password dan alur daftar email sebagai panggilan tambahan ke Supabase Auth. `supabase/config.toml` dan migrasi canonical tetap tidak berubah. Pendaftaran mandiri hanya boleh diuji dengan overlay `supabase/config.signup-preview.toml` dan trigger `supabase/local-signup-preview.sql` pada proyek lokal atau proyek uji terpisah. Konfirmasi email tetap diwajibkan. Login Google memakai PKCE, deep link `strive://auth/callback`, dan provider harus diaktifkan operator. Setelah autentikasi, klien memanggil `GET /v1/me` dan hanya membuka Garasi bila owner cocok serta status ACTIVE. Email yang tidak terdaftar ditolak.

Pratinjau Safari memakai `demo-auth.js` yang seluruhnya lokal dan volatil. Ia menyediakan akun email contoh, akun Google contoh, pendaftaran email, pendaftaran Google contoh, profil, dan logout. Tidak ada kredensial nyata, GPS, Supabase, atau sinkronisasi. Profil memakai slide vertikal yang terpisah dari flight/zoom foto kendaraan. Pembuka dan perpindahan tab mempertahankan kurva monoton serta reduced-motion.

## Status verifikasi akhir · 16 Desember 2026

Build Android debug, unit test, lint, syntax JavaScript, dan tiga tes autentikasi demo sudah dijalankan. Validasi hosted Supabase, Google OAuth asli, perangkat iPhone, TalkBack, Macrobenchmark, konsumsi baterai, dan uji GPS lapangan untuk revisi ini belum dijalankan. Artefak hasil validasi berada di `Hasil-UI-LAJU/Strive-Akun` di luar checkout repository.
