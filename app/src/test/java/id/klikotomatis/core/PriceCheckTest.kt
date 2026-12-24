package id.klikotomatis.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PriceCheckTest {
    private fun text(s: String, top: Int, height: Int, left: Int = 0) = ScreenText(s, left, top, left + 400, top + height)

    @Test
    fun `harga yang disamarkan tidak dibaca sebagai angka`() {
        for (hidden in listOf("Rp?9.000", "Rp1?.000", "Rp10?.000", "Rp**.000", "Rp 7?.900")) {
            assertEquals(emptyList(), PriceRules.amounts(hidden), hidden)
        }
        assertEquals(listOf(79_000L), PriceRules.amounts("Rp79.000"))
        // Tanda tanya di kalimat lain bukan penyamaran.
        assertEquals(listOf(79_000L), PriceRules.amounts("Kenapa Rp79.000 ?"))
    }

    @Test
    fun `harga produk adalah harga dengan huruf terbesar`() {
        val page = listOf(
            text("Hemat Rp10.000 dengan voucher", 900, 200),
            text("Rp150.000", 860, 40),
            text("Rp90.000", 800, 60),
            text("Terjual 1.234", 1000, 80),
            text("Rp25.000", 1900, 45),
        )
        assertEquals(90_000L, PriceRules.productPrice(page))
        assertEquals(90_000L, PriceRules.productPrice(listOf(text("Rp90.000 - Rp120.000", 800, 60))))
        // "Rp" dan angkanya dua teks terpisah.
        assertEquals(90_000L, PriceRules.productPrice(listOf(text("Rp", 810, 30), text("90.000", 800, 60))))
        assertNull(PriceRules.productPrice(listOf(text("Rp?9.000", 800, 60), text("Stok 12", 900, 60))))
    }

    @Test
    fun `kartu flash sale memberi harga sesi dan harga coret`() {
        assertEquals(CardPrices(79_000, 150_000, false), PriceRules.card(listOf(text("Rp79.000", 0, 50), text("Rp150.000", 60, 30), text("-47%", 0, 30))))
        assertEquals(CardPrices(79_000, null, false), PriceRules.card(listOf(text("Rp79.000", 0, 50))))
        assertEquals(CardPrices(null, 150_000, true), PriceRules.card(listOf(text("Rp?9.000", 0, 50), text("Rp150.000", 60, 30))))
        assertEquals(CardPrices(null, null, false), PriceRules.card(emptyList()))
        assertTrue(PriceRules.hasPrice(listOf(text("Rp?9.000", 0, 50))))
        assertFalse(PriceRules.hasPrice(listOf(text("Ingatkan Saya", 0, 50))))
    }

    @Test
    fun `batas dibandingkan dengan total kalau sudah terbaca`() {
        val product = SeenPrices().withProduct(100_000, now = 1)
        assertTrue(product.refuses(100_000))
        assertTrue(product.refuses(105_000), "harga sekarang + 5% meloloskan harga normal")
        assertFalse(product.refuses(99_999))
        // Diskon kecil: 90.000 + ongkir 15.000 di atas harga barang, tapi tetap di bawah total normal 115.000.
        val total = product.withTotal(115_000, now = 2)
        assertFalse(total.refuses(105_000))
        assertTrue(total.refuses(115_000))
        assertFalse(SeenPrices().refuses(1_000_000), "belum ada bacaan")
    }

    @Test
    fun `bacaan produk lain tidak dipakai`() {
        val first = SeenPrices().withCard(CardPrices(79_000, null, false), 1).withProduct(100_000, 2).withTotal(115_000, 3)
        assertEquals(79_000, first.session)
        assertEquals(first.copy(atMillis = 4), first.withProduct(100_000, 4), "produk yang sama dibaca ulang")
        assertEquals(SeenPrices(product = 50_000, atMillis = 5), first.withProduct(50_000, 5))
        assertEquals(SeenPrices(session = 20_000, atMillis = 6), first.withCard(CardPrices(20_000, null, false), 6))
        assertEquals(first, first.freshAt(3 + SeenPrices.MAX_AGE_MS))
        assertEquals(SeenPrices(), first.freshAt(4 + SeenPrices.MAX_AGE_MS))
    }

    @Test
    fun `halaman penghalang dikenali dari tulisannya`() {
        fun found(vararg s: String) = BlockerRules.find(s.map { text(it, 0, 40) })
        assertEquals("Pemeriksaan Keamanan", found("Shopee", "Pemeriksaan Keamanan"))
        assertNotNull(found("Jaringan bermasalah. Mohon ubah ke koneksi yang tersedia."))
        assertNotNull(found("Coba Lagi"))
        assertEquals("Pemeriksaan Keamanan", found("Retry", "Jaringan bermasalah", "Pemeriksaan Keamanan"))
        assertNotNull(found("Log In"))
        assertNotNull(found("Geser untuk menyelesaikan puzzle"))
        // Halaman yang sedang dimuat dan halaman belanja biasa bukan penghalang.
        assertNull(found("Memuat halaman pembayaran", "Checkout", "Total Pembayaran", "Pilih varian", "Loginova Store", "Masukkan Keranjang"))
        assertNull(found("Deskripsi: ".padEnd(130, 'x') + " coba lagi"))
    }
}
