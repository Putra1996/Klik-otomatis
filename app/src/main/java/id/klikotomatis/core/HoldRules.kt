package id.klikotomatis.core

/** Mencatat berapa lama ketukan ditahan karena satu alasan. */
class HoldTimer {
    private var why: Hold? = null

    @Volatile
    private var since = 0L

    var longest = 0L
        private set
    var longestWhy: Hold? = null
        private set

    /** @return sudah berapa lama ditahan karena [reason]; 0 kalau tidak ditahan. */
    fun update(reason: Hold?, now: Long): Long {
        if (reason != why) {
            why = reason
            since = if (reason == null) 0 else now
        }
        if (reason == null) return 0
        val held = now - since
        if (held > longest) {
            longest = held
            longestWhy = reason
        }
        return held
    }

    /** Aman dipanggil dari thread lain. */
    fun heldAt(now: Long): Long = since.let { if (it == 0L) 0 else now - it }

    companion object {
        /** Setelah selama ini, keraguan di antara beberapa tombol beli diputuskan. */
        const val DECIDE_AFTER = 400 * NANOS_PER_MS

        /** Setelah selama ini tanpa tombol beli, layar diperiksa: apakah ini captcha, halaman masuk, atau gangguan? */
        const val BLOCKED_AFTER = 800 * NANOS_PER_MS
    }
}

/**
 * Menentukan kapan layar yang tidak terbaca berarti run gagal.
 *
 * Tiga pembacaan bisa habis dalam 0,1 detik, padahal layar yang sedang berganti halaman juga sekejap tidak
 * terbaca. Karena itu ada syarat waktu juga. Selama menunggu tidak ada ketukan yang dikirim.
 */
class BlindWatch {
    private var failures = 0

    /** Sejak kapan layar tidak terbaca; 0 kalau terbaca. */
    @Volatile
    var since = 0L
        private set

    @Volatile
    var longest = 0L
        private set

    fun readable() {
        failures = 0
        since = 0
    }

    /** @return true kalau sudah waktunya menyerah. */
    fun failed(now: Long): Boolean {
        if (failures++ == 0) since = now
        longest = maxOf(longest, now - since)
        return failures >= FAILURES && now - since >= GIVE_UP
    }

    companion object {
        const val FAILURES = 3
        const val GIVE_UP = 1_000 * NANOS_PER_MS
    }
}
