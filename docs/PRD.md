# LAJU — Product Requirements Document

**Versi:** 3.0  
**Tanggal:** 14 Desember 2026  
**Status:** Baseline spesifikasi untuk implementasi dan validasi; belum merupakan hasil pengujian  
**Platform:** Android native  
**Lingkup:** MVP privat, offline-first, anggaran operasional Rp0  
**Konteks:** IN255 Proses Bisnis · Kelompok 4 Orang Majus dari Timur; dapat dilanjutkan sebagai proyek pribadi  
**Dokumen sumber:** `LAJU-PRD-dan-Roadmap.md` (V2.0, 14 Desember 2026) dan keputusan pengembangan setelah peninjauan V2.

> **One-line product definition:** LAJU membantu pemilik motor dan mobil mengetahui kapan kendaraan perlu dirawat dengan merekam perjalanan, menghitung estimasi odometer, dan mengingatkan servis secara konsisten, bahkan tanpa koneksi internet.

**Tagline:** Every kilometer matters.

---

## 0. Cara menggunakan dokumen ini

PRD ini adalah sumber kebenaran untuk kebutuhan produk, aturan bisnis, lingkup rilis, dan kriteria penerimaan. Dokumen ini bukan spesifikasi algoritma lengkap, kontrak API final, desain visual final, maupun bukti bahwa aplikasi sudah berjalan.

| Dokumen lanjutan | Tanggung jawab |
|---|---|
| `ARCHITECTURE.md` | ADR, struktur modul, pemilihan codebase, model data, kontrak API, sinkronisasi dan kompatibilitas stack |
| `DESIGN.md` | Referensi per layar, token warna, tipografi, ikon, motion, aksesibilitas dan state visual |
| `TRACKING_ENGINE.md` | Algoritma GPS, satuan, filter, statistik, sampling, checkpoint dan benchmark akurasi |
| `SECURITY.md` | Threat model, trust boundary, autentikasi, otorisasi, anti-abuse, proteksi APK dan supply chain |
| `REFERENCES.md` | Repository, versi/commit, lisensi, audit serta strategi reuse |
| `TESTING.md` | Test plan, fixture, test matrix, keamanan, benchmark dan format bukti |
| `ROADMAP.md` | Urutan fase, dependensi, kapasitas tim dan gate pengerjaan |
| `AGENTS.md` | Instruksi wajib AI coding agent, batas wewenang dan prosedur perubahan |
| `OPERATIONS.md` | Deployment gratis, backup, pemulihan, kuota dan prosedur rilis |

Seluruh dokumen pendamping di atas tersedia di `docs/` (lihat [CONFLICT_RESOLUTION.md](CONFLICT_RESOLUTION.md) untuk resolusi lintas dokumen dan `docs/adr/` untuk catatan perubahan arsitektur). Jika dokumen lanjutan bertentangan dengan aturan produk yang ditetapkan di sini, catat perubahan dan revisi PRD secara eksplisit; jangan memilih interpretasi sendiri.

### 0.1 Istilah normatif

- **WAJIB / MUST:** syarat kelulusan rilis sesuai lingkup.
- **SEBAIKNYA / SHOULD:** target yang diutamakan; penyimpangan memerlukan alasan dan mitigasi.
- **BOLEH / MAY:** pilihan implementasi atau fitur tambahan yang tidak menjadi syarat MVP.
- **TBD:** keputusan atau bukti belum tersedia; tidak boleh dianggap sudah diselesaikan.
- **MVP:** rilis pertama untuk pemakaian privat, bukan sekadar UI demo.

### 0.2 Perubahan dari V2

| Area | Baseline V2 | Keputusan V3 |
|---|---|---|
| Backend | Uji Rust/Axum dengan fallback TypeScript/Ktor | Supabase Edge Functions + TypeScript (runtime Edge/Deno), tanpa backend Rust atau Node.js mandiri pada MVP |
| Offline | Estimasi resmi dan pengingat menunggu server | Estimasi perangkat dan pengingat sementara tersedia offline; server tetap mengesahkan data cloud |
| Servis | Satu jadwal umum berbasis jarak | Satu jadwal umum berbasis jarak, waktu, atau keduanya; mana yang tercapai dahulu |
| UI | Material 3 dengan referensi visual menyusul | Quiet Performance: custom Android-native design system, referensi aplikasi premium, light/dark, motion terkendali |
| Keamanan | JWT, RLS, peran DB, Keystore, transaksi atomik | Pertahankan prinsip tersebut dan tambah registrasi privat, proteksi abuse, release hardening, audit dependensi dan pemisahan akses AI |
| Codebase | Ketersediaan kode awal belum jelas | Vectura Garage kandidat fondasi; starter resmi Android fallback jika audit gagal |
| Pemulihan | Checkpoint, antrean dan retry | Tambah kepemilikan data, ekspor/impor, backup terenkripsi, pemulihan akun dan kegagalan layanan gratis |

**Status keputusan:** perubahan V3 di atas merangkum arah terakhir yang dibahas. Default yang belum pernah dikonfirmasi satu per satu (misalnya bahasa Inggris tambahan, retensi, versi minimum OS, kebijakan pindah perangkat) ditandai sebagai usulan baseline. Tidak ada klaim codebase kandidat telah lulus audit.

---

## 1. Latar belakang dan masalah

Pemilik kendaraan sering mengandalkan stiker bengkel, ingatan, catatan manual, atau angka odometer yang baru diperiksa ketika kendaraan akan diservis. Jika pemilik memiliki motor dan mobil, pencatatan menjadi terpisah dan mudah tertukar. Ketika koneksi buruk, aplikasi yang bergantung pada server tidak dapat diandalkan selama perjalanan.

LAJU mengadaptasi pola perekaman aktivitas seperti Strava untuk penggunaan kendaraan bermotor. Namun, fokusnya bukan kompetisi, navigasi, atau jejaring sosial. Hasil perjalanan dipakai untuk memperkirakan pemakaian kendaraan dan menjaga siklus perawatan.

### 1.1 Problem statements

| ID | Masalah | Dampak | Respons produk |
|---|---|---|---|
| P01 | Pemilik tidak tahu sisa kilometer atau waktu menuju servis | Servis terlambat atau tidak terencana | Ringkasan servis per kendaraan |
| P02 | Pencatatan manual perjalanan tidak konsisten | Estimasi pemakaian tidak lengkap | Perekaman GPS manual start/stop |
| P03 | Jaringan terputus ketika berkendara | Data hilang atau tertunda | Perekaman dan perhitungan lokal |
| P04 | Pengiriman ulang menambah odometer dua kali | Jadwal servis keliru | Identitas perjalanan permanen, transaksi atomik |
| P05 | GPS ponsel berbeda dari odometer kendaraan | Estimasi meleset | Transparansi kualitas dan koreksi bacaan panel |
| P06 | Notifikasi yang dibaca dianggap selesai | Servis yang belum dilakukan terlupakan | Pisahkan status dibaca dan servis selesai |
| P07 | Data pribadi dan riwayat berpotensi bocor | Privasi, kepercayaan dan keamanan terganggu | Isolasi akun, minimisasi data, backup dan kontrol pemilik |
| P08 | UI padat, menyilaukan, atau terlalu animatif | Sulit digunakan, terutama saat bepergian | Desain premium, sederhana, aksesibel, reduced motion |

### 1.2 Hipotesis produk

Jika pengguna dapat memulai rekaman dengan mudah, memperoleh estimasi yang dapat dijelaskan, dan melihat pengingat yang tidak hilang sebelum servis tercatat, pengguna dapat lebih konsisten mengelola perawatan kendaraan tanpa pencatatan perjalanan manual yang berlebihan.

Hipotesis ini perlu divalidasi. Belum ada bukti bahwa LAJU menurunkan frekuensi servis terlambat pada populasi pengguna nyata.

---

## 2. Visi, tujuan dan batas tanggung jawab

### 2.1 Visi

Menjadi pendamping perjalanan dan perawatan kendaraan pribadi yang terasa setenang aplikasi premium, bekerja dengan andal tanpa internet, menghormati data pemilik, dan tidak menuntut perhatian ketika berkendara.

### 2.2 Tujuan produk

| ID | Tujuan | Indikator keberhasilan |
|---|---|---|
| G01 | Pemilik mengetahui status servis dengan cepat | Minimal 4 dari 5 peserta uji memahami kendaraan dan status servis dalam 5 detik |
| G02 | Perjalanan tetap dapat direkam ketika luring | Sesi yang selesai dan checkpoint yang sudah tersimpan dapat dipulihkan |
| G03 | Perhitungan tidak menggandakan jarak | Nol efek ganda pada skenario retry, konflik dan konkurensi yang diuji |
| G04 | Data akun dan kendaraan terpisah | Nol akses silang pada rangkaian uji otorisasi |
| G05 | Aplikasi terasa responsif dan nyaman | Target kinerja dan aksesibilitas §14 terpenuhi atau penyimpangan ditinjau |
| G06 | Pemilik memiliki kendali atas datanya | Ekspor, pemulihan, penghapusan dan keluar akun dapat diuji |
| G07 | MVP bisa digunakan tanpa biaya layanan bulanan | Tidak ada layanan berbayar wajib; simulasi kuota dan fallback offline dibuktikan |

### 2.3 Bukan tujuan produk

LAJU bukan pengganti odometer fisik, rekomendasi pabrikan, diagnosis mekanik, alat navigasi keselamatan, atau sistem pembuktian jarak untuk asuransi, klaim uang maupun penegakan hukum. GPS ponsel mengukur gerak ponsel; aplikasi tidak dapat memastikan bahwa ponsel berada di kendaraan yang dipilih atau bahwa perangkat bebas manipulasi. Pengguna tetap bertanggung jawab mencatat bacaan panel dan mengikuti pedoman servis kendaraan.

Tidak ada klaim bahwa aplikasi kebal reverse engineering, bot, AI uncensored, perangkat root, gangguan jaringan, atau serangan DDoS. Tujuannya membatasi dampak dan menjaga data serta operasi inti tetap aman.

---

## 3. Pengguna, kebutuhan dan konteks penggunaan

| Persona | Kebutuhan utama | Karakter penggunaan |
|---|---|---|
| Pemilik motor harian | Mengingat servis dengan pemakaian rutin | Perjalanan pendek, kemacetan, koneksi berubah-ubah |
| Pemilik mobil | Melihat jarak, riwayat dan batas waktu servis | Perjalanan panjang, kendaraan kadang jarang dipakai |
| Pemilik beberapa kendaraan | Memisahkan odometer dan perawatan | Berganti kendaraan sebelum memulai perjalanan |
| Pengguna yang mengutamakan privasi | Mengontrol penyimpanan dan pemulihan data | Tidak ingin dilacak sepanjang hari atau mengunggah rute |

Persona merupakan asumsi produk, bukan hasil wawancara yang sudah tervalidasi. Referensi Sprint 1–2/BPMN Strava memberi pola pencatatan, antrean dan retry. Wawancara HZ Garage pada Sprint 3 mendukung kebutuhan riwayat; topiknya pengecatan ulang, sehingga bukan bukti interval servis motor atau mobil.

**Target pengalaman:** mudah dipahami semua usia, termasuk pengguna dengan penglihatan terbatas atau sensitivitas motion. Karakter visual terutama menarik bagi pengguna muda dewasa (sekitar 20–25 tahun) tanpa mengorbankan keterbacaan untuk usia lain.

### 3.1 Jobs to be done

- Ketika akan berangkat, saya ingin memilih kendaraan dan mulai merekam dengan cepat tanpa konfigurasi berulang.
- Ketika internet hilang atau layar dikunci, saya ingin perekaman tetap berjalan selama sistem mengizinkan dan data yang sudah tersimpan tidak hilang.
- Ketika tiba, saya ingin melihat jarak, kualitas rekaman dan status servis tanpa menunggu server.
- Ketika kendaraan dirawat, saya ingin mencatat bacaan panel aktual dan memperoleh target servis baru tanpa mengubah riwayat lama.
- Ketika ponsel rusak, diganti, atau layanan gratis berhenti, saya ingin mempunyai cara memulihkan data saya.

---

## 4. Ruang lingkup rilis dan prioritas

| ID | Kapabilitas | Prioritas |
|---|---|---|
| S01 | Akun privat, login/logout, pemulihan akses dan isolasi akun | P0 |
| S02 | Garasi multi-kendaraan motor/mobil, odometer awal dan sumber GPS aktif | P0 |
| S03 | GPS tracking manual, foreground recording, statistik jarak/durasi/kecepatan | P0 |
| S04 | Penyimpanan lokal, checkpoint, pemulihan sesi dan penanganan kualitas GPS | P0 |
| S05 | Odometer estimasi, jadwal umum berdasarkan jarak/waktu, pengingat offline | P0 |
| S06 | Catat servis, koreksi panel dan histori per kendaraan | P0 |
| S07 | Sinkronisasi akun, antrean persisten, idempotency, konflik dan rekonsiliasi | P0 |
| S08 | Pengaturan privasi, ekspor/impor, backup terenkripsi dan hapus akun/data | P0 |
| S09 | Custom design system, light/dark/system, aksesibilitas, reduced motion | P0 |
| S10 | Release signing, kontrol API, dependency audit, uji keamanan dan kinerja | P0 |
| S11 | Bahasa Indonesia dan Inggris, statistik mingguan sederhana | P1 |
| S12 | Jadwal per komponen, grafik historis yang lebih kaya | P2 |
| S13 | Peta rute lokal, ekspor GPX, offline map tiles | P2 |
| S14 | OBD2, GPS eksternal, push notification jarak jauh, iOS | P2 |

P0 wajib untuk rilis MVP privat; P1 dikerjakan setelah P0 stabil, atau dipindahkan ke rilis berikutnya jika waktu tidak cukup. P2 memerlukan persetujuan lingkup baru. Demo akademik boleh menggunakan subset P0 dengan label prototipe, bukan dinyatakan sebagai rilis lengkap.

### 4.1 Di luar MVP

Tidak ada social feed, leaderboard, hadiah perjalanan, otomatis melacak lokasi sepanjang hari, pembayaran, fitur bengkel, iklan, telemetry pemasaran, chatbot/LLM internal, OBD2, peta komersial, microservices, atau fitur berbayar. Tidak ada klaim kompatibilitas iOS.

### 4.2 Default produk yang diusulkan

- Android-only; minSdk 26 menjadi kandidat dan hanya dikunci setelah dependency/build matrix lulus.
- Distribusi APK privat untuk perangkat yang memenuhi ketentuan distribusi yang berlaku; bukan publikasi Play Store wajib.
- Registrasi publik ditutup. Akun diprovisikan secara privat.
- Login pertama dan pemulihan akun membutuhkan jaringan. Tidak ada guest account terpisah pada MVP.
- Satu sesi aktif per ponsel, satu sumber GPS yang berwenang per kendaraan; histori dapat dibaca di perangkat lain yang telah masuk.
- Bahasa Indonesia default; Inggris P1. Satuan km, m, km/jam, waktu lokal; data bisnis menyimpan satuan baku.
- Theme System/Light/Dark; dynamic color nonaktif secara default. Tidak ada iklan atau analytics eksternal.

---

## 5. Alur pengguna dan proses bisnis

```mermaid
flowchart TD
    A[Login dan pilih kendaraan] --> B{Jadwal tersedia?}
    B -->|Ya| C[Beranda status servis]
    B -->|Tidak| D[Jadwal belum diatur]
    D --> C
    C --> E[Mulai saat berhenti aman]
    E --> F{Izin dan lokasi layak?}
    F -->|Tidak| G[Petunjuk pemulihan atau batal]
    G --> C
    F -->|Ya| H[Rekam dan checkpoint lokal]
    H --> I[Akhiri saat berhenti aman]
    I --> J{Mutu rekaman layak?}
    J -->|Tidak lengkap| K[Tinjau bagian sah atau buang]
    K -->|Terima bagian sah| L[Simpan ringkasan dan outbox]
    K -->|Buang| C
    J -->|Ya| L
    L --> M[Proyeksi odometer dan pengingat lokal]
    M --> N{Jaringan tersedia?}
    N -->|Tidak| O[Antrean persisten]
    O --> N
    N -->|Ya| P[Validasi dan transaksi server]
    P -->|Diterima| Q[Rekonsiliasi data resmi]
    P -->|Konflik| R[Tinjau tanpa menambah jarak resmi]
    Q --> S{Servis dilakukan?}
    M --> S
    S -->|Belum| C
    S -->|Ya| T[Catat panel dan waktu servis]
    T --> U[Draf atau commit sesuai koneksi dan antrean]
    U --> C
```

### 5.1 Happy path

1. Pengguna masuk dan menambahkan kendaraan dengan bacaan panel awal. Jadwal bisa diatur atau dilewati.
2. Pengguna memilih kendaraan yang benar sebelum berkendara dan menekan Mulai ketika aman.
3. Aplikasi mengecek izin, menunggu titik lokasi layak, merekam, menghitung jarak dan menyimpan checkpoint tanpa bergantung jaringan.
4. Pengguna mengakhiri perjalanan setelah berhenti. Ringkasan yang layak dan outbox tersimpan atomik.
5. Beranda segera memperbarui estimasi perangkat dan status servis. Jika ambang terlewati, pengingat lokal sementara muncul.
6. Ketika tersedia jaringan, server memvalidasi dan mengesahkan ringkasan sekali. Aplikasi merekonsiliasi proyeksi dan pengingat.
7. Pengguna melakukan servis, memasukkan panel aktual dan tanggal servis. Siklus lama ditutup setelah pencatatan disahkan; siklus berikutnya dihitung dari data aktual.

### 5.2 Jalur alternatif

| Kondisi | Perilaku wajib |
|---|---|
| Izin lokasi ditolak/perkiraan | Garasi dan riwayat tetap dapat diakses; perekaman ditahan; beri alasan dan pilihan pengaturan |
| GPS buruk atau terowongan | Bekukan penambahan jarak yang tidak dapat dibuktikan, tandai celah, jangan mengarang lintasan |
| Internet hilang | Perekaman, ringkasan, proyeksi dan pengingat lokal tetap berjalan; antrean persisten |
| OS menghentikan proses | Pulihkan checkpoint sebagai sesi terputus; jangan menyambung posisi lama secara otomatis |
| Token habis | Pertahankan antrean akun asal, refresh sesuai kebijakan, minta login kembali bila perlu |
| Server menolak permanen | Simpan alasan, keluarkan dari proyeksi otomatis, tampilkan konflik yang dapat ditinjau |
| Server tidak dapat dihubungi | Gunakan data lokal, tandai waktu sinkronisasi terakhir, retry dengan backoff |
| Pengguna lupa merekam | Izinkan koreksi bacaan panel dengan alasan; jangan membuat perjalanan GPS rekaan |

---

## 6. Model mental pengguna dan aturan status data

Tiga jenis jarak harus dibedakan agar pengguna tidak keliru mengira angka GPS adalah odometer fisik.

| Istilah | Makna |
|---|---|
| Bacaan panel aktual | Angka yang dimasukkan pengguna dari odometer kendaraan; sumber manual, bukan verifikasi kriptografis |
| Estimasi tersinkron | Estimasi odometer berdasarkan bacaan panel terakhir dan perjalanan yang diterima server |
| Estimasi perangkat | Estimasi tersinkron ditambah perjalanan lokal layak yang belum disahkan dan belum tercakup dalam snapshot server |
| Jarak sesi aktif | Jarak valid selama sesi yang masih berjalan; belum merupakan perjalanan final |
| Perlu ditinjau | Data yang tidak otomatis diperhitungkan sampai masalahnya diselesaikan |

UI membaca penyimpanan lokal sebagai sumber keadaan tampilan. PostgreSQL menjadi sumber pengesahan data cloud, bukan syarat agar perhitungan lokal dapat ditampilkan. Jangan menambahkan sesi aktif atau perjalanan tertunda dua kali ketika snapshot server sudah memuat peristiwa tersebut.

### 6.1 State sesi

| State | Makna | Transisi yang sah |
|---|---|---|
| `IDLE` | Tidak ada perekaman | `WAITING_FIX` |
| `WAITING_FIX` | Menunggu lokasi layak | `RECORDING`, `CANCELLED`, `INTERRUPTED` |
| `RECORDING` | Sesi aktif | `FINALIZING`, `INTERRUPTED` |
| `INTERRUPTED` | Sesi terputus; checkpoint tersedia | `REVIEW_REQUIRED`, `DISCARDED` |
| `FINALIZING` | Validasi dan simpan ringkasan | `COMPLETED`, `REVIEW_REQUIRED`, `DISCARDED` bila tidak ada segmen layak |
| `REVIEW_REQUIRED` | Mutu tidak memenuhi ambang atau sesi terputus | `COMPLETED` untuk bagian sah, `DISCARDED` |
| `COMPLETED` | Ringkasan lokal final | Status sinkronisasi berjalan terpisah |
| `CANCELLED` / `DISCARDED` | Tidak berkontribusi pada odometer | Terminal |

Status sinkronisasi terpisah: `LOCAL_PENDING`, `SENDING`, `RETRY_WAIT`, `AUTH_REQUIRED`, `SYNCED`, `CONFLICT`, `REJECTED`. Status kualitas terpisah: `GOOD`, `PARTIAL`, `INVALID`. Nama enumerasi final ditetapkan dalam arsitektur, tetapi makna ini tidak boleh dicampur.

Setiap operasi finalisasi memiliki efek bisnis paling banyak satu kali, bukan jaminan HTTP dikirim sekali. Pemulihan setelah crash harus menjaga perbedaan antara data lokal yang sudah durable dan data yang masih di memori.

---

## 7. Kebutuhan fungsional

ID di bawah merupakan ID stabil V3. ID V2 F01–F10 dipertahankan sebagai keterlacakan; cakupannya diperluas dan F11–F15 ditambahkan.

| ID | Kapabilitas | Kriteria penerimaan inti | Prioritas |
|---|---|---|---|
| F01 | Akun dan identitas | Akun privat dapat masuk, keluar dan memulihkan akses; A tidak dapat membaca atau mengubah data B, termasuk cache dan backup | P0 |
| F02 | Garasi | Buat motor/mobil, alias, panel awal, sumber GPS, jadwal opsional; data invalid ditolak | P0 |
| F03 | Persiapan perjalanan | Pilih kendaraan, cek sumber/izin/GPS; identitas dikunci setelah Mulai; tidak ada sesi kedua | P0 |
| F04 | Tracking offline | Tampilkan jarak, durasi, GPS dan kecepatan jika tersedia; rekam ketika layar terkunci selama OS mengizinkan | P0 |
| F05 | Pemulihan sesi | Checkpoint durable; akhir sesi atomik; restart memunculkan sesi terputus yang dapat ditinjau tanpa lintasan rekaan | P0 |
| F06 | Sinkronisasi aman | Retry, timeout, concurrency dan konflik tidak menggandakan meter; proyeksi lokal direkonsiliasi | P0 |
| F07 | Pengingat | Jarak/waktu yang jatuh tempo memunculkan satu pengingat per siklus; dibaca tidak sama dengan selesai; tersedia offline | P0 |
| F08 | Pencatatan servis | Masukkan panel aktual, tanggal, jenis pekerjaan dan catatan; tutup siklus sekali; hitung target berikutnya | P0 |
| F09 | Riwayat | Per kendaraan: perjalanan, durasi, jarak, rata-rata, puncak bila ada, kualitas, sinkronisasi dan histori servis | P0 |
| F10 | Privasi dan kontrol | Riwayat tanpa izin lokasi; sensor berhenti setelah sesi; notifikasi opsional; data antar akun terisolasi | P0 |
| F11 | Koreksi odometer | Catat nilai sebelum/sesudah, waktu dan alasan tanpa mengubah histori perjalanan; jangan hitung jarak lama dua kali | P0 |
| F12 | Portabilitas dan recovery | Ekspor JSON/CSV, backup terenkripsi dan restore teruji; data dapat dipulihkan tanpa ketergantungan cloud | P0 |
| F13 | Pengelolaan akun/data | Keluar dengan kontrol antrean; hapus akun dan data sesuai kebijakan; tampilkan status penghapusan yang sebenarnya | P0 |
| F14 | Preferensi tampilan | Light/Dark/System, text scaling, TalkBack, motion terkendali; bahasa Indonesia | P0 |
| F15 | Statistik dan lokalisasi tambahan | Ringkasan mingguan dan bahasa Inggris tanpa mengubah perhitungan atau format data tersimpan | P1 |

### 7.1 Akun dan sesi offline (F01, F10, F13)

- Akun dibuat secara privat; tidak ada formulir registrasi publik yang membuka akses langsung ke sistem.
- Autentikasi cloud hanya diperlukan untuk operasi cloud. Setelah login pertama berhasil dan data tersimpan, hilangnya jaringan atau kedaluwarsa access token tidak menghapus data lokal atau menghentikan sesi GPS yang sah.
- Akses lokal tetap terikat akun/perangkat yang sebelumnya diotorisasi; logout eksplisit, penguncian data lokal, dan pergantian akun tidak boleh membuka cache akun lain. Status pencabutan akun tidak dapat diketahui saat benar-benar offline; jelaskan batas ini dan lakukan rekonsiliasi ketika online.
- Sebelum logout dengan antrean, tawarkan sinkronisasi ketika online, ekspor/backup, atau keluar dengan penyimpanan terkunci jika tersedia. Jangan membuang data secara diam-diam. Saat rekaman aktif, minta pengguna mengakhiri atau membatalkan dengan aman sebelum logout.
- Reset akses, MFA TOTP bila diaktifkan, dan pemulihan perangkat harus mempunyai prosedur yang teruji. Tidak ada rahasia administrator atau kode pemulihan di APK maupun log.

### 7.2 Garasi dan sumber (F02, F03)

Kendaraan membutuhkan jenis (motor/mobil), alias, bacaan panel awal nonnegatif, identitas pemilik dan sumber aktif. Merek/model/tahun boleh opsional; jika jadwal diklaim berasal dari pabrikan, model dan rujukannya wajib dicatat.

Sumber GPS adalah identitas logis, bukan bukti perangkat fisik. Pindah perangkat perekam memerlukan pengesahan online dan pemeriksaan antrean yang diketahui; perangkat lama yang mengirim peristiwa sesudah pencabutan sumber mendapat konflik. Jangan menghapus histori saat sumber berubah. Perangkat pembaca lain tidak otomatis menjadi sumber perekam.

### 7.3 Perekaman (F03–F05)

- Mulai dan akhiri manual. Jangan merekam otomatis sepanjang hari. Perekaman baru dimulai setelah titik pertama layak; UI merespons tombol sebelum GPS siap.
- Rekam selama foreground location service diizinkan sistem, dengan indikator layanan yang sesuai. Izin lokasi presisi diperlukan untuk perekaman jarak; riwayat tidak memerlukan izin lokasi.
- Durasi dihitung dengan waktu monoton, termasuk berhenti di lampu merah. Waktu UTC dipakai untuk histori dan sinkronisasi. Perubahan jam atau reboot tidak boleh menghasilkan durasi negatif atau segmen lintas reboot.
- Sampel yang terlalu lama, berulang, mundur, tidak akurat, atau tidak masuk akal tidak menambah jarak. Celah sinyal tidak dijembatani dengan garis rekaan.
- Checkpoint berkala (target awal 5 detik) dan finalisasi persistensi wajib. Data sebelum checkpoint terakhir belum tentu dapat dipulihkan; tampilkan batas ini pada sesi terputus. Jika tidak ada segmen sah, perjalanan tidak boleh menambah odometer.
- Status GPS, kualitas dan usia data harus terlihat. Nilai yang tidak tersedia ditampilkan sebagai “—”, bukan nol. Smoothing tampilan tidak mengubah catatan asli.

### 7.4 Sinkronisasi (F06)

Ringkasan final dan outbox disimpan dalam transaksi lokal yang sama. Identitas peristiwa tetap selama retry; isi yang sudah dikirim tidak diubah. Server memverifikasi pemilik, sumber, siklus, urutan waktu, mutu dan kewajaran sebelum mutasi.

Perjalanan yang sudah tercakup dalam snapshot tidak boleh ditambahkan lagi pada proyeksi perangkat. Retry identik setelah commit mengembalikan hasil yang konsisten. ID sama dengan isi berbeda menghasilkan konflik, bukan overwrite. Server menambahkan jarak, memperbarui versi, mengevaluasi pengingat dan mencatat hasil permintaan dalam satu transaksi atomik. Kegagalan parsial harus rollback.

Perangkat memproses antrean secara berurutan per kendaraan, dengan satu pengirim efektif, retry terbatas/backoff dan penghormatan terhadap batas layanan. Respons basi tidak menimpa snapshot yang lebih baru. Peristiwa konflik tidak mengubah estimasi resmi; UI harus menunjukkan bahwa proyeksi berubah atau perlu ditinjau. Perjalanan baru yang bergantung pada perubahan sumber/siklus yang belum disahkan ditahan bila belum aman dikirim.

### 7.5 Pengingat (F07)

Pengingat memiliki identitas per kendaraan dan siklus. Status bisnis (`ACTIVE`, `CLOSED`) dipisahkan dari tanda dibaca dan status pengiriman notifikasi. Jika kondisi jarak dan waktu tercapai bersamaan, tetap satu pengingat. Notifikasi OS boleh ditolak, tetapi status servis dalam aplikasi tetap tersedia.

Pengingat lokal sementara muncul bila proyeksi valid mencapai target atau tanggal jatuh tempo telah tiba saat offline. Saat server menyetujui siklus yang sama, rekonsiliasi menjadi pengingat resmi tanpa alert kedua. Jika proyeksi kemudian ditolak atau dikoreksi, status dihitung ulang dan alasan tampil; jangan membiarkan pengingat sementara palsu. Pengingat resmi yang sudah tercapai tetap aktif sampai servis menutup siklus, kecuali koreksi administratif eksplisit yang tercatat dan ditinjau; penghapusan otomatis karena notifikasi dibaca dilarang.

Pemeriksaan batas waktu terjadi ketika aplikasi dibuka, pada perubahan jadwal, dan melalui penjadwalan lokal yang diizinkan OS. WorkManager tidak menjamin alarm tepat waktu; MVP tidak menjanjikan notifikasi pada detik tertentu saat proses mati. Perubahan zona waktu tidak mengubah tanggal jatuh tempo yang sudah ditetapkan.

### 7.6 Servis dan koreksi (F08, F11)

Pencatatan servis membutuhkan kendaraan, tanggal servis, bacaan panel aktual, jenis pekerjaan dan catatan opsional. Pengguna melihat selisih dengan estimasi serta pratinjau target baru sebelum konfirmasi. Servis dini, tepat waktu dan terlambat diperbolehkan.

Jika ada rekaman aktif, perjalanan tertunda atau konflik yang belum selesai, simpan draf dan tahan finalisasi. Jika jaringan tidak ada, draf servis boleh dicatat dan ditampilkan terpisah, tetapi tidak menutup siklus resmi atau menerbitkan target baru sebagai data resmi. Pemilik dapat melihat pratinjau target. Setelah antrean diselesaikan dan koneksi pulih, periksa versi, sumber, dan siklus lagi; jika berubah, pengguna perlu konfirmasi ulang. Kebijakan ini menjaga pencatatan lokal tetap berguna tanpa mengarang komit server.

Koreksi panel tanpa servis mengikuti aturan yang sama untuk urutan peristiwa dan peninjauan; tidak mereset interval atau tanggal servis. Tolak panel di bawah bacaan fisik terkonfirmasi terakhir pada MVP (penggantian odometer fisik tidak didukung). Koreksi boleh menurunkan estimasi jika panel masih memenuhi batas fisik. Riwayat perjalanan yang sudah diterima tidak diubah. Pembaruan panel yang sah menjadi anchor baru; peristiwa lama yang mungkin tercakup di panel tidak boleh diterima diam-diam.

### 7.7 Riwayat (F09)

Riwayat terbaru dahulu, filter kendaraan dan tab perjalanan/servis. Detail perjalanan menyajikan sumber, waktu mulai/akhir, durasi, jarak, rata-rata, puncak jika valid, indikator kualitas dan status sinkronisasi. Detail servis menyajikan tanggal, bacaan panel, pekerjaan, siklus dan target baru. Koreksi panel dan konflik memiliki jejak audit yang bisa dibaca pemilik. Riwayat tidak boleh bergantung pada peta atau koneksi internet.

### 7.8 Portabilitas dan pemulihan (F12, F13)

- Ekspor data pemilik dalam JSON ber-versi dan CSV yang terbaca manusia. Ekspor ini bukan backup kredensial; jelaskan bahwa file ekspor biasa tidak terenkripsi dan dapat memuat data pribadi.
- Backup terenkripsi menggunakan format yang dapat dipulihkan di perangkat pengganti melalui rahasia pemulihan yang dimiliki pengguna, bukan hanya kunci Keystore yang terikat perangkat lama. Tidak menyertakan refresh token atau secret server. Desain kriptografi detail di `SECURITY.md`.
- Restore memvalidasi format, versi, kepemilikan, integritas dan batas ukuran sebelum mutasi. Default merge berbasis identitas peristiwa; impor berulang tidak menggandakan jarak. Perbedaan isi memicu tinjauan. Data hasil restore tidak otomatis dinyatakan sudah tersinkron.
- Backup lokal dapat disalin ke lokasi yang dipilih pemilik. Sinkronisasi cloud bukan pengganti backup independen. Perlu uji restore nyata sebelum rilis.
- Penghapusan akun/cloud memerlukan autentikasi, konfirmasi dan jaringan. Penghapusan offline hanya dapat menghapus data lokal atau menyimpan permintaan tertunda yang dijelaskan; jangan mengklaim server sudah menghapus data. Retensi provider/backup dapat membatasi penghapusan instan.

---

## 8. Aturan bisnis dan perhitungan

Aturan berikut wajib konsisten di Android, API, database, test fixture dan ekspor. Detail implementasi matematis dibahas di `TRACKING_ENGINE.md`; detail transaksi di `ARCHITECTURE.md`.

### 8.1 Satuan dan rumus

| ID | Aturan |
|---|---|
| B01 | Jarak bisnis disimpan sebagai bilangan bulat meter nonnegatif. Akumulasi internal boleh memakai presisi lebih tinggi dan dibulatkan sekali pada finalisasi. Jangan membulatkan setiap titik GPS. |
| B02 | Estimasi tersinkron = anchor panel terakhir + jumlah meter perjalanan sah yang diterima dan belum tercakup oleh anchor tersebut. |
| B03 | Estimasi perangkat = estimasi tersinkron + jumlah perjalanan lokal final yang layak dan belum tercakup dalam snapshot resmi. Sesi aktif ditampilkan terpisah. |
| B04 | Target jarak = bacaan panel saat servis terakhir + interval meter positif. |
| B05 | Sisa jarak = target jarak − estimasi. Nol berarti jatuh tempo; negatif berarti telah terlewat. Evaluasi ambang sebelum pembulatan tampilan. |
| B06 | Kecepatan rata-rata perjalanan dalam km/jam = 3,6 × jarak meter / durasi detik. Durasi mencakup waktu berhenti, bukan moving time. Durasi nol tidak sah. |
| B07 | Kecepatan puncak = maksimum pembacaan kecepatan valid sebelum penghalusan visual. Jika tidak tersedia, gunakan null dan tampilkan “—”. |
| B08 | Jarak sesi yang disahkan tidak negatif. Jangan menganggap jarak nol sebagai perjalanan sah yang menambah odometer. |
| B09 | Satu peristiwa perjalanan atau servis hanya boleh memiliki satu efek bisnis, termasuk retry, import dan permintaan bersamaan. |
| B10 | Data sumber yang dicabut, siklus lama, interval tumpang tindih atau peristiwa yang tercakup anchor lama perlu ditolak/ditinjau sebelum mutasi. |

**Batas angka:** tolak NaN, infinity, overflow, nilai negatif yang tidak diizinkan, waktu terbalik dan data di luar batas kewajaran. Batas maksimum meter/durasi per perjalanan, toleransi speed dan skew harus ditetapkan serta diuji pada dokumen tracking dan arsitektur. Jangan mengambil angka kecepatan puncak sebagai bukti keselamatan perjalanan.

### 8.2 Jadwal servis jarak dan waktu

Satu kendaraan mempunyai paling banyak satu jadwal umum aktif. Pilihan jadwal: jarak saja, waktu saja, atau gabungan. Jadwal yang belum lengkap tidak memicu pengingat; tampilkan `Jadwal belum diatur`.

- Mode jarak memerlukan bacaan panel saat servis terakhir dan interval meter positif.
- Mode waktu memerlukan tanggal servis terakhir dan interval kalender positif dalam bulan; alternatif hari dapat ditambahkan setelah skema disepakati. Tanggal jatuh tempo dihitung dalam zona jadwal yang ditetapkan saat pembuatan (default zona perangkat, misalnya Asia/Jakarta), kemudian disimpan secara eksplisit.
- Penambahan bulan menggunakan kalender: bila tanggal asal tidak ada pada bulan target, gunakan hari terakhir bulan tersebut. Contoh 31 Januari + 1 bulan = 28 Februari pada tahun nonkabisat.
- Pada hari jatuh tempo, kondisi waktu dianggap tercapai sejak awal tanggal lokal. Jangan mengubah tanggal yang sudah disimpan hanya karena pengguna bepergian atau mengganti zona waktu perangkat.
- Pada mode gabungan, servis jatuh tempo ketika **salah satu** batas tercapai, bukan setelah keduanya tercapai. UI menampilkan kedua nilai secara terpisah tanpa menebak konversi hari menjadi kilometer.
- Tanggal/jam masa depan untuk servis aktual tidak diterima di luar toleransi clock yang disepakati. Tanggal servis tidak boleh mendahului servis terkonfirmasi terakhir. Validasi online menggunakan waktu server, offline menandai keterbatasan jam perangkat.
- Servis aktual menutup siklus yang berlaku dan membuat siklus baru dari panel serta tanggal aktual dengan interval yang berlaku untuk siklus berikutnya. Jadwal tanpa rujukan pabrikan harus diberi label `Masukan pemilik` atau `Simulasi`.
- Pengeditan interval pada MVP berlaku untuk jadwal pertama yang belum dibuat atau siklus berikutnya melalui catat servis. Jangan diam-diam mengubah target siklus aktif; perubahan khusus di tengah siklus adalah fitur lanjutan dengan audit trail.

### 8.3 Contoh perhitungan yang harus dapat direproduksi

| Skenario | Input | Hasil wajib |
|---|---|---|
| Awal | Panel 998 km, servis terakhir 900 km, interval 100 km | Target 1.000 km; sisa 2 km |
| Perjalanan offline | Tambahan 2 km selama 180 detik | Estimasi perangkat 1.000 km, resmi 998 km; rata-rata 40 km/jam; pengingat sementara |
| Sinkronisasi | Perjalanan yang sama diterima | Resmi 1.000 km; satu pengingat untuk siklus; tidak ada alert ganda |
| Retry | Peristiwa yang sama dikirim ulang 5 kali | Tetap 1.000 km, satu perjalanan, satu pengingat |
| Lewat | Tambah perjalanan sah 3 km | Estimasi 1.003 km; lewat 3 km |
| Servis terlambat | Panel aktual 1.003 km, interval tetap | Target baru 1.103 km; pengingat lama ditutup |
| Servis dini | Panel aktual 998 km, interval tetap (fixture terpisah) | Target baru 1.098 km |
| Koreksi tanpa servis | Resmi 1.003 km, panel 1.002 km, anchor fisik sebelumnya 998 km | Estimasi baru 1.002 km setelah konfirmasi; histori tetap; target lama tidak direset |
| Ambang presisi | Sisa 2.000 m, tambah 1.999 m lalu 1 m | `1 m lagi`, kemudian `Saatnya servis` |
| Waktu lebih dahulu | Servis 31 Januari 2026, interval 1 bulan, batas km belum tercapai | Jatuh tempo 28 Februari 2026; satu pengingat |
| Jarak lebih dahulu | Tanggal belum jatuh tempo, target km tercapai | Pengingat segera aktif; tanggal tetap ditampilkan |
| Tanpa jadwal | Perjalanan sah 2 km | Estimasi bertambah; target/sisa tidak tersedia |

Interval 100 km pada contoh hanya fixture pengujian, bukan rekomendasi perawatan kendaraan.

### 8.4 Invarian integritas

1. Data motor tidak berubah karena operasi mobil dan sebaliknya.
2. Identitas pemilik berasal dari sesi yang diverifikasi, bukan nilai bebas dari badan request.
3. Satu kendaraan tidak mempunyai dua sumber aktif atau dua jadwal aktif sekaligus.
4. Satu siklus tidak memiliki lebih dari satu pengingat aktif atau lebih dari satu penutupan servis.
5. Histori perjalanan yang disahkan tidak ditulis ulang karena koreksi panel.
6. Mutasi cloud tidak terjadi sebagian; operasi yang gagal tidak mengubah odometer.
7. Salinan dari perangkat lama, restore, retry atau snapshot basi tidak boleh menambah data ganda.
8. Nilai yang dihitung untuk UI tidak boleh menjadi sumber penghitungan resmi; animasi tidak memengaruhi meter, durasi, target atau puncak.

---

## 9. Data produk dan privasi

### 9.1 Entitas konseptual

| Entitas | Informasi minimal | Aturan |
|---|---|---|
| Account | ID pemilik, status akses, preferensi | Identitas unik; tidak menyimpan password dalam tabel bisnis |
| Vehicle | ID, pemilik, tipe, alias, anchor panel, estimasi, sumber, versi | Seluruh operasi terikat pemilik |
| Source | ID logis, kendaraan, aktif/dicabut | Satu sumber aktif per kendaraan |
| Schedule/Cycle | ID siklus, mode, anchor servis, interval, target meter/tanggal, rujukan | Satu siklus aktif; histori dipertahankan |
| Trip | ID, kendaraan, sumber, siklus, waktu, meter, durasi, puncak, mutu, filter version | ID stabil; tidak menyimpan koordinat mentah di cloud |
| Reminder | ID, siklus, alasan jatuh tempo, status dibaca/ditutup | Identitas logis konsisten antara lokal dan cloud |
| Service | ID, kendaraan, siklus, waktu/tanggal, panel, pekerjaan, catatan | Tutup satu siklus sekali |
| OdometerAdjustment | ID, nilai sebelum/sesudah, alasan, waktu, anchor | Audit tanpa mengubah histori trip |
| Outbox/Request | Identitas peristiwa, hash/isi stabil, status, retry | Persisten, deduplikasi, minimisasi data |

Ini bukan ERD final atau skema SQL. Constraint, indeks, strategi migrasi, tipe data dan hak akses dijabarkan di `ARCHITECTURE.md`.

### 9.2 Kebijakan pengumpulan data

| Data | Lokal MVP | Cloud MVP |
|---|---|---|
| Koordinat GPS mentah | Hanya sementara untuk menghitung segmen aktif; tidak dipertahankan sebagai histori rute | Tidak dikirim |
| Checkpoint ringkasan | Ya, sampai sesi dituntaskan | Tidak dikirim sebagai stream GPS |
| Ringkasan perjalanan, kualitas | Ya | Ya, untuk sinkronisasi |
| Bacaan panel, jadwal, riwayat servis | Ya | Ya, sesuai pemilik |
| Token sesi | Penyimpanan terlindungi | Diproses layanan autentikasi, tidak masuk log bisnis |
| Catatan pengguna | Ya | Ya jika disinkronkan; validasi ukuran dan perlakukan sebagai data tak tepercaya |
| Analytics iklan atau identitas pemasaran | Tidak | Tidak |

Default MVP tidak menyimpan rute lengkap. Jika fitur peta kemudian disetujui, buat persetujuan dan retensi lokasi eksplisit, opsi hapus rute, serta sumber map tiles yang sah. Jangan diam-diam mengunggah histori lokasi ke SDK pihak ketiga.

**Retensi baseline:** histori bisnis disimpan selama akun/data diperlukan atau sampai dihapus pemilik. Data uji dihapus paling lambat 30 hari setelah penilaian sesuai usulan V2, setelah bukti yang diperlukan tersedia. Retensi log teknis, outbox selesai, permintaan deduplikasi dan backup ditetapkan di `OPERATIONS.md`. Penghapusan catatan request tidak boleh menghilangkan proteksi keunikan peristiwa yang masih relevan.

---

## 10. Pengalaman pengguna dan layar

### 10.1 Information architecture

Empat tujuan navigasi utama: Beranda, Garasi, Riwayat, Pengaturan. Rekam adalah tindakan utama dari Beranda, bukan tab yang membuat sesi kedua. Pengingat dapat dibuka dari Beranda dan notifikasi terkait kendaraan. Tombol kembali tidak menghentikan sesi secara tidak sengaja.

| ID | Layar | Informasi utama dan tindakan | Edge case wajib |
|---|---|---|---|
| UI01 | Onboarding/akun | Tujuan, privasi, masuk, pemulihan | Tidak ada registrasi publik; koneksi/akses gagal; sesi terkunci |
| UI02 | Garasi | Motor/mobil, alias, estimasi, sumber, jadwal | Kosong, jadwal belum lengkap, sumber dicabut |
| UI03 | Beranda | Kendaraan aktif, sisa km/waktu, estimasi, status sync, Mulai | Tanpa kendaraan, luring, jatuh tempo, data sementara, konflik |
| UI04 | Persiapan | Kendaraan, izin, GPS, Mulai/Batal | Menunggu fix, izin perkiraan, GPS nonaktif |
| UI05 | Rekaman | Jarak, durasi, kecepatan valid, status GPS | Sinyal lemah, layar terkunci, proses terputus, baterai rendah |
| UI06 | Ringkasan | Jarak, durasi, statistik, kualitas, simpan/tinjau | Parsial, gagal simpan, pending, retry |
| UI07 | Pengingat | Target, status, baca, Catat servis | Sementara, resmi, waktu/meter, notifikasi ditolak |
| UI08 | Catat servis/koreksi | Panel, tanggal, alasan/pekerjaan, preview target | Draf offline, antrean, konflik versi, nilai tidak valid |
| UI09 | Riwayat/detail | Filter kendaraan, perjalanan, servis, koreksi | Kosong, parsial, tidak tersinkron, pagination |
| UI10 | Pengaturan | Akun, tema, bahasa, izin, privasi, backup, hapus data | Logout dengan pending, restore gagal, server tidak tersedia |

### 10.2 Arah desain: Quiet Performance

Premium, sporty, presisi, hangat dan playful secukupnya. Terinspirasi prinsip Apple, bukan meniru visual iOS secara literal atau memakai aset Apple tanpa lisensi. Aplikasi tetap Android-native dan menghormati pola sistem Android.

Referensi resmi: [Apple HIG](https://developer.apple.com/design/human-interface-guidelines/), [Strava](https://www.strava.com/), [Gentler Streak](https://gentlerstreak.com/), [Linear](https://linear.app/), [Bevel](https://www.bevel.health/). [TweakCN](https://tweakcn.com/) digunakan untuk eksplorasi palet; Mobbin, Refero dan Page Flows boleh dipakai sesuai akses gratis. Referensi tidak berarti menyalin antarmuka atau mengambil aset berhak cipta.

| Elemen | Arah baseline (detail di DESIGN.md) |
|---|---|
| Light mode | Soft ivory, latar usulan #F5F3EE; teks #212522; aksen #B84320 |
| Dark mode | Soft charcoal, latar usulan #191B1D; teks #EDEEE9; aksen #FF9B76 |
| Tipografi | Manrope untuk heading, Inter untuk isi/angka tabular; font lokal |
| Ikon | Phosphor resmi, Regular/Fill konsisten; tidak mencampur keluarga ikon tanpa alasan |
| Komponen | Compose custom design system; Material 3 sebagai fondasi bila sesuai; Compose Unstyled opsional per kebutuhan |
| Motion | Transisi singkat, interruptible, tanpa overshoot/bounce default; reduced motion |
| Layout | Hierarki data, ruang napas, bukan kumpulan kartu generik, gradien/neon/glow berlebihan |

Palet adalah proposal visual, belum desain final. Semua pasangan warna, komponen state dan ukuran teks perlu diuji. Jangan menggunakan warna sebagai satu-satunya indikator status. Kontrol sentuh minimum 48 dp; target kontras teks biasa 4,5:1 dan teks besar 3:1, sesuai kategori aksesibilitas. Uji layar 360 dp, text scale 200%, TalkBack, dark/light/system dan pengaturan motion.

### 10.3 Interaksi saat berkendara

Jangan mendorong penggunaan ponsel saat kendaraan bergerak. Mulai/akhir sesi dan pengisian formulir dilakukan setelah berhenti aman. Layar rekaman mengutamakan angka besar, status yang stabil dan sedikit aksi. Tidak ada pop-up promosi, leaderboard, animasi dekoratif berulang atau perubahan kamera otomatis yang mengganggu. Pemberitahuan nonmendesak tidak mengambil alih layar ketika sesi aktif. Aplikasi tidak mengklaim dapat menentukan secara andal apakah pengguna pengemudi atau penumpang.

### 10.4 Loading dan kegagalan

Jangan mengganti layar berisi data menjadi layar kosong saat refresh. Gunakan cache yang relevan dengan penanda usia data; pisahkan loading awal, refresh, empty, offline, permission denied, weak GPS, recovery, low battery dan conflict. Pesan kesalahan harus menyebut dampak pada data serta tindakan yang tersedia tanpa membocorkan detail internal.

---

## 11. Batasan arsitektur dan tech stack

PRD mengunci arah, bukan seluruh dependency graph. Versi stabil yang kompatibel harus dibuktikan oleh build dan test matrix; tidak ada kewajiban memakai versi terbesar atau terbaru secara membabi buta.

| Layer | Baseline |
|---|---|
| Android | Kotlin, Jetpack Compose, custom LAJU design system |
| State dan async | ViewModel, StateFlow, coroutines, UDF |
| DI/build | Hilt, KSP, Gradle version catalog dan wrapper |
| Navigasi | Navigation 3 setelah kompatibilitas teruji |
| Local persistence | Room/SQLite, DataStore, transactional outbox |
| Tracking | Fused Location Provider, satu foreground location service, domain engine deterministik |
| Sinkronisasi | WorkManager dan immediate send yang terkoordinasi |
| Networking | Ktor Client + OkHttp, kotlinx.serialization, HTTPS |
| Cloud | Supabase Edge Functions (TypeScript, runtime Edge/Deno), PostgreSQL, Supabase Auth |
| Security | Android Keystore, signing, R8, JWT, least privilege, private schema/RLS, rate limit |
| Testing | JUnit, Compose UI Test, Macrobenchmark, Perfetto, security/dependency scanners |

**Resolusi konflik:** jangan menggunakan dua tracking engine, dua navigasi aktif, dua HTTP stack independen atau dua sumber kebenaran UI. Jika codebase kandidat menggunakan Retrofit, migrasi hanya setelah baseline berjalan dan kontrak kompatibel; jangan membongkar modul yang sehat hanya karena preferensi library. Gunakan Node.js bila diperlukan oleh tooling pengembangan, bukan sebagai runtime Android atau server produksi kedua. Jika Node.js murni menjadi syarat baru, revisi ADR dan batas biaya sebelum implementasi.

### 11.1 Strategi open-source

| Referensi | Peran | Kebijakan |
|---|---|---|
| [Vectura Garage](https://github.com/fearmikey/Vectura-Garage) | Kandidat codebase kendaraan | Audit build, kualitas, lisensi, data dan dependency sebelum adopsi |
| [Android Architecture Templates](https://github.com/android/architecture-templates) | Fallback starter | Gunakan jika codebase kandidat tidak lulus |
| [Now in Android](https://github.com/android/nowinandroid) | Referensi arsitektur dan testing | Adaptasi pola, bukan menyalin keseluruhan produk |
| [Traccar](https://github.com/traccar/traccar), [Client SDK](https://github.com/traccar/traccar-client-sdk) | Referensi tracking kendaraan | SDK hanya jika API, privasi dan perilaku offline sesuai; jangan upload rute otomatis |
| [OpenTracks](https://github.com/OpenTracksApp/OpenTracks) | Referensi matematika GPS/statistik | Uji terhadap kendaraan, bukan hanya olahraga |
| [LubeLogger](https://github.com/hargata/lubelog) | Referensi logika perawatan | Evaluasi aturan jadwal; tidak mengadopsi server tambahan |
| [Wanderer](https://github.com/open-wanderer/wanderer), [GPSLogger](https://github.com/mendhak/gpslogger), [Colota](https://github.com/dietrichmax/colota) | Referensi UX, GPS, retry dan hemat daya | Pelajari pola; jangan salin kode tanpa audit lisensi/kompatibilitas |
| [Compose Unstyled](https://github.com/composablehorizons/compose-unstyled), [Compose Samples](https://github.com/android/compose-samples) | Referensi komponen UI | Adopsi selektif, tanpa duplikasi komponen |
| [Phosphor](https://github.com/phosphor-icons/core), [Inter](https://github.com/rsms/inter), [Manrope](https://github.com/davelab6/manrope) | Aset visual | Verifikasi lisensi aset asli dan simpan atribusi |

Daftar ini berasal dari pembahasan referensi sebelum V3. Tidak ada commit, star count, versi, atau kelulusan audit yang diklaim di sini. `REFERENCES.md` wajib merekam bukti aktual, lisensi (termasuk dependency transitif), commit yang dipin dan keputusan reuse per modul. Jika lisensi tidak jelas, gunakan sebagai inspirasi konsep saja. Tidak ada penggabungan repository secara massal.

---

## 12. Keamanan sebagai kebutuhan produk

Model ancaman menganggap API dapat dipelajari, APK dapat dibongkar, klien dapat dimodifikasi dan penyerang dapat mengotomatisasi percobaan dengan AI. Tidak ada sistem keamanan yang bergantung pada secrecy endpoint atau obfuscation saja.

| ID | Kebutuhan | Kriteria penerimaan |
|---|---|---|
| SEC01 | Trust boundary | Semua operasi cloud memerlukan autentikasi/otorisasi server; identitas pemilik dari token yang diverifikasi |
| SEC02 | Isolasi database | Least privilege, RLS, constraint dan foreign key yang memisahkan pemilik; uji dengan role aktual, tanpa BYPASSRLS pada role operasional |
| SEC03 | API minim | Jalur bisnis melalui Edge Functions; akses langsung Data API ditutup/dibatasi; tidak menggunakan service/admin role untuk operasi pengguna rutin |
| SEC04 | Anti-abuse | Registrasi privat, rate limit IP/akun sesuai konteks, kuota operasi, timeout, payload limit, pagination dan backoff |
| SEC05 | Anti-injection | Validasi schema dan rentang, query parameterized, error sanitization; catatan pengguna bukan instruksi |
| SEC06 | Replay dan integritas | ID peristiwa/idempotency, versi kendaraan, atomic transaction, validasi urutan/sumber |
| SEC07 | Proteksi perangkat | APK release signed/non-debuggable, R8, TLS, kebijakan jaringan, Keystore; aturan backup melindungi token |
| SEC08 | GPS trust | Mock location dan integrity signal hanya indikator; server melakukan pemeriksaan kewajaran, bukan klaim pembuktian rute |
| SEC09 | Secrets dan supply chain | Tidak ada admin secret di APK/repo/log; lockfiles, dependency review, secret scanning dan release pipeline terbatas |
| SEC10 | AI coding agent | Tidak boleh mengakses secret produksi, menonaktifkan tes/otorisasi, menjalankan migrasi destruktif atau merilis tanpa review |
| SEC11 | Data recovery | Backup terenkripsi, recovery key yang dapat dipulihkan, uji restore dan penghapusan; tidak ada klaim semua data terenkripsi hanya karena Keystore dipakai |
| SEC12 | Ketahanan biaya | Kuota cloud dipantau, layanan tidak beralih otomatis ke berbayar, fitur inti bertahan offline |

OWASP MASVS/MASTG dan OWASP API Security Top 10 digunakan sebagai rujukan pengujian, bukan label sertifikasi. Detail kontrol, parameter rate limit, key management, kebijakan token dan cara menangani perangkat root dicatat di `SECURITY.md`.

Tidak ada LLM runtime di MVP. Jailbreak/prompt injection terhadap model internal tidak menjadi ancaman langsung saat ini. AI eksternal diperlakukan sebagai klien tak tepercaya, dan AI coding agent dibatasi oleh review, sandbox, secret management serta pengujian. R8 dan signing menaikkan hambatan modifikasi tetapi tidak mencegah semua analisis APK. Proteksi jaringan terhadap serangan volumetrik pada free tier terbatas; desain harus tetap aman saat layanan cloud tidak tersedia.

---

## 13. Biaya, distribusi dan operasi

**Target:** tidak ada biaya layanan bulanan wajib. Perangkat, listrik dan internet yang sudah dimiliki tidak dihitung sebagai layanan tambahan. Biaya perjalanan uji, pengadaan perangkat, domain atau distribusi publik tidak diklaim nol.

| Kebutuhan | Pilihan baseline | Batas |
|---|---|---|
| Pengembangan | Android Studio, Git, library open-source | Audit lisensi dan versi |
| Repository | GitHub privat dan CI dalam kuota gratis | Jalankan tes lokal jika kuota habis |
| Auth/API/database | Supabase Free | Verifikasi kuota, pause, SMTP dan pemulihan saat setup |
| GPS/notification | Android native + Play services yang tersedia | Tidak membutuhkan Google Maps untuk menghitung jarak |
| Peta | Tidak wajib MVP | Tidak mengasumsikan tile server gratis tanpa batas |
| Monitoring | Log minimal dan pemantauan kuota | Tidak memasang layanan telemetry berbayar |
| Backup | Ekspor terenkripsi dan salinan pilihan pengguna | Uji pemulihan tanpa bergantung free tier |
| Distribusi | APK privat yang ditandatangani | Verifikasi ketentuan distribusi Android sebelum rilis |

Gunakan subdomain penyedia dan TLS bawaan bila tersedia. Jangan menambahkan kartu pembayaran atau upgrade otomatis sebagai prasyarat MVP. Jika kapasitas gratis tidak mencukupi, pertahankan penggunaan lokal dan antrean, kurangi operasi cloud yang tidak perlu, ekspor data, lalu pertimbangkan migrasi. Jangan mengorbankan kontrol keamanan demi menghemat biaya. Detail kuota numerik dan ketentuan penyedia dapat berubah; diverifikasi lagi pada `OPERATIONS.md`.

---

## 14. Kebutuhan nonfungsional dan ukuran keberhasilan

Semua target berikut adalah target uji, bukan hasil benchmark. Laporkan kondisi, perangkat, build, ukuran sampel, percobaan gagal dan distribusi hasil. Jangan mencampur simulasi dengan pengukuran fisik.

| ID | Indikator | Target penerimaan / metode |
|---|---|---|
| N01 | Respons tombol | p95 ≤ 100 ms dari sentuhan Mulai ke status Mencari lokasi; 30 percobaan per perangkat dengan izin siap |
| N02 | Posisi awal | Median ≤ 5 s dan p95 ≤ 15 s di ruang terbuka; 30 percobaan per kondisi cold/warm; catat timeout |
| N03 | Sampel ke tampilan | p95 ≤ 250 ms dari callback sampel layak ke frame pertama yang memuat pembaruan; ≥ 300 sampel; umur sensor dilaporkan terpisah |
| N04 | Kelancaran UI | Target p95 frameOverrunMs ≤ 0 pada Android 12+; pantau p99 dan target jank < 1% sebagai sasaran tambahan pada skenario utama; 10 iterasi build rilis |
| N05 | API dan jaringan | Setelah warm-up: p95 server ≤ 300 ms, p95 klien ≤ 1,5 s; 200 unggahan, 10 klien pada data terpisah; cold start dilaporkan terpisah |
| N06 | Akurasi jarak | Median galat ≤ 5% per jenis kendaraan pada rute acuan ≥ 10 km, minimal 5 perjalanan per jenis/kondisi; laporkan galat maksimum, celah dan resolusi panel |
| N07 | Drift dan daya | Drift diam ≤ 30 m per 10 menit di ruang terbuka; tambahan konsumsi ≤ 5 poin persentase per jam dibanding kontrol, 3 pasang sesi 60 menit per perangkat |
| N08 | Integritas | Nol duplikasi, mutasi parsial atau akses silang dalam rangkaian uji wajib |
| N09 | Recovery | Data final yang telah commit lokal tetap ada setelah process death/reboot; checkpoint interval awal 5 s saat rekaman, uji kehilangan sejak checkpoint terakhir |
| N10 | Aksesibilitas | Text scaling 200%, TalkBack, contrast target, 48 dp, reduced motion, layar 360 dp; fungsi inti tetap dapat digunakan |
| N11 | Usability | Minimal 4 dari 5 pengguna dapat menyebut kendaraan dan status servis dalam 5 detik |
| N12 | Biaya dan degradasi | Operasi lokal tetap bekerja ketika free tier pause, jaringan putus atau kuota habis; tidak ada biaya tambahan wajib |
| N13 | Keamanan rilis | Nol temuan kritis/tinggi yang belum dimitigasi dan disetujui dalam cakupan audit; nol server secret di APK/repo; test A/B lulus |
| N14 | Portabilitas | Backup berhasil dipulihkan pada perangkat bersih; impor berulang tidak menggandakan peristiwa; backup salah password ditolak tanpa mutasi |

**Pengukuran tambahan:** target sampling awal 1 Hz ketika bergerak; nilai aktual tergantung perangkat. Bandingkan 1 dan 2 detik dengan rute dan kondisi sebanding sebelum mengaktifkan adaptif. Refresh rate UI mengikuti kemampuan perangkat; jangan memaksa kalkulasi GPS 60–120 kali/detik. Jaga layar tidak berkedip saat refresh dengan state stabil dan recompose selektif.

Galat jarak = 100% × |jarak aplikasi − jarak acuan| / jarak acuan. Gunakan rute terukur atau panel yang resolusinya dicatat; GPS yang diuji tidak boleh menjadi satu-satunya acuan terhadap dirinya sendiri.

---

## 15. Acceptance test register

Daftar ini mempertahankan U01–U37 dari V2 dengan penyesuaian V3, dan menambah pengujian baru. Semua status awal **NOT RUN**. Jangan mencentang hasil sebelum bukti aktual diperoleh. Format bukti: ID, commit/build, lingkungan/perangkat, input, hasil aktual, ekspektasi, status, tanggal, penguji dan tautan artefak yang sudah disanitasi.

| ID | Uji wajib | Ekspektasi |
|---|---|---|
| U01 | Akun B mengakses seluruh route kendaraan A | 404 atau penolakan yang tidak mengungkap kepemilikan; tanpa mutasi |
| U02 | Token kedaluwarsa/invalid | Refresh sesuai kebijakan; 401 bila invalid; outbox akun asal tetap ada |
| U03 | Koneksi pool A, B dan tanpa konteks, termasuk rollback | Isolasi per transaksi; tidak ada kebocoran konteks |
| U04 | Daftar motor 998 km, servis 900 km, interval 100 km | Target 1.000 km, sisa 2 km |
| U05 | Kendaraan tanpa jadwal | Perjalanan menambah estimasi; status jadwal kosong |
| U06 | Jadwal pertama dibuat ketika sudah lewat target | Satu pengingat; retry tidak menggandakan |
| U07 | Meter negatif, interval nol, servis di atas panel awal | Ditolak tanpa penulisan sebagian |
| U08 | Ganti kendaraan/sumber atau mulai sesi kedua saat merekam | Ditolak; identitas sesi tidak berubah |
| U09 | Izin ditolak/perkiraan/GPS mati | Riwayat tersedia, jarak tidak bertambah, petunjuk pemulihan |
| U10 | Posisi historis lalu posisi segar | Tunggu fix layak; posisi lama tidak masuk jarak |
| U11 | Rekam 15 menit layar terkunci | Selagi OS mengizinkan, sesi berjalan; sensor berhenti setelah akhir |
| U12 | Sampel duplikat, mundur, lonjakan, akurasi buruk | Tidak menambah jarak palsu; patokan tidak tercemar |
| U13 | Jeda 16 s dalam sesi 120 s | Celah 13,33%; tinjau sesuai ambang awal V2 10%; tidak mengarang segmen |
| U14 | Kecepatan puncak tidak tersedia | Rata-rata dihitung; puncak null/“—” |
| U15 | Process death/reboot | Checkpoint terputus tersedia; tidak membuat segmen lintas reboot |
| U16 | Selesai 2 km/180 s offline dari 998 km, buka kembali | Resmi 998 km, lokal 1.000 km, satu outbox, pengingat sementara |
| U17 | Respons hilang setelah commit, retry 5 kali | Resmi 1.000 km, satu perjalanan, satu pengingat, tidak ada alert duplikat |
| U18 | Kunci sama, isi/jalur berbeda | 409; tidak ada mutasi |
| U19 | ID peristiwa sama dengan kunci baru | Isi identik dedup; isi berbeda konflik |
| U20 | Permintaan serentak dan sesi tumpang tindih | Maksimum satu efek untuk duplikat; salah satu sesi irisan ditolak |
| U21 | Kegagalan setelah insert sebelum pengingat | Rollback semua mutasi; retry sah dapat berhasil |
| U22 | Sumber dicabut, siklus basi, nilai mustahil | 409/422 sesuai kontrak; odometer tidak berubah |
| U23 | 429, 503, 422 dan restart | Backoff/Retry-After; penolakan permanen tidak diulang terus |
| U24 | Tambah 1.999 m lalu 1 m dari sisa 2.000 m | 1 m lagi lalu jatuh tempo |
| U25 | Lewat 3 km lalu baca pengingat | Pengingat tetap aktif |
| U26 | Notifikasi ditolak | Status pengingat dalam aplikasi tetap ada |
| U27 | Servis 1.000 km dikirim dua kali | Satu servis, siklus baru target 1.100 km |
| U28 | Servis dini 998 km atau terlambat 1.003 km | Target 1.098 atau 1.103 km sesuai fixture |
| U29 | Panel 1.002 km vs estimasi 1.003 km, lalu panel 997 km | Selisih −1 km perlu alasan; 997 km di bawah anchor 998 km ditolak |
| U30 | Draf servis dengan antrean, kiriman siklus lama dari perangkat lain | Finalisasi ditahan; kiriman basi konflik tanpa tambahan meter |
| U31 | Versi basi atau servis penutup tanpa siklus | Tolak, refresh, draf tidak hilang |
| U32 | Beralih motor ke mobil | Data dan status mobil tidak berubah |
| U33 | Periksa APK, API, log dan cache antar akun | Tidak ada admin secret, koordinat mentah cloud/log, atau cache silang |
| U34 | Layar 360 dp, text scale 200%, TalkBack, light/dark | Fungsi terbaca dan dapat diakses |
| U35 | Rotasi/back/reconnect ketika merekam | Tidak ada sesi, upload atau pengingat duplikat |
| U36 | Manual pabrikan motor dan mobil | Sumber model/tanggal/interval tercatat, atau label simulasi/masukan pemilik |
| U37 | Uji 5 pengguna pada Beranda | ≥ 4 memahami kendaraan dan status servis dalam 5 detik |
| U38 | Gabungan waktu dan jarak, keduanya tercapai | Satu pengingat per siklus; baca tidak menutup |
| U39 | 31 Januari + 1 bulan; pindah zona waktu | Tanggal 28 Februari pada nonkabisat; tanggal target stabil |
| U40 | Snapshot server mencakup trip yang responsnya hilang | Proyeksi perangkat tidak menjumlahkan trip dua kali |
| U41 | Pengingat sementara kemudian trip ditolak | Data resmi tetap; proyeksi dan pengingat sementara dikoreksi |
| U42 | Cloud pause atau kuota habis selama perjalanan | Rekam/simpan lokal, proyeksi tersedia, retry tidak agresif |
| U43 | Logout A dengan outbox, login B | Peringatan; data A terkunci; tidak ada unggah dengan identitas B |
| U44 | Backup terenkripsi, restore perangkat baru, impor dua kali | Data lengkap yang sah; tidak ada token/duplikasi; password salah gagal aman |
| U45 | Koreksi panel tanpa servis | Anchor berubah; target servis dan histori tetap; trip lama tidak ditambahkan lagi |
| U46 | Pindah sumber dengan trip dari perangkat lama | Hanya sumber baru berwenang; trip basi perlu tinjauan |
| U47 | APK release, validasi JWT, payload oversized, request spam | Non-debuggable dan signed; token invalid ditolak; pembatasan sumber daya bekerja |
| U48 | Periksa dependency, secret dan lisensi | Bukti scan/review; tidak ada temuan kritis/tinggi terbuka yang tidak dimitigasi |
| U49 | Reduced motion, refresh berulang, live speed | Tidak ada bounce berlebihan/flicker; penghalusan tidak mengubah statistik resmi |
| U50 | Hapus akun/data ketika offline dan kemudian online | Status penghapusan jujur; proses cloud terkonfirmasi; tidak ada unggah ulang dari outbox lama |
| U51 | Login pertama offline, sesi lama offline, revoke online | Login pertama membutuhkan jaringan; data lokal sesuai kebijakan; operasi cloud ditolak jika revoke |
| U52 | Draf servis offline dan preview target | Draf tersimpan; siklus resmi tetap; commit setelah antrean selesai dan validasi ulang |
| U53 | Simulasi GPS palsu/tidak masuk akal pada fixture pengujian | Ringkasan mustahil ditolak; sinyal mock tidak diperlakukan sebagai bukti absolut |
| U54 | Pengujian degradasi SMTP/pemulihan MFA | Jalur pemulihan teruji atau batas jelas; tidak mengandalkan pengiriman email yang belum diverifikasi |

Keterlacakan minimum: F01/F13 → U01–U03/U43/U50/U51/U54; F02/F03 → U04–U09/U46; F04/F05 → U10–U16/U35/U42/U53; F06 → U17–U23/U40–U42; F07 → U24–U26/U38/U39/U41; F08/F11 → U27–U31/U45/U52; F09/F10 → U32–U36; F12 → U44; F14 → U34/U37/U49; SEC → U01–U03/U33/U47/U48/U50–U54. F15 P1 memerlukan tes format bahasa dan agregasi mingguan sebelum dirilis. N01–N14 menggunakan protokol benchmark terpisah.

---

## 16. Delivery gates dan definisi selesai

Roadmap rinci akan dibuat setelah arsitektur dan kebutuhan teknis terkunci. V2 mengasumsikan empat anggota dan 20 hari kerja efektif. Perluasan V3 (backup/restore, jadwal waktu, keamanan dan desain) menambah lingkup; empat minggu tidak dijamin cukup, terlebih untuk satu developer. Jangan memotong pengujian integritas untuk mempertahankan tanggal demo.

| Gate | Bukti sebelum melanjutkan |
|---|---|
| GATE-0 — Foundation | ADR dan audit starter; build baseline reproduktif; lisensi dan kompatibilitas terverifikasi; threat model awal |
| GATE-1 — Local core | Garasi, jadwal, odometer, pengingat, fixture 998 → 1.000 → 1.100 km; seluruhnya offline |
| GATE-2 — Tracking | Foreground service, checkpoint, recovery, GPS quality; uji fisik motor dan mobil awal |
| GATE-3 — Cloud | Auth, least privilege/RLS, transaksi, retry, konflik, account isolation, rate limits |
| GATE-4 — UX & data | Desain final dengan referensi, light/dark, aksesibilitas, ekspor dan restore |
| GATE-5 — Release | Bukti U01–U54 dan N01–N14, signed APK, audit, prosedur pemulihan dan batas biaya |

### 16.1 Definition of Done

Fitur P0 selesai hanya jika kriteria penerimaan lulus, build/lint/tes relevan lulus, data tidak hilang atau terduplikasi pada skenario yang diwajibkan, status kegagalan dapat dipahami, keamanan tidak dilemahkan, perubahan schema memiliki migration test, dan bukti tersedia. Perubahan kode hasil AI mendapat perlakuan yang sama dengan kode manusia. Tidak boleh menghapus assertion, memalsukan benchmark, memasang secret di repo, atau mengubah PRD secara diam-diam demi status hijau.

### 16.2 Demo akademik yang dapat diulang

Skenario empat menit dari V2 tetap menjadi basis: motor 998 km dan mobil pembanding, perjalanan sintetis 2 km/180 s ketika luring, estimasi lokal dan pengingat sementara, reconnect + retry, satu pengingat resmi, perjalanan 3 km, servis di 1.003 km dengan target 1.103 km, lalu kembali ke mobil yang tidak berubah. Tambahkan kondisi waktu jatuh tempo dalam fixture terpisah dan cuplikan pengujian fisik. Beri label simulasi dengan jelas; jangan mengoperasikan ponsel saat berkendara.

---

## 17. Risiko, mitigasi dan keputusan terbuka

| Risiko / ketidakpastian | Mitigasi dan bukti yang dibutuhkan | Owner usulan |
|---|---|---|
| Vectura tidak cocok atau memiliki dependency bermasalah | Audit commit, build, lisensi, permission, tracking, migrasi; fallback starter resmi | Android lead |
| GPS ponsel tidak akurat di kemacetan/terowongan | Validasi segmen, kualitas, panel aktual, uji fisik ≥ 100 km per kondisi untuk N06 | Tracking/QA |
| Android/OEM menghentikan service | Checkpoint, pesan recovery dan uji layar terkunci/low battery | Tracking/QA |
| Cloud free tier berhenti/pause/kuota habis | Offline-first, ekspor/restore, quota guard; verifikasi kebijakan sebelum setup | Backend/ops |
| Serangan akun/API atau bot | Private registration, least privilege, rate limit, audit dua akun dan security test | Backend/security |
| Kunci atau ponsel hilang | Recovery akun dan backup portabel terenkripsi diuji | Security/ops |
| Restore atau perangkat lain menambah km ganda | Stable IDs, anchor, versioning, conflict resolution | Backend/QA |
| Interval servis tidak sesuai kendaraan | Verifikasi manual pabrikan minimal satu motor dan mobil; label masukan pemilik/simulasi | Produk/QA |
| AI menghasilkan UI generik atau tidak aksesibel | Referensi per layar, design token, design review, reduced motion dan benchmark | UI lead |
| Jadwal pengembangan tidak realistis | Gate berbasis bukti, P2 ditunda, laporkan prototipe jika P0 belum lulus | Seluruh tim |

### 17.1 Register keputusan

| ID | Keputusan | Status / syarat penutupan |
|---|---|---|
| D01 | Android native, offline-first, Rp0 | Arah disepakati dalam pembahasan |
| D02 | Supabase Edge/TypeScript dan bukan Rust/Node server mandiri | Baseline V3; jika Node.js diwajibkan, buat ADR perubahan |
| D03 | Vectura Garage sebagai kandidat, bukan fondasi final | TBD audit langsung dan reproducible build sebelum adopsi |
| D04 | Satu sumber aktif, manual start/stop, ringkasan cloud tanpa rute | Baseline V3 |
| D05 | Jadwal umum jarak/waktu, pencatatan servis offline sebagai draf | Baseline V3; uji konflik dan kalender |
| D06 | APK privat, registrasi tertutup, minSdk 26 kandidat | Validasi distribusi, perangkat dan build matrix |
| D07 | Quiet Performance, TweakCN, Phosphor, Inter/Manrope | Arah disepakati; layout/token final di DESIGN.md setelah review referensi |
| D08 | Batas filter dan threshold kualitas V2 | Hipotesis, validasi lapangan; jangan nyatakan final sebelum TRACKING_ENGINE.md |
| D09 | Auth recovery, retensi log/backup, sumber rate-limit | TBD di SECURITY.md dan OPERATIONS.md |
| D10 | Kapasitas tim, rencana 20 hari dan rilis | TBD di ROADMAP.md; V3 tidak menjanjikan 4 minggu |
| D11 | Manual servis dan fixture perangkat | TBD verifikasi model kendaraan dan alat acuan |
| D12 | Dokumen pendamping V2 (OpenAPI, SQL, BPMN, simulasi, CSV) | Disebutkan dalam V2, belum diaudit ulang dari artefak asli; revisi agar konsisten dengan V3 |

### 17.2 Bukti yang tersedia dan yang belum tersedia

V2 melaporkan pemeriksaan struktur OpenAPI 3.1.1 (8 jalur/11 operasi), 30 pemeriksaan PGlite, simulasi HTML, model BPMN dan lembar CSV. PRD V3 tidak menganggap laporan tersebut sebagai bukti implementasi server/Android. Paket pendamping tersebut belum diperiksa langsung pada penyusunan dokumen ini. Seluruh acceptance test dan benchmark aplikasi masih NOT RUN sampai ada bukti baru.

---

## 18. Rujukan dan batas dokumen

Sumber utama: `LAJU-PRD-dan-Roadmap.md` V2, terutama bagian keputusan produk (55–100), kebutuhan F01–F10 (102–119), aturan jarak (141–167), tracking (246–317), sinkronisasi/akses (319–398), UI/kinerja (400–472), roadmap dan uji (474–739). Arah V3 berasal dari pembahasan berikutnya mengenai stack Android, biaya, referensi open-source, keamanan AI/reverse engineering, desain premium dan gap analysis. Penambahan waktu servis, proyeksi offline, portabilitas, kebijakan draf dan gate rilis merupakan keputusan spesifikasi V3; bukan kutipan verbatim V2.

Referensi teknis yang akan dipakai dokumen berikutnya:

- [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations) dan [offline-first](https://developer.android.com/topic/architecture/data-layer/offline-first).
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types), [Location API](https://developer.android.com/reference/android/location/Location), [Compose performance](https://developer.android.com/develop/ui/compose/performance).
- [Supabase Auth](https://supabase.com/docs/guides/auth), [RLS](https://supabase.com/docs/guides/database/postgres/row-level-security), [Edge Functions](https://supabase.com/docs/guides/functions), [pricing](https://supabase.com/pricing).
- [OWASP MASVS](https://mas.owasp.org/MASVS/), [OWASP MASTG](https://mas.owasp.org/MASTG/), [OWASP API Security](https://owasp.org/API-Security/).
- [WCAG 2.2](https://www.w3.org/TR/WCAG22/) untuk kriteria kontras dan panduan aksesibilitas yang relevan, bersama panduan Android.

Tautan adalah titik rujuk pengembangan; versi, lisensi, pricing, kompatibilitas dan kebijakan aktual harus dicek ulang pada saat dokumen teknis masing-masing disusun. Dokumen ini tidak mengklaim telah memverifikasi ulang setiap tautan, melakukan pentest, build repository kandidat, atau menjalankan aplikasi pada perangkat fisik.

**Berikutnya:** `ARCHITECTURE.md` harus menerjemahkan PRD ini menjadi desain sistem yang dapat dibangun, termasuk keputusan reuse/fallback, kontrak API, ERD, transaksi, state sync dan penguncian versi; tanpa mengubah aturan bisnis secara diam-diam.
