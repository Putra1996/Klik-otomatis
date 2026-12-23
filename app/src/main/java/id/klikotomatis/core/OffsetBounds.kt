package id.klikotomatis.core

const val NANOS_PER_MS = 1_000_000L
const val NANOS_PER_SEC = 1_000_000_000L

/** Jam monotonic (tidak pernah mundur atau melompat). Di Android: `SystemClock.elapsedRealtimeNanos()`. */
fun interface MonoClock {
    fun now(): Long
}

/**
 * Rentang nilai yang mungkin untuk `offset = waktuServer - jamMonotonic` (nanodetik).
 *
 * Batas ini diturunkan dari sebab-akibat (server menjawab setelah permintaan dikirim dan sebelum
 * jawaban diterima), jadi nilai sebenarnya pasti di dalamnya selama jam server konsisten.
 */
data class OffsetBounds(val lo: Long, val hi: Long) {
    val mid: Long get() = lo + (hi - lo) / 2
    val width: Long get() = hi - lo

    fun intersect(other: OffsetBounds): OffsetBounds? {
        val l = maxOf(lo, other.lo)
        val h = minOf(hi, other.hi)
        return if (l <= h) OffsetBounds(l, h) else null
    }
}

/** Irisan yang disepakati sampel terbanyak. */
data class Agreement(val bounds: OffsetBounds, val agreeing: Int, val total: Int)

/**
 * Algoritma Marzullo: cari rentang yang didukung sampel paling banyak, sehingga satu server yang
 * jamnya ngawur tidak merusak hasil.
 */
fun bestAgreement(all: List<OffsetBounds>): Agreement? {
    if (all.isEmpty()) return null
    val edges = ArrayList<Pair<Long, Int>>(all.size * 2)
    for (b in all) {
        edges += b.lo to 0 // buka
        edges += b.hi to 1 // tutup
    }
    edges.sortWith(compareBy({ it.first }, { it.second }))
    var depth = 0
    var best = 0
    var result: OffsetBounds? = null
    for (i in edges.indices) {
        if (edges[i].second == 0) {
            depth++
            if (depth >= best) {
                // Sisi berikutnya selalu ada karena rentang ini belum ditutup.
                val candidate = OffsetBounds(edges[i].first, edges[i + 1].first)
                val current = result
                if (depth > best || current == null || candidate.width < current.width) result = candidate
                best = depth
            }
        } else {
            depth--
        }
    }
    return result?.let { Agreement(it, best, all.size) }
}
