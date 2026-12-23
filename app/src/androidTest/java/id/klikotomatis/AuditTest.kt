package id.klikotomatis

import android.app.UiAutomation
import android.content.Intent
import android.graphics.PointF
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ScrollView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.ServerTime
import id.klikotomatis.core.StopReason
import id.klikotomatis.core.TimeSource
import java.time.LocalDateTime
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
    private val base = ClickSettings(startAt = Schedule.parse("30-09-2026 || 11:59:59.858"), stopAfterMs = 3_000)
    private lateinit var service: ClickerService

    private fun audit(text: String) = Log.i("AUDIT", text)

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().readText()

    private fun <T> waitFor(what: String, timeoutMs: Long = 20_000, poll: () -> T?): T {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            poll()?.let { return it }
            Thread.sleep(50)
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

    private fun openTestScreen(samePage: Boolean = false) {
        inst.targetContext.startActivity(
            Intent(inst.targetContext, PrecisionTestActivity::class.java)
                .putExtra(PrecisionTestActivity.EXTRA_SAME_PAGE, samePage)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        waitFor("layar uji") { node("Mulai uji", exact = true) }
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
        val jitter = number("goyangan ([\\d,]+) ms")
        val afterCheckout = number("(\\d+) klik masih masuk")?.toInt()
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
        val firsts = ArrayList<Double>()
        for (gap in listOf(30, 40, 50)) {
            val r = runTest(base.copy(gapMs = gap))
            audit(
                "jeda $gap ms selama 3 dtk: klik pertama %+.1f ms (kirim %+.1f), diterima ${r.received}/${r.report.clicks}, rata-rata %.1f ms, goyangan %.1f ms, latensi %.1f ms, periksa layar %.1f ms, ${r.report.reason}"
                    .format(r.first, r.report.firstClickErrorMs, r.gap, r.jitter, r.report.latencyMs, r.report.probeMs),
            )
            firsts += r.first!!
            assertEquals(StopReason.DURATION, r.report.reason)
            assertTrue(abs(r.received!! - r.report.clicks) <= 1, "klik hilang: ${r.received} dari ${r.report.clicks}")
        }
        repeat(6) { firsts += runTest(base.copy(stopAfterClicks = 3)).first!! }
        val sorted = firsts.map { abs(it) }.sorted()
        audit("klik pertama dari ${firsts.size} jadwal: ${firsts.joinToString { "%+.1f".format(it) }} ms")
        audit("klik pertama: median %.1f ms, terburuk %.1f ms".format(sorted[sorted.size / 2], sorted.last()))
        screenshot("uji")
        assertTrue(sorted[sorted.size / 2] < 15, "median meleset ${sorted[sorted.size / 2]} ms")
    }

    @Test
    fun d_berhentiDiJumlahKlik() {
        openTestScreen()
        val r = runTest(base.copy(gapMs = 40, stopAfterMs = 10_000, stopAfterClicks = 15))
        audit("batas 15 klik: diterima ${r.received}, ${r.report.reason}")
        assertEquals(StopReason.CLICK_LIMIT, r.report.reason)
        assertEquals(15, r.received)
    }

    @Test
    fun e1_alurBeliSampaiCheckout() {
        openTestScreen()
        assertNotNull(node("Tiru alur beli")).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val runs = listOf(30, 40, 40, 50, 50).map { gap -> runTest(base.copy(gapMs = gap, stopAfterMs = 10_000)) }
        audit(
            "alur beli (lembar varian, lalu checkout yang lambat dimuat): total klik ${runs.map { it.received }}, " +
                "klik yang mengenai Buat Pesanan ${runs.map { it.afterCheckout }}, berhenti ${runs.map { it.report.reason }.distinct()}",
        )
        screenshot("alur-beli")
        for (r in runs) {
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals("Buat Pesanan", r.report.detail)
            assertEquals(0, r.afterCheckout, "ada klik yang mengenai Buat Pesanan")
        }
    }

    /** Kasus tersulit: tombolnya berubah seketika di halaman yang sama. */
    @Test
    fun e2_checkoutDiHalamanYangSama() {
        openTestScreen(samePage = true)
        assertNotNull(node("Tiru alur beli")).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val extra = listOf(30, 40, 40, 50, 50).map { gap ->
            val r = runTest(base.copy(gapMs = gap, stopAfterMs = 10_000))
            assertEquals(StopReason.CHECKED_OUT, r.report.reason)
            assertEquals("Buat Pesanan", r.report.detail)
            r.afterCheckout!!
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
        audit("aplikasi Setelan: halaman baru terdeteksi (${r.detail}) setelah ${r.clicks} klik, ${r.reason}, periksa layar %.1f ms".format(r.probeMs))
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

    @Test
    fun i_tampilan() {
        RunHistory(inst.targetContext).clear()
        SettingsStore(inst.targetContext).save(ClickSettings(Schedule.next(LocalDateTime.now(Schedule.WIB), base.startAt.toLocalTime())))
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
        onMain { service.panel.show() }
        screenshot("panel")
        assertTrue(onMain { service.panel.visible })
    }

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), match)?.let { return it }
        return null
    }

    private companion object {
        /** Namanya berbeda antarversi Android. */
        val HOTSPOT = listOf("Hotspot & tethering", "Portable hotspot")
    }
}
