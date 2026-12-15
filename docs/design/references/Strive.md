# Strive · Revisi Android 15 Desember 2026

Antarmuka pratinjau debug. Acuan visual utama adalah arsip pemilik `design test.zip`, SHA-256 `44cf7eb81204611e65bf2be1ad17e996108b0776654c691ca0182437939f8030`. Versi ini menggantikan arah visual pada catatan UI01–UI10 terdahulu. Pemilik mengonfirmasi bahwa Rumus yang dimaksud adalah Runut, lalu menyetujui penggabungan dengan Laras. Menunggu tinjauan hasil akhir oleh pemilik.

| Sumber yang diperiksa | Adaptasi Android |
|---|---|
| `design/index.html`, header dan navigasi | Identitas Strive, status koneksi simulasi, bel, empat tab dalam kapsul mengambang |
| `design/preview.css`, aturan lebar 600 dan 800 piksel | Tinta #10151C, latar #F3F6FA, warna pendukung #4B5460, siluet tombol utama bulat, jarak dan hierarki teks responsif. Tema malam adalah adaptasi lokal. Warna terpusat di StudioPalette.kt. |
| `design/preview.js`, home, fleet dan tab | Nama, estimasi, foto besar, panah dan titik, servis dan perjalanan terakhir berdampingan, tombol mulai. Kontrol bengkel dan statistik tetap mudah ditemukan. |
| Foto kendaraan · revisi 0.5 | Toyota Innova Zenix dan Yamaha NMAX 155 menggantikan foto contoh atas permintaan pemilik. Kedua foto Commons dipotong latarnya dan ditampilkan utuh dengan Fit. Kredit, sumber, izin adaptasi dan checksum di THIRD_PARTY_NOTICES.md. Hanya aset lokal untuk debug. |
| [ScreenBench](https://screenbench.dev/studio/#motion), katalog Micro-Motions di Chrome | Fokus pada respons lokal ikon dan status terpilih. Contoh Jelly dan Magnetic Button tidak disalin. Hindari perpindahan pusat ikon, pantulan, zoom, dan gerakan berulang. |
| [21st.dev](https://21st.dev/@arunachalam/components/bottom-nav-bar), referensi navigasi yang telah dicatat | Pertahankan label dan posisi tab. Pilihan diberi latar, ikon isi dan status semantik. |

Angka odometer dan kondisi GPS berubah langsung. Transisi konten 200 ms, tab 140 ms, kendaraan dan dialog 180 ms, respons tonal tombol utama 100 ms. Kontrol pengurangan gerak tersedia di Pengaturan. Durasi aktual dipengaruhi pengaturan Android. Tidak ada kode JS, Python, dependensi pustaka atau hak akses baru dari arsip visual.

Tiga sumber Kotlin milik tim dipakai untuk model, operasi odometer, dan fixture saja. Nama kendaraan serta data bengkel hanya berlaku selama simulasi. Lihat README untuk batas uji.
