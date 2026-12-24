package id.klikotomatis.core

/** Kenapa sebuah ketukan belum boleh dikirim. */
enum class Refusal { NO_TARGET, UNREADABLE, PAGE_SETTLING, APP_STALLED, NOT_CHECKED_YET }

/**
 * Menentukan kapan ketukan boleh dikirim, berdasarkan pemeriksaan layar terakhir.
 *
 * Bahayanya: "Beli Sekarang" dan "Buat Pesanan" bisa berada di titik yang sama. Karena itu dalam mode
 * [strict] ketukan dan pemeriksaan berjalan bergantian: ketukan berikutnya baru dikirim setelah layar
 * diperiksa ulang *sesudah* ketukan sebelumnya. Di halaman awal penantian ini dibatasi supaya aplikasi
 * yang lambat tidak mematikan kecepatan. Setelah halaman berpindah tidak ada batasnya, dan yang berlaku
 * hanya pemeriksaan baru yang dimulai setelah isinya sempat muncul: lebih baik berhenti mengetuk daripada
 * mengetuk halaman yang belum terbaca.
 *
 * @param patient halaman awal pun tidak dibatasi. Dipakai saat "Buat Pesanan" boleh ditekan, supaya harganya
 * selalu diperiksa lebih dulu.
 */
class ScreenGuard(val strict: Boolean, gapNanos: Long, private val patient: Boolean = false) {
    private val usualWait = minOf(gapNanos, 50 * NANOS_PER_MS)

    @Volatile private var lastTapEnd = NEVER
    @Volatile private var cleanProbeStart = NEVER
    @Volatile private var probeSince = NEVER
    @Volatile private var holdUntil = NEVER
    @Volatile private var pageChanged = false
    @Volatile private var blocked = false
    @Volatile private var unreadable = false

    /** Sejak saat ini pemeriksa layar sebaiknya diam sampai klik pertama terkirim. */
    @Volatile var quietFrom = Long.MAX_VALUE - QUIET_MAX

    /**
     * Ketukan berikutnya mengenai "Buat Pesanan". Sesudahnya ada jeda panjang: tanda pesanan berhasil bisa
     * muncul belakangan, dan ketukan kedua bisa berarti pesanan kedua.
     */
    @Volatile var orderNext = false

    /** Dipanggil setelah tiap ketukan, untuk membangunkan pemeriksa layar. */
    @Volatile var onTapDone: () -> Unit = {}

    fun tapDone(now: Long) {
        lastTapEnd = now
        if (orderNext) holdUntil = maxOf(holdUntil, now + ORDER_PAUSE)
        onTapDone()
    }

    fun probeStarted(now: Long) {
        probeSince = now
    }

    /**
     * [clean]: layar terbaca, tidak ada tanda checkout, dan titik klik layak diketuk.
     * [blocked]: titik klik terbukti tidak layak, jadi jangan mengetuk sampai ada pemeriksaan yang bilang
     * sebaliknya.
     */
    fun probeEnded(clean: Boolean, blocked: Boolean = false) {
        this.blocked = blocked
        unreadable = false
        if (clean) cleanProbeStart = probeSince
        probeSince = NEVER
    }

    /**
     * Layarnya tidak terbaca sama sekali, jadi tidak ada yang tahu apa yang akan terketuk. Tahan sampai
     * terbaca lagi, juga di halaman awal. [blocked] tidak dibuka oleh pembacaan yang gagal.
     */
    fun probeFailed() {
        unreadable = strict
        probeSince = NEVER
    }

    /** Ada halaman atau dialog baru; beri waktu isinya muncul. */
    fun windowChanged(now: Long) {
        if (!strict) return
        pageChanged = true
        hold(now + SETTLE)
    }

    /** Tahan sejak sebelum ketukan pertama, misalnya selama tombolnya masih "Ingatkan Saya". */
    fun block() {
        blocked = true
    }

    fun hold(until: Long) {
        // Kotak "memproses" yang muncul lalu hilang tidak boleh memperpendek jeda sesudah memesan.
        holdUntil = if (orderNext) maxOf(holdUntil, until) else until
    }

    /**
     * Halaman baru sudah muncul sebagai jawaban atas ketukan terakhir, dan sesudah itu terbukti layak
     * diketuk. Tanpa ketukan lagi isinya tidak akan berganti, jadi satu ketukan boleh dikirim tanpa menunggu
     * pemeriksaan yang sedang berjalan. Penting setelah ketukan pembuka: klik berikutnya harus tepat di jamnya.
     */
    private val answered: Boolean
        get() = strict && pageChanged && !blocked && !unreadable && lastTapEnd != NEVER && holdUntil > lastTapEnd && cleanProbeStart >= holdUntil

    /** Jangan membebani aplikasi target dengan pemeriksaan yang tidak diperlukan tepat di waktu mulai. */
    fun quietAt(now: Long): Boolean = answered && now in quietFrom until quietFrom + QUIET_MAX

    fun mayTap(now: Long): Boolean = refusal(now) == null

    fun refusal(now: Long): Refusal? {
        if (unreadable) return Refusal.UNREADABLE
        if (blocked) return Refusal.NO_TARGET
        if (now < holdUntil) return Refusal.PAGE_SETTLING
        if (answered) return null
        // Aplikasi target tidak menjawab = layarnya macet. Ketukan sekarang hanya menumpuk di antrean
        // lalu mendarat sekaligus di halaman berikutnya.
        val since = probeSince
        if (since != NEVER && now - since >= STALL && (strict || now - since <= STALL_MAX)) return Refusal.APP_STALLED
        val tapEnd = lastTapEnd
        if (!strict || tapEnd == NEVER) return null
        val clean = cleanProbeStart
        val checked = if (pageChanged || patient) {
            clean >= tapEnd && clean >= holdUntil && now - clean <= FRESH
        } else {
            clean >= tapEnd || now - tapEnd >= if (cara == 0) usualWait else STALL
        }
        return if (checked) null else Refusal.NOT_CHECKED_YET
    }

    companion object {
        @Volatile var cara = 0 // SEMENTARA
        const val NEVER = Long.MIN_VALUE
        const val SETTLE = 200 * NANOS_PER_MS
        const val ORDER_PAUSE = 1_500 * NANOS_PER_MS
        const val FRESH = 150 * NANOS_PER_MS
        const val STALL = 120 * NANOS_PER_MS
        const val STALL_MAX = 2_000 * NANOS_PER_MS
        const val QUIET_MAX = 500 * NANOS_PER_MS
    }
}
