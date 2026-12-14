# LAJU — Design System & Native UX Specification

**Versi:** 3.0 · 14 Desember 2026  
**Design language:** Quiet Performance  
**Platform:** Android native · Kotlin · Jetpack Compose  
**Status:** Baseline implementasi; belum merupakan mockup yang disetujui atau hasil uji perangkat  
**Dokumen:** 03/10 — LAJU Master Development Blueprint

---

## 0. Kontrak dokumen

Dokumen ini menerjemahkan `PRD.md` V3 (khususnya F01–F15, UI01–UI10, N01–N14) dan `ARCHITECTURE.md` V3 (ADR A03, A07–A12, A15–A17) menjadi spesifikasi antarmuka yang dapat diimplementasikan dan diuji. PRD menguasai aturan produk; arsitektur menguasai state, data, sinkronisasi dan batas modul. DESIGN menguasai hierarki, token, komponen, interaksi, bahasa dan rendering. Jika ada pertentangan, jangan mengubah aturan bisnis melalui UI; buat catatan perubahan dan tinjau dokumen terkait.

`TRACKING_ENGINE.md` akan menetapkan algoritma dan threshold GPS; `SECURITY.md` akan menetapkan kontrol dan format backup; `TESTING.md` akan merinci protokol uji. Tidak ada klaim bahwa library, palet, layout atau target performa sudah lulus pengujian Android. Contoh angka pada dokumen ini adalah fixture, bukan rekomendasi servis kendaraan.

- **MUST**: wajib untuk rilis MVP privat kecuali disepakati melalui revisi PRD.
- **SHOULD**: baseline yang dianjurkan; penyimpangan perlu alasan dan bukti.
- **MAY**: opsional, tidak boleh menghambat P0 atau menambah biaya wajib.

## 1. Product design direction

### 1.1 Quiet Performance

LAJU adalah companion kendaraan, bukan dashboard telemetri balap. Pengguna membuka aplikasi untuk satu jawaban: kendaraan mana yang sedang digunakan, dan kapan perlu servis? Aktivitas perjalanan memberi karakter sporty, tetapi keselamatan, keterbacaan dan ketepatan tetap dominan. Desain mengambil restraint Apple, hierarki data Strava, kehangatan Gentler Streak, ketelitian Linear dan cara Bevel menyederhanakan metrik. Tidak meniru merek atau menjadikan Android terlihat seperti iOS palsu.

| Prinsip | Implikasi desain | Yang harus dihindari |
|---|---|---|
| One answer first | Satu angka/status servis menjadi fokus utama | Dashboard penuh widget setara penting |
| Calm precision | Angka tabular, unit jelas, grid terukur | Angka dekoratif yang melompat-lompat |
| Playful restraint | Aksen hangat, microcopy manusiawi, feedback sesaat | Mascot berlebihan, gamification, neon |
| Honest by default | Data lokal, resmi, parsial dan basi dibedakan | Menampilkan data belum sah sebagai fakta |
| Native comfort | Back, TalkBack, keyboard, insets dan system bars bekerja natural | WebView, custom gesture yang melawan OS |
| Inclusive elegance | Semua usia, skala teks, kontras, target sentuh | Teks abu-abu tipis demi estetika |
| Offline dignity | Pengguna tetap bisa memakai data lokal | Spinner permanen atau memaksa koneksi |

Karakter: matang, sporty, bersahabat, tidak terlalu teknis. Playful diterapkan saat pengguna diam, melalui warna aksen, ilustrasi kosong sederhana dan ringkasan personal yang berbasis data nyata. Tidak menambah reward, leaderboard atau notifikasi yang mengajak berkendara lebih jauh. Tidak menyebut kendaraan “aman” hanya karena jadwal servis belum tercapai.

Tagline opsional pada onboarding: **Every kilometer matters.** Bahasa antarmuka default Indonesia. Jangan mencampur bahasa Inggris dalam aksi inti hanya agar terasa premium.

### 1.2 Anti-template rules

MUST tidak menghasilkan pola generik: hero gradient ungu/biru, kaca buram, glow, terlalu banyak pill, 4–6 kartu identik, shadow berat, kartu dalam kartu, ikon acak buatan AI, heading sangat besar yang menyingkirkan aksi. Tidak ada ilustrasi dekoratif hasil generasi otomatis sebagai pengganti ikon sistem. Tidak menggunakan emoji sebagai navigasi. Satu area fokus, dua tingkat informasi sekunder, dan pemisah halus biasanya cukup. Status penting tidak disembunyikan dalam menu atau chip tanpa label.

## 2. Reference system dan workflow desain

Referensi ini adalah sumber pembelajaran, bukan instruksi untuk menyalin layar, merek, font proprietary atau aset komersial. Akses gratis situs galeri dapat terbatas. Tidak perlu berlangganan. Jika tidak tersedia, gunakan halaman publik resmi atau screenshot perangkat sendiri yang diizinkan. Jangan mengklaim referensi terbaru sudah diperiksa hanya karena URL tercantum.

| Ref | Sumber | Ambil prinsip | Jangan salin |
|---|---|---|---|
| R01 | [Apple HIG](https://developer.apple.com/design/human-interface-guidelines/) / [Apple Fitness](https://www.apple.com/apple-fitness-plus/) | Tipografi, hierarki, statistik, restraint, motion | SF Symbols, SF Pro, tab bar iOS secara literal |
| R02 | [Strava](https://www.strava.com/) | Record, summary, history, pemisahan metrik | Social feed, brand orange persis, leaderboard |
| R03 | [Gentler Streak](https://gentlerstreak.com/) | Nada hangat, data yang tidak mengintimidasi, playful | Maskot dan ilustrasi milik produk |
| R04 | [Linear](https://linear.app/) | Spacing, batas visual, dark theme konsisten | Layout desktop pada layar kecil |
| R05 | [Bevel](https://www.bevel.health/) | Visualisasi ringkasan dan hierarchy angka | Skor kesehatan atau prediksi yang tidak relevan |
| R06 | [TweakCN](https://tweakcn.com/) / [source](https://github.com/jnsahaj/tweakcn) | Modern Minimal, Tangerine, Elegant Luxury sebagai arah warna | CSS/Tailwind/shadcn runtime dalam Android |
| R07 | [Mobbin](https://mobbin.com/), [Refero](https://refero.design/), [Page Flows](https://pageflows.com/) | Pola layar dan flow lintas aplikasi | Membayar demi akses, menyalin asset, scrape terlarang |
| R08 | [Now in Android](https://github.com/android/nowinandroid), [Compose Samples](https://github.com/android/compose-samples) | Implementasi Compose, state, testing | UI bawaan sebagai identitas LAJU |
| R09 | [Vectura Garage](https://github.com/fearmikey/Vectura-Garage), [OpenTracks](https://github.com/OpenTracksApp/OpenTracks), [Wanderer](https://github.com/open-wanderer/wanderer) | Flow garasi, rekam, riwayat dan kualitas data | Menggabungkan UI atau codebase tanpa audit lisensi |

### 2.1 Reference-first protocol

Untuk setiap layar UI01–UI10, simpan minimal dua referensi aktual sebelum membuat layout final (satu referensi utama, satu pembanding). Catat URL, nama produk, tanggal pengambilan, platform, state yang terlihat, bagian yang dipelajari, keputusan adaptasi dan batas hak penggunaan. Screenshot referensi untuk review internal saja jika izin memungkinkan; jangan bundel dalam APK atau redistribusikan aset pihak ketiga. Jika sumber tidak dapat diakses, tandai `UNAVAILABLE`, pilih referensi publik lain, jangan mengarang screenshot.

Format `docs/design/references/UI03.md`:

```markdown
# UI03 Beranda
- Source: [URL]
- Captured: YYYY-MM-DD / Android atau iOS
- Observed: hierarki, spacing, state, action
- Adopt: angka status sebagai titik fokus
- Reject: leaderboard dan widget yang tidak relevan
- Local artifact: path opsional, hanya jika diizinkan
- Decision: layout/token yang dipilih dan alasannya
- Review: pending / approved, reviewer, tanggal
```

Urutan: referensi → sketsa low-fi → token → mockup tiga layar utama (Beranda, Rekaman, Pengingat) light/dark → review → prototipe Compose dengan fixture → pengujian 360 dp/200% font → implementasi state nyata. Tidak mengimplementasikan seluruh layar berdasarkan screenshot normal-state saja. Jangan membuat ulang layout yang sudah disetujui tanpa alasan UX atau aksesibilitas.

## 3. Color system — LAJU Signature

Baseline Burnt Tangerine + neutral hangat. Light menggunakan soft ivory (bukan putih menyilaukan); dark menggunakan soft charcoal (bukan hitam absolut). Aksen hanya untuk aksi utama, active navigation dan data fokus. Jangan menggunakan warna aksen sebagai latar seluruh halaman. Palet dari diskusi sebelumnya dipertahankan; semantic tokens tambahan di bawah adalah usulan baru yang harus lolos review visual.

### 3.1 Semantic tokens (sRGB hex)

| Token | Light | Dark | Peran |
|---|---|---|---|
| `background` | #F5F3EE | #191B1D | Latar layar |
| `surface` | #FCFBF8 | #232628 | Panel terpilih, sheet |
| `surfaceMuted` | #EAE8E2 | #2C3032 | Track, field, panel sekunder |
| `onSurface` | #212522 | #EDEEE9 | Teks utama |
| `onSurfaceMuted` | #626760 | #A8AEA8 | Teks pendukung |
| `primary` | #B84320 | #FF9B76 | Aksi, fokus, navigasi aktif |
| `onPrimary` | #FFFFFF | #1B1D1F | Isi tombol utama |
| `outlineSubtle` | #DDDFD8 | #383D3F | Pemisah dekoratif, bukan satu-satunya batas kontrol |
| `outlineStrong` | #7D827A | #858D89 | Batas kontrol penting |
| `positive` | #356B4F | #94CBAA | Status berhasil |
| `warning` | #80531B | #E8BA78 | Perhatian, jatuh tempo |
| `negative` | #A52F35 | #FF999E | Error, konflik, tindakan destruktif |
| `info` | #315E85 | #A2C9EA | Informasi, sinkronisasi |
| `scrim` | #000000 @ 32% | #000000 @ 48% | Modal, tidak ada blur wajib |

Status servis menggunakan `warning` untuk “Saatnya servis” dan “Lewat target”; `negative` disediakan untuk error/konflik atau kondisi yang memerlukan tindakan destruktif. Status belum jatuh tempo tidak menyatakan keselamatan mekanik. Semua status memiliki ikon/teks, bukan warna saja. Komponen dinonaktifkan tetap terbaca; sertakan alasan bila tidak dapat ditindaklanjuti. Hindari menurunkan opacity teks sampai sulit dibaca.

### 3.2 Contrast and theme rules

Target WCAG-style: teks biasa ≥4.5:1, teks besar ≥3:1 (uji kategori ukuran aktual), batas/fokus penting ≥3:1 terhadap permukaan di sekeliling. Rasio dihitung pada warna akhir setelah compositing opacity, termasuk dialog, disabled state dan tint; angka hex mentah tidak cukup. `outlineSubtle` sengaja low contrast untuk garis dekoratif saja. Tombol primer dark menggunakan teks gelap, bukan putih. Jangan pakai `primary` sebagai teks di atas latar berwarna tanpa verifikasi.

Formula: linearize setiap channel sRGB dengan ambang 0.04045; `L = 0.2126R + 0.7152G + 0.0722B`; rasio `(L_terang + 0.05) / (L_gelap + 0.05)`. Hasil audit pasangan baseline tercantum di lampiran A. Audit tersebut tidak mencakup semua komponen rendered.

Tema `SYSTEM` (default), `LIGHT`, `DARK` disimpan di DataStore sesuai kebijakan preferensi akun/perangkat. Dynamic Color Android nonaktif. System bar icons menyesuaikan luminance permukaan aktual. Jangan membalik seluruh hex light untuk dark, jangan mengganti UI tree ketika tema berubah, jangan menambah animasi fade panjang saat toggle. Splash dan first frame harus memiliki background yang sesuai konfigurasi OS; override tema tersimpan diterapkan seawal yang praktis, ukur kemungkinan flash saat cold start dan jangan menjanjikan hilang tanpa pengujian.

### 3.3 TweakCN import contract

1. Pilih tema sebagai inspirasi, dokumentasikan nama/link dan tanggal.
2. Catat semantic CSS/OKLCH tokens yang relevan. Konversi ke sRGB memakai konverter yang dapat direproduksi, dengan gamut mapping eksplisit bila perlu.
3. Peta ke token LAJU, bukan nama raw `orange500` pada feature.
4. Uji kedua mode, kontras, state, aksesibilitas dan warna di perangkat.
5. Simpan snapshot token JSON nonrahasia dan resource Compose. Jangan gunakan runtime web untuk menghitung warna; tidak ada API call untuk mengunduh palet.
6. Perubahan identitas warna membutuhkan review, bukan AI memilih palet baru per layar.

## 4. Typography, iconography, assets

### 4.1 Typography

**Manrope** untuk judul (geometris, karakter kuat); **Inter** untuk body dan angka (keterbacaan dan tabular). Gunakan font resmi [Manrope](https://github.com/davelab6/manrope) dan [Inter](https://github.com/rsms/inter), cek file LICENSE pada versi yang dibundel dan sertakan atribusi SIL OFL yang relevan. Jangan bundel font dari screenshot Apple atau mengunduh font saat runtime. Pilih subset weight yang diperlukan (regular, medium, semibold, bold); evaluasi variable font dan kompatibilitas minSdk, fallback ke static TTF bila perlu. Font fallback sistem untuk glyph tak tersedia, tanpa mengorbankan Unicode/angka lokal.

| Token | Font / weight | Size / line height (sp) | Penggunaan |
|---|---|---|---|
| `metricHero` | Inter 600 | 48 / 56 | Kecepatan utama saat rekam |
| `metricPrimary` | Inter 600 | 40 / 48 | Sisa km / jarak utama |
| `metricSecondary` | Inter 600 | 24 / 32 | Durasi, statistik |
| `display` | Manrope 700 | 32 / 40 | Heading halaman utama |
| `title` | Manrope 700 | 26 / 34 | Judul layar |
| `section` | Manrope 600 | 20 / 28 | Heading bagian |
| `body` | Inter 400 | 16 / 24 | Teks utama |
| `bodyStrong` | Inter 600 | 16 / 24 | Item penting |
| `action` | Inter 500 | 16 / 22 | Tombol |
| `label` | Inter 500 | 14 / 20 | Label field/status |
| `caption` | Inter 400 | 13 / 18 | Metadata nonkritis |

Aktifkan OpenType `tnum` untuk angka yang sering berubah setelah verifikasi font. Angka dan unit terpisah secara visual, tetapi satu semantik (mis. “40 kilometer per jam”). Jangan gunakan angka fixed-width yang memotong nilai tinggi. Tidak mengecilkan teks otomatis untuk menutupi overflow pada font scale 200%. Gunakan wrap, pindahkan unit ke baris berikutnya atau ubah kolom menjadi stack. Hindari kapital semua untuk paragraf. Angka tampil dengan locale Indonesia, mis. `1.248 km`, `12,4 km`; sumber data tetap integer meter/second. Pada sisa 1–999 m tampilkan meter, jangan bulatkan ke 0 km. Jika tepat nol, “Saatnya servis”; jika negatif, “Lewat 3 km”. Nilai puncak tidak tersedia ditampilkan “—” dengan keterangan. Jangan mengubah angka yang ditampilkan agar cocok dengan grafik.

### 4.2 Iconography

Gunakan [Phosphor Icons](https://phosphoricons.com/) / [Phosphor Core](https://github.com/phosphor-icons/core), lisensi MIT pada aset yang dipilih. Regular untuk inactive, Fill untuk active; Duotone opsional untuk empty state. Simpan aset terpilih sebagai VectorDrawable; konversi SVG dengan Android Studio/import tool dan uji path, fill rule serta mirroring. Jika aset tidak bisa dirender setara, gunakan alternatif Phosphor yang sah atau drawable statis terverifikasi; tidak memasang seluruh library besar hanya untuk beberapa ikon.

| Makna | Nama aset kandidat Phosphor (cek nama resmi saat impor) |
|---|---|
| Beranda / garasi / riwayat / pengaturan | House / Car / ClockCounterClockwise / GearSix |
| Motor / mobil | Motorcycle / Car |
| Mulai / Akhiri | Play / Stop |
| GPS / rute / sinyal | MapPin / Path / Satellite |
| Statistik / kecepatan | ChartLine / Gauge |
| Servis / pengingat | Wrench / Bell |
| Sinkron / offline / konflik | ArrowsClockwise / WifiSlash / WarningCircle |
| Kembali / dropdown / bantuan | CaretLeft / CaretDown / Question |
| Ekspor / backup / keamanan | Export / Archive / LockKey |

Default 24 dp; metadata 16–20 dp; hero/empty 32–48 dp. Touch area minimum 48 × 48 dp. Ikon bersama label tidak perlu dibacakan dua kali; ikon tanpa label wajib contentDescription yang bermakna. Hindari ikon ambigu tanpa teks untuk aksi berisiko. Jangan mengambil SF Symbols untuk APK. Logo LAJU dibuat terpisah, wordmark sederhana dengan lisensi aset yang jelas; logo final masih TBD.

## 5. Layout, surfaces dan responsive behavior

| Token | Baseline |
|---|---|
| Spacing | 4, 8, 12, 16, 20, 24, 32, 40, 48 dp |
| Screen gutter | 20 dp compact; 24 dp jika ruang cukup; 16 dp minimum pada layar sempit |
| Section gap | 24–32 dp |
| Row padding | 12–16 dp; tinggi fleksibel ≥48 dp |
| Radius | 8 dp field kecil, 12 dp button, 16 dp panel, 24 dp sheet top |
| Divider | 1 dp bila diperlukan, warna outlineSubtle |
| Primary button | min height 52 dp, boleh tumbuh mengikuti teks |
| Input | min height 56 dp, label persisten, error wrap |
| Bottom navigation | komponen native, sekitar 64–80 dp + system insets, fleksibel untuk font besar |
| Elevation | tanpa shadow default; sheet/modal seperlunya; gunakan tonal surfaces |

Compact phone: satu kolom, horizontal metric pairs hanya bila muat. Medium/expanded: batasi lebar konten baca (usulan 600 dp), gunakan dua panel jika membantu dan tetap satu hierarchy. Tidak mengunci orientasi demi mempertahankan mockup. Gunakan WindowInsets, safe drawing, IME padding; jangan hardcode tinggi status bar/nav bar. Uji gesture navigation dan 3-button navigation. Keyboard tidak menutup CTA atau error. Scroll ketika teks besar, jangan memaksa semua konten di atas fold. Hindari fixed screen height, nested vertical scrolling tanpa kebutuhan, dan daftar yang mengubah posisi scroll saat refresh.

### 5.1 Navigation model

Empat tujuan utama sesuai PRD: Beranda, Garasi, Riwayat, Pengaturan. Rekam adalah primary action Beranda, bukan tab kelima atau sesi kedua. Pengingat dibuka melalui Beranda atau deep link notifikasi. Navigation 3 typed routes; satu navigator, destination ID stabil. Back mengikuti Android dan tidak menghentikan foreground service. Saat kembali dari sesi aktif, mini-status “Perjalanan sedang direkam” dapat membuka sesi yang sama (tanpa tombol mulai baru); jangan menampilkan live metrics pada semua tab. Logout/transfer sumber saat rekaman aktif mengikuti guard domain. Deep link pengingat validasi akun/vehicle/cycle sebelum tampil; akun salah kembali ke auth gate, bukan menampilkan cache pengguna lain.

```mermaid
flowchart TD
 Auth[Masuk / recovery] --> Home[Beranda]
 Home <--> Garage[Garasi]
 Home <--> Hist[Riwayat]
 Home <--> Settings[Pengaturan]
 Home --> Prep[Persiapan]
 Prep --> Record[Rekaman]
 Record --> Summary[Ringkasan / Tinjau]
 Summary --> Home
 Home --> Reminder[Pengingat]
 Reminder --> Service[Servis / koreksi]
 Garage --> Service
 Service --> Home
 Hist --> Detail[Detail perjalanan / servis / koreksi]
 Settings --> Backup[Backup / restore / privasi]
```

## 6. Component system

Buat `LajuTheme`, `LajuScaffold`, dan komponen domain yang memakai token semantik. Material 3 sebagai primitive matang, Foundation untuk layout. Compose Unstyled hanya bila ada gap nyata (mis. sheet custom yang tidak dapat dicapai dengan primitive yang tersedia), setelah compatibility dan accessibility gate. Jangan memelihara dua implementasi dialog atau sheet yang sama.

| Component | Contract | State & accessibility |
|---|---|---|
| `LajuButton` | primary / secondary / tertiary / destructive | busy mempertahankan ukuran; disabled dengan alasan; label tetap |
| `LajuTopBar` | title, back, max 1–2 aksi relevan | heading semantics, native back |
| `LajuNavigationBar` | 4 tujuan stabil | label selalu tersedia; selected state diumumkan |
| `VehicleSelector` | alias, jenis, sumber / pemilihan | terkunci saat sesi, alasan tampil; sheet berlabel |
| `ServiceStatus` | sisa km/waktu dan siklus | no schedule / upcoming / due / overdue; provisional terpisah |
| `MetricValue` | value, unit, freshness, source | null ≠ 0; tabular; no live-region spam |
| `SyncIndicator` | status + timestamp + tindakan | offline / pending / retry / auth / conflict |
| `GpsStatus` | waiting / ready / weak / unavailable | teks singkat, tidak berdenyut setiap sampel |
| `RecordingControls` | aksi Akhiri dan konteks kendaraan | guard double tap; label berhenti aman |
| `LajuTextField` | label, helper, units, error | locale-safe input, keyboard type, focus on error |
| `LajuSheet` / `LajuDialog` | judul, alasan, aksi, dismissal | modal focus, TalkBack, back; destructive confirmation |
| `HistoryRow` | jenis, tanggal, metric, status | stable ID, entire row accessible; tidak semua badge |
| `EmptyState` | 1 kalimat situasi, 1 CTA | tidak menyiratkan hilangnya data saat refresh |
| `InlineNotice` | dampak + tindakan | warna dan ikon; tidak menutupi primary action |
| `LajuSnackbar` | feedback nonmendesak | tidak menjadi satu-satunya informasi kesalahan |
| `LoadingPlaceholder` | initial load saja, ukuran sesuai layout | statis atau fade singkat; bukan shimmer loop default |

Button `busy` menghindari tap ganda tetapi bukan pengganti idempotency. Dialog tidak boleh digunakan untuk setiap event GPS/sync. Toast/snackbar bukan tempat status yang perlu bertahan atau aksi kritis. Progress bar servis menggunakan nilai domain yang tersedia; clamp hanya untuk panjang visual 0–100%, teks asli tetap menampilkan kondisi lewat target. Mode waktu saja tidak menampilkan progress kilometer fiktif. Mode gabungan menampilkan kedua batas, tanpa menggabungkan satu persentase yang menyesatkan.

## 7. Screen specifications — UI01–UI10

Wireframe berikut adalah instruksi hierarki dan perilaku, bukan hasil desain visual final. Mockup wajib direview sebelum implementasi seluruh layar. Semua contoh menggunakan fixture, dan tidak perlu dibuat sebagai layar khusus di release.

### UI01 — Onboarding, login dan recovery (F01, F10, F13)

**Tujuan:** pengguna memahami manfaat dan masuk ke akun privat tanpa memberikan izin sensor yang belum diperlukan.

- Wordmark, satu kalimat manfaat, lalu form login. Tidak ada carousel onboarding panjang atau registrasi publik. Aksi utama “Masuk”; link “Pulihkan akses” hanya menuju flow yang tersedia dan teruji. Bila MFA diperlukan, tampilkan langkah terpisah dengan label kode dan bantuan pemulihan yang tidak mengungkap informasi akun lain.
- Jelaskan singkat: lokasi hanya direkam saat perjalanan dimulai, cloud menyimpan ringkasan, data lokal dapat digunakan setelah login awal. Link privasi dapat dibuka tanpa izin GPS.
- Form tidak menghilangkan nilai email saat error; password tidak dilog, tidak disimpan sebagai draft biasa. Keyboard IME next/done dan autofill platform. Jangan menonaktifkan paste password atau password manager.
- Login pertama offline: “Sambungkan internet untuk masuk pertama kali.” Jika akun yang sama sudah memiliki sesi lokal yang sah, masuk melalui kebijakan local access, bukan memaksa refresh token sebelum membuka garasi.
- Auth gate tidak mem-flash data akun sebelumnya. Setelah logout, tujuan dan back stack dibersihkan; login B tidak mengakses UI/cache A.
- Acceptance: offline, invalid credential, MFA, recovery, akun diblokir, rotate, text scale 200%, akses sesi sebelumnya sesuai kebijakan; U02/U43/U51/U54.

### UI02 — Garasi (F02, F03)

**Tujuan:** memilih kendaraan dengan yakin dan memahami sumber estimasi.

- Judul “Garasi”, aksi tambah, daftar kendaraan dengan alias, jenis (motor/mobil), estimasi dan status servis; satu selected state. Gunakan baris atau panel sederhana, tidak membutuhkan foto kendaraan. Vehicle cards tidak boleh menampilkan metrik kendaraan lain yang sedang aktif.
- Detail kendaraan: panel aktual terakhir, estimasi tersinkron/perangkat, jadwal, sumber aktif, histori. Aksi “Atur jadwal”, “Koreksi odometer” dan “Ganti sumber” sesuai kondisi, bukan tiga CTA primer.
- Form tambah: jenis, nama/alias, bacaan panel awal nonnegatif, merek/model/tahun opsional, jadwal opsional. Bila rujukan pabrikan digunakan, model dan sumber wajib diisi. Input angka dengan unit km; parse locale dan validasi domain sebelum simpan. Jangan menggunakan slider untuk nilai odometer presisi.
- Jadwal: pilihan Jarak / Waktu / Keduanya; tampilkan hanya field relevan; untuk kombinasi jelaskan “Servis saat salah satu batas tercapai”. Tampilkan preview tanggal dan/atau target kilometer. Interval positif dan data awal konsisten. Label “Masukan pemilik” bila tidak ada rujukan tervalidasi.
- Empty: “Belum ada kendaraan” + “Tambah kendaraan”. Saat perekaman, kendaraan dan sumber terkunci; jangan memicu sesi kedua. Transfer sumber hanya online, tampilkan dampak pada perangkat lama dan antrean; perangkat pembaca tidak otomatis bisa merekam.
- Acceptance: kendaraan kosong, jadwal kosong, nilai invalid, switch motor/mobil, sumber lama dicabut; U04–U09/U32/U36/U46.

### UI03 — Beranda (F02, F06, F07, F14)

**Tujuan utama:** dalam lima detik pengguna tahu kendaraan aktif dan status servis. Ini layar paling penting.

```text
[LAJU.]                              [Pengingat]
Motor harian    [ganti kendaraan ▾]

Servis berikutnya
1.248 km lagi                         ← hero
atau 18 Januari 2027                  ← jika mode gabungan
[progress meter jika data cukup]
Estimasi perangkat 18.752 km
Tersinkron 18.750 km • 2 km menunggu sinkronisasi

[ Mulai perjalanan ]                  ← satu primary CTA

Riwayat terbaru                       [Lihat semua]
Perjalanan • hari ini                  12,4 km
Servis • 10 November                  17.000 km

Beranda      Garasi      Riwayat      Pengaturan
```

- Tanggal/nilai fixture bukan rekomendasi pabrikan. Jika offline dan proyeksi mencapai target, hero segera menampilkan “Saatnya servis” disertai “Berdasarkan data perangkat · belum tersinkron”. Tampilkan resmi dan lokal bila berbeda, jangan memakai satu badge yang ambigu. Bila ada konflik, status dan estimasi disesuaikan oleh proyeksi domain, bukan dikoreksi dengan animasi.
- Jika sudah jatuh tempo, CTA utama menjadi “Catat servis”; “Mulai perjalanan” tetap tersedia sebagai aksi sekunder. Tidak menyatakan kendaraan dilarang atau aman untuk jalan berdasarkan jadwal. Jika tidak ada kendaraan: CTA tambah. Jika jadwal kosong: status eksplisit dan CTA atur jadwal, tetap izinkan mulai jika sumber siap.
- Bila sesi berjalan, CTA menjadi “Kembali ke rekaman”. Jangan membuat tombol Mulai kedua. Jika ada sesi terputus/review, CTA mengikuti guard domain dan membuka peninjauan.
- Status sync ditampilkan di bawah angka, dengan waktu sinkron terakhir dan link ke detail antrean bila perlu. Jangan meminta pengguna memecahkan masalah jaringan ketika fungsi lokal tetap tersedia.
- Statistik minggu ini (P1/F15) hanya setelah kebutuhan P0 terpenuhi; maksimum satu section ringkas, agregat menyebut status lokal/tersinkron jika berbeda. Tidak menampilkan grafik kosong demi estetika.
- Acceptance: 4/5 pengguna memahami status dalam 5 s; offline/provisional, due, overdue, missing schedule, stale snapshot, active session; U05/U16/U24/U25/U37/U38/U40/U41/U42.

### UI04 — Persiapan perjalanan (F03, F04)

**Tujuan:** memulai dari kendaraan dan izin yang benar tanpa menunggu respons cloud.

- Tampilkan alias dan sumber, ringkasan kesiapan izin lokasi/GPS, penjelasan layar terkunci, dan aksi “Mulai”. Permintaan izin hanya saat dibutuhkan; permission launcher menggunakan platform UI. Riwayat tetap tersedia bila izin ditolak. Lokasi perkiraan tidak memenuhi syarat menghitung jarak.
- Setelah tap Mulai: respons visual segera “Mencari lokasi…” (`WAITING_FIX`), tombol Batal, tidak menunjukkan kecepatan/jarak seolah sesi dimulai. Jangan menampilkan countdown palsu atau progress persen yang tidak terukur.
- Jika belum siap setelah 15 detik (ambang UX awal), tampilkan bantuan menunggu, cek pengaturan atau batal. Jangan memulai sesi kedua ketika tombol ditekan lagi. Status jaringan terpisah dari GPS.
- Aksi hanya ketika kendaraan berhenti aman. Mulai dari foreground sesuai aturan Android. GMS tidak tersedia: jelaskan dukungan perangkat atau fallback yang telah teruji, bukan mengklaim GPS tersedia.
- Acceptance: izin ditolak/perkiraan, GPS mati, warm/cold fix, lokasi historis, double tap; U08–U10, N01/N02.

### UI05 — Rekaman aktif (F03–F05)

**Tujuan:** menjaga informasi stabil dengan gangguan minimal; bukan speedometer keselamatan yang menggantikan panel fisik.

```text
[Motor harian]                   [GPS baik • Luring]
Perjalanan sedang direkam

                12,4 km          ← jarak sesi, bukan odometer
                 00:18:36        ← waktu sejak fix layak

              40 km/jam          ← jika tersedia; — jika tidak
          Estimasi dari GPS ponsel

[notice kualitas jika ada, tidak overlay]

[ Akhiri perjalanan ]
Operasikan ponsel setelah berhenti dengan aman.
```

- Satu susunan metrik tetap, angka berukuran besar, unit jelas. Saat lemah, bekukan jarak yang tidak dapat diakumulasi; tampilkan nilai terakhir dengan penanda jika perlu, kecepatan basi menjadi “—”. Durasi terus berjalan sesuai waktu monoton. Jangan menampilkan angka palsu agar tampak smooth.
- Hindari peta, chart real-time, rotasi kamera, pop-up, swipe kompleks, dan aktivitas interaktif nonesensial pada MVP. Tidak ada auto-pause yang mengubah durasi bisnis tanpa ADR. Tidak memaksa layar tetap menyala secara default.
- Saat Akhiri, berikan konfirmasi singkat bila dibutuhkan, cegah double tap, lalu simpan atomik. Jangan mewajibkan gestur tahan yang menyulitkan TalkBack. Jika pengguna kembali ke tab, foreground service tetap menjadi pemilik sesi; sediakan jalan untuk kembali. Notification service berisi status perekaman dan aksi yang disediakan platform secara aman, tidak menampilkan koordinat sensitif pada lock screen.
- Battery saver/low battery: notice nonmodal “Perekaman dapat terganggu oleh penghemat baterai”, bukan permintaan blanket battery exemption tanpa alasan. Jika OS menghentikan proses, tampilkan sesi terputus saat kembali; tidak membuat segmen lintas reboot.
- Acceptance: lock screen, rotate, background, low battery, weak GPS, stale speed, lost signal, duplicate tap, back; U11–U15/U35/U49, N03/N04/N07/N09.

### UI06 — Ringkasan dan review (F05, F06, F09)

**Tujuan:** pengguna tahu apa yang berhasil disimpan, apa yang dihitung dan apakah perlu meninjau.

- Urutan: status simpan, jarak utama, durasi, rata-rata, puncak jika tersedia, kualitas, estimasi dan dampak servis, status sync. Fixture 2 km / 180 s → 40 km/jam; puncak “—” jika tidak tersedia. Rata-rata termasuk waktu berhenti sesuai PRD.
- GOOD: simpan otomatis ketika finalisasi sukses, CTA “Selesai”, secondary lihat riwayat. Offline: “Tersimpan di perangkat · menunggu sinkronisasi”, tidak menampilkan “Berhasil tersinkron” sebelum rekonsiliasi.
- PARTIAL/INTERRUPTED: tampilkan bagian layak dan durasi tanpa data; jelaskan checkpoint terakhir dapat membatasi pemulihan. Pilihan “Simpan bagian yang layak” dan “Buang rekaman” setelah konfirmasi. Hanya ringkasan sah masuk outbox/proyeksi; INVALID tanpa segmen sah tidak menawarkan penerimaan.
- Error simpan: jangan menunjukkan success animation atau mengubah odometer. Pertahankan state yang dapat dipulihkan; aksi coba lagi sesuai kondisi. Conflict/rejected: tampilkan alasan dan dampak, tidak membuat event baru untuk retry identik.
- Acceptance: final offline, review partial, empty segment, retry, response lost, reconciliation; U13–U23/U40/U41/U53.

### UI07 — Pengingat (F07)

**Tujuan:** menjelaskan mengapa servis jatuh tempo, tanpa menyamakan baca dengan selesai.

- Header kendaraan, target jarak/tanggal, nilai sisa/terlewat, status resmi/sementara, tanggal pemicu. Mode gabungan tampilkan kedua kondisi dan mana yang tercapai, tetap satu pengingat per siklus.
- “Tandai dibaca” hanya mengubah read state. CTA “Catat servis” menuju UI08. Pengingat tetap aktif setelah dibaca; servis terkonfirmasi menutup siklus. Pengingat sementara dikonfirmasi tanpa alert kedua, atau dikoreksi dengan alasan bila proyeksi ditolak.
- Notifikasi ditolak: status dalam aplikasi tetap tampil dan ada link pengaturan bila pengguna ingin mengaktifkannya. Tidak memaksa notifikasi. WorkManager tidak menjamin alert tepat waktu; saat app dibuka evaluasi kembali jadwal.
- Acceptance: kilometer tepat/lebih, waktu tercapai, dua kondisi, offline provisional, read, service, permission denied; U24–U28/U38/U39/U41.

### UI08 — Catat servis / koreksi (F08, F11)

**Tujuan:** tindakan perubahan anchor dan siklus yang dapat dipahami, dikonfirmasi dan diaudit.

- Pilih mode “Catat servis” atau “Koreksi odometer” pada entry yang jelas. Form servis: kendaraan, tanggal servis, bacaan panel aktual, pekerjaan, catatan opsional. Koreksi: panel, waktu/tanggal dan alasan, tanpa mengubah interval atau tanggal servis. Tidak mengubah histori GPS.
- Preview sebelum konfirmasi: estimasi sebelumnya, panel yang dimasukkan, selisih bertanda, target siklus berikutnya khusus servis. Contoh: estimasi 1.003 km, panel 1.002 km → selisih −1 km; perlu alasan dan konfirmasi. Tolak panel di bawah panel tepercaya terakhir (penggantian odometer fisik di luar MVP). Jangan melakukan koreksi diam-diam.
- Jika sesi aktif/antrean belum tuntas atau konflik: simpan draf, jelaskan prasyarat finalisasi. Offline: CTA “Simpan draf”, preview ditandai “Belum berlaku”. Tidak menutup siklus resmi. Saat online dan antrean selesai, validasi ulang; jika versi berubah, minta konfirmasi ulang.
- Konfirmasi final menampilkan kendaraan, nilai dan konsekuensi. Error server tidak menghapus input. Jika commit resmi berhasil, tampilkan target baru dan bukti histori, bukan optimisme UI sebelum commit. Semua operasi memakai kontrak domain yang sama.
- Acceptance: awal/tepat/terlambat, selisih, nilai invalid, draf, stale version, duplicate; U27–U31/U45/U52.

### UI09 — Riwayat dan detail (F09, F11, F15)

**Tujuan:** histori yang mudah dipindai, dapat ditelusuri dan tidak bergantung pada koneksi/peta.

- Filter kendaraan dan tab “Perjalanan” / “Servis”; koreksi dapat ditampilkan bersama histori servis sebagai jenis berbeda berlabel jelas. Kelompokkan tanggal lokal; terbaru dahulu, stable key dari event ID. Ringkasan baris: tanggal, kendaraan (jika semua), jarak atau panel, status jika relevan.
- Detail perjalanan: waktu mulai/akhir, durasi, jarak, rata-rata, puncak, sumber, kualitas, status sync. Detail servis: panel, waktu, pekerjaan, siklus/target, dan alasan koreksi. Informasi raw ID hanya bila diperlukan untuk support dengan sanitasi.
- Empty per filter berbeda dari gagal memuat. Refresh mempertahankan konten, scroll dan filter. Pagination tidak menggandakan baris, loading di bagian bawah, error retry lokal. Data parsial diberi label, bukan dihapus dari histori tanpa penjelasan.
- P1: ringkasan mingguan sederhana menggunakan agregat domain; Vico jika grafik benar-benar dibutuhkan dan telah lulus audit. Sumbu, unit, periode, titik tidak tersedia dibedakan dari nol; sediakan ringkasan tekstual untuk TalkBack. Tidak memakai 3D chart yang mengaburkan ukuran. Peta/GPX P2, bukan layar wajib.
- Acceptance: cross vehicle, offline, empty, pagination, partial, rejection, localization; U14/U32/U33/U34/U45.

### UI10 — Pengaturan, privasi, backup dan pemulihan (F01, F10, F12–F14)

**Tujuan:** kontrol data dan preferensi yang transparan tanpa menu teknis berlebihan.

- Kelompok: Akun; Tampilan (Sistem/Terang/Gelap, reduced motion mengikuti OS dan opsi mengurangi tambahan jika dibutuhkan); Izin dan notifikasi; Sinkronisasi; Data dan privasi; Tentang (versi, lisensi dan sumber). Bahasa Indonesia default, bahasa Inggris P1 setelah teruji. Jangan membuat toggle bahasa palsu jika terjemahan belum siap.
- Tampilkan last sync, jumlah antrean, status konflik dan aksi retry yang tidak mengabaikan backoff. Data yang tertunda tidak hilang karena app update atau logout. Logout menampilkan pilihan sync/backup/kunci data sesuai kebijakan; rekaman aktif diselesaikan/batalkan aman terlebih dahulu.
- Ekspor JSON/CSV: jelaskan file biasa tidak terenkripsi dan dapat memuat data pribadi. Backup terenkripsi: gunakan format/rahasia pemulihan dari SECURITY, jelaskan penyimpanan password dan lokasi file, tidak menyertakan token. Gunakan Storage Access Framework, tidak meminta akses seluruh penyimpanan.
- Restore: pilih file, masukkan rahasia jika perlu, validasi sebelum mutasi, tampilkan jumlah item baru/duplikat/konflik yang dapat ditentukan. Default merge; jangan menawarkan overwrite cloud. Password salah atau versi tidak didukung tidak mengubah data. Jangan menyatakan hasil restore tersinkron sebelum server mengesahkan.
- Hapus akun/data: pisahkan penghapusan perangkat dan cloud, jelaskan dampak irreversibel dan antrean, autentikasi ulang sesuai SECURITY. Offline tidak boleh menampilkan cloud sudah terhapus. Tampilkan status final atau pending yang jujur, serta batas retensi yang berlaku.
- Acceptance: theme switching, text scale, backup wrong password, restore ulang, logout A/login B, delete offline/online; U33/U34/U43/U44/U49/U50/U51.

## 8. UI state model dan microcopy

Pisahkan state sesi, kualitas, sinkronisasi, auth dan koneksi. Satu status tidak menggantikan status lain. Contoh “GPS lemah · Luring” sah; `SYNCED` tidak berarti kualitas GPS GOOD. Jangan menyusun seluruh UI state dengan satu boolean `isLoading`.

| Domain state / situasi | Copy default | Aksi / visual contract |
|---|---|---|
| IDLE | Siap merekam | Mulai jika prasyarat benar |
| WAITING_FIX | Mencari lokasi… | Batal; tidak ada angka sesi palsu |
| RECORDING | Perjalanan sedang direkam | Akhiri saat berhenti aman |
| FINALIZING | Menyimpan perjalanan… | Aksi tetap berukuran sama; guard tap |
| INTERRUPTED | Rekaman terputus | Tinjau bagian yang tersedia |
| REVIEW_REQUIRED | Perjalanan perlu ditinjau | Simpan bagian sah atau buang sesuai aturan |
| COMPLETED + LOCAL_PENDING | Tersimpan di perangkat | Estimasi lokal/provisional |
| SENDING | Menyinkronkan… | Konten tetap terlihat; tidak memblokir fitur lokal |
| RETRY_WAIT | Sinkronisasi tertunda | Jelaskan retry; hormati backoff |
| AUTH_REQUIRED | Masuk kembali untuk menyinkronkan | Antrean tetap akun asal |
| SYNCED | Tersinkron | Waktu terakhir yang benar |
| CONFLICT | Perlu ditinjau | Alasan user-safe; tidak rewrite otomatis |
| REJECTED | Perjalanan tidak diterima | Dampak proyeksi; tindak lanjut sesuai domain |
| GOOD / PARTIAL / INVALID | Baik / Sebagian / Tidak layak | Label kualitas independen dari sync |
| Offline | Luring · data tersimpan | Tampilkan data lokal; jangan spinner tanpa akhir |
| Permission denied | Izin lokasi presisi diperlukan untuk merekam | Atur izin; riwayat tetap bisa dibuka |
| Weak GPS | Sinyal GPS lemah | Jarak tidak bertambah dari data yang tidak layak |
| Low battery | Penghemat baterai dapat mengganggu rekaman | Bantuan nonmodal |
| Unknown/null metric | — | Semantik “Tidak tersedia” bukan nol |
| Initial loading | Memuat data… | Skeleton statis sesuai layout, hanya jika cache belum ada |
| Refresh | Memperbarui… | Jangan kosongkan data/scroll |
| Empty | Belum ada perjalanan | CTA sesuai konteks; bukan error |
| Server unavailable | Data lokal tetap tersedia | Retry saat memungkinkan; backup |

Error code `STALE_CYCLE`, `STALE_ANCHOR`, `STALE_VERSION`, `SOURCE_REVOKED`, `OVERLAP`, `EVENT_MISMATCH`, `INVALID_DISTANCE` dipetakan melalui string resource (bukan menampilkan error JSON). Contoh `STALE_CYCLE`: “Jadwal servis sudah berubah. Tinjau perjalanan ini sebelum jaraknya dihitung.” `SOURCE_REVOKED`: “Perangkat ini bukan lagi sumber rekam aktif. Data perlu ditinjau.” `429`: “Sinkronisasi dibatasi sementara. Data tetap tersimpan di perangkat.” Hindari membocorkan ID akun lain, stack trace, token, status keberadaan objek milik akun lain. Pesan aksi harus menyebut dampak, bukan menyalahkan pengguna. Gunakan bahasa Indonesia yang natural, singkat, tanpa jargon internal; kata “estimasi” dipertahankan untuk membedakan angka GPS dari bacaan panel.

## 9. Motion system dan native rendering

Prinsip: gerakan membantu memahami hubungan antarstate, bukan sekadar efek visual. Tidak ada animasi yang memperlambat tindakan atau mengubah nilai bisnis. Gunakan Compose Animation, satu sumber token. Animasi interruptible; saat input baru datang, transisi dari posisi/nilai tampilan saat ini tanpa antrean panjang. Jangan memaksa 120 Hz atau membuat loop recomposition manual.

| Token | Durasi baseline | Easing / pemakaian |
|---|---:|---|
| `instant` | 0 ms | Reduced motion, aksi kritis, angka resmi yang perlu langsung benar |
| `press` | 80–100 ms | Perubahan tonal/opacity kecil, tanpa bounce |
| `fade` | 120–180 ms | Notice dan pergantian konten nonkritis |
| `tab` | 160–200 ms | Peralihan tab, posisi stabil |
| `expand` | 180–240 ms | Buka detail, ukuran terkontrol |
| `screen` | 220–280 ms | Transisi tujuan navigasi |
| `sheet` | 240–320 ms | Dialog/sheet masuk dan keluar |
| `metric` | maksimum 150 ms untuk interpolasi kecil opsional | Tidak untuk nilai resmi/threshold atau nilai stale |

Easing standar usulan `CubicBezierEasing(0.2f, 0f, 0f, 1f)`; masuk decelerate `CubicBezierEasing(0f, 0f, 0.2f, 1f)`; linear hanya untuk progress aktual. Tidak menggunakan overshoot, bounce, parallax, auto camera rotation, shimmer loop atau glow berulang sebagai default. Spring hanya jika tujuan jelas, tanpa overshoot yang mengganggu dan lulus reduced-motion test. Animasi layout tidak boleh menyebabkan CTA berpindah saat akan disentuh. Haptic menggunakan API Android pada konfirmasi tindakan penting (mis. Mulai/Akhiri setelah state benar), menghormati preferensi platform; tidak bergetar tiap update GPS.

Reduced motion: hormati animation duration scale Android dan gunakan jalur instant atau fade sangat singkat jika pengguna memilih mengurangi gerakan; jika sistem menonaktifkan animasi, gunakan 0 ms. Jangan melakukan double scaling durasi oleh kode dan runtime. Tidak ada transisi slide besar, counting animation, atau looping dalam mode ini. Progress determinate tetap menyajikan informasi; loading awal dapat statis. Pengujian animation scale 0/1 dan rapid navigation wajib. Tidak mengklaim preferensi motion menjamin semua pengguna bebas motion sickness.

### 9.1 Pemisahan data dan presentation smoothing

```mermaid
flowchart LR
 GPS[Validated GPS sample] --> Engine[Domain tracking engine]
 Engine --> Raw[Accepted distance and stats]
 Raw --> Repo[Repository / checkpoint / Room]
 Repo --> UI[Immutable UiState]
 UI --> Display[Optional presentation smoothing]
 Display --> Compose[Native render]
 UI --> Exact[Exact business status and semantics]
 Exact --> Compose
```

Durasi sesi berasal dari jam monoton, posisi dari provider, jarak dan statistik resmi dari domain. UI tidak menghitung ulang ledger, tidak menyimpan EMA sebagai raw speed, tidak mengirim nilai visual ke API. Perubahan ke status jatuh tempo memakai angka domain segera, bukan menunggu animasi angka. Snapshot resmi yang menurunkan estimasi karena rekonsiliasi diperbarui segera dengan penjelasan, bukan menyembunyikan selisih.

Jika diperlukan untuk tampilan kecepatan, uji EMA berbasis waktu: `alpha = 1 - exp(-deltaT / tau)`, `display = previousDisplay + alpha * (sample - previousDisplay)`. Untuk contoh 1 s dan alpha 0,3, tau sekitar 2,80 s, tetapi ini menimbulkan lag dan **bukan default** untuk live speed. Mulai dari angka GPS tervalidasi langsung, bandingkan median tiga sampel atau EMA lebih responsif hanya jika N03 dan uji keterbacaan terpenuhi. Laporkan keterlambatan penghalusan selain latency callback-frame. Reset smoothing pada gap, sesi baru, nilai invalid, atau ketika data kedaluwarsa; jangan menjembatani terowongan. Nilai puncak dan rata-rata resmi tidak berasal dari interpolasi UI. `TRACKING_ENGINE.md` menentukan kapan speed layak atau stale. Smoothing UI tidak boleh membuat kecepatan tampak tersedia saat status GPS tidak layak. Kecepatan GPS hanya informasi pendukung, bukan pengganti panel kendaraan.

### 9.2 Compose implementation rules

- `collectAsStateWithLifecycle()` untuk state layar; state tracking service tetap hidup sesuai lifecycle layanan. Gunakan `rememberSaveable` untuk UI-only state yang aman, bukan session truth atau password. Gunakan Room/repository untuk data durable. ViewModel tidak menyimpan referensi view atau activity.
- Pisahkan stream metrik yang sering berubah dari konten statis; `derivedStateOf` hanya ketika mengurangi invalidasi yang nyata. Stable keys pada `LazyColumn`, model immutable, callback stabil bila diperlukan. Jangan menandai `@Immutable` secara keliru untuk tipe mutable.
- Durasi UI dapat diperbarui sesuai resolusi tampilan (1 s); tidak perlu re-render seluruh layar pada frame rate display. Stop collectors/animasi yang tidak terlihat. Hindari IO, parsing JSON, decoding bitmap, geodesic calculation dan query DB blocking di main thread.
- Pertahankan cached UI saat sync, state update atomik, jangan mengganti seluruh halaman dengan loader. Saat account switch, privacy gate lebih penting daripada mempertahankan layar lama. Hindari layout shift akibat placeholder atau font remote; aset lokal.
- Gunakan native splash API dan edge-to-edge sesuai target. Tidak memasukkan WebView, React Native bridge atau JavaScript ke tracking/UI. Edge Functions TypeScript/Deno hanya untuk operasi server, bukan rendering. Tidak menambahkan Node.js server terpisah untuk MVP (ADR A05).
- Coil hanya jika fitur gambar memerlukan; tidak fetch saat scroll tanpa kebutuhan. Vico P1, MapLibre P2, Compose Unstyled optional; tidak menjadikan ketiganya dependensi wajib P0. Gunakan Baseline Profiles, Macrobenchmark, Perfetto; JankStats boleh bila biaya dan kompatibilitas teruji.

## 10. Accessibility, localization dan safety

| Area | Release requirement |
|---|---|
| TalkBack | Urutan fokus logis, heading, status selected, contentDescription ikon tanpa label; error terbaca, focus dipindahkan bila membantu |
| Text scale | 200% pada 360 dp; konten wrap, scroll, tidak terpotong; tombol tetap dapat diakses |
| Touch | 48 × 48 dp minimal, jarak kontrol cukup; tidak memerlukan gesture kompleks untuk fungsi inti |
| Contrast | Uji light/dark dan state akhir; warna bukan satu-satunya indikator |
| Motion | Animation scale 0, rapid tap, navigate back; tanpa overshoot/loop yang tidak perlu |
| Live metrics | Jangan memakai assertive live region pada setiap sampel; fokus tidak dipaksa berpindah; announce perubahan penting seperlunya |
| Input | Label persisten, unit, contoh lokal, error inline, keyboard tepat, IME tidak menutup CTA |
| System UI | Edge-to-edge/insets, gesture/3-button, rotation, keyboard, system theme |
| Locale | Indonesia default; resource string/plurals, format tanggal lokal; English P1; tanggal jadwal tidak digeser hanya karena perubahan zona perangkat |
| Safety | Start/stop/form saat berhenti aman, tidak mendorong interaksi saat berkendara; notifikasi nonmendesak tidak mengambil alih sesi |
| Privacy | Tidak menampilkan token, koordinat mentah di cloud, data akun lain, atau data sensitif pada lock screen tanpa kebutuhan |

Jangan menyebut “WCAG certified” atau “sepenuhnya aksesibel” sebelum evaluasi. Uji dengan TalkBack nyata, ukuran font dan display size sistem, serta pengguna lintas usia. Penggunaan warna aksen untuk playful harus tetap menjaga makna dan kontras. Tidak membuat mode “Gen Z” dan “lansia” terpisah tanpa kebutuhan tervalidasi; satu sistem yang fleksibel lebih konsisten.

## 11. Implementation handoff

Struktur sesuai ARCHITECTURE, tidak menambah Gradle module kosong:

```text
android/core/designsystem/
  theme/       ColorTokens.kt, Typography.kt, ShapeTokens.kt, LajuTheme.kt
  motion/      MotionTokens.kt, MotionPolicy.kt
  component/   LajuButton.kt, LajuScaffold.kt, MetricValue.kt, InlineNotice.kt
  icon/        LajuIcons.kt
  res/font/    approved bundled font files + license notices
  res/drawable/ selected Phosphor vectors
android/feature/{auth,dashboard,garage,tracking,maintenance,history,settings}/
  ui/          screen, content, preview fixtures, UiState adapter
  test/        screen semantics and interaction tests (placement per build)
docs/design/
  references/  UI01.md ... UI10.md
  tokens.json  light/dark semantic snapshot
  review/      review decisions and permitted captures
```

Contoh pola (skematis, sesuaikan API Compose yang terpasang; bukan kode produksi siap compile):

```kotlin
@Immutable
data class LajuColors(
    val background: Color, val surface: Color, val onSurface: Color,
    val primary: Color, val onPrimary: Color, val outlineStrong: Color,
    val warning: Color, val negative: Color, val info: Color
)

// Feature receives immutable domain projection, not DAO/HTTP/JWT.
@Composable
fun DashboardRoute(viewModel: DashboardViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DashboardScreen(state = state, onAction = viewModel::onAction)
}
```

Gunakan token lengkap pada §3, bukan hanya subset contoh. `LajuTheme` memetakan ke MaterialTheme bila primitive Material dipakai, menyediakan token tambahan melalui CompositionLocal. Feature tidak hardcode color, spacing, font atau durasi umum di layar. Preview memakai fixture nonpersonal untuk empty/normal/offline/due/conflict/dark/large text; preview tidak mengakses server, repository produksi atau GPS. Format data dan copy melalui resource/local formatter teruji, bukan concatenation string yang sulit dilokalkan.

Assets hanya dari sumber yang diizinkan; `THIRD_PARTY_NOTICES.md` berisi nama, versi/commit, lisensi, path, sumber. Jangan memasukkan remote font CDN, map tile API berbayar atau analytics pihak ketiga. Audit kompatibilitas dan lisensi dependency sebelum memasang, sesuai ADR A14/A17. Semua komponen desain P0 menargetkan Rp0; akses galeri referensi berbayar dan library optional tidak menjadi dependency wajib.

## 12. UX validation dan Definition of Done

Semua baris berstatus awal NOT RUN, kecuali perhitungan kontras statis pada lampiran A. Hasil perhitungan tidak membuktikan rendering akhir.

| ID | Skenario | Kriteria penerimaan | Trace |
|---|---|---|---|
| UX01 | Beranda first-use, 5 peserta | ≥4/5 menyebut kendaraan dan status servis dalam 5 detik | N11/U37 |
| UX02 | 360 dp, text 200%, semua layar | Tidak ada fungsi inti terpotong atau CTA tak terjangkau | N10/U34 |
| UX03 | TalkBack, keyboard, modal, back | Urutan logis, label jelas, fokus tidak hilang | N10/U34 |
| UX04 | Light/Dark/System dan contrast audit rendered | Teks ≥4.5:1 normal, ≥3:1 besar, kontrol penting ≥3:1; status tidak hanya warna | N10/U34 |
| UX05 | Cold start/theme change, refresh dan rotate | Tidak ada blank flash yang dapat direproduksi pada flow normal; jika terjadi catat dan perbaiki | N04/U35/U49 |
| UX06 | Mulai dengan izin siap 30 kali/device | p95 respons ≤100 ms; status waiting jelas sebelum fix | N01 |
| UX07 | Fix dingin/hangat, GPS lemah | Median ≤5 s/p95 ≤15 s di ruang terbuka sebagai target; kondisi lambat jujur | N02/U09/U10/U12 |
| UX08 | ≥300 sampel layak, layar aktif | Callback ke frame pembaruan p95 ≤250 ms; age/lag terpisah | N03 |
| UX09 | Macrobenchmark build rilis, ≥10 iterasi per skenario | p95 frameOverrunMs ≤0 pada API 31+; p99 dan jank dilaporkan, target jank <1% | N04 |
| UX10 | Animation scale 0, rapid nav, repeat tap | Gerak dikurangi/instan; tidak ada bounce berlebih, sesi ganda atau action ganda | U08/U35/U49 |
| UX11 | Offline 998 km + 2 km | Lokal 1.000 km, resmi 998 km, pengingat sementara jelas | U16/U40 |
| UX12 | Sync confirmation/rejection | Tidak ada double count/alert; alasan proyeksi berubah terlihat | U17/U41 |
| UX13 | Servis offline/draf, conflict | Preview diberi label; siklus resmi tetap hingga commit | U30/U31/U52 |
| UX14 | Izin notifikasi ditolak | Pengingat dalam aplikasi tetap dapat digunakan | U26 |
| UX15 | Weak GPS, null speed, process death | Null ≠ 0, tidak mengarang jarak, review checkpoint tersedia | U13–U15 |
| UX16 | Logout A/login B/deep link lama | Tidak ada flash atau cache silang, auth gate bekerja | U33/U43 |
| UX17 | Backup/restore/deletion | Dampak jelas, tidak mengklaim keberhasilan palsu, password salah tidak mutasi | U44/U50 |
| UX18 | Date/month boundary, combined schedule | Nilai sisa meter tepat, tanggal stabil, satu pengingat | U24/U38/U39 |
| UX19 | P1 statistik dan English (jika dirilis) | Agregat konsisten, label periode/unit benar, screen reader memahami chart | F15 |
| UX20 | Layar terkunci, low battery, return to active session | Service tetap pemilik sesi selama OS mengizinkan; tidak membuat sesi baru | U11/U35/N07 |

Protokol: gunakan build profileable/release, minimal dua perangkat fisik sesuai PRD termasuk kelas menengah; API min/target yang dinyatakan didukung; catat refresh rate, OS, mode baterai, kondisi jaringan, versi font/tema, commit, jumlah iterasi dan hasil mentah. Frame budget teoritis: 60 Hz 16,67 ms, 90 Hz 11,11 ms, 120 Hz 8,33 ms; bukan jaminan aplikasi mencapai semua refresh rate. Uji perekaman dan history scroll secara terpisah; jangan mencampur hasil perangkat atau data simulasi dengan lapangan. Simpan bukti screenshot light/dark dan video motion (tanpa identitas pribadi), semantic tests, benchmark JSON, catatan usability. Uji bebas flicker melalui rekaman frame/capture dan inspeksi nyata; tidak dapat dibuktikan hanya dengan screenshot statis.

Release gate untuk UI01–UI10: referensi dan mockup direview; komponen memakai token; semua state P0 tersedia; build/lint/test lulus; UX01–UX18 dan UX20 diuji sesuai scope; masalah kritis aksesibilitas, data silang, duplikasi, privacy atau misleading data tidak boleh diabaikan. F15/UX19 hanya jika P1 dirilis. Jika belum lulus, tandai prototipe, laporkan batas dan jangan mengubah target agar terlihat berhasil.

## 13. AI coding agent — design guardrails

1. Baca PRD, ARCHITECTURE dan DESIGN sebelum membuat layar; pilih UI ID dan F/N/U yang terkait.
2. Buat reference record, tentukan state contract, sketsa hierarchy dan review tiga layar utama. Jangan generate semua layar sekaligus tanpa dasar visual.
3. Gunakan LAJU tokens, Phosphor resmi, Manrope/Inter lokal, native Compose. Tidak menggunakan template dashboard generik, ikon arbitrer, gradient atau efek premium palsu.
4. Desain normal/empty/loading/offline/error dan edge cases yang benar-benar berlaku; jangan menambah fitur di luar scope demi mengisi layout.
5. Jangan mengubah aturan bisnis di composable, menebak GPS, menandai draf sebagai commit, menimpa data resmi atau menyembunyikan konflik.
6. Setiap perubahan besar menunjukkan before/after, alasan, screenshot kedua mode, aksesibilitas, dan benchmark bila memengaruhi rendering; jangan melemahkan test demi build hijau.
7. Jangan memasang library tanpa mencatat tujuan, lisensi, kompatibilitas, biaya dan alternatif primitive; gunakan satu sumber token, satu navigation stack, satu GPS engine.
8. Jangan menganggap link referensi telah dibaca atau desain telah disetujui. Dokumentasikan batas akses dan keputusan yang masih terbuka. Review manusia wajib sebelum perubahan identitas visual.

## 14. Open decisions dan batas bukti

| Keputusan | Baseline | Cara menutup |
|---|---|---|
| Identitas visual | Quiet Performance, Burnt Tangerine, Manrope + Inter, Phosphor | Review mockup 3 layar, light/dark, usability 5 peserta |
| Logo/wordmark | LAJU, tanpa aset proprietary | Desain dan review logo terpisah |
| UI library optional | Material/Foundation default, Compose Unstyled bila gap | Spike komponen dan TalkBack; satu implementasi |
| Font asset/ikon exact | Sumber resmi | Pin versi/commit, audit lisensi, glyph dan vector rendering |
| Tracking smoothing | Default nilai valid langsung; EMA optional | Uji lag, p95, akurasi, reduced motion; threshold di TRACKING_ENGINE |
| Device & version | minSdk 26 kandidat | Build matrix dan tes fisik |
| Maps/chart | Chart P1, map P2 | Scope approval, lisensi tile, biaya Rp0 dan aksesibilitas |
| Recovery/auth | Flow UX ditetapkan, detail kripto/provider TBD | SECURITY/OPERATIONS, uji end-to-end |

Tidak ada pengujian APK, mockup Figma, capture UI referensi baru, audit lisensi file aktual, atau benchmark yang dilakukan sebagai bagian penyusunan dokumen ini. Referensi didasarkan pada arah yang telah dibahas dan dua dokumen V3; token tambahan, layout teks, durasi motion dan aturan visual adalah proposal implementasi yang perlu diuji. Tidak mengklaim semua warna nyaman bagi semua orang atau semua motion bebas efek samping. Keputusan Node.js/Deno, prioritas F15, peta P2, dan draft offline mengikuti arsitektur yang sudah ditetapkan.

## 15. Technical reference register

Dokumentasi untuk implementer (bukan klaim re-verifikasi live seluruh URL):

- [Android custom design systems](https://developer.android.com/develop/ui/compose/designsystems/custom), [Compose performance](https://developer.android.com/develop/ui/compose/performance), [Compose animation](https://developer.android.com/develop/ui/compose/animation), [Compose accessibility](https://developer.android.com/develop/ui/compose/accessibility), [Android navigation](https://developer.android.com/guide/navigation/navigation-3).
- [Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics), [Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview), [Perfetto](https://perfetto.dev/).
- [Compose Unstyled](https://github.com/composablehorizons/compose-unstyled), [Vico](https://github.com/patrykandpatrick/vico), [MapLibre Compose](https://github.com/maplibre/maplibre-compose), [Coil](https://github.com/coil-kt/coil). Optional sesuai kebutuhan.
- [WCAG 2.2](https://www.w3.org/TR/WCAG22/) sebagai rujukan rasio kontras dan motion yang relevan, dipadukan dengan pedoman aksesibilitas Android; bukan sertifikasi aplikasi native.
- `PRD.md` V3, §4, §6–10, §14–17; `ARCHITECTURE.md` V3, ADR A01–A18, §3, §5, §8–9.

## Lampiran A — Audit kontras statis token

Perhitungan berikut menggunakan warna hex sRGB tanpa opacity, dibulatkan dua desimal. PASS berarti pasangan memenuhi threshold yang ditulis, bukan validasi seluruh UI.

| Pasangan | Light | Dark | Minimum | Hasil |
|---|---:|---:|---:|---|
| `onSurface` / `background` | 14.00:1 | 14.81:1 | 4.5:1 | PASS |
| `onSurface` / `surface` | 15.01:1 | 13.05:1 | 4.5:1 | PASS |
| `onSurface` / `surfaceMuted` | 12.67:1 | 11.43:1 | 4.5:1 | PASS |
| `onSurfaceMuted` / `background` | 5.22:1 | 7.64:1 | 4.5:1 | PASS |
| `onSurfaceMuted` / `surface` | 5.59:1 | 6.73:1 | 4.5:1 | PASS |
| `onSurfaceMuted` / `surfaceMuted` | 4.72:1 | 5.89:1 | 4.5:1 | PASS |
| `primary` / `background` | 4.90:1 | 8.39:1 | 4.5:1 | PASS |
| `primary` / `surface` | 5.25:1 | 7.40:1 | 4.5:1 | PASS |
| `primary` / `surfaceMuted` | 4.44:1 | 6.47:1 | 4.5:1 | LIMITED — jangan gunakan untuk peran ini |
| `positive` / `background` | 5.62:1 | 9.36:1 | 4.5:1 | PASS |
| `positive` / `surface` | 6.03:1 | 8.25:1 | 4.5:1 | PASS |
| `positive` / `surfaceMuted` | 5.09:1 | 7.22:1 | 4.5:1 | PASS |
| `warning` / `background` | 5.97:1 | 9.64:1 | 4.5:1 | PASS |
| `warning` / `surface` | 6.40:1 | 8.50:1 | 4.5:1 | PASS |
| `warning` / `surfaceMuted` | 5.41:1 | 7.44:1 | 4.5:1 | PASS |
| `negative` / `background` | 6.19:1 | 8.47:1 | 4.5:1 | PASS |
| `negative` / `surface` | 6.64:1 | 7.47:1 | 4.5:1 | PASS |
| `negative` / `surfaceMuted` | 5.60:1 | 6.54:1 | 4.5:1 | PASS |
| `info` / `background` | 6.17:1 | 9.93:1 | 4.5:1 | PASS |
| `info` / `surface` | 6.61:1 | 8.76:1 | 4.5:1 | PASS |
| `info` / `surfaceMuted` | 5.58:1 | 7.66:1 | 4.5:1 | PASS |
| `onPrimary` / `primary` | 5.44:1 | 8.21:1 | 4.5:1 | PASS |
| `outlineStrong` / `background` | 3.54:1 | 5.07:1 | 3.0:1 | PASS |
| `outlineStrong` / `surface` | 3.80:1 | 4.47:1 | 3.0:1 | PASS |
| `outlineStrong` / `surfaceMuted` | 3.21:1 | 3.91:1 | 3.0:1 | PASS |

Pasangan LIMITED tidak boleh dipakai untuk peran teks biasa atau batas kontrol yang tercantum. Gunakan `onSurface` pada `surfaceMuted` dan pindahkan aksen/status ke permukaan yang lolos, atau ajukan token pengganti melalui review. Uji fokus, overlay dan warna alpha secara terpisah.

---

**Next document:** `TRACKING_ENGINE.md` — GPS pipeline, waktu monoton, filtering, statistik, validasi jarak, checkpoint, kualitas dan metode benchmark lapangan.
