package id.klikotomatis.core

import java.time.LocalDateTime
import java.time.LocalTime
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsTest {
    @Test
    fun `tombol beli di halaman baru dikenali`() {
        val words = CheckoutRules.BUY_KEYWORDS
        for (ok in listOf("Beli Sekarang", "beli  sekarang", "Beli\u00A0Sekarang", "Beli", "Beli Dengan Voucher Rp99.000")) {
            assertTrue(CheckoutRules.isButton(ok, words), ok)
        }
        for (no in listOf(null, "", "Buat Pesanan", "Checkout", "Pembelian", "Belikan", "Beli 2 Gratis 1", "Beli Sekarang juga sebelum promo ini berakhir")) {
            assertFalse(CheckoutRules.isButton(no, words), "$no")
        }
        assertTrue(CheckoutRules.isReminder("Ingatkan Saya"))
        assertFalse(CheckoutRules.isReminder("Beli Sekarang"))
        assertEquals(listOf("Beli"), CheckoutRules.searchTerms(words))
        assertTrue(CheckoutRules.isOrderButton("Buat Pesanan", CheckoutRules.PAGE_KEYWORDS))
        assertFalse(CheckoutRules.isOrderButton("Checkout", CheckoutRules.PAGE_KEYWORDS), "tombol keranjang belum memesan")
    }

    @Test
    fun `mode sampai pesanan wajib punya harga maksimum`() {
        val s = ClickSettings(at, checkoutStage = CheckoutStage.ORDER_PLACED, hasVariants = false)
        assertNotNull(s.problem())
        assertNull(s.copy(maxPrice = 100_000).problem())
        assertNotNull(s.copy(maxPrice = 100_000, priceGuard = false).problem(), "penjaganya tidak boleh mati di mode ini")
        assertTrue("Buat Pesanan" in s.tappableWords)
        assertFalse("Buat Pesanan" in ClickSettings(at).tappableWords)
    }

    @Test
    fun `harga dan varian harus dijawab sebelum mulai`() {
        val s = ClickSettings(at)
        assertTrue(s.priceGuard)
        assertTrue("harga maksimum" in assertNotNull(s.problem()))
        assertTrue("varian" in assertNotNull(s.copy(maxPrice = 50_000).problem()))
        assertNull(s.copy(maxPrice = 50_000).problem(immediate = true), "mulai langsung tidak memakai ketukan pembuka")
        assertNull(s.copy(maxPrice = 50_000, hasVariants = false).problem())
        assertNull(s.copy(priceGuard = false, hasVariants = true).problem())
        assertNull(s.copy(stopOnCheckout = false, hasVariants = false).problem(), "tanpa deteksi checkout harga tidak dibaca")
        assertEquals(800, s.copy(hasVariants = true).openerMs)
        assertNull(s.copy(hasVariants = false).openerMs)
        assertNull(s.copy(maxPrice = 50_000, priceGuard = false).priceLimit)
    }

    @Test
    fun `waktu klik manual dibulatkan ke jam mulainya`() {
        assertEquals("30-09-2026 || 12:00:00.000", Schedule.format(Schedule.nextWholeSecond(at)))
        val midnight = LocalDateTime.of(2026, 12, 31, 23, 59, 59, 858_000_000)
        assertEquals("01-01-2027 || 00:00:00.000", Schedule.format(Schedule.nextWholeSecond(midnight)))
        assertEquals(midnight.withNano(0), Schedule.nextWholeSecond(midnight.withNano(0)))
    }

    private val originalZone = TimeZone.getDefault()
    private val at = LocalDateTime.of(2026, 9, 30, 11, 59, 59, 858_000_000)

    @AfterTest
    fun restore() = TimeZone.setDefault(originalZone)

    @Test
    fun `format waktu sesuai permintaan`() {
        assertEquals("30-09-2026 || 11:59:59.858", Schedule.format(at))
        assertEquals(at, Schedule.parse("30-09-2026 || 11:59:59.858"))
    }

    @Test
    fun `jadwal selalu WIB walau zona HP berbeda`() {
        for (zone in listOf("Asia/Jayapura", "America/New_York", "UTC")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            // 11:59:59.858 WIB = 04:59:59.858 UTC
            assertEquals(1_790_744_399_858_000_000L, Schedule.toEpochNanos(at))
            assertEquals(at, Schedule.fromEpochNanos(1_790_744_399_858_000_000L))
            assertEquals("11:59:59.858", Schedule.formatClock(1_790_744_399_858_000_000L))
        }
    }

    @Test
    fun `jadwal berikutnya pindah ke besok kalau hari ini sudah lewat`() {
        val t = LocalTime.of(23, 59, 59, 858_000_000)
        val now = LocalDateTime.of(2026, 12, 31, 23, 59, 59, 900_000_000)
        assertEquals(LocalDateTime.of(2027, 1, 1, 23, 59, 59, 858_000_000), Schedule.next(now, t))
        assertEquals(LocalDateTime.of(2026, 12, 31, 23, 59, 59, 858_000_000), Schedule.next(now.minusSeconds(1), t))
    }

    @Test
    fun `hitung mundur`() {
        assertEquals("00:00:00", Schedule.formatRemaining(-5))
        assertEquals("00:00:01", Schedule.formatRemaining(1))
        assertEquals("1 hr 01:01:01", Schedule.formatRemaining((86400L + 3661) * NANOS_PER_SEC))
    }

    @Test
    fun `setelan tidak aman ditolak`() {
        val ok = ClickSettings(at, priceGuard = false, hasVariants = false)
        assertNull(ok.problem())
        for (gap in listOf(30, 40, 50)) assertNull(ok.copy(gapMs = gap).problem())
        assertNotNull(ok.copy(gapMs = 5).problem())
        assertNotNull(ok.copy(stopAfterMs = null, stopAfterClicks = null).problem())
        assertNotNull(ok.copy(stopAfterMs = 60_000).problem())
        assertNotNull(ok.copy(stopAfterClicks = 0).problem())
        assertNotNull(ok.copy(pageKeywords = emptyList(), orderKeywords = emptyList()).problem())
        for (gap in ClickSettings.GAP_RANGE) assertTrue(ok.copy(gapMs = gap).touchMs < gap)
    }

    @Test
    fun `kata kunci checkout`() {
        assertTrue(CheckoutRules.matches("Buat Pesanan", "Buat Pesanan"))
        assertTrue(CheckoutRules.matches("  BUAT\n pesanan (1) ", "Buat Pesanan"))
        assertFalse(CheckoutRules.matches("Beli Sekarang", "Buat Pesanan"))
        assertFalse(CheckoutRules.matches(null, "Buat Pesanan"))
        assertFalse(
            CheckoutRules.matches("Buat pesanan sebelum jam 12 untuk dikirim hari ini, syarat berlaku", "Buat Pesanan"),
        )
        assertTrue(CheckoutRules.matches("Checkout", "Checkout"))
        assertFalse(CheckoutRules.matches("Checkout (2)", "Checkout"), "tombol di keranjang")
        assertFalse(CheckoutRules.matches("Gratis ongkir saat checkout", "Checkout"))
        assertEquals(listOf("Buat Pesanan", "Bayar"), CheckoutRules.parseKeywords(" Buat Pesanan, ,buat pesanan\nBayar,ab"))

        val s = ClickSettings(at)
        assertTrue("Buat Pesanan" in s.activeKeywords)
        assertFalse("Buat Pesanan" in s.copy(checkoutStage = CheckoutStage.ORDER_PLACED).activeKeywords)
        assertEquals(emptyList(), s.copy(stopOnCheckout = false).activeKeywords)
    }

    @Test
    fun `kata yang dipantau mengikuti titik awal`() {
        val s = ClickSettings(at)
        assertEquals(CheckoutRules.PAGE_KEYWORDS, CheckoutRules.watchList(s, emptySet()))
        // Mulai dari keranjang: tombol "Checkout" sudah ada, "Buat Pesanan" tetap harus dipantau.
        assertEquals(listOf("Buat Pesanan") + CheckoutRules.ORDER_KEYWORDS, CheckoutRules.watchList(s, setOf("Checkout")))
        // Mulai dari halaman checkout: hanya tanda pesanan dibuat yang tersisa.
        assertEquals(CheckoutRules.ORDER_KEYWORDS, CheckoutRules.watchList(s, setOf("Checkout", "Buat Pesanan")))
        assertEquals(
            CheckoutRules.ORDER_KEYWORDS,
            CheckoutRules.watchList(s.copy(checkoutStage = CheckoutStage.ORDER_PLACED), emptySet()),
        )
        assertEquals(emptyList(), CheckoutRules.watchList(s.copy(stopOnCheckout = false), emptySet()))
    }
}
