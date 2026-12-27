package com.nyasar.app.recording

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DownhillSkiing
import androidx.compose.material.icons.filled.ElectricBike
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.GolfCourse
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.IceSkating
import androidx.compose.material.icons.filled.Kayaking
import androidx.compose.material.icons.filled.Kitesurfing
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.NordicWalking
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.Pool
import androidx.compose.material.icons.filled.Rowing
import androidx.compose.material.icons.filled.RunCircle
import androidx.compose.material.icons.filled.Sailing
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Skateboarding
import androidx.compose.material.icons.filled.Snowboarding
import androidx.compose.material.icons.filled.Snowshoeing
import androidx.compose.material.icons.filled.Sports
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.SportsCricket
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SportsMartialArts
import androidx.compose.material.icons.filled.SportsGymnastics
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.SportsVolleyball
import androidx.compose.material.icons.filled.Stairs
import androidx.compose.material.icons.filled.Surfing
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.filled.WheelchairPickup
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.ui.graphics.vector.ImageVector
import com.nyasar.app.R

/**
 * Metrik utama yang ditonjolkan per jenis olahraga, mengikuti kebiasaan
 * Strava:
 *  - PACE       → tempo per km (olahraga kaki: lari, jalan, hiking, sepatu
 *                 salju, kursi roda)
 *  - SWIM_PACE  → tempo per 100 m (renang)
 *  - ROW_PACE   → tempo per 500 m (dayung, dayung virtual)
 *  - SPEED      → kecepatan km/jam (sepeda, air non-renang/non-dayung,
 *                 salju, skate, sepeda tangan)
 *  - ELEVATION  → total naik (panjat tebing)
 *  - DISTANCE   → jarak + waktu saja tanpa tempo/kecepatan (ellips, stair
 *                 stepper — Strava menampilkan jarak dan waktu)
 *  - DURATION   → waktu saja, tanpa jarak/tempo (gym, yoga, raket, bola)
 */
enum class ShareMetric { PACE, SWIM_PACE, ROW_PACE, SPEED, ELEVATION, DISTANCE, DURATION }

/**
 * Jenis olahraga yang didukung Nyasar. Disimpan sebagai String (nama enum)
 * di Room, konsisten dengan pola status yang sudah ada di ActivityEntity.
 *
 * Daftar nama HARUS sama persis dengan CHECK constraint `sport_type` di
 * Supabase (routes + activity_backups, lihat migration 0011) — urutan dan
 * ejaan disalin dari enum ini.
 *
 * Urutan kategori dan urutan di dalam kategori mengikuti aplikasi Strava:
 * Foot, Cycle, Water, Winter, Strength, Other. Olahraga virtual yang tidak
 * bisa direkam di aplikasi Strava (Virtual Run/Ride/Row) ditaruh di akhir
 * kategorinya masing-masing. Jenis khusus Nyasar (Martial Arts, Boxing)
 * ditaruh di akhir kategori Other. UNSPECIFIED tetap paling depan sebagai
 * default "belum ditentukan" (masuk kategori Other).
 *
 * Label ditampilkan lewat [labelRes] (string resource) supaya ikut locale
 * yang aktif; [enLabel] disimpan sebagai fallback pencarian & identitas
 * internal yang stabil.
 */
enum class SportType(
    val labelRes: Int,
    val enLabel: String,
    val icon: ImageVector,
    val category: SportCategory,
    val primaryMetric: ShareMetric
) {
    // Not a sport — explicit "belum ditentukan" default (sinkron dengan
    // default UNSPECIFIED di sisi Supabase). Netral, bukan ikon/label
    // olahraga tertentu.
    UNSPECIFIED(R.string.sport_unspecified, "Unspecified", Icons.Default.HelpOutline, SportCategory.OTHER, ShareMetric.PACE),

    // Foot Sports — urutan app Strava: Run, Hike, Trail Run, Wheelchair, Walk
    RUN(R.string.sport_run, "Run", Icons.Default.RunCircle, SportCategory.FOOT, ShareMetric.PACE),
    HIKE(R.string.sport_hike, "Hike", Icons.Default.Hiking, SportCategory.FOOT, ShareMetric.PACE),
    TRAIL_RUN(R.string.sport_trail_run, "Trail Run", Icons.Default.Sports, SportCategory.FOOT, ShareMetric.PACE),
    WHEELCHAIR(R.string.sport_wheelchair, "Wheelchair", Icons.Default.WheelchairPickup, SportCategory.FOOT, ShareMetric.PACE),
    WALK(R.string.sport_walk, "Walk", Icons.AutoMirrored.Filled.DirectionsWalk, SportCategory.FOOT, ShareMetric.PACE),
    // Virtual Run tidak bisa direkam di app Strava — ditaruh di akhir kategori.
    VIRTUAL_RUN(R.string.sport_virtual_run, "Virtual Run", Icons.Default.VideogameAsset, SportCategory.FOOT, ShareMetric.PACE),

    // Cycle Sports — Ride, E-Bike, Mountain Bike, E-Mountain Bike, Gravel,
    // Velomobile, Handcycle
    RIDE(R.string.sport_ride, "Ride", Icons.Default.DirectionsBike, SportCategory.CYCLE, ShareMetric.SPEED),
    E_BIKE_RIDE(R.string.sport_e_bike_ride, "E-Bike Ride", Icons.Default.ElectricBike, SportCategory.CYCLE, ShareMetric.SPEED),
    MOUNTAIN_BIKE_RIDE(R.string.sport_mountain_bike_ride, "Mountain Bike Ride", Icons.Default.PedalBike, SportCategory.CYCLE, ShareMetric.SPEED),
    E_MOUNTAIN_BIKE_RIDE(R.string.sport_e_mountain_bike_ride, "E-Mountain Bike Ride", Icons.Default.ElectricBike, SportCategory.CYCLE, ShareMetric.SPEED),
    GRAVEL_RIDE(R.string.sport_gravel_ride, "Gravel Ride", Icons.Default.DirectionsBike, SportCategory.CYCLE, ShareMetric.SPEED),
    VELOMOBILE(R.string.sport_velomobile, "Velomobile", Icons.Default.DirectionsBike, SportCategory.CYCLE, ShareMetric.SPEED),
    HANDCYCLE(R.string.sport_handcycle, "Handcycle", Icons.Default.DirectionsBike, SportCategory.CYCLE, ShareMetric.SPEED),
    // Virtual Ride tidak bisa direkam di app Strava — ditaruh di akhir kategori.
    VIRTUAL_RIDE(R.string.sport_virtual_ride, "Virtual Ride", Icons.Default.SportsEsports, SportCategory.CYCLE, ShareMetric.SPEED),

    // Water Sports — Canoe, Stand Up Paddling, Kayak, Surf, Kitesurf, Swim,
    // Rowing, Windsurf, Sailing
    CANOE(R.string.sport_canoe, "Canoe", Icons.Default.DirectionsBoat, SportCategory.WATER, ShareMetric.SPEED),
    STAND_UP_PADDLE(R.string.sport_stand_up_paddle, "Stand Up Paddling", Icons.Default.Surfing, SportCategory.WATER, ShareMetric.SPEED),
    KAYAK(R.string.sport_kayak, "Kayak", Icons.Default.Kayaking, SportCategory.WATER, ShareMetric.SPEED),
    SURF(R.string.sport_surf, "Surf", Icons.Default.Surfing, SportCategory.WATER, ShareMetric.SPEED),
    KITESURF(R.string.sport_kitesurf, "Kitesurf", Icons.Default.Kitesurfing, SportCategory.WATER, ShareMetric.SPEED),
    SWIM(R.string.sport_swim, "Swim", Icons.Default.Pool, SportCategory.WATER, ShareMetric.SWIM_PACE),
    ROW(R.string.sport_row, "Rowing", Icons.Default.Rowing, SportCategory.WATER, ShareMetric.ROW_PACE),
    WINDSURF(R.string.sport_windsurf, "Windsurf", Icons.Default.Sailing, SportCategory.WATER, ShareMetric.SPEED),
    SAIL(R.string.sport_sail, "Sailing", Icons.Default.Sailing, SportCategory.WATER, ShareMetric.SPEED),
    // Virtual Row tidak bisa direkam di app Strava — ditaruh di akhir kategori.
    VIRTUAL_ROW(R.string.sport_virtual_row, "Virtual Row", Icons.Default.Rowing, SportCategory.WATER, ShareMetric.ROW_PACE),

    // Winter Sports — Ice Skate, Nordic Ski, Alpine Ski, Snowboard,
    // Backcountry Ski, Snowshoe
    ICE_SKATE(R.string.sport_ice_skate, "Ice Skate", Icons.Default.IceSkating, SportCategory.WINTER, ShareMetric.SPEED),
    NORDIC_SKI(R.string.sport_nordic_ski, "Nordic Ski", Icons.Default.NordicWalking, SportCategory.WINTER, ShareMetric.SPEED),
    SKI(R.string.sport_ski, "Alpine Ski", Icons.Default.DownhillSkiing, SportCategory.WINTER, ShareMetric.SPEED),
    SNOWBOARD(R.string.sport_snowboard, "Snowboard", Icons.Default.Snowboarding, SportCategory.WINTER, ShareMetric.SPEED),
    BACKCOUNTRY_SKI(R.string.sport_backcountry_ski, "Backcountry Ski", Icons.Default.DownhillSkiing, SportCategory.WINTER, ShareMetric.SPEED),
    SNOWSHOE(R.string.sport_snowshoe, "Snowshoe", Icons.Default.Snowshoeing, SportCategory.WINTER, ShareMetric.PACE),

    // Strength — Weight Training, Workout, Hybrid Racing, HIIT, Crossfit,
    // Physical Therapy
    WEIGHT_TRAINING(R.string.sport_weight_training, "Weight Training", Icons.Default.FitnessCenter, SportCategory.STRENGTH, ShareMetric.DURATION),
    WORKOUT(R.string.sport_workout, "Workout", Icons.Default.FitnessCenter, SportCategory.STRENGTH, ShareMetric.DURATION),
    HYBRID_RACING(R.string.sport_hybrid_racing, "Hybrid Racing", Icons.Default.FitnessCenter, SportCategory.STRENGTH, ShareMetric.DURATION),
    HIIT(R.string.sport_hiit, "HIIT", Icons.Default.LocalFireDepartment, SportCategory.STRENGTH, ShareMetric.DURATION),
    CROSSFIT(R.string.sport_crossfit, "Crossfit", Icons.Default.FitnessCenter, SportCategory.STRENGTH, ShareMetric.DURATION),
    PHYSICAL_THERAPY(R.string.sport_physical_therapy, "Physical Therapy", Icons.Default.Healing, SportCategory.STRENGTH, ShareMetric.DURATION),

    // Other — Golf, Badminton, Elliptical, Basketball, Inline Skate,
    // Skateboarding, Tennis, Stair Stepper, Padel, Rock Climb, Soccer,
    // Pickleball, Volleyball, Roller Ski, Squash, Yoga, Dance, Table Tennis,
    // Pilates, Racquetball, Cricket
    GOLF(R.string.sport_golf, "Golf", Icons.Default.GolfCourse, SportCategory.OTHER, ShareMetric.DURATION),
    BADMINTON(R.string.sport_badminton, "Badminton", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.DURATION),
    ELLIPTICAL(R.string.sport_elliptical, "Elliptical", Icons.Default.FitnessCenter, SportCategory.OTHER, ShareMetric.DISTANCE),
    BASKETBALL(R.string.sport_basketball, "Basketball", Icons.Default.SportsBasketball, SportCategory.OTHER, ShareMetric.DURATION),
    INLINE_SKATE(R.string.sport_inline_skate, "Inline Skate", Icons.Default.IceSkating, SportCategory.OTHER, ShareMetric.SPEED),
    SKATEBOARD(R.string.sport_skateboard, "Skateboard", Icons.Default.Skateboarding, SportCategory.OTHER, ShareMetric.SPEED),
    TENNIS(R.string.sport_tennis, "Tennis", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.DURATION),
    STAIR_STEPPER(R.string.sport_stair_stepper, "Stair Stepper", Icons.Default.Stairs, SportCategory.OTHER, ShareMetric.DISTANCE),
    PADEL(R.string.sport_padel, "Padel", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.DURATION),
    ROCK_CLIMB(R.string.sport_rock_climb, "Rock Climb", Icons.Default.Terrain, SportCategory.OTHER, ShareMetric.ELEVATION),
    SOCCER(R.string.sport_soccer, "Soccer", Icons.Default.SportsSoccer, SportCategory.OTHER, ShareMetric.DURATION),
    PICKLEBALL(R.string.sport_pickleball, "Pickleball", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.DURATION),
    VOLLEYBALL(R.string.sport_volleyball, "Volleyball", Icons.Default.SportsVolleyball, SportCategory.OTHER, ShareMetric.DURATION),
    ROLLER_SKI(R.string.sport_roller_ski, "Roller Ski", Icons.Default.NordicWalking, SportCategory.OTHER, ShareMetric.SPEED),
    SQUASH(R.string.sport_squash, "Squash", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.DURATION),
    YOGA(R.string.sport_yoga, "Yoga", Icons.Default.SelfImprovement, SportCategory.OTHER, ShareMetric.DURATION),
    DANCE(R.string.sport_dance, "Dance", Icons.Default.SportsGymnastics, SportCategory.OTHER, ShareMetric.DURATION),
    TABLE_TENNIS(R.string.sport_table_tennis, "Table Tennis", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.DURATION),
    PILATES(R.string.sport_pilates, "Pilates", Icons.Default.SelfImprovement, SportCategory.OTHER, ShareMetric.DURATION),
    RACQUETBALL(R.string.sport_racquetball, "Racquetball", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.DURATION),
    CRICKET(R.string.sport_cricket, "Cricket", Icons.Default.SportsCricket, SportCategory.OTHER, ShareMetric.DURATION),
    // Jenis khusus Nyasar (tidak ada di daftar Strava) — akhir kategori Other.
    MARTIAL_ARTS(R.string.sport_martial_arts, "Martial Arts", Icons.Default.SportsMartialArts, SportCategory.OTHER, ShareMetric.DURATION),
    BOXING(R.string.sport_boxing, "Boxing", Icons.Default.SportsMma, SportCategory.OTHER, ShareMetric.DURATION);

    companion object {
        fun fromString(value: String?): SportType =
            entries.find { it.name == value } ?: UNSPECIFIED
    }
}

enum class SportCategory(val titleRes: Int) {
    FOOT(R.string.sport_category_foot),
    CYCLE(R.string.sport_category_cycle),
    WATER(R.string.sport_category_water),
    WINTER(R.string.sport_category_winter),
    STRENGTH(R.string.sport_category_strength),
    // UNSPECIFIED tidak cocok masuk FOOT/CYCLE — kelompok "Lainnya".
    OTHER(R.string.sport_category_other)
}
