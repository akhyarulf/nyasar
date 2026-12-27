package com.nyasar.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nyasar.app.BuildConfig
import com.nyasar.app.data.supabase.BrowseRepository
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.ui.browse.trackPath
import com.nyasar.app.ui.theme.RecordAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Static "hero" map preview for browse cards: a small raster-tile snapshot
 * (same upstream sources as the app's own basemap catalog) with the route
 * trace drawn on top — the Strava-style visual for a card list whose photo
 * slot was intentionally removed (Keputusan poin 1, PROJECT_CONTEXT.md).
 *
 * Tile source precedence:
 *  1. MapTiler "topo" raster tiles — only when MAPTILER_API_KEY is set
 *     (same key the map screens already use, from local.properties).
 *  2. OpenTopoMap keyless raster (catalog entry OPEN_TOPO_MAP upstream).
 *  3. No tiles at all: a pure-canvas polyline fallback (the previous card
 *     look) — also the LOADING and the FAILURE state.
 *
 * Offline/no-signal behavior: tiles are best-effort decoration. Any
 * failure degrades to the fallback silently — a browse card must never
 * error, block, or retry-loop (hiking context: no signal is normal).
 * Fetches run on Dispatchers.IO via produceState and are cancelled with
 * the composable when the card scrolls out of the LazyColumn viewport.
 *
 * Geometry: the snapshot camera fits the route bbox with the same Mercator
 * math as the raster path (see snapshotCameraFor for the abs() audit fix);
 * the trace overlay reads pixel positions straight from the rendered
 * snapshot (MapSnapshot.pixelForLatLng) so it can never drift.
 */

/** Slippy tile is 256px at scale 1. */
private const val TILE_PX = 256

/** Bbox-fit scales below this mean the route span needs a multi-MB source
 *  canvas — too expensive for a card; callers fall back to the plain
 *  polyline canvas (see computeStaticMapLayout). */
private const val MIN_SCALE = 0.575f

/** World-pixel Y for a latitude (normalized 0..1 world fraction * tiles * 256 happens at call sites). */
private fun mercY(latDeg: Double): Double {
    val s = sin(Math.toRadians(latDeg))
    return 0.5 - ln((1.0 + s) / (1.0 - s)) / (4.0 * Math.PI)
}

private fun lonToTile(lonDeg: Double, worldTiles: Int): Double =
    (lonDeg + 180.0) / 360.0 * worldTiles

private fun latToTile(latDeg: Double, worldTiles: Int): Double =
    mercY(latDeg) * worldTiles

/**
 * Pure layout math (no Android graphics) — internal so unit tests can pin
 * the chosen zoom/origin/tile set for known bboxes without an emulator.
 */
internal data class StaticMapLayout(
    val zoom: Int,
    /** View px per source px (0.575..1.15 by construction — see class doc). */
    val scale: Float,
    /** View origin in world pixels at [zoom]. */
    val originX: Double,
    val originY: Double,
    val sourceW: Int,
    val sourceH: Int
) {
    private val worldTiles: Int get() = 1 shl zoom

    fun sourceX(lon: Double): Double = lonToTile(lon, worldTiles) * TILE_PX - originX
    fun sourceY(lat: Double): Double = latToTile(lat, worldTiles) * TILE_PX - originY

    /** Tile (x, y) coords covering the whole source canvas — never a huge
     *  set: the zoom choice bounds the view to ~1-2 tiles per axis. */
    val tiles: List<Pair<Int, Int>>
        get() {
            val x0 = floor(originX / TILE_PX).toInt()
            val y0 = floor(originY / TILE_PX).toInt()
            val x1 = floor((originX + sourceW) / TILE_PX).toInt()
            val y1 = floor((originY + sourceH) / TILE_PX).toInt()
            val out = mutableListOf<Pair<Int, Int>>()
            for (y in y0..y1) for (x in x0..x1) out += x to y
            return out
        }
}

internal fun computeStaticMapLayout(
    points: List<TrackPoint>,
    viewW: Float,
    viewH: Float,
    maxZoom: Int
): StaticMapLayout? {
    if (points.size < 2 || viewW < 8f || viewH < 8f) return null
    val minLat = points.minOf { it.lat }.coerceIn(-85.05, 85.05)
    val maxLat = points.maxOf { it.lat }.coerceIn(-85.05, 85.05)
    val minLon = points.minOf { it.lon }
    val maxLon = points.maxOf { it.lon }
    val lonSpan = (maxLon - minLon).takeIf { it > 1e-9 } ?: return null
    // AUDIT FIX: abs() — mercY decreases as latitude grows, so the raw span
    // is negative; without abs this path ALSO ignored track height.
    val latSpanMerc = abs(mercY(maxLat) - mercY(minLat)).takeIf { it > 1e-12 } ?: return null

    // First zoom (from low) whose on-screen scale drops to <= 1.15 —
    // monotonic per zoom step (bbox px doubles, so scale halves), hence the
    // first hit is the most detailed zoom without visible upscaling.
    var zoom = 3
    var scale = Float.MAX_VALUE
    for (z in 3..maxZoom) {
        val wPx = lonSpan / 360.0 * (1 shl z) * TILE_PX
        val hPx = latSpanMerc * (1 shl z) * TILE_PX
        val s = min(viewW / wPx.toFloat(), viewH / hPx.toFloat())
        zoom = z
        scale = s
        if (s <= 1.15f) break
    }
    // Degenerate-extent handling (audit fix):
    //  - scale > 1.15 after the loop = TINY route (never broke — bbox far
    //    smaller than one tile even at maxZoom). Clamp to 1.15: the map
    //    shows the ~city-block area around the route (Strava does the same
    //    for very short activities) instead of a 1px stretched bitmap.
    //  - scale < MIN_SCALE = HUGE route (broke at low zoom with heavy tile
    //    downscale). Fitting it would need a multi-MB bitmap and 25+ tile
    //    requests for ONE card — return null and let the caller draw the
    //    canvas-polyline fallback instead. Roughly >40-50km spans.
    scale = scale.coerceAtMost(1.15f)
    if (scale < MIN_SCALE) return null
    val sourceW = ceil(viewW / scale).toInt()
    val sourceH = ceil(viewH / scale).toInt()
    val centerX = lonToTile((minLon + maxLon) / 2.0, 1 shl zoom) * TILE_PX
    val centerY = latToTile((minLat + maxLat) / 2.0, 1 shl zoom) * TILE_PX
    return StaticMapLayout(
        zoom = zoom,
        scale = scale,
        originX = centerX - sourceW / 2.0,
        originY = centerY - sourceH / 2.0,
        sourceW = sourceW,
        sourceH = sourceH
    )
}

/** Tile URL for one (x, y) at [layout]'s zoom from ONE named source.
 *  Sources are tried in order by [fetchTileWithFallback]:
 *   1. MapTiler "topo" — only when MAPTILER_API_KEY is set (CI/release
 *      builds don't get the key from local.properties, so often absent),
 *   2. OpenStreetMap standard raster — keyless, generous, real street/terrain
 *      context (the "peta kebaca" look users expect from a map hero),
 *   3. OpenTopoMap — keyless topo; throttles aggressively in practice
 *      (frequently answers 200 with a tiny placeholder tile), so it's LAST.
 *  x wraps around the world seam; y clamps (polar overdraw can request an
 *  out-of-range row that no server would serve). */
internal fun buildTileUrl(layout: StaticMapLayout, x: Int, y: Int, mapTilerKey: String, source: Int): String? {
    val z = layout.zoom
    val worldTiles = 1 shl z
    val wx = ((x % worldTiles) + worldTiles) % worldTiles
    val wy = y.coerceIn(0, worldTiles - 1)
    return when (source) {
        SRC_MAPTILER -> if (mapTilerKey.isNotBlank()) {
            "https://api.maptiler.com/maps/topo/$z/$wx/$wy.png?key=$mapTilerKey"
        } else null
        SRC_OSM -> "https://tile.openstreetmap.org/$z/$wx/$wy.png"
        else -> {
            val host = listOf("a", "b", "c")[(wx + wy).mod(3)]
            "https://$host.tile.opentopomap.org/$z/$wx/$wy.png"
        }
    }
}

internal const val SRC_MAPTILER = 0
internal const val SRC_OSM = 1
internal const val SRC_OPENTOPOMAP = 2

/**
 * Antrean boot renderer native untuk kartu Explore.
 *
 * Menunggu daftar diam saja belum cukup: begitu scroll berhenti, SEMUA kartu
 * yang baru masuk viewport lolos gerbang itu pada saat yang sama dan
 * mem-boot beberapa konteks GL sekaligus — beban yang sama besar dengan dulu,
 * hanya bergeser beberapa ratus milidetik. Semaphore ini membuat renderer
 * hidup satu per satu; hasil akhir di layar sama, tapi frame yang dikorbankan
 * per boot tidak bertumpuk.
 *
 * Izin dilepas lewat [releaseOnce] karena callback snapshot bisa datang lebih
 * dari sekali (sukses/gagal) dan kartu juga bisa dibuang dari komposisi di
 * tengah jalan.
 */
private object ExploreSnapshotQueue {
    private val permits = kotlinx.coroutines.sync.Semaphore(1)

    suspend fun acquire(): Unit = permits.acquire()

    fun releaseOnce(token: java.util.concurrent.atomic.AtomicBoolean) {
        if (token.compareAndSet(false, true)) permits.release()
    }
}

/**
 * Cache disk untuk snapshot kartu Explore — level dua di bawah
 * [StaticTileCache] yang hanya di memori.
 *
 * Tanpa ini, setiap app dibuka ulang semua peta kartu dirender dari nol
 * padahal isinya tidak berubah: GL boot + unduh tile + gambar trace. Dengan
 * ini pembukaan kedua hampir instan, dan kuota tile tidak terbuang.
 *
 * Semua method di sini IO-blocking — panggil HANYA dari Dispatchers.IO.
 * Kuncinya hash penuh dari [key] (bukan hashCode): tabrakan hash di sini
 * berarti kartu menampilkan peta rute yang salah, bukan sekadar cache miss.
 */
private object ExploreSnapshotDiskCache {
    private const val DIR = "explore_previews"
    private const val VERSION = 2
    private const val MAX_FILES = 80
    private const val PRUNE_TO = 60

    fun read(context: Context, key: String): Bitmap? = try {
        val file = fileFor(context, key)
        if (!file.exists()) {
            null
        } else {
            BitmapFactory.decodeFile(file.absolutePath)?.also {
                // Sentuh waktu akses: prune di bawah membuang yang paling lama
                // tidak dipakai, bukan yang paling dulu ditulis.
                file.setLastModified(System.currentTimeMillis())
            }
        }
    } catch (_: Exception) {
        null
    }

    fun write(context: Context, key: String, bitmap: Bitmap) {
        try {
            val file = fileFor(context, key)
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            file.setLastModified(System.currentTimeMillis())
            prune(context)
        } catch (_: Exception) {
            // Cache adalah optimisasi: gagal menulis tidak boleh menjatuhkan
            // kartu yang sudah berhasil dirender.
        }
    }

    private fun dir(context: Context): File = File(context.cacheDir, DIR).also { it.mkdirs() }

    private fun fileFor(context: Context, key: String): File =
        File(dir(context), "${key.hash()}.v$VERSION.png")

    /** Simpan maksimal [MAX_FILES] file, buang yang paling lama tak dipakai. */
    private fun prune(context: Context) {
        val files = dir(context).listFiles() ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - PRUNE_TO)
            .forEach { it.delete() }
    }

    /** Hash deterministik 128-bit dari string (MD5) sebagai nama file. */
    private fun String.hash(): String {
        val digest = java.security.MessageDigest.getInstance("MD5")
            .digest(toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/** Small in-memory cache so fling-scrolling the LazyColumn doesn't refetch
 *  tiles for cards that just left the viewport. Sized by BYTES (bitmap
 *  memory) and still bounded, but 24MB rather than 12MB: a 1:1 card bitmap
 *  is ~2.5MB, so 12MB covered only ~4 cards and switching tabs back to
 *  Explore re-rendered almost every visible card from scratch. */
private object StaticTileCache {
    val lru = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
}

/**
 * Static tile result — internal so the shared fallback fetcher can return it.
 */
internal sealed interface TileResult {
    data class Ok(val bitmap: Bitmap) : TileResult
    data object Failed : TileResult
}

private fun fetchTile(url: String): TileResult = try {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 4000
    conn.readTimeout = 4000
    // Identifiable UA — OpenStreetMap & OpenTopoMap usage policies ask for one.
    conn.setRequestProperty("User-Agent", "Nyasar/1.0 (Android; static route preview)")
    if (conn.responseCode != 200) {
        TileResult.Failed
    } else {
        conn.inputStream.use { stream ->
            // Reject placeholder tiles: throttled servers answer 200 with a
            // few-byte PNG (a real 256px raster tile is always >= ~1KB).
            val bmp = BitmapFactory.decodeStream(stream)
            if (bmp != null && bmp.byteCount > 512) TileResult.Ok(bmp) else TileResult.Failed
        }
    }
} catch (_: Exception) {
    TileResult.Failed
}

/** Fetch one tile trying sources in order: MapTiler (when keyed) → OSM →
 *  OpenTopoMap. First success wins. All-fail → Failed → card falls back to
 *  the canvas polyline (never an error state — offline is normal here). */internal fun fetchTileWithFallback(
    layout: StaticMapLayout,
    x: Int,
    y: Int,
    mapTilerKey: String
): TileResult {
    // Explicit TileResult type: `var last = TileResult.Failed` would infer
    // the data-object type and reject assignments of the Ok variant.
    var last: TileResult = TileResult.Failed
    for (source in intArrayOf(SRC_MAPTILER, SRC_OSM, SRC_OPENTOPOMAP)) {
        val url = buildTileUrl(layout, x, y, mapTilerKey, source) ?: continue
        last = fetchTile(url)
        if (last is TileResult.Ok) return last
    }
    return last
}

/** Compose the base map + route trace into one bitmap, or null on ANY tile
 *  failure (partial maps look broken — fall back to the canvas instead). */
internal fun renderStaticMap(
    layout: StaticMapLayout,
    points: List<TrackPoint>,
    tiles: Map<Pair<Int, Int>, Bitmap>,
    traceColorArgb: Int,
    traceStrokeSourcePx: Float
): Bitmap? {
    val out = Bitmap.createBitmap(layout.sourceW, layout.sourceH, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    layout.tiles.forEach { (x, y) ->
        val bmp = tiles[x to y] ?: return null
        canvas.drawBitmap(bmp, (x * TILE_PX - layout.originX).toFloat(), (y * TILE_PX - layout.originY).toFloat(), paint)
    }
    val trace = AndroidPath().apply {
        points.forEachIndexed { i, p ->
            val sx = layout.sourceX(p.lon).toFloat()
            val sy = layout.sourceY(p.lat).toFloat()
            if (i == 0) moveTo(sx, sy) else lineTo(sx, sy)
        }
    }
    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = traceStrokeSourcePx
    paint.strokeJoin = AndroidPaint.Join.ROUND
    paint.strokeCap = AndroidPaint.Cap.ROUND
    paint.color = traceColorArgb
    // Dark casing under the colored trace = readable on any basemap.
    canvas.drawPath(trace, paint.apply { strokeWidth = traceStrokeSourcePx + traceStrokeSourcePx * 0.9f; color = 0xD91A1F1A.toInt() })
    canvas.drawPath(trace, paint.apply { strokeWidth = traceStrokeSourcePx; color = traceColorArgb })
    // Start/end dots.
    paint.style = AndroidPaint.Style.FILL
    listOf(points.first(), points.last()).forEach { p ->
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(layout.sourceX(p.lon).toFloat(), layout.sourceY(p.lat).toFloat(), traceStrokeSourcePx * 1.5f, paint)
        paint.color = traceColorArgb
        canvas.drawCircle(layout.sourceX(p.lon).toFloat(), layout.sourceY(p.lat).toFloat(), traceStrokeSourcePx * 0.8f, paint)
    }
    return out
}

/**
 * State daftar tempat kartu ini hidup (Explore, Saved), atau null kalau kartu
 * berdiri sendiri (detail rute). Dipakai untuk menunda boot MapSnapshotter
 * selama daftar masih bergerak: mem-boot renderer native di tengah gestur
 * scroll adalah tersendat yang paling terasa, dan kartu yang cuma melintas
 * memang tidak perlu peta sama sekali.
 *
 * compositionLocalOf (bukan static): host cukup mengisi sekali per layar dan
 * pembacanya tetap tidak ikut merekomposisi saat nilainya berubah.
 */
val LocalFeedScrollState = compositionLocalOf<LazyListState?> { null }

@Composable
fun StaticMapPreview(
    polyline: String,
    modifier: Modifier = Modifier,
    maxZoom: Int = 14,
    /** Naikkan angka ini untuk memutar ulang animasi garis rute. */
    replayKey: Int = 0,
    /** URL gambar peta kecil yang sudah dirender saat rute dipublikasikan
     *  (gaya Strava: gambar disimpan di Supabase Storage). Bila ada dan
     *  termuat, gambar ini langsung dipakai; bila gagal, kembali ke render
     *  lokal (snapshot MapLibre) seperti sebelumnya. */
    thumbnailUrl: String? = null
) {
    val points = remember(polyline) { BrowseRepository.decodeTrack(polyline) }
    // Garis rute gaya Strava: oranye solid dari aksen rekam Nyasar, tanpa
    // casing. Bentuk, penanda, dan animasinya mengikuti Strava.
    val traceColor = RecordAccent
    val fallbackBg = MaterialTheme.colorScheme.surfaceVariant
    val density = LocalDensity.current
    // Trace stroke in VIEW px (converted to bitmap px inside the renderer).
    // 3dp: at 2.5 the line lost its edge once the map had any texture under
    // it, and the trace is the only thing the map card is actually showing.
    val strokeViewPx = with(density) { 3.dp.toPx() }
    val apiKey = BuildConfig.MAPTILER_API_KEY
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedListState = LocalFeedScrollState.current
    // Snapshot 1:1 dengan pixel view. Dulu 2x lalu diperkecil lagi oleh
    // Canvas di bawah — padahal Canvas sudah menggambar dalam pixel fisik,
    // jadi 2x tidak menambah ketajaman sama sekali: hasilnya hanya bitmap
    // ~10 MB per kartu (4x memori, 4x kerja GL, plus resample saat gambar).
    val pixelRatio = 1f

    var canvasW by remember { mutableStateOf(0f) }
    var canvasH by remember { mutableStateOf(0f) }
    var rendered by remember { mutableStateOf<Bitmap?>(null) }
    // true = bitmap hasil fallback raster yang garisnya sudah di-bake.
    var bitmapHasTrace by remember { mutableStateOf(false) }
    // Gambar peta kecil dari server (bila ada). Gagal sekali → render lokal.
    var thumbnail by remember(thumbnailUrl) { mutableStateOf<Bitmap?>(null) }
    var thumbnailFailed by remember(thumbnailUrl) { mutableStateOf(thumbnailUrl == null) }
    // Thumbnail server sudah membawa garis rute yang di-bake (tidak bisa
    // dianimasikan). Begitu pengguna menekan tombol putar 2D, kartu beralih
    // ke render lokal (peta dasar saja + garis Compose) supaya garis rute
    // benar-benar memutar ulang dari awal ke akhir.
    var replayRequested by remember(polyline) { mutableStateOf(false) }
    val allowLocalRender = thumbnailUrl == null || thumbnailFailed || replayRequested

    LaunchedEffect(thumbnailUrl) {
        val url = thumbnailUrl ?: return@LaunchedEffect
        rendered = null
        bitmapHasTrace = false
        val mem = RouteThumbCache.memory.get(url)
        if (mem != null) {
            thumbnail = mem
            thumbnailFailed = false
            return@LaunchedEffect
        }
        val bmp = withContext(Dispatchers.IO) { RouteThumbCache.load(context, url) }
        if (bmp != null) {
            RouteThumbCache.memory.put(url, bmp)
            thumbnail = bmp
            thumbnailFailed = false
        } else {
            thumbnailFailed = true
        }
    }

    DisposableEffect(points, canvasW, canvasH, traceColor, thumbnailUrl, thumbnailFailed, replayRequested) {
        val w = canvasW
        val h = canvasH
        var snapshotter: MapSnapshotter? = null
        var startJob: Job? = null
        // Izin antrean harus dilepas juga saat kartu dibuang dari komposisi
        // (snapshotter di-cancel tanpa callback sukses/gagal).
        var queueToken: java.util.concurrent.atomic.AtomicBoolean? = null
        if (allowLocalRender && points.size >= 2 && w >= 8f && h >= 8f) {
            // Snapshot kini peta dasar saja — garis rute digambar Compose di
            // atasnya supaya bisa dianimasikan. "ofm3-": bitmap lama masih
            // menyimpan garis di dalam gambarnya. Varian "ofm3r-" = fallback
            // raster yang garisnya di-bake (tidak dianimasikan).
            val suffix = "${points.hashCode()}-${w.toInt()}x${h.toInt()}"
            val baseKey = "ofm3-$suffix"
            val bakedKey = "ofm3r-$suffix"
            val cachedBase = StaticTileCache.lru.get(baseKey)
            val cachedBaked = if (cachedBase == null) StaticTileCache.lru.get(bakedKey) else null
            val cached = cachedBase ?: cachedBaked
            if (cached != null) {
                bitmapHasTrace = cachedBaked != null
                rendered = cached
            } else {
                // Snapshotter baru dimulai setelah jeda singkat. Membuat
                // MapSnapshotter berarti mem-boot renderer native MapLibre +
                // konteks GL di main thread; dulu kartu-kartu pertama Explore
                // memulainya satu per kartu pada frame yang sama dengan
                // transisi tab dari Map — itu sumber tersendat yang paling
                // terasa. Jeda ini juga membuat kartu yang hanya melintas saat
                // scroll cepat tidak pernah memulai snapshotter sama sekali,
                // karena job-nya dibatalkan begitu kartu keluar komposisi.
                startJob = scope.launch {
                    // Tunggu sampai daftar diam dulu. snapshotFlow membaca
                    // isScrollInProgress di luar komposisi, jadi menunggunya
                    // tidak membuat kartu (atau daftar) merekomposisi; job
                    // ini ikut batal kalau kartu keluar viewport sebelum
                    // daftar berhenti.
                    feedListState?.let { state ->
                        snapshotFlow { state.isScrollInProgress }.first { !it }
                    }
                    delay(SNAPSHOT_START_DELAY_MS)

                    // Level dua: cache disk. Dibaca SEBELUM menyentuh renderer,
                    // supaya pembukaan app berikutnya tidak perlu GL maupun
                    // unduh tile sama sekali untuk kartu yang sama.
                    val diskBase = withContext(Dispatchers.IO) {
                        ExploreSnapshotDiskCache.read(context, baseKey)
                    }
                    if (diskBase != null) {
                        StaticTileCache.lru.put(baseKey, diskBase)
                        bitmapHasTrace = false
                        rendered = diskBase
                        return@launch
                    }
                    val diskBaked = withContext(Dispatchers.IO) {
                        ExploreSnapshotDiskCache.read(context, bakedKey)
                    }
                    if (diskBaked != null) {
                        StaticTileCache.lru.put(bakedKey, diskBaked)
                        bitmapHasTrace = true
                        rendered = diskBaked
                        return@launch
                    }

                    // Satu renderer hidup pada satu waktu (lihat
                    // ExploreSnapshotQueue). acquire() suspending dan
                    // cancellable: kartu yang sudah keluar viewport tidak
                    // pernah ikut memegang giliran.
                    ExploreSnapshotQueue.acquire()
                    val token = java.util.concurrent.atomic.AtomicBoolean(false)
                    queueToken = token
                    if (!isActive) {
                        ExploreSnapshotQueue.releaseOnce(token)
                        return@launch
                    }

                    // Primary engine: MapLibre MapSnapshotter with the SAME
                    // keyless OpenFreeMap Liberty style the app's real map
                    // screens use (proven reachable from devices). No API key,
                    // no per-tile HTTP, no throttle placeholders.
                    val camera = snapshotCameraFor(points, w, h, maxZoom)
                    snapshotter = MapSnapshotter(
                        context,
                        MapSnapshotter.Options(w.toInt(), h.toInt())
                            .withStyleBuilder(Style.Builder().fromUri(SNAPSHOT_STYLE_URL))
                            .withCameraPosition(camera)
                            .withPixelRatio(pixelRatio)
                    ).also { snap ->
                        snap.start(
                            { snapshot ->
                                // Peta dasar saja; garis rute dianimasikan oleh
                                // Compose di atasnya (lihat drawRouteTrace).
                                scope.launch {
                                    val bmp = withContext(Dispatchers.Default) {
                                        try {
                                            snapshot.bitmap.copy(Bitmap.Config.ARGB_8888, true)
                                        } catch (_: Exception) {
                                            null
                                        }
                                    }
                                    if (bmp != null) {
                                        StaticTileCache.lru.put(baseKey, bmp)
                                        bitmapHasTrace = false
                                        rendered = bmp
                                        withContext(Dispatchers.IO) {
                                            ExploreSnapshotDiskCache.write(context, baseKey, bmp)
                                        }
                                    }
                                    // Render selesai → giliran renderer berikutnya.
                                    ExploreSnapshotQueue.releaseOnce(token)
                                }
                            },
                            { _ ->
                                // Snapshotter failed (offline first launch, style
                                // unreachable): fall back to the direct raster
                                // tile chain, then the plain polyline canvas.
                                scope.launch {
                                    val bmp = withContext(Dispatchers.IO) {
                                        renderRasterFallback(points, w, h, maxZoom, apiKey, strokeViewPx, traceColor)
                                    }
                                    if (bmp != null) {
                                        StaticTileCache.lru.put(bakedKey, bmp)
                                        bitmapHasTrace = true
                                        rendered = bmp
                                        withContext(Dispatchers.IO) {
                                            ExploreSnapshotDiskCache.write(context, bakedKey, bmp)
                                        }
                                    }
                                    // Gagal render juga mengembalikan giliran,
                                    // kalau tidak antrean berhenti selamanya.
                                    ExploreSnapshotQueue.releaseOnce(token)
                                }
                            }
                        )
                    }
                }
            }
        }
        onDispose {
            startJob?.cancel()
            snapshotter?.cancel()
            queueToken?.let { ExploreSnapshotQueue.releaseOnce(it) }
        }
    }

    // Bitmap dibungkus SEKALI per snapshot, bukan per frame: asImageBitmap()
    // di dalam blok Canvas dulu mengalokasikan objek baru setiap kali kartu
    // digambar, dan kartu digambar ulang tiap frame selama scroll.
    val thumbImage = remember(thumbnail) { thumbnail?.asImageBitmap() }
    val renderedImage = remember(rendered) { rendered?.asImageBitmap() }

    // Proyeksi titik ke piksel view memakai kamera yang sama dengan yang
    // diminta snapshotCameraFor — jadi garis menempel di tile, dan bitmap yang
    // dimuat dari cache pun tetap punya koordinat garis tanpa perlu disimpan.
    val projectedPx = remember(points, canvasW, canvasH, maxZoom) {
        if (points.size >= 2 && canvasW >= 8f && canvasH >= 8f) {
            projectPointsForCamera(points, canvasW, canvasH, maxZoom)
        } else null
    }
    val tracePath = remember(points, projectedPx, canvasW, canvasH) {
        when {
            canvasW < 8f || canvasH < 8f -> null
            projectedPx != null -> flatPointsPath(projectedPx)
            else -> trackPath(points, canvasW, canvasH)
        }
    }
    // Animasi gaya Strava: garis menggambar dirinya sekali dari awal ke akhir.
    val traceProgress = remember { Animatable(0f) }
    val growthDurationMs = remember(points) { adaptiveLineGrowthDurationMs(points) }
    LaunchedEffect(points, replayKey) {
        if (replayKey > 0) replayRequested = true
        // Kartu thumbnail: tunggu peta dasar hasil render lokal siap dulu,
        // baru garis rute mulai menggambar (kalau tidak, animasi selesai
        // sebelum peta tampil dan putaran terlihat diam).
        if (replayKey > 0 && thumbnailUrl != null && !thumbnailFailed) {
            snapshotFlow { rendered != null }.first { it }
        }
        traceProgress.snapTo(0f)
        traceProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = growthDurationMs.toInt(),
                easing = FastOutSlowInEasing
            )
        )
    }

    Canvas(
        modifier = modifier
            .onSizeChanged {
                canvasW = it.width.toFloat()
                canvasH = it.height.toFloat()
            }
            .drawBehind {
                // Fallback (also the loading state): tinted canvas +
                // polyline — the previous card look, so the list is never
                // blank while the map renders or when there is no signal.
                drawRect(fallbackBg)
                val dstSize = IntSize(size.width.toInt(), size.height.toInt())
                if (thumbImage != null && !replayRequested) {
                    // Gambar dari server sudah berisi peta + garis rute.
                    drawImage(
                        image = thumbImage,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(thumbImage.width, thumbImage.height),
                        dstOffset = IntOffset.Zero,
                        dstSize = dstSize,
                        filterQuality = FilterQuality.Medium
                    )
                    return@drawBehind
                }
                renderedImage?.let { bmp ->
                    // Map ready → draw the base map. FilterQuality.None:
                    // bitmap-nya sudah dibuat seukuran canvas, jadi resample
                    // hanya membuang waktu per frame.
                    drawImage(
                        image = bmp,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bmp.width, bmp.height),
                        dstOffset = IntOffset.Zero,
                        dstSize = dstSize,
                        filterQuality = FilterQuality.None
                    )
                }
                // Snapshot peta dasar dan state loading memakai garis animasi
                // Compose; fallback raster sudah membawa garisnya sendiri.
                val showTrace = renderedImage == null || !bitmapHasTrace
                val path = tracePath
                if (showTrace && path != null && !path.isEmpty) {
                    drawRouteTrace(path = path, progress = traceProgress.value)
                }
            }
    ) { }
}

/** OpenFreeMap Liberty — keyless, unlimited (see BasemapCatalog), and the
 *  same style the app's interactive map screens already load successfully. */
internal const val SNAPSHOT_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

/**
 * Cache gambar peta kecil rute publik (diunggah saat publish ke Supabase
 * Storage): memori + disk. Gagal sekali per URL per sesi tidak dicoba ulang
 * berulang kali — pemanggil langsung memakai render lokal.
 */
private object RouteThumbCache {
    val memory = LruCache<String, Bitmap>(24)
    private val failed = java.util.Collections.synchronizedSet(HashSet<String>())
    private const val MAX_FILES = 200

    fun load(context: Context, url: String): Bitmap? {
        if (url in failed) return null
        val dir = File(context.cacheDir, "route_thumbs").also { it.mkdirs() }
        val name = Integer.toHexString(url.hashCode())
        val file = File(dir, "$name.webp")
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { bmp ->
                file.setLastModified(System.currentTimeMillis())
                return bmp
            }
        }
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = true
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    if (code == 404 || code == 403 || code == 400) failed.add(url)
                    return null
                }
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.size > 400_000) {
                    failed.add(url)
                    return null
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp == null) {
                    failed.add(url)
                    null
                } else {
                    try {
                        file.writeBytes(bytes)
                        prune(dir)
                    } catch (_: Exception) {
                    }
                    bmp
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun prune(dir: File) {
        val files = dir.listFiles() ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_FILES + 40)
            .forEach { it.delete() }
    }
}

/** Jeda sebelum snapshotter sebuah kartu dimulai. 240ms > durasi transisi tab
 *  (NyasarMotion.BASE_MS = 220): boot renderer native + konteks GL tidak
 *  pernah jatuh di frame yang sama dengan animasi masuk Explore, dan kartu
 *  yang cuma melintas saat scroll cepat tidak pernah memulainya sama sekali.
 *  Selama jeda ini kartu tetap menampilkan fallback polyline, bukan kosong. */
private const val SNAPSHOT_START_DELAY_MS = 240L

/** Camera fitting [points]' bbox into a w×h view with a small margin.
 *
 *  AUDIT FIX (track-terpotong): mercY is north-anchored, so mercY(maxLat) -
 *  mercY(minLat) is NEGATIVE for every normal bbox — the old takeIf{>0}
 *  always fell back to 1e-5 and the fit zoom ignored the track's height
 *  entirely (tall point-to-point routes got zoomed ~2.6x past the card and
 *  clipped top/bottom). abs() restores the real Mercator span.
 *
 *  Pure math for the camera fit; the on-bitmap trace overlay itself reads
 *  pixel positions from the rendered snapshot (pixelForLatLng), not from
 *  this math. */
internal fun snapshotCameraFor(
    points: List<TrackPoint>,
    viewW: Float,
    viewH: Float,
    maxZoom: Int
): CameraPosition {
    val minLat = points.minOf { it.lat }.coerceIn(-85.05, 85.05)
    val maxLat = points.maxOf { it.lat }.coerceIn(-85.05, 85.05)
    val minLon = points.minOf { it.lon }
    val maxLon = points.maxOf { it.lon }
    val lonSpan = (maxLon - minLon).takeIf { it > 1e-9 } ?: 1e-4
    val latSpanMerc = abs(mercY(maxLat) - mercY(minLat)).takeIf { it > 1e-12 } ?: 1e-5
    // Largest integer zoom where the bbox still FITS inside the view.
    //
    // Pencarian TIDAK berhenti di plafon tile pemanggil (maxZoom + 2, default
    // 16): snapshot di sini memakai style vektor yang tetap merender detail
    // jalan jauh melewati z16. Berhenti di 16 itulah sebabnya satu putaran
    // 4 km keliling lapangan tampil sebagai kotak ~20px, bukan sebagai loop
    // (screenshot perangkat 2026-11). Di z19 putaran yang sama memenuhi kartu.
    var zoom = 3
    for (z in 3..maxOf(maxZoom + 2, SNAPSHOT_FIT_MAX_ZOOM)) {
        val wPx = lonSpan / 360.0 * (1 shl z) * SNAPSHOT_WORLD_PX
        val hPx = latSpanMerc * (1 shl z) * SNAPSHOT_WORLD_PX
        if (wPx > viewW || hPx > viewH) break
        zoom = z
    }
    // Fractional zoom-out = margin so the trace isn't glued to the card
    // edges (same visual padding the 80px newLatLngBounds gave the real map).
    //
    // Tightly-bounded routes get less of it: a 500m loop already fills only a
    // small patch at its fit zoom, and the blanket 0.45 zoom-out shrank it
    // into a speck. Same reason the ceiling is 17 rather than 16 — for short
    // routes one extra level is the difference between a route and a dot.
    val smallBbox = zoom >= 15
    val fitted = zoom - if (smallBbox) 0.15 else 0.45
    return CameraPosition.Builder()
        .target(LatLng((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0))
        .zoom(
            fitted.coerceAtMost(
                if (smallBbox) SNAPSHOT_FIT_MAX_ZOOM.toDouble() else 16.0
            )
        )
        .build()
}

/** Path view-piksel dari array datar x,y (lihat [projectPointsForCamera]). */
private fun flatPointsPath(flat: FloatArray): Path {
    val path = Path()
    var i = 0
    while (i + 1 < flat.size) {
        if (i == 0) path.moveTo(flat[i], flat[i + 1]) else path.lineTo(flat[i], flat[i + 1])
        i += 2
    }
    return path
}

/** Proyeksi [points] ke piksel view untuk kamera yang sama dengan yang
 *  diminta [snapshotCameraFor]: Web-Mercator, ubin dunia 512px, tanpa rotasi. */
internal fun projectPointsForCamera(
    points: List<TrackPoint>,
    viewW: Float,
    viewH: Float,
    maxZoom: Int
): FloatArray {
    val camera = snapshotCameraFor(points, viewW, viewH, maxZoom)
    val world = SNAPSHOT_WORLD_PX * 2.0.pow(camera.zoom)
    // Pusat camera.target = tengah bbox yang sama dipakai snapshotCameraFor.
    val centerLat = (points.minOf { it.lat }.coerceIn(-85.05, 85.05) +
        points.maxOf { it.lat }.coerceIn(-85.05, 85.05)) / 2.0
    val centerLon = (points.minOf { it.lon } + points.maxOf { it.lon }) / 2.0
    val centerX = (centerLon + 180.0) / 360.0 * world
    val centerY = mercY(centerLat) * world
    val out = FloatArray(points.size * 2)
    points.forEachIndexed { i, p ->
        val wx = (p.lon + 180.0) / 360.0 * world
        val wy = mercY(p.lat) * world
        out[i * 2] = (viewW / 2.0 + (wx - centerX)).toFloat()
        out[i * 2 + 1] = (viewH / 2.0 + (wy - centerY)).toFloat()
    }
    return out
}

/** World pixels per zoom-0 tile in the GL/Mercator model used for the fit. */
private const val SNAPSHOT_WORLD_PX = 512.0

/** Plafon zoom untuk kamera snapshot.
 *
 *  Tile vektor di-overzoom dengan baik melewati z14, dan rute yang benar-benar
 *  kecil (satu lapangan, satu blok) baru terbaca sebagai bentuk di sekitar
 *  z19. Nilai ini hanya dipakai jalur snapshot vektor; jalur raster tetap
 *  memakai plafon tile pemanggil karena sumber tile-nya memang berhenti di
 *  sana. */
private const val SNAPSHOT_FIT_MAX_ZOOM = 19

/** Copies the snapshotter's base map and draws the route trace + start/end
 *  dots on top with the same casing/stroke look the raster path uses.
 *
 *  [projectedPx] holds x,y pixel positions interleaved, already projected by
 *  the engine (production passes MapSnapshot.pixelForLatLng results). No
 *  local world-pixel math is involved, so the trace CANNOT drift off the
 *  rendered basemap; projection stays on the caller's thread and only this
 *  bitmap copy + draw is meant to run off it. Must not be called on the main
 *  thread: [base] is a multi-MB ARGB_8888 copy. */
internal fun drawTraceOnSnapshot(
    base: Bitmap,
    projectedPx: FloatArray,
    ratio: Float,
    strokeViewPx: Float,
    traceColorArgb: Int
): Bitmap? {
    if (projectedPx.size < 4) return null
    val out = base.copy(Bitmap.Config.ARGB_8888, true) ?: return null
    val canvas = AndroidCanvas(out)
    val trace = AndroidPath()
    var i = 0
    while (i < projectedPx.size) {
        if (i == 0) trace.moveTo(projectedPx[i], projectedPx[i + 1])
        else trace.lineTo(projectedPx[i], projectedPx[i + 1])
        i += 2
    }
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeJoin = AndroidPaint.Join.ROUND
        strokeCap = AndroidPaint.Cap.ROUND
    }
    // Batas atas 5f, bukan 10f: dengan snapshot 1:1 (ratio 1) bitmap px ==
    // view px, sedangkan dulu ratio 2 membuat cap 10 bitmap px hanya ~5 px di
    // layar. Menjaga cap di 5 membuat ketebalan trace di kartu tidak berubah
    // saat snapshot diperkecil ke resolusi asli.
    val stroke = (strokeViewPx * ratio).coerceIn(3f, 5f)
    // Dark casing under the colored trace = readable on any basemap. Near-
    // opaque and tighter than before: the old 67%-alpha halo turned into a
    // grey smudge around the line on light terrain instead of separating it.
    paint.strokeWidth = stroke + stroke * 0.9f
    paint.color = 0xD91A1F1A.toInt()
    canvas.drawPath(trace, paint)
    paint.strokeWidth = stroke
    paint.color = traceColorArgb
    canvas.drawPath(trace, paint)
    // Start/end dots.
    paint.style = AndroidPaint.Style.FILL
    listOf(0, projectedPx.size - 2).forEach { idx ->
        val x = projectedPx[idx]
        val y = projectedPx[idx + 1]
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(x, y, stroke * 1.5f, paint)
        paint.color = traceColorArgb
        canvas.drawCircle(x, y, stroke * 0.8f, paint)
    }
    return out
}

/** Direct raster-tile fallback (MapTiler→OSM→OpenTopoMap), used only when
 *  the MapLibre snapshotter itself fails. Must run off the main thread. */
internal fun renderRasterFallback(
    points: List<TrackPoint>,
    w: Float,
    h: Float,
    maxZoom: Int,
    mapTilerKey: String,
    strokeViewPx: Float,
    traceColor: androidx.compose.ui.graphics.Color
): Bitmap? {
    val layout = computeStaticMapLayout(points, w, h, maxZoom) ?: return null
    val coords = layout.tiles
    val fetched = coords.associateWith { (x, y) -> fetchTileWithFallback(layout, x, y, mapTilerKey) }
    val tiles = fetched.mapNotNull { (coord, res) -> (res as? TileResult.Ok)?.let { coord to it.bitmap } }
    if (tiles.size != coords.size) return null
    return renderStaticMap(
        layout = layout,
        points = points,
        tiles = tiles.toMap(),
        traceColorArgb = traceColor.copy(alpha = 1f).toArgbCompat(),
        traceStrokeSourcePx = (strokeViewPx / layout.scale).coerceIn(2f, 6f)
    )
}

/** Color -> ARGB int for the android.graphics paint side. */
private fun androidx.compose.ui.graphics.Color.toArgbCompat(): Int =
    (alpha * 255f).toInt().shl(24) or
        (red * 255f).toInt().shl(16) or
        (green * 255f).toInt().shl(8) or
        (blue * 255f).toInt()
