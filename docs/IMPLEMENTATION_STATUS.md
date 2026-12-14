# LAJU — Implementation Status & Frontend Handoff Checklist

**Diperbarui:** 14 Desember 2026 · **Commit dasar:** `1a96fc9` (+ perbaikan audit)
**Status keseluruhan:** **PROTOTYPE.** Backend cloud (R3) sudah berjalan dan teruji lokal. Sisi Android baru berupa kontrak dan wadah. GATE-0 sampai GATE-5 belum lulus.

Legenda: `[x]` selesai dan ada bukti · `[~]` sebagian · `[ ]` belum. Penanda **FE** = tugas tim frontend, **BE** = tugas backend/pemilik.

## 1. Bukti verifikasi yang benar-benar dijalankan

| Perintah | Lingkungan | Hasil |
|---|---|---|
| `check.ps1` (deno fmt, lint, check, `deno task test`) | Docker lokal: PostgreSQL 17, GoTrue, PostgREST (image di-pin digest) | **PASS** — 2 suite, 19 langkah, 0 gagal |
| `check.ps1 -Android` (`assembleDebug lintDebug testDebugUnitTest`, dependency verification strict) | JDK Android Studio, SDK API 37 lokal | Build dan lint PASS. `testDebugUnitTest` PASS **tanpa satu pun tes** (lihat §6) |
| `gitleaks git .` | Riwayat git lokal | Tidak ada kebocoran |

Belum dijalankan: perangkat fisik, Supabase hosted, MobSF/ZAP, benchmark.

## 2. Backend Supabase (`supabase/`) — R3

- [x] Skema privat `laju_private`, composite FK, constraint bisnis (meter integer, plausibilitas trip, mode jadwal)
- [x] RLS + `FORCE RLS` di semua tabel; role `laju_runtime` tanpa DELETE, tanpa BYPASSRLS
- [x] Identitas owner per transaksi (`set_config('laju.owner_id', …, true)`); uji pool reuse A → B → tanpa konteks
- [x] Verifikasi JWT ES256 via JWKS + cek sesi online ke GoTrue `/user` (token yang sudah logout ditolak)
- [x] Registrasi tertutup (ST01); akun dibuat oleh operator
- [x] Idempotency-Key + identitas event: retry 5× tidak menggandakan meter; payload beda = 409
- [x] Trip: cek source aktif, anchor, cycle, overlap, batas kecepatan 70 m/s, aturan gap GOOD/PARTIAL
- [x] Pengingat: satu per siklus (jarak/waktu digabung), "dibaca" ≠ "selesai"
- [x] Servis: tutup siklus sekali, target berikutnya, tolak tanggal mundur/masa depan
- [x] Koreksi panel: alasan wajib, tolak panel di bawah anchor fisik, histori trip tidak diubah
- [x] Reconcile berbasis identitas event (REPEATABLE READ)
- [x] Reauth sekali pakai, terikat sesi dan aksi (ADR-0001) untuk transfer source dan hapus akun
- [x] Kuota atomik di DB per kelas endpoint (429 + Retry-After)
- [x] Validasi ketat: field tak dikenal ditolak, batas ukuran body (413), envelope error standar
- [x] Log operasional tanpa token/PII/koordinat
- [x] Kontrak `contracts/openapi.yaml` (19 operasi) + fixture `contracts/fixtures/maintenance.json`
- [~] **Hapus akun:** API hanya mencatat `PENDING` dan mengunci akun. **BE:** belum ada proses purge yang mengubah status ke `DATA_PURGED`/`CONFIRMED` (runbook OPERATIONS belum diterapkan)
- [ ] **BE:** deploy ke Supabase hosted, provisioning `laju_runtime`, uji pool hosted (butuh izin pemilik)
- [ ] **BE:** jadwal `cleanup_expired_operational_rows` (fungsi sudah ada, penjadwalnya belum)
- [ ] **BE:** CI GitHub Actions (R0.4) belum ada

## 3. Android core (`android/app/src/main/java/id/laju/`)

- [x] `core.model` — model domain murni (tanpa Android/HTTP)
- [x] `core.domain.OdometerMath` — rumus PRD §8 (B01, B03–B06, bulan kalender, plausibilitas, format "1 m lagi")
- [x] `core.domain.Repositories` — kontrak `VehicleRepository`, `TripRepository`, `SyncCoordinator`
- [x] `core.network.LajuApiClient` — client HTTPS-only, tanpa redirect, Idempotency-Key, pemetaan error
- [x] Manifest aman: `allowBackup=false`, cleartext dilarang, hanya izin INTERNET
- [x] `core.designsystem.LajuTokens` dan `feature.UiStates` (kontrak state, fixture sintetis)
- [~] Client baru mencakup sebagian endpoint: me, vehicles, trips, reminders, services, adjustments, reconcile, status hapus akun. **Belum:** create vehicle, schedule, service, adjustment, source transfer, reauth, reminder read/evaluate, request deletion
- [~] Pagination: parameter `cursor` ada, tetapi `next_cursor` dari server belum dikembalikan ke pemanggil
- [ ] **Room + outbox lokal (R1.2)** — belum ada. Aplikasi belum bisa offline-first
- [ ] **WorkManager sync (R3.5)** — belum ada
- [ ] **Tracking GPS `gps-1` + foreground service + checkpoint (R2.1–R2.3)** — belum ada sama sekali
- [ ] Session vault/Keystore, login, logout (R1.5) — belum ada; `accessTokenProvider` masih harus disuplai
- [ ] Backup terenkripsi, ekspor JSON/CSV, restore (R4.4–R4.5) — belum ada

## 4. Status fitur PRD (F01–F15)

| ID | Fitur | Backend | Android | Catatan |
|---|---|---|---|---|
| F01 | Akun & identitas | [x] | [ ] | UI login, vault sesi, isolasi cache per akun |
| F02 | Garasi | [x] | [~] | Client: list/get saja |
| F03 | Persiapan perjalanan | — | [ ] | Pilih kendaraan, cek izin/GPS, kunci sesi |
| F04 | Tracking offline | — | [ ] | Engine `gps-1` belum dibuat |
| F05 | Pemulihan sesi | — | [ ] | Checkpoint 5 s, review sesi terputus |
| F06 | Sinkronisasi aman | [x] | [ ] | Outbox + WorkManager |
| F07 | Pengingat | [x] | [~] | Pengingat provisional offline belum ada |
| F08 | Pencatatan servis | [x] | [ ] | Draf offline + commit |
| F09 | Riwayat | [x] | [~] | Client list ada, layar belum |
| F10 | Privasi & kontrol | [x] | [~] | Manifest aman; sensor/izin belum ada |
| F11 | Koreksi odometer | [x] | [ ] | |
| F12 | Portabilitas & recovery | — | [ ] | `LAJU-BACKUP-1` |
| F13 | Kelola akun/data | [~] | [ ] | Purge server belum ada |
| F14 | Preferensi tampilan | — | [~] | Token light/dark ada; Compose, TalkBack, text scaling belum |
| F15 | Statistik/Inggris (P1) | — | [ ] | Setelah P0 |

## 5. Checklist tim frontend (urut sesuai ROADMAP)

Baca dulu: `docs/DESIGN.md` (token, UI01–UI10, UX01–UX20), `contracts/openapi.yaml`, `feature/UiStates.kt`.

1. [ ] **Keputusan pemilik dulu:** setujui dependensi (Compose, Hilt, Room, Ktor/OkHttp, kotlinx.serialization, coroutines, JUnit) lalu perbarui `gradle.lockfile` + `verification-metadata.xml`. Build memakai verifikasi strict, jadi library baru akan gagal tanpa langkah ini. Lihat C09/C10 di `CONFLICT_RESOLUTION.md`
2. [ ] R1.6 — Ganti `MainActivity` (Views) dengan Compose + tema System/Light/Dark dari `LajuTokens`; font Manrope/Inter bundled; ikon Phosphor resmi
3. [ ] R1.2 — Room per akun + outbox transaksional; ubah repository jadi `suspend`/`Flow`; Room jadi sumber kebenaran UI
4. [ ] R1.3–R1.4 — Garasi, dashboard (resmi vs lokal), riwayat, form servis/koreksi sebagai draf
5. [ ] R1.5 — Login, vault sesi (Keystore), logout dengan kontrol antrean
6. [ ] R2.4 — Layar rekam: tunggu GPS, metrik live, GPS lemah, offline, pemulihan (setelah engine R2.1–R2.3 siap)
7. [ ] R4.2–R4.3 — Semua state (kosong, loading, error, offline, izin, konflik), TalkBack, text scaling 200%, touch target 48 dp, reduced motion
8. [ ] Catat referensi UI di `docs/design/references/UIxx.md` sebelum layar final (folder belum ada)
9. [ ] Semua teks di `strings.xml` bahasa Indonesia; jangan hardcode string di Kotlin

Aturan yang tidak boleh dilanggar: animasi UI tidak boleh mengubah angka resmi (jarak, durasi, rata-rata); jangan menambah HTTP stack kedua; jangan menampilkan "Saatnya servis" sebelum sisa benar-benar 0 m.

## 6. Celah yang diketahui (hasil audit 14 Des 2026)

| # | Tingkat | Temuan | Status |
|---|---|---|---|
| A1 | Mayor | `LajuApiClient` crash (exception lolos) jika body bukan JSON (mis. HTML 502 dari gateway) atau enum tak dikenal | **Diperbaiki:** dikembalikan sebagai `INVALID_RESPONSE` |
| A2 | Mayor | Tidak ada unit test Kotlin; `testDebugUnitTest` lulus kosong. `OdometerMath` belum dibuktikan terhadap FX01–FX09 di Android | Terbuka, butuh izin dependensi JUnit |
| A3 | Mayor | Purge hapus akun tidak pernah berjalan (status berhenti di `PENDING`) | Terbuka (BE) |
| A4 | Minor | `next_cursor` dibuang oleh client, halaman berikutnya tak bisa diambil | Terbuka |
| A5 | Minor | Repository bersifat blocking; memanggilnya di main thread memicu `NetworkOnMainThreadException` | Terbuka, selesai saat migrasi `suspend` (C10) |
| A6 | Minor | Teks tampilan Indonesia di-hardcode di `OdometerMath.format*` (domain), bukan string resource | Terbuka |
| A7 | Minor | Komentar `normalizePath` mengklaim mendukung `/functions/v1/api-v1/v1/...`; dengan prefix itu route tidak cocok. Runtime Supabase membuang prefix tersebut, jadi aman saat deploy | Catatan |
| A8 | Dok | `AGENTS.md §14` dan `ROADMAP.md` masih menyebut OPERATIONS "pending"; checklist R0 tidak diperbarui | **Diperbaiki** |
| A9 | Dok | Penyimpangan Ktor→HttpURLConnection dan Compose→Views tidak tercatat | **Dicatat** sebagai C09/C10 (OPEN) |
| A10 | Proses | Base OSS02 ditandai "APPROVED" di `UPSTREAM_REGISTER.md`; AGENTS §3 mensyaratkan persetujuan pemilik | Perlu konfirmasi pemilik |
