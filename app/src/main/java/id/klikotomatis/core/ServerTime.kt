package id.klikotomatis.core

enum class TimeSource { SHOPEE_AND_NTP, SHOPEE_ONLY, SHOPEE_DIFFERS_FROM_NTP, NTP_ONLY }

enum class SyncQuality { GOOD, FAIR, POOR }

/** Hasil sinkronisasi: `waktuServer = jamMonotonic + offsetNanos`. */
data class ServerTime(
    val offsetNanos: Long,
    /** Kesalahan terburuk yang mungkin saat diukur. */
    val errorNanos: Long,
    val source: TimeSource,
    val measuredAtNanos: Long,
    val shopeeRttNanos: Long?,
    val shopeeMinusNtpNanos: Long?,
) {
    fun serverNanos(mono: Long): Long = mono + offsetNanos
    fun toMono(serverEpochNanos: Long): Long = serverEpochNanos - offsetNanos

    /** Kristal jam HP meleset puluhan ppm, jadi ketidakpastian tumbuh seiring umur hasil. */
    fun errorAt(mono: Long): Long = errorNanos + (mono - measuredAtNanos).coerceAtLeast(0) / 1_000_000L * DRIFT_PPM

    fun quality(mono: Long): SyncQuality = when {
        errorAt(mono) <= 50 * NANOS_PER_MS -> SyncQuality.GOOD
        errorAt(mono) <= 150 * NANOS_PER_MS -> SyncQuality.FAIR
        else -> SyncQuality.POOR
    }

    /** Apakah hasil baru ini layak menggantikan [current]. Sinkron yang gagal separuh tidak merusak yang bagus. */
    fun shouldReplace(current: ServerTime?, now: Long): Boolean = when {
        current == null || current.quality(now) == SyncQuality.POOR -> true
        source == TimeSource.NTP_ONLY && current.source != TimeSource.NTP_ONLY -> false
        now - current.measuredAtNanos > 10 * 60 * NANOS_PER_SEC -> true
        else -> errorAt(now) <= current.errorAt(now) * 3 / 2
    }

    companion object {
        private const val DRIFT_PPM = 50L

        /**
         * Jam Shopee adalah acuan. NTP lebih halus, jadi dipakai mempertajam hanya bila letaknya di
         * dalam rentang yang diizinkan jam Shopee. Kalau berbeda, jam Shopee yang menang.
         */
        fun fuse(shopee: HttpDateResult?, ntp: OffsetBounds?, now: Long): ServerTime? {
            if (shopee == null) {
                return ntp?.let { of(it.mid, it, TimeSource.NTP_ONLY, now, null, null) }
            }
            val s = shopee.bounds
            if (ntp == null) return of(s.mid, s, TimeSource.SHOPEE_ONLY, now, shopee.medianRttNanos, null)
            val delta = s.mid - ntp.mid
            val both = s.intersect(ntp)
                ?: return of(s.mid, s, TimeSource.SHOPEE_DIFFERS_FROM_NTP, now, shopee.medianRttNanos, delta)
            val estimate = ntp.mid.coerceIn(both.lo, both.hi)
            return of(estimate, both, TimeSource.SHOPEE_AND_NTP, now, shopee.medianRttNanos, delta)
        }

        private fun of(est: Long, b: OffsetBounds, src: TimeSource, now: Long, rtt: Long?, delta: Long?) =
            ServerTime(est, maxOf(est - b.lo, b.hi - est), src, now, rtt, delta)
    }
}
