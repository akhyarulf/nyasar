-- ============================================================================
-- Nyasar migration 0011 — perluas daftar jenis olahraga (sport_type)
--
-- MASALAH
--   CHECK constraint `sport_type` di tabel `routes` dan `activity_backups`
--   masih berisi 7 nilai lama (UNSPECIFIED, RUN, TRAIL_RUN, WALK, HIKE,
--   WHEELCHAIR, RIDE). App versi baru memakai daftar lengkap Strava (59 jenis
--   + UNSPECIFIED = 60 nilai) sehingga publish atau backup dengan nilai baru
--   akan ditolak database.
--
-- YANG DILAKUKAN
--   1) Hapus semua CHECK constraint yang menyebut `sport_type` di kedua
--      tabel (apa pun nama constraint-nya — nama otomatis Postgres bisa
--      berbeda antar-project), lalu
--   2) Buat ulang CHECK dengan daftar lengkap yang SAMA PERSIS dengan
--      enum SportType.kt di app.
--
--   Idempoten: aman dijalankan ulang. TIDAK mengubah data yang sudah ada.
--
-- CARA APPLY
--   Supabase Dashboard -> SQL Editor -> paste seluruh file -> Run.
--   Jalankan SEBELUM pengguna memasang app versi baru.
--
-- VERIFIKASI
--   select conname, pg_get_constraintdef(oid) from pg_constraint
--   where conrelid in ('public.routes'::regclass, 'public.activity_backups'::regclass)
--     and contype = 'c' and pg_get_constraintdef(oid) ilike '%sport_type%';
--   -> 2 baris, masing-masing memuat 'HYBRID_RACING'.
-- ============================================================================

do $$
declare
  c record;
begin
  for c in
    select conrelid::regclass as tbl, conname
    from pg_constraint
    where contype = 'c'
      and conrelid in ('public.routes'::regclass, 'public.activity_backups'::regclass)
      and pg_get_constraintdef(oid) ilike '%sport_type%'
  loop
    execute format('alter table %s drop constraint %I', c.tbl, c.conname);
  end loop;
end $$;

alter table public.routes
  add constraint routes_sport_type_check check (sport_type in (
    'UNSPECIFIED',
    'RUN', 'HIKE', 'TRAIL_RUN', 'WHEELCHAIR', 'WALK', 'VIRTUAL_RUN',
    'RIDE', 'E_BIKE_RIDE', 'MOUNTAIN_BIKE_RIDE', 'E_MOUNTAIN_BIKE_RIDE', 'GRAVEL_RIDE',
    'VELOMOBILE', 'HANDCYCLE', 'VIRTUAL_RIDE',
    'CANOE', 'STAND_UP_PADDLE', 'KAYAK', 'SURF', 'KITESURF',
    'SWIM', 'ROW', 'WINDSURF', 'SAIL', 'VIRTUAL_ROW',
    'ICE_SKATE', 'NORDIC_SKI', 'SKI', 'SNOWBOARD', 'BACKCOUNTRY_SKI', 'SNOWSHOE',
    'WEIGHT_TRAINING', 'WORKOUT', 'HYBRID_RACING', 'HIIT', 'CROSSFIT', 'PHYSICAL_THERAPY',
    'GOLF', 'BADMINTON', 'ELLIPTICAL', 'BASKETBALL', 'INLINE_SKATE', 'SKATEBOARD',
    'TENNIS', 'STAIR_STEPPER', 'PADEL', 'ROCK_CLIMB', 'SOCCER', 'PICKLEBALL',
    'VOLLEYBALL', 'ROLLER_SKI', 'SQUASH', 'YOGA', 'DANCE', 'TABLE_TENNIS',
    'PILATES', 'RACQUETBALL', 'CRICKET',
    'MARTIAL_ARTS', 'BOXING'
  ));

alter table public.activity_backups
  add constraint activity_backups_sport_type_check check (sport_type is null or sport_type in (
    'UNSPECIFIED',
    'RUN', 'HIKE', 'TRAIL_RUN', 'WHEELCHAIR', 'WALK', 'VIRTUAL_RUN',
    'RIDE', 'E_BIKE_RIDE', 'MOUNTAIN_BIKE_RIDE', 'E_MOUNTAIN_BIKE_RIDE', 'GRAVEL_RIDE',
    'VELOMOBILE', 'HANDCYCLE', 'VIRTUAL_RIDE',
    'CANOE', 'STAND_UP_PADDLE', 'KAYAK', 'SURF', 'KITESURF',
    'SWIM', 'ROW', 'WINDSURF', 'SAIL', 'VIRTUAL_ROW',
    'ICE_SKATE', 'NORDIC_SKI', 'SKI', 'SNOWBOARD', 'BACKCOUNTRY_SKI', 'SNOWSHOE',
    'WEIGHT_TRAINING', 'WORKOUT', 'HYBRID_RACING', 'HIIT', 'CROSSFIT', 'PHYSICAL_THERAPY',
    'GOLF', 'BADMINTON', 'ELLIPTICAL', 'BASKETBALL', 'INLINE_SKATE', 'SKATEBOARD',
    'TENNIS', 'STAIR_STEPPER', 'PADEL', 'ROCK_CLIMB', 'SOCCER', 'PICKLEBALL',
    'VOLLEYBALL', 'ROLLER_SKI', 'SQUASH', 'YOGA', 'DANCE', 'TABLE_TENNIS',
    'PILATES', 'RACQUETBALL', 'CRICKET',
    'MARTIAL_ARTS', 'BOXING'
  ));
