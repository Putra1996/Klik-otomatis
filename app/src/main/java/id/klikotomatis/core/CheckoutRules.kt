package id.klikotomatis.core

object CheckoutRules {
    val PAGE_KEYWORDS = listOf("Buat Pesanan", "Checkout")
    val ORDER_KEYWORDS = listOf(
        "Pesanan Berhasil",
        "Pesanan Dibuat",
        "Pesanan telah dibuat",
        "Menunggu Pembayaran",
        "Pembayaran Berhasil",
        "Masukkan PIN",
    )
    const val BUY_WORD = "Beli"
    private const val MAX_EXTRA_CHARS = 24
    private val spaces = Regex("\\s+")

    /**
     * Kata kunci yang perlu dipantau. Tiap kata menambah kerja di aplikasi target, jadi kata "pesanan
     * dibuat" hanya ikut kalau sebagian tanda halaman checkout sudah ada di layar sejak awal, misalnya
     * saat mulai dari keranjang (ada tombol "Checkout") atau dari halaman checkout itu sendiri.
     */
    fun watchList(settings: ClickSettings, alreadyVisible: Set<String>): List<String> {
        if (!settings.stopOnCheckout) return emptyList()
        val page = settings.pageKeywords - alreadyVisible
        val order = settings.orderKeywords - alreadyVisible
        return when {
            settings.checkoutStage == CheckoutStage.ORDER_PLACED -> order
            page.size == settings.pageKeywords.size && page.isNotEmpty() -> page
            else -> page + order
        }
    }

    /**
     * Apakah teks ini tombol beli yang boleh terus diketuk di halaman baru, misalnya "Beli Sekarang" di
     * lembar pilihan varian. [original] adalah teks di titik klik sebelum mulai.
     */
    fun isBuyButton(nodeText: CharSequence?, original: String?): Boolean {
        val text = clean(nodeText) ?: return false
        if (original != null && text.equals(clean(original), ignoreCase = true)) return true
        return text.length <= BUY_WORD.length + MAX_EXTRA_CHARS &&
            (text.equals(BUY_WORD, ignoreCase = true) || text.startsWith("$BUY_WORD ", ignoreCase = true))
    }

    private fun clean(text: CharSequence?): String? = text?.toString()?.replace(spaces, " ")?.trim()

    fun parseKeywords(text: String): List<String> =
        text.split(',', '\n').map { it.trim() }.filter { it.length >= 3 }.distinctBy { it.lowercase() }

    /**
     * Teks pendek seperti "Buat Pesanan (1)" cocok, sedangkan kalimat panjang (deskripsi produk,
     * syarat promo) yang kebetulan memuat kata itu tidak.
     */
    fun matches(nodeText: CharSequence?, keyword: String): Boolean {
        val text = clean(nodeText) ?: return false
        return text.length <= keyword.length + MAX_EXTRA_CHARS && text.contains(keyword, ignoreCase = true)
    }
}
