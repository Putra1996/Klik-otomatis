package id.klikotomatis.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TargetRulesTest {
    // Layar 1080 x 2400. Tombol di halaman produk ada di kanan bawah, di lembar varian selebar layar.
    private val spot = Spot(800f, 2250f)
    private val product = ScreenText("Beli Sekarang", 540, 2180, 1080, 2320)
    private val sheetElsewhere = ScreenText("Beli Sekarang", 30, 1900, 1050, 2030)
    private val sheetSameSpot = ScreenText("Beli Sekarang", 30, 2180, 1050, 2320)
    private val card = ScreenText("Beli", 860, 900, 1040, 970)
    private fun picker(vararg atStart: ScreenText, label: String? = atStart.firstOrNull()?.text) =
        TargetPicker(spot, atStart.toList(), label, 1080)

    private val stay = Pick.Tap(spot)
    private val noButton = Pick.Wait(Hold.NO_BUY_BUTTON)

    @Test
    fun `halaman produk diketuk di titik pilihan pengguna`() {
        assertEquals(stay, picker(product).pick(true, listOf(product)))
        assertEquals(stay, picker(product, card).pick(true, listOf(product, card)))
    }

    @Test
    fun `tombol di lembar varian diikuti walau posisinya beda`() {
        val p = picker(product)
        assertEquals(Pick.Tap(sheetElsewhere.center), p.pick(false, listOf(sheetElsewhere)))
        assertEquals(stay, p.pick(false, listOf(sheetSameSpot)))
        // Lembar di jendela yang sama: tombol lama di bawahnya tetap dilaporkan terlihat.
        assertEquals(Pick.Tap(sheetElsewhere.center), p.pick(true, listOf(product, sheetElsewhere)))
        // Lembar ditutup lagi: kembali ke titik semula.
        assertEquals(stay, p.pick(true, listOf(product)))
    }

    @Test
    fun `tombol kecil di kartu produk lain tidak pernah dipilih`() {
        assertEquals(noButton, picker(product).pick(false, listOf(card)))
        assertEquals(stay, picker(product).pick(true, listOf(product, card)))
    }

    @Test
    fun `pilihan yang tidak jelas ditahan`() {
        val other = ScreenText("Beli Sekarang", 30, 1500, 1050, 1630)
        val unsure = picker(product).pick(false, listOf(other, sheetElsewhere)) as Pick.Unsure
        assertEquals(2, unsure.options.size)
        assertEquals(sheetElsewhere, unsure.nearest(spot))
        assertEquals(other, unsure.nearest(Spot(540f, 1400f)), "terdekat dengan target terakhir, bukan titik awal")
    }

    @Test
    fun `judul halaman bukan tombol`() {
        val title = ScreenText("Checkout", 0, 80, 1080, 200)
        val order = ScreenText("Buat Pesanan", 540, 1900, 1080, 2030, clickable = true)
        assertEquals(Pick.Tap(order.center), picker(product).pick(false, listOf(title, order)))
    }

    @Test
    fun `tombol beli hilang berarti halaman berganti`() {
        assertEquals(noButton, picker(product).pick(true, emptyList()))
        assertEquals(noButton, picker(product).pick(false, emptyList()))
        // Kalau tombolnya memang tidak pernah terbaca, klik tetap jalan seperti biasa.
        assertEquals(stay, picker(label = null).pick(true, emptyList()))
        assertEquals(stay, picker(label = "Mulai 00:12").pick(true, emptyList()))
    }

    @Test
    fun `Ingatkan Saya tidak diketuk sampai berubah jadi tombol beli`() {
        val p = picker(label = "Ingatkan Saya")
        assertEquals(true, p.startedOnReminder)
        assertEquals(Pick.Wait(Hold.SALE_NOT_STARTED), p.pick(true, emptyList(), reminder = true))
        assertEquals(stay, p.pick(true, listOf(product)))
    }

    private fun t(text: String, left: Int, top: Int, right: Int = left + 300, bottom: Int = top + 50) =
        ScreenText(text, left, top, right, bottom)

    @Test
    fun `angka rupiah`() {
        assertEquals(listOf("Rp999", "Rp99.000", "Rp1.250.000"), listOf(999L, 99_000L, 1_250_000L).map(PriceRules::format))
        assertEquals(listOf(99_000L), PriceRules.amounts("Rp99.000"))
        assertEquals(listOf(1_234_567L), PriceRules.amounts("Rp 1.234.567"))
        assertEquals(listOf(99_000L), PriceRules.amounts("99.000"))
        for (no in listOf("Rp1,5jt", "Rp15jt", "Rp99rb", "Rp 99 RB", "12:00", "1", "")) {
            assertEquals(emptyList(), PriceRules.amounts(no), no)
        }
        assertEquals("Rp1.234.567", PriceRules.format(1_234_567))
        assertEquals("Rp500", PriceRules.format(500))
    }

    @Test
    fun `total dibaca dari halaman checkout`() {
        val page = listOf(
            t("Subtotal untuk Produk", 40, 1000), t("Rp150.000", 800, 1000),
            t("Total Diskon Produk", 40, 1080), t("-Rp60.000", 800, 1080),
            t("Subtotal Pengiriman", 40, 1160), t("Rp9.000", 800, 1160),
            t("Total Pembayaran", 40, 1240), t("Rp99.000", 800, 1240),
            t("Buat Pesanan", 700, 2250),
        )
        assertEquals(99_000L, PriceRules.findTotal(page))
        // Bilah bawah: label di atas, angka di bawahnya, "Rp" terpisah.
        assertEquals(99_000L, PriceRules.findTotal(listOf(t("Total", 300, 2200), t("Rp", 300, 2255, 340), t("99.000", 345, 2255), t("Buat Pesanan", 700, 2200))))
        assertEquals(99_000L, PriceRules.findTotal(listOf(t("Total Pesanan (1 Produk): Rp99.000", 40, 900))))
    }

    @Test
    fun `kalau ragu pilih angka terbesar atau tidak menjawab`() {
        assertEquals(150_000L, PriceRules.findTotal(listOf(t("Total", 40, 100), t("Rp99.000", 400, 100), t("Rp150.000", 700, 100))))
        assertNull(PriceRules.findTotal(listOf(t("Rp99.000", 400, 100), t("Buat Pesanan", 700, 100))))
        assertNull(PriceRules.findTotal(listOf(t("Total Hemat", 40, 100), t("Rp51.000", 400, 100))))
        assertNull(PriceRules.findTotal(listOf(t("Total Pembayaran", 40, 100), t("Rp99.000", 400, 900))))
    }

    @Test
    fun `persentil nearest-rank`() {
        val v = (1..20).map { it.toDouble() }
        assertEquals(10.0, v.percentile(50.0))
        assertEquals(19.0, v.percentile(95.0))
        assertEquals(20.0, v.percentile(100.0))
        assertEquals(3.0, listOf(3.0).percentile(95.0))
    }
}
