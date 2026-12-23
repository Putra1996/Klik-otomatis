package id.klikotomatis.core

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

    /** Dipanggil setelah tiap ketukan, untuk membangunkan pemeriksa layar. */
    @Volatile var onTapDone: () -> Unit = {}

    fun tapDone(now: Long) {
        lastTapEnd = now
        onTapDone()
    }

    fun probeStarted(now: Long) {
        probeSince = now
    }

    /**
     * [clean]: layar terbaca, tidak ada tanda checkout, dan titik klik layak diketuk.
     * [blocked]: titik klik terbukti tidak layak, jadi jangan mengetuk sampai ada pemeriksaan yang bilang
     * sebaliknya. Null = tidak tahu, keadaan sebelumnya dipertahankan.
     */
    fun probeEnded(clean: Boolean, blocked: Boolean? = false) {
        if (blocked != null) this.blocked = blocked
        if (clean) cleanProbeStart = probeSince
        probeSince = NEVER
    }

    /** Ada halaman atau dialog baru; beri waktu isinya muncul. */
    fun windowChanged(now: Long) {
        if (!strict) return
        pageChanged = true
        holdUntil = now + SETTLE
    }

    /** Tahan sejak sebelum ketukan pertama, misalnya selama tombolnya masih "Ingatkan Saya". */
    fun block() {
        blocked = true
    }

    fun hold(until: Long) {
        holdUntil = until
    }

    fun mayTap(now: Long): Boolean {
        if (blocked || now < holdUntil) return false
        // Aplikasi target tidak menjawab = layarnya macet. Ketukan sekarang hanya menumpuk di antrean
        // lalu mendarat sekaligus di halaman berikutnya.
        val since = probeSince
        if (since != NEVER && now - since in STALL..STALL_MAX) return false
        val tapEnd = lastTapEnd
        if (!strict || tapEnd == NEVER) return true
        val clean = cleanProbeStart
        if (pageChanged || patient) return clean >= tapEnd && clean >= holdUntil && now - clean <= FRESH
        return clean >= tapEnd || now - tapEnd >= usualWait
    }

    private companion object {
        const val NEVER = Long.MIN_VALUE
        const val SETTLE = 200 * NANOS_PER_MS
        const val FRESH = 150 * NANOS_PER_MS
        const val STALL = 120 * NANOS_PER_MS
        const val STALL_MAX = 2_000 * NANOS_PER_MS
    }
}
