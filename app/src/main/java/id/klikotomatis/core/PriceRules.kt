package id.klikotomatis.core

/** Membaca harga dari teks di layar. */
object PriceRules {
    // "Rp1,5jt" dan "Rp99rb" sengaja ditolak: itu angka pembulatan, bukan total. "Rp1?.000" juga: disamarkan.
    private val rupiah = Regex("""(?i)rp\.?\s*(\d{1,3}(?:\.\d{3})+|\d+)(?![\d.,]*(?:\s*(?:rb|jt|k)\b|[?*•]))""")
    private val masked = Regex("""(?i)rp\.?\s*[\d.,]*[?*•]""")
    private val bare = Regex("""\d{1,3}(?:\.\d{3})+""")
    private val labels = listOf("total pembayaran", "total pesanan", "total")
    private val notTotals =
        listOf("subtotal", "hemat", "diskon", "ongkos", "ongkir", "pengiriman", "proteksi", "voucher", "koin", "biaya")

    fun amounts(text: String): List<Long> {
        val clean = CheckoutRules.clean(text).orEmpty()
        val found = rupiah.findAll(clean).map { it.groupValues[1] }.toList()
        // Sebagian aplikasi memisah "Rp" dan angkanya menjadi dua teks.
        val digits = found.ifEmpty { if (bare.matches(clean)) listOf(clean) else emptyList() }
        return digits.mapNotNull { it.replace(".", "").toLongOrNull() }
    }

    /**
     * Total yang tertulis di layar, atau null kalau tidak yakin. Kalau ada beberapa angka di baris total
     * (harga coret, "hemat Rp…"), yang terbesar dipakai: salah ke arah ini hanya berarti tidak jadi membeli.
     */
    fun findTotal(texts: List<ScreenText>): Long? {
        val priced = texts.map { it to amounts(it.text) }.filter { it.second.isNotEmpty() }
        for (label in labels) {
            val totals = texts.filter { isLabel(it.text, label) }.mapNotNull { at ->
                amounts(at.text).maxOrNull()
                    ?: priced.filter { sameRow(at, it.first) }.flatMap { it.second }.maxOrNull()
                    ?: priced.filter { justBelow(at, it.first) }.minByOrNull { it.first.top }?.second?.maxOrNull()
            }
            totals.maxOrNull()?.let { return it }
        }
        return null
    }

    /**
     * Harga barang di halaman produk: teks yang isinya hanya harga dan hurufnya paling besar. Untuk rentang
     * varian ("Rp90.000 - Rp120.000") yang terkecil dipakai, karena batasnya harus di bawah semuanya.
     */
    fun productPrice(texts: List<ScreenText>): Long? = texts
        .filter { t -> amounts(t.text).isNotEmpty() && isPriceOnly(CheckoutRules.clean(t.text).orEmpty()) }
        .maxWithOrNull(compareBy<ScreenText> { it.height }.thenByDescending { it.top })
        ?.let { amounts(it.text).min() }

    /** Harga sesi adalah yang terkecil di kartunya; yang terbesar adalah harga coret. */
    fun card(texts: List<ScreenText>): CardPrices {
        val hidden = texts.any { masked.containsMatchIn(it.text) }
        val prices = texts.filter { isPriceOnly(CheckoutRules.clean(it.text).orEmpty()) }.flatMap { amounts(it.text) }
        return CardPrices(
            session = prices.minOrNull().takeUnless { hidden },
            normal = prices.maxOrNull()?.takeIf { hidden || it > prices.min() },
            masked = hidden,
        )
    }

    fun hasPrice(texts: List<ScreenText>): Boolean = texts.any { amounts(it.text).isNotEmpty() || masked.containsMatchIn(it.text) }

    private fun isPriceOnly(clean: String): Boolean = clean.replace(rupiah, "").replace(bare, "").all { it in " -–~" }

    private fun isLabel(text: String, label: String): Boolean {
        val clean = CheckoutRules.clean(text)?.lowercase() ?: return false
        return clean.length <= MAX_LABEL && clean.startsWith(label) && notTotals.none { it in clean }
    }

    private fun sameRow(label: ScreenText, amount: ScreenText): Boolean {
        val overlap = minOf(label.bottom, amount.bottom) - maxOf(label.top, amount.top)
        return amount.left >= label.left && overlap * 2 >= minOf(label.height, amount.height)
    }

    private fun justBelow(label: ScreenText, amount: ScreenText): Boolean =
        amount.top >= label.bottom - label.height / 4 && amount.top - label.bottom <= label.height * 2 &&
            amount.left < label.right && amount.right > label.left

    /** Ditulis sendiri: di Android 10 `"%,d"` dengan Locale.ROOT tidak memberi pemisah ribuan. */
    fun format(rupiah: Long): String = "Rp" + rupiah.toString().reversed().chunked(3).joinToString(".").reversed()

    private const val MAX_LABEL = 60
}
