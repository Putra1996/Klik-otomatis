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
    val BUY_KEYWORDS = listOf("Beli Sekarang", "Beli Dengan Voucher", "Beli")
    const val REMINDER = "Ingatkan"

    /** Tombol di keranjang. Membuka halaman checkout, belum memesan. */
    private const val CART = "Checkout"
    private const val MAX_EXTRA_CHARS = 24
    private val spaces = Regex("[\\s\\u00A0]+")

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
     * Apakah teks ini tombol dengan salah satu [words]. Kata tunggal seperti "Beli" harus persis sama,
     * supaya "Beli 2 Gratis 1" dan "Pembelian" tidak ikut. Frasa boleh diikuti teks lain, misalnya
     * "Beli Dengan Voucher Rp99.000".
     */
    fun isButton(nodeText: CharSequence?, words: List<String>): Boolean {
        val text = clean(nodeText) ?: return false
        return words.any { w ->
            text.equals(w, ignoreCase = true) ||
                ' ' in w && text.length <= w.length + MAX_EXTRA_CHARS && text.startsWith("$w ", ignoreCase = true)
        }
    }

    /** Tombol yang membuat pesanan, misalnya "Buat Pesanan". */
    fun isOrderButton(nodeText: CharSequence?, pageKeywords: List<String>): Boolean =
        isButton(nodeText, pageKeywords.filterNot { it.equals(CART, ignoreCase = true) })

    /** Tombol sebelum sesi dimulai. Mengetuknya hanya memasang pengingat. */
    fun isReminder(nodeText: CharSequence?): Boolean {
        val text = clean(nodeText) ?: return false
        return text.length <= REMINDER.length + MAX_EXTRA_CHARS && text.startsWith(REMINDER, ignoreCase = true)
    }

    /** Pencarian teks di Android mencocokkan sebagian, jadi "Beli" sudah mencakup "Beli Sekarang". */
    fun searchTerms(words: List<String>): List<String> =
        words.filter { w -> words.none { it != w && w.contains(it, ignoreCase = true) } }

    fun clean(text: CharSequence?): String? = text?.toString()?.replace(spaces, " ")?.trim()?.ifEmpty { null }

    fun parseKeywords(text: String): List<String> =
        text.split(',', '\n').map { it.trim() }.filter { it.length >= 3 }.distinctBy { it.lowercase() }

    /**
     * Teks pendek seperti "Buat Pesanan (1)" cocok, sedangkan kalimat panjang (deskripsi produk,
     * syarat promo) yang kebetulan memuat kata itu tidak. Kata tunggal harus persis sama: "Checkout"
     * adalah judul halaman checkout, sedangkan "Checkout (2)" adalah tombol di keranjang.
     */
    fun matches(nodeText: CharSequence?, keyword: String): Boolean {
        val text = clean(nodeText) ?: return false
        if (' ' !in keyword.trim()) return text.equals(keyword.trim(), ignoreCase = true)
        return text.length <= keyword.length + MAX_EXTRA_CHARS && text.contains(keyword, ignoreCase = true)
    }
}
