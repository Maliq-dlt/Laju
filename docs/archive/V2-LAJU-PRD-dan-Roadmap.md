# LAJU — PRD dan roadmap aplikasi Android

**Perekaman perjalanan dan pengingat servis untuk motor dan mobil**  
IN255 Proses Bisnis · Kelompok 4 Orang Majus dari Timur  
Versi 2.0 · 14 Desember 2026 · Usulan untuk ditinjau tim

LAJU membantu pemilik menjawab “berapa kilometer lagi menuju servis?” Aplikasi merekam perjalanan meskipun koneksi terputus. Setiap perjalanan sah menambah estimasi odometer satu kali. Pengingat tetap aktif sampai pemilik mencatat servis.

**Contoh simulasi.** Motor berangkat dengan estimasi 998 km. Perjalanan 2 km mencapai target 1.000 km. Jika pemilik melakukan servis saat itu dan interval uji 100 km, target berikutnya menjadi 1.100 km.

## Ringkasan rekomendasi

- **Android lebih dahulu.** Gunakan Kotlin, Jetpack Compose dan Material 3. Integrasi langsung dengan layanan lokasi serta pengujian layar terkunci menjadi alasan utama. React Native tetap relevan jika Android dan iOS perlu dirilis bersama.
- **Perekaman saat luring.** Gunakan Fused Location Provider, perbarui angka di layar melalui StateFlow, lalu simpan sesi ke Room. Interval lokasi awal yang diminta adalah 1 detik. Perangkat menentukan frekuensi aktual.
- **Backend dan database.** Uji Rust, Axum, Tokio dan SQLx selama dua hari dengan PostgreSQL dan Supabase Auth. Keputusan adopsi mengikuti hasil transaksi dan kemampuan tim menjalankan ulang pengujian.
- **UI dan UX.** Utamakan sisa kilometer, status GPS dan tindakan mencatat servis. Warna, tipografi, ikon serta tata letak akhir mengikuti referensi UI yang akan diberikan.
- **Jadwal.** Usulan empat minggu mengasumsikan empat anggota dan 20 hari kerja efektif. Kecepatan aplikasi, akurasi GPS dan konsumsi daya masih perlu diukur pada ponsel fisik.

## Daftar isi

**Produk dan proses bisnis**

- [Keputusan produk](#keputusan-produk)
- [Siapa yang dilayani LAJU](#siapa-yang-dilayani-laju)
- [Kebutuhan yang harus terpenuhi](#kebutuhan-yang-harus-terpenuhi)
- [Dari perjalanan ke siklus servis](#dari-perjalanan-ke-siklus-servis)
- [Aturan jarak dan pengingat](#aturan-jarak-dan-pengingat)

**Teknologi dan arsitektur**

- [Kapan memilih Compose dan Rust](#kapan-memilih-compose-dan-rust)
- [Stack untuk implementasi Android](#stack-untuk-implementasi-android)
- [Jalur data dari ponsel ke server](#jalur-data-dari-ponsel-ke-server)
- [Respons layar dan waktu tunggu GPS](#respons-layar-dan-waktu-tunggu-gps)
- [Mengolah sinyal tanpa jarak palsu](#mengolah-sinyal-tanpa-jarak-palsu)
- [Izin, layar terkunci, dan pemulihan](#izin-layar-terkunci-dan-pemulihan)
- [Sinkronisasi tanpa hitungan ganda](#sinkronisasi-tanpa-hitungan-ganda)
- [Data dan batas akses](#data-dan-batas-akses)
- [Kontrak HTTP versi pertama](#kontrak-http-versi-pertama)

**UI, kinerja dan implementasi**

- [Alur layar dan tindakan pengguna](#alur-layar-dan-tindakan-pengguna)
- [Gaya dan interaksi antarmuka](#gaya-dan-interaksi-antarmuka)
- [Definisi cepat, mulus, dan akurat](#definisi-cepat-mulus-dan-akurat)
- [Roadmap empat minggu](#roadmap-empat-minggu)

**Pengujian dan referensi**

- [Pengujian dan bukti Sprint 5](#pengujian-dan-bukti-sprint-5)
- [Daftar uji penerimaan](#daftar-uji-penerimaan)
- [Bukti awal dan keputusan yang masih terbuka](#bukti-awal-dan-keputusan-yang-masih-terbuka)
- [Bahan dan dokumentasi teknis](#bahan-dan-dokumentasi-teknis)

## Keputusan produk

Pemilik memilih satu kendaraan, merekam perjalanan, lalu melihat sisa jarak menuju servis. Angka di layar harus tetap berguna saat jaringan terputus, dan satu perjalanan hanya boleh menambah odometer satu kali.

### Apa yang berubah dari rancangan awal

Panduan awal memilih React Native dan Expo untuk dua platform. Ringkasan 14 Desember sudah mengusulkan Compose dan Rust. Pemilik proyek kini memprioritaskan Android. Tim akan menguji Rust pada transaksi perjalanan serta mengukur respons layar, waktu tunggu GPS, dan jaringan secara terpisah.

| Keputusan | Pilihan utama | Dampak bagi tim |
|---|---|---|
| Aplikasi | Kotlin dan Jetpack Compose | Satu aplikasi Android. Izin, sensor, dan layanan rekam mengikuti siklus hidup Android secara langsung. |
| Tampilan | Material 3 dan Navigation 3 | Alur, keterbacaan, dan aksesibilitas ditetapkan sekarang. Tema visual mengikuti referensi pengguna. |
| Lokasi | Fused Location Provider | Hitung jarak dan tampilkan status dari ponsel tanpa menunggu API. Uji ketelitian dan daya di jalan. |
| Penyimpanan | Room 3 serta PostgreSQL di Supabase | Room melindungi sesi lokal. PostgreSQL mengesahkan jarak, pengingat, dan servis per kendaraan. |
| Layanan | Rust, Axum, Tokio, SQLx | Mulai dengan satu transaksi ujung ke ujung. Pertahankan pembanding TypeScript bila tersedia sampai Rust lolos uji. |

### Kapan demo dianggap berhasil

Pemilik merekam perjalanan motor saat layar terkunci. Setelah internet pulih, satu perjalanan memicu satu pengingat. Servis menutup siklusnya. Ketika pemilik beralih ke mobil, data mobil tetap sama. Kegagalan izin atau GPS harus terlihat dan bisa ditindaklanjuti.

> **Batas dokumen.** Ini adalah spesifikasi dan rencana uji. Target kinerja belum menjadi hasil pengukuran. Desain visual akhir masih menunggu referensi UI, dan interval contoh belum menjadi rekomendasi teknis untuk kendaraan tertentu.

## Siapa yang dilayani LAJU

Pemilik kendaraan membutuhkan jawaban yang spesifik untuk motor atau mobilnya. Ia perlu tahu kendaraan mana yang mendekati waktu servis, seberapa mutakhir estimasinya, dan hal yang harus dilakukan setelah pulang dari bengkel.

### Dari proses lama ke proses usulan

| Titik masalah | Risiko bagi pemilik | Tindakan LAJU |
|---|---|---|
| Catatan perjalanan terpisah dari jadwal servis | Pemilik harus menghitung ulang sisa kilometer setiap kali berkendara. | Simpan satu jadwal per kendaraan dan hitung sisa jarak setelah perjalanan diterima. |
| Internet terputus atau respons hilang | Perjalanan bisa hilang atau tercatat dua kali saat dikirim ulang. | Simpan di perangkat, antrekan ringkasan, dan gunakan identitas perjalanan yang sama. |
| GPS ponsel tidak sama dengan panel kendaraan | Perjalanan yang terlewat, salah kendaraan, atau gangguan sinyal menggeser estimasi. | Tampilkan sumber, kualitas, dan saat sinkronisasi. Rekonsiliasi dengan angka panel saat servis. |
| Pengingat sudah dibaca | Kebutuhan servis berisiko dianggap selesai sebelum kendaraan dirawat. | Pisahkan tanda dibaca dari konfirmasi pekerjaan servis yang benar-benar selesai. |

### Dasar dan batas bukti

- **Sprint 1–2 dan BPMN Strava** memberi pola perekaman, pemeriksaan sumber, antrean, dan pengiriman ulang. LAJU tidak mengunggah perjalanan kendaraan ke Strava.
- **Sprint 3 HZ Garage** mendukung kebutuhan pencatatan dan pencarian riwayat. Wawancara membahas pengecatan ulang. Interval servis motor dan mobil masih perlu rujukan lain.
- **Sprint 4–5.** Status artefak final Sprint 4 perlu dikonfirmasi. Siapkan demo Sprint 5 dengan hasil simulasi dan uji perangkat yang dibedakan secara jelas.

### Batas rilis pertama

**Rilis pertama** mencakup akun, beberapa kendaraan, satu jadwal umum per kendaraan, GPS ponsel, mode luring, riwayat, dan pengingat. **Tahap berikutnya** dapat mencakup iOS, jadwal per komponen atau waktu, peta rute, perangkat eksternal, dan notifikasi jarak jauh. Operasi bengkel, pembayaran, serta pelacakan otomatis sepanjang hari berada di luar LAJU.

> **Validasi sebelum digunakan.** Kumpulkan bukti untuk minimal satu motor dan satu mobil. Jika pabrikan menetapkan kilometer atau bulan, mana yang tercapai dahulu, tampilkan keterbatasan jadwal berbasis jarak secara jelas.

## Kebutuhan yang harus terpenuhi

Seluruh kebutuhan berikut wajib untuk uji penerimaan Android. Kode di kolom kiri menghubungkan keputusan produk dengan pengujian, kontrak API, dan demonstrasi.

| ID | Sebagai pemilik, saya ingin… | Kriteria penerimaan |
|---|---|---|
| F01 | Masuk dan mengelola akun sendiri | Daftar, masuk, dan keluar melalui Supabase Auth. Akun lain tidak dapat membaca, mengubah, atau menerima notifikasi kendaraan saya. |
| F02 | Menyiapkan motor dan mobil | Simpan jenis, nama, bacaan panel awal, km servis terakhir, interval positif, dan sumber. Jika jadwal belum lengkap, tampilkan “Jadwal belum diatur”. |
| F03 | Memilih kendaraan sebelum jalan | Perlihatkan nama dan sumber sebelum Mulai. Hanya satu sesi berjalan per ponsel. Kendaraan dan sumber terkunci hingga sesi berhenti. |
| F04 | Melihat kemajuan tanpa internet | Selama sesi, tampilkan durasi, jarak yang diterima, status lokasi, dan kecepatan jika tersedia. Layar terkunci tetap dapat merekam melalui layanan lokasi. |
| F05 | Menyelamatkan rekaman | Tombol Akhiri menyimpan ringkasan dan antrean dalam satu transaksi. Setelah aplikasi dibuka lagi, sesi terputus dapat ditinjau tanpa mengarang jarak yang hilang. |
| F06 | Mengetahui hasil sinkronisasi | Bedakan lokal, mengantre, terkirim, dan perlu ditinjau. Pengiriman ulang atau dua ketukan hanya menghasilkan satu penambahan jarak. |
| F07 | Melihat sisa jarak dan pengingat | Tampilkan jarak tersisa, tepat jatuh tempo, atau jarak terlewat. Satu pengingat per siklus. Membaca tidak menghapus kebutuhan servis. |
| F08 | Mencatat servis lebih awal atau terlambat | Simpan waktu, angka panel, jenis pekerjaan, dan catatan opsional. Tutup siklus yang sesuai. Hitung target baru dari bacaan aktual. |
| F09 | Membuka riwayat dan rincian | Per kendaraan, tampilkan perjalanan, status, waktu, jarak, durasi, rata-rata, puncak jika tersedia, dan daftar servis. Urutkan terbaru dahulu. |
| F10 | Mengendalikan penggunaan data | Akses riwayat tanpa izin lokasi. Hentikan pengambilan posisi saat sesi berakhir. Izinkan penolakan notifikasi tanpa menghilangkan pengingat di aplikasi. |

> **Prioritas bila waktu terbatas.** Dahulukan rekam, simpan lokal, kirim sekali, pengingat, dan servis. Pangkas peta, push, dan animasi tambahan sebelum mengurangi pemeriksaan atas jarak atau pemisahan akun.

## Dari perjalanan ke siklus servis

Pemilik mengendalikan awal dan akhir perjalanan. Ponsel menangani rekaman tanpa bergantung pada jaringan. Server menetapkan perubahan kilometer yang sah dan siklus servis yang berlaku.

| Tahap | Pemilik | Android | API dan PostgreSQL |
|---|---|---|---|
| 1. Pilih | Tentukan kendaraan saat berhenti. | Muat pilihan, jadwal, dan sumber aktif dari Room. | Periksa kepemilikan dan identitas sumber ketika tersambung. |
| 2. Mulai | Izinkan lokasi presisi dan ketuk Mulai. | Buat ID sesi, cek GPS, lalu tunggu posisi yang layak. | Tahap ini tidak memerlukan respons jaringan untuk kendaraan yang sudah terdaftar. |
| 3. Rekam | Berkendara tanpa mengoperasikan layar. | Saring sampel, hitung jarak, simpan titik pemulihan dan status sinyal. | Tidak menerima koordinat langsung. |
| 4. Akhiri | Berhenti dengan aman dan akhiri sesi. | Simpan ringkasan dan tugas kirim. Jika luring, pertahankan antrean. | Saat terkoneksi, periksa identitas perjalanan, urutan waktu, dan kualitas. |
| 5. Sahkan | Periksa hasil dan pesan kesalahan. | Tampilkan hasil lokal terpisah dari angka yang sudah disahkan. | Jika baru dan valid, tambahkan jarak dan evaluasi jadwal dalam satu transaksi. |
| 6. Ingatkan | Baca pengingat kendaraan tersebut. | Tampilkan target dan tindakan Catat servis. | Pertahankan satu pengingat sampai siklus benar-benar ditutup. |
| 7. Servis | Masukkan bacaan panel setelah servis. | Tunjukkan perbedaan dan pratinjau target baru. | Simpan riwayat, tutup pengingat lama, dan buka siklus berikutnya. |

### Tiga jalur ketika ada gangguan

**GPS buruk** menahan penambahan segmen. **Internet putus** mempertahankan data yang sudah layak di antrean. **Server menolak** menampilkan alasan dan menjaga odometer tetap utuh. Pengguna dapat meninjau hasil atau membuang rekaman yang belum disahkan setelah konfirmasi.

> **Contoh status luring.** “Tersimpan di ponsel · 2 km menunggu sinkronisasi.” Beranda tetap menunjukkan estimasi tersinkron 998 km. Pengingat resmi muncul sesudah server menerima perjalanan.

## Aturan jarak dan pengingat

Satu kendaraan dapat memiliki satu jadwal umum aktif. Tanpa jadwal, perjalanan tetap menambah estimasi tanpa memicu pengingat. Bulatkan total sesi ke meter satu kali sebelum mengirim.

- **Estimasi** = bacaan panel terkonfirmasi terakhir + jarak perjalanan sah setelahnya.
- **Target** = bacaan panel saat servis terakhir + interval.
- **Sisa** = target − estimasi odometer yang disahkan.
- **Rata-rata** = 3,6 × jarak dalam meter ÷ durasi dalam detik, termasuk waktu berhenti.
- **Puncak** = nilai maksimum dari pembacaan kecepatan yang lolos pemeriksaan. Jika tidak tersedia, tampilkan “—” dengan keterangan.

### Contoh yang harus konsisten

| Kejadian simulasi | Hasil di kendaraan | Perilaku aplikasi |
|---|---|---|
| Servis terakhir 900 km, interval 100 km, panel awal 998 km | Target 1.000 km | Tampilkan “2 km lagi”. Mobil lain tidak berubah. |
| Perjalanan sah 2 km dalam 180 detik | Estimasi 1.000 km | Rata-rata 40 km/jam. Jika puncak terukur 48 km/jam, tampilkan 48. Buat satu pengingat. |
| Permintaan identik masuk kembali | Tetap 1.000 km | Kembalikan hasil semula. Jangan tambahkan jarak atau pengingat. |
| Pengingat dibaca, lalu perjalanan baru 3 km | Estimasi 1.003 km | “Lewat 3 km”. Pengingat yang sama tetap aktif dan berstatus dibaca. |
| Servis aktual pada 1.003 km | Target 1.103 km | Tutup siklus lama. Jika servis dilakukan tepat di 1.000 km, targetnya 1.100 km. |

### Kasus tepi yang menentukan hasil

1. Tolak angka negatif, interval nol, atau km servis terakhir melebihi panel awal. Jika target sudah tercapai saat pendaftaran atau penetapan jadwal, buat satu pengingat saat itu juga.
2. Jika tersisa 1–999 m, tampilkan meter. Pada nol gunakan “Saatnya servis”. Jika negatif, tampilkan nilai absolut sebagai jarak terlewat. Bandingkan meter sebelum memformat.
3. Servis lebih awal diperbolehkan. Jika panel berbeda dari estimasi, tampilkan selisih bertanda dan minta konfirmasi. Catat angka sebelum koreksi, angka aktual, serta alasannya. Tolak panel di bawah bacaan fisik terakhir. Riwayat jarak perjalanan tidak ditulis ulang.

> **Data contoh.** Interval 100 km hanya untuk menguji ambang. Jadwal tanpa rujukan memadai harus diberi label “Masukan pemilik” atau “Simulasi”.

## Kapan memilih Compose dan Rust

Untuk LAJU di Android, pilih Kotlin dan Jetpack Compose. Kode Kotlin bisa mengakses layanan lokasi dan alat ukur Android secara langsung. React Native tetap layak untuk dua platform. Bandingkan kecepatan keduanya pada perangkat dan beban yang sama.

### Pilihan frontend dengan kriteria yang sama

| Opsi | Kecepatan pengerjaan | Performa dan konsekuensi |
|---|---|---|
| Kotlin + Jetpack Compose | Cocok untuk satu platform dan tim yang siap belajar Kotlin. | Integrasi Android langsung. Uji pembaruan angka, komposisi ulang, layanan, dan layar terkunci di satu perangkat. |
| React Native + Expo | Menarik jika tim kuat di TypeScript dan harus mengirim Android serta iOS bersamaan. | Arsitektur baru memakai JSI. Tetap ukur beban thread JavaScript dan native. Uji layanan lokasi Android memakai development build. Expo Go tidak cukup. |
| Flutter + Dart | Satu UI lintas platform. Tim perlu menguasai Dart dan ekosistem plugin. | Rendering konsisten. Integrasi lokasi latar depan dan kebijakan sistem tetap perlu diuji per platform. |
| Kotlin Multiplatform | Opsi saat iOS disetujui. Mulai dari rumus dan model data portabel. | Klien iOS masih memerlukan Core Location, izin, serta uji latar belakang tersendiri. |

### Nilai Rust untuk tugas besar

Rust, Axum, Tokio, dan SQLx cocok untuk satu API dengan aturan transaksi ketat. Rust dapat memberi kendali atas penggunaan memori dan konkurensi. Manfaat aktual bergantung pada kueri, koneksi ke database, dan kemampuan tim. Durasi memperoleh posisi GPS ditentukan di ponsel.

**Uji kelayakan dua hari kerja tim.** Bangun satu alur POST perjalanan yang memeriksa pemilik, mengunci kendaraan, menambah jarak, dan menghasilkan satu pengingat. Uji kirim ulang, dua permintaan bersamaan, kegagalan transaksi, dan waktu respons. Jika pembanding tersedia, gunakan database, data, perangkat, serta beban yang sama.

> **Keputusan lanjut.** Pakai Rust jika alur lulus dan anggota lain bisa mengulang uji dari petunjuk tertulis. Jika belum, pertahankan API TypeScript yang benar-benar tersedia dan lolos kontrak. Bila kode pembanding tidak tersedia, pakai implementasi tipis Kotlin/Ktor. Kembangkan satu backend aktif saja.

*Rujukan teknis*  [R01](#r01-pilihan-frontend), [R08](#r08-kinerja-android), [R09](#r09-api-dan-runtime)

## Stack untuk implementasi Android

Gunakan pustaka stabil dan satu jalur data. Versi di bawah adalah acuan dari dokumentasi yang diperiksa pada 14 Desember 2026. Tim perlu memeriksa kompatibilitasnya bersama dalam satu build sebelum mengunci versi.

| Lapisan | Rekomendasi | Tanggung jawab |
|---|---|---|
| Bahasa dan build | Kotlin 2.x, Gradle Kotlin DSL, Android Studio, JDK 17 | Uji minSdk 26 serta compileSdk dan targetSdk 37. Uji AGP 9.5.0 dengan Gradle 9.6.0. |
| UI dan styling | Jetpack Compose, Compose BOM 2026.12.00, Material 3, Navigation 3 | Tema melalui MaterialTheme, skema warna, tipografi, bentuk dan gerak. Gunakan komponen Expressive yang stabil dan relevan. |
| Keadaan dan dependensi | ViewModel, StateFlow, Coroutines, Hilt, KSP | Aliran data satu arah. Pisahkan pengambilan lokasi, perhitungan, dan penyimpanan dari kode tampilan. |
| Lokal dan luring | Room 3.0.3 di atas SQLite, WorkManager, DataStore | Room untuk sesi, antrean, dan data tersinkron. DataStore untuk preferensi. WorkManager mengirim pekerjaan tertunda. |
| Lokasi | Google Play services Location 21.4.0 dan layanan latar depan bertipe location | GPS ponsel sebagai sumber utama. Antarmuka LocationSource juga menerima rekaman sintetis khusus varian uji. |
| Komunikasi | Ktor Client, mesin OkHttp, kotlinx.serialization, HTTPS/JSON | Pakai keluarga klien yang juga diperlukan supabase-kt. Hindari dua lapisan HTTP seperti Ktor dan Retrofit untuk pekerjaan yang sama. |
| API | Rust stabil edisi 2024, Axum, Tokio, Serde, SQLx, tracing | Validasi, aturan bisnis, transaksi dan log terstruktur tanpa koordinat maupun isi token. |
| Akun dan data | Supabase Auth, PostgreSQL terkelola, migrasi SQL | Identitas pemilik berasal dari token terverifikasi. Batasi akses data bisnis per pemilik dan peran. |
| Pengujian dan rilis | JUnit, Compose UI Test, Macrobenchmark, Perfetto, cargo test, Docker | Simulasikan sensor dan kegagalan jaringan, uji database sungguhan, lalu buat APK uji dan satu layanan API. |

**Kunci versi setelah build berhasil.** Simpan version catalog, Gradle Wrapper, dan Cargo.lock. Gunakan dukungan Kotlin bawaan AGP 9 dan samakan versi plugin Compose Compiler dengan Kotlin. Room 3 memakai paket androidx.room3, KSP, dan SQLiteDriver. Ekspor skema untuk uji migrasi.

*Rujukan teknis*  [R02](#r02-versi-android), [R03](#r03-lapisan-aplikasi), [R04](#r04-komponen-dan-styling), [R09](#r09-api-dan-runtime), [R10](#r10-identitas-dan-hak-akses)

## Jalur data dari ponsel ke server

Layar membaca data lokal. Saat jaringan tersedia, aplikasi mengirim ringkasan perjalanan yang sudah selesai dan menyimpan hasil resmi ke Room. Pemilik tetap bisa merekam kendaraan yang sudah terdaftar saat sambungan hilang.

```mermaid
flowchart LR
  A[Lokasi ponsel] --> B[Layanan rekam]
  B --> C[Filter dan akumulasi]
  C -->|Angka sesi aktif| E[ViewModel dan StateFlow]
  C -->|Checkpoint dan ringkasan| D[(Room)]
  D -->|Data tersimpan| E
  E --> F[Jetpack Compose]
  D --> G[Antrean persisten]
  G --> H[Sinkronisasi]
  H --> I[API Rust]
  I --> J[(PostgreSQL)]
  I -->|Hasil resmi| D
```

### Aturan implementasi

1. **Rekaman milik layanan.** Rotasi layar atau pergantian halaman tidak memulai sesi baru. Layanan memegang satu langganan lokasi. Tutup langganan begitu rekaman berakhir.
2. **Layar membaca keadaan.** ViewModel menggabungkan data Room dan angka aktif dari layanan melalui StateFlow. Tampilkan sampel baru tanpa menunggu penulisan ke disk. Gunakan collectAsStateWithLifecycle dan perbarui hanya angka yang berubah.
3. **Beban berat di luar thread UI.** Urutkan titik, hitung jarak, simpan data, dan kirim JSON pada dispatcher yang sesuai. Dengan demikian, animasi layar tidak menunggu koneksi atau disk.
4. **Data resmi dari API.** Setelah commit, perbarui estimasi, siklus, dan daftar pengingat sekaligus. Abaikan versi yang lebih lama. Setelah respons pengulangan, tarik keadaan kendaraan terbaru.

### Pengingat setelah sinkronisasi

API mencatat peristiwa jatuh tempo. Setelah menerima hasil resmi, ponsel menyimpan pengingat di Room dan menampilkan notifikasi lokal bila diizinkan. Gunakan ID pengingat yang sama saat sinkronisasi berulang. Saat pengguna masuk kembali, ambil daftar terbaru dan jangan membunyikan ulang pengingat yang sudah dibaca atau ditutup.

> **Batas tanggung jawab.** Android memutuskan mutu segmen dari data lokasi. API hanya memeriksa konsistensi ringkasan yang diterima. Tanpa jejak koordinat, server tidak dapat membuktikan lintasan sebenarnya.

*Rujukan teknis*  [R03](#r03-lapisan-aplikasi), [R04](#r04-komponen-dan-styling), [R09](#r09-api-dan-runtime)

## Respons layar dan waktu tunggu GPS

Kecepatan sistem ditentukan oleh tiga jeda berbeda. Ukur waktu tombol Mulai hingga aplikasi merespons, waktu hingga posisi layak pertama, lalu waktu dari penerimaan sampel hingga angka baru terlihat. Jaringan tidak perlu terlibat dalam ketiganya.

### Konfigurasi awal yang akan diuji

| Pengaturan | Pilihan awal | Mengapa dan kapan berubah |
|---|---|---|
| Penyedia posisi | Fused Location Provider | Menggabungkan sumber yang tersedia. Periksa Google Play services. Untuk perangkat tanpa GMS, tampilkan batas dukungan atau uji adaptor LocationManager tersendiri. |
| Prioritas dan interval | HIGH_ACCURACY, 1.000 ms | Gunakan hanya saat merekam. Ini frekuensi yang diminta. Android dan perangkat dapat memberikan sampel lebih lambat. |
| Interval minimum | 500 ms | Membatasi seberapa sering aplikasi menerima pembaruan. Tidak memaksa sensor bekerja pada 2 Hz. Uji 1.000 ms sebagai pembanding hemat daya. |
| Usia dan penundaan | Titik baru tanpa batching | Minta setMaxUpdateAgeMillis(0) dan setMaxUpdateDelayMillis(0). Waktu pengiriman aktual tetap bergantung pada perangkat. |
| Titik pertama | Tunggu posisi layak | Tampilkan “Mencari lokasi” segera. Lokasi terakhir boleh membantu orientasi tetapi tidak masuk jarak. Durasi perjalanan dimulai pada titik layak pertama. |

### Sesuaikan dengan situasi

- **Siap berangkat.** Cek pengaturan lokasi ketika pengguna membuka Rekam. Mulai permintaan presisi hanya setelah pengguna menekan Mulai. Jika 15 detik belum siap, tawarkan tunggu, periksa izin, atau batal.
- **Bergerak.** Bandingkan permintaan 1 detik dan 2 detik pada rute setara. Coba 500 ms hanya jika perangkat benar-benar memasok data lebih sering dan hasilnya memperbaiki metrik.
- **Berhenti.** Jika diam terdeteksi stabil 30 detik, uji interval 3 detik. Kembali ke 1 detik setelah ada bukti gerak. Matikan mode adaptif bila awal gerakan sering terlewat.

> **Peta adalah fitur terpisah.** Google Maps Compose menampilkan rute. Ia tidak meningkatkan frekuensi GPS. Penerima GNSS eksternal baru layak dipertimbangkan bila uji ponsel belum memenuhi kebutuhan dan perangkatnya tersedia.

*Rujukan teknis*  [R05](#r05-posisi-dan-waktu), [R06](#r06-daya-dan-alternatif)

## Mengolah sinyal tanpa jarak palsu

GPS mengukur gerak ponsel. Semua ambang di bagian ini adalah hipotesis awal untuk uji lapangan. Simpan versi filter pada ringkasan perjalanan agar hasil antaruji dapat dibandingkan.

### Urutan pemrosesan di ponsel

| Langkah | Aturan awal |
|---|---|
| 1. Periksa waktu | Urutkan sampel satu kelompok berdasarkan elapsedRealtimeNanos. Buang duplikat, sampel yang mundur, dan yang berusia lebih dari 5 detik saat diterima. Pakai jam monoton untuk durasi dan UTC untuk histori. |
| 2. Nilai ketelitian | Titik harus memiliki estimasi akurasi horizontal yang valid. Mulai dengan ambang 25 m. Tampilkan sinyal lemah jika tidak ada sampel layak selama 5 detik. Pertahankan jarak terakhir. |
| 3. Tolak lonjakan | Periksa jarak geodesik antarposisi beserta selisih waktu. Tolak lonjakan di atas 70 m/detik (252 km/jam) dan catat jumlahnya untuk evaluasi. Titik yang ditolak tidak menggantikan patokan yang baik. |
| 4. Bedakan gerak dan drift | Uji jendela 3–5 sampel. Jika kecepatan layak konsisten di bawah 0,8 m/detik dan posisi masih dalam ketidakpastian pengukuran, bekukan jarak. Uji khusus kemacetan dan kecepatan rendah. |
| 5. Putus segmen | Jika jeda antartitik layak melebihi 10 detik, mulai segmen baru. Jangan tarik garis lurus melalui terowongan. Catat durasi celah. Jangan menambahkan perpindahan saat posisi pulih setelah lama diam. |
| 6. Hitung dan sajikan | Hitung jarak dari posisi yang diterima. Pakai getSpeed jika tersedia dan layak. Kecepatan sesaat boleh dihaluskan dengan median tiga sampel. Puncak memakai pengukuran layak sebelum penghalusan UI. |

### Kapan rekaman ditahan

Tahan jika titik layak kurang dari dua, jarak atau durasi nol, atau tidak ada segmen sah. Jika detik yang hilang melebihi 10% durasi atau sesi terputus, tandai untuk peninjauan. Pemilik dapat menyimpan bagian yang layak dengan penanda parsial atau membatalkan. Jangan menawarkan penerimaan jika tidak ada segmen sah.

> **Contoh gangguan.** Pada lompatan dari detik 35 ke 51, catat 16 detik tanpa segmen. Titik di detik 51 menjadi awal baru. Durasi tetap berjalan, sehingga rata-rata seluruh sesi bisa lebih rendah.

*Rujukan teknis*  [R05](#r05-posisi-dan-waktu)

## Izin, layar terkunci, dan pemulihan

Pemilik memulai rekaman melalui layar yang aktif. LAJU harus memberi tahu kapan ponsel merekam lokasi dan menyediakan cara berhenti setelah kendaraan berhenti dengan aman.

### Perilaku Android yang disyaratkan

- Minta ACCESS_COARSE_LOCATION dan ACCESS_FINE_LOCATION bersamaan saat fitur digunakan. Jika pemilik hanya memberi lokasi perkiraan, tetap izinkan garasi dan riwayat. Tahan rekaman jarak dan jelaskan mengapa presisi diperlukan.
- Deklarasikan FOREGROUND_SERVICE, tipe location dan FOREGROUND_SERVICE_LOCATION sesuai versi Android. Mulai layanan ketika aplikasi terlihat serta izin tersedia. Rilis pertama tidak meminta ACCESS_BACKGROUND_LOCATION atau memulai rekaman otomatis.
- Pertahankan notifikasi layanan aktif. Pada Android 13 ke atas, minta POST_NOTIFICATIONS dalam konteks pengingat. Jika ditolak, layanan tetap wajib memasang notifikasi sesuai aturan OS. Pengingat di aplikasi tetap dapat digunakan.
- Saat ponsel terkunci, layanan melanjutkan rekaman selama sistem mengizinkan. Penghentian oleh pengguna, penghematan daya vendor, atau proses mati dapat memutus rekaman. Simpan keadaan yang bisa dipulihkan dan jangan menjanjikan rekaman tanpa putus.

### Mesin status di Room

| Keadaan | Yang disimpan | Tindakan berikutnya |
|---|---|---|
| Menunggu posisi | ID, akun, kendaraan dan sumber | Tunggu titik layak, periksa izin, atau batal. |
| Merekam | Durasi, jarak, mutu, jumlah sampel dan waktu terakhir | Simpan titik pemulihan tiap 5 detik dan saat berhenti. |
| Terputus | Checkpoint dan alasan jika diketahui | Tinjau bagian sah atau buang. Setelah restart, jangan menyambung segmen lama. |
| Menunggu kirim | Ringkasan dan kunci permanen | Kirim ketika ada koneksi. Tampilkan tombol Coba lagi. |
| Perlu ditinjau | Alasan kualitas atau konflik | Periksa sumber, waktu, akun dan versi. Jangan ulangi otomatis untuk penolakan tetap. |
| Tersinkron | ID resmi dan versi kendaraan | Simpan hasil, tandai antrean selesai dan evaluasi tampilan pengingat. |

**Pemulihan data.** Gunakan lokasi patokan hanya di memori selama sesi. Sesudah proses mati, minta pemilik meninjau rekaman terputus. Jika melanjutkan, buat sesi baru. Jam monoton berubah ketika perangkat dihidupkan ulang. Jangan gabungkan dua rentang waktu tersebut.

*Rujukan teknis*  [R03](#r03-lapisan-aplikasi), [R07](#r07-izin-dan-layanan)

## Sinkronisasi tanpa hitungan ganda

Jarak masuk ke estimasi resmi setelah transaksi berhasil. Jika respons hilang setelah commit, ponsel tidak tahu apakah server sudah menyimpan. Gunakan identitas dan isi yang sama sampai hasilnya jelas.

### Di ponsel

1. Buat trip_id saat Mulai. Saat Akhiri, simpan ringkasan dan baris antrean dalam satu transaksi Room. Jika mutu meragukan, tahan antrean untuk ditinjau. Bekukan isi dan kunci sebelum pengiriman pertama.
2. Saat jaringan tersedia, coba kirim segera di luar thread utama. Jadwalkan pekerjaan unik melalui WorkManager sebagai pemulihan. Gunakan satu pengirim per pasangan akun dan kendaraan, klaim satu baris secara atomik, serta pulihkan klaim kedaluwarsa.
3. Urutkan perjalanan dari yang paling awal. Jika koneksi putus, batas laju tercapai, atau server sibuk, ulangi dengan jeda yang meningkat. Saat token kedaluwarsa, segarkan satu kali, lalu minta masuk jika perlu. Tahan konflik untuk ditinjau.

### Di server

1. Verifikasi token. Dalam transaksi, tetapkan identitas dari token, periksa pemilik, dan kunci baris kendaraan. Periksa kunci permintaan dan ID peristiwa sebelum menolak data karena siklus sudah berubah.
2. Bandingkan sidik SHA-256 dari metode, jalur, dan JSON kanonis. Permintaan identik mengembalikan respons awal. Kunci atau ID sama dengan isi berbeda menghasilkan konflik tanpa mutasi.
3. Periksa kesesuaian sumber, urutan waktu, siklus aktif, dan angka. Simpan perjalanan, tambah meter, perbarui versi, dan buat pengingat bila perlu. Simpan hasil permintaan dalam transaksi yang sama, lalu commit.
4. Jika salah satu penulisan gagal, batalkan keseluruhan transaksi. Kirim pemberitahuan perangkat hanya sesudah commit dan deduplikasi berdasarkan identitas pengingat.

### Jika servis bertemu perjalanan lama

Tahan finalisasi servis ketika ada rekaman, pengajuan, atau peninjauan lokal yang belum selesai untuk kendaraan itu. Simpan draf servis. Server juga memeriksa siklus dan versi kendaraan. Jika kiriman dari ponsel lama datang setelah servis, tandai konflik untuk ditinjau secara lokal. Jangan tambahkan jarak yang mungkin sudah tercakup di panel.

> **Uji wajib.** Putuskan respons tepat setelah commit lalu kirim ulang lima kali. Hasil akhir harus tetap satu perjalanan, satu kenaikan odometer, dan maksimal satu pengingat per siklus.

*Rujukan teknis*  [R03](#r03-lapisan-aplikasi), [R09](#r09-api-dan-runtime), [R11](#r11-konsistensi-data)

## Data dan batas akses

Gunakan PostgreSQL terkelola di Supabase sebagai sumber transaksi resmi. Android mengakses data bisnis melalui API Rust. Supabase Auth menangani identitas. Room menyimpan proyeksi per akun dan antrean lokal.

| Entitas | Data inti | Batas dan indeks |
|---|---|---|
| vehicles | id, owner_id, jenis, nama, panel awal, panel tepercaya terakhir, estimasi, cycle, version | Pasangan pemilik dan ID unik. Estimasi serta versi berupa bilangan bulat nonnegatif. |
| sources | id, kendaraan, tipe sumber, waktu aktif dan pencabutan | Satu sumber aktif per kendaraan. ID logis bukan bukti perangkat fisik. |
| schedules | kendaraan, cycle, meter terakhir, interval, target, asal dan tanggal rujukan | Satu jadwal aktif per kendaraan. Simpan seluruh jarak sebagai meter. |
| trips | trip_id, sumber, cycle, mulai, akhir, meter, detik, puncak opsional, mutu, estimasi sesudah | ID perjalanan unik per pemilik. Indeks kendaraan dan waktu. Larang sesi tumpang tindih. |
| notifications | id, kendaraan, cycle, target, meter pemicu, dibuat, dibaca, ditutup | Unik pada pemilik, kendaraan, dan siklus. Membaca tidak menutup. |
| services | service_id, kendaraan, siklus lama, waktu, panel aktual, selisih, alasan, pekerjaan | Satu penutupan per siklus kendaraan. Pertahankan histori dan nilai sebelum koreksi. |
| requests | pemilik, kunci, metode, jalur, hash, status dan respons awal | Unik per pemilik dan kunci. Simpan selama uji. ID peristiwa tetap unik. |

### Pengamanan yang dapat diuji

- Verifikasi tanda tangan JWT, penerbit, audiens, kedaluwarsa, dan subjek. Gunakan kunci asimetris dan simpan sementara JWKS. Tolak identitas pemilik yang disisipkan melalui badan permintaan.
- Pakai skema privat, kunci asing komposit dengan owner_id, serta peran SQLx nonpemilik tanpa BYPASSRLS. Aktifkan RLS untuk baca dan tulis. Setel laju.owner_id secara lokal dalam setiap transaksi, termasuk baca. Uji dua akun pada koneksi pool yang sama.
- Jangan simpan kunci server di APK atau mengandalkan auth.uid() tanpa konteks JWT di SQLx. Batasi Data API. Lindungi token sesi dengan kunci Android Keystore. Pisahkan dan kunci data lokal saat keluar.

*Rujukan teknis*  [R10](#r10-identitas-dan-hak-akses), [R11](#r11-konsistensi-data)

## Kontrak HTTP versi pertama

Setiap panggilan bisnis memerlukan token Bearer melalui HTTPS. Setiap POST memakai Idempotency-Key yang tetap untuk percobaan ulang. Waktu dikirim dalam UTC dengan format RFC 3339. Angka memakai meter, detik, dan km/jam sesuai nama bidang. Tanda … mewakili /v1/vehicles/{id}.

| Metode | Jalur relatif | Hasil atau aturan |
|---|---|---|
| GET / POST | `/v1/vehicles` | Daftar milik akun atau buat kendaraan beserta sumber GPS ponsel. Jadwal boleh belum tersedia. |
| GET | /v1/vehicles/{id} | Estimasi, versi, siklus, sumber, jadwal, dan pengingat aktif. |
| POST | …/source | Ganti identitas sumber hanya bila antrean kendaraan sudah selesai. |
| POST | …/schedule | Tetapkan jadwal pertama bila kosong. Periksa ambang saat menyimpan. |
| GET / POST | …/trips | Riwayat atau simpan ringkasan tervalidasi dan estimasi sesudah perjalanan. |
| GET / POST | …/services | Riwayat atau konfirmasi servis aktual beserta nomor siklus dan versi. |
| GET | …/notifications | Pengingat kendaraan, target, dan waktu dibaca maupun ditutup. |
| POST | …/notifications/{nid}/read | Tandai dibaca. Jangan mengubah target atau menutup pengingat. |

### Contoh isi POST perjalanan

```json
{
  "trip_id": "5264cfe6-7977-46b7-b9c6-18ff3fe48040",
  "source_id": "99d93358-b5a4-47df-bec4-8be897e32a52",
  "cycle": 1, "started_at": "2026-12-14T01:00:00Z",
  "ended_at": "2026-12-14T01:03:00Z", "duration_s": 180,
  "distance_m": 2000, "peak_kmh": 48, "accepted_points": 181,
  "gap_s": 0, "quality": "ok", "filter_version": "gps-1"
}
```

**Respons yang diharapkan.** Dari 998.000 m menjadi 1.000.000 m, rata-rata 40 km/jam, sisa 0 m dan satu pengingat. Lihat kontrak OpenAPI dalam paket untuk contoh respons lengkap.

**Penanganan kesalahan.** 401 memerlukan sesi sah. 404 menyembunyikan kendaraan yang bukan milik akun. 409 menandai konflik isi, versi, atau waktu. 422 meminta koreksi. Untuk 429 dan 5xx sementara, patuhi Retry-After jika ada dan gunakan kunci sebelumnya.

*Rujukan teknis*  [R09](#r09-api-dan-runtime), [R10](#r10-identitas-dan-hak-akses), [R11](#r11-konsistensi-data)

## Alur layar dan tindakan pengguna

Beranda harus menjawab “berapa kilometer lagi menuju servis?” tanpa membuka riwayat. Navigasi utama terdiri dari Beranda, Garasi, Riwayat, dan Pengaturan. Rekam menjadi tindakan utama. Pengingat dapat dibuka dari Beranda.

| Layar | Informasi utama | Tindakan dan kondisi tepi |
|---|---|---|
| Pengenalan dan akun | Tujuan pencatatan dan data yang digunakan | Masuk, daftar, atau ulangi. Minta izin GPS hanya saat diperlukan. |
| Garasi | Jenis, alias, sumber, panel, interval, dan asal rujukan | Tambah, pilih, lengkapi jadwal. Jelaskan mengapa kendaraan dikunci saat merekam. |
| Beranda | Nama kendaraan, sisa km, estimasi, target, dan waktu sinkronisasi | Mulai perjalanan. Saat jatuh tempo, tonjolkan Catat servis tanpa menyembunyikan Rekam. |
| Persiapan | Kendaraan, izin, penyedia, dan status sinyal | Mulai, periksa pengaturan atau batal. Jika sinyal belum layak, jangan menampilkan jarak seolah sesi berjalan. |
| Rekaman | Jarak, durasi, status GPS, serta kecepatan bila tersedia | Satu tombol Akhiri saat sudah berhenti. Tanpa pengisian formulir, iklan, atau permintaan interaksi ketika bergerak. |
| Ringkasan | Durasi, jarak, rata-rata, puncak, kualitas, dan status unggah | Tampilkan hasil penyimpanan otomatis. Tinjau bagian yang hilang atau coba kirim lagi. |
| Pengingat | Identitas kendaraan, target, status dan selisih | Tandai dibaca atau Catat servis. Tautan notifikasi membuka kendaraan yang benar. |
| Catat servis | Waktu, panel aktual, pekerjaan, catatan, pratinjau target | Minta konfirmasi selisih. Tahan finalisasi jika masih ada perjalanan tertunda. |
| Riwayat | Tab Perjalanan dan Servis, filter kendaraan | Lihat detail atau mulai perjalanan pertama jika daftar masih kosong. |
| Pengaturan | Akun, izin, notifikasi, privasi, dan data tertunda | Keluar dengan peringatan atas draf yang tertinggal. Data pemilik berbeda tidak boleh terbawa. |

> **Referensi visual.** Tata letak final, warna, ikon, dan karakter tipografi mengikuti referensi pengguna. Urutan informasi dan perilaku di tabel ini dapat diimplementasikan sebelum tampilan final dipilih.

*Rujukan teknis*  [R04](#r04-komponen-dan-styling)

## Gaya dan interaksi antarmuka

Gunakan komponen Compose bertema Material 3. Bungkus pilihan visual dalam tema LAJU agar perubahan referensi desain tidak mengubah perhitungan, perizinan, atau sinkronisasi.

### Spesifikasi komponen yang dapat diuji

| Komponen | Perilaku dan isi | Kriteria uji |
|---|---|---|
| Ringkasan servis | Angka besar dengan unit tetap jelas, nama kendaraan dan keterangan estimasi | “2 km lagi”, “Saatnya servis”, “Lewat 3 km”, atau “Jadwal belum diatur”. Angka tidak tersamar oleh pembulatan. |
| Angka perjalanan | Angka tabular bila tersedia. Pisahkan angka yang sering berubah dari elemen statis. | Tanda “—” untuk data tidak tersedia. Nol berarti pengukuran sah. Unit tetap terbaca saat teks diperbesar. |
| Status koneksi | Label teks, ikon, dan tindakan kontekstual | “GPS lemah” dan “Luring” dapat muncul bersama. Jangan mengandalkan warna saja. |
| Formulir | Label tetap, satuan dekat isian, contoh dan kesalahan di bidang terkait | Baca angka sesuai format Indonesia. Ulangi nilai dalam pratinjau sebelum menyimpan. Pertahankan isian jika server gagal. |
| Navigasi | Tujuan navigasi memakai Navigation 3. Gunakan lembar bawah untuk memilih kendaraan. | Tombol Kembali tidak mematikan rekaman. Tepi layar, papan ketik, dan gestur kembali tidak menutupi tindakan. |

### Batas visual dan gerak

- Mulai dari grid 4/8 dp, margin 16–24 dp, target sentuh minimal 48 × 48 dp, dan teks isi 16 sp. Uji lebar 360 dp dan teks 200% tanpa menghilangkan fungsi inti.
- Tentukan token warna untuk permukaan, teks, aksi, informasi, peringatan, dan kesalahan pada tema terang serta gelap. Target kontras teks biasa 4,5:1. Uji TalkBack dan urutan fokus.
- Gunakan transisi pendek 150–250 ms untuk perubahan konteks. Patuhi preferensi pengurangan gerak. Hindari animasi yang membuat kecepatan atau jarak tampak telah terukur sebelum ada sampel.

### Meninjau referensi UI di Figma

Begitu referensi tersedia, catat bagian yang ingin diikuti dari setiap contoh. Petakan tipografi, warna, jarak, bentuk, ikon dan gerak ke tema Compose. Tinjau tiga layar terlebih dahulu.

- **Beranda.** Dalam lima detik, pemilik dapat menyebut kendaraan yang dipilih dan sisa jarak menuju servis.
- **Rekaman.** Bedakan menunggu lokasi, sinyal lemah dan luring. Angka yang belum tersedia berbeda dari nol.
- **Pengingat.** Pemilik memahami perbedaan antara menandai dibaca dan mengonfirmasi servis aktual.

Sebelum menyebarkan tema ke layar lain, periksa keterbacaan dengan teks 200%, target sentuh minimal 48 dp, kontras, fokus TalkBack dan tampilan saat layar kecil. Gaya visual simulator web tidak mengikat desain aplikasi Android.

*Rujukan teknis*  [R04](#r04-komponen-dan-styling)

## Definisi cepat, mulus, dan akurat

Seluruh angka di sini adalah target awal untuk diuji pada perangkat fisik. p95 berarti 95% pengamatan berada pada atau di bawah nilai itu. Catat perangkat, versi OS, build, kondisi jaringan, dan ukuran sampel untuk tiap hasil.

| Indikator | Target usulan | Cara membuktikan |
|---|---|---|
| N01 · Respons tombol | p95 ≤ 100 ms | Dengan izin siap, ukur dari sentuhan Mulai hingga “Mencari lokasi” muncul. Ulangi 30 kali per model. |
| N02 · Posisi awal | Median ≤ 5 detik, p95 ≤ 15 detik | Di ruang terbuka, uji 30 kali per kondisi awal, dingin dan hangat. Laporkan percobaan yang gagal atau melewati batas. |
| N03 · Sampel ke layar | p95 ≤ 250 ms | Dari callback sampel layak hingga frame yang memperlihatkannya. Ukur minimal 300 sampel saat layar aktif. Catat usia lokasi dari sensor secara terpisah. |
| N04 · Kelancaran | p95 ≤ 0 ms untuk frameOverrunMs | Jalankan FrameTimingMetric pada Android 12+ untuk gulir riwayat dan pembaruan rekaman. Ulangi 10 kali. Periksa p99 dan frame lambat di Perfetto. |
| N05 · API dan jaringan | p95 server ≤ 300 ms, p95 klien ≤ 1,5 detik | Uji 200 unggahan sah setelah pemanasan dengan 10 klien pada data terpisah. Ukur waktu server dan total HTTP sendiri-sendiri. |
| N06 · Akurasi jarak | Median galat ≤ 5% per jenis kendaraan | Gunakan rute acuan ≥ 10 km. Ulangi minimal 5 kali per jenis dan kondisi. Laporkan galat maksimum, celah, dan resolusi panel. |
| N07 · Diam dan daya | Drift ≤ 30 m per 10 menit. Tambahan daya ≤ 5 poin persentase per jam. | Uji diam di ruang terbuka. Bandingkan pengurangan baterai selama 60 menit layar terkunci dengan kontrol tanpa perekaman, masing-masing 3 kali. |
| N08 · Konsistensi | 0 duplikat atau data silang | Kirim ulang setelah timeout dan lakukan penulisan bersamaan. Periksa keadaan akhir langsung dari database uji. |

**Rumus galat.** 100% × |jarak aplikasi − jarak acuan| ÷ jarak acuan. Gunakan rute terukur atau selisih panel yang dicatat. Sebutkan metode dan ketelitian alat acuannya.

**Metode.** Gunakan build rilis yang dapat diprofilkan, setidaknya satu Android kelas menengah dan satu perangkat lain. Bandingkan sebelum dan sesudah optimasi, termasuk Baseline Profile. Jangan merata-ratakan p95 antarponsel atau mencampur simulasi dengan hasil lapangan.

*Rujukan teknis*  [R06](#r06-daya-dan-alternatif), [R08](#r08-kinerja-android)

## Roadmap empat minggu

Rencana ini mengasumsikan empat anggota dan 20 hari kerja efektif. Sesuaikan dengan jadwal kuliah, ponsel yang tersedia, dan pengalaman Rust tim. Rincian per hari dan bukti yang diharapkan tercantum setelah ringkasan ini.

| Waktu | Pekerjaan dan penanggung jawab usulan | Bukti untuk melanjutkan |
|---|---|---|
| Hari 1–2 | Produk dan QA memeriksa data, mengambil referensi UI, dan menyiapkan kontrak. Backend menguji Rust. Android menyiapkan proyek serta data tiruan. | Satu alur perjalanan valid, pengiriman identik, dan rollback dibuktikan. Putuskan backend aktif. Jangan bergantung pada paket lama yang belum ditemukan. |
| Hari 3–5 | Android membangun Garasi, Beranda, dan Rekam dengan sampel sintetis. Backend menghubungkan Supabase Auth, migrasi dan RLS. | Akun A dan B terpisah. Motor dan mobil berganti dengan benar. Contoh 998 → 1.000 → 1.100 km bisa ditelusuri dari aplikasi ke database. |
| Hari 6–10 | Integrasi memasang layanan lokasi, Room 3, penyaringan, serta pemulihan sesi. Android menyiapkan ringkasan dan status luring. | Ponsel fisik merekam dengan layar terkunci. Izin perkiraan, sinyal buruk, proses mati, dan restart menghasilkan keadaan yang bisa dijelaskan. |
| Hari 11–15 | Backend dan Android menyelesaikan antrean, pengingat, rekonsiliasi dan pencatatan servis. QA menguji konflik serta data terlambat. | Kirim ulang, servis dua kali, dan penolakan tidak merusak odometer. Demo tidak memerlukan perangkat kendaraan eksternal. |
| Hari 16–18 | Integrasi dan QA menjalankan uji motor serta mobil. Produk mengevaluasi tiga layar penting dan rujukan interval. | Siapkan minimal 100 km uji gabungan per kondisi. Lampirkan hasil N01–N08, batas pengujian, masukan pengguna, dan pilihan konfigurasi GPS. |
| Hari 19–20 | Seluruh tim membekukan fitur, memperbaiki masalah penghambat, dan merekam demo Sprint 5. | APK uji, petunjuk menjalankan API, migrasi, bukti hasil, video, dan daftar keterbatasan tersedia. |

**Pembagian tugas.** Bagi empat tanggung jawab, yaitu produk dan bukti uji, UI Android, perekaman dan sinkronisasi, serta API dan database. Lakukan pemeriksaan silang pada akhir tiap tahap.

> **Jika jadwal menyempit.** Tunda iOS, peta, FCM, integrasi perangkat dan penyesuaian gerak. Gunakan satu kendaraan untuk integrasi pertama, lalu uji keduanya sebelum menyatakan cakupan motor dan mobil terpenuhi.

### Pembagian peran

Satu anggota dapat memegang lebih dari satu peran.

| Peran | Fokus | Bukti yang diserahkan |
|---|---|---|
| Produk dan QA | Wawancara, rujukan, aturan servis, pengujian, video | Sumber interval, catatan uji, rekaman demo |
| UI Android | Compose, tema, aksesibilitas, dan navigasi | Layar, uji interaksi, hasil ukur respons dan frame |
| Integrasi Android | Lokasi, Room, status sesi, antrean, pengingat lokal | Rekaman perangkat, pemulihan, akurasi dan daya |
| Backend | Kontrak, identitas, PostgreSQL, transaksi dan log | API yang dapat dijalankan, migrasi, uji isolasi dan kegagalan |

### Minggu 1 · Membuktikan alur dasar

| Hari | Pekerjaan paralel | Bukti sebelum melanjutkan |
|---|---|---|
| 1 | Produk mengonfirmasi proses dan menyiapkan contoh motor serta mobil. UI membuat proyek Kotlin, tema dan navigasi. Integrasi menyiapkan penyedia lokasi sintetis. Backend membaca OpenAPI, menerapkan skema uji dan memulai POST perjalanan. | Build Android pertama. Kontrak bisa dibaca tim. Lokasi tiruan dibatasi pada varian pengujian. Dua identitas uji terpisah untuk transaksi lokal. |
| 2 | Backend menguji transaksi Rust pada angka 998.000 m + 2.000 m. Integrasi mencoba ulang permintaan setelah respons hilang. Produk dan UI menilai respons berhasil serta gagal. | Catat keputusan Rust dengan rubrik di bawah. Gunakan satu backend aktif. UI bisa tetap bekerja dengan contoh respons dari kontrak. |
| 3 | UI membuat layar akun dan Garasi. Backend menyiapkan autentikasi, verifikasi token, kebijakan akses dan pembuatan kendaraan. Integrasi memisahkan penyimpanan lokal per akun. | Pengguna A dan B tidak melihat kendaraan satu sama lain. Kendaraan dapat dibuat tanpa jadwal. |
| 4 | UI menampilkan Beranda dan pilihan kendaraan. Backend menyelesaikan jadwal awal, perjalanan dan pengingat. Integrasi mengirim satu perjalanan sintetis. | Satu motor menunjukkan 2 km lagi, lalu tepat jatuh tempo. Data mobil tetap utuh. |
| 5 | Hubungkan formulir servis minimal, pengingat dan riwayat ke lingkungan uji. Tinjau kebutuhan izin dan kesiapan perangkat nyata. | Tim mendemokan 998 → 1.000 → 1.100 km dengan servis di 1.000 km. Catat celah yang masih memakai data tiruan. |

**Keputusan backend pada hari kedua.** Pertahankan Rust dengan Axum, Tokio dan SQLx apabila satu perjalanan sah tersimpan, akses lintas pemilik ditolak, pengiriman identik termasuk yang bersamaan hanya menambah jarak sekali, kegagalan membatalkan seluruh transaksi, serta anggota lain bisa menjalankan uji dari petunjuk tertulis. Ukur waktu server dan klien secara terpisah. Bandingkan hanya pada data, jaringan dan beban setara.

Jika syarat inti belum terpenuhi, gunakan API TypeScript lama jika paketnya benar-benar tersedia dan sesuai kontrak. Jika tidak tersedia, buat implementasi minimum Kotlin/Ktor dengan kontrak sama. Tandai pengujian yang belum selesai dan ulangi pada implementasi terpilih. Jangan memelihara dua backend selama pengerjaan demo.

### Minggu 2 · Mengukur di ponsel

| Hari | Pekerjaan paralel | Bukti sebelum melanjutkan |
|---|---|---|
| 6 | Tambahkan Room untuk kendaraan, sesi dan antrean. Pisahkan keadaan menunggu lokasi, merekam, ditinjau, menunggu kirim dan tersinkron. | Aplikasi dibuka ulang dengan akun dan pilihan yang tepat. Perubahan orientasi tidak menggandakan sesi. |
| 7 | Pasang Fused Location Provider dan layanan lokasi latar depan. Tampilkan status izin, penyedia dan mutu sinyal. | Rekaman dimulai dari layar aktif. Izin ditolak atau perkiraan menghasilkan petunjuk pemulihan. Garasi tetap tersedia. |
| 8 | Uji urutan waktu, akurasi, lonjakan, diam dan celah sinyal menggunakan sampel uji. Hitung kecepatan dan jarak di luar thread UI. | Tidak ada tambahan jarak dari lokasi lama, waktu mundur, atau celah 16 detik. Sesi parsial menunggu tinjauan bila perlu. |
| 9 | Simpan titik pemulihan dan uji layar terkunci, penghentian proses, serta ponsel yang dinyalakan ulang. | Rekaman terputus dapat ditinjau. Langganan lokasi berhenti setelah sesi berakhir. |
| 10 | Lakukan uji singkat pada ponsel kelas menengah. Pisahkan respons tombol, posisi awal dan pembaruan angka. | Ada pengukuran awal N01–N04, kondisi uji, dan daftar gangguan. Jadwalkan pengulangan dengan kondisi sebanding. |

### Minggu 3 · Menjaga konsistensi saat jaringan terganggu

| Hari | Pekerjaan paralel | Bukti sebelum melanjutkan |
|---|---|---|
| 11 | Satukan penyimpanan ringkasan dan antrean dalam transaksi Room. Hubungkan pengiriman langsung dan WorkManager. | Satu pengirim memproses setiap kendaraan sesuai urutan. Rekaman luring tetap ada setelah aplikasi ditutup. |
| 12 | Tangani 401, 409, 422, 429, 503, kegagalan jaringan dan respons yang hilang setelah penyimpanan. Uji dua klien bersamaan. | Lima kali pengiriman ulang menghasilkan satu perjalanan, satu perubahan odometer, dan maksimum satu pengingat per siklus. |
| 13 | Hubungkan notifikasi lokal, halaman Pengingat dan riwayat. Uji penolakan izin notifikasi, tautan ke kendaraan dan pergantian akun. | Tanda dibaca tidak menutup siklus. Notifikasi duplikat tidak dibunyikan. |
| 14 | Lengkapi konfirmasi servis dini, tepat dan terlambat. Tambahkan koreksi panel, draf dan penanganan konflik versi. | Servis di 1.003 km menghasilkan target 1.103 km. Servis dengan antrean tertunda ditahan. |
| 15 | Tinjau data pribadi serta log. Periksa perbesaran teks, TalkBack, tema terang dan gelap. Jalankan uji beban awal N05 dan uji konsistensi N08. | Tidak ada data silang, koordinat mentah di server atau hitungan ganda. Catat masalah yang menghambat demo. |

### Minggu 4 · Pengukuran, perbaikan dan demo

| Hari | Pekerjaan paralel | Bukti sebelum melanjutkan |
|---|---|---|
| 16 | Uji motor dengan acuan dan ponsel yang ditetapkan. Bandingkan permintaan lokasi 1 dan 2 detik. Mulai pengukuran baterai dan kontrol. | Catat jarak tiap percobaan, galat, celah, posisi ponsel, dan kondisi jalan. Jangan mengoperasikan ponsel saat berkendara. |
| 17 | Ulangi metode pada mobil. Lanjutkan uji diam dan daya. UI melakukan uji pemahaman Beranda pada lima orang. | Data motor dan mobil terpisah. Ada bukti untuk keputusan konfigurasi lokasi dan hasil uji kegunaan. |
| 18 | Ulangi pengukuran N01–N08 setelah perbaikan. Verifikasi rujukan servis serta kasus prioritas bersama tim. | Catat ukuran sampel, p95, kegagalan, hasil yang meleset, dan metrik yang masih belum terukur. Jangan gabungkan hasil lintas perangkat atau kondisi. |
| 19 | Hentikan penambahan fitur. Pasang APK uji pada perangkat bersih, jalankan API dari petunjuk tertulis, lalu lakukan gladi demo empat menit. | Anggota lain dapat menjalankan alur tanpa arahan lisan. Semua simulasi ditandai dan akun yang dipakai adalah akun uji. |
| 20 | Rekam demo Sprint 5 sesuai [skenario demo](#pengujian-dan-bukti-sprint-5). Simpan versi build, video, hasil pengukuran, daftar batasan dan keputusan berikutnya. | Bedakan fungsi yang sudah berjalan, hasil perangkat nyata dan skenario tiruan. Laporkan versi prototipe jika pengujian wajib belum selesai. |

**Kapasitas pengujian.** Untuk satu kondisi N06 diperlukan minimal lima perjalanan motor dan lima perjalanan mobil pada rute acuan masing-masing minimal 10 km. Totalnya sedikitnya 100 km per kondisi. Membandingkan dua konfigurasi penuh membutuhkan sedikitnya 200 km. N07b memerlukan tiga pasangan sesi 60 menit, sehingga butuh enam jam pengamatan per perangkat jika dilakukan berurutan. Mulai pengumpulan data lebih awal setelah layanan stabil. Jika waktu terbatas, uji satu konfigurasi utama terlebih dahulu dan tandai pembanding yang belum selesai.

## Pengujian dan bukti Sprint 5

Tim harus dapat menjelaskan perubahan data di setiap langkah. Uji logika dengan angka sintetis yang dapat diulang. Uji respons, akurasi, panas, dan baterai menggunakan ponsel fisik.

### Skenario demo 4 menit

| Waktu | Tindakan | Bukti yang perlu terlihat |
|---|---|---|
| 0:00–0:35 | Masuk, buka motor 998 km dan mobil pembanding. Tunjukkan sumber jadwal simulasi. | Motor menyisakan 2 km dan mobil memiliki target terpisah. |
| 0:35–1:15 | Perlihatkan rekaman saat izin siap, kemudian tampilkan ringkasan 2 km dalam 180 detik ketika jaringan diputus. | Status lokal, rata-rata 40 km/jam, dan tombol untuk mencoba lagi. Tandai jika waktu dipercepat. |
| 1:15–2:00 | Sambungkan jaringan, ulangi permintaan yang hasilnya sempat hilang, lalu baca pengingat. | Odometer 1.000 km dan jumlah pengingat satu. Status dibaca tetap memerlukan servis. |
| 2:00–2:45 | Tambah 3 km, konfirmasikan servis pada 1.003 km, lalu kembali ke mobil. | “Lewat 3 km”, riwayat servis, dan target baru 1.103 km. Data mobil tetap utuh. |
| 2:45–4:00 | Tunjukkan satu kegagalan izin, cuplikan rekaman perangkat, dan tabel evaluasi. | Jelaskan selisih pengujian terhadap target. Tandai metrik yang belum diukur bila ada. |

### Ketentuan lulus dan batas privasi

- Semua fungsi F01–F10 lolos uji wajib. Tidak ada akses lintas pemilik, jarak ganda, atau sesi hilang tanpa keterangan. Laporkan metrik N01–N08 yang meleset dan ulangi setelah perbaikan.
- Gunakan data akun uji. Jangan menyertakan rute rumah, koordinat mentah, token, atau identitas pribadi dalam video dan log. Minta persetujuan peserta dan lakukan semua interaksi saat kendaraan berhenti.
- Tetapkan jadwal penghapusan data uji bersama tim. Usulan awal adalah menghapus akun dan data uji paling lambat 30 hari setelah penilaian, setelah kebutuhan bukti terpenuhi.

> **Keputusan rilis.** Bila rujukan interval belum tervalidasi, peragakan sebagai simulasi. Bila GPS fisik belum diuji, beri label prototipe alur. Jangan menerjemahkan hasil uji kontrak menjadi klaim performa ponsel.

## Daftar uji penerimaan

Seluruh 37 kasus masih menunggu pengujian aplikasi. Centang hanya setelah hasil aktual sesuai dengan harapan. Catat perangkat atau versi layanan, tanggal, penguji, dan tautan bukti pada setiap kasus. Satu kasus dapat mendukung beberapa kebutuhan.

| Kebutuhan | Kasus penerimaan | Bukti utama |
|---|---|---|
| F01 · Akun dan kepemilikan | U01–U03 | Dua akun, koneksi dipakai ulang, token kedaluwarsa |
| F02 · Kendaraan dan jadwal | U04–U07, U36 | Jadwal kosong, batas data, sumber interval |
| F03 · Pilihan kendaraan | U08, U09, U37 | Kunci sesi, izin, identitas kendaraan |
| F04 · Rekaman luring | U10–U14, U35 | Lokasi layak, durasi, celah, layar terkunci |
| F05 · Pemulihan | U13, U15, U16, U30 | Checkpoint, peninjauan dan antrean persisten |
| F06 · Sinkronisasi | U16–U23 | Percobaan ulang, permintaan serentak dan rollback |
| F07 · Pengingat | U06, U17, U24–U26, U35, U37 | Ambang tepat, terlewat, dibaca dan izin |
| F08 · Konfirmasi servis | U27–U31 | Siklus, penyesuaian dan konflik versi |
| F09 · Riwayat | U14, U32, U34, U36 | Data per kendaraan, satuan dan aksesibilitas |
| F10 · Privasi dan kontrol | U09, U26, U33, U34 | Kendali pemilik, izin, log dan data lokal |

### Akun dan akses

- [ ] **U01 · API** (F01) — Buat akun A dan B. Sebagai B, coba akses semua rute kendaraan A.
  - **Hasil yang diharapkan.** 404 pada ID milik A, daftar B tetap terpisah, tidak ada mutasi.

- [ ] **U02 · API** (F01) — Gunakan token lewat waktu, segarkan sekali, lalu ulangi dengan sesi tidak valid.
  - **Hasil yang diharapkan.** 401 tanpa mutasi. Ponsel meminta masuk dan mempertahankan antrean akun asal.

- [ ] **U03 · PostgreSQL** (F01) — Pada satu koneksi pool, baca sebagai A, lalu B, lalu tanpa konteks. Ulangi setelah rollback.
  - **Hasil yang diharapkan.** Hanya data subjek transaksi terlihat. Tanpa konteks tidak ada baris dapat diakses.

### Kendaraan dan jadwal

- [ ] **U04 · Kontrak** (F02) — Daftarkan motor 998.000 m, servis 900.000 m, interval 100.000 m.
  - **Hasil yang diharapkan.** Sisa 2.000 m. Target 1.000.000 m. Sumber aktif satu dan belum ada pengingat.

- [ ] **U05 · Kontrak** (F02) — Daftar kendaraan tanpa jadwal lalu tempuh perjalanan valid.
  - **Hasil yang diharapkan.** Estimasi bertambah. Target dan sisa null, layar menunjukkan Jadwal belum diatur.

- [ ] **U06 · Kontrak** (F02, F07) — Lengkapi jadwal pertama ketika estimasi sudah melampaui target. Kirim lagi.
  - **Hasil yang diharapkan.** Satu pengingat aktif. Permintaan identik mengulang hasil awal. Jadwal berbeda ditolak jika sudah ada.

- [ ] **U07 · Kontrak** (F02) — Coba interval nol, kilometer negatif, atau bacaan servis terakhir melebihi panel awal.
  - **Hasil yang diharapkan.** Setiap kasus ditolak. Kendaraan atau jadwal yang tidak valid tidak tersimpan.

### Perekaman dan pemulihan

- [ ] **U08 · Android** (F03) — Mulai perjalanan motor lalu coba ganti kendaraan, ganti sumber, atau mulai sesi kedua.
  - **Hasil yang diharapkan.** Satu sesi aktif. Identitas kendaraan dan sumber tidak dapat diganti.

- [ ] **U09 · Perangkat** (F03, F10) — Tolak izin, pilih lokasi perkiraan, atau matikan penyedia lokasi.
  - **Hasil yang diharapkan.** Tampilkan alasan dan jalan pemulihan. Garasi serta riwayat tetap bisa dibuka. Tidak ada meter baru.

- [ ] **U10 · Perangkat** (F04) — Masukkan posisi historis kemudian tunggu posisi segar yang cukup akurat.
  - **Hasil yang diharapkan.** Tampilkan menunggu sampai titik layak. Jangan tambahkan jarak dari lokasi lama.

- [ ] **U11 · Perangkat** (F04) — Rekam 15 menit dengan layar terkunci, buka layar, akhiri dan cek langganan lokasi.
  - **Hasil yang diharapkan.** Layanan merekam selagi diizinkan. Catat jeda saat sistem menghentikan proses. Setelah selesai, nol pembaruan posisi.

- [ ] **U12 · Rekaman uji** (F04) — Masukkan titik berurutan, duplikat, waktu mundur, lonjakan, dan akurasi lebih dari 25 m.
  - **Hasil yang diharapkan.** Tolak sampel bermasalah tanpa menggeser patokan yang sah. Jarak tidak melonjak.

- [ ] **U13 · Rekaman uji** (F04, F05) — Dalam 120 detik beri jeda dari detik 35 ke 51. Tinjau rekaman.
  - **Hasil yang diharapkan.** Celah 16 detik, 13,33%. Mulai segmen baru dan minta peninjauan. Hanya bagian sah boleh diterima.

- [ ] **U14 · Rekaman uji** (F04, F09) — Berikan jarak sah tanpa pengukuran kecepatan puncak.
  - **Hasil yang diharapkan.** Rata-rata terhitung, puncak null ditampilkan sebagai tanda pisah dan dijelaskan.

- [ ] **U15 · Perangkat** (F05) — Hentikan proses setelah sebuah checkpoint. Buka kembali, termasuk percobaan setelah reboot.
  - **Hasil yang diharapkan.** Pulihkan keadaan terakhir sebagai terputus. Tidak ada restart sensor otomatis atau garis lintasan rekaan.

- [ ] **U16 · Perangkat** (F05, F06) — Akhiri 2 km dalam 180 detik saat luring. Tutup aplikasi dan buka lagi.
  - **Hasil yang diharapkan.** Antrean dan ID tetap sama. Estimasi resmi 998 km, 2 km tertunda. Belum ada pengingat baru.

### Sinkronisasi dan transaksi

- [ ] **U17 · API** (F06, F07) — Kirim rekaman U16. Hilangkan respons setelah commit lalu ulangi lima kali dengan kunci dan isi tetap.
  - **Hasil yang diharapkan.** Satu perjalanan, estimasi 1.000 km, rata-rata 40 km/jam, satu pengingat.

- [ ] **U18 · API** (F06) — Gunakan kunci yang sudah dipakai dengan jarak atau jalur berbeda.
  - **Hasil yang diharapkan.** 409 IDEMPOTENCY_MISMATCH. Tidak ada perubahan meter atau pengingat.

- [ ] **U19 · API** (F06) — Kirim ID perjalanan sama dengan kunci baru. Lalu coba ID sama dengan isi berbeda.
  - **Hasil yang diharapkan.** ID sama dengan isi identik tidak menambah jarak. Perubahan isi menghasilkan 409 EVENT_MISMATCH.

- [ ] **U20 · API** (F06) — Kirim dua permintaan identik secara bersamaan. Ulangi dengan dua perjalanan yang waktunya beririsan.
  - **Hasil yang diharapkan.** Percobaan pertama menghasilkan satu efek. Untuk dua sesi beririsan, hanya satu diterima dan lainnya 409.

- [ ] **U21 · PostgreSQL** (F06) — Suntikkan kegagalan uji setelah insert perjalanan tetapi sebelum penulisan pengingat.
  - **Hasil yang diharapkan.** Rollback mencakup perjalanan, estimasi, pengingat, dan hasil permintaan. Retry sah berikutnya berhasil sekali.

- [ ] **U22 · API** (F06) — Gunakan sumber nonaktif, siklus lama, durasi nol, jarak nol, atau waktu selesai sebelum mulai.
  - **Hasil yang diharapkan.** Konflik sumber atau siklus 409. Nilai mustahil 422. Tidak ada perubahan pada kendaraan.

- [ ] **U23 · Android** (F06) — Simulasikan 429 dan 503, kemudian 422. Buka aplikasi lagi.
  - **Hasil yang diharapkan.** Patuhi Retry-After dan jeda meningkat untuk kegagalan sementara. 422 perlu tinjauan, tanpa loop otomatis.

### Ambang dan pengingat

- [ ] **U24 · Kontrak** (F07) — Dari sisa 2.000 m tempuh 1.999 m, lalu 1 m lagi.
  - **Hasil yang diharapkan.** Tampilkan 1 m lagi, kemudian Saatnya servis. Evaluasi ambang sebelum pembulatan.

- [ ] **U25 · Kontrak** (F07) — Dari 998 km tempuh 5 km sekaligus. Baca pengingat dan buka ulang.
  - **Hasil yang diharapkan.** Satu pengingat. Status Lewat 3 km bertahan sesudah dibaca.

- [ ] **U26 · Perangkat** (F07, F10) — Tolak izin notifikasi pada Android 13+. Selesaikan perjalanan hingga ambang.
  - **Hasil yang diharapkan.** Pengingat tetap di aplikasi. Layanan rekam mematuhi ketentuan notifikasi sistem.

### Pencatatan servis

- [ ] **U27 · API** (F08) — Catat servis di 1.000 km dengan interval 100 km. Ketuk simpan dua kali.
  - **Hasil yang diharapkan.** Satu riwayat dan satu penutupan. Siklus baru menargetkan 1.100 km. Odometer tetap 1.000 km.

- [ ] **U28 · API** (F08) — Uji servis di 1.003 km dan servis dini di 998 km pada dua data terpisah.
  - **Hasil yang diharapkan.** Target masing-masing 1.103 km dan 1.098 km. Riwayat sebelumnya tetap ada.

- [ ] **U29 · API** (F08) — Estimasi 1.003 km, panel tepercaya sebelumnya 998 km. Masukkan panel 1.002 km. Ulangi dengan 997 km.
  - **Hasil yang diharapkan.** Perlu alasan dan konfirmasi untuk selisih −1 km. Target menjadi 1.102 km. Angka 997 km ditolak.

- [ ] **U30 · Integrasi** (F05, F08) — Coba servis dengan antrean lama. Kemudian simulasi perjalanan dari siklus yang sudah ditutup di perangkat lain.
  - **Hasil yang diharapkan.** Tahan finalisasi saat ada antrean lokal. Kiriman basi 409, meter baru tidak berubah.

- [ ] **U31 · Integrasi** (F08) — Coba tutup siklus dengan versi kendaraan basi atau tanpa jadwal.
  - **Hasil yang diharapkan.** Tolak dan muat status terbaru. Jangan hilangkan draf atau menggandakan riwayat.

### Riwayat, privasi dan pengalaman pengguna

- [ ] **U32 · Android** (F09) — Pilih mobil pembanding setelah motor mengalami perjalanan, notifikasi, dan servis.
  - **Hasil yang diharapkan.** Angka mobil, histori dan target tidak berubah. Filter serta tautan pengingat menuju kendaraan yang tepat.

- [ ] **U33 · Privasi** (F10) — Periksa permintaan, log, APK dan data lokal setelah keluar serta masuk sebagai B.
  - **Hasil yang diharapkan.** Tidak ada koordinat mentah di API, log privat atau kunci server di APK. Draf A tidak tersedia untuk B.

- [ ] **U34 · Aksesibilitas** (F09, F10) — Uji layar 360 dp, teks 200%, TalkBack, daya rendah, tema terang dan gelap.
  - **Hasil yang diharapkan.** Aksi dapat dicapai, urutan fokus tepat, teks terbaca, dan status dapat dipahami tanpa warna.

- [ ] **U35 · Perangkat** (F04, F07) — Rekam perubahan konfigurasi layar, tombol kembali, dan pemulihan koneksi.
  - **Hasil yang diharapkan.** Tidak ada sesi kedua, pengiriman ganda, atau notifikasi ganda.

- [ ] **U36 · Riset** (F02, F09) — Bandingkan minimal satu manual motor dan satu mobil, catat kilometer, waktu dan kondisi penggunaan.
  - **Hasil yang diharapkan.** Ada rujukan dengan identitas model dan tanggal, atau data contoh diberi label simulasi.

- [ ] **U37 · Kegunaan** (F03, F07) — Tunjukkan Beranda kepada 5 calon pengguna. Beri waktu 5 detik untuk menyebut kendaraan dan sisa jarak tanpa bantuan.
  - **Hasil yang diharapkan.** Minimal 4 dari 5 menjawab nama kendaraan dan status servis dengan benar.

## Bukti awal dan keputusan yang masih terbuka

Paket pendamping berisi alat untuk memeriksa rancangan sebelum membuat APK. Hasil di bawah berasal dari pemeriksaan kontrak, model proses, dan simulasi lokal. Kriteria penerimaan aplikasi tetap perlu diuji di lingkungan Android dan server tim.

| Bahan | Hasil yang sudah diperiksa | Pekerjaan lanjutan |
|---|---|---|
| LAJU-OpenAPI.json | Struktur OpenAPI 3.1.1, 8 jalur dan 11 operasi valid. Contoh permintaan dan respons sesuai skema. | Jalankan terhadap HTTP API yang dipilih. Uji konflik, waktu tunggu dan dua klien bersamaan. |
| Database/001_laju.sql | 30 pemeriksaan lokal dengan PGlite dan identitas tiruan mencakup isolasi, batas data, dan rollback. | Ulangi pada PostgreSQL versi proyek Supabase. Uji JWT, akses pool, kebijakan per baris, dan konkurensi sebenarnya. |
| LAJU-Simulasi.html | Uji browser mencakup luring, kirim ulang, koreksi panel, pengingat, dan kalkulator galat. Dapat dibuka tanpa internet. | Ganti contoh sintetis dengan hasil uji. HTML ini adalah alat evaluasi terpisah dari aplikasi Android. |
| Folder BPMN | Dua model dapat diimpor dan lolos pemeriksaan struktur BPMN 2.0. Tersedia salinan SVG untuk dilihat. | Tinjau bersama pemilik proses dan dosen, terutama alur perbaikan data dan servis dini. |
| Tiga lembar CSV | Uji penerimaan, metrik perangkat, dan rujukan servis memiliki tempat untuk hasil serta bukti. | Tim mengisi hasil aktual sesudah pengujian. Jangan menandai kasus lulus hanya berdasarkan simulasi. |

### Keputusan sebelum mengunci desain

1. **UI.** Sesuaikan Beranda, Rekaman, dan Pengingat setelah referensi pengguna tersedia. Uji pada lima orang. Sedikitnya empat harus bisa menyebut kendaraan dan sisa kilometer dalam lima detik tanpa bantuan.
2. **Perangkat.** Konfirmasi ponsel, versi OS, layanan Google, dan pembanding jarak. Jika sampel lokasi sering terlambat, uji penempatan ponsel dan kondisi sinyal sebelum mengganti penyedia.
3. **Data dan waktu.** Verifikasi pedoman servis dua model kendaraan, ketersediaan kode awal, dan alokasi hari kerja. Gunakan API tiruan dari kontrak jika implementasi lama belum tersedia.

> **Urutan penggunaan.** Tinjau keputusan produk dan pilihan teknologi. Bagi tugas sesuai rencana harian. Gunakan daftar uji untuk mencatat kemajuan dan memilih bukti demo.

## Bahan dan dokumentasi teknis

- **Ringkasan percakapan LAJU, 14 Desember 2026.** LAJU-Ringkasan-Percakapan.md, bagian 1–8. Acuan tujuan, rumus, alur, rute API, batas implementasi dan riwayat keputusan.
- **Panduan fondasi LAJU, 13 Desember 2026.** 01-Panduan-Fondasi-Laju.pdf, hlm. 1–8. Acuan opsi React Native dan Expo, rujukan perawatan, simulasi dan lingkup integrasi.
- **Arahan pemilik proyek, 14 Desember 2026.** Android didahulukan. iOS menjadi opsi berikutnya. Arah visual mengikuti referensi pengguna.

Tautan resmi diperiksa pada 14 Desember 2026. Versi, ambang, dan durasi uji yang diusulkan perlu dibuktikan pada perangkat dan lingkungan tim.

### R01 Pilihan frontend

[React Native, arsitektur baru](https://reactnative.dev/docs/the-new-architecture/landing-page) · [performa React Native](https://reactnative.dev/docs/performance) · [Expo Location](https://docs.expo.dev/versions/latest/sdk/location/) · [arsitektur Flutter](https://docs.flutter.dev/resources/architectural-overview) · [Kotlin Multiplatform](https://kotlinlang.org/docs/multiplatform/kmp-overview.html)

### R02 Versi Android

[Android 17 SDK](https://developer.android.com/about/versions/17/setup-sdk) · [Android Gradle Plugin 9.5](https://developer.android.com/build/releases/gradle-plugin) · [Kotlin bawaan AGP](https://developer.android.com/build/migrate-to-built-in-kotlin) · [Compose BOM](https://developer.android.com/develop/ui/compose/bom) · [rilis AndroidX stabil](https://developer.android.com/jetpack/androidx/versions/stable-channel) · [Room 3.0](https://developer.android.com/jetpack/androidx/releases/room3) · [Google Play services](https://developers.google.com/android/guides/setup)

### R03 Lapisan aplikasi

[Arsitektur Android](https://developer.android.com/topic/architecture/recommendations) · [Hilt](https://developer.android.com/training/dependency-injection/hilt-android) · [arsitektur offline-first](https://developer.android.com/topic/architecture/data-layer/offline-first) · [WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work) · [Supabase Kotlin](https://supabase.com/docs/reference/kotlin/installing) · [Ktor Client](https://ktor.io/docs/client-engines.html) · [serialisasi JSON](https://ktor.io/docs/client-serialization.html)

### R04 Komponen dan styling

[Material 3 dan Expressive](https://developer.android.com/develop/ui/compose/designsystems/material3) · [Navigation 3](https://developer.android.com/guide/navigation/navigation-3) · [aksesibilitas Compose](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) · [optimasi komposisi ulang](https://developer.android.com/develop/ui/compose/performance/bestpractices)

### R05 Posisi dan waktu

[FusedLocationProviderClient](https://developers.google.com/android/reference/com/google/android/gms/location/FusedLocationProviderClient) · [LocationRequest.Builder](https://developers.google.com/android/reference/com/google/android/gms/location/LocationRequest.Builder) · [Location](https://developer.android.com/reference/android/location/Location) · [SystemClock](https://developer.android.com/reference/android/os/SystemClock) · [pembaruan lokasi](https://developer.android.com/develop/sensors-and-location/location/request-updates) · [pengaturan lokasi](https://developer.android.com/develop/sensors-and-location/location/change-location-settings)

### R06 Daya dan alternatif

[Frekuensi, ketelitian dan daya](https://developer.android.com/develop/sensors-and-location/location/battery) · [Batterystats](https://developer.android.com/topic/performance/power/setup-battery-historian) · [LocationManager](https://developer.android.com/reference/android/location/LocationManager) · [Maps Compose](https://developers.google.com/maps/documentation/android-sdk/maps-compose)

### R07 Izin dan layanan

[Izin saat runtime](https://developer.android.com/develop/sensors-and-location/location/permissions/runtime) · [uji lokasi perkiraan](https://developer.android.com/training/location/testing) · [tipe layanan lokasi](https://developer.android.com/develop/background-work/services/fgs/service-types) · [batas peluncuran layanan](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) · [izin notifikasi](https://developer.android.com/develop/ui/views/notifications/notification-permission) · [penghentian oleh pengguna](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping)

### R08 Kinerja Android

[Kinerja Compose](https://developer.android.com/develop/ui/compose/performance) · [metrik Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics) · [penyiapan Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) · [pelacakan sistem](https://developer.android.com/topic/performance/tracing)

### R09 API dan runtime

[Axum](https://docs.rs/axum/latest/axum/) · [Tokio](https://tokio.rs/tokio/tutorial) · [transaksi SQLx](https://docs.rs/sqlx/latest/sqlx/struct.Transaction.html) · [Rust 2024](https://doc.rust-lang.org/edition-guide/rust-2024/index.html) · [Cargo.lock](https://doc.rust-lang.org/cargo/guide/cargo-toml-vs-cargo-lock.html) · [server Ktor](https://ktor.io/docs/server-create-a-new-project.html) · [OpenAPI 3.1.1](https://spec.openapis.org/oas/v3.1.1.html)

### R10 Identitas dan hak akses

[Verifikasi JWT](https://supabase.com/docs/guides/auth/jwts) · [Supabase RLS](https://supabase.com/docs/guides/database/postgres/row-level-security) · [pengamanan Data API](https://supabase.com/docs/guides/api/securing-your-api) · [koneksi PostgreSQL](https://supabase.com/docs/guides/database/connecting-to-postgres) · [PostgreSQL dan kebijakan baris](https://www.postgresql.org/docs/current/ddl-rowsecurity.html)

### R11 Konsistensi data

[Penguncian baris](https://www.postgresql.org/docs/current/explicit-locking.html) · [batasan dan kunci](https://www.postgresql.org/docs/current/ddl-constraints.html) · [set_config](https://www.postgresql.org/docs/current/functions-admin.html) · [tanggal dan waktu PostgreSQL](https://www.postgresql.org/docs/current/datatype-datetime.html)
