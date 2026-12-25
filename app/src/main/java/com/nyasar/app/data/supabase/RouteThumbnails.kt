package com.nyasar.app.data.supabase

import com.nyasar.app.BuildConfig

/**
 * Gambar peta kecil rute publik (gaya Strava): digambar SEKALI di HP
 * pengunggah saat rute dipublikasikan, lalu disimpan di bucket publik
 * `route-gpx` yang sudah ada (tanpa migration/bucket baru) di
 * `{userId}/{routeId}.webp`. Kartu Explore dan hero Detail rute publik
 * memuat URL ini lebih dulu sebelum kembali ke render lokal bila gagal.
 */
object RouteThumbnails {

    /** Bucket publik yang sama dengan GPX (migration 0003) — upload hanya di
     *  folder milik sendiri, baca bebas. */
    const val BUCKET = "route-gpx"

    fun objectPath(userId: String, routeId: String): String = "$userId/$routeId.webp"

    /** URL publik gambar kecil, atau null bila kredensial/ID tidak lengkap. */
    fun publicUrl(userId: String, routeId: String): String? {
        if (userId.isBlank() || routeId.isBlank()) return null
        val base = BuildConfig.SUPABASE_URL.trimEnd('/')
        if (base.isBlank()) return null
        return "$base/storage/v1/object/public/$BUCKET/${objectPath(userId, routeId)}"
    }
}
