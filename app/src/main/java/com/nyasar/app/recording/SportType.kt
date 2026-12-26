package com.nyasar.app.recording

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DownhillSkiing
import androidx.compose.material.icons.filled.ElectricBike
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.GolfCourse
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
import androidx.compose.material.icons.filled.SportsCricket
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SportsMartialArts
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.Stairs
import androidx.compose.material.icons.filled.Surfing
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.filled.WheelchairPickup
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.ui.graphics.vector.ImageVector
import com.nyasar.app.R

/**
 * Metric utama yang ditonjolkan di share card per jenis olahraga.
 * Olahraga kaki, sepeda, dan air → Pace (menit per km).
 * Hiking, kursi roda, olahraga salju, dan lainnya → Elevation Gain (total naik).
 * UNSPECIFIED → Pace juga (metric paling netral yang tersedia; ShareMetric
 * sengaja biner — ELEVATION terlalu terrain-spesifik untuk "belum ditentukan").
 */
enum class ShareMetric { PACE, ELEVATION }

/**
 * Jenis olahraga yang didukung Nyasar. Disimpan sebagai String (nama enum)
 * di Room, konsisten dengan pola status yang sudah ada di ActivityEntity.
 *
 * Daftar nama HARUS sama persis dengan CHECK constraint `sport_type` di
 * Supabase (routes + activity_backups, lihat migration 0011) — urutan dan
 * ejaan disalin dari enum ini.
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

    // Foot Sports
    RUN(R.string.sport_run, "Run", Icons.Default.RunCircle, SportCategory.FOOT, ShareMetric.PACE),
    TRAIL_RUN(R.string.sport_trail_run, "Trail Run", Icons.Default.Sports, SportCategory.FOOT, ShareMetric.PACE),
    VIRTUAL_RUN(R.string.sport_virtual_run, "Virtual Run", Icons.Default.VideogameAsset, SportCategory.FOOT, ShareMetric.PACE),
    WALK(R.string.sport_walk, "Walk", Icons.AutoMirrored.Filled.DirectionsWalk, SportCategory.FOOT, ShareMetric.PACE),
    HIKE(R.string.sport_hike, "Hike", Icons.Default.Hiking, SportCategory.FOOT, ShareMetric.ELEVATION),
    WHEELCHAIR(R.string.sport_wheelchair, "Wheelchair", Icons.Default.WheelchairPickup, SportCategory.FOOT, ShareMetric.ELEVATION),

    // Cycle Sports
    RIDE(R.string.sport_ride, "Ride", Icons.Default.DirectionsBike, SportCategory.CYCLE, ShareMetric.PACE),
    MOUNTAIN_BIKE_RIDE(R.string.sport_mountain_bike_ride, "Mountain Bike Ride", Icons.Default.PedalBike, SportCategory.CYCLE, ShareMetric.PACE),
    GRAVEL_RIDE(R.string.sport_gravel_ride, "Gravel Ride", Icons.Default.DirectionsBike, SportCategory.CYCLE, ShareMetric.PACE),
    E_BIKE_RIDE(R.string.sport_e_bike_ride, "E-Bike Ride", Icons.Default.ElectricBike, SportCategory.CYCLE, ShareMetric.PACE),
    VIRTUAL_RIDE(R.string.sport_virtual_ride, "Virtual Ride", Icons.Default.SportsEsports, SportCategory.CYCLE, ShareMetric.PACE),

    // Water Sports
    SWIM(R.string.sport_swim, "Swim", Icons.Default.Pool, SportCategory.WATER, ShareMetric.PACE),
    ROW(R.string.sport_row, "Row", Icons.Default.Rowing, SportCategory.WATER, ShareMetric.PACE),
    KAYAK(R.string.sport_kayak, "Kayak", Icons.Default.Kayaking, SportCategory.WATER, ShareMetric.PACE),
    CANOE(R.string.sport_canoe, "Canoe", Icons.Default.DirectionsBoat, SportCategory.WATER, ShareMetric.PACE),
    STAND_UP_PADDLE(R.string.sport_stand_up_paddle, "Stand Up Paddle", Icons.Default.Surfing, SportCategory.WATER, ShareMetric.PACE),
    SAIL(R.string.sport_sail, "Sail", Icons.Default.Sailing, SportCategory.WATER, ShareMetric.PACE),
    WINDSURF(R.string.sport_windsurf, "Windsurf", Icons.Default.Sailing, SportCategory.WATER, ShareMetric.PACE),
    KITESURF(R.string.sport_kitesurf, "Kitesurf", Icons.Default.Kitesurfing, SportCategory.WATER, ShareMetric.PACE),
    SURF(R.string.sport_surf, "Surf", Icons.Default.Surfing, SportCategory.WATER, ShareMetric.PACE),

    // Winter Sports
    SKI(R.string.sport_ski, "Ski", Icons.Default.DownhillSkiing, SportCategory.WINTER, ShareMetric.ELEVATION),
    NORDIC_SKI(R.string.sport_nordic_ski, "Nordic Ski", Icons.Default.NordicWalking, SportCategory.WINTER, ShareMetric.ELEVATION),
    BACKCOUNTRY_SKI(R.string.sport_backcountry_ski, "Backcountry Ski", Icons.Default.DownhillSkiing, SportCategory.WINTER, ShareMetric.ELEVATION),
    SNOWBOARD(R.string.sport_snowboard, "Snowboard", Icons.Default.Snowboarding, SportCategory.WINTER, ShareMetric.ELEVATION),
    SNOWSHOE(R.string.sport_snowshoe, "Snowshoe", Icons.Default.Snowshoeing, SportCategory.WINTER, ShareMetric.ELEVATION),
    ICE_SKATE(R.string.sport_ice_skate, "Ice Skate", Icons.Default.IceSkating, SportCategory.WINTER, ShareMetric.ELEVATION),

    // Other (gym, racket, ball, skate sports)
    WEIGHT_TRAINING(R.string.sport_weight_training, "Weight Training", Icons.Default.FitnessCenter, SportCategory.OTHER, ShareMetric.ELEVATION),
    CROSSFIT(R.string.sport_crossfit, "Crossfit", Icons.Default.FitnessCenter, SportCategory.OTHER, ShareMetric.ELEVATION),
    ELLIPTICAL(R.string.sport_elliptical, "Elliptical", Icons.Default.FitnessCenter, SportCategory.OTHER, ShareMetric.ELEVATION),
    STAIR_STEPPER(R.string.sport_stair_stepper, "Stair Stepper", Icons.Default.Stairs, SportCategory.OTHER, ShareMetric.ELEVATION),
    YOGA(R.string.sport_yoga, "Yoga", Icons.Default.SelfImprovement, SportCategory.OTHER, ShareMetric.ELEVATION),
    PILATES(R.string.sport_pilates, "Pilates", Icons.Default.SelfImprovement, SportCategory.OTHER, ShareMetric.ELEVATION),
    HIIT(R.string.sport_hiit, "HIIT", Icons.Default.LocalFireDepartment, SportCategory.OTHER, ShareMetric.ELEVATION),
    TENNIS(R.string.sport_tennis, "Tennis", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.ELEVATION),
    TABLE_TENNIS(R.string.sport_table_tennis, "Table Tennis", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.ELEVATION),
    BADMINTON(R.string.sport_badminton, "Badminton", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.ELEVATION),
    SQUASH(R.string.sport_squash, "Squash", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.ELEVATION),
    PICKLEBALL(R.string.sport_pickleball, "Pickleball", Icons.Default.SportsTennis, SportCategory.OTHER, ShareMetric.ELEVATION),
    SOCCER(R.string.sport_soccer, "Soccer", Icons.Default.SportsSoccer, SportCategory.OTHER, ShareMetric.ELEVATION),
    CRICKET(R.string.sport_cricket, "Cricket", Icons.Default.SportsCricket, SportCategory.OTHER, ShareMetric.ELEVATION),
    GOLF(R.string.sport_golf, "Golf", Icons.Default.GolfCourse, SportCategory.OTHER, ShareMetric.ELEVATION),
    MARTIAL_ARTS(R.string.sport_martial_arts, "Martial Arts", Icons.Default.SportsMartialArts, SportCategory.OTHER, ShareMetric.ELEVATION),
    BOXING(R.string.sport_boxing, "Boxing", Icons.Default.SportsMma, SportCategory.OTHER, ShareMetric.ELEVATION),
    ROCK_CLIMB(R.string.sport_rock_climb, "Rock Climb", Icons.Default.Terrain, SportCategory.OTHER, ShareMetric.ELEVATION),
    INLINE_SKATE(R.string.sport_inline_skate, "Inline Skate", Icons.Default.IceSkating, SportCategory.OTHER, ShareMetric.ELEVATION),
    SKATEBOARD(R.string.sport_skateboard, "Skateboard", Icons.Default.Skateboarding, SportCategory.OTHER, ShareMetric.ELEVATION),
    HANDCYCLE(R.string.sport_handcycle, "Handcycle", Icons.Default.DirectionsBike, SportCategory.OTHER, ShareMetric.ELEVATION);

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
    // UNSPECIFIED tidak cocok masuk FOOT/CYCLE — kelompok "Lainnya".
    OTHER(R.string.sport_category_other)
}
