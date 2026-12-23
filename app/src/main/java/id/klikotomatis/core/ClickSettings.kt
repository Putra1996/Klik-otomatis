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
    /** Satu ketukan sekian ms sebelum rentetan utama, untuk membuka lembar varian lebih dulu. */
    val openerMs: Int? = null,
    val gapMs: Int = 40,
    val stopAfterMs: Long? = 5_000,
    val stopAfterClicks: Int? = null,
    val stopOnCheckout: Boolean = true,
    val checkoutStage: CheckoutStage = CheckoutStage.PAGE_OPENED,
    val pageKeywords: List<String> = CheckoutRules.PAGE_KEYWORDS,
    val orderKeywords: List<String> = CheckoutRules.ORDER_KEYWORDS,
    val buyKeywords: List<String> = CheckoutRules.BUY_KEYWORDS,
    /** Batas total di halaman checkout, dalam rupiah. */
    val maxPrice: Long? = null,
) {
    /** Lama jari menempel. Klik baru terdaftar saat jari diangkat, jadi dibuat sependek mungkin. */
    val touchMs: Long get() = (gapMs / 3L).coerceIn(5, 15)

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

    fun problem(): String? = when {
        gapMs !in GAP_RANGE -> "Jeda klik harus ${GAP_RANGE.first}–${GAP_RANGE.last} ms."
        stopAfterMs != null && stopAfterMs !in DURATION_RANGE_MS -> "Durasi harus 0,1–30 detik."
        stopAfterClicks != null && stopAfterClicks !in CLICKS_RANGE ->
            "Jumlah klik harus ${CLICKS_RANGE.first}–${CLICKS_RANGE.last}."
        stopAfterMs == null && stopAfterClicks == null ->
            "Aktifkan batas durasi atau jumlah klik. Deteksi checkout saja tidak cukup aman."
        openerMs != null && openerMs !in OPENER_RANGE -> "Ketukan pembuka harus ${OPENER_RANGE.first}–${OPENER_RANGE.last} ms."
        stopOnCheckout && activeKeywords.isEmpty() -> "Kata kunci checkout masih kosong."
        stopOnCheckout && buyKeywords.isEmpty() -> "Teks tombol beli masih kosong."
        maxPrice != null && maxPrice < 100 -> "Harga maksimum belum benar."
        stopOnCheckout && checkoutStage == CheckoutStage.ORDER_PLACED && maxPrice == null ->
            "Isi harga maksimum dulu. Mode ini bisa menekan Buat Pesanan."
        else -> null
    }

    companion object {
        val GAP_RANGE = 20..1000
        val DURATION_RANGE_MS = 100L..30_000L
        val CLICKS_RANGE = 1..1000
        val OPENER_RANGE = 300..2000
        const val DEFAULT_OPENER_MS = 800
    }
}
