package com.nyasar.app.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Status Flyover ala Strava: putar/jeda, kecepatan 1x/2x/4x, bilah geser
 * progres, overlay statistik on/off, dan Re-Center kamera.
 *
 * Satu instance dipakai bersama oleh NyasarMapView (menggerakkan garis rute
 * dan kamera 3D) dan FlyoverOverlay (tombol + angka di atas peta).
 */
@Stable
class FlyoverController {
    /** Flyover sedang terbuka: loop animasi hidup, kontrol tampil. */
    var active by mutableStateOf(false)
        private set

    /** Sedang berjalan (true) atau dijeda (false). */
    var playing by mutableStateOf(false)
        private set

    /** Progres waktu linier 0..1 (posisi bilah geser). */
    var progress by mutableStateOf(0f)
        private set

    /** Kecepatan putar: 1x, 2x, 4x. */
    var speed by mutableStateOf(1f)
        private set

    /** Overlay statistik (judul, pace/speed, jarak, elevasi) tampil. */
    var statsVisible by mutableStateOf(true)
        private set

    /** Naik setiap Flyover dimulai — pemicu LaunchedEffect di peta. */
    var replayKey by mutableStateOf(0)
        private set

    internal var pendingSeek: Float? = null
    internal var pendingRestart = false
    internal var pendingRecenter = false

    /** Mulai Flyover baru dari titik mulai rute. Dipanggil tombol putar. */
    fun start() {
        progress = 0f
        playing = true
        active = true
        pendingSeek = null
        pendingRestart = false
        pendingRecenter = false
        replayKey++
    }

    /** Tutup Flyover (peta layar penuh ditutup). */
    fun stop() {
        active = false
        playing = false
        pendingSeek = null
        pendingRestart = false
    }

    /** Putar/jeda; bila sudah selesai, putar ulang dari awal. */
    fun togglePlay() {
        if (!active) return
        if (progress >= 0.999f) {
            pendingRestart = true
            playing = true
            progress = 0f
        } else {
            playing = !playing
        }
    }

    /** Naikkan kecepatan putar: 1x -> 2x -> 4x -> 1x. */
    fun cycleSpeed() {
        speed = when (speed) {
            1f -> 2f
            2f -> 4f
            else -> 1f
        }
    }

    /** Geser posisi Flyover ke [fraction] (0..1). Posisi dijeda di titik itu. */
    fun seek(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        progress = f
        playing = false
        pendingSeek = f
    }

    fun toggleStats() {
        statsVisible = !statsVisible
    }

    /** Kembalikan kamera ke sudut & zoom Flyover semula. */
    fun reCenter() {
        pendingRecenter = true
    }

    internal fun setProgress(fraction: Float) {
        progress = fraction.coerceIn(0f, 1f)
    }

    internal fun finish() {
        playing = false
        progress = 1f
    }
}
