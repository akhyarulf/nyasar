package com.nyasar.app.map

import android.content.Context

/**
 * Abstraction over "where map tiles/styles come from".
 *
 * The navigation engine, off-route detection, GPX parsing, and storage
 * layers NEVER reference MapTiler (or any provider) directly. They only
 * ever see a lat/lon track and a GPS position. The map layer is the only
 * place a provider name appears, and it is reached exclusively through
 * this interface + [TileProviderFactory].
 *
 * To add a new provider (OpenFreeMap, MapTiler, a future self-hosted
 * tileserver, etc.) implement this interface and register it in
 * [TileProviderFactory]. Nothing else in the app needs to change.
 */
interface TileProvider {

    /** Stable id used for persistence (settings, offline region metadata). */
    val id: String

    /** Human readable name shown in Settings. */
    val displayName: String

    /**
     * Returns a MapLibre-compatible style URL (or inline style JSON string
     * prefixed with the style: scheme handled by [resolveStyleUri]) for the
     * given style variant (e.g. "outdoor", "satellite"). Implementations
     * that require an API key read it from BuildConfig / local.properties,
     * never hardcoded.
     */
    fun styleUrl(variant: StyleVariant = StyleVariant.OUTDOOR): String

    /**
 * Resolve a specific entry from the Nyasar basemap catalog
 * ([BasemapEntry]) to a MapLibre-ready style URI:
 *  - vector entry with a hosted style URL -> that URL
 *  - Liberty Satellite -> Nyasar-built inline Liberty-derived vector style
 *    on top of an imagery source (see [RasterStyleJson.libertySatelliteStyle])
 *  - raster entry -> generated inline raster style ([RasterStyleJson.build])
 *  - bundled vector entry (IGN France) -> inline data-URI style
 *    ([RasterStyleJson.build])
 *
 * [context] is only needed for asset-backed entries; passing null for
 * those falls back to a plain raster build.
 */
fun styleUrlFor(entry: BasemapEntry, context: Context? = null): String = when {
    entry == BasemapEntry.AUTO_THEME ->
        styleUrlFor(entry.resolveForTheme(NyasarMapTheme.isDarkTheme), context)
    entry == BasemapEntry.LIBERTY_SATELLITE -> {
        // Fix (root cause of "Liberty Satellite shows nothing", now
        // confirmed end-to-end — verified by fetching MapTiler's real
        // tiles: https://api.maptiler.com/maps/satellite/256/{z}/{x}/{y}.jpg
        // was the wrong API family (Maps API, not a valid mapId there).
        // MapTiler's raw satellite imagery is served via their separate
        // Tiles API — no tileSize segment, no file extension:
        //   https://api.maptiler.com/tiles/{tilesId}/{z}/{x}/{y}?key=...
        // Dataset id is satellite-v2 — confirmed two ways: (1) fetching
        // MapTiler's own https://api.maptiler.com/maps/satellite-v4/
        // style.json shows its "satellite" raster source still points at
        // .../tiles/satellite-v2/tiles.json (v4 names the STYLE product,
        // not a separate raster tileset — there is no satellite-v4 raster
        // dataset to request directly), and (2) manually loading
        // https://api.maptiler.com/tiles/satellite-v2/1/1/1?key=... in a
        // browser returns real satellite imagery. satellite-v2 (imagery
        // only, no labels/roads) is correct for this entry specifically
        // because it layers imagery underneath the Liberty vector overlay
        // for labels/roads — a hybrid dataset here would double up every
        // road and place label, once from the imagery and once from the
        // Liberty overlay on top of it.
        val apiKey = com.nyasar.app.BuildConfig.MAPTILER_API_KEY
        val imageryUrl = if (apiKey.isNotBlank()) {
            "https://api.maptiler.com/tiles/satellite-v2/{z}/{x}/{y}?key=$apiKey"
        } else null
        com.nyasar.app.map.providers.RasterStyleJson.libertySatelliteStyle(imageryUrl)
    }
    // Bundled custom style (Strava-like outdoor light/dark) wins when a
    // Context is available to read the asset; without one, fall back to the
    // remote upstream style URL below instead of failing.
    entry.assetPath != null && context != null ->
        com.nyasar.app.map.providers.RasterStyleJson.build(entry, context)
    entry.styleUrl != null -> entry.styleUrl
    entry.assetPath != null ->
        com.nyasar.app.map.providers.RasterStyleJson.build(entry)
    // P3K audit fix — THE root cause of "OpenStreetMap/OpenTopoMap/
    // OpenHikingMap/CyclOSM look identical in the picker": these 4
    // entries are plain raster (rasterUrl/rasterUrls set, styleUrl=null,
    // assetPath=null, requiresMapTilerKey=false), so NONE of the branches
    // above or below ever matched them. They fell all the way through to
    // the catch-all `else -> styleUrl(StyleVariant.OUTDOOR)` at the
    // bottom — the SAME shared default-provider style for all four,
    // regardless of each entry's own distinct rasterUrl/rasterUrls. That
    // silent fallthrough, not RasterStyleJson.build() itself (which was
    // already correct per-entry), is why they rendered identically.
    // isRaster is true exactly when rasterUrl or rasterUrls is set, so
    // this branch now explicitly routes every plain-raster entry to its
    // own inline style built from its own tile template.
    entry.isRaster ->
        com.nyasar.app.map.providers.RasterStyleJson.build(entry)
    // Explicit branch for entries whose only real source IS the default
    // provider's style (currently just OSM_TOPO — see its
    // requiresMapTilerKey doc). Named explicitly here so it's a
    // deliberate choice, not indistinguishable from an unconfigured/
    // placeholder entry falling through by accident.
    entry.requiresMapTilerKey -> styleUrl(StyleVariant.TOPO)
    // Defensive fallback only — no current catalog entry reaches this
    // (every entry above either has styleUrl, assetPath, isRaster, or
    // requiresMapTilerKey set). Kept so a future entry added without one
    // of those degrades to *something* renderable instead of crashing,
    // rather than being relied upon as the normal path for any entry.
    else -> styleUrl(StyleVariant.OUTDOOR)
}

    /** Whether this provider currently has the credentials/config needed to work. */
    fun isConfigured(): Boolean

    /**
     * Whether this provider's style/tiles can be pre-downloaded for a
     * bounding box via MapLibre's OfflineManager. All providers we ship
     * with support this since MapLibre's offline system works off any
     * vector/raster style URL — it's provider-agnostic by construction.
     */
    val supportsOfflineDownload: Boolean get() = true
}

enum class StyleVariant {
    OUTDOOR,
    SATELLITE,
    TOPO
}
