package com.nyasar.app.recording

/**
 * Formatter metrik aktivitas yang dipakai bersama oleh layar detail aktivitas,
 * kartu riwayat, dan generator share card — supaya angka untuk satu aktivitas
 * selalu sama di semua permukaan.
 */
object SportMetrics {

    /** Tempo per km dari waktu bergerak, mis. "5:32 /km". */
    fun formatPacePerKm(distanceMeters: Double, movingTimeMs: Long): String {
        if (distanceMeters <= 0.0 || movingTimeMs <= 0L) return "- /km"
        val paceMinPerKm = (movingTimeMs / 60000.0) / (distanceMeters / 1000.0)
        val pm = paceMinPerKm.toInt()
        val ps = ((paceMinPerKm - pm) * 60).toInt()
        return "%d:%02d /km".format(pm, ps)
    }

    /** Tempo renang per 100 m dari waktu bergerak, mis. "2:05 /100m". */
    fun formatPacePer100m(distanceMeters: Double, movingTimeMs: Long): String {
        if (distanceMeters <= 0.0 || movingTimeMs <= 0L) return "- /100m"
        val paceSecPer100 = (movingTimeMs / 1000.0) / (distanceMeters / 100.0)
        val pm = (paceSecPer100 / 60).toInt()
        val ps = (paceSecPer100 - pm * 60).toInt()
        return "%d:%02d /100m".format(pm, ps)
    }

    /** Tempo dayung per 500 m dari waktu bergerak, mis. "2:05 /500m". */
    fun formatPacePer500m(distanceMeters: Double, movingTimeMs: Long): String {
        if (distanceMeters <= 0.0 || movingTimeMs <= 0L) return "- /500m"
        val paceSecPer500 = (movingTimeMs / 1000.0) / (distanceMeters / 500.0)
        val pm = (paceSecPer500 / 60).toInt()
        val ps = (paceSecPer500 - pm * 60).toInt()
        return "%d:%02d /500m".format(pm, ps)
    }

    /** Kecepatan rata-rata km/jam: pakai nilai tercatat, atau hitung ulang
     *  dari jarak/waktu bergerak bila nilai tercatat tidak tersedia. */
    fun avgSpeedKmh(recorded: Double?, distanceMeters: Double, movingTimeMs: Long): Double? {
        if (recorded != null && recorded > 0.0) return recorded
        if (distanceMeters <= 0.0 || movingTimeMs <= 0L) return null
        return (distanceMeters / 1000.0) / (movingTimeMs / 3_600_000.0)
    }

    /** Kecepatan km/jam, mis. "12.4 km/jam". "—" bila tidak ada data. */
    fun formatSpeedKmh(recorded: Double?, distanceMeters: Double, movingTimeMs: Long): String =
        avgSpeedKmh(recorded, distanceMeters, movingTimeMs)?.let { "%.1f km/jam".format(it) } ?: "—"

    /** Format durasi: "1h 05m" bila ada jam, selain itu "12m 34s". */
    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%dh %02dm".format(h, m) else "%dm %02ds".format(m, s)
    }
}
