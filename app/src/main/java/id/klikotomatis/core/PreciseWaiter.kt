package id.klikotomatis.core

import java.util.concurrent.locks.LockSupport

/**
 * Menunggu sampai waktu monotonic tertentu dengan ketelitian di bawah 1 ms.
 *
 * Android boleh terlambat membangunkan thread yang tidur (sampai puluhan ms di latar belakang), jadi
 * thread dibangunkan lebih awal lalu berputar aktif di sisa waktu. Lama putaran mengikuti keterlambatan
 * yang benar-benar teramati di HP ini.
 */
class PreciseWaiter(
    private val clock: MonoClock,
    private val park: (Long) -> Unit = { LockSupport.parkNanos(it) },
    private val relax: () -> Unit = { Thread.yield() },
) {
    private var spin = MIN_SPIN

    /** @return true saat waktu tercapai, false kalau [keepWaiting] menjadi false lebih dulu. */
    inline fun waitUntil(target: Long, minSpin: Long = MIN_SPIN, keepWaiting: () -> Boolean): Boolean {
        while (keepWaiting()) {
            if (!step(target, minSpin)) return true
        }
        return false
    }

    /** Satu langkah tunggu. @return false kalau [target] sudah tercapai. */
    @PublishedApi
    internal fun step(target: Long, minSpin: Long): Boolean {
        val now = clock.now()
        val remaining = target - now
        if (remaining <= 0) return false
        val margin = maxOf(spin, minSpin)
        if (remaining > margin) {
            val nap = minOf(remaining - margin, MAX_NAP)
            park(nap)
            val late = clock.now() - now - nap
            spin = maxOf(late * 2, spin - spin / 8).coerceIn(MIN_SPIN, MAX_SPIN)
        } else {
            relax()
        }
        return true
    }

    companion object {
        const val MIN_SPIN = 2 * NANOS_PER_MS
        const val MAX_SPIN = 50 * NANOS_PER_MS
        const val MAX_NAP = 20 * NANOS_PER_MS
    }
}
