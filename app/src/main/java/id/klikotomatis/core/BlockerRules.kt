package id.klikotomatis.core

/**
 * Halaman yang hanya bisa diselesaikan pengguna: masuk akun, captcha, atau gangguan jaringan.
 *
 * Halaman checkout yang sedang dimuat juga tidak punya tombol beli, jadi "tidak ada tombol beli" saja tidak
 * cukup untuk menyerah. Yang dicari di sini adalah tulisannya.
 */
object BlockerRules {
    private val signs = listOf(
        "pemeriksaan keamanan", "verifikasi keamanan", "slider puzzle", "geser untuk", "captcha",
        "jaringan bermasalah", "gangguan jaringan", "koneksi bermasalah", "koneksi terputus", "tidak ada koneksi",
        "koneksi internet", "coba lagi", "muat ulang", "retry",
        "log in", "login", "lupa password", "lupa kata sandi",
    )
    private val pattern = Regex("(?<![\\p{L}\\d])(?:" + signs.joinToString("|") + ")(?![\\p{L}\\d])")
    private const val MAX_LENGTH = 120

    /** Tulisan pertama yang menandakan halaman penghalang, atau null. */
    fun find(texts: List<ScreenText>): String? = texts.firstNotNullOfOrNull { t ->
        CheckoutRules.clean(t.text)?.takeIf { it.length <= MAX_LENGTH && pattern.containsMatchIn(it.lowercase()) }
    }
}
