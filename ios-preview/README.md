# Pratinjau Strive untuk iPhone

Demo ini menggunakan data sintetis. Gunakan akun contoh dan hindari memasukkan informasi pribadi. Perubahan hilang saat halaman dimuat ulang.

## Siapkan aset

Dari root repositori, jalankan perintah berikut dengan Node.js setelah clone atau saat aset Android berubah.

```powershell
node ios-preview/prepare.mjs
```

Generator menyalin aset dan lisensi Android ke `web/assets/`. Pilih cara membuka demo berikut.

- **Berkas offline di laptop.** Jalankan `node ios-preview/build-offline.mjs` lalu buka `ios-preview/Strive-Offline.html`. Kedua hasil generator diabaikan oleh Git.
- **Safari di iPhone.** Sambungkan iPhone dan laptop Windows ke Wi-Fi privat yang sama. Jalankan `.\ios-preview\Buka-Strive.cmd` dan salin alamat yang dicetak ke Safari. Alamat berubah setiap sesi. Biarkan laptop aktif. Tekan Ctrl+C untuk menghentikan server atau tunggu hingga server berhenti otomatis setelah dua jam.

Server hanya melayani berkas pratinjau pada alamat IPv4 privat antarmuka Wi-Fi dengan awalan /24, port 8787. Tidak ada layanan internet atau pengubahan firewall. Jika koneksi antarperangkat diblokir, gunakan web/index.html di laptop. Versi ini memakai HTTP lokal. Jangan masukkan data pribadi.

## Coba alur aplikasi

Pilih **Play → Isi akun contoh → Masuk**. Login email, daftar email, dan Google di sini hanya simulasi lokal. Akun contoh yang sudah tersedia adalah aditya@example.invalid dengan kata sandi Strive123. Nadia Putri adalah Google contoh yang sudah terdaftar, sedangkan Bima Arya harus didaftarkan dari pemilih Google terlebih dahulu. Akun tidak dikirim ke Google, Supabase, atau server lain. Buka Pengaturan → Profil saya untuk keluar. Lonceng menampilkan notifikasi. Ketuk kartu Garasi untuk memperbesar kendaraan, lalu pilih Garasi untuk kembali. Dari Beranda, pilih kendaraan dengan panah atau geser foto. Geser area di luar foto untuk menelusuri empat tab utama. Geser pendek dan pelan untuk membatalkan. Pilih Bengkel untuk mencoba target jarak. Pengaturan menyediakan pilihan tema dan Putar ulang pembuka. Jadwal contoh hanya berlaku sampai halaman dimuat ulang. Sensor, akun Supabase, sinkronisasi, notifikasi sistem dan perekaman GPS tidak aktif. Foto, font, ikon dan atribusi berasal dari aset Strive Android. Lisensi ada di web/assets dan bisa dibuka dari Pengaturan.

## Proyek Xcode opsional

StrivePreview.xcodeproj memuat web/index.html yang dibundel melalui WKWebView dalam SwiftUI untuk iOS 16 ke atas. Jalankan langkah persiapan aset di atas sebelum membuka proyek di Xcode. Sertakan folder `web/assets/`. Tidak perlu jaringan untuk membuka salinan yang dibundel. Berkas proyek telah diperiksa sebagai plist di Windows. Build simulator dan pengujian iPhone belum dilakukan. Pemasangan ke perangkat fisik memerlukan Mac dengan Xcode, identitas tim dan penandatanganan Apple. Fitur Android belum dipindahkan ke layanan native iOS.
