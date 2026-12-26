# Supabase Migrations — Nyasar

Skema lengkap (v1: 8 tabel + trigger) live di Supabase project dan **tidak
di-commit ke repo ini** — hanya migration TAMBAHAN yang dikelola di sini,
dijalankan manual lewat Supabase Dashboard → SQL Editor (pola yang sama
dengan migration `username_is_set` sebelumnya).

| File | Fungsi | Status |
|---|---|---|
| `migrations/0002_delete_own_account.sql` | RPC `delete_own_account()` untuk fitur Hapus Akun dari dalam app (app sengaja TIDAK punya service-role key) | ✅ LIVE (diverifikasi 2026-09-21) |
| `migrations/0003_route_gpx_bucket.sql` | Bucket publik `route-gpx` + kebijakan upload/select untuk GPX hasil publish (Fase 2 "full open") | ✅ LIVE |
| `migrations/0004_drop_mountain_name_and_region.sql` | Hapus kolom `routes.mountain_name` + `routes.region` beserta 2 index-nya | ✅ LIVE |
| `migrations/0005_like_comment_counters.sql` | Trigger counter `likes_count`/`comments_count` di tabel routes (Fase 4) | ✅ LIVE |
| `migrations/0006_private_gpx_bucket.sql` | Bucket privat `route-gpx-private` untuk rute visibilitas "Hanya saya" | ✅ LIVE |
| `migrations/0007_realtime_replication.sql` | Masukkan `routes`, `route_likes`, `saved_routes`, `route_comments` ke publication `supabase_realtime` + replica identity FULL — WAJIB untuk auto-refresh realtime (tanpa ini channel connect tapi diam) | ⏳ **Perlu dijalankan manual oleh user** |

| `migrations/0008_storage_hygiene.sql` | Sinyal `profiles.last_seen_at` (trigger dari `auth.refresh_tokens` — app-version-proof) + RPC helper `list_orphan_gpx_objects()` / `list_inactive_user_ids()` untuk sweep kuota Storage | ✅ LIVE — ⚠️ **isi fungsinya BUG, digantikan 0009** |
| `migrations/0009_fix_orphan_gpx_sweep.sql` | Perbaikan `list_orphan_gpx_objects()`: deteksi orphan sekarang mengurai NAMA objek (`{uid}/{routeId}.gpx.gz`), bukan `storage.foldername()[2]` yang selalu NULL | ⏳ **WAJIB dijalankan manual — tanpa ini sweep harian menghapus SEMUA file GPX** |
| `migrations/0010_browse_near_me_index.sql` | Index geografis `idx_routes_geo_start` untuk filter "Dekat saya" di Jelajah | ✅ LIVE |
| `migrations/0011_add_sport_types.sql` | Perluas CHECK `sport_type` di `routes` + `activity_backups` mengikuti enum SportType (60 nilai: daftar lengkap Strava — jenis dasar, sepeda gunung/gravel/listrik/e-MTB/virtual/velomobile, air + dayung virtual, salju + roller ski, gym/workout/fisioterapi/hybrid racing, raket/padel/racquetball, bola/basket/voli/dansa, panjat, skate) | ⏳ **Perlu dijalankan manual SEBELUM app versi baru dipakai publish/backup** |

> ⚠️ **0009 penting.** `storage.foldername()` hanya mengembalikan segmen
> FOLDER (nama file dibuang — [docs](https://supabase.com/docs/guides/storage/schema/helper-functions)),
> jadi untuk `{uid}/{routeId}.gpx.gz` elemen `[2]` selalu NULL. Akibatnya
> `list_orphan_gpx_objects()` menganggap **setiap** file sebagai orphan dan
> sweep harian menghapus seluruh isi `route-gpx` + `route-gpx-private`.
> Gejalanya di app: peta & statistik rute tetap tampil (dari
> `track_polyline`), tapi **profil elevasi dan “Export GPX” bilang file tidak
> bisa dibaca**. Setelah 0009 dijalankan sweep berhenti menghapus file hidup;
> file yang sudah terlanjur terhapus TIDAK bisa dipulihkan dari database
> (polyline tanpa elevasi), tapi app memulihkannya sendiri: Route Detail
> mengekspor ulang GPX dari data lokal pemilik (file Library atau aktivitas
> rekaman) lalu meng-upload-nya kembali saat layar dibuka.

## Storage sweep (0008 + Edge Function) — pembersihan kuota otomatis

Latar: kuota free tier menghitung FILE Storage, dan SQL `delete from
storage.objects` TIDAK menghapus file fisiknya (hanya metadata — file S3
tetap makan kuota; docs resmi Supabase menyebut ini penyebab #1 orphan
objects). Satu-satunya jalur yang menghapus file fisik = Storage API.

Fix sisi app sudah ada (`GpxStorageCleanup`, 2026-09): file ikut terhapus
saat user delete route / discard activity / hapus akun. Yang tersisa:

1. **Orphan lama** (dibuat sebelum fix) — di-sweep otomatis.
2. **Akun ditinggal tanpa delete** — sweep-nya **OPT-IN, MATI secara
   default** (keputusan solo-dev 2026-09: pendaki musiman bisa balik
   setelah 12–14 bulan; menghapus GPX publik mereka sementara row routes
   tetap tampil melanggar janji "full open" dan malah membuat orphan baru).
   Untuk mengaktifkan: `supabase secrets set SWEEP_INACTIVITY=true`, lalu
   atur jendela lewat `INACTIVITY_DAYS` di function (saat ini 365 hari;
   disarankan 730+ untuk pola pakai hiking musiman). Sinyal inaktif =
   `profiles.last_seen_at` yang dirawat trigger `auth.refresh_tokens` →
   bekerja untuk SEMUA versi app, tanpa heartbeat. File SAJA yang
   dihapus — akun, routes row, likes, komentar, dan activity_backups
   tetap utuh (konservatif/reversibel; user yang kembali tinggal publish
   ulang).

### Setup sekali (dashboard + CLI, semua free tier)

1. Jalankan `migrations/0008_storage_hygiene.sql` di SQL Editor
   (idempoten). Verifikasi:

   ```sql
   select count(*) from profiles where last_seen_at is null;  -- harus 0
   select proname from pg_proc where proname in
     ('list_orphan_gpx_objects','list_inactive_user_ids');   -- 2 baris
   ```

2. Deploy function + set secret:

   ```bash
   supabase functions deploy storage-sweep --project-ref <ref>
   supabase secrets set SWEEP_SHARED_KEY="$(openssl rand -hex 32)"
   ```

3. Jadwal harian (pg_cron — aktifkan di Dashboard → Database →
   Extensions → `pg_cron`, lalu SQL Editor):

   ```sql
   select cron.schedule(
     'nyasar-storage-sweep', '17 3 * * *',
     $$
     select net.http_post(
       url     := 'https://<PROJECT_REF>.supabase.co/functions/v1/storage-sweep',
       headers := jsonb_build_object('x-sweep-key', '<ISI_SWEEP_SHARED_KEY>'),
       timeout_milliseconds := 60000
     );
     $$
   );
   ```

   (`pg_net` untuk `net.http_post` kadang TIDAK ikut ter-enable saat
   `pg_cron` dinyalakan — kalau `net.http_post` error 42883, jalankan
   `create extension if not exists pg_net;` di SQL Editor. Verifikasi
   versi: `select extversion from pg_extension where extname='pg_net';`.
   Nama parameter timeout-nya `timeout_milliseconds`, bukan `msecs`.)

4. Pantau hasil harian: `select * from cron.job_run_details order by
   start_time desc limit 7;` — body respons berisi laporan
   `orphansDeleted / inactivitySweep / abandonedUsers /
   abandonedFilesDeleted / errors` (`inactivitySweep` berisi `"on"` atau
   `"off (set SWEEP_INACTIVITY=true to enable)"`).

Tes manual kapan pun (tanpa menunggu cron): ulangi langkah 3 dengan
`select net.http_post(...)` langsung, atau invoke dari Dashboard →
Edge Functions → storage-sweep → Invoke (isi header `x-sweep-key`).


## Cara menjalankan

1. Buka Supabase Dashboard → SQL Editor.
2. Copy seluruh isi file migration yang belum dijalankan.
3. Paste → Run. Tidak perlu redeploy app untuk SQL ini; sisi Kotlin sudah
   menangani kondisi "RPC belum ada" dengan pesan khusus
   (`account_delete_rpc_missing`).
4. Verifikasi cepat: `select proname from pg_proc where proname = 'delete_own_account';`
   harus mengembalikan 1 baris.

### Verifikasi khusus 0007 (realtime)

```sql
-- Harus mengembalikan 4 baris: routes, route_likes, saved_routes, route_comments
select tablename from pg_publication_tables
where pubname = 'supabase_realtime' and schemaname = 'public';
```

File 0007 idempoten — aman dijalankan ulang (ADD TABLE di-skip untuk tabel
yang sudah jadi anggota publication). Setelah dijalankan, tanpa perlu update
app: client subscribe `nyasar-cloud-sync` langsung mulai menerima event dan
Browse/Saved/Route Detail refresh sendiri secara realtime.

## Catatan audit trigger `handle_new_user` (Login Google)

DIVERIFIKASI ke `schema_v1.sql` yang live: trigger memakai
`split_part(new.email, '@', 1)` untuk username DAN display_name. User
OAuth **tanpa email** (sah secara protokol, walau Google praktis selalu
mengirim email) membuat `split_part` → NULL → insert `profiles` gagal
(NOT NULL) → **signup gagal total**. Guard yang exact-match trigger live
(opsional, disarankan dijalankan bareng migrasi 0002):

```sql
create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer set search_path = public
as $$
begin
  insert into public.profiles (id, username, display_name)
  values (
    new.id,
    coalesce(nullif(split_part(new.email, '@', 1), ''), 'user') || '_' || substr(new.id::text, 1, 6),
    coalesce(nullif(split_part(new.email, '@', 1), ''), 'Pendaki')
  );
  return new;
end;
$$;
```

Format username sengaja TIDAK diubah (`emailprefix_id6`, sesuai desain
live) — cuma email-nya yang di-guard `coalesce` supaya NULL-safe untuk
provider mana pun.

---

## Email auth (konfirmasi daftar, reset sandi, login kode OTP)

Semua email di app ini dikirim oleh Supabase Auth. Yang bawaan TIDAK cukup
untuk penguji sungguhan:

- SMTP bawaan: **2 email/jam** dan hanya alamat yang terdaftar di tim
  project yang diterima (alamat lain gagal dengan `Email address not
authorized`).
- Karena itu, sebelum mengundang penguji: **pasang custom SMTP**
  (Resend/Brevo gratis) di Authentication → Emails → SMTP Settings. Setelah
  itu limit naik ke 30/jam dan bisa dinaikkan di Authentication → Rate
  Limits.

Untuk fitur **“Masuk dengan kode email”** (kode 6 digit, tanpa sandi, tanpa
nomor HP):

1. Custom SMTP aktif (lihat di atas) — tanpa itu kode tidak pernah tiba.
2. Template di Authentication → Emails harus memuat `{{ .Token }}`; kalau
   tidak, email hanya berisi tautan tanpa kode untuk diketik. Untuk
   email yang **belum pernah terdaftar**, template yang dipakai adalah
   **Confirm signup** (karena *Confirm email* aktif), bukan Magic Link —
   jadi tambahkan `{{ .Token }}` di **kedua** template. Template HTML
   lengkapnya (kode 6 digit + tombol masuk + teks cadangan) ada di
   [`email-templates/`](email-templates/README.md) — tinggal salin-tempel.

   Kalau template-nya hanya berisi tautan, app tetap bisa dipakai: tombol
   kirim kode mengirim `redirect_to=https://app.nyasarnyaman.my.id/auth/callback`,
   sehingga tautan di email membuka app langsung dan login selesai tanpa
   mengetik kode. Syaratnya URL itu terdaftar di Authentication → URL
   Configuration → **Redirect URLs** (kalau tidak, Supabase diam-diam
   memakai Site URL dan tautannya mendarat di web).
3. Kode kedaluwarsa 1 jam (`auth.email.otp_expiry`, default 3600 dtk) dan
   kirim ulang dibatasi 60 detik per user — layar OTP sudah mengikuti
   jendela ini.
4. `signInWith(OTP)` membuat akun baru bila email belum terdaftar, jadi
   alur pilih-username di app otomatis ikut jalan untuk user baru.

Catatan biaya: OTP via **SMS** butuh provider berbayar (Twilio dkk.) dan
sengaja tidak dipakai.
