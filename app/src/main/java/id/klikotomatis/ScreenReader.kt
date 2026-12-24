package id.klikotomatis

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.PriceRules
import id.klikotomatis.core.ScreenText
import id.klikotomatis.core.Spot

/** Membaca teks dan tombol dari aplikasi yang sedang terbuka. Tidak ada yang disimpan atau dikirim. */
object ScreenReader {
    private const val MAX_NODES = 300
    private const val MAX_TEXTS = 800
    private const val MAX_PARENTS = 4
    private const val MAX_CARD = 0.35f

    fun isVisible(root: AccessibilityNodeInfo, keyword: String): Boolean =
        root.findAccessibilityNodeInfosByText(keyword).orEmpty().any {
            it.isVisibleToUser &&
                (CheckoutRules.matches(it.text, keyword) || CheckoutRules.matches(it.contentDescription, keyword))
        }

    /**
     * Tombol dengan salah satu [words]. Teks tombol sering lebih kecil daripada tombolnya, jadi kotak yang
     * dikembalikan adalah wadah yang bisa diklik. [cache] menghemat penelusuran wadah yang sudah dikenal.
     */
    fun buttons(root: AccessibilityNodeInfo, words: List<String>, cache: MutableMap<ScreenText, ScreenText>): List<ScreenText> {
        val bounds = Rect()
        return CheckoutRules.searchTerms(words).flatMap { term ->
            root.findAccessibilityNodeInfosByText(term).orEmpty().mapNotNull { node ->
                if (!node.isVisibleToUser) return@mapNotNull null
                val text = listOf(node.text, node.contentDescription).firstOrNull { CheckoutRules.isButton(it, words) }
                    ?: return@mapNotNull null
                node.getBoundsInScreen(bounds)
                val own = bounds.toText(text)
                cache.getOrPut(own) { clickableBox(node, own) }
            }
        }
    }

    private fun clickableBox(node: AccessibilityNodeInfo, own: ScreenText): ScreenText {
        val bounds = Rect()
        var n: AccessibilityNodeInfo? = node
        repeat(MAX_PARENTS) {
            val current = n ?: return own
            if (current.isClickable) {
                current.getBoundsInScreen(bounds)
                return bounds.toText(own.text).copy(clickable = true)
            }
            n = current.parent
        }
        return own
    }

    /** Teks paling spesifik di [spot]. Cabang yang tidak memuat titik itu dilewati supaya cepat. */
    fun labelAt(root: AccessibilityNodeInfo, spot: Spot): String? {
        var best: ScreenText? = null
        var visited = 0
        val bounds = Rect()
        fun visit(node: AccessibilityNodeInfo) {
            if (++visited > MAX_NODES || !node.isVisibleToUser) return
            node.getBoundsInScreen(bounds)
            val here = bounds.toText(node.text ?: node.contentDescription ?: "")
            if (spot !in here) return
            val area = here.width.toLong() * here.height
            if (here.text.isNotBlank() && area <= (best?.let { it.width.toLong() * it.height } ?: Long.MAX_VALUE)) best = here
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        visit(root)
        return best?.text
    }

    /**
     * Teks di kartu daftar yang tombol "Ingatkan Saya"-nya ada di [spot], atau null. Di halaman produk tombol itu
     * ada di bilah bawah, dan wadah terdekat yang memuat harga adalah seluruh halaman; itu bukan kartu.
     */
    fun reminderCard(root: AccessibilityNodeInfo, spot: Spot): List<ScreenText>? {
        val bounds = Rect()
        root.getBoundsInScreen(bounds)
        val tallest = bounds.height() * MAX_CARD
        val button = root.findAccessibilityNodeInfosByText(CheckoutRules.REMINDER).orEmpty().firstOrNull {
            it.getBoundsInScreen(bounds)
            it.isVisibleToUser && CheckoutRules.isReminder(it.text ?: it.contentDescription) && bounds.contains(spot.x.toInt(), spot.y.toInt())
        } ?: return null
        var n: AccessibilityNodeInfo? = button.parent
        while (n != null) {
            n.getBoundsInScreen(bounds)
            if (bounds.height() > tallest) return null
            val texts = allTexts(n)
            if (PriceRules.hasPrice(texts)) return texts
            n = n.parent
        }
        return null
    }

    fun allTexts(root: AccessibilityNodeInfo): List<ScreenText> {
        val found = ArrayList<ScreenText>()
        var visited = 0
        val bounds = Rect()
        fun visit(node: AccessibilityNodeInfo) {
            if (++visited > MAX_TEXTS || !node.isVisibleToUser) return
            val text = node.text ?: node.contentDescription
            if (!text.isNullOrBlank()) {
                node.getBoundsInScreen(bounds)
                found += bounds.toText(text)
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        visit(root)
        return found
    }

    private fun Rect.toText(text: CharSequence) = ScreenText(text.toString(), left, top, right, bottom)
}
