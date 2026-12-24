package id.klikotomatis.core

data class Spot(val x: Float, val y: Float)

/** Titik ketuk saat ini. Diubah pemantau layar, dibaca pengetuk. */
class TapTarget(@Volatile var spot: Spot)

/** Teks di layar beserta kotaknya. Untuk tombol, kotaknya adalah area yang bisa diketuk. */
data class ScreenText(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val clickable: Boolean = false,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val center: Spot get() = Spot((left + right) / 2f, (top + bottom) / 2f)

    operator fun contains(s: Spot): Boolean = s.x >= left && s.x < right && s.y >= top && s.y < bottom
    fun sameBox(o: ScreenText): Boolean = left == o.left && top == o.top && right == o.right && bottom == o.bottom
}

/** Alasan ketukan ditahan. */
enum class Hold { SALE_NOT_STARTED, NO_BUY_BUTTON, MANY_BUY_BUTTONS, PRICE_UNKNOWN, PRICE_TOO_HIGH }

sealed interface Pick {
    data class Tap(val spot: Spot) : Pick
    data class Wait(val why: Hold) : Pick

    /** Ada beberapa tombol beli baru, semuanya masuk akal. */
    data class Unsure(val options: List<ScreenText>) : Pick {
        fun nearest(last: Spot): ScreenText = options.minBy {
            val dx = it.center.x - last.x
            val dy = it.center.y - last.y
            dx * dx + dy * dy
        }
    }
}

/**
 * Menentukan titik mana yang boleh diketuk berdasarkan tombol beli yang terlihat.
 *
 * Tombol di lembar pilihan varian sering tidak berada di titik yang dipilih pengguna. Titiknya dipindah
 * hanya kalau pilihannya jelas: tepat satu tombol beli baru, dan cukup lebar untuk tombol utama. Tombol
 * "Beli" kecil di kartu produk lain tidak pernah dipilih.
 *
 * @param atStart tombol beli yang sudah terlihat sebelum mulai.
 * @param labelAtStart teks apa pun di titik klik sebelum mulai.
 */
class TargetPicker(
    private val original: Spot,
    private val atStart: List<ScreenText>,
    labelAtStart: String?,
    screenWidth: Int,
) {
    val startedOnReminder = CheckoutRules.isReminder(labelAtStart)

    /** Kalau tombolnya terbaca sejak awal, hilangnya tombol itu berarti halamannya sudah berganti. */
    private val expectsButton = startedOnReminder || atStart.any { original in it }
    private val minWidth = screenWidth * MIN_WIDTH

    /** @param buttons tombol beli yang terlihat sekarang; [reminder]: titik klik masih "Ingatkan Saya". */
    fun pick(sameWindow: Boolean, buttons: List<ScreenText>, reminder: Boolean = false): Pick {
        val wide = buttons
            .filter { b -> original !in b && b.width >= minWidth && !(sameWindow && atStart.any { it.sameBox(b) }) }
            .distinctBy { listOf(it.left, it.top, it.right, it.bottom) }
        // Judul halaman "Checkout" bukan tombol, walau teksnya cocok.
        val moved = wide.filter { it.clickable }.ifEmpty { wide }
        val here = buttons.any { original in it }
        return when {
            // Di jendela yang sama, tombol lama yang tertutup lembar varian tetap dilaporkan "terlihat".
            sameWindow && moved.size == 1 -> Pick.Tap(moved.single().center)
            here -> Pick.Tap(original)
            sameWindow && !expectsButton -> Pick.Tap(original)
            sameWindow && reminder -> Pick.Wait(Hold.SALE_NOT_STARTED)
            !sameWindow && moved.size == 1 -> Pick.Tap(moved.single().center)
            moved.size > 1 -> Pick.Unsure(moved)
            else -> Pick.Wait(Hold.NO_BUY_BUTTON)
        }
    }

    private companion object {
        const val MIN_WIDTH = 0.3f
    }
}
