# LAJU — Native Tracking Engine & Mathematical Specification

**Master Development Blueprint · Dokumen 04/10**  
**Versi:** 3.0 · 14 Desember 2026  
**Status:** spesifikasi implementasi; parameter awal belum tervalidasi lapangan  
**Target:** Android native, motor dan mobil, tracking manual, offline-first, Rp0  
**Dependensi dokumen:** `PRD.md`, `ARCHITECTURE.md`, `DESIGN.md`  
**Pemilik teknis:** Android / Tracking / QA

---

## 0. Kontrak dan ruang lingkup

Dokumen ini menjabarkan F03–F06, F07–F09 dan aturan B01–B10 dalam PRD V3. Ia mengatur pengambilan posisi, estimasi jarak, waktu monoton, pemeriksaan mutu, pemulihan sesi, statistik, pembatasan server, integrasi UI dan bukti akurasi. `PRD.md` memiliki otoritas atas perilaku produk; `ARCHITECTURE.md` atas identitas, transaksi, skema dan kontrak HTTP; `DESIGN.md` atas penyajian. Bila ada perubahan kontrak, buat ADR dan update dokumen terkait sebelum mengubah kode. Tidak ada algoritma baru yang boleh diam-diam mengubah definisi bisnis.

Istilah **WAJIB** berarti persyaratan implementasi; **BASELINE** berarti nilai awal yang dipilih untuk prototipe dan pengujian, bukan angka universal; **EKSPERIMEN** berarti tidak aktif di rilis sebelum ada bukti perbaikan. Nilai baru di dokumen ini, terutama batas API dan filter, harus diterapkan secara konsisten pada schema, test fixture dan engine, lalu ditinjau melalui gate GATE-2/GATE-3 PRD.

### 0.1 Keputusan teknis

| ID | Keputusan | Alasan |
|---|---|---|
| T01 | Fused Location Provider + satu foreground location service | Kontrol lifecycle Android tanpa JS bridge, tanpa server GPS eksternal |
| T02 | Pure Kotlin domain reducer, input event terurut | Deterministik, mudah replay dan unit test tanpa GPS fisik |
| T03 | Waktu monoton untuk durasi; UTC anchor untuk histori | Tahan perubahan jam perangkat; tidak menyambung lintas reboot |
| T04 | Geodesic WGS84 via distance adapter | Jarak horizontal, bukan ketinggian atau interpolasi peta |
| T05 | Filter mutu → gap → deteksi gerak → akumulasi | Hindari drift diam, lonjakan dan jarak rekaan |
| T06 | Satu akumulator Double meter, round sekali saat finalisasi | Menghindari bias pembulatan per sampel |
| T07 | Sampling 1 Hz baseline, 2 Hz bukan kewajiban | Utamakan bukti akurasi dan baterai |
| T08 | Statistik resmi tidak berasal dari nilai visual | Animasi, EMA, frame rate tidak mengubah odometer |
| T09 | Koordinat mentah hanya di memori MVP | Privasi dan biaya; tidak mengirim route ke cloud |
| T10 | Sesi aktif terpisah dari proyeksi odometer | Mencegah penghitungan ganda dan pengingat terlalu dini |
| T11 | Tidak ada auto-pause durasi atau tracking otomatis | Definisi rata-rata konsisten dan izin minimal |
| T12 | Klien tidak dipercaya; server validasi konsistensi | Ringkasan masuk akal tidak membuktikan lintasan fisik |

Tidak menggunakan OBD-II, map matching, activity recognition wajib, neural network, Kalman Filter, Rust JNI, GPS streaming cloud, peta komersial atau server Traccar dalam MVP. Penambahan dilakukan hanya jika hasil pengujian membuktikan kebutuhan. Tidak ada ketergantungan berbayar untuk engine.

## 1. Arsitektur runtime

```mermaid
flowchart TD
    A[Android Location Provider] --> B[LocationSource adapter]
    B --> C[Serialized event processor]
    C --> D[Validation and quality monitor]
    D --> E[Gap and motion classifier]
    E --> F[Geodesic accumulator and trip statistics]
    F --> G[Immutable engine state]
    G --> H[StateFlow / presentation adapter]
    G --> I[Room checkpoint]
    H --> J[Native Compose UI]
    I --> K[Atomic finalization / review]
    K --> L[Room trip_local + outbox]
    L --> M[WorkManager sync coordinator]
    M --> N[Edge Functions + PostgreSQL]
```

- `LocationSource` adalah adapter tunggal terhadap Fused Location Provider. Fake provider hanya pada test/debug fixture yang tidak ikut release. Jangan memanggil provider dari ViewModel atau setiap composable.
- `LocationRecorder` merupakan service yang memiliki sesi, subscription, timer dan lifecycle. Service tidak memiliki logika desain visual; ia menerima command yang tervalidasi.
- `TrackingEngine` tidak melakukan network, disk, permission request, maupun mengakses jam global sendiri. Event waktu diinjeksi melalui adapter. Satu serial event loop adalah pemilik mutable state.
- `TripRepository` menangani start/finish/review, transaksi Room, identitas akun/vehicle/source/cycle dan proyeksi; `SyncCoordinator` menangani upload di luar engine. Tidak ada HTTP dalam jalur callback lokasi.
- UI dapat hidup/mati, rotate atau berpindah tab tanpa mengubah sesi. UI hanya mengamati immutable state; timer UI boleh menghitung elapsed dari anchor, tidak memicu write setiap frame.
- Event queue dibatasi. Bila terjadi overflow, hentikan atau putus kontinuitas segmen dan tandai review; jangan membuang titik diam-diam kemudian menghubungkan dua titik yang tersisa.

### 1.1 Struktur modul

Ikuti layout `ARCHITECTURE.md`, bukan membuat project kedua.

```text
android/core/location/        # FLP, LocationSource, permission/status adapter
android/core/domain/          # Engine reducer, distance math, policy, statistics
android/core/database/        # Checkpoint DAO, trip_local, outbox transaction
android/feature/tracking/      # LocationRecorder/service, ViewModel, UI state
android/feature/dashboard/     # Vehicle projection dan reminder
android/core/network/         # DTO canonical dan sync coordinator sesuai boundary
```

Lokasi file konkret mengikuti keputusan audit base codebase; batas dependensi di atas lebih penting daripada nama paket. Domain tidak mengimpor `android.location.Location`, Compose, Room atau Supabase. Platform geodesic adapter boleh memanggil Android `Location.distanceBetween` melalui interface yang diinjeksi. Unit tests domain menggunakan adapter deterministik; integration tests memverifikasi adapter produksi dengan titik acuan.

## 2. Data dan definisi satuan

| Nama | Tipe domain | Satuan / makna |
|---|---|---|
| `tripId`, `vehicleId`, `sourceId`, `cycleId`, `anchorId` | UUID; cycle nullable | Dikunci sejak start, tidak mengikuti perubahan UI |
| `latitude`, `longitude` | Double | Derajat WGS84; finite, [-90,90], [-180,180] |
| `elapsedRealtimeNanos` | Long | Waktu monoton dari boot yang sama, nanodetik |
| `receivedElapsedNanos` | Long | Saat adapter menerima batch, clock yang sama |
| `horizontalAccuracyM` | Double | Estimasi ketidakpastian horizontal, meter; bukan jaminan radius absolut |
| `providerSpeedMps` | Double? | Kecepatan dari provider, meter/detik; null jika tidak tersedia |
| `speedAccuracyMps` | Double? | Estimasi akurasi speed, meter/detik |
| `mock` | Boolean | Sinyal lokasi tiruan dari platform, bukan attestation |
| `distanceAccumulatorM` | Double | Jumlah segmen horizontal sah, tanpa round per segmen |
| `durationNs`, `gapNs` | Long | Durasi berjalan dan interval tanpa kontinuitas |
| `acceptedPoints` | Int | Jumlah titik berkualitas dan terpilih sebagai fix/patokan; bukan jumlah segmen |
| `peakSpeedMps` | Double? | Maksimum speed provider yang memenuhi gate resmi |
| `filterVersion` | String | Profil algoritma immutable selama sesi |

`Location` bersifat mutable; adapter menyalin nilai yang dibutuhkan ke DTO immutable segera. `hasAccuracy`, `hasSpeed`, `hasSpeedAccuracy` harus diperiksa sebelum membaca. Nol speed hanya sah bila benar-benar terukur. Nol latitude/longitude bukan otomatis error. Altitude/bearing tidak digunakan dalam jarak MVP dan tidak perlu dipersistenkan. Jangan menyimpan representasi `Location.toString()` atau dump callback ke log.

### 2.1 Dua jam yang berbeda

Pada fix pertama yang diterima, simpan pasangan `(startElapsedNs, startedAtUtc)`; UTC diturunkan dari wall-clock yang dibaca bersama monotonic di saat callback dan disesuaikan dengan usia fix. Durasi berasal dari `elapsedRealtimeNanos`, bukan `System.currentTimeMillis`. Simpan anchor UTC sebagai label waktu yang diklaim klien. `endedAtUtc = startedAtUtc + elapsedDuration` dengan presisi detik/milidetik sesuai kontrak; perubahan jam manual tidak mengubah anchor selama sesi. Waktu yang menyimpang dari jam perangkat setelah start ditandai untuk review bila berpengaruh pada kronologi cloud. UTC tidak membuktikan perjalanan nyata.

- `durationNs = stopElapsedNs - startElapsedNs` (termasuk semua waktu berhenti dan gap). Sebelum fix pertama, timer perjalanan belum berjalan; waktu tunggu fix dicatat sebagai metrik QA tersendiri.
- `duration_s = floor(durationNs / 1e9)`; sesi dengan hasil < 1 detik tidak sah. Angka durasi resmi yang dipakai rumus API adalah integer ini. Jangan gunakan round-up untuk menciptakan durasi sah.
- Seluruh titik harus berada pada rentang start request hingga stop cutoff, dan pada kontinuitas boot yang sama. Setelah reboot/process death gunakan checkpoint, tidak menghitung selisih dari clock boot baru.
- Timestamp UTC pada histori memakai RFC 3339; format lokal hanya di UI. Zona kalender servis tidak mengubah durasi perjalanan.

## 3. Android location acquisition

### 3.1 Konfigurasi baseline `gps-1`

| Parameter | Nilai awal | Catatan |
|---|---:|---|
| Provider priority | HIGH_ACCURACY | Hanya saat sesi manual aktif/menunggu fix |
| Requested interval moving | 1.000 ms | Bukan jaminan sensor 1 Hz |
| Minimum update interval | 500 ms | Membatasi update yang diminta, bukan memaksa 2 Hz |
| Initial historical age | 0 ms | Menolak pemakaian posisi awal lama sebagai fix |
| Max update delay | 0 ms | Tidak meminta batching untuk live session |
| Maximum sample age | 5 s | Diperiksa kembali pada setiap callback |
| Fix waiting prompt | 15 s | Tawaran tunggu/periksa izin/batal; bukan fallback lokasi rekaan |
| GPS weak threshold | 5 s tanpa fix berkualitas | Jarak terakhir tetap terlihat dengan status |
| Continuity limit | 10 s | Jeda > 10 s memutus segmen, bukan garis lurus |
| Checkpoint target | 5 s | Saat transisi penting dan stop juga; bukan jaminan disk |
| Max future monotonic skew | 0 ns | Sample clock > received clock dianggap invalid |

Contoh konfigurasi Kotlin (sesuaikan API/versi stabil yang terpasang; bukan kode yang sudah dikompilasi):

```kotlin
val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
    .setMinUpdateIntervalMillis(500L)
    .setMaxUpdateAgeMillis(0L)
    .setMaxUpdateDelayMillis(0L)
    .build()
```

`setMaxUpdateAgeMillis` berlaku pada lokasi historis awal; jangan menganggapnya otomatis memfilter semua callback. `setMaxUpdateDelayMillis` adalah permintaan batching/delay, bukan janji lokasi selalu tiba tepat waktu. Urutkan satu batch menurut elapsed time sebelum masuk reducer; sampel lama lintas batch dibuang. Snapshot `receivedElapsedNanos` sebelum memasukkan batch ke antrean, dan ukur lag antrean terpisah. Jika backlog membuat data tidak lagi layak live, status UI harus menyatakan stale, bukan menyamarkan lag.

### 3.2 Permission dan lifecycle

| Kondisi | Tindakan |
|---|---|
| Sebelum start | Garasi/riwayat tersedia tanpa lokasi; cek kendaraan dan writer source, permission, provider |
| Izin precise tersedia | Mulai service dari layar yang visible; tampilkan notifikasi foreground sesuai OS |
| Hanya approximate / izin ditolak | Tahan start; jelaskan presisi untuk jarak; jangan memaksa izin demi membaca histori |
| GPS disabled saat aktif | Putus kontinuitas segera, mulai gap, pertahankan state; tawarkan stop/perbaikan saat aman |
| Layar terkunci / app background | Service tetap memiliki subscription sejauh OS mengizinkan |
| App kembali foreground | Reattach UI ke sesi yang sama, tidak memulai provider baru |
| User force-stop / proses mati / reboot | Sesi terputus; review dari checkpoint setelah aplikasi dibuka; tidak auto-resume |
| End trip | Lepas callback, timer, resource, stop foreground service setelah persist/hasil error yang dapat dipulihkan |

Manifest: deklarasikan `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE`, service bertipe `location` dan `FOREGROUND_SERVICE_LOCATION` sesuai target OS. `POST_NOTIFICATIONS` diminta sesuai versi dan konteks; penolakan izin notifikasi tidak membatalkan kewajiban foreground service. MVP tidak meminta `ACCESS_BACKGROUND_LOCATION`; tidak memulai location service dari background untuk menyiasati aturan Android. WorkManager bukan alat recording realtime. Gunakan `START_NOT_STICKY` untuk baseline; bila OS mengirim ulang start intent, idempotent session gate tetap wajib. Uji penghentian oleh OS/OEM; jangan menjanjikan tracking tanpa putus. Tidak meminta battery optimization exemption secara blanket.

### 3.3 Start dan stop sebagai transaksi

1. Start command memiliki identitas sesi yang stabil. Repository mengecek account, source dan vehicle, lalu secara atomik membuat `WAITING_FIX` bila belum ada sesi aktif. Jika service gagal launch, tandai kegagalan dan lepaskan gate, jangan meninggalkan ghost session.
2. Start provider hanya satu kali. Titik pertama segar dan berkualitas mengubah state ke `RECORDING`; titik itu adalah patokan awal, jarak nol.
3. Stop command mencatat cutoff monotonic saat diterima, menolak duplikat dan mencegah callback setelah cutoff masuk. Pada serial processor, drain event yang sudah diterima sebelum barrier; jangan menunggu tak terbatas untuk lokasi baru.
4. Finalisasi tidak boleh menyimpan ringkasan kedua. Lepas subscription; simpan checkpoint final dan hasil secara atomik sesuai §9. Jika disk gagal, status bukan completed dan data yang durable tetap dapat direview.
5. Saat logout/pindah akun, stop atau tinjau sesi pemilik awal sesuai PRD; callback/worker lama tidak boleh memutasi database akun baru.

## 4. Matematika jarak, durasi, dan kecepatan

### 4.1 Jarak geodesic horizontal

Baseline produksi: `Location.distanceBetween(lat1, lon1, lat2, lon2, results)` menggunakan pendekatan ellipsoid WGS84 dari Android. Domain menerima interface `GeodesicDistance`; pilih satu implementasi produksi saja. Perhitungan unit test menggunakan fixture acuan, toleransi numerik, dan integration test adapter; tidak mengasumsikan hasil Float API identik bit-for-bit di seluruh perangkat.

Untuk menjelaskan alternatif spherical Haversine (bukan engine kedua yang aktif):

```text
phi1 = lat1 * pi/180; phi2 = lat2 * pi/180
DeltaPhi = phi2 - phi1
DeltaLambda = normalized(lon2 - lon1) * pi/180
a = sin²(DeltaPhi/2) + cos(phi1)*cos(phi2)*sin²(DeltaLambda/2)
a = clamp(a, 0, 1)
c = 2 * atan2(sqrt(a), sqrt(1-a))
d = 6371008.8 * c
```

Normalisasi delta bujur ke [-180,180] untuk lintas antimeridian. Radius bumi rata-rata pada alternatif ini bukan pengganti ellipsoid; hasil berbeda secara sistematis terhadap geodesic WGS84. Bila GeographicLib-Java dievaluasi, ia menggantikan adapter setelah uji akurasi/performa, bukan ditambahkan ke jalur produksi tanpa kebutuhan. Panjang segmen hanya dari patokan sah ke titik sah, tidak dari polygon peta atau rute hasil routing. Tidak menjumlahkan komponen altitude; perubahan tinggi GPS dapat bising. Jarak horizontal dapat lebih pendek daripada lintasan jalan menanjak atau berkelok; laporkan keterbatasan ini.

### 4.2 Akumulasi dan pembulatan

Untuk segmen yang lolos semua filter:

`D = Σ geodesic(p[i-1], p[i])`.

Simpan `D` sebagai Double, tambahkan hanya jika finite dan nonnegatif. Gunakan pemeriksaan overflow dan ceiling sebelum penambahan. Kahan summation tidak diperlukan pada ukuran sesi MVP bila uji presisi lulus; apabila dipakai, checkpoint juga menyimpan compensation. Saat finalisasi, `distance_m = floor(D + 0.5)` untuk D nonnegatif. Tidak membulatkan per segmen atau mengubah km ke meter lewat string UI. Kotlin dan SQL/TypeScript memakai meter integer dari payload yang sama. Sesi dengan jarak final nol tidak berkontribusi ke odometer.

### 4.3 Statistik resmi

| Metrik | Rumus dan kebijakan |
|---|---|
| Rata-rata | `3.6 * distance_m / duration_s` dalam km/jam; durasi termasuk berhenti dan gap |
| Kecepatan live | `3.6 * providerSpeedMps` bila speed dan lokasi layak serta masih segar |
| Puncak | `3.6 * max(valid provider speed)` sebelum smoothing, null jika tidak ada |
| Waktu celah | Union interval hilang dalam sesi, tidak menghitung overlap dua kali |
| Moving time | Di luar MVP; jangan menghitung rata-rata dengan moving time |
| Ketinggian, kalori, top speed badge | Di luar cakupan; tidak membuat asumsi dari GPS |

Perkiraan `d/dt` hanya dipakai sebagai plausibility check, bukan fallback peak atau speedometer live. Speed provider dapat lebih akurat daripada differencing posisi, tetapi masih perlu gate kualitas. Jika `hasSpeedAccuracy` tidak tersedia, baseline tidak memasukkan speed tersebut ke statistik resmi; tampilkan “—” pada live speed. Ini keputusan konservatif untuk menghindari peak palsu, bukan syarat Android. Kecepatan nol terukur sah; `null` bukan nol. Simpan peak dalam payload km/jam dengan maksimum 2 desimal (round half-up untuk nilai nonnegatif); validasi dan dokumentasikan presisi kontrak. UI membulatkan secara terpisah.

Contoh wajib: 2.000 m / 180 s = 40 km/jam; peak 48 hanya jika pernah ada pembacaan valid 48 km/jam. Tanpa speed valid, rata-rata tetap 40 dan peak null. Jarak 1.999 m tidak boleh tampil sebagai status jatuh tempo ketika target tersisa 2.000 m.

## 5. Signal processing — `gps-1`

Desain baseline mengutamakan konservatisme dan transparansi; threshold bukan bukti akurasi. Android horizontal accuracy adalah estimasi probabilistik, bukan batas keras lokasi benar. GPS tidak bisa membedakan ponsel di kendaraan yang dipilih dengan ponsel yang dibawa berjalan. Pemilik memilih kendaraan dengan benar dan merekonsiliasi panel fisik.

### 5.1 Parameter algoritma

| Parameter | Baseline | Peran |
|---|---:|---|
| Max horizontal accuracy | 25 m | Fix dengan accuracy > 25 m tidak layak |
| Max speed / segment plausibility | 70 m/s = 252 km/jam | Tolak lonjakan; bukan batas berkendara yang aman |
| Max speed accuracy | 2 m/s | Speed lebih tidak pasti tidak masuk live/peak |
| Speed stale age | 5 s | Dari timestamp speed terakhir; invalid saat gap/weak |
| Window classifier | 3 sampel valid berurutan | Mengurangi satu sampel noise |
| Stationary speed | ≤ 0,8 m/s | Bukti diam jika 3 sampel dan ketidakpastian posisi mendukung |
| Moving speed | ≥ 1,5 m/s | Bukti gerak jika 2 sampel berurutan |
| Reacquisition gap | > 10 s | Memutus hubungan posisi sebelum/sesudah gap |
| Partial quality threshold | gap ratio > 10% | Review wajib; tepat 10% tidak otomatis partial |
| Stationary adaptive dwell | 30 s | Eksperimen, bukan perubahan default |

### 5.2 Gate sampel dan urutan prioritas

Urutan WAJIB, jangan memeriksa jarak sebelum validasi dasar:

1. **Identity / cutoff**: event milik service generation dan trip yang sedang aktif; timestamp >= request start dan <= cutoff stop bila tersedia. Tolak callback yang tertinggal dari subscription atau akun lama.
2. **Shape**: lat/lon dan accuracy finite, rentang koordinat sah, accuracy > 0; elapsed timestamp valid; usia `receivedElapsedNs - sampleNs` dalam rentang 0–5 s. Sampel duplikat atau mundur dari timestamp structurally valid terakhir ditolak. Sampel masa depan/stale tidak menggeser high-watermark yang sah.
3. **Quality**: horizontal accuracy ≤ 25 m; flagged mock → jangan akumulasi, tandai sesi untuk review dan putus kontinuitas. Accuracy buruk tidak mengganti patokan posisi. `lastSeenNs` (diagnostik) terpisah dari `lastQualifiedNs` dan `lastCommittedAnchorNs`.
4. **Gap**: jika sejak titik berkualitas terakhir > 10 s atau service/provider telah memutus kontinuitas, buka segmen baru tanpa menambahkan jarak lintas celah. Tutup interval gap pada fix berkualitas berikutnya; titik itu menjadi seed baru.
5. **Jump**: hitung geodesic dari titik berkualitas sebelumnya pada waktu positif; `d/dt > 70 m/s` menolak lonjakan. Jangan menggeser patokan/lastQualified ke titik lonjakan. Periksa juga calon segmen terhadap anchor akumulasi sebelum menambah. Setelah gap > 10 s, lakukan reseed tanpa menambah jump. Tidak memakai speed provider untuk membatalkan gate ini.
6. **Motion classification** dan commit segmen sesuai §5.3. Sampel sah yang tidak menambah jarak dapat memperbarui lastQualified, supaya berhenti di lampu merah tidak dianggap kehilangan GPS.
7. **Speed**: hanya pada titik yang lolos gate lokasi dan jump. Syarat `hasSpeed && hasSpeedAccuracy`, finite, `0 <= v <= 70`, `0 <= sigma_v <= 2`; speed invalid tidak membatalkan segmen posisi yang sah. Jika state stationary/uncertain, jangan mempromosikan lonjakan speed yang bertentangan dengan bukti diam ke peak; peak hanya dari valid stationary (speed rendah) atau moving. Saat seed pertama, tahan peak sampai state gerak terkonfirmasi; jangan mengarang pembacaan.

Titik yang ditolak tidak memengaruhi jarak atau peak, tidak mengganti anchor yang baik, dan tidak menciptakan speed nol. Hitung counter berdasarkan alasan penolakan utama (satu alasan per sampel) dan flag tambahan bila perlu. Tidak menyimpan koordinat yang ditolak. Gap dihitung berdasarkan kontinuitas aktual, bukan sekadar jumlah rejected point.

### 5.3 Motion classifier dan deadband

State internal `UNKNOWN`, `STATIONARY`, `MOVING` terpisah dari state sesi. Tujuannya mengurangi random walk posisi ketika kendaraan berhenti, tanpa menghapus semua gerak lambat. Baseline menggunakan jendela maksimal 3 titik berkualitas, bukan model AI.

Definisikan `r(p,q) = sqrt(acc_p² + acc_q²)` sebagai skala gabungan ketidakpastian posisi. Rumus ini hanya heuristic (error tidak selalu independen atau Gaussian), bukan confidence interval formal. Untuk 3 titik valid, `net = geodesic(first,last)` dan `spread = max pairwise distance`. Jendela speed dianggap valid hanya jika semua speed yang dipakai lolos gate dasar.

| Bukti | Aturan | Efek |
|---|---|---|
| Diam | 3 speed valid berturut-turut ≤ 0,8 m/s, `spread <= max(3 m, r_max)` | Masuk STATIONARY, bekukan penambahan; patokan gerak dibatalkan |
| Gerak | 2 speed valid terakhir ≥ 1,5 m/s **atau** jendela 3 titik dengan net > max(5 m, r(first,last)) dan `net / dt >= 0,8 m/s` | Masuk MOVING, seed pada titik konfirmasi, tanpa menambah jarak yang tidak pasti |
| Tidak pasti | Bukti bertentangan, speed tidak tersedia, jendela belum cukup | Pertahankan MOVING yang sudah terkonfirmasi bila kontinuitas baik, tetapi gate segmen tetap berlaku; selain itu UNKNOWN/STATIONARY tanpa tambahan |
| Gap/reseed | Gangguan > 10 s, provider loss, mock, recovery | Reset jendela, motion UNKNOWN, anchor seed baru |

Prioritaskan bukti diam sebelum bukti gerak. Selama MOVING, jangan menambahkan segmen ketika speed valid sangat rendah dan perpindahan dalam skala ketidakpastian; perbarui seed ke titik terkini untuk menghindari menjumlahkan jitter saat mulai bergerak lagi. Bila speed tidak tersedia atau rendah dan `d <= max(3 m, 0.5 * r(anchor,current))`, tahan anchor untuk mengumpulkan perpindahan bersih **maksimal 10 s**; jika ambang terlampaui dan segmen lolos, commit jarak. Jika 10 s terlampaui tanpa bukti cukup, reset anchor ke titik terkini tanpa jarak rekaan. Untuk speed valid ≥ 1,5 m/s di MOVING, deadband tidak diterapkan; commit jika gate segmen sah. Jangan menjumlahkan titik yang ditahan dan jarak langsungnya sekaligus.

Saat keluar dari UNKNOWN/STATIONARY, seed pada titik konfirmasi, bukan retroaktif menambah jarak dari posisi diam yang tidak pasti. Konsekuensi: baseline dapat mengurangi jarak awal setiap gerak, perjalanan pendek dan stop-go. Ini disengaja untuk menghindari false accumulation; **wajib** mengukur bias undercount. Bila bias melampaui target, eksperimen buffer kandidat gerak awal dengan commit satu kali setelah konfirmasi, uji drift dan dedup, naikkan filter version. Tidak mengaktifkan perubahan tanpa bukti.

Ketika MOVING dan speed rendah terus-menerus tanpa mencapai bukti diam karena akurasi buruk, status tidak boleh dianggap terbukti bergerak; classifier boleh menahan kontribusi berdasarkan deadband. Catat `suppressedDistanceM` hanya pada fixture QA sintetis atau agregat diagnostik tanpa koordinat; bukan estimasi kilometer hilang yang otomatis dikreditkan. Tidak memaksa state MOVING hanya dari accelerometer, karena ponsel bisa bergetar di kendaraan yang diam.

### 5.4 Gap dan kualitas perjalanan

`gapNs` adalah union interval ketika kontinuitas lokasi tidak dapat dipertahankan, bukan jumlah durasi semua penolakan. Definisi sengaja mengikuti PRD V2: jika interval antartitik layak > 10 s, seluruh interval tersebut merupakan gap. Contoh fix detik 35 lalu 51 → 16 s gap, bukan 6 s. Untuk provider/permission loss eksplisit, gap mulai dari titik berkualitas terakhir (atau waktu start jika belum ada fix), lalu berakhir pada fix layak berikutnya. Jika belum ada fix pertama, waktu menunggu bukan durasi trip dan tidak masuk gap. Tail dari fix terakhir sampai stop dicatat sebagai gap bila > 10 s atau continuity sudah terputus; tidak mengasumsikan gerak setelah fix terakhir. Bila stop di tengah gap, tutup pada cutoff. Interval yang saling overlap digabung. Stasioner dengan fix berkualitas tidak menghasilkan gap. Tail pendek yang tidak memenuhi gap tetap tidak menambah jarak.

Pada sesi aktif, `gapOpenStartNs` boleh ditampilkan sebagai ketidaklengkapan sementara setelah threshold tercapai; statistik durable menyimpan union yang sudah ditutup dan open-start terpisah. `gap_s = floor(gapNs / 1e9)` setelah clipping ke durasi sesi. Klasifikasi kualitas memakai nanodetik internal **sebelum round**; server memeriksa `gap_s / duration_s` dengan toleransi kuantisasi satu detik. Jangan menurunkan PARTIAL menjadi GOOD hanya karena pembulatan payload.

| Quality | Kondisi | Efek |
|---|---|---|
| `INVALID` | Tidak ada segmen positif yang layak, < 2 accepted points, jarak/durasi final nol, overflow atau data korup | Tidak boleh disimpan sebagai trip eligible; buang dengan konfirmasi/penjelasan |
| `PARTIAL` | Segmen layak tersedia tetapi gap > 10%, interrupted, mock terdeteksi, atau kegagalan kontinuitas eksplisit yang membutuhkan review | Review; hanya setelah pengguna menerima bagian layak boleh menjadi completed/pending |
| `GOOD` | Ringkasan valid, gap ≤ 10%, tidak interrupted dan tanpa flag review wajib | Final otomatis; tetap estimasi GPS, bukan data fisik terbukti |

Jangan mengubah durasi agar kualitas terlihat lebih tinggi. Untuk PARTIAL, payload tetap `PARTIAL`, walau pengguna sudah menerima; state review lokal menyimpan persetujuan, tidak memalsukan quality. Server tidak dapat memverifikasi interaksi konfirmasi dari ringkasan, sehingga validasi server tetap berjalan untuk semua tipe. Tidak mengirim `INVALID`.

## 6. Deterministic reducer dan kontrak kode

Sketsa interface, bukan implementasi final yang telah diuji:

```kotlin
interface GeodesicDistance {
    fun meters(a: GeoPoint, b: GeoPoint): Double
}
interface MonotonicClock { fun nowNanos(): Long }
interface LocationSource {
    suspend fun start(config: SamplingConfig, generation: Long)
    suspend fun stop(generation: Long)
    val events: Flow<LocationEvent>
}
sealed interface EngineEvent {
    data class Fix(val sample: GpsSample) : EngineEvent
    data class Tick(val elapsedNs: Long) : EngineEvent
    data class ContinuityLost(val elapsedNs: Long, val reason: LossReason) : EngineEvent
    data class Stop(val cutoffNs: Long) : EngineEvent
}
```

`reduce(state, event, policy, geodesic) -> transition` tidak melakukan I/O. Transition menghasilkan immutable state dan intent efek (`Checkpoint`, `Finish`, `NotifyWeak`, `StopProvider`); service melaksanakan efek dengan urutan dan idempotency. `Tick` mengubah usia data/timer dan meminta checkpoint, tidak menghitung jarak. `ContinuityLost` mengosongkan patokan dan classifier, membuka gap sekali. `Stop` tidak membuat titik sintetis. Semua event memakai generation token. Pastikan cancel coroutine tidak meninggalkan subscription aktif.

### 6.1 Pseudocode inti

```text
onFix(sample):
  if wrong generation / state / cutoff: ignore
  if invalid shape / age / monotonic order: reject without moving anchors
  advance structural timestamp watermark
  if mock: mark review; break continuity; reject
  if bad accuracy: reject; evaluate stale/weak
  if startElapsedNs == null: start clock; seed; publish; return
  if continuity broken or sample.time - lastQualified.time > GAP_LIMIT:
      close gap at sample.time; reseed motion and anchors; publish; return
  if implausible distance(lastQualified, sample) / deltaTime: reject
  update bounded motion window and qualified timestamp
  if transition to MOVING from nonmoving: seed at sample; do not backfill
  else if stationary or uncertain without moving evidence: freeze; reset seed as required
  else if moving and segment eligible: add finite geodesic once; advance anchor
  else: retain or reset anchor per deadband policy
  update eligible speed and peak independently of visual smoothing
  publish immutable state; request checkpoint if due

onStop(cutoff):
  stop accepting new callbacks beyond barrier
  finalize open gap to cutoff; derive duration from startElapsed
  validate numbers and quality; round once
  persist terminal state or review; release service resources
```

Perhatikan: kondisi `first qualified fix` harus didasarkan pada `startElapsedNs == null`, bukan `lastQualified == null`; setelah gap, sesi tidak boleh memulai jam baru. Implementasi menggunakan guard tersebut. `seed` menyimpan koordinat dalam memori saja. Jika ada segmen ditolak pada gate anchor, jangan update anchor; bila kontinuitas anchor sudah >10 s, reset tanpa jarak. Queue, overflow, cancellation, disk failure dan duplicate stop merupakan bagian unit/integration test, bukan edge case yang diabaikan.

## 7. Adaptive sampling dan konsumsi daya

Baseline 1 detik tetap aktif selama perekaman awal. Sebelum mengaktifkan profil adaptif, bandingkan profil tetap 1 s dan 2 s pada kondisi setara; ukur akurasi, drift, celah dan baterai. Jangan menurunkan frekuensi semata karena layar terkunci; tracking harus tetap berjalan.

| Profil | Permintaan lokasi | Status |
|---|---|---|
| `gps-1` | 1.000 ms, min 500 ms, high accuracy | Default eksperimen awal |
| `gps-2s` | 2.000 ms, min 1.000 ms | Pembanding uji |
| `gps-adaptive-a` | 1 s bergerak; 3 s setelah diam stabil ≥ 30 s | Eksperimen setelah baseline |
| `gps-500ms` | 500 ms, min 500 ms | Hanya jika perangkat benar-benar memberi sampel dan manfaat terbukti |

Adaptif: perubahan request diserialisasi oleh service, tidak ada dua subscription aktif. Gunakan generation baru ketika mengganti subscription, tolak callback lama, pertahankan clock dan accumulator. Hanya pertahankan kontinuitas jika tidak ada gap/loss dan callback baru sah; jangan menggabungkan dua provider yang berbeda diam-diam. Saat bukti gerak muncul (satu speed valid ≥ 1,5 m/s atau perpindahan melampaui uncertainty sebagai trigger awal, bukan commit jarak), kembalikan interval 1 s. Jangan menunggu 2 sampel untuk menaikkan sampling jika respons awal lambat. State classifier resmi tetap membutuhkan bukti sesuai §5.3.

Keterbatasan: interval 3 s menunda deteksi awal gerak dan mungkin mengurangi jarak pada stop-go. Jika uji menunjukkan kerugian, nonaktifkan mode adaptif. Tidak membutuhkan sensor tambahan atau permission activity recognition pada MVP. Mode hemat baterai Android dapat memengaruhi provider; beri notice nonmodal, jangan memalsukan kualitas.

Optimasi lain: lepaskan provider segera setelah stop; hindari wake lock manual permanen, polling HTTP, rendering ketika layar mati, upload titik satu per satu, pengambilan peta live dan write disk setiap callback. Batch checkpoint 5 s, bukan batch jarak yang mengorbankan durabilitas final. Profiling dengan layar terkunci wajib; konsumsi daya bukan hanya jumlah request GPS.

## 8. Smoothness dan UI contract

`DESIGN.md` menjadi acuan visual. Tracking menghasilkan satu snapshot dengan jarak, elapsed anchor, GPS health, speed, freshness, quality hint, session ID dan lifecycle state. Data state dan event navigasi dipisahkan agar collector baru tidak memulai sesi atau membunyikan notifikasi lagi.

| Field UI | Perilaku |
|---|---|
| Distance | Nilai akumulator; format konsisten dan tabular; tidak reset saat sinkronisasi |
| Duration | Monotonic elapsed; tick UI 1 s saat visible, freeze saat terminal |
| Speed | Valid fresh provider speed, atau “—” jika invalid/stale/weak |
| GPS status | WAITING / GOOD / WEAK / LOST / permission problem, terpisah dari quality final |
| Connectivity | Online/offline terpisah dari GPS; internet putus tidak menyatakan GPS hilang |
| Progress | Tidak mengganti snapshot lama dengan blank/skeleton pada refresh normal |

Status baseline: WAITING sebelum fix pertama; GOOD bila fix layak berusia ≤ 5 s; WEAK bila >5 s hingga 10 s; LOST bila >10 s atau loss eksplisit. Invalid speed pada callback terbaru mengosongkan speed live; jangan mempertahankan nilai lama sebagai angka aktual. Jika callback berhenti, tick mengubah freshness saat melewati batas. Tidak memakai render frame untuk menghitung odometer. UI tidak mengandalkan animasi untuk menyampaikan status kritis.

### 8.1 Presentation smoothing (opsional)

Default: angka speed valid ditampilkan langsung, tanpa animasi angka yang menunda informasi. Median 3 dan time-aware EMA hanya eksperimen display:

`alpha = 1 - exp(-deltaT / tau)`  
`display_t = display_prev + alpha * (speed_t - display_prev)`.

Untuk deltaT 1 s, alpha 0,3 → tau ≈ 2,8037 s; respons 90% kira-kira 2,303 tau ≈ 6,46 s. Ini terlalu lambat untuk dijadikan default live speed. Jika ingin smoothing, evaluasi tau lebih pendek dan ukur lag selain N03; jangan gunakan EMA untuk nilai stale, gap, perubahan status, peak atau average. Reset display filter pada sesi baru, loss, invalid dan reseed. Animasi metrik kecil maksimal 150 ms sesuai DESIGN bila tidak menghambat pembacaan dan reduced motion mengizinkan. Kecepatan ponsel bukan speedometer keselamatan; operasi UI hanya setelah berhenti aman.

## 9. Persistensi, recovery dan privacy

### 9.1 Checkpoint schema extension

Gunakan `trip_session` dari ARCHITECTURE, tambahkan field ringkasan yang diperlukan melalui migration resmi; bukan tabel kedua untuk sesi yang sama.

| Field | Isi |
|---|---|
| Identitas | account, trip, vehicle, source, cycle, anchor, filterVersion, generation |
| Waktu | startedAtUtc?, startElapsedNs?, checkpointElapsedNs, durationNs, boot/process continuity marker |
| Statistik | distanceAccumulatorM, peakSpeedMps?, acceptedPoints, positiveSegmentCount |
| Kualitas | closedGapNs, openGapStartNs?, lastQualifiedElapsedNs?, counters, review flags |
| State | WAITING_FIX/RECORDING/FINALIZING/INTERRUPTED/REVIEW_REQUIRED/terminal, checkpoint schema version |

Koordinat patokan, jendela classifier, raw sample dan rute lengkap tidak ada dalam checkpoint MVP. Waktu lastQualified dipersistenkan untuk menghitung tail gap sampai checkpoint tanpa posisi. Persist atomik dan gunakan snapshot monotonic revision agar write lama tidak menimpa checkpoint baru. Simpan interval setiap target 5 s, saat first fix, continuity break, transisi review dan stop. Jangan menyimpan token, permission dump, atau lokasi dalam log, crash report, backup dan payload. Backup hanya histori bisnis sesuai PRD.

### 9.2 Recovery matrix

| Kejadian | Hasil |
|---|---|
| Rotate/back | Service yang sama; jarak dan timer tidak direset |
| Internet mati | Tidak menghentikan GPS, final lokal tetap tersedia |
| Process death / reboot | Baca checkpoint, mark interrupted; durasi sampai checkpoint terakhir saja, tidak menjumlah downtime |
| Mati saat WAITING_FIX | Tidak ada perjalanan positif; boleh discard |
| Mati saat FINALIZING sebelum transaksi commit | Review checkpoint; tidak membuat otomatis event baru |
| Mati setelah final transaction commit | `trip_local` dan outbox sudah ada; pulihkan completed, tidak finalisasi lagi |
| Disk penuh / I/O error | Hentikan dengan pesan recovery; jangan menampilkan sukses, jangan menghapus checkpoint terakhir yang baik |
| Restore/import saat ada sesi aktif | Tahan operasi sesuai gate PRD; tidak merekonstruksi raw GPS |

Sesi terputus tidak dilanjutkan dengan patokan lama. Bila pengguna memilih merekam lagi, buat sesi baru setelah menyelesaikan review sesi lama. Pada recovery, hitung tail gap hanya sampai checkpoint, bukan waktu aplikasi dibuka. Bila ada bagian valid, quality PARTIAL; jika tidak ada segmen valid, INVALID. Jelaskan bahwa data sejak checkpoint terakhir mungkin hilang. Target 5 s bukan jaminan maksimum kehilangan ketika I/O lambat atau proses dihentikan sebelum commit.

### 9.3 Atomic finalization

1. Freeze ringkasan dan metadata policy pada finalizing. Hitung quality.
2. INVALID → terminal discarded dengan alasan; tidak membuat outbox. PARTIAL → simpan ringkasan review, tidak eligible sampai persetujuan. GOOD → jalur complete.
3. Dalam satu transaksi Room: insert `trip_local` unique trip ID, canonical payload, `outbox`, update session state COMPLETED, dan data yang diperlukan oleh proyeksi. Untuk partial gunakan transaksi yang sama hanya saat pengguna menerima bagian valid.
4. Setelah commit, UI membaca proyeksi lokal; pengingat sementara dapat muncul jika ambang tercapai. Session aktif/REVIEW_REQUIRED tidak menambah estimate perangkat.
5. Worker sinkronisasi mengikuti ARCHITECTURE; event/key dan payload immutable setelah pengiriman pertama. Jika commit respons hilang, reconcile membership, tidak menambah dua kali.

## 10. Odometer, jadwal servis dan batas server

### 10.1 Domain formula

`estimate_synced_m = latest_panel_anchor_m + sum(accepted_trip_m not covered by anchor)`.

`estimate_device_m = estimate_synced_m + sum(eligible_pending_trip_m not covered by snapshot)`.

`remaining_m = due_m - estimate` jika jadwal jarak tersedia. Sesi aktif bukan eligible pending. Perjalanan konflik atau rejected tidak otomatis ditambahkan. Jadwal waktu dan jarak mengikuti PRD B04–B05: OR (yang tercapai dulu), satu reminder per cycle, tanda dibaca tidak menutup. Draf servis offline tidak mereset siklus resmi. Koreksi panel tanpa servis tidak mengubah target, dan perjalanan lama yang mungkin tercakup anchor tidak diterima diam-diam.

| Tahap | Resmi | Lokal | Reminder |
|---|---:|---:|---|
| Awal, target 1.000 km | 998 km | 998 km | Belum |
| Sesi aktif telah mengukur 2 km | 998 km | 998 km | Sesi terpisah |
| Selesai GOOD offline | 998 km | 1.000 km | Sementara |
| Server commit, respons hilang | Belum diketahui perangkat | 1.000 km | Sementara sampai reconcile |
| Snapshot dan membership diterima | 1.000 km | 1.000 km | Resmi, tanpa alert kedua |
| Servis dikonfirmasi pada 1.000 km; interval 100 km | 1.000 km | 1.000 km | Siklus lama ditutup, target baru 1.100 km |

Contoh interval 100 km adalah fixture, bukan rekomendasi bengkel. Nilai panel aktual berasal dari input pemilik; aplikasi tidak menjamin ekuivalen dengan odometer fisik.

### 10.2 Ringkasan API canonical

Ikuti envelope, route, header dan dedup di ARCHITECTURE §8. Berikut bagian trip payload (identitas contoh sintetis):

```json
{
  "trip_id": "5264cfe6-7977-46b7-b9c6-18ff3fe48040",
  "source_id": "99d93358-b5a4-47df-bec4-8be897e32a52",
  "cycle_id": "c3a76da2-84ea-4c92-9bd0-380df62b4511",
  "anchor_id": "36a3e09d-076c-4599-9cf4-f85f9b681c73",
  "started_at": "2026-12-14T01:00:00Z",
  "ended_at": "2026-12-14T01:03:00Z",
  "duration_s": 180,
  "distance_m": 2000,
  "peak_kmh": 48,
  "accepted_points": 181,
  "gap_s": 0,
  "quality": "GOOD",
  "filter_version": "gps-1"
}
```

Tidak menambah field raw coordinates, raw route, device secret, owner_id, atau per-frame data. Nama field canonical mengikuti ARCHITECTURE; bila perlu field tambahan seperti quality reason, buat revisi OpenAPI/ADR sebelum digunakan, jangan menyisipkan metadata nonkontrak. Local review flags tidak otomatis dikirim.

### 10.3 Server validation baseline (usulan untuk dikunci bersama API)

| Constraint | Nilai awal | Tindakan |
|---|---|---|
| `duration_s` | integer 1..86.400 (24 jam) | 422; client harus menutup pada batas untuk mencegah sesi runaway |
| `distance_m` | integer 1..2.000.000 (2.000 km) | 422; ceiling bisnis MVP, bukan batas fisik universal |
| `accepted_points` | integer 2..172.801 | 422; ceiling berdasarkan 2 Hz + seed, bukan bukti rate sensor |
| `gap_s` | integer 0..duration_s | 422 |
| `peak_kmh` | null atau finite 0..252, maksimal 2 desimal | 422 |
| `quality` | `GOOD` / `PARTIAL` | INVALID ditolak |
| `filter_version` | allowlist versi yang telah diuji | Versi tidak dikenal ditolak/ditahan untuk update, bukan dipercaya |
| `ended_at` vs `started_at` | durasi positif, selisih terhadap duration_s < 2 s | 422; toleransi kuantisasi timestamp |
| End UTC masa depan | maksimum server now + 5 menit | Konflik/422 sesuai OpenAPI; offline historis tidak ditolak hanya karena usia |
| Rata-rata fisik | `distance_m <= 70 * (duration_s + 1) + 1` | 422; toleransi round durasi/jarak 1 s/1 m |
| Estimasi kendaraan total | <= 10^10 m sesuai ARCHITECTURE | 422 / transaksi rollback |

Ceiling sesi adalah keputusan baru, konservatif, bukan batas Android. Untuk mencapai 24 jam, service finalisasi otomatis karena batas teknis, dengan pesan yang jelas saat aman; jika tidak memungkinkan, mark interrupted/review, jangan diam-diam menghapus jarak. Jika jarak melewati ceiling, jangan clamp payload seolah sah: hentikan perekaman dan review bagian durable yang berada dalam batas, tanpa memotong data secara tersembunyi. UI boleh memperingatkan sebelum limit. Jika format `accepted_points` memakai batas berbeda karena profil sampling lain, ubah filter policy registry dan schema secara konsisten. Rate gate client dapat membatasi sampel terproses per 500 ms, tetapi jangan menganggap FLP menjamin batas; ceiling bukan alat attestation.

Pemeriksaan kualitas di server: `GOOD` tidak boleh mengklaim gap lebih dari 10% dengan toleransi rounding; gunakan `gap_s > 0.1 * (duration_s + 1) + 1` sebagai penolakan konservatif. Jangan menganggap `PARTIAL` selalu memiliki gap >10% (bisa interrupted/mock flag lokal). Peak provider boleh lebih rendah dari average akibat coverage speed yang terbatas; jangan menolak trip hanya dari hubungan peak/average tanpa bukti. Durasi dan jarak dari klien tidak terpercaya; aturan tersebut hanya menolak bentuk dan kombinasi yang jelas tidak masuk akal.

Semua endpoint wajib JWT, role terbatas, ownership, source/cycle/anchor, overlap waktu dan idempotency. Cek event/key identik sebelum konflik versi yang terjadi setelah commit, lalu lock kendaraan dan recheck. Waktu server bukan sumber durasi GPS. Pemilik sah tetap bisa mengirim ringkasan palsu yang masuk akal; jangan menjanjikan pencegahan mutlak. Mock flag dapat dilewati pada klien yang dimodifikasi. APK signing, integrity signal opsional, rate limit, dan server-side authorization mengurangi risiko tetapi tidak membuktikan lintasan. SECURITY.md akan merinci kontrol tersebut.

## 11. Eksperimen algoritma lanjutan (tidak aktif di MVP)

| Metode | Kelebihan | Risiko / gate |
|---|---|---|
| GeographicLib ellipsoid | Geodesic lebih presisi dan konsisten di kasus geometri sulit | Uji library, lisensi, ukuran APK dan adapter; bukan solusi noise GNSS |
| Median speed | Tahan outlier tunggal | Lag, menghapus peak; display-only kecuali kontrak baru |
| EMA time-aware | Mengurangi jitter tampilan | Lag; reset pada invalid/gap; tidak masuk ledger |
| Kalman state posisi/velocity | Menggunakan model gerak dan ketidakpastian | Tuning covariance salah bisa membuat lintasan palsu; tidak memprediksi jarak selama loss |
| Map matching | Menyesuaikan posisi terhadap ruas jalan | Salah jalan paralel/underpass, data peta dan biaya; tidak untuk odometer MVP |
| IMU / dead reckoning | Potensi bantuan saat tunnel | Drift integrasi, orientasi ponsel, kalibrasi, privasi; tidak mengisi gap tanpa bukti |

Jika Kalman dievaluasi, gunakan sistem koordinat lokal ENU dengan state `[x,y,vx,vy]`, transisi constant velocity `F(dt)`, covariance proses `Q(dt)` yang diturunkan dari noise akselerasi, observasi posisi `H`, dan `R` dari estimasi error yang dikalibrasi. Gunakan innovation gating, covariance positif, dan reset pada gap. Rumus standar `x_pred=F x`, `P_pred=F P Fᵀ+Q`, `K=P_pred Hᵀ(HP_pred Hᵀ+R)⁻¹`, `x=x_pred+K(z-Hx_pred)`. Ini hanya arah eksperimen; **jangan** memilih Q/R secara arbitrer atau mengintegrasikan posisi hasil prediksi sebagai jarak resmi. Validasi bias, corner cutting, stop-go dan latensi. Filter yang membuat grafik terlihat halus tetapi memperburuk galat tidak boleh digunakan. Bandingkan dengan baseline `gps-1` pada replay yang sama dan pengujian fisik terpisah.

## 12. Test fixtures dan quality gates

Fixture merupakan data sintetis, bukan bukti tracking lapangan. Gunakan Kotlin JVM tests untuk reducer dengan fake monotonic clock dan fake geodesic distance; integration test Android untuk adapter WGS84 dan service; database test untuk transaksi. Raw fixture lokasi dibuat sintetis, bukan rekaman rumah/user. CI menggunakan dependency test yang sudah dipilih, tidak memerlukan API berbayar.

| ID | Skenario | Hasil wajib | PRD |
|---|---|---|---|
| TE01 | Cached fix 8 s, lalu fix baru | Fix lama ditolak, durasi baru mulai pada fix layak | U10 |
| TE02 | Akurasi 25 m / 25,01 m | Tepat batas diterima, lebih ditolak | U12 |
| TE03 | Duplikat timestamp, mundur, masa depan | Tidak menambah jarak/peak atau menggeser anchor | U12 |
| TE04 | NaN, infinity, latitude 91 | Ditolak tanpa mutasi | U12/U53 |
| TE05 | Segmen 71 m dalam 1 s | Ditolak; anchor baik tetap | U12 |
| TE06 | Segmen tepat 70 m / 1 s | Lolos gate speed; masih mengikuti classifier | U12 |
| TE07 | 3 titik diam, speed 0,2 m/s, spread dalam uncertainty | STATIONARY, tidak menjumlah jitter | N07 |
| TE08 | Keluar diam, 2 speed valid ≥1,5 | Seed pada titik konfirmasi; tanpa backfill | N06 |
| TE09 | Low-speed stop-go, titik di bawah deadband | Tidak hitung ganda, akumulasi net saat layak; ukur bias | N06 |
| TE10 | Fix detik 35 → 51 dalam trip 120 s | Gap 16 s = 13,33%; partial; tidak menambah garis penghubung | U13 |
| TE11 | Gap persis 10 s tanpa explicit loss | Tidak otomatis putus karena threshold >10; gate lainnya berlaku | U13 |
| TE12 | Gap 12 s/120 s | Tepat 10%; tidak partial karena rasio saja | U13 |
| TE13 | Provider loss lalu mock lalu fix baru | Union gap, reset seed, review wajib; tidak double count | U53 |
| TE14 | Speed null sepanjang 2 km/180 s | Average 40, peak null | U14 |
| TE15 | Speed valid 48 km/jam, lalu invalid/outlier | Peak tetap 48, live “—” ketika invalid | U14/U49 |
| TE16 | Stop 30 s setelah terakhir fix | Tail gap 30 s; tidak menambah jarak | U13 |
| TE17 | 10 segmen 0,49 m yang telah lolos filter | D=4,9 m → final 5 m, bukan 0 | B01 |
| TE18 | Start tanpa fix lalu stop | Invalid/discard, tidak membuat outbox | U10/U15 |
| TE19 | Rotasi dan dua Start | Satu subscription dan trip ID | U08/U35 |
| TE20 | Double stop + callback late | Satu final, callback setelah cutoff diabaikan | U17/U35 |
| TE21 | Crash sebelum checkpoint berikut | Review checkpoint lama, tidak mengisi jarak hilang | U15/N09 |
| TE22 | Crash setelah transaksi final commit | Completed dan satu outbox dipulihkan | U16/U21 |
| TE23 | Wall clock mundur 1 jam | Durasi tetap monoton; UTC dari anchor, flag bila perlu | U15 |
| TE24 | Reboot lalu fix baru | Tidak menyambung sesi lama; review dan sesi baru | U15 |
| TE25 | GPS-only offline, trip 2 km dari 998 | Proyeksi 1.000, reminder sementara, cloud tetap 998 | U16 |
| TE26 | Retry 5 kali setelah server commit | Satu event, odometer 1.000, satu reminder | U17/U40 |
| TE27 | 1.999 m lalu 1 m terhadap target sisa 2.000 m | Sisa 1 m kemudian jatuh tempo | U24 |
| TE28 | 50 km dalam 10 s | 18.000 km/jam, server 422, tanpa mutasi | U22/U53 |
| TE29 | Mock location flagged pada release | Segmen ditahan, review bila ada bagian sah | U53 |
| TE30 | Account switch saat callback tertunda | Callback lama tidak mengubah DB akun baru | U43 |
| TE31 | Reduced motion, speed update/stale | Statistik dan jarak identik; tanpa flicker | U49 |
| TE32 | Disk failure / queue overflow | Error/review terlihat; tidak klaim sukses atau menghubungkan gap | N09 |
| TE33 | Antimeridian, koordinat sama, near pole | Geodesic finite, simetris dalam toleransi, zero untuk titik sama | B01 |
| TE34 | Rounding duration, ratio di batas, max API payload | Client/server sama-sama menerima nilai sah dan menolak nilai invalid | U22 |
| TE35 | Sampling profile change | Satu provider aktif, generation lama ditolak, tidak reset durasi | N06/N07 |

Property tests: untuk event stream yang sama, hasil reducer sama; jarak tidak turun selama sesi aktif kecuali discard/review yang jelas; segment contribution ≥0; peak nondecreasing selama satu sesi setelah nilai pertama; `0 <= gapNs <= durationNs`; round hanya di final; stale/invalid tidak mengubah accumulator; event setelah stop tidak berpengaruh; UI transform tidak mengubah payload; finalization paling banyak satu efek. Gunakan seed RNG yang direkam dan limit ukuran fixture. Tidak memasukkan koordinat riil ke CI.

### 12.1 Fixture numerik minimum

| Input | Ekspektasi |
|---|---|
| 2.000 m; 180 s | 40 km/jam |
| 50.000 m; 10 s | 18.000 km/jam; melampaui ceiling plausibility |
| 16 s gap; 120 s durasi | 13,333...%; review |
| 12 s gap; 120 s durasi | 10%; tidak review berdasarkan rasio saja |
| 0,49 m × 10 | 4,9 m → 5 m |
| Titik (0°,0°) → (0°,0,001°) | WGS84 sekitar 111,31949 m; tolerance adapter awal ±0,10 m |
| Titik (0°,179,999°) → (0°,-179,999°) | WGS84 sekitar 222,63898 m; tolerance ±0,20 m |
| alpha=0,3, dt=1 s | tau≈2,8037 s; response 90%≈6,46 s |

Fixture koordinat menguji distance adapter secara terpisah, bukan mengharapkan engine menerima segmen 111 m dalam satu detik. Test reducer memakai durasi/accuracy/speed yang sesuai. Jangan mengubah filter hanya agar fixture jarak geodesic lulus.

## 13. Benchmark lapangan dan protokol evaluasi

Target penerimaan tetap N01–N09 dalam PRD. Pengujian berikut belum dilakukan; dokumentasikan hasil apa adanya. Gunakan perangkat milik tim, build release/profileable, versi OS/GMS, model kendaraan, posisi ponsel dan kondisi jalan. Penguji tidak mengoperasikan ponsel ketika kendaraan bergerak. Jika tidak memungkinkan uji aman di jalan, gunakan pengemudi terpisah dan operator yang tidak mengganggu pengemudi, atau lintasan terkendali.

### 13.1 Matriks pengujian

| Kondisi | Tujuan | Prosedur minimum |
|---|---|---|
| Ruang terbuka | TTFF dan akurasi referensi | 30 kali start per kondisi cold/warm; catat timeout, bukan menghapusnya |
| Rute motor | Akurasi dan getaran | ≥5 perjalanan masing-masing ≥10 km per kondisi/profil |
| Rute mobil | Akurasi dalam kabin | ≥5 perjalanan masing-masing ≥10 km per kondisi/profil |
| Stop-go dan lampu merah | Drift diam / kehilangan jarak awal | Rute acuan dengan beberapa stop yang aman; log durasi dan galat total |
| Urban canyon / terowongan | Gap dan reacquisition | Tandai coverage dan gap; jangan mengisi jarak dengan routing |
| Diam di ruang terbuka | Drift | 10 menit; target ≤30 m; beberapa pengulangan |
| Layar terkunci | Keandalan foreground service | 15 menit awal + sesi 60 menit baterai; tidak memaksa interaksi |
| Luring / airplane mode jika GPS tetap tersedia | Independensi dari API | Rekam, final lokal, nyalakan kembali jaringan dan uji reconcile |
| Battery saver / OEM | Degradasi yang jujur | Uji permission, service loss dan checkpoint; laporkan interupsi |

Minimum N06: 100 km per kondisi/profil untuk dua jenis kendaraan. Membandingkan 1 s dan 2 s dengan protokol penuh memerlukan setidaknya 200 km per kondisi. Jangan mengurangi sampel diam-diam untuk mengejar jadwal. Jika hanya satu jenis kendaraan atau kondisi yang bisa diuji, tandai coverage parsial dan jangan mengklaim target umum tercapai. Tidak perlu sengaja memasuki situasi berkendara berisiko untuk menguji outlier; gunakan fixture untuk kejadian ekstrem.

### 13.2 Ground truth dan ukuran galat

Gunakan panjang lintasan terukur independen, atau selisih panel kendaraan dengan resolusi tercatat. Panel juga dapat mempunyai galat; hasil perbandingan terhadap panel bukan kebenaran absolut. Jangan memakai hasil tracking dari provider yang sama sebagai satu-satunya ground truth. Catat awal dan akhir panel ketika kendaraan berhenti. Rute harus cukup panjang agar resolusi panel tidak mendominasi galat; bila panel memiliki increment 100 m, ketidakpastian kuantisasi selisih dapat mencapai sekitar 100 m dengan asumsi round-nearest masing-masing pembacaan.

```text
signed_error_pct = 100 * (app_m - ref_m) / ref_m
absolute_error_pct = abs(signed_error_pct)
MAE_m = sum(abs(app_m - ref_m)) / n
bias_pct = sum(signed_error_pct) / n
coverage_proxy = 1 - gapNs / durationNs
```

`ref_m > 0` wajib untuk galat relatif; uji diam menggunakan meter drift, bukan persen. Laporkan median absolute error, bias bertanda, nilai maksimum, distribusi per kondisi, gap dan jumlah sesi PARTIAL/INVALID. Coverage proxy adalah kontinuitas lokasi, bukan persentase jarak benar. Jangan menyatukan hasil indoor, open sky, urban canyon dan kondisi yang berbeda menjadi satu angka tanpa breakdown. Untuk N06, target median galat ≤5% per jenis kendaraan; tampilkan juga kasus yang gagal dan apakah filter cenderung overcount atau undercount. Perjalanan yang INVALID dilaporkan sebagai kegagalan recording, bukan dihapus dari ringkasan coverage.

### 13.3 Latency dan rendering

| Metrik | Definisi | Target PRD |
|---|---|---|
| N01 button response | Sentuh Mulai → frame status Mencari lokasi | p95 ≤100 ms; 30 percobaan/perangkat |
| N02 time to valid fix | Start request → fix yang benar-benar lolos gate | median ≤5 s, p95 ≤15 s di ruang terbuka; timeout tetap dicatat |
| N03 callback-to-frame | Callback fix yang layak → frame pertama yang memuat pembaruan | p95 ≤250 ms; ≥300 sampel; usia sensor dilaporkan terpisah |
| N04 frame overrun | Macrobenchmark FrameTimingMetric (Android 12+) | p95 ≤0 ms; p99 dilaporkan, target tambahan jank <1% |
| N09 recovery | Final commit durable; checkpoint sejak proses mati | Interval target 5 s, uji loss aktual dan error disk |

Gunakan Perfetto trace marker tanpa koordinat/token untuk `sampleReceived`, `reducerApplied`, `statePublished`, `frameRendered`. Jangan menganggap `StateFlow.emit` adalah frame yang sudah terlihat. Ukur latency pada build release/profileable; instrumentation debug tidak mewakili pengguna. Gunakan percentile nearest-rank `sorted[ceil(p*n)-1]` dan jelaskan unit/ukuran sampel. Pisahkan TTFF, sensor age, queue delay, reducer cost, publish delay dan rendering; API latency tidak termasuk N03. Pada UI 60 Hz frame budget ≈16,67 ms; 120 Hz ≈8,33 ms, tetapi tidak memaksa refresh rate. Uji 10 iterasi skenario utama dengan kondisi sebanding, laporkan thermal throttling.

### 13.4 Baterai

N07: tambahan konsumsi tracking ≤5 poin persentase per jam dibanding kontrol, bukan konsumsi total maksimal 5%. Siapkan tiga pasang sesi 60 menit per perangkat, dengan kondisi jaringan, layar, suhu, posisi ponsel, aplikasi background dan rute/gerak yang sebanding; rotasi urutan kontrol/tracking agar bias suhu dan waktu berkurang. Jangan mengisi daya selama pengukuran. Catat persentase awal/akhir, level battery saver, thermal status dan gangguan; resolusi indikator baterai dapat membatasi kesimpulan. Gunakan Batterystats/Perfetto untuk atribusi bila tersedia. Untuk satu pasangan:

`extra_pp_per_hour = (start_tracking_pct - end_tracking_pct) / hours_tracking - (start_control_pct - end_control_pct) / hours_control`.

Sajikan semua pasangan, median dan range. Contoh sintetis: tracking turun 8 poin, kontrol 4 poin selama satu jam → tambahan 4 poin/jam. Jangan menyebutnya penghematan baterai nyata sebelum diukur. N07 mencakup drift diam dan tambahan konsumsi; keduanya harus dinilai. Jika waktu terbatas, laporkan belum diuji; jangan mengganti dengan pengukuran emulator.

### 13.5 Format hasil dan keputusan tuning

Simpan hasil di `evidence/tracking/` atau lokasi evidence resmi repo, tanpa koordinat pengguna, dengan CSV berisi: `run_id,device,os,build,filter_version,vehicle_type,condition,requested_interval_ms,reference_m,distance_m,duration_s,gap_s,quality,signed_error_pct,absolute_error_pct,accepted_points,rejected_points,ttff_ms,callback_frame_p95_ms,battery_start_pct,battery_end_pct,notes`.

Gunakan ID run sintetis dan tidak memasukkan lokasi rumah, token, nomor kendaraan, nama akun. Simpan hasil agregat, trace yang sudah disanitasi, dan identitas commit. Data uji dihapus sesuai kebijakan PRD. Rekam parameter sebelum run; jika berubah, hasil menjadi profil baru. Untuk memilih filter, prioritaskan integritas dan drift, kemudian galat jarak/coverage, lalu respons dan konsumsi. Jangan mengoptimasi satu metrik dengan memalsukan yang lain. Profil adaptif hanya diaktifkan jika tidak menurunkan kualitas di luar target dan manfaat baterai terukur. Perubahan threshold diberi versi baru, fixture regression dan ADR; perjalanan lama tidak dihitung ulang.

## 14. Strategi open-source dan biaya

| Referensi | Gunakan untuk | Batas |
|---|---|---|
| [Vectura Garage](https://github.com/fearmikey/Vectura-Garage) | Kandidat base, vehicle/maintenance dan tracking yang perlu diaudit | Jangan langsung memakai engine bila kontraknya berbeda; build, license dan permission gate |
| [Traccar Client SDK](https://github.com/traccar/traccar-client-sdk) | Referensi location service, lifecycle dan retry | Audit SDK/API, versi dan network behavior; jangan upload koordinat atau menambah engine kedua |
| [OpenTracks](https://codeberg.org/OpenTracksApp/OpenTracks) | Referensi distance/statistics, recorder dan pengujian | Audit lisensi file yang digunakan, kompatibilitas dan definisi moving time |
| [Now in Android](https://github.com/android/nowinandroid) | State, lifecycle, modularisasi, testing | Bukan aplikasi tracking yang siap dipakai |
| [GPSLogger](https://github.com/mendhak/gpslogger) / [Colota](https://github.com/dietrichmax/colota) | Studi battery/foreground recording dan adaptive sampling | Referensi perilaku; jangan copy kode tanpa review lisensi copyleft dan atribusi |

Baseline memilih adapter platform dan pure Kotlin; tidak perlu memasang semua repo/SDK. Jika reuse kandidat menghemat kerja dan lulus fixture, ganti implementasi adapter/domain sesuai kontrak tanpa menjalankan dua mesin sekaligus. Rekam upstream URL, commit, license, file asal, perubahan, serta hasil audit pada REFERENCES.md. Belum ada integrasi upstream yang dikompilasi atau diverifikasi dalam penyusunan dokumen ini. Dependency baru harus stabil, tidak mengirim telemetry/lokasi tersembunyi, tidak menambah layanan berbayar, dan punya alasan terhadap baseline.

## 15. Implementation order dan Definition of Done

1. Buat interface dan fixture numerik; implementasikan reducer tanpa Android dependency. Lulus TE01–TE18 dan properti matematika terlebih dahulu.
2. Integrasikan FLP adapter, permission, single service dan generation/cutoff; uji emulator dan perangkat fisik untuk TE19–TE24, TE29–TE30.
3. Tambahkan checkpoint dan finalization transaksi Room; validasi crash, disk failure, review dan duplicate stop. Tidak perlu cloud untuk membuktikan bagian ini.
4. Hubungkan UI menurut DESIGN; verify state lifecycle, freshness, reduced motion, callback-to-frame. Nilai resmi tetap sama dengan payload.
5. Hubungkan outbox, API dan server constraints dari ARCHITECTURE; jalankan TE25–TE28, TE34 dan integration tests lintas akun. Pastikan payload sama, uppercase enum, anchor ID, cycle ID nullable sesuai kontrak.
6. Uji motor/mobil, drift, baterai dan lock screen sesuai §13; tune hanya dengan evidence; audit keamanan dan privacy; bekukan filter version untuk rilis.

**Gate tracking:** seluruh fixture wajib lulus pada implementasi, tidak ada penggandaan jarak/pengisian gap, tidak ada raw coordinate di disk/cloud/log, proses mati bisa direview, dan pengujian perangkat fisik dilaporkan dengan target yang tercapai maupun tidak. Jika N06/N07/N09 gagal, jangan mengklaim akurasi atau keandalan produksi; perbaiki atau batasi rilis sebagai prototipe sesuai PRD. Hasil benchmark dan test aktual tidak tersedia pada saat dokumen disusun.

### 15.1 Guardrails untuk AI coding agent

- Jangan menambah algoritma AI, native Rust/JNI, sensor permission, peta atau layanan tracking ketiga hanya untuk terlihat lebih canggih.
- Jangan mengambil jarak dari UI, animasi, moving time atau posisi hasil prediksi tanpa ADR.
- Jangan menghapus gate stale/mock/accuracy/gap agar demo terlihat lebih mulus.
- Jangan melanjutkan sesi lintas process death/reboot dengan patokan lama; jangan memalsukan fixture sebagai hasil perangkat.
- Jangan memindahkan validasi kepemilikan, source/cycle, idempotency atau plausibility dari server ke klien saja.
- Jangan memperluas retensi GPS tanpa persetujuan produk dan audit privasi; jangan mencatat koordinat untuk debugging produksi.
- Jangan mengubah payload, satuan, enum, rounding atau filter version sepihak. Perubahan memerlukan regression test Android/TypeScript/PostgreSQL.
- Laporkan dependency, perubahan algoritma, bukti lulus/gagal dan keterbatasan secara eksplisit.

## 16. Referensi teknis dan status keputusan

Sumber internal: PRD V3 §6.1, §7.3–7.6, §8, §9.2, §14–16; ARCHITECTURE V3 §5.1–6.3, §7–9; DESIGN V3 UI04–UI06, §9.1; PRD V2 bagian konfigurasi GPS, filter dan recovery. Definisi state, rounding meter, scope MVP, reminder offline dan larangan raw route mengikuti sumber internal tersebut. Detail classifier, speed accuracy gate, max session dan threshold server adalah pilihan implementasi awal yang ditetapkan dalam dokumen ini; bukan angka baku industri atau hasil pengukuran.

Referensi resmi untuk kontrak API Android (diperiksa saat penyusunan):

- [Android Location](https://developer.android.com/reference/android/location/Location): monotonic timestamp, speed accuracy, mock flag, distanceBetween.
- [AndroidX LocationCompat](https://developer.android.com/reference/androidx/core/location/LocationCompat): kompatibilitas akses mock/speed metadata.
- [LocationRequest.Builder](https://developers.google.com/android/reference/com/google/android/gms/location/LocationRequest.Builder): interval, historical age dan max delay.
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types): location type dan permission.
- [Foreground service restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start): pembatasan background launch.

Referensi lanjutan untuk implementer (validasi kembali terhadap versi SDK dan dependency aktual): [Android location battery](https://developer.android.com/develop/sensors-and-location/location/battery), [SystemClock](https://developer.android.com/reference/android/os/SystemClock), [Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics), [GeographicLib Java](https://github.com/geographiclib/geographiclib-java).

| Keputusan terbuka | Cara menutup |
|---|---|
| Kelayakan base Vectura/SDK Traccar | Audit upstream, license, build, API dan data flow; fallback adapter FLP |
| Threshold akurasi, gerak lambat dan deadband | Replay sintetis dan uji stop-go/motor/mobil; ukur signed bias |
| Sampling 1 vs 2 s dan adaptive | Benchmark dengan protokol §13 |
| Speed accuracy metadata pada perangkat target | Uji availability; tidak membuat speed palsu bila tidak tersedia |
| Batas payload dan ceiling sesi | Sinkronkan OpenAPI, SQL constraints, TypeScript dan Kotlin tests |
| Performa, battery dan checkpoint loss aktual | Uji perangkat fisik, catat bukti dan kondisi |

---

**Next document:** `SECURITY.md` — threat model, API abuse defense, isolasi akun, hardening APK, pengelolaan token dan secrets, audit dependency, backup crypto dan release security gate.
