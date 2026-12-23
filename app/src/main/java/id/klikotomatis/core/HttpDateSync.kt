package id.klikotomatis.core

import java.io.IOException

/** Satu jawaban HTTP: kapan dikirim, kapan byte pertama diterima, dan detik di header `Date`. */
data class DateSample(val sentNanos: Long, val receivedNanos: Long, val serverEpochSecond: Long) {
    val rttNanos: Long get() = receivedNanos - sentNanos

    /**
     * Server menulis `Date` di antara [sentNanos] dan [receivedNanos], dibulatkan ke bawah ke detik:
     * `D <= g + offset < D + 1 dtk` untuk suatu `g` di rentang itu.
     */
    fun bounds() = OffsetBounds(
        lo = serverEpochSecond * NANOS_PER_SEC - receivedNanos,
        hi = (serverEpochSecond + 1) * NANOS_PER_SEC - sentNanos,
    )
}

fun interface DateProbe {
    @Throws(IOException::class)
    fun sample(): DateSample
}

data class HttpDateResult(val bounds: OffsetBounds, val medianRttNanos: Long, val samples: Int)

/**
 * Mengukur jam server sampai milidetik padahal header `Date` cuma berisi detik.
 *
 * Caranya: permintaan dikirim supaya tiba persis di sekitar pergantian detik server. Detik yang
 * dijawab memberi tahu apakah tebakan terlalu cepat atau lambat, sehingga rentang offset menyempit
 * separuh tiap langkah (bisection) sampai mentok di besarnya ping.
 */
class HttpDateSync(
    private val probe: DateProbe,
    private val clock: MonoClock,
    private val sleepUntil: (Long) -> Unit,
) {
    fun run(maxSamples: Int = 18, budgetNanos: Long = 15 * NANOS_PER_SEC): HttpDateResult? {
        val deadline = clock.now() + budgetNanos
        val samples = ArrayList<DateSample>()
        var failures = 0
        var stagnant = 0

        while (samples.size < maxSamples && failures < MAX_FAILURES && clock.now() < deadline) {
            val before = bestAgreement(samples.map { it.bounds() })?.bounds
            if (samples.size >= OPENING_SAMPLES && before != null) {
                val minRtt = samples.minOf { it.rttNanos }
                if (before.width <= minRtt + 3 * NANOS_PER_MS || stagnant >= 3) break
                sleepUntil(nextEdgeSend(before.mid, minRtt / 2))
            } else if (samples.isNotEmpty()) {
                sleepUntil(samples.last().sentNanos + OPENING_SPACING)
            }
            try {
                samples += probe.sample()
            } catch (_: IOException) {
                failures++
                continue
            }
            val after = bestAgreement(samples.map { it.bounds() })?.bounds
            // Sampel yang kena lonjakan ping tidak bisa menyempitkan apa pun, jadi jangan dianggap mentok.
            val clean = samples.last().rttNanos <= samples.minOf { it.rttNanos } * 3 / 2
            if (clean && samples.size > OPENING_SAMPLES && before != null && after != null) {
                stagnant = if (after.width > before.width * 0.95) stagnant + 1 else 0
            }
        }

        if (samples.size < OPENING_SAMPLES) return null
        val best = bestAgreement(samples.map { it.bounds() }) ?: return null
        if (best.agreeing * 10 < best.total * 7) return null // jam server tidak konsisten
        val rtts = samples.map { it.rttNanos }.sorted()
        return HttpDateResult(best.bounds, rtts[rtts.size / 2], samples.size)
    }

    /** Waktu kirim supaya permintaan tiba di pergantian detik server berikutnya. */
    private fun nextEdgeSend(offset: Long, forwardDelay: Long): Long {
        val earliest = clock.now() + 5 * NANOS_PER_MS
        val arrivalServer = earliest + forwardDelay + offset
        val edge = Math.floorDiv(arrivalServer, NANOS_PER_SEC) * NANOS_PER_SEC + NANOS_PER_SEC
        return edge - offset - forwardDelay
    }

    private companion object {
        const val OPENING_SAMPLES = 4
        const val OPENING_SPACING = 250 * NANOS_PER_MS
        const val MAX_FAILURES = 4
    }
}
