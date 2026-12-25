package com.nyasar.app.data.supabase

import android.content.Context
import android.util.Log
import com.nyasar.app.BuildConfig
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.map.RouteThumbnailRenderer
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.storage.Storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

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

    private const val TAG = "RouteThumbnails"

    /**
     * Isi gambar WebP untuk rute publik LAMA yang belum punya gambar, memakai
     * sesi login pemiliknya (tanpa kunci service_role). Dipanggil saat pemilik
     * membuka Detail rute miliknya; tidak pernah mengganggu tampilan — semua
     * kegagalan hanya dicatat dan rute tetap memakai cara lama (render lokal).
     *
     * Hanya menulis bila file belum ada: HEAD ke URL publik dulu, jadi rute
     * yang gambarnya sudah dibuat saat publish tidak digambar ulang. Upload
     * masuk folder `{userId}/` milik pemanggil, sesuai aturan bucket.
     *
     * @return true bila gambar baru berhasil dibuat dan diunggah.
     */
    suspend fun healMissing(
        client: SupabaseClient,
        context: Context,
        routeId: String,
        userId: String,
        track: List<TrackPoint>
    ): Boolean {
        if (routeId.isBlank() || userId.isBlank() || track.size < 2) return false
        return try {
            val url = publicUrl(userId, routeId) ?: return false
            val exists = withContext(Dispatchers.IO) { existsAt(url) }
            if (exists) return false
            val webp = RouteThumbnailRenderer.renderWebP(context, track) ?: return false
            withContext(Dispatchers.IO) {
                val bucket = client.pluginManager.getPlugin(Storage)[BUCKET]
                bucket.upload(objectPath(userId, routeId), webp)
            }
            Log.i(TAG, "thumbnail created for routes/$routeId")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "thumbnail heal failed for routes/$routeId: ${e.message}")
            false
        }
    }

    /** Cek apakah objek publik sudah ada (HEAD, timeout pendek). */
    private fun existsAt(url: String): Boolean {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
            }
            try {
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            false
        }
    }
}
