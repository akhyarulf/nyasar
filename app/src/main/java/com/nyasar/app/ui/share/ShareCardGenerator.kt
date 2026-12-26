package com.nyasar.app.ui.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.PathParser
import com.nyasar.app.R
import com.nyasar.app.data.db.ActivityEntity
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.recording.ShareMetric
import com.nyasar.app.recording.SportMetrics
import com.nyasar.app.recording.SportType
import com.nyasar.app.ui.map.MapSnapshotHelper
import org.maplibre.android.geometry.LatLngBounds
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Generates share card bitmaps for activities.
 * 6 template styles — all free, no subscription/paywall.
 *
 * Visual language (Strava-style redesign, 2026-09):
 *   - map: FULL-BLEED map (the snapshot covers the entire card, center-
 *     cropped) under a scrim that stays nearly clear through the upper
 *     half (the map is the hero) and deepens only under the overlay text
 *     block; sport glyph +
 *     NYASAR wordmark + title + two stat rows drawn directly ON the map —
 *     the exact anatomy of Strava's activity story card. No separate stats
 *     bar below the map anymore.
 *   - Route lines are the NYASAR GREEN family — NO orange (user request):
 *     a bright green fill over a dark casing, the web browse preview's
 *     trick, so the line holds contrast on light map tiles AND dark scrim.
 *   - every template: a small "Nyasar" watermark bottom-right (map uses
 *     the big NYASAR wordmark in its overlay block instead) and a circular
 *     white chip with the activity's SportType icon (except map, whose
 *     glyph is bare white — Strava-style).
 *
 * Templates:
 *   "map"         — full-bleed map + route + overlay stats (Strava-style)
 *   "stats"       — transparent (checkerboard) + large centered stats + small route
 *   "dark_card"   — dark textured bg + inset map card + stats below
 *   "route"       — transparent bg + large centered route + stats at bottom
 *   "grid"        — transparent bg + 6-stat grid + branding
 *   "minimal"     — transparent bg + glyph+wordmark lockup + 3 left stats
 *   "sticker"     — transparent bg + glyph+wordmark row + 6-stat grid
 *                   (Distance | Pace | Max Elev // Time | Elev Gain | Elev
 *                   Loss) — Strava's subscriber 3x3 stats card, free here.
 */
object ShareCardGenerator {

    private const val CARD_W = 1080
    private const val CARD_H = 1920

    private val PRIMARY = Color.parseColor("#5A7562")
    private val DARK = Color.parseColor("#2A3A30")

    /**
     * Route line colors — Nyasar GREEN family, no orange (user request).
     * TRACK_FILL #A5C0AA is the app's dark-theme primary: bright enough to
     * pop on dark scrims. TRACK_CASE #2A3A30 is drawn ~1.7x wider UNDER the
     * fill (the web browse preview's casing trick) so the line also holds
     * contrast against light map tiles. Together they read on any background
     * while staying 100% inside the Nyasar palette.
     */
    private val TRACK_FILL = Color.parseColor("#A5C0AA")
    private val TRACK_CASE = Color.parseColor("#2A3A30")

    /** Route line on LIGHT map fallbacks — dark green stays legible there. */
    private val TRACK_COLOR_LIGHT_BG = Color.parseColor("#2A5546")

    private val WHITE = Color.WHITE
    private val LIGHT = Color.parseColor("#CCCCCC")

    /** Map-template brand wordmark (Strava puts its logo in the overlay). */
    private const val WORDMARK_TEXT = "NYASAR"
    private const val WORDMARK_SIZE = 46f
    private val WORDMARK_COLOR = 0xE6FFFFFF.toInt()

    // Watermark: small "Nyasar" wordmark, bottom-right of EVERY template
    // (same values across all six — Strava-style branding).
    private const val WATERMARK_TEXT = "Nyasar"
    private const val WATERMARK_SIZE = 36f
    private val WATERMARK_COLOR = 0xCCFFFFFF.toInt()

    // Stat typography: value is ≥ 2.5x the label size (76f vs 26f ≈ 2.9x).
    private const val STAT_LABEL_SIZE = 26f
    private const val STAT_VALUE_SIZE = 76f

    val TEMPLATES = listOf("map", "stats", "dark_card", "route", "grid", "minimal", "sticker")

    fun templateLabel(key: String): String = when (key) {
        "map" -> "Map"
        "stats" -> "Stats"
        "dark_card" -> "Dark"
        "route" -> "Route"
        "grid" -> "Poster"
        "minimal" -> "Minimal"
        "sticker" -> "Sticker"
        else -> key
    }

    /**
     * Map-bearing templates need one snapshot per FRAME, not one for all:
     * "map" is full-bleed 9:16 (the card's own aspect → zero crop → the
     * route overlay is pixel-exact), "dark_card" is a portrait inset card.
     * Sharing one bitmap across both forced a cover-crop somewhere, and
     * the cropped region silently broke the bounds→canvas mapping used by
     * the GPS line (the 2026-09 "route doesn't match the map" report).
     */
    fun generate(
        context: android.content.Context,
        activity: ActivityEntity,
        track: List<TrackPoint>,
        template: String,
        mapSnapshot: Bitmap? = null,
        mapBounds: LatLngBounds? = null,
        insetSnapshot: Bitmap? = mapSnapshot,
        insetBounds: LatLngBounds? = mapBounds
    ): Bitmap {
        val bmp = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        when (template) {
            "map" -> drawMapTemplate(c, context, activity, track, mapSnapshot, mapBounds)
            "stats" -> drawStatsTemplate(c, context, activity, track)
            "dark_card" -> drawDarkCardTemplate(c, context, activity, track, insetSnapshot, insetBounds)
            "route" -> drawRouteTemplate(c, context, activity, track)
            "grid" -> drawGridTemplate(c, context, activity, track)
            "minimal" -> drawMinimalTemplate(c, context, activity)
            "sticker" -> drawStickerTemplate(c, context, activity, track)
            else -> drawMapTemplate(c, context, activity, track, mapSnapshot, mapBounds)
        }
        return bmp
    }

    // ── Helpers for sport-aware metric display ──

    private fun sportMetric(a: ActivityEntity): ShareMetric =
        SportType.fromString(a.sportType).primaryMetric

    /** Pace is MOVING-time based, matching every other surface (History
     *  card, Activity Detail, live recording) — was elapsed-based, which
     *  contradicted this same card's own Time value and the History card
     *  (2026-09 user report "kok beda-beda?"). */
    private fun formatPace(a: ActivityEntity): String =
        SportMetrics.formatPacePerKm(a.distanceMeters, a.movingTimeMs)

    private fun formatSwimPace(a: ActivityEntity): String =
        SportMetrics.formatPacePer100m(a.distanceMeters, a.movingTimeMs)

    private fun formatRowPace(a: ActivityEntity): String =
        SportMetrics.formatPacePer500m(a.distanceMeters, a.movingTimeMs)

    private fun formatSpeed(a: ActivityEntity): String =
        SportMetrics.formatSpeedKmh(a.avgSpeedKmh, a.distanceMeters, a.movingTimeMs)

    /** Pasangan label/nilai metrik utama sesuai jenis olahraga. */
    private fun metricStat(ctx: android.content.Context, a: ActivityEntity): Pair<String, String> =
        when (sportMetric(a)) {
            ShareMetric.PACE -> ctx.getString(R.string.share_stat_pace) to formatPace(a)
            ShareMetric.SWIM_PACE -> ctx.getString(R.string.share_stat_pace_100m) to formatSwimPace(a)
            ShareMetric.ROW_PACE -> ctx.getString(R.string.share_stat_pace_500m) to formatRowPace(a)
            ShareMetric.SPEED -> ctx.getString(R.string.share_stat_speed) to formatSpeed(a)
            ShareMetric.ELEVATION -> ctx.getString(R.string.share_stat_elev_gain) to "\u2191 ${formatElevGain(a)}"
            ShareMetric.DISTANCE -> ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0)
            ShareMetric.DURATION -> ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs)
        }

    private fun formatElevGain(a: ActivityEntity): String =
        a.elevationGainM?.let { "${it.roundToInt()} m" } ?: "0 m"

    private fun formatElevLoss(a: ActivityEntity): String =
        a.elevationLossM?.let { "${it.roundToInt()} m" } ?: "0 m"

    /** Highest point of the track — ActivityEntity doesn't store max
     *  elevation, but the full point list is already in hand here. Falls
     *  back to "—" when the recording carried no elevation data. */
    private fun formatMaxElev(track: List<TrackPoint>): String {
        val max = track.mapNotNull { it.elevationM }.maxOrNull() ?: return "—"
        return "${max.roundToInt()} m"
    }

    /** The 2–3 label/value columns every stats bar shows, per sport metric. */
    private fun statColumns(ctx: android.content.Context, a: ActivityEntity): List<Pair<String, String>> {
        if (sportMetric(a) == ShareMetric.DURATION) {
            return listOf(
                ctx.getString(R.string.share_stat_duration) to formatDuration(a.elapsedTimeMs),
                ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs)
            )
        }
        if (sportMetric(a) == ShareMetric.DISTANCE) {
            return listOf(
                ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0),
                ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs)
            )
        }
        return listOf(
            ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0),
            ctx.getString(R.string.share_stat_time) to formatDuration(a.elapsedTimeMs),
            metricStat(ctx, a)
        )
    }

    // ── Sport icon badge — the exact Material glyph set behind
    //    SportType.icon (the ImageVector set RecordingScreen/SportFilterSheet
    //    render): the map below embeds the official Material Icons
    //    "filled 24px" path data for each sport, drawn with
    //    androidx.core.graphics.PathParser. DrawScope.drawVector only exists
    //    in Compose UI 1.7+ (this project pins 1.6.x via BOM 2024.06), so
    //    rasterizing ImageVectors via CanvasDrawScope does not compile here;
    //    identical glyphs, version-proof rendering. ──

    // Card generation can run on a background thread (export flows); guard
    // the raster cache against concurrent reads/writes.
    private val _sportIconCache = HashMap<String, Bitmap>()

    private val SPORT_ICON_PATHS = mapOf(
        SportType.RUN to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2m1.5 4c.55 0 1 .45 1 1s-.45 1-1 1-1-.45-1-1 .45-1 1-1m2.5 6c-.7 0-2.01-.54-2.91-1.76l-.41 2.35L14 14.03V18h-1v-3.58l-1.11-1.21-.52 2.64-3.77-.77.2-.98 2.78.57.96-4.89-1.54.57V12H9V9.65l3.28-1.21c.49-.18 1.03.06 1.26.53.83 1.7 2.05 2.03 2.46 2.03z",
        SportType.TRAIL_RUN to "M11.23 6c-1.66 0-3.22.66-4.36 1.73C6.54 6.73 5.61 6 4.5 6 3.12 6 2 7.12 2 8.5S3.12 11 4.5 11c.21 0 .41-.03.61-.08-.05.25-.09.51-.1.78-.18 3.68 2.95 6.68 6.68 6.27 2.55-.28 4.68-2.26 5.19-4.77.15-.71.15-1.4.06-2.06-.09-.6.38-1.13.99-1.13H22V6zM4.5 9c-.28 0-.5-.22-.5-.5s.22-.5.5-.5.5.22.5.5-.22.5-.5.5m6.5 6c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3",
        SportType.WALK to "M13.5 5.5c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2M9.8 8.9 7 23h2.1l1.8-8 2.1 2v6h2v-7.5l-2.1-2 .6-3C14.8 12 16.8 13 19 13v-2c-1.9 0-3.5-1-4.3-2.4l-1-1.6c-.4-.6-1-1-1.7-1-.3 0-.5.1-.8.1L6 8.3V13h2V9.6z",
        SportType.HIKE to "M13.5 5.5c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2m4 5.28c-1.23-.37-2.22-1.17-2.8-2.18l-1-1.6c-.41-.65-1.11-1-1.84-1-.78 0-1.59.5-1.78 1.44S7 23 7 23h2.1l1.8-8 2.1 2v6h2v-7.5l-2.1-2 .6-3c1 1.15 2.41 2.01 4 2.34V23H19V9h-1.5zM7.43 13.13l-2.12-.41c-.54-.11-.9-.63-.79-1.17l.76-3.93c.21-1.08 1.26-1.79 2.34-1.58l1.16.23z",
        SportType.WHEELCHAIR to "M4.5 4c0-1.11.89-2 2-2s2 .89 2 2-.89 2-2 2-2-.89-2-2m5.5 6.95V9c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v6h2v7h3.5v-.11c-1.24-1.26-2-2.99-2-4.89 0-2.58 1.41-4.84 3.5-6.05M16.5 17c0 1.65-1.35 3-3 3s-3-1.35-3-3c0-1.11.61-2.06 1.5-2.58v-2.16c-2.02.64-3.5 2.51-3.5 4.74 0 2.76 2.24 5 5 5s5-2.24 5-5zm3.04-3H15V8h-2v8h5.46l2.47 3.71 1.66-1.11z",
        SportType.RIDE to "M15.5 5.5c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2M5 12c-2.8 0-5 2.2-5 5s2.2 5 5 5 5-2.2 5-5-2.2-5-5-5m0 8.5c-1.9 0-3.5-1.6-3.5-3.5s1.6-3.5 3.5-3.5 3.5 1.6 3.5 3.5-1.6 3.5-3.5 3.5m5.8-10 2.4-2.4.8.8c1.3 1.3 3 2.1 5.1 2.1V9c-1.5 0-2.7-.6-3.6-1.5l-1.9-1.9c-.5-.4-1-.6-1.6-.6s-1.1.2-1.4.6L7.8 8.4c-.4.4-.6.9-.6 1.4 0 .6.2 1.1.6 1.4L11 14v5h2v-6.2zM19 12c-2.8 0-5 2.2-5 5s2.2 5 5 5 5-2.2 5-5-2.2-5-5-5m0 8.5c-1.9 0-3.5-1.6-3.5-3.5s1.6-3.5 3.5-3.5 3.5 1.6 3.5 3.5-1.6 3.5-3.5 3.5",
        SportType.MOUNTAIN_BIKE_RIDE to "m18.18 10-1.7-4.68A2.008 2.008 0 0 0 14.6 4H12v2h2.6l1.46 4h-4.81l-.36-1H12V7H7v2h1.75l1.82 5H9.9c-.44-2.23-2.31-3.88-4.65-3.99C2.45 9.87 0 12.2 0 15c0 2.8 2.2 5 5 5 2.46 0 4.45-1.69 4.9-4h4.2c.44 2.23 2.31 3.88 4.65 3.99 2.8.13 5.25-2.19 5.25-5 0-2.8-2.2-5-5-5h-.82zM7.82 16c-.4 1.17-1.49 2-2.82 2-1.68 0-3-1.32-3-3s1.32-3 3-3c1.33 0 2.42.83 2.82 2H5v2h2.82zm6.28-2h-1.4l-.73-2H15c-.44.58-.76 1.25-.9 2zm4.9 4c-1.68 0-3-1.32-3-3 0-.93.41-1.73 1.05-2.28l.96 2.64 1.88-.68-.97-2.67c.03 0 .06-.01.09-.01 1.68 0 3 1.32 3 3s-1.33 3-3.01 3z",
        SportType.E_BIKE_RIDE to "M19 7h-.82l-1.7-4.68A2.008 2.008 0 0 0 14.6 1H12v2h2.6l1.46 4h-4.81l-.36-1H12V4H7v2h1.75l1.82 5H9.9c-.44-2.23-2.31-3.88-4.65-3.99C2.45 6.87 0 9.2 0 12c0 2.8 2.2 5 5 5 2.46 0 4.45-1.69 4.9-4h4.2c.44 2.23 2.31 3.88 4.65 3.99 2.8.13 5.25-2.19 5.25-5C24 9.2 21.8 7 19 7zM7.82 13c-.4 1.17-1.49 2-2.82 2-1.68 0-3-1.32-3-3s1.32-3 3-3c1.33 0 2.42.83 2.82 2H5v2h2.82zm6.28-2h-1.4l-.73-2H15c-.44.58-.76 1.25-.9 2zm4.9 4c-1.68 0-3-1.32-3-3 0-.93.41-1.73 1.05-2.28l.96 2.64 1.88-.68-.97-2.67c.02 0 .05-.01.08-.01 1.68 0 3 1.32 3 3s-1.32 3-3 3zm-8 5H7l6 3v-2h4l-6-3z",
        SportType.SWIM to "M22 21c-1.11 0-1.73-.37-2.18-.64-.37-.22-.6-.36-1.15-.36-.56 0-.78.13-1.15.36-.46.27-1.07.64-2.18.64s-1.73-.37-2.18-.64c-.37-.22-.6-.36-1.15-.36-.56 0-.78.13-1.15.36-.46.27-1.08.64-2.19.64-1.11 0-1.73-.37-2.18-.64-.37-.23-.6-.36-1.15-.36s-.78.13-1.15.36c-.46.27-1.08.64-2.19.64v-2c.56 0 .78-.13 1.15-.36.46-.27 1.08-.64 2.19-.64s1.73.37 2.18.64c.37.23.59.36 1.15.36.56 0 .78-.13 1.15-.36.46-.27 1.08-.64 2.19-.64 1.11 0 1.73.37 2.18.64.37.22.6.36 1.15.36s.78-.13 1.15-.36c.45-.27 1.07-.64 2.18-.64s1.73.37 2.18.64c.37.23.59.36 1.15.36v2zm0-4.5c-1.11 0-1.73-.37-2.18-.64-.37-.22-.6-.36-1.15-.36-.56 0-.78.13-1.15.36-.45.27-1.07.64-2.18.64s-1.73-.37-2.18-.64c-.37-.22-.6-.36-1.15-.36-.56 0-.78.13-1.15.36-.45.27-1.07.64-2.18.64s-1.73-.37-2.18-.64c-.37-.22-.6-.36-1.15-.36s-.78.13-1.15.36c-.47.27-1.09.64-2.2.64v-2c.56 0 .78-.13 1.15-.36.45-.27 1.07-.64 2.18-.64s1.73.37 2.18.64c.37.22.6.36 1.15.36.56 0 .78-.13 1.15-.36.45-.27 1.07-.64 2.18-.64s1.73.37 2.18.64c.37.22.6.36 1.15.36s.78-.13 1.15-.36c.45-.27 1.07-.64 2.18-.64s1.73.37 2.18.64c.37.22.6.36 1.15.36v2zM8.67 12c.56 0 .78-.13 1.15-.36.46-.27 1.08-.64 2.19-.64 1.11 0 1.73.37 2.18.64.37.22.6.36 1.15.36s.78-.13 1.15-.36c.12-.07.26-.15.41-.23L10.48 5C8.93 3.45 7.5 2.99 5 3v2.5c1.82-.01 2.89.39 4 1.5l1 1-3.25 3.25c.31.12.56.27.77.39.37.23.59.36 1.15.36z",
        SportType.ROW to "M8.5 14.5 4 19l1.5 1.5L9 17h2l-2.5-2.5zM15 1c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm6 20.01L18 24l-2.99-3.01V19.5l-7.1-7.09c-.31.05-.61.07-.91.07v-2.16c1.66.03 3.61-.87 4.67-2.04l1.4-1.55c.35-.39.99-.73 1.65-.73h.03C15.99 6.01 17 7.02 17 8.26v5.75c0 .84-.35 1.61-.92 2.16l-3.58-3.58v-2.27c-.63.52-1.43 1.02-2.29 1.39L16.5 18H18l3 3.01z",
        SportType.KAYAK to "M21 23c-1.03 0-2.06-.25-3-.75-1.89 1-4.11 1-6 0-1.89 1-4.11 1-6 0-.95.5-1.97.75-3 .75H2v-2h1c1.04 0 2.08-.35 3-1 1.83 1.3 4.17 1.3 6 0 1.83 1.3 4.17 1.3 6 0 .91.65 1.96 1 3 1h1v2h-1zM12 5.5c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm12 12s-1.52.71-3.93 1.37c-.82-.23-1.53-.75-2.07-1.37-.73.84-1.8 1.5-3 1.5s-2.27-.66-3-1.5c-.73.84-1.8 1.5-3 1.5s-2.27-.66-3-1.5c-.54.61-1.25 1.13-2.07 1.37C1.52 18.21 0 17.5 0 17.5s2.93-1.36 7.13-2.08l1.35-4.17c.31-.95 1.32-1.47 2.27-1.16.09.03.19.07.27.11l2.47 1.3 2.84-1.5 1.65-3.71-.51-1.32L18.8 2 22 3.43 20.67 6.4l-1.31.5-3.72 8.34c4.85.63 8.36 2.26 8.36 2.26zm-8.98-4.54-1.52.8-1.75-.92-.71 2.17c.32 0 .64-.01.96-.01.71 0 1.4.03 2.07.08l.95-2.12z",
        SportType.SAIL to "M11 13.5V2L3 13.5h8zm10 0C21 6.5 14.5 1 12.5 1c0 0 1 3 1 6.5s-1 6-1 6H21zm1 1.5H2a6.233 6.233 0 0 0 2.33 3.73c.65-.27 1.22-.72 1.67-1.23.73.84 1.8 1.5 3 1.5s2.27-.66 3-1.5c.73.84 1.8 1.5 3 1.5s2.26-.66 3-1.5c.45.51 1.02.96 1.67 1.23 1.17-.89 2.02-2.2 2.33-3.73zm0 8v-2h-1c-1.04 0-2.08-.35-3-1-1.83 1.3-4.17 1.3-6 0-1.83 1.3-4.17 1.3-6 0-.91.65-1.96 1-3 1H2v2h1c1.03 0 2.05-.25 3-.75 1.89 1 4.11 1 6 0 1.89 1 4.11 1 6 0 .95.5 1.97.75 3 .75h1z",
        SportType.SURF to "M21 23c-1.03 0-2.06-.25-3-.75-1.89 1-4.11 1-6 0-1.89 1-4.11 1-6 0-.95.5-1.97.75-3 .75H2v-2h1c1.04 0 2.08-.35 3-1 1.83 1.3 4.17 1.3 6 0 1.83 1.3 4.17 1.3 6 0 .91.65 1.96 1 3 1h1v2h-1zM17 1.5c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm-2.57 6.98L12.18 10 16 13v3.84c.53.38 1.03.78 1.49 1.17-.68.58-1.55.99-2.49.99-1.2 0-2.27-.66-3-1.5-.73.84-1.8 1.5-3 1.5-.33 0-.65-.05-.96-.14C5.19 16.9 3 14.72 3 13.28 3 12.25 4.01 12 4.85 12c.98 0 2.28.31 3.7.83l-.53-3.1c-.11-.67.18-1.38.78-1.79l2.15-1.45-2-.37-2.82 1.93L5 6.4 8.5 4l5.55 1.03c.45.09.93.37 1.22.89l.88 1.55A5.007 5.007 0 0 0 20.5 10v2a7.01 7.01 0 0 1-6.07-3.52zM10.3 11.1l.44 2.65c.92.42 2.48 1.27 3.26 1.75V14l-3.7-2.9z",
        SportType.SKI to "M18.5 4.5c0 1.1-.9 2-2 2s-2-.9-2-2 .9-2 2-2 2 .9 2 2zm-2.72 16.4.76.27a5.933 5.933 0 0 0 4.34-.17L22 22.13c-1.05.55-2.24.87-3.5.87-.86 0-1.68-.14-2.45-.41L2 17.47l.5-1.41 6.9 2.51 1.72-4.44-3.57-3.73c-.89-.94-.67-2.47.45-3.12l3.48-2.01c1.1-.64 2.52-.1 2.91 1.11l.33 1.08a5.017 5.017 0 0 0 2.83 3.14l.52-1.6 1.43.46-1.12 3.45A7.029 7.029 0 0 1 13 8.59l-2.53 1.45 3.03 3.46-2.22 5.76 3.09 1.12 2.1-6.44c.46.18.94.31 1.44.41l-2.13 6.55z",
        SportType.SNOWBOARD to "M14 3c0-1.1.9-2 2-2s2 .9 2 2-.9 2-2 2-2-.9-2-2zm7.4 17.09a.748.748 0 0 0-.64.17c-.69.6-1.64.88-2.6.67L17 20.69l-1-6.19-3.32-2.67 1.8-2.89A6.507 6.507 0 0 0 20 12v-2c-1.85 0-3.44-1.12-4.13-2.72l-.52-1.21C15.16 5.64 14.61 5 13.7 5H8L5.5 9l1.7 1.06L9.1 7h2.35l-2.51 3.99c-.28.45-.37 1-.25 1.52L9.5 16 6 18.35l-.47-.1c-.96-.2-1.71-.85-2.1-1.67a.744.744 0 0 0-.51-.42c-.43-.09-.82.2-.9.58-.04.14-.02.31.05.46.58 1.24 1.71 2.2 3.15 2.51l12.63 2.69c1.44.31 2.86-.11 3.9-1.01.13-.11.21-.26.24-.41.07-.38-.16-.8-.59-.89zM8.73 18.93l3.02-2.03-.44-3.32 2.84 2.02.75 4.64-6.17-1.31z",
        SportType.SNOWSHOE to "M12.5 3.5c0-1.1.9-2 2-2s2 .9 2 2-.9 2-2 2-2-.9-2-2zM6.32 19.03l-1.14-1.47L4 18.5l2.38 3.04c.51.65 1.16 1.15 1.88 1.41.28.1.53.04.72-.11.3-.23.42-.7.12-1.07a.84.84 0 0 0-.31-.22 2.97 2.97 0 0 1-1.14-.83l-.08-.1L11 18.2l.89-3.22 2.11 2v4.52h-2V23h3.87c.82 0 1.61-.21 2.26-.61.26-.16.37-.39.37-.64 0-.38-.3-.75-.77-.75-.13 0-.26.04-.37.1-.4.23-.87.37-1.36.4v-6.02l-2.11-2 .6-3C15.79 11.98 17.8 13 20 13v-2c-1.9 0-3.51-1.02-4.31-2.42l-1-1.58c-.4-.6-1-1-1.7-1-.75 0-1.41.34-5.99 2.28V13h2V9.58l1.79-.7L9.2 17l-2.88 2.03z",
        SportType.ICE_SKATE to "M8 8.5c0-.28.22-.5.5-.5h2.52L11 7H8.5c-.28 0-.5-.22-.5-.5s.22-.5.5-.5H11V3H3v15h3v2H2v2h16c2.76 0 5-2.24 5-5h-2c0 1.66-1.34 3-3 3h-2v-2h3v-2.88c0-2.1-1.55-3.53-3.03-3.88l-2.7-.67c-.87-.22-1.57-.81-1.95-1.57H8.5c-.28 0-.5-.22-.5-.5zM14 20H8v-2h6v2z",
        SportType.WEIGHT_TRAINING to "M20.57 14.86 22 13.43 20.57 12 17 15.57 8.43 7 12 3.43 10.57 2 9.14 3.43 7.71 2 5.57 4.14 4.14 2.71 2.71 4.14l1.43 1.43L2 7.71l1.43 1.43L2 10.57 3.43 12 7 8.43 15.57 17 12 20.57 13.43 22l1.43-1.43L16.29 22l2.14-2.14 1.43 1.43 1.43-1.43-1.43-1.43L22 16.29z",
        SportType.YOGA to "M21 16v-2c-2.24 0-4.16-.96-5.6-2.68l-1.34-1.6A1.98 1.98 0 0 0 12.53 9h-1.05c-.59 0-1.15.26-1.53.72l-1.34 1.6C7.16 13.04 5.24 14 3 14v2c2.77 0 5.19-1.17 7-3.25V15l-3.88 1.55c-.67.27-1.12.93-1.12 1.66C5 19.2 5.8 20 6.79 20H9v-.5a2.5 2.5 0 0 1 2.5-2.5h3c.28 0 .5.22.5.5s-.22.5-.5.5h-3c-.83 0-1.5.67-1.5 1.5v.5h7.21c.99 0 1.79-.8 1.79-1.79 0-.73-.45-1.39-1.12-1.66L14 15v-2.25c1.81 2.08 4.23 3.25 7 3.25z",
        SportType.HIIT to "m12 12.9-2.13 2.09c-.56.56-.87 1.29-.87 2.07C9 18.68 10.35 20 12 20s3-1.32 3-2.94c0-.78-.31-1.52-.87-2.07L12 12.9z m16 6-.44.55C14.38 8.02 12 7.19 12 5.3V2S4 6 4 13c0 2.92 1.56 5.47 3.89 6.86-.56-.79-.89-1.76-.89-2.8 0-1.32.52-2.56 1.47-3.5L12 10.1l3.53 3.47c.95.93 1.47 2.17 1.47 3.5 0 1.02-.31 1.96-.85 2.75 1.89-1.15 3.29-3.06 3.71-5.3.66-3.55-1.07-6.9-3.86-8.52z",
        SportType.TENNIS to "M19.52 2.49C17.18.15 12.9.62 9.97 3.55c-1.6 1.6-2.52 3.87-2.54 5.46-.02 1.58.26 3.89-1.35 5.5l-4.24 4.24 1.42 1.42 4.24-4.24c1.61-1.61 3.92-1.33 5.5-1.35s3.86-.94 5.46-2.54c2.92-2.93 3.4-7.21 1.06-9.55zm-9.2 9.19c-1.53-1.53-1.05-4.61 1.06-6.72s5.18-2.59 6.72-1.06c1.53 1.53 1.05 4.61-1.06 6.72s-5.18 2.59-6.72 1.06zM18 17c.53 0 1.04.21 1.41.59.78.78.78 2.05 0 2.83-.37.37-.88.58-1.41.58s-1.04-.21-1.41-.59c-.78-.78-.78-2.05 0-2.83.37-.37.88-.58 1.41-.58m0-2a3.998 3.998 0 0 0-2.83 6.83c.78.78 1.81 1.17 2.83 1.17a3.998 3.998 0 0 0 2.83-6.83A3.998 3.998 0 0 0 18 15z",
        SportType.SOCCER to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 3.3 1.35-.95a8.01 8.01 0 0 1 4.38 3.34l-.39 1.34-1.35.46L13 6.7V5.3zm-3.35-.95L11 5.3v1.4L7.01 9.49l-1.35-.46-.39-1.34a8.103 8.103 0 0 1 4.38-3.34zM7.08 17.11l-1.14.1A7.938 7.938 0 0 1 4 12c0-.12.01-.23.02-.35l1-.73 1.38.48 1.46 4.34-.78 1.37zm7.42 2.48c-.79.26-1.63.41-2.5.41s-1.71-.15-2.5-.41l-.69-1.49.64-1.1h5.11l.64 1.11-.7 1.48zM14.27 15H9.73l-1.35-4.02L12 8.44l3.63 2.54L14.27 15zm3.79 2.21-1.14-.1-.79-1.37 1.46-4.34 1.39-.47 1 .73c.01.11.02.22.02.34 0 1.99-.73 3.81-1.94 5.21z",
        SportType.GOLF to "M17 5.92 9 2v18H7v-1.73c-1.79.35-3 .99-3 1.73 0 1.1 2.69 2 6 2s6-.9 6-2c0-.99-2.16-1.81-5-1.97V8.98l6-3.06z",
        SportType.MARTIAL_ARTS to "m19.8 2-8.2 6.7-1.21-1.04 3.6-2.08L9.41 1 8 2.41l2.74 2.74L5 8.46l-1.19 4.29L6.27 17 8 16l-2.03-3.52.35-1.3L9.5 13l.5 9h2l.5-10L21 3.4z",
        SportType.UNSPECIFIED to "M11 18h2v-2h-2zm1-16C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2m0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8m0-14c-2.21 0-4 1.79-4 4h2c0-1.1.9-2 2-2s2 .9 2 2c0 2-3 1.75-3 5h2c0-2.25 3-2.5 3-5 0-2.21-1.79-4-4-4",
        // Jenis tambahan (gelombang 2): glyph unik; yang berbagi glyph
        // dengan jenis lain ada di SPORT_ICON_ALIASES.
        SportType.VIRTUAL_RUN to "M21 6H3c-1.1 0-2 .9-2 2v8c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2zm-10 7H8v3H6v-3H3v-2h3V8h2v3h3v2zm4.5 2c-.83 0-1.5-.67-1.5-1.5s.67-1.5 1.5-1.5 1.5.67 1.5 1.5-.67 1.5-1.5 1.5zm4-3c-.83 0-1.5-.67-1.5-1.5S18.67 9 19.5 9s1.5.67 1.5 1.5-.67 1.5-1.5 1.5z",
        SportType.VIRTUAL_RIDE to "m21.58 16.09-1.09-7.66A3.996 3.996 0 0 0 16.53 5H7.47C5.48 5 3.79 6.46 3.51 8.43l-1.09 7.66a2.545 2.545 0 0 0 4.32 2.16L9 16h6l2.25 2.25c.48.48 1.13.75 1.8.75 1.56 0 2.75-1.37 2.53-2.91zM11 11H9v2H8v-2H6v-1h2V8h1v2h2v1zm4-1c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1zm2 3c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1z",
        SportType.CANOE to "M20 21c-1.39 0-2.78-.47-4-1.32-2.44 1.71-5.56 1.71-8 0C6.78 20.53 5.39 21 4 21H2v2h2c1.38 0 2.74-.35 4-.99a8.752 8.752 0 0 0 8 0c1.26.65 2.62.99 4 .99h2v-2h-2zM3.95 19H4c1.6 0 3.02-.88 4-2 .98 1.12 2.4 2 4 2s3.02-.88 4-2c.98 1.12 2.4 2 4 2h.05l1.89-6.68c.08-.26.06-.54-.06-.78s-.34-.42-.6-.5L20 10.62V6c0-1.1-.9-2-2-2h-3V1H9v3H6c-1.1 0-2 .9-2 2v4.62l-1.29.42a1.007 1.007 0 0 0-.66 1.28L3.95 19zM6 6h12v3.97L12 8 6 9.97V6z",
        SportType.KITESURF to "M6 3c0-1.1.9-2 2-2s2 .9 2 2-.9 2-2 2-2-.9-2-2zm14.06-2h-2.12L15.5 3.44l1.06 1.06 3.5-3.5zM22 23v-2h-1c-1.04 0-2.08-.35-3-1-1.83 1.3-4.17 1.3-6 0-1.83 1.3-4.17 1.3-6 0-.91.65-1.96 1-3 1H2v2h1c1.03 0 2.05-.25 3-.75 1.89 1 4.11 1 6 0 1.89 1 4.11 1 6 0 .95.5 1.97.75 3 .75h1zm-1-9.72c0 1.44-2.19 3.62-5.04 5.58-.31.09-.63.14-.96.14-1.2 0-2.27-.66-3-1.5-.73.84-1.8 1.5-3 1.5-.94 0-1.81-.41-2.49-.99.46-.39.96-.78 1.49-1.17l-1.55-2.97A4.06 4.06 0 0 1 6 12V8c0-1.1.9-2 2-2h3c1.38 0 2.63-.56 3.54-1.46l1.41 1.41A7.018 7.018 0 0 1 11 8H9.6v3.5h2.8l1.69 1.88c1.95-.84 3.77-1.38 5.06-1.38.84 0 1.85.25 1.85 1.28zm-8.8.99-.7-.77-2.5.1.83 2.01c.59-.38 1.81-1.06 2.37-1.34z",
        SportType.NORDIC_SKI to "M19 23h-1.5v-9H19v9zM7.53 14H6l-2 9h1.53l2-9zm5.97-8.5c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zM9.8 8.9 7 23h2.1l1.8-8 2.1 2v6h2v-7.5l-2.1-2 .6-3C14.8 12 16.8 13 19 13v-2c-1.9 0-3.5-1-4.3-2.4l-1-1.6a2.145 2.145 0 0 0-2.65-.84L6 8.3V13h2V9.6l1.8-.7z",
        SportType.SKATEBOARD to "M13 3c0-1.1.9-2 2-2s2 .9 2 2-.9 2-2 2-2-.9-2-2zM7.25 22.5c-.41 0-.75.34-.75.75s.34.75.75.75.75-.34.75-.75-.34-.75-.75-.75zm8.5 0c-.41 0-.75.34-.75.75s.34.75.75.75.75-.34.75-.75-.34-.75-.75-.75zm3.49-3.5a.72.72 0 0 0-.59.3c-.55.73-1.42 1.2-2.4 1.2H16v-6l-4.32-2.67 1.8-2.89A6.507 6.507 0 0 0 19 12v-2c-1.85 0-3.44-1.12-4.13-2.72l-.52-1.21C14.16 5.64 13.61 5 12.7 5H7L4.5 9l1.7 1.06L8.1 7h2.35l-2.4 3.84c-.31.5-.39 1.11-.21 1.67l1.34 4.15-3.12 3.76c-.7-.16-1.3-.57-1.71-1.12a.749.749 0 1 0-1.2.9c.82 1.1 2.13 1.8 3.6 1.8h9.5c1.47 0 2.78-.7 3.6-1.8.1-.14.15-.3.15-.45 0-.39-.32-.75-.76-.75zM14 20.5H8.6l2.9-3.5-1-3.3 3.5 2.2v4.6z",
        SportType.ROCK_CLIMB to "m14 6-3.75 5 2.85 3.8-1.6 1.2C9.81 13.75 7 10 7 10l-6 8h22L14 6z",
        SportType.STAIR_STEPPER to "M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-1 5h-2.42v3.33H13v3.33h-2.58V18H6v-2h2.42v-3.33H11V9.33h2.58V6H18v2z",
        SportType.BOXING to "M7 20c0 .55.45 1 1 1h8c.55 0 1-.45 1-1v-3H7v3zM18 7c-.55 0-1 .45-1 1V5c0-1.1-.9-2-2-2H7c-1.1 0-2 .9-2 2v5.8c0 .13.01.26.04.39l.8 4c.09.47.5.8.98.8h10.36c.45 0 .89-.36.98-.8l.8-4c.03-.13.04-.26.04-.39V8c0-.55-.45-1-1-1zm-3 3H7V7h8v3z",
        SportType.CRICKET to "M15.05 12.81 6.56 4.32a.996.996 0 0 0-1.41 0L2.32 7.15a.996.996 0 0 0 0 1.41l8.49 8.49c.39.39 1.02.39 1.41 0l2.83-2.83a.996.996 0 0 0 0-1.41zm-.709 4.946 1.414-1.414 4.243 4.243-1.414 1.414z",
        // Jenis tambahan (gelombang 3, daftar Strava lengkap).
        SportType.BASKETBALL to "M17.09 11h4.86a9.951 9.951 0 0 0-1.54-4.4 5.987 5.987 0 0 0-3.32 4.4zM6.91 11a5.987 5.987 0 0 0-3.32-4.4A9.951 9.951 0 0 0 2.05 11h4.86zm8.16 0a7.994 7.994 0 0 1 4.06-6A9.969 9.969 0 0 0 13 2.05V11h2.07zm-6.14 0H11V2.05A9.943 9.943 0 0 0 4.87 5a7.994 7.994 0 0 1 4.06 6zm6.14 2H13v8.95A9.943 9.943 0 0 0 19.13 19a7.994 7.994 0 0 1-4.06-6zM3.59 17.4A6.029 6.029 0 0 0 6.91 13H2.05c.16 1.61.71 3.11 1.54 4.4zm13.5-4.4a5.987 5.987 0 0 0 3.32 4.4 9.951 9.951 0 0 0 1.54-4.4h-4.86zm-8.16 0a7.994 7.994 0 0 1-4.06 6A9.969 9.969 0 0 0 11 21.95V13H8.93z",
        SportType.VOLLEYBALL to "M6 4.01C3.58 5.84 2 8.73 2 12c0 1.46.32 2.85.89 4.11L6 14.31V4.01zm5 7.41V2.05c-1.06.11-2.07.38-3 .79v10.32l3-1.74zm1 1.73-8.11 4.68c.61.84 1.34 1.59 2.18 2.2L15 14.89l-3-1.74zm1-5.19v3.46l8.11 4.68c.42-.93.7-1.93.82-2.98L13 7.96zM8.07 21.2c1.21.51 2.53.8 3.93.8 3.34 0 6.29-1.65 8.11-4.16L17 16.04 8.07 21.2zm13.85-10.39c-.55-4.63-4.26-8.3-8.92-8.76v3.6l8.92 5.16z"
    )

    /** Jenis olahraga yang memakai glyph yang sama dengan jenis lain. */
    private val SPORT_ICON_ALIASES = mapOf(
        SportType.GRAVEL_RIDE to SportType.RIDE,
        SportType.STAND_UP_PADDLE to SportType.SURF,
        SportType.WINDSURF to SportType.SAIL,
        SportType.BACKCOUNTRY_SKI to SportType.SKI,
        SportType.INLINE_SKATE to SportType.ICE_SKATE,
        SportType.CROSSFIT to SportType.WEIGHT_TRAINING,
        SportType.ELLIPTICAL to SportType.WEIGHT_TRAINING,
        SportType.PILATES to SportType.YOGA,
        SportType.BADMINTON to SportType.TENNIS,
        SportType.TABLE_TENNIS to SportType.TENNIS,
        SportType.SQUASH to SportType.TENNIS,
        SportType.PICKLEBALL to SportType.TENNIS,
        SportType.HANDCYCLE to SportType.RIDE,
        SportType.E_MOUNTAIN_BIKE_RIDE to SportType.E_BIKE_RIDE,
        SportType.VELOMOBILE to SportType.RIDE,
        SportType.VIRTUAL_ROW to SportType.ROW,
        SportType.ROLLER_SKI to SportType.NORDIC_SKI,
        SportType.DANCE to SportType.YOGA,
        SportType.PADEL to SportType.TENNIS,
        SportType.RACQUETBALL to SportType.TENNIS,
        SportType.PHYSICAL_THERAPY to SportType.WEIGHT_TRAINING,
        SportType.WORKOUT to SportType.WEIGHT_TRAINING,
        SportType.HYBRID_RACING to SportType.WEIGHT_TRAINING
    )

    /**
     * Rasterizes a [SportType]'s Material glyph at [sizePx] px. The glyph
     * renders in its native Material black fill (same monochrome look as an
     * untinted Material icon in the app UI) on the white chip.
     */
    private fun sportIconBitmap(type: SportType, sizePx: Int, tint: Int = Color.BLACK): Bitmap {
        val key = "${type.name}|$sizePx|$tint"
        synchronized(_sportIconCache) { _sportIconCache[key] }?.let { return it }
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        (SPORT_ICON_PATHS[type] ?: SPORT_ICON_ALIASES[type]?.let { SPORT_ICON_PATHS[it] })?.let { d ->
            val path = PathParser.createPathFromPathData(d)
            path.transform(Matrix().apply { setScale(sizePx / 24f, sizePx / 24f) })
            Canvas(bmp).drawPath(
                path,
                Paint().apply { color = tint; isAntiAlias = true }
            )
        }
        synchronized(_sportIconCache) { _sportIconCache[key] = bmp }
        return bmp
    }

    /** White circular chip + sport glyph — Strava-style activity badge. */
    private fun drawSportIcon(c: Canvas, type: SportType, cx: Float, cy: Float, radius: Float) {
        c.drawCircle(cx, cy, radius, Paint().apply { color = WHITE; isAntiAlias = true })
        val iconPx = (radius * 2f * 0.58f).roundToInt().coerceAtLeast(8)
        val bmp = sportIconBitmap(type, iconPx)
        val half = iconPx / 2f
        c.drawBitmap(
            bmp, null,
            RectF(cx - half, cy - half, cx + half, cy + half),
            Paint().apply { isFilterBitmap = true; isAntiAlias = true }
        )
    }

    // ── Template 1: Map — Strava anatomy: FULL-BLEED map + overlay stats ──

    private fun drawMapTemplate(c: Canvas, ctx: android.content.Context, a: ActivityEntity, track: List<TrackPoint>, mapSnapshot: Bitmap?, mapBounds: LatLngBounds?) {
        if (mapSnapshot != null) {
            // Full-bleed center-crop: the map covers the ENTIRE card. Compute
            // the crop rect FIRST so the route overlay shares the same
            // coordinate space as the drawn pixels — the track must sit on
            // the map, not on the letterbox. (drawBitmap's src param takes an
            // integer Rect; the rounding error is sub-pixel, invisible.)
            val bmpW = mapSnapshot.width.toFloat()
            val bmpH = mapSnapshot.height.toFloat()
            val cardAspect = CARD_W.toFloat() / CARD_H
            val bmpAspect = bmpW / bmpH
            val srcRect: android.graphics.Rect
            val dstRect: RectF
            if (bmpAspect > cardAspect) {
                // bitmap wider than the card → crop the SIDES
                val visW = (bmpH * cardAspect).roundToInt()
                val left = ((bmpW - visW) / 2f).roundToInt()
                srcRect = android.graphics.Rect(left, 0, left + visW, mapSnapshot.height)
            } else {
                // bitmap taller → crop top/bottom, biased UP (keep the sky
                // out; maps have no sky, so bias keeps the route's center)
                val visH = (bmpW / cardAspect).roundToInt()
                val top = ((bmpH - visH) / 2f).roundToInt()
                srcRect = android.graphics.Rect(0, top, mapSnapshot.width, top + visH)
            }
            dstRect = RectF(0f, 0f, CARD_W.toFloat(), CARD_H.toFloat())
            c.drawBitmap(mapSnapshot, srcRect, dstRect, Paint().apply { isFilterBitmap = true; isAntiAlias = true })

            // Strava scrim: nearly CLEAR through the upper half — the map
            // stays the hero (user feedback 2026-09: the old 35%→77% ramp
            // made the map "almost disappear") — then deepens only under
            // the overlay text block (~60% down) to keep it legible.
            val scrim = LinearGradient(
                0f, 0f, 0f, CARD_H.toFloat(),
                intArrayOf(
                    Color.parseColor("#00000000"),
                    Color.parseColor("#0F000000"),
                    Color.parseColor("#73000000"),
                    Color.parseColor("#B3000000"),
                    Color.parseColor("#E6000000")
                ),
                floatArrayOf(0f, 0.35f, 0.60f, 0.80f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(dstRect, Paint().apply { shader = scrim })

            // Route overlay — the srcRect crop maps 1:1 onto the full card,
            // so drawing the track into the FULL canvas with the snapshot's
            // geographic bounds keeps it perfectly on the drawn tiles.
            if (track.size >= 2 && mapBounds != null) {
                MapSnapshotHelper.drawTrackOnCanvas(
                    canvas = c, trackPoints = track, bounds = mapBounds,
                    canvasLeft = 0f, canvasTop = 0f,
                    canvasRight = CARD_W.toFloat(), canvasBottom = CARD_H.toFloat(),
                    strokeWidth = 14f, color = TRACK_FILL,
                    casingColor = TRACK_CASE
                )
            }
        } else {
            // Fallback: brand gradient + faint grid (no network / snapshot failed)
            fillGradient(c, PRIMARY, DARK)
            drawMapGrid(c, Color.parseColor("#1AFFFFFF"))
            if (track.size >= 2) {
                drawRouteProportional(c, track, 100f, 120f, CARD_W - 100f, CARD_H * 0.55f, 14f, TRACK_FILL)
            }
        }

        // ── Overlay block (Strava anatomy): sport glyph + wordmark row,
        // title, then two rows of label-over-value stats — all drawn on the
        // map's dark scrim, nothing else between them and the viewer. ──
        val type = SportType.fromString(a.sportType)

        // Row 1: bare white sport glyph (left) + NYASAR wordmark (right).
        // Strava's story card shows exactly this pairing.
        val glyphSize = 64f
        val glyph = sportIconBitmap(type, glyphSize.roundToInt(), tint = WHITE)
        c.drawBitmap(glyph, null, RectF(80f, 1150f, 80f + glyphSize, 1150f + glyphSize), Paint().apply { isFilterBitmap = true })
        val wordP = textPaint(WORDMARK_SIZE, BOLD_TYPEFACE, WORDMARK_COLOR)
        val word = WORDMARK_TEXT
        c.drawText(word, CARD_W - 80f - wordP.measureText(word), 1150f + glyphSize * 0.78f, wordP)

        // Row 2: activity title (Strava-weight bold, ~64px).
        val nameP = textPaint(64f, BOLD_TYPEFACE, WHITE)
        c.drawText(ellipsize(a.name, CARD_W - 160f, nameP), 80f, 1310f, nameP)

        // Rows 3+4: the 2–3 stat columns, labels tiny, values huge —
        // auto-shrinking only for pathological cases (same helper as before).
        drawStatRow(
            c, ctx,
            columns = statColumns(ctx, a),
            leftX = 80f, rightX = CARD_W - 80f,
            labelBaselineY = 1400f, valueGap = 78f
        )

        // No extra watermark in this template — the NYASAR wordmark IS the
        // branding (drawn in row 1), drawing it twice would clutter the card.
    }

    // ── Template 2: Stats — transparent + Strava-stacked stats + centered route ──

    private fun drawStatsTemplate(c: Canvas, ctx: android.content.Context, a: ActivityEntity, track: List<TrackPoint>) {
        c.drawColor(Color.TRANSPARENT)
        drawTranslucentScrim(c) // Strava bakes a dark wash into its transparent cards

        // Strava anatomy for the transparent card (1:1): NO sport badge and
        // NO corner watermark — three stat blocks stacked HIGH on the card
        // (Distance → primary metric → Time), each a BOLD white label over a
        // big value, then the route centered below, then the brand wordmark
        // centered at the bottom. Transparent background stays fully clear.
        val cx = CARD_W / 2f
        val lbl = textPaint(36f, BOLD_TYPEFACE, 0xF2FFFFFF.toInt())
        val big = textPaint(96f, BOLD_TYPEFACE, WHITE)

        fun block(label: String, value: String, labelY: Float, valueY: Float) {
            c.drawText(label, cx - lbl.measureText(label) / 2, labelY, lbl)
            c.drawText(value, cx - big.measureText(value) / 2, valueY, big)
        }

        val dist = "%.2f km".format(a.distanceMeters / 1000.0)
        val dur = formatDuration(a.elapsedTimeMs)

        if (sportMetric(a) == ShareMetric.DURATION) {
            block(ctx.getString(R.string.share_stat_time), dur, CARD_H * 0.235f, CARD_H * 0.295f)
            block(ctx.getString(R.string.share_stat_moving_time), formatDuration(a.movingTimeMs), CARD_H * 0.375f, CARD_H * 0.435f)
        } else if (sportMetric(a) == ShareMetric.DISTANCE) {
            block(ctx.getString(R.string.share_stat_distance), dist, CARD_H * 0.235f, CARD_H * 0.295f)
            block(ctx.getString(R.string.share_stat_moving_time), formatDuration(a.movingTimeMs), CARD_H * 0.375f, CARD_H * 0.435f)
        } else {
            block(ctx.getString(R.string.share_stat_distance), dist, CARD_H * 0.235f, CARD_H * 0.295f)
            val primary = metricStat(ctx, a)
            block(primary.first, primary.second, CARD_H * 0.375f, CARD_H * 0.435f)
            block(ctx.getString(R.string.share_stat_time), dur, CARD_H * 0.515f, CARD_H * 0.575f)
        }

        // Route centered below the stats — green fill over dark casing (the
        // same two-layer trick as the map template; no orange in the palette).
        if (track.size >= 2) {
            drawRouteProportional(c, track, 280f, CARD_H * 0.62f, CARD_W - 280f, CARD_H * 0.78f, 12f, TRACK_FILL, TRACK_CASE)
        }

        // Centered brand wordmark, wide letter-spaced (Strava's logo slot).
        val wordP = textPaint(48f, BOLD_TYPEFACE, WORDMARK_COLOR).apply { letterSpacing = 0.18f }
        c.drawText(WORDMARK_TEXT, cx - wordP.measureText(WORDMARK_TEXT) / 2, CARD_H * 0.835f, wordP)
    }

    // ── Template 3: Dark Card — Strava anatomy: black grainy bg + green
    //    diagonal ribbon + inset map card with stats INSIDE its base ──

    private fun drawDarkCardTemplate(c: Canvas, ctx: android.content.Context, a: ActivityEntity, track: List<TrackPoint>, mapSnapshot: Bitmap?, mapBounds: LatLngBounds?) {
        // Near-black grainy backdrop (Strava's story uses noise grain; two
        // alpha layers of fine diagonal hatching read as grain at card size).
        c.drawColor(Color.parseColor("#121412"))
        val grainPaint = Paint().apply { color = Color.parseColor("#14FFFFFF"); strokeWidth = 2f }
        var gx = -CARD_H.toFloat()
        while (gx < CARD_W + CARD_H) {
            c.drawLine(gx, 0f, gx + CARD_H, CARD_H.toFloat(), grainPaint)
            gx += 7f
        }
        val grainPaint2 = Paint().apply { color = Color.parseColor("#0A000000"); strokeWidth = 2f }
        gx = -CARD_H.toFloat()
        while (gx < CARD_W + CARD_H) {
            c.drawLine(gx + 3f, 0f, gx + 3f + CARD_H, CARD_H.toFloat(), grainPaint2)
            gx += 11f
        }

        // Strava's signature diagonal ribbon — NYASAR GREEN, not orange
        // (user request). Two broad 45° bands sweeping behind the map card,
        // one wider upper-left → lower-right, one thinner lower-left → up.
        val ribbon = Paint().apply { color = Color.parseColor("#5A7562"); isAntiAlias = true }
        c.save()
        c.rotate(-45f, CARD_W / 2f, CARD_H / 2f)
        c.drawRect(-CARD_H.toFloat(), CARD_H * 0.10f, (CARD_W + CARD_H).toFloat(), CARD_H * 0.28f, ribbon)
        c.drawRect(-CARD_H.toFloat(), CARD_H * 0.86f, (CARD_W + CARD_H).toFloat(), CARD_H * 0.95f, ribbon)
        c.restore()

        // Inset map card — Strava's story proportions. Its aspect FOLLOWS
        // the snapshot bitmap (portrait 1080x1344) instead of the old
        // landscape rect: cover-cropping a portrait snapshot into a
        // landscape card shaved ~12% off the map's top AND bottom, and
        // computeBounds' capped padding puts the route's ends inside
        // exactly that shaved band — the route ran past both card edges
        // ("rute bablas", 2026-09 report). Card = bitmap aspect → drawn
        // 1:1 with no crop, so the full route always stays visible.
        val cardRect = if (mapSnapshot != null) {
            val w = CARD_W - 176f
            RectF(88f, 190f, CARD_W - 88f,
                190f + w * mapSnapshot.height.toFloat() / mapSnapshot.width.toFloat())
        } else {
            RectF(88f, 190f, CARD_W - 88f, CARD_H * 0.55f)
        }
        val cardRadius = 36f

        if (mapSnapshot != null) {
            // Center-crop the bitmap into the card area; MUST be computed
            // first so the route overlay shares the bitmap's coordinate space.
            val bmpW = mapSnapshot.width.toFloat()
            val bmpH = mapSnapshot.height.toFloat()
            val cardW = cardRect.width()
            val cardH = cardRect.height()
            val bmpAspect = bmpW / bmpH
            val cardAspect = cardW / cardH
            val destRect = if (bmpAspect > cardAspect) {
                val scaledW = cardH * bmpAspect
                val offsetX = (cardW - scaledW) / 2f
                RectF(cardRect.left + offsetX, cardRect.top, cardRect.left + offsetX + scaledW, cardRect.bottom)
            } else {
                val scaledH = cardW / bmpAspect
                val offsetY = (cardH - scaledH) / 2f
                RectF(cardRect.left, cardRect.top + offsetY, cardRect.right, cardRect.top + offsetY + scaledH)
            }

            c.save()
            val clipPath = Path().apply { addRoundRect(cardRect, cardRadius, cardRadius, Path.Direction.CW) }
            c.clipPath(clipPath)

            c.drawBitmap(mapSnapshot, null, destRect, null)

            // Dark scrim deepening toward the card's base — the stats block
            // sits on this (Strava draws its stats INSIDE the map card's
            // bottom edge, not below the card).
            val mapGradient = LinearGradient(
                0f, cardRect.top, 0f, cardRect.bottom,
                intArrayOf(
                    Color.parseColor("#00000000"),
                    Color.parseColor("#59000000"),
                    Color.parseColor("#E0000000")
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(destRect, Paint().apply { shader = mapGradient })

            if (track.size >= 2 && mapBounds != null) {
                MapSnapshotHelper.drawTrackOnCanvas(
                    canvas = c, trackPoints = track, bounds = mapBounds,
                    canvasLeft = destRect.left, canvasTop = destRect.top,
                    canvasRight = destRect.right, canvasBottom = destRect.bottom,
                    strokeWidth = 15f, color = TRACK_FILL,
                    casingColor = TRACK_CASE
                )
            }

            c.restore() // release clip

            // Hairline border (not clipped — full stroke visible)
            val borderPaint = Paint().apply {
                color = Color.parseColor("#26FFFFFF")
                style = Paint.Style.STROKE
                strokeWidth = 2f
                isAntiAlias = true
            }
            c.drawRoundRect(cardRect, cardRadius, cardRadius, borderPaint)
        } else {
            // Fallback: brand gradient card + route when no snapshot.
            val cardBg = Paint().apply { style = Paint.Style.FILL }
            val cardGradient = LinearGradient(
                cardRect.left, cardRect.top, cardRect.left, cardRect.bottom,
                intArrayOf(Color.parseColor("#E8E8E0"), Color.parseColor("#D0D0C8")),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            cardBg.shader = cardGradient
            c.drawRoundRect(cardRect, cardRadius, cardRadius, cardBg)
            if (track.size >= 2) {
                drawRouteProportional(c, track, cardRect.left + 50f, cardRect.top + 50f,
                    cardRect.right - 50f, cardRect.bottom - 50f, 15f, TRACK_COLOR_LIGHT_BG)
            }
        }

        // ── Stats INSIDE the map card's base (Strava draws them there) ──
        // Labels tiny white, values big bold — same auto-fit row helper.
        val statsBaseY = cardRect.bottom - 170f
        drawStatRow(
            c, ctx,
            columns = statColumns(ctx, a),
            leftX = cardRect.left + 40f, rightX = cardRect.right - 40f,
            labelBaselineY = statsBaseY, valueGap = 74f
        )

        // ── Below the card: centered title (no badge — Strava anatomy) ──
        // The taller portrait card pushes these down with it; maxOf keeps
        // the old layout when the shorter fallback (no-snapshot) card is
        // used.
        val nameP = textPaint(64f, BOLD_TYPEFACE, WHITE)
        val name = ellipsize(a.name, CARD_W - 160f, nameP)
        c.drawText(name, CARD_W / 2f - nameP.measureText(name) / 2,
            maxOf(cardRect.bottom + 110f, CARD_H * 0.635f), nameP)

        // ── Brand lockup: "Lihat aktivitasku di" + NYASAR wordmark ──
        val tagP = textPaint(40f, BOLD_TYPEFACE, 0xF2FFFFFF.toInt())
        val tag = ctx.getString(R.string.share_check_out)
        c.drawText(tag, CARD_W / 2f - tagP.measureText(tag) / 2, CARD_H * 0.815f, tagP)
        val wordP = textPaint(56f, BOLD_TYPEFACE, WORDMARK_COLOR).apply { letterSpacing = 0.18f }
        c.drawText(WORDMARK_TEXT, CARD_W / 2f - wordP.measureText(WORDMARK_TEXT) / 2, CARD_H * 0.87f, wordP)
    }

    // ── Template 4: Route — transparent + Strava anatomy: big centered
    //    route, wordmark, THREE centered stat columns, sport glyph ──

    private fun drawRouteTemplate(c: Canvas, ctx: android.content.Context, a: ActivityEntity, track: List<TrackPoint>) {
        c.drawColor(Color.TRANSPARENT)
        drawTranslucentScrim(c) // Strava's baked-in dark wash (see drawTranslucentScrim)

        // Strava's transparent route card (1:1): the route dominates the
        // upper half; then the brand wordmark; then Distance | Pace | Time
        // as a CENTERED group of label-over-value columns; then the sport
        // glyph centered underneath. Everything axis-centered like Strava.
        if (track.size >= 2) {
            drawRouteProportional(c, track, 150f, CARD_H * 0.13f, CARD_W - 150f, CARD_H * 0.52f, 14f, TRACK_FILL, TRACK_CASE)
        }

        // Brand wordmark, letter-spaced, centered.
        val wordP = textPaint(52f, BOLD_TYPEFACE, WORDMARK_COLOR).apply { letterSpacing = 0.18f }
        val cx = CARD_W / 2f
        c.drawText(WORDMARK_TEXT, cx - wordP.measureText(WORDMARK_TEXT) / 2, CARD_H * 0.585f, wordP)

        // Three stat columns in Strava order (Distance | Pace | Time),
        // centered as a GROUP: measure all columns first, then lay out
        // from the group's centered left edge. Labels bold white over
        // big values (Strava's label treatment).
        val lblP = textPaint(STAT_LABEL_SIZE, BOLD_TYPEFACE, 0xF2FFFFFF.toInt())
        val valP = textPaint(64f, BOLD_TYPEFACE, WHITE)
        val columns = if (sportMetric(a) == ShareMetric.DURATION) {
            listOf(
                ctx.getString(R.string.share_stat_time) to formatDuration(a.elapsedTimeMs),
                ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs)
            )
        } else if (sportMetric(a) == ShareMetric.DISTANCE) {
            listOf(
                ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0),
                ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs)
            )
        } else {
            listOf(
                ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0),
                metricStat(ctx, a),
                ctx.getString(R.string.share_stat_time) to formatDuration(a.elapsedTimeMs)
            )
        }
        val gap = 72f
        val widths = columns.map { maxOf(lblP.measureText(it.first), valP.measureText(it.second)) }
        val groupW = widths.sum() + gap * (columns.size - 1)
        var x = cx - groupW / 2f
        val labelY = CARD_H * 0.645f
        columns.forEachIndexed { i, (label, value) ->
            val colCx = x + widths[i] / 2f
            c.drawText(label, colCx - lblP.measureText(label) / 2, labelY, lblP)
            c.drawText(value, colCx - valP.measureText(value) / 2, labelY + 78f, valP)
            x += widths[i] + gap
        }

        // Sport glyph centered below the stats (bare white, Strava-style).
        val glyphSize = 76f
        val glyph = sportIconBitmap(SportType.fromString(a.sportType), glyphSize.roundToInt(), tint = WHITE)
        c.drawBitmap(
            glyph, null,
            RectF(cx - glyphSize / 2f, CARD_H * 0.70f, cx + glyphSize / 2f, CARD_H * 0.70f + glyphSize),
            Paint().apply { isFilterBitmap = true; isAntiAlias = true }
        )
    }

    // ── Template 5: Poster — Strava anatomy: ONE big centered route +
    //    wordmark, nothing else ──

    private fun drawGridTemplate(c: Canvas, ctx: android.content.Context, a: ActivityEntity, track: List<TrackPoint>) {
        c.drawColor(Color.TRANSPARENT)
        drawTranslucentScrim(c) // Strava's baked-in dark wash (see drawTranslucentScrim)

        // Strava's clean route poster (1:1): a single large route fills the
        // middle of the card and the brand wordmark sits centered beneath
        // it. No stats, no badge, no watermark — Strava reserves this card
        // for the SHAPE of the activity itself. (The template key stays
        // "grid" for backward compatibility; only its drawing changed.)
        if (track.size >= 2) {
            drawRouteProportional(c, track, 130f, CARD_H * 0.22f, CARD_W - 130f, CARD_H * 0.62f, 16f, TRACK_FILL, TRACK_CASE)
        }

        // Brand wordmark, letter-spaced, centered below the route.
        val wordP = textPaint(52f, BOLD_TYPEFACE, WORDMARK_COLOR).apply { letterSpacing = 0.18f }
        val cx = CARD_W / 2f
        c.drawText(WORDMARK_TEXT, cx - wordP.measureText(WORDMARK_TEXT) / 2, CARD_H * 0.685f, wordP)
    }

    // ── Template 6: Minimal — Strava anatomy: transparent bg, glyph +
    //    wordmark row, three left-aligned stat columns, nothing else ──

    private fun drawMinimalTemplate(c: Canvas, ctx: android.content.Context, a: ActivityEntity) {
        c.drawColor(Color.TRANSPARENT)
        drawTranslucentScrim(c) // Strava's baked-in dark wash (see drawTranslucentScrim)

        // Strava's minimal stats card (1:1): TRANSPARENT background; a
        // left-aligned row of the sport glyph beside the brand wordmark;
        // below it the three stat columns (Distance | Pace | Time) also
        // left-aligned. No title, no route, no watermark — the emptiness
        // is the design. (Was a solid-green centered card; Strava's sixth
        // card is the quiet one.)
        val leftX = 110f

        // Row 1: sport glyph + NYASAR wordmark side by side (Strava's
        // shoe + STRAVA lockup), vertically centered against each other.
        val glyphSize = 84f
        val glyphY = CARD_H * 0.405f
        val glyph = sportIconBitmap(SportType.fromString(a.sportType), glyphSize.roundToInt(), tint = WHITE)
        c.drawBitmap(
            glyph, null,
            RectF(leftX, glyphY, leftX + glyphSize, glyphY + glyphSize),
            Paint().apply { isFilterBitmap = true; isAntiAlias = true }
        )
        val wordP = textPaint(54f, BOLD_TYPEFACE, WORDMARK_COLOR).apply { letterSpacing = 0.14f }
        c.drawText(WORDMARK_TEXT, leftX + glyphSize + 30f, glyphY + glyphSize * 0.74f, wordP)

        // Row 2: three stat columns left-aligned from the same edge —
        // the shared stat-row helper gives Strava's bold-white labels over
        // big values and auto-shrinks for pathological lengths.
        val columns = if (sportMetric(a) == ShareMetric.DURATION) {
            listOf(
                ctx.getString(R.string.share_stat_time) to formatDuration(a.elapsedTimeMs),
                ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs)
            )
        } else if (sportMetric(a) == ShareMetric.DISTANCE) {
            listOf(
                ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0),
                ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs)
            )
        } else {
            listOf(
                ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0),
                metricStat(ctx, a),
                ctx.getString(R.string.share_stat_time) to formatDuration(a.elapsedTimeMs)
            )
        }
        drawStatRow(
            c, ctx,
            columns = columns,
            leftX = leftX, rightX = CARD_W - 90f,
            labelBaselineY = glyphY + glyphSize + 140f, valueGap = 74f
        )
    }

    // ── Template 7: Sticker — Strava anatomy: transparent bg (dark scrim
    //    baked in), glyph + wordmark row, TWO ROWS of three stat columns
    //    on a SHARED 3-column grid so columns align between rows ──

    private fun drawStickerTemplate(c: Canvas, ctx: android.content.Context, a: ActivityEntity, track: List<TrackPoint>) {
        c.drawColor(Color.TRANSPARENT)
        drawTranslucentScrim(c) // Strava's baked-in dark wash (see drawTranslucentScrim)

        // Strava's subscriber stats card (1:1 anatomy, free here): same
        // glyph + NYASAR lockup row as Minimal, then TWO rows of three
        // left-aligned columns — Row 1: Distance | Pace | Max Elev, Row 2:
        // Time | Elev Gain | Elev Loss. Pace swaps for Elev Gain when the
        // sport's primary metric isn't pace, mirroring statColumns().
        val leftX = 90f

        // Row 1: sport glyph + NYASAR wordmark (same lockup as Minimal).
        val glyphSize = 84f
        val glyphY = CARD_H * 0.38f
        val glyph = sportIconBitmap(SportType.fromString(a.sportType), glyphSize.roundToInt(), tint = WHITE)
        c.drawBitmap(
            glyph, null,
            RectF(leftX, glyphY, leftX + glyphSize, glyphY + glyphSize),
            Paint().apply { isFilterBitmap = true; isAntiAlias = true }
        )
        val wordP = textPaint(54f, BOLD_TYPEFACE, WORDMARK_COLOR).apply { letterSpacing = 0.14f }
        c.drawText(WORDMARK_TEXT, leftX + glyphSize + 30f, glyphY + glyphSize * 0.74f, wordP)

        // Six stats — label/value pairs, same typography as the other cards
        // (no arrows — Strava's subscriber card shows bare numbers).
        val rows: List<List<Pair<String, String>>> = if (sportMetric(a) == ShareMetric.DURATION || sportMetric(a) == ShareMetric.DISTANCE) {
            listOf(
                listOf(
                    ctx.getString(R.string.share_stat_time) to formatDuration(a.elapsedTimeMs),
                    ctx.getString(R.string.share_stat_moving_time) to formatDuration(a.movingTimeMs),
                    ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0)
                ),
                listOf(
                    ctx.getString(R.string.share_stat_elev_gain) to formatElevGain(a),
                    ctx.getString(R.string.share_stat_elev_loss) to formatElevLoss(a)
                )
            )
        } else {
            val primaryRaw = metricStat(ctx, a)
            val primary = primaryRaw.first to primaryRaw.second.removePrefix("\u2191")
            listOf(
                listOf(
                    ctx.getString(R.string.share_stat_distance) to "%.2f km".format(a.distanceMeters / 1000.0),
                    primary,
                    ctx.getString(R.string.share_stat_max_elev) to formatMaxElev(track)
                ),
                listOf(
                    ctx.getString(R.string.share_stat_time) to formatDuration(a.elapsedTimeMs),
                    ctx.getString(R.string.share_stat_elev_gain) to formatElevGain(a),
                    ctx.getString(R.string.share_stat_elev_loss) to formatElevLoss(a)
                )
            )
        }

        drawAlignedStatGrid(c, ctx, rows = rows, leftX = leftX,
            rightX = CARD_W - 90f, firstBaselineY = glyphY + glyphSize + 120f,
            rowPitch = 190f, startValueSize = 58f)
    }

    // ── Helpers ──

    /**
     * Draws a label-over-value stat row that always fits [leftX]..[rightX]:
     * values start at [STAT_VALUE_SIZE] and step down (min 56f) only for
     * pathological three-long-column cases — typical cards keep the full
     * Strava-style ratio (76f value vs 26f label ≈ 2.9x).
     */
    private fun drawStatRow(
        c: Canvas, ctx: android.content.Context,
        columns: List<Pair<String, String>>,
        leftX: Float, rightX: Float, labelBaselineY: Float, valueGap: Float
    ) {
        val gap = 44f
        val lblP = textPaint(STAT_LABEL_SIZE, BOLD_TYPEFACE, 0xF2FFFFFF.toInt())
        var valueSize = STAT_VALUE_SIZE
        var valP = textPaint(valueSize, BOLD_TYPEFACE, WHITE)
        fun colWidths(): List<Float> =
            columns.map { maxOf(lblP.measureText(it.first), valP.measureText(it.second)) }
        var widths = colWidths()
        while (widths.sum() + gap * (columns.size - 1) > rightX - leftX && valueSize > 56f) {
            valueSize -= 4f
            valP = textPaint(valueSize, BOLD_TYPEFACE, WHITE)
            widths = colWidths()
        }
        var x = leftX
        columns.forEachIndexed { i, (label, value) ->
            c.drawText(label, x, labelBaselineY, lblP)
            c.drawText(value, x, labelBaselineY + valueGap, valP)
            x += widths[i] + gap
        }
    }

    /**
     * Draws MULTIPLE stat rows on a SHARED 3-column grid: one auto-fit pass
     * sizes the value type and derives each column's x from the WIDEST cell
     * of that column across ALL rows — so row 2's Time sits exactly under
     * row 1's Distance, etc. Strava's subscriber card lays its six stats on
     * a true grid, not as two independent left-flowing rows.
     */
    private fun drawAlignedStatGrid(
        c: Canvas, ctx: android.content.Context,
        rows: List<List<Pair<String, String>>>,
        leftX: Float, rightX: Float, firstBaselineY: Float,
        rowPitch: Float, startValueSize: Float
    ) {
        val gap = 48f
        val lblP = textPaint(STAT_LABEL_SIZE, BOLD_TYPEFACE, 0xF2FFFFFF.toInt())
        var valueSize = startValueSize
        var valP = textPaint(valueSize, BOLD_TYPEFACE, WHITE)
        fun colWidths(): FloatArray {
            val n = rows.firstOrNull()?.size ?: return FloatArray(0)
            val w = FloatArray(n)
            rows.forEach { row -> row.forEachIndexed { i, cell ->
                w[i] = maxOf(w[i], lblP.measureText(cell.first), valP.measureText(cell.second))
            } }
            return w
        }
        var widths = colWidths()
        val cols = widths.size.coerceAtLeast(1)
        while (widths.sum() + gap * (cols - 1) > rightX - leftX && valueSize > 44f) {
            valueSize -= 4f
            valP = textPaint(valueSize, BOLD_TYPEFACE, WHITE)
            widths = colWidths()
        }
        val starts = FloatArray(cols)
        var x = leftX
        for (i in 0 until cols) {
            starts[i] = x
            x += widths[i] + gap
        }
        rows.forEachIndexed { r, row ->
            val labelBaselineY = firstBaselineY + r * rowPitch
            row.forEachIndexed { i, (label, value) ->
                var cellX = starts[i]
                if (i == cols - 1) {
                    cellX = minOf(cellX, rightX - maxOf(lblP.measureText(label), valP.measureText(value)))
                }
                c.drawText(label, cellX, labelBaselineY, lblP)
                c.drawText(value, cellX, labelBaselineY + 74f, valP)
            }
        }
    }

    /**
     * Bakes Strava's "darkened transparency" into the PNG: a semi-opaque
     * black wash (a touch heavier at the top and bottom edges) so the card
     * stays legible on bright story backgrounds — white, photos, anything.
     * The bitmap keeps partial alpha: what's baked is the DARKENING, not an
     * opaque backdrop — exactly how Strava's subscriber cards behave.
     */
    private fun drawTranslucentScrim(c: Canvas) {
        val scrim = LinearGradient(
            0f, 0f, 0f, CARD_H.toFloat(),
            intArrayOf(
                Color.parseColor("#8C000000"),
                Color.parseColor("#6B000000"),
                Color.parseColor("#6B000000"),
                Color.parseColor("#8C000000")
            ),
            floatArrayOf(0f, 0.30f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, CARD_W.toFloat(), CARD_H.toFloat(), Paint().apply { shader = scrim })
    }

    /** Small "Nyasar" wordmark, right-aligned at (xRight, yBaseline).
     *  No longer called by any template — every card now carries the bigger
     *  Strava-style branding (corner mark or centered lockup) — kept as a
     *  helper for future templates. */
    private fun drawWatermark(c: Canvas, ctx: android.content.Context, xRight: Float = CARD_W - 56f, yBaseline: Float = CARD_H - 56f) {
        val p = textPaint(WATERMARK_SIZE, BOLD_TYPEFACE, WATERMARK_COLOR)
        c.drawText(WATERMARK_TEXT, xRight - p.measureText(WATERMARK_TEXT), yBaseline, p)
    }

    /** Ellipsizes [text] with "…" so it never exceeds [maxWidthPx]. */
    private fun ellipsize(text: String, maxWidthPx: Float, p: Paint): String {
        if (p.measureText(text) <= maxWidthPx) return text
        var t = text
        while (t.isNotEmpty() && p.measureText("$t…") > maxWidthPx) t = t.dropLast(1)
        return "$t…"
    }

    /** Format duration with hours when applicable. */
    private fun formatDuration(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600; val m = (totalSec % 3600) / 60; val s = totalSec % 60
        return if (h > 0) "%dh %02dm".format(h, m) else "%dm %02ds".format(m, s)
    }

    private fun drawRouteProportional(
        c: Canvas, track: List<TrackPoint>,
        left: Float, top: Float, right: Float, bottom: Float,
        strokeW: Float, color: Int,
        casingColor: Int? = null
    ) {
        if (track.size < 2) return
        val minLat = track.minOf { it.lat }; val maxLat = track.maxOf { it.lat }
        val minLon = track.minOf { it.lon }; val maxLon = track.maxOf { it.lon }
        val lonSpan = (maxLon - minLon).takeIf { it > 0.0 } ?: 1.0
        val latSpan = (maxLat - minLat).takeIf { it > 0.0 } ?: 1.0
        val cosLat = cos(Math.toRadians((minLat + maxLat) / 2.0)).toFloat()
        val lonW = (lonSpan * cosLat).toFloat()
        val latH = latSpan.toFloat()
        val maxDim = maxOf(lonW, latH)
        val areaW = right - left
        val areaH = bottom - top
        val scale = if (maxDim > 0f) min(areaW / lonW, areaH / latH) else 1f
        val rw = lonW * scale
        val rh = latH * scale
        val ox = left + (areaW - rw) / 2f
        val oy = top + (areaH - rh) / 2f

        val paint = Paint().apply {
            this.color = color; style = Paint.Style.STROKE
            strokeWidth = strokeW; strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND; isAntiAlias = true
        }
        val path = Path()
        track.forEachIndexed { i, p ->
            val x = ox + (p.lon - minLon).toFloat() * cosLat * scale
            val y = oy + rh - (p.lat - minLat).toFloat() * scale
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        // Casing first (wider, dark) so the fill holds contrast on any
        // background — same two-layer trick as the map template.
        if (casingColor != null) {
            c.drawPath(path, Paint().apply {
                this.color = casingColor; style = Paint.Style.STROKE
                strokeWidth = strokeW * 1.7f; strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND; isAntiAlias = true
            })
        }
        c.drawPath(path, paint)
    }

    private fun drawMapGrid(c: Canvas, color: Int) {
        val paint = Paint().apply { this.color = color; strokeWidth = 1.5f }
        val sp = 60f
        var x = 0f; while (x <= CARD_W) { c.drawLine(x, 0f, x, CARD_H.toFloat(), paint); x += sp }
        var y = 0f; while (y <= CARD_H) { c.drawLine(0f, y, CARD_W.toFloat(), y, paint); y += sp }
    }

    private fun fillGradient(c: Canvas, top: Int, bottom: Int) {
        val g = LinearGradient(0f, 0f, 0f, CARD_H.toFloat(), intArrayOf(top, bottom),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        c.drawPaint(Paint().apply { shader = g })
    }

    /**
     * Roboto (font sistem Android) untuk teks Canvas, sama dengan teks UI.
     */
    private val BOLD_TYPEFACE: Typeface = Typeface.DEFAULT_BOLD

    private fun textPaint(size: Float, typeface: Typeface, color: Int) = Paint().apply {
        textSize = size; this.typeface = typeface; this.color = color; isAntiAlias = true
    }

    private fun pointCount(a: ActivityEntity): Int {
        // Approximate from distance — not exact but enough for display
        return (a.distanceMeters / 10.0).toInt().coerceAtLeast(1)
    }
}
