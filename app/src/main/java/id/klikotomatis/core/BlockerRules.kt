package id.klikotomatis.core

/**
 * Halaman yang hanya bisa diselesaikan pengguna: masuk akun, captcha, atau gangguan jaringan.
 *
 * Halaman checkout yang sedang dimuat juga tidak punya tombol beli, jadi "tidak ada tombol beli" saja tidak
 * cukup untuk menyerah. Yang dicari di sini adalah tulisannya.
 */
object BlockerRules {
    /** Yang paling menjelaskan lebih dulu: "Coba Lagi" saja tidak memberi tahu apa masalahnya. */
    private val signs = listOf(
        "pemeriksaan keamanan", "verifikasi keamanan", "slider puzzle", "geser untuk", "captcha",
        "jaringan bermasalah", "gangguan jaringan", "koneksi bermasalah", "koneksi terputus", "tidak ada koneksi", "koneksi internet",
        "lupa password", "lupa kata sandi", "log in", "login",
        "coba lagi", "muat ulang", "retry",
    ).map { Regex("(?<![\\p{L}\\d])$it(?![\\p{L}\\d])") }
    private const val MAX_LENGTH = 120

    /** Tulisan yang menandakan halaman penghalang, atau null. */
    fun find(texts: List<ScreenText>): String? {
        val short = texts.mapNotNull { CheckoutRules.clean(it.text) }.filter { it.length <= MAX_LENGTH }
        return signs.firstNotNullOfOrNull { sign -> short.firstOrNull { sign.containsMatchIn(it.lowercase()) } }
    }
}
