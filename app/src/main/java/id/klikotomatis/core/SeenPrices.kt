package id.klikotomatis.core

/**
 * Harga yang terbaca di Shopee sebelum sesi mulai, untuk memeriksa batas harga.
 *
 * Batas berlaku untuk total checkout, yaitu barang ditambah ongkir. Jadi pembanding yang tepat adalah
 * [total] pada harga normal. Kalau belum terbaca, [product] dipakai: lebih ketat, karena belum memuat ongkir.
 */
data class SeenPrices(
    val product: Long? = null,
    val total: Long? = null,
    /** Harga sesi di daftar flash sale. */
    val session: Long? = null,
    val atMillis: Long = 0,
) {
    val normal: Long? get() = total ?: product

    fun refuses(limit: Long): Boolean = normal.let { it != null && limit >= it }

    /** Harga produk yang berubah berarti produknya lain, jadi bacaan lainnya tidak berlaku lagi. */
    fun withProduct(price: Long, now: Long): SeenPrices =
        if (product != null && product != price) SeenPrices(product = price, atMillis = now) else copy(product = price, atMillis = now)

    fun withTotal(price: Long, now: Long): SeenPrices = copy(total = price, atMillis = now)

    /** Dibaca dari kartu di daftar: awal dari produk baru. */
    fun withCard(card: CardPrices, now: Long): SeenPrices = SeenPrices(card.normal, null, card.session, now)

    /** Bacaan lama kemungkinan milik produk lain. */
    fun freshAt(now: Long): SeenPrices = if (now - atMillis in 0..MAX_AGE_MS) this else SeenPrices()

    companion object {
        const val MAX_AGE_MS = 2 * 60 * 60 * 1000L
    }
}

/** Harga di satu kartu daftar flash sale. */
data class CardPrices(val session: Long?, val normal: Long?, val masked: Boolean)
