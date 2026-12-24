package id.klikotomatis.core

import java.time.LocalDateTime

enum class CheckoutStage {
    /** Berhenti begitu halaman checkout terbuka. Pesanan belum dibuat. */
    PAGE_OPENED,

    /** Terus mengetuk sampai pesanan dibuat. */
    ORDER_PLACED,
}

data class ClickSettings(
    val startAt: LocalDateTime,
    /** true: [startAt] adalah jam flash sale, klik dimajukan sesuai ping. false: klik tepat di [startAt]. */
    val autoLead: Boolean = false,
    /** Null = pengguna belum menjawab. Menentukan ketukan pembuka, lihat [openerMs]. */
    val hasVariants: Boolean? = null,
    val gapMs: Int = 40,
    val stopAfterMs: Long? = 5_000,
    val stopAfterClicks: Int? = null,
    val stopOnCheckout: Boolean = true,
    val checkoutStage: CheckoutStage = CheckoutStage.PAGE_OPENED,
    val pageKeywords: List<String> = CheckoutRules.PAGE_KEYWORDS,
    val orderKeywords: List<String> = CheckoutRules.ORDER_KEYWORDS,
    val buyKeywords: List<String> = CheckoutRules.BUY_KEYWORDS,
    /** Batas total di halaman checkout, dalam rupiah. Null = belum diisi. */
    val maxPrice: Long? = null,
    val priceGuard: Boolean = true,
) {
    /** Lama jari menempel. Klik baru terdaftar saat jari diangkat, jadi dibuat sependek mungkin. */
    val touchMs: Long get() = (gapMs / 3L).coerceIn(5, 15)

    /**
     * Satu ketukan sekian ms sebelum rentetan utama, untuk membuka lembar varian lebih dulu. Tanpa varian
     * ketukan itu membuka checkout sebelum sesi mulai, dan klik berhenti di sana: harganya bisa dicegah,
     * tapi sesinya terlewat.
     */
    val openerMs: Int? get() = if (hasVariants == true) OPENER_MS else null

    /** Batas harga yang berlaku, atau null kalau penjaganya dimatikan. */
    val priceLimit: Long? get() = maxPrice.takeIf { priceGuard && stopOnCheckout }

    val clicksPerSecond: Double get() = 1000.0 / gapMs

    val activeKeywords: List<String>
        get() = when {
            !stopOnCheckout -> emptyList()
            checkoutStage == CheckoutStage.PAGE_OPENED -> (pageKeywords + orderKeywords).distinct()
            else -> orderKeywords
        }

    /** Tombol yang boleh diketuk. "Buat Pesanan" hanya ikut kalau pengguna memilih sampai pesanan dibuat. */
    val tappableWords: List<String>
        get() = if (checkoutStage == CheckoutStage.ORDER_PLACED) buyKeywords + pageKeywords else buyKeywords

    /** @param immediate mulai langsung, tanpa jadwal: ketukan pembuka tidak berlaku. */
    fun problem(immediate: Boolean = false): String? = when {
        gapMs !in GAP_RANGE -> "Jeda klik harus ${GAP_RANGE.first}–${GAP_RANGE.last} ms."
        stopAfterMs != null && stopAfterMs !in DURATION_RANGE_MS -> "Durasi harus 0,1–30 detik."
        stopAfterClicks != null && stopAfterClicks !in CLICKS_RANGE ->
            "Jumlah klik harus ${CLICKS_RANGE.first}–${CLICKS_RANGE.last}."
        stopAfterMs == null && stopAfterClicks == null ->
            "Aktifkan batas durasi atau jumlah klik. Deteksi checkout saja tidak cukup aman."
        stopOnCheckout && activeKeywords.isEmpty() -> "Kata kunci checkout masih kosong."
        stopOnCheckout && buyKeywords.isEmpty() -> "Teks tombol beli masih kosong."
        stopOnCheckout && checkoutStage == CheckoutStage.ORDER_PLACED && !priceGuard ->
            "Nyalakan harga maksimum dulu. Mode ini bisa menekan Buat Pesanan."
        stopOnCheckout && priceGuard && maxPrice == null -> "Isi harga maksimum dulu: harga flash sale ditambah ongkir."
        priceLimit?.let { it < 100 } == true -> "Harga maksimum belum benar."
        !immediate && hasVariants == null -> "Pilih dulu: produknya punya varian atau tidak."
        else -> null
    }

    companion object {
        val GAP_RANGE = 20..1000
        val DURATION_RANGE_MS = 100L..30_000L
        val CLICKS_RANGE = 1..1000
        const val OPENER_MS = 800
    }
}
