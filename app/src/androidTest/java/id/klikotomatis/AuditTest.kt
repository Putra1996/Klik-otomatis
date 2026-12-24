package id.klikotomatis

import android.app.Activity
import android.app.NotificationManager
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.PointF
import android.graphics.Rect
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.klikotomatis.PrecisionTestActivity.Scene
import id.klikotomatis.core.CheckoutStage
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.NANOS_PER_SEC
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.ServerTime
import id.klikotomatis.core.StopReason
import id.klikotomatis.core.TimeSource
import id.klikotomatis.core.percentile
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Audit di Android sungguhan: layanan aksesibilitas, `dispatchGesture`, dan APK rilis yang sama dengan
 * yang dipasang pengguna. Angkanya dicatat ke logcat dengan tag AUDIT.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AuditTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val automation: UiAutomation =
        inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val base = ClickSettings(
        startAt = Schedule.parse("30-09-2026 || 11:59:59.858"), stopAfterMs = 3_000, priceGuard = false, hasVariants = false,
    )
    private lateinit var service: ClickerService

    private fun audit(text: String) = Log.i("AUDIT", text)

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().readText()

    private fun <T> waitFor(what: String, timeoutMs: Long = 20_000, everyMs: Long = 50, poll: () -> T?): T {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            poll()?.let { return it }
            Thread.sleep(everyMs)
        }
        throw AssertionError("Terlalu lama menunggu $what")
    }

    private fun <T> onMain(action: () -> T): T {
        val out = AtomicReference<T>()
        inst.runOnMainSync { out.set(action()) }
        return out.get()
    }

    private fun screenshot(name: String) {
        Thread.sleep(700)
        shell("screencap -p /data/local/tmp/audit-$name.png")
    }

    @Before
    fun setUp() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shell("pm grant ${inst.targetContext.packageName} android.permission.POST_NOTIFICATIONS")
        }
        if (ClickerService.instance == null) {
            val name = "${inst.targetContext.packageName}/${ClickerService::class.java.name}"
            shell("settings delete secure enabled_accessibility_services")
            shell("settings put secure enabled_accessibility_services $name")
            shell("settings put secure accessibility_enabled 1")
        }
        service = waitFor("layanan aksesibilitas") { ClickerService.instance }
        if (SyncManager.current == null) {
            SyncManager.sync()
            waitFor("sinkron jam", 40_000) { if (SyncManager.running) null else true }
            if (SyncManager.current == null) {
                audit("sinkron online gagal di lingkungan uji, memakai jam emulator")
                SyncManager.current = ServerTime(
                    System.currentTimeMillis() * NANOS_PER_MS - androidClock.now(), NANOS_PER_MS,
                    TimeSource.NTP_ONLY, androidClock.now(), null, null,
                )
            }
        }
    }

    @After
    fun tearDown() {
        service.controller.stop()
        waitFor("run selesai") { if (service.controller.phase == RunController.Phase.IDLE) true else null }
        onMain { service.panel.hide() }
        shell("input keyevent KEYCODE_HOME")
        Thread.sleep(500)
    }

    private fun node(text: String, exact: Boolean = false): AccessibilityNodeInfo? =
        service.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)
            ?.firstOrNull { it.isVisibleToUser && (!exact || it.text?.toString() == text) }

    /** Bahan diagnosis kalau layar menampilkan teks yang tidak ditemukan pemantau. */
    private fun logWhatServiceSees(moment: String, keyword: String) {
        fun describe(name: String, root: AccessibilityNodeInfo?) {
            Log.i("LIHAT", "$moment, $name: jendela=${root?.windowId} ${root?.packageName} ${root?.className} anak=${root?.childCount}")
            root?.findAccessibilityNodeInfosByText(keyword).orEmpty().forEach {
                val b = Rect().also(it::getBoundsInScreen)
                Log.i("LIHAT", "  '${it.text}' terlihat=${it.isVisibleToUser} $b")
            }
        }
        fun tree(node: AccessibilityNodeInfo, depth: Int) {
            val b = Rect().also(node::getBoundsInScreen)
            val text = node.text?.map { if (it.code in 32..126) it.toString() else "\\u%04x".format(it.code) }?.joinToString("")
            Log.i("LIHAT", " ".repeat(depth) + "${node.className?.toString()?.substringAfterLast('.')} '$text' ${node.isVisibleToUser} ${b.toShortString()}")
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child == null) Log.i("LIHAT", " ".repeat(depth + 1) + "anak $i tidak diberikan") else tree(child, depth + 1)
            }
        }
        val root = service.rootInActiveWindow
        describe("akar", root)
        describe("kata pertama", root?.findAccessibilityNodeInfosByText(keyword.substringBefore(' '))?.firstOrNull())
        root?.let { tree(it, 0) }
    }

    private fun openTestScreen(scene: Scene? = null, sheetAfter: Int = 10, runs: Int = SERIES, extra: Int = 0) {
        inst.targetContext.startActivity(
            Intent(inst.targetContext, PrecisionTestActivity::class.java)
                .putExtra(PrecisionTestActivity.EXTRA_SCENE, scene?.name)
                .putExtra(PrecisionTestActivity.EXTRA_SHEET_AFTER, sheetAfter)
                .putExtra(PrecisionTestActivity.EXTRA_RUNS, runs)
                .putExtra("sibuk", extra)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        try {
            waitFor("layar uji") {
                // "Pixel Launcher isn't responding": launcher emulator yang macet setelah menyala, menutupi layar uji.
                service.rootInActiveWindow?.takeIf { it.packageName == "android" }?.let {
                    node("Wait", exact = true)?.run {
                        audit("dialog sistem ditutup: ${it.findAccessibilityNodeInfosByText("responding").firstOrNull()?.text}")
                        performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        Thread.sleep(500)
                    }
                }
                node("Mulai uji", exact = true)
            }
        } catch (e: AssertionError) {
            logWhatServiceSees("layar uji tidak terlihat", "Mulai uji")
            throw e
        }
        Thread.sleep(1500)
    }

    private fun padCenter(): PointF {
        val r = Rect().also { waitFor("tombol tiruan") { node("Beli Sekarang", exact = true) }.getBoundsInScreen(it) }
        return PointF(r.exactCenterX(), r.exactCenterY())
    }

    /** Angka yang dibaca dari layar uji, persis seperti yang dilihat pengguna. */
    private class Result(val text: String, val report: RunReport) {
        private fun number(pattern: String) =
            Regex(pattern).find(text)?.groupValues?.get(1)?.replace(',', '.')?.toDouble()

        val first = number("diterima ([+-][\\d,]+) ms dari jadwal")
        val received = number("(\\d+) klik diterima dari")?.toInt()
        val gap = number("Jeda rata-rata ([\\d,]+) ms")
        val gapP95 = number("p95 ([\\d,]+) ms")
        val gapP99 = number("p99 ([\\d,]+) ms")
        val gapMax = number("terburuk ([\\d,]+) ms")
        val onWrong = number("(\\d+) klik di (?:tombol yang salah|halaman pemeriksaan keamanan)")?.toInt()
        val onOrder = number("(\\d+) klik mengenai Buat Pesanan")?.toInt()
        val onReminder = number("(\\d+) klik mengenai Ingatkan Saya")?.toInt()
    }

    /** Simpan setelan, tekan "Mulai uji" di layar, tunggu hasilnya. Layar uji berjalan di proses lain. */
    private fun runTest(settings: ClickSettings): Result {
        SettingsStore(inst.targetContext).save(settings)
        waitFor("tombol uji siap") { node("Mulai uji", exact = true)?.takeIf { it.isEnabled } }
            .performAction(AccessibilityNodeInfo.ACTION_CLICK)
        waitFor("uji dijadwalkan") { node("dijadwalkan pada") }
        val text = waitFor("hasil uji", 45_000) { node("Berhenti:")?.text?.toString()?.takeIf { "diterima" in it } }
        val report = waitFor("laporan") { service.controller.lastReport }
        return Result(text, report)
    }

    private fun startNow(settings: ClickSettings, point: PointF): () -> RunReport? {
        val report = AtomicReference<RunReport>()
        assertNull(onMain { service.controller.start(settings, point, immediate = true) { report.set(it) } })
        return { report.get() }
    }

    @Test
    fun a_jamServer() {
        val t = assertNotNull(SyncManager.current)
        audit("jam server: sumber=${t.source} batas=±%.1f ms ping=%s ms shopee-ntp=%s ms".format(
            t.errorNanos / 1e6,
            t.shopeeRttNanos?.let { "%.1f".format(it / 1e6) }, t.shopeeMinusNtpNanos?.let { "%.1f".format(it / 1e6) },
        ))
    }

    @Test
    fun b_waktuLewatDitolak() {
        val problem = onMain { service.controller.start(base, PointF(10f, 10f), immediate = false) }
        assertEquals("Waktu 30-09-2026 || 11:59:59.858 sudah lewat.", problem)
        assertEquals(RunController.Phase.IDLE, service.controller.phase)
    }

    @Test
    fun c_klikPertamaDanJeda() {
        openTestScreen()
        for (gap in listOf(30, 40, 50)) {
            val r = runTest(base.copy(gapMs = gap, stopAfterMs = 10_000))
            audit(
                "jeda $gap ms selama 10 dtk: klik pertama %+.1f ms (kirim %+.1f), diterima ${r.received}/${r.report.clicks}, rata-rata %.1f ms, p95 %.1f, p99 %.1f, terburuk %.1f ms, latensi %.1f ms, periksa layar %.1f ms, ${r.report.reason}"
                    .format(r.first, r.report.firstClickErrorMs, r.gap, r.gapP95, r.gapP99, r.gapMax, r.report.latencyMs, r.report.probeMs),
            )
            assertEquals(StopReason.DURATION, r.report.reason)
            assertTrue(abs(r.received!! - r.report.clicks) <= 1, "klik hilang: ${r.received} dari ${r.report.clicks}")
        }
    }

    /** Tombol "Uji 20 kali", persis seperti yang dijalankan pengguna di HP-nya. */
    @Test
    fun c2_uji20Kali() {
        openTestScreen()
        SettingsStore(inst.targetContext).save(base)
        waitFor("tombol uji 20 kali") { node("Uji 20 kali", exact = true) }.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        // Jarang diperiksa, supaya pembacaan layar tidak ikut mengganggu pengukuran.
        val text = waitFor("hasil $SERIES jadwal", SERIES * 20_000L, everyMs = 2_000) { node("Hasil $SERIES jadwal")?.text?.toString() }
        audit("uji $SERIES kali: ${text.replace('\n', ' ')}")
        screenshot("uji")
        val median = Regex("meleset: median ([\\d,]+) ms").find(text)!!.groupValues[1].replace(',', '.').toDouble()
        val lost = Regex("Klik hilang: (-?\\d+) dari").find(text)!!.groupValues[1].toInt()
        assertTrue(median < 15, "median meleset $median ms")
        assertTrue(abs(lost) <= 1, "klik hilang: $lost")
    }

    @Test
    fun d_berhentiDiJumlahKlik() {
        openTestScreen()
        val r = runTest(base.copy(gapMs = 40, stopAfterMs = 10_000, stopAfterClicks = 15))
        audit("batas 15 klik: diterima ${r.received}, ${r.report.reason}")
        assertEquals(StopReason.CLICK_LIMIT, r.report.reason)
        assertEquals(15, r.received)
    }

    private fun assertNeverOrders(what: String, scene: Scene, gaps: List<Int>) {
        openTestScreen(scene)
        val runs = gaps.map { gap -> runTest(base.copy(gapMs = gap, stopAfterMs = 10_000)) }
        audit(
            "$what: total klik ${runs.map { it.received }}, klik di Buat Pesanan ${runs.map { it.onOrder }}, " +
                "berhenti ${runs.map { it.report.reason }.distinct()}, tertahan ${runs.map { it.report.hold }.distinct()}",
        )
        screenshot("alur-${scene.name.lowercase()}")
        for (r in runs) {
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals("Buat Pesanan", r.report.detail)
            assertEquals(0, r.onOrder, "ada klik yang mengenai Buat Pesanan")
        }
    }

    /** Lembar varian dengan tombol di tempat lain, lalu checkout yang lambat dimuat tepat di titik klik semula. */
    @Test
    fun e0_tombolVarianPindah() = assertNeverOrders("alur beli, tombol varian pindah", Scene.MOVED, listOf(30, 40, 40, 50, 50))

    @Test
    fun e1_tombolVarianTetap() = assertNeverOrders("alur beli, tombol varian tetap", Scene.SAME_SPOT, listOf(30, 40, 50))

    @Test
    fun e3_satuJendela() = assertNeverOrders("alur beli dalam satu jendela", Scene.INLINE, listOf(30, 40, 40, 50, 50))

    /** Kasus tersulit: tombolnya berubah seketika di halaman yang sama. */
    @Test
    fun e2_checkoutDiHalamanYangSama() {
        openTestScreen(Scene.SWAP)
        val extra = listOf(30, 40, 40, 50, 50).map { gap ->
            val r = runTest(base.copy(gapMs = gap, stopAfterMs = 10_000))
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals("Buat Pesanan", r.report.detail)
            r.onOrder!!
        }
        audit("tombol berubah jadi Buat Pesanan di klik ke-20; klik yang masih masuk sesudahnya (5 uji): $extra")
        screenshot("checkout")
        assertTrue(extra.max() <= 3, "terlalu banyak klik setelah checkout: $extra")
    }

    /**
     * Titik klik sama-sama berisi tombol di halaman lama dan baru, seperti Beli Sekarang dan Buat Pesanan.
     * "Airplane mode" sengaja tidak dipakai: sejak Android 14 tombol sensitif itu disembunyikan dari layanan
     * aksesibilitas biasa.
     */
    @Test
    fun f_halamanBaruDiAplikasiLain() {
        inst.targetContext.startActivity(
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        waitFor("menu Setelan") { node("Network & internet") }
        Thread.sleep(4000) // daftar masih bergeser saat saran Setelan dimuat
        val at = Rect().also { waitFor("menu Setelan") { node("Network & internet") }.getBoundsInScreen(it) }
        val settings = base.copy(stopAfterMs = 10_000, pageKeywords = HOTSPOT)
        val finished = startNow(settings, PointF(at.exactCenterX(), at.exactCenterY()))
        val r = waitFor("berhenti di halaman baru", 40_000) { finished() }
        if (r.reason != StopReason.CHECKED_OUT) logWhatServiceSees("setelah berhenti", HOTSPOT.first())
        audit("aplikasi Setelan: halaman baru terdeteksi (${r.detail}) setelah ${r.clicks} klik, ${r.reason}, periksa layar %.1f ms, layar tidak terbaca %.1f ms".format(r.probeMs, r.unreadableMs))
        screenshot("aplikasi-lain")
        assertEquals(StopReason.CHECKED_OUT, r.reason)
        assertTrue(HOTSPOT.any { node(it) != null }, "ketukan tidak boleh menembus halaman yang terdeteksi")
    }

    @Test
    fun g_berhentiSaatPindahAplikasi() {
        openTestScreen()
        val finished = startNow(base.copy(stopAfterMs = 20_000), padCenter())
        waitFor("klik berjalan") { if (service.controller.clicks > 5) true else null }
        shell("am start -a android.settings.SETTINGS")
        val r = waitFor("berhenti", 25_000) { finished() }
        audit("pindah aplikasi: ${r.reason} ke ${r.detail}")
        assertEquals(StopReason.LEFT_APP, r.reason)
    }

    /** Tombol fisik hanya bisa ditekan dari luar, jadi skrip audit.sh melakukannya setelah membaca log ini. */
    @Test
    fun h_tombolVolumeMenghentikan() {
        openTestScreen()
        val finished = startNow(base.copy(stopAfterMs = 20_000), padCenter())
        waitFor("klik berjalan") { if (service.controller.clicks > 5) true else null }
        Log.i("HOST", "tekan-volume")
        val r = waitFor("berhenti", 25_000) { finished() }
        audit("tombol volume: ${r.reason}")
        assertEquals(StopReason.USER_STOP, r.reason)
    }

    /** Harga di halaman tiruan Rp99.000. */
    @Test
    fun e4_hargaMaksimum() {
        openTestScreen(Scene.MOVED)
        val flow = base.copy(stopAfterMs = 10_000)
        val stopped = runTest(flow.copy(maxPrice = 50_000, priceGuard = true))
        audit("berhenti di checkout, batas Rp50.000: ${stopped.report.shortText().replace('\n', ' ')}")
        assertEquals(StopReason.CHECKED_OUT, stopped.report.reason)
        assertEquals(99_000L, stopped.report.total)
        assertTrue(stopped.report.tooExpensive)
        assertEquals(0, stopped.onOrder)
        screenshot("harga")

        val buy = flow.copy(checkoutStage = CheckoutStage.ORDER_PLACED, priceGuard = true)
        val refused = List(3) { runTest(buy.copy(maxPrice = 98_999)) }
        audit("sampai pesanan dibuat, batas Rp98.999: ${refused.map { it.report.reason }}, klik di Buat Pesanan ${refused.map { it.onOrder }}")
        val ordered = List(6) { runTest(buy.copy(maxPrice = 99_000)) }
        audit("sampai pesanan dibuat, batas Rp99.000: ${ordered.map { it.report.reason }}, klik di Buat Pesanan ${ordered.map { it.onOrder }}")
        for (r in refused) {
            assertEquals(StopReason.PRICE_TOO_HIGH, r.report.reason)
            assertEquals(0, r.onOrder, "Buat Pesanan ditekan walau harganya melewati batas")
        }
        for (r in ordered) {
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals("Pesanan Berhasil", r.report.detail)
            assertEquals(1, r.onOrder, "Buat Pesanan harus ditekan tepat sekali")
        }
    }

    @Test
    fun e5_ingatkanSaya() {
        openTestScreen(Scene.REMINDER)
        val runs = List(3) { runTest(base) }
        audit(
            "tombol \"Ingatkan Saya\" sampai 300 ms setelah jam mulai: klik di Ingatkan Saya ${runs.map { it.onReminder }}, " +
                "klik pertama di tombol beli ${runs.joinToString { "%+.0f".format(it.first) }} ms",
        )
        for (r in runs) {
            assertEquals(0, r.onReminder)
            assertTrue(r.received!! > 10, "klik tidak dilanjutkan setelah tombolnya berubah")
        }
    }

    /** Ketukan pembuka membuka lembar varian, lalu klik pertama tepat di jamnya di tombol yang sudah pindah. */
    @Test
    fun e6_ketukanPembuka() {
        openTestScreen(Scene.MOVED, sheetAfter = 1)
        val runs = List(5) { runTest(base.copy(stopAfterMs = 10_000, hasVariants = true)) }
        audit("ketukan pembuka 800 ms lebih awal: klik pertama di lembar varian ${runs.joinToString { "%+.1f".format(it.first) }} ms, " +
            "dikirim ${runs.joinToString { "%+.1f".format(it.report.firstClickErrorMs) }} ms, ditahan ${runs.map { it.report.firstHeldBy }}, " +
            "${runs.map { it.report.reason }.distinct()}")
        for (r in runs) {
            assertTrue(r.report.openerSent)
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals(0, r.onOrder)
        }
        val median = runs.map { abs(it.first!!) }.percentile(50.0)
        assertTrue(median < 15, "median klik pertama meleset $median ms")
    }

    /** Tombol "Cek teks" ditekan dengan ketukan sungguhan, di halaman produk lalu di halaman checkout. */
    @Test
    fun e7_cekTeks() {
        fun check(expected: String): String {
            val at = IntArray(2)
            onMain { service.panel.checkButton.run { getLocationOnScreen(at); at[0] += width / 2; at[1] += height / 2 } }
            shell("input tap ${at[0]} ${at[1]}")
            return try {
                waitFor("hasil Cek teks", 8_000) { onMain { service.panel.statusText }.takeIf { expected in it } }
            } catch (e: AssertionError) {
                throw AssertionError("Cek teks menampilkan: ${onMain { service.panel.statusText }}", e)
            }
        }
        openTestScreen(Scene.SAME_SPOT)
        val point = padCenter()
        SettingsStore(inst.targetContext).run { save(base); this.point = point }
        onMain { service.panel.show() }
        Thread.sleep(500)
        val product = check("Checkout:")
        // Tanpa deteksi checkout, supaya halaman checkout tiruan tetap terbuka.
        for (clicks in listOf(12, 10)) {
            val finished = startNow(base.copy(stopOnCheckout = false, stopAfterClicks = clicks), point)
            waitFor("klik selesai") { finished() }
            Thread.sleep(1_500)
        }
        val checkout = check("Total: Rp")
        audit("Cek teks di halaman produk: ${product.replace('\n', ' ')} | di halaman checkout: ${checkout.replace('\n', ' ')}")
        screenshot("cek-teks")
        assertEquals("Checkout: tidak terlihat\nTotal: tidak terbaca\nTombol beli: ada di penanda\nHarga produk: tidak terbaca", product)
        assertEquals("Checkout: \"Buat Pesanan\"\nTotal: Rp99.000\nTombol beli: tidak terlihat", checkout)
    }

    /** Panel yang baru dipasang belum menerima sentuhan. Ketukan pengukur latensi tidak boleh tembus ke bawahnya. */
    @Test
    fun e8_ketukanPengukurTidakTembus() {
        openTestScreen()
        val point = padCenter()
        val arrived = List(5) {
            onMain { service.panel.hide() }
            Thread.sleep(1_000)
            val finished = startNow(base.copy(stopAfterClicks = 3), point)
            assertEquals(3, waitFor("klik selesai") { finished() }.clicks)
            onMain { service.panel.latencyTaps }
        }
        audit("panel baru dipasang lalu langsung mulai (5 uji): ketukan pengukur yang sampai ke panel $arrived dari 8")
        assertTrue(arrived.all { it == 8 }, "ketukan pengukur tidak sampai ke panel: $arrived")
    }

    /** Lembar varian terbuka, tertutup, lalu terbuka lagi. Klik harus ditahan lalu lanjut sampai checkout. */
    @Test
    fun e9_lembarTertutupLaluTerbukaLagi() {
        openTestScreen(Scene.REOPEN)
        val runs = listOf(30, 40, 40, 50, 50).map { runTest(base.copy(gapMs = it, stopAfterMs = 10_000)) }
        audit("lembar varian tertutup lalu terbuka lagi: ${runs.map { it.report.reason }.distinct()}, klik di Buat Pesanan " +
            "${runs.map { it.onOrder }}, ditahan terlama ${runs.map { it.report.longestHoldMs }} ms, layar tidak terbaca " +
            "${runs.map { it.report.unreadableMs.oneDecimal() }} ms")
        for (r in runs) {
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals(0, r.onOrder)
        }
    }

    /** Dua tombol beli sekaligus: ditahan 400 ms, lalu yang terdekat dipakai dan dicatat di Riwayat. */
    @Test
    fun e91_duaTombolBeli() {
        openTestScreen(Scene.TWO_BUTTONS)
        val runs = List(3) { runTest(base.copy(stopAfterMs = 10_000)) }
        val history = RunHistory(inst.targetContext).all().first()
        audit("dua tombol beli: ${runs.map { it.report.reason }.distinct()}, klik di tombol yang salah ${runs.map { it.onWrong }}, " +
            "ditahan terlama ${runs.map { it.report.longestHoldMs }} ms. Riwayat: ${history.replace('\n', ' ')}")
        screenshot("dua-tombol")
        for (r in runs) {
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals(0, r.onWrong)
            assertEquals(0, r.onOrder)
            assertTrue(r.report.guessed)
            assertTrue(r.report.longestHoldMs >= 400)
        }
        assertTrue("Ada beberapa tombol beli" in history)
        // Kalau Buat Pesanan juga boleh ditekan, produk yang salah bisa terbeli. Jadi tidak menebak.
        val careful = runTest(base.copy(checkoutStage = CheckoutStage.ORDER_PLACED, maxPrice = 99_000, priceGuard = true))
        audit("dua tombol beli, sampai pesanan dibuat: ${careful.report.shortText()}")
        assertEquals(StopReason.DURATION, careful.report.reason)
        assertEquals(0, careful.onWrong)
        assertNull(careful.onOrder)
    }

    /** Layar tiba-tiba tidak terbaca di tengah klik: sekejap = ditahan lalu lanjut, terus-menerus = run gagal. */
    @Test
    fun j0_layarTidakTerbacaSaatKlik() {
        openTestScreen()
        val point = padCenter()
        val sawBlind = listOf(300L, 60_000L).map { blindMs ->
            val finished = startNow(base.copy(stopAfterMs = 6_000), point)
            waitFor("klik berjalan") { if (service.controller.clicks > 5) true else null }
            service.pretendUnreadable = true
            val before = service.controller.clicks
            val r = try {
                Thread.sleep(minOf(blindMs, 700))
                val during = service.controller.clicks - before
                if (blindMs < 700) service.pretendUnreadable = false
                during to waitFor("selesai", 25_000) { finished() }
            } finally {
                service.pretendUnreadable = false
            }
            audit("layar tidak terbaca $blindMs ms: ${r.first} klik selama buta, total ${r.second.clicks}, ${r.second.reason}. " +
                r.second.fullText().replace('\n', ' '))
            r
        }
        assertEquals(StopReason.DURATION, sawBlind[0].second.reason, "gangguan sekejap tidak boleh menghentikan run")
        assertTrue(sawBlind[0].second.clicks > 60)
        assertEquals(StopReason.SCREEN_UNREADABLE, sawBlind[1].second.reason)
        for ((during, _) in sawBlind) assertTrue(during <= 2, "$during klik dikirim tanpa bisa melihat layar")
        assertTrue("RUN GAGAL" in RunHistory(inst.targetContext).all().first())
    }

    /** Layanan aksesibilitas dimatikan di tengah klik. Diulang karena saat matinya acak terhadap ketukan. */
    @Test
    fun j1_layananMatiSaatKlik() = repeat(3) { round ->
        if (round > 0) setUp()
        RunHistory(inst.targetContext).clear()
        openTestScreen()
        val finished = startNow(base.copy(stopAfterMs = 20_000), padCenter())
        waitFor("klik berjalan") { if (service.controller.clicks > 5) true else null }
        shell("settings delete secure enabled_accessibility_services")
        val r = waitFor("berhenti", 25_000) { finished() }
        val history = waitFor("riwayat") { RunHistory(inst.targetContext).all().firstOrNull()?.takeIf { "RUN GAGAL" in it } }
        audit("layanan dimatikan saat klik: ${r.reason} setelah ${r.clicks} klik. Riwayat: ${history.replace('\n', ' ')}")
        assertEquals(StopReason.SERVICE_STOPPED, r.reason)
        assertTrue("layanan aksesibilitas dimatikan" in history)
    }

    /** Setelan 1.0.0 dan 1.1.0 yang tersimpan disesuaikan sekali, lalu pilihan pengguna dihormati. */
    @Test
    fun i0_setelanLama() {
        val prefs = inst.targetContext.getSharedPreferences("setelan", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("mulai", "31-12-2026 || 23:59:59.858").putBoolean("lead_otomatis", false)
            .putInt("jeda", 30).putBoolean("sampai_pesanan", true).commit()
        val store = SettingsStore(inst.targetContext)
        val s = store.load()
        audit("setelan 1.0.0 dibuka versi ini: harga=${s.priceGuard}/${s.maxPrice}, ${Schedule.format(s.startAt)} otomatis=${s.autoLead}, " +
            "masalah=\"${s.problem()}\". Pemberitahuan: ${store.notice?.replace('\n', ' ')}")
        assertTrue(s.priceGuard && s.maxPrice == null && s.autoLead && s.hasVariants == null)
        assertEquals("01-01-2027 || 00:00:00.000", Schedule.format(s.startAt))
        assertEquals(30, s.gapMs)
        assertEquals(CheckoutStage.ORDER_PLACED, s.checkoutStage)
        assertTrue("harga maksimum" in assertNotNull(s.problem()))
        val main = inst.startActivitySync(
            Intent(inst.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        inst.waitForIdleSync()
        screenshot("setelan-lama")
        onMain { main.finish() }
        // Yang dimatikan pengguna sesudah itu tetap mati.
        store.save(s.copy(priceGuard = false, autoLead = false, startAt = Schedule.parse("31-12-2026 || 23:59:59.858")))
        val again = SettingsStore(inst.targetContext).load()
        assertTrue(!again.priceGuard && !again.autoLead)
        assertEquals("31-12-2026 || 23:59:59.858", Schedule.format(again.startAt))

        prefs.edit().clear().putString("mulai", "31-12-2026 || 12:00:00.000").putBoolean("lead_otomatis", true)
            .putBoolean("pembuka", true).putBoolean("pakai_harga", true).putLong("harga_maks", 55_000).commit()
        val v110 = SettingsStore(inst.targetContext)
        assertEquals(55_000L, v110.load().priceLimit)
        assertEquals(true, v110.load().hasVariants)
        assertNull(v110.notice)
    }

    /** Tombol Mulai di panel menolak sampai harga dan varian dijawab, lalu menampilkan jawabannya selama menunggu. */
    @Test
    fun i1_mulaiMenungguHargaDanVarian() {
        openTestScreen()
        inst.targetContext.getSharedPreferences("setelan", Context.MODE_PRIVATE).edit().clear().commit()
        val store = SettingsStore(inst.targetContext)
        fun pressStart(): String {
            onMain { service.panel.show(); service.panel.startButton.performClick() }
            Thread.sleep(300)
            return onMain { service.panel.statusText }
        }
        val s = store.load().copy(startAt = Schedule.fromEpochNanos(SyncManager.serverNow()!! + 3_600 * NANOS_PER_SEC))
        store.save(s)
        val noPrice = pressStart()
        store.save(s.copy(maxPrice = 50_000))
        val noVariant = pressStart()
        assertEquals(RunController.Phase.IDLE, service.controller.phase)
        store.save(s.copy(maxPrice = 50_000, hasVariants = true))
        val armed = pressStart()
        assertEquals(RunController.Phase.ARMED, service.controller.phase)
        screenshot("menunggu")
        audit("Mulai tanpa harga: \"$noPrice\" | tanpa jawaban varian: \"$noVariant\" | lengkap: \"${armed.replace('\n', ' ')}\"")
        assertTrue("harga maksimum" in noPrice)
        assertTrue("varian" in noVariant)
        assertTrue("Batas Rp50.000, punya varian" in armed)
    }

    /** Layanan dimatikan saat jadwal terpasang, lalu alarm sistem yang memeriksanya tanpa layanan. */
    @Test
    fun j_layananDimatikan() {
        val notifications = inst.targetContext.getSystemService(NotificationManager::class.java)
        notifications.cancelAll()
        val at = Schedule.fromEpochNanos(SyncManager.serverNow()!! + 600 * NANOS_PER_SEC)
        assertNull(onMain { service.controller.start(base.copy(startAt = at), PointF(300f, 900f), immediate = false) })
        shell("settings delete secure enabled_accessibility_services")
        val shown = waitFor("notifikasi jadwal terputus") { notifications.activeNotifications.firstOrNull() }
        audit("layanan dimatikan saat menunggu: \"${shown.notification.extras.getCharSequence("android.title")}\"")
        assertNull(ClickerService.instance)

        notifications.cancelAll()
        waitFor("notifikasi hilang") { if (notifications.activeNotifications.isEmpty()) true else null }
        val started = SystemClock.elapsedRealtime()
        Watchdog.armed(inst.targetContext, "uji alarm")
        waitFor("alarm pengawas", 90_000, everyMs = 500) { notifications.activeNotifications.firstOrNull() }
        audit("alarm pengawas tanpa layanan: memberi tahu setelah ${(SystemClock.elapsedRealtime() - started) / 1000} dtk")
        val record = shell("dumpsys notification --noredact").lines()
            .filter { "pkg=${inst.targetContext.packageName}" in it || "jadwal-terputus" in it && "mImportance" in it }
        audit("catatan sistem: ${record.take(3).joinToString(" | ") { it.trim().take(200) }}")
        screenshot("terputus-popup")
        Thread.sleep(1_500)
        shell("cmd statusbar expand-notifications")
        Thread.sleep(3_000)
        screenshot("terputus-laci")
        shell("cmd statusbar collapse")
        notifications.cancelAll()
    }

    @Test
    fun i_tampilan() {
        RunHistory(inst.targetContext).clear()
        inst.targetContext.getSharedPreferences("setelan", Context.MODE_PRIVATE).edit().clear().commit()
        val fresh = SettingsStore(inst.targetContext).load()
        assertEquals(LocalTime.NOON, fresh.startAt.toLocalTime())
        assertTrue(fresh.autoLead && fresh.priceGuard && fresh.maxPrice == null && fresh.hasVariants == null && fresh.openerMs == null && fresh.stopOnCheckout && fresh.checkoutStage == CheckoutStage.PAGE_OPENED)
        val main = inst.startActivitySync(
            Intent(inst.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        inst.waitForIdleSync()
        screenshot("utama-1")
        val scroll = assertNotNull(find(main.window.decorView) { it is ScrollView }) as ScrollView
        onMain { scroll.scrollTo(0, scroll.height * 3 / 4) }
        screenshot("utama-2")
        onMain { scroll.scrollTo(0, 100_000) }
        screenshot("utama-3")
        val hash = waitFor("hash di Tentang") { textIn(main, Regex("[0-9a-f]{64}")) }
        audit("Tentang: ${textIn(main, Regex("Klik Otomatis \\d.*"))}, SHA-256 $hash. Laporan: ${DeviceInfo.describe(main).replace('\n', ' ')}")
        assertTrue(hash.startsWith(DeviceInfo.apkHash(main)))
        onMain { service.panel.show() }
        screenshot("panel")
        assertTrue(onMain { service.panel.visible })
    }

    private fun textIn(main: Activity, pattern: Regex): String? =
        onMain { (find(main.window.decorView) { it is TextView && it.isShown && pattern.containsMatchIn(it.text) } as? TextView)?.text?.toString() }

    private fun openMain(): Activity = inst.startActivitySync(
        Intent(inst.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
    ).also { inst.waitForIdleSync() }

    private fun centerOf(text: String, nth: Int = 0): PointF {
        val r = Rect()
        waitFor(text) {
            service.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.filter { it.isVisibleToUser && it.text?.toString() == text }?.getOrNull(nth)
        }.getBoundsInScreen(r)
        return PointF(r.exactCenterX(), r.exactCenterY())
    }

    private fun press(button: () -> View): String {
        onMain { button().performClick() }
        Thread.sleep(300)
        return onMain { service.panel.statusText }.replace('\n', ' ')
    }

    /** Pasang penanda di [point] dan tampilkan panel dari awal. */
    private fun panelAt(point: PointF) {
        onMain { service.panel.hide() }
        SettingsStore(inst.targetContext).point = point
        onMain { service.panel.show() }
        Thread.sleep(500)
    }

    /**
     * Harga produk tiruan Rp90.000, total checkout Rp99.000. Batas yang tidak di bawah harga sekarang tidak
     * tersimpan di layar utama, dan Mulai menanyakannya sekali lagi atau menolaknya.
     */
    @Test
    fun k0_batasDibandingHargaSekarang() {
        val context = inst.targetContext
        context.getSharedPreferences("setelan", Context.MODE_PRIVATE).edit().clear().commit()
        val store = SettingsStore(context)
        val later = Schedule.fromEpochNanos(SyncManager.serverNow()!! + 3_600 * NANOS_PER_SEC)
        val s = store.load().copy(startAt = later, hasVariants = false)
        store.save(s)

        openTestScreen(Scene.LIST)
        panelAt(centerOf("Ingatkan Saya", 1))
        val hidden = press { service.panel.checkButton }
        assertNull(store.seen.session)
        panelAt(centerOf("Ingatkan Saya"))
        val card = press { service.panel.checkButton }
        audit("Cek teks di daftar flash sale: \"$card\" | harga disamarkan: \"$hidden\"")
        screenshot("daftar")
        assertTrue("Harga sesi: Rp79.000" in card && "Harga sesi: disamarkan" in hidden)
        assertEquals(79_000L, store.seen.session)
        assertEquals(90_000L, store.seen.product)

        openTestScreen(Scene.PRODUCT)
        val point = padCenter()
        panelAt(point)
        val product = press { service.panel.checkButton }
        store.save(s.copy(maxPrice = 95_000))
        val asked = press { service.panel.startButton }
        assertEquals(RunController.Phase.IDLE, service.controller.phase)
        screenshot("batas-ditanya")
        press { service.panel.startButton }
        assertEquals(RunController.Phase.ARMED, service.controller.phase)
        service.controller.stop()
        waitFor("batal") { if (service.controller.phase == RunController.Phase.IDLE) true else null }
        store.save(s.copy(maxPrice = 95_000, checkoutStage = CheckoutStage.ORDER_PLACED))
        val refused = List(2) { press { service.panel.startButton } }
        assertEquals(RunController.Phase.IDLE, service.controller.phase)
        audit("Cek teks di halaman produk: \"$product\" | Mulai dengan batas Rp95.000: \"$asked\" | sampai pesanan dibuat, dua kali: $refused")
        assertTrue("Harga produk: Rp90.000" in product)
        assertTrue("sekali lagi" in asked)
        assertTrue(refused.all { "tidak di bawah harga sekarang" in it && "sekali lagi" !in it })

        // Layar utama menolak batas yang sama.
        fun type(price: String): Pair<Long?, String?> {
            val main = openMain()
            val field = assertNotNull(find(main.window.decorView) { it is EditText && it.contentDescription == "Harga maksimum dalam rupiah" }) as EditText
            onMain { field.setText(price); field.requestRectangleOnScreen(Rect(0, -400, field.width, field.height * 5), true) }
            screenshot("harga-$price")
            val info = textIn(main, Regex("Tidak disimpan|melewati batas ini"))
            onMain { main.finish() }
            return store.load().maxPrice to info
        }
        val typed = listOf("95000", "85000").map { type(it) }

        // Total checkout pada harga normal adalah pembanding yang tepat: 95.000 ada di bawah 99.000.
        openTestScreen(Scene.PRODUCT)
        for (clicks in listOf(12, 10)) {
            val finished = startNow(base.copy(stopOnCheckout = false, stopAfterClicks = clicks), point)
            waitFor("klik selesai") { finished() }
            Thread.sleep(1_500)
        }
        panelAt(point)
        val checkout = press { service.panel.checkButton }
        assertEquals(99_000L, store.seen.total)
        val typedAgain = listOf("95000", "99000").map { type(it) }
        audit("batas diketik di layar utama: 95000 -> ${typed[0]}, 85000 -> ${typed[1]}. Sesudah \"$checkout\": 95000 -> ${typedAgain[0]}, 99000 -> ${typedAgain[1]}")
        assertEquals(listOf(null, 85_000L, 95_000L, null), (typed + typedAgain).map { it.first })
        assertTrue("Tidak disimpan" in typed[0].second!! && "Tidak disimpan" in typedAgain[1].second!!)

        openTestScreen(Scene.PRODUCT)
        store.save(s.copy(maxPrice = 95_000))
        panelAt(padCenter())
        press { service.panel.startButton }
        assertEquals(RunController.Phase.ARMED, service.controller.phase, "total normal Rp99.000 sudah ditolak batas Rp95.000")
    }

    /** Captcha atau gangguan jaringan muncul di tengah klik: berhenti dengan status gagal, tanpa diketuk. */
    @Test
    fun k1_halamanPenghalang() {
        // SEMENTARA: percobaan
        openTestScreen(Scene.BLOCKED)
        val rows = List(96) { i ->
            id.klikotomatis.core.ScreenGuard.cara = i % 3
            ScreenWatcher.ragu = 0
            val r = runTest(base.copy(stopAfterMs = 10_000))
            listOf(i % 3, listOf(0, 30, 60, 100)[i / 3 % 4], r.onWrong ?: -1, r.report.clicks, ScreenWatcher.ragu, r.report.longestHoldMs.toInt(), r.report.reason.ordinal)
        }
        for (c in 0..2) for (f in listOf(0, 30, 60, 100)) {
            val mine = rows.filter { it[0] == c && it[1] == f }
            audit("cara $c macet $f: nyasar ${mine.map { it[2] }}, klik ${mine.map { it[3] }}, ragu ${mine.map { it[4] }}, tahan ${mine.map { it[5] }}, alasan ${mine.map { it[6] }.distinct()}")
        }
        for (busy in listOf(0, 8, 16, 25, 40)) {
            openTestScreen(extra = busy)
            for (k in 0 until 2) for (c in 0..2) {
                id.klikotomatis.core.ScreenGuard.cara = c
                ScreenWatcher.ragu = 0
                val r = runTest(base.copy(stopAfterMs = 4_000))
                audit("sibuk $busy cara $c: klik ${r.report.clicks}, diterima ${r.received}, rata-rata ${r.gap}, p95 ${r.gapP95}, terburuk ${r.gapMax}, periksa ${r.report.probeMs}, ragu ${ScreenWatcher.ragu}")
            }
        }
    }

    /** Checkout yang baru muncul setelah 2,5 detik bukan penghalang: ditunggu, lalu total dibaca. */
    @Test
    fun k2_checkoutLama() {
        openTestScreen(Scene.SLOW)
        val runs = List(3) { runTest(base.copy(stopAfterMs = 10_000)) }
        audit("checkout yang dimuat 2,5 detik: ${runs.map { it.report.reason }.distinct()}, klik di Buat Pesanan ${runs.map { it.onOrder }}, " +
            "ditahan ${runs.map { it.report.longestHoldMs }} ms, total ${runs.map { it.report.total }}")
        for (r in runs) {
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals(0, r.onOrder)
            assertEquals(99_000L, r.report.total)
            assertTrue(r.report.longestHoldMs > 1_500)
        }
    }

    /** Pesanan ternyata jadi 0,6 detik setelah klik berhenti, dengan total di atas batas. */
    @Test
    fun k3_pesananTerlanjurDibuat() {
        val history = RunHistory(inst.targetContext)
        history.clear()
        openTestScreen(Scene.LATE_ORDER)
        val before = runTest(base.copy(stopAfterMs = 10_000, maxPrice = 100_000, priceGuard = true))
        val fine = waitFor("pesanan tercatat") { history.all().first().takeIf { "Pesanan sudah dibuat" in it } }
        assertNull(history.alarm)
        runTest(base.copy(stopAfterMs = 10_000, maxPrice = 50_000, priceGuard = true))
        val entry = waitFor("pesanan tercatat") { history.all().first().takeIf { "PESANAN SUDAH DIBUAT — CEK HARGA" in it } }
        val panel = waitFor("panel diperbarui") { onMain { service.panel.statusText }.takeIf { "PESANAN SUDAH DIBUAT" in it } }
        audit("pesanan terlanjur dibuat: di bawah batas \"${fine.replace('\n', ' ')}\" | di atas batas \"${entry.replace('\n', ' ')}\" | panel \"${panel.replace('\n', ' ')}\"")
        assertEquals(StopReason.CHECKED_OUT, before.report.reason)
        assertEquals(2, history.all().size, "kabar susulan harus mengganti catatan, bukan menambah")
        onMain { service.panel.hide() }
        val main = openMain()
        assertNotNull(textIn(main, Regex("^PESANAN SUDAH DIBUAT — CEK HARGA$")))
        screenshot("spanduk")
        val scroll = assertNotNull(find(main.window.decorView) { it is ScrollView }) as ScrollView
        onMain { scroll.scrollTo(0, 100_000) }
        screenshot("riwayat")
        onMain { find(main.window.decorView) { it is TextView && it.text.toString() == "Sudah saya cek" }!!.performClick() }
        assertNull(history.alarm)
        assertNull(textIn(main, Regex("^PESANAN SUDAH DIBUAT — CEK HARGA$")))
        onMain { main.finish() }
    }

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), match)?.let { return it }
        return null
    }

    private companion object {
        /** Cukup banyak supaya p99 tidak sama saja dengan yang terburuk. */
        const val SERIES = 100

        /** Namanya berbeda antarversi Android. */
        val HOTSPOT = listOf("Hotspot & tethering", "Portable hotspot")
    }
}
