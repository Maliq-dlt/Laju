# Script Demo Aplikasi Strive

## Versi revisi untuk satu presenter

**Durasi sasaran** sekitar 3 menit 30 detik.  
**Aplikasi utama** Strive.  
**Perangkat yang disarankan** Android debug untuk memperlihatkan perekaman GPS.  
**Pratinjau alternatif** `Strive-Offline.html` atau Safari iPhone untuk memperlihatkan UI, login simulasi, dan motion.

## Catatan persiapan

1. Untuk demo UI paling stabil, buka `Strive-Offline.html` sebelum merekam. Pastikan layar awal berwarna hitam dengan logo Strive dan tombol Play terlihat.
2. Demo HTML menggunakan data sintetis di memori. Login, Google, jadwal servis, notifikasi, dan perpindahan halaman dapat dicoba tanpa internet. Data pratinjau hilang ketika halaman dimuat ulang.
3. Pada demo HTML, gunakan tombol **Isi akun contoh** lalu **Masuk**. Tombol tersebut mengisi akun uji tanpa perlu membacakan email atau kata sandi di rekaman.
4. Login Google pada HTML adalah pemilih akun simulasi. Nadia Putri sudah terdaftar. Bima Arya perlu didaftarkan dahulu jika alur pendaftaran ingin ditunjukkan.
5. APK Android memakai akun Supabase privat jika URL proyek dan publishable key sudah dikonfigurasi. Tanpa konfigurasi itu, APK berhenti di layar login. Jangan menyebut login demo HTML sebagai login Supabase produksi.
6. Jangan mengklaim bahwa Safari merekam GPS. Safari hanya menampilkan pratinjau. Rekaman GPS lokal diperlihatkan pada APK Android setelah izin lokasi presisi diberikan dan pengujian dilakukan ketika kendaraan berhenti dengan aman.

## 1. Pembukaan

**Durasi** 15 detik  
**Aksi** Tampilkan layar awal tanpa menyentuh bagian lain.

**Narasi**

> Halo, saya akan mendemonstrasikan Strive. Strive membantu pengguna mencatat perjalanan mobil dan motor, memantau estimasi odometer, serta mengatur pengingat servis. Rancangan ini mengutamakan penggunaan luring, pemisahan data setiap akun dan kendaraan, serta perpindahan halaman yang tenang agar nyaman dilihat.

## 2. Play dan login

**Durasi** 30 detik  
**Aksi**

1. Tekan tombol **Play** pada layar hitam.
2. Tunggu cincin pengisian mencapai 100 persen.
3. Tunjukkan perpindahan membesar dari pusat tombol ke halaman login.
4. Tekan **Isi akun contoh**.
5. Tekan **Masuk**.

**Narasi**

> Saya mulai dari tombol Play. Cincin bergerak sampai 100 persen, lalu tombol membuka tampilan aplikasi secara perlahan dari pusat layar. Setelah itu Strive menampilkan login sebelum membuka data kendaraan. Pada pratinjau ini saya menggunakan akun contoh lokal. Akun yang belum terdaftar tetap ditolak, sedangkan pendaftaran email meminta nama, email, kata sandi dan konfirmasi kata sandi sebelum pengguna dapat masuk.

**Alur Google opsional**

> Strive juga menyediakan alur Google. Pada pratinjau web, pemilih akun ini hanya simulasi lokal. Akun yang sudah terdaftar dapat langsung masuk. Akun yang belum terdaftar diarahkan ke tombol pendaftaran terlebih dahulu. Pada APK, Google OAuth hanya aktif setelah provider dan redirect URI Supabase dikonfigurasi.

## 3. Beranda dan perpindahan kendaraan

**Durasi** 30 detik  
**Aksi**

1. Pastikan tab **Beranda** terlihat.
2. Tekan panah kanan atau geser foto secara perlahan dari Toyota Innova Zenix ke Yamaha NMAX 155.
3. Tunjukkan bahwa nama kendaraan, foto, indikator halaman dan ringkasan servis berpindah bersama.
4. Tekan **Statistik** bila ingin menampilkan ringkasan sebelum melanjutkan, lalu kembali ke Beranda.

**Narasi**

> Di Beranda, kendaraan aktif ditampilkan bersama foto, jarak tercatat, status servis berikutnya dan perjalanan terakhir. Saya geser perlahan untuk berpindah dari Toyota Innova Zenix ke Yamaha NMAX 155. Foto dan nama bergerak dalam satu alur sehingga tidak terjadi pergantian mendadak. Angka pada pratinjau web masih kosong karena tidak ada GPS di Safari. Pada Android, angka resmi berasal dari rekaman lokasi yang lolos pemeriksaan kualitas.

## 4. Garasi dan detail kendaraan

**Durasi** 30 detik  
**Aksi**

1. Buka tab **Garasi**.
2. Tekan kartu **Yamaha NMAX 155**.
3. Tunjukkan halaman detail kendaraan yang membesar dari kartu, bukan kembali ke Beranda.
4. Tekan **Garasi** pada tombol kembali.
5. Tekan kartu **Toyota Innova Zenix** dan ulangi secara singkat bila waktu memungkinkan.

**Narasi**

> Garasi memisahkan mobil dan motor dalam daftar kendaraan. Ketika kartu Yamaha NMAX 155 ditekan, kartu itu membuka detail kendaraan dengan transisi pembesaran yang mengikuti posisi kartu. Tombol kembali mengarah ke Garasi. Pola yang sama berlaku untuk Toyota Innova Zenix, sehingga setiap kendaraan memiliki ruang detail dan jadwal servisnya sendiri.

## 5. Atur jadwal servis dan notifikasi

**Durasi** 35 detik  
**Aksi**

1. Dari Garasi, pilih **Yamaha NMAX 155**.
2. Tekan **Atur jadwal servis**.
3. Pilih **1.000 km**.
4. Kembali ke tab **Beranda**.
5. Tekan ikon lonceng **Pengingat** di kanan atas.
6. Tunjukkan kartu pengingat servis, lalu tutup dengan tombol kembali atau tombol X.

**Narasi**

> Dari detail Yamaha, saya mengatur target servis 1.000 kilometer. Setelah disimpan, target tersebut muncul kembali di Beranda. Saya buka ikon lonceng untuk melihat pengingat servis. Membaca pengingat tidak menutup siklus servis. Siklus baru selesai setelah servis benar-benar dikonfirmasi melalui alur yang tersedia.

## 6. Mulai perjalanan dan penjelasan data

**Durasi** 40 detik  
**Aksi pratinjau HTML**

1. Kembali ke **Beranda**.
2. Tekan **Mulai perjalanan**.
3. Tunjukkan layar **Pratinjau perjalanan**.
4. Tekan **Kembali ke beranda**.

**Narasi pratinjau HTML**

> Pada pratinjau Safari, layar ini hanya memperlihatkan bentuk pengalaman perjalanan. GPS sengaja tidak aktif, sehingga kecepatan, jarak dan durasi tidak diisi. Untuk pengujian pengukuran nyata, gunakan APK Android.

**Aksi APK Android**

1. Pastikan perangkat berada dalam keadaan aman dan tidak sedang dikendalikan.
2. Tekan **Mulai Perjalanan** dan berikan izin lokasi presisi saat diminta.
3. Biarkan layanan foreground merekam selama pengujian lapangan.
4. Hentikan rekaman setelah kendaraan berhenti aman.
5. Buka Riwayat untuk melihat ringkasan.

**Narasi APK Android**

> Pada Android, layanan lokasi foreground mengambil sampel GPS dan menyimpan ringkasan secara lokal terlebih dahulu. Jarak bisnis disimpan dalam meter dan durasi dalam detik. Presentasi angka yang halus tidak mengubah jarak resmi, kecepatan rata-rata atau odometer. Jika internet terputus, data tetap berada di antrean lokal. Saat sinkronisasi tersedia, identitas perjalanan yang unik mencegah pengiriman ulang menambah odometer dua kali.

## 7. Riwayat dan Statistik

**Durasi** 25 detik  
**Aksi**

1. Buka tab **Riwayat**.
2. Tunjukkan daftar atau keadaan kosong sesuai platform yang sedang direkam.
3. Kembali ke Beranda.
4. Tekan **Statistik**.

**Narasi**

> Riwayat menampilkan perjalanan dan catatan servis yang tersedia untuk akun serta kendaraan aktif. Pada pratinjau HTML, keadaan awalnya kosong karena tidak ada GPS. Pada Android, ringkasan diambil dari data lokal dan hasil sinkronisasi yang berhasil. Statistik menampilkan jarak dan kecepatan rata-rata dari perjalanan yang benar-benar tercatat, bukan angka animasi.

## 8. Pengaturan, Profil dan keluar

**Durasi** 25 detik  
**Aksi**

1. Buka tab **Pengaturan**.
2. Tekan **Profil saya**.
3. Tunjukkan metode masuk, email sesi, jumlah kendaraan dan kendaraan aktif.
4. Kembali ke Pengaturan.
5. Tunjukkan pilihan tema atau **Putar ulang pembuka**.
6. Tekan **Keluar dari akun demo** hanya jika rekaman ingin ditutup dengan layar login.

**Narasi**

> Pengaturan menyediakan profil akun, pilihan tema, dan pengulangan pembuka. Profil memperlihatkan identitas sesi dan kendaraan yang dikelola. Keluar dari akun mengunci kembali halaman utama. Pada demo lokal, data contoh berada di memori dan akan hilang setelah halaman dimuat ulang. Pada Android, pengelolaan sesi mengikuti penyimpanan aman dan data lokal tetap mengikuti kebijakan akun serta antrean sinkronisasi.

## 9. Penutup

**Durasi** 15 detik  
**Narasi**

> Demikian demonstrasi Strive. Prototipe ini menunjukkan alur login, garasi, jadwal servis, pengingat, riwayat, statistik dan perekaman yang berbeda sesuai platform. Pratinjau web digunakan untuk UI dan motion secara lokal, sedangkan pengukuran GPS dilakukan pada Android. Terima kasih.

## Checklist presenter

- [ ] Layar pembuka hitam, logo Strive putih dan tombol Play terlihat.
- [ ] Cincin Play ditunggu sampai 100 persen sebelum berpindah ke login.
- [ ] Demo HTML memakai **Isi akun contoh**, bukan memasukkan data pribadi.
- [ ] Foto yang ditampilkan Toyota Innova Zenix dan Yamaha NMAX 155.
- [ ] Pergantian kendaraan dilakukan dengan geseran pendek dan pelan.
- [ ] Detail kendaraan dibuka dari kartu Garasi dan kembali ke Garasi.
- [ ] Target servis 1.000 km ditampilkan pada Beranda dan Notifikasi.
- [ ] Batasan GPS Safari disebutkan dengan jelas.
- [ ] Pengukuran nyata hanya diklaim untuk APK Android yang diberi izin lokasi.
- [ ] Tidak ada klaim bahwa login Google HTML terhubung ke Google.
- [ ] Tidak ada email, kata sandi, token, koordinat mentah atau data pribadi yang dibacakan.
