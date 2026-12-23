package id.klikotomatis

import android.app.Activity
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
import android.widget.ScrollView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.ServerTime
import id.klikotomatis.core.StopReason
import id.klikotomatis.core.TimeSource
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

    private fun <T : Activity> open(type: Class<T>): T {
        val intent = Intent(inst.targetContext, type)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        @Suppress("UNCHECKED_CAST")
        val activity = inst.startActivitySync(intent) as T
        inst.waitForIdleSync()
        Thread.sleep(800)
        return activity
    }

    private fun runTest(screen: PrecisionTestActivity, settings: ClickSettings, checkoutAfter: Int = 0): Pair<Measured, RunReport> {
        assertNull(onMain {
            screen.checkoutAfter = checkoutAfter
            screen.begin(settings)
        })
        val m = waitFor("hasil uji", 45_000) { screen.measured }
        return m to assertNotNull(screen.report)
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
        val screen = open(PrecisionTestActivity::class.java)
        val firsts = ArrayList<Double>()
        for (gap in listOf(30, 40, 50)) {
            val (m, r) = runTest(screen, base.copy(gapMs = gap))
            audit("jeda $gap ms selama 3 dtk: klik pertama %+.1f ms, diterima ${m.received}/${r.clicks}, rata-rata %.1f ms, goyangan %.1f ms, latensi %.1f ms, ${r.reason}"
                .format(m.firstErrorMs, m.averageGapMs, m.jitterMs, r.latencyMs))
            firsts += m.firstErrorMs!!
            assertEquals(StopReason.DURATION, r.reason)
            assertEquals(r.clicks, m.received, "semua klik yang dikirim harus diterima")
            assertTrue(m.averageGapMs!! < gap * 1.3, "jeda rata-rata ${m.averageGapMs} untuk $gap")
        }
        repeat(6) { firsts += runTest(screen, base.copy(stopAfterClicks = 3)).first.firstErrorMs!! }
        val sorted = firsts.map { abs(it) }.sorted()
        audit("klik pertama dari ${firsts.size} jadwal: ${firsts.joinToString { "%+.1f".format(it) }} ms")
        audit("klik pertama: median %.1f ms, terburuk %.1f ms".format(sorted[sorted.size / 2], sorted.last()))
        assertTrue(sorted[sorted.size / 2] < 15, "median meleset ${sorted[sorted.size / 2]} ms")
        screenshot("uji")
    }

    @Test
    fun d_berhentiDiJumlahKlik() {
        val screen = open(PrecisionTestActivity::class.java)
        val (m, r) = runTest(screen, base.copy(gapMs = 40, stopAfterMs = 10_000, stopAfterClicks = 25))
        audit("batas 25 klik: diterima ${m.received}, ${r.reason}")
        assertEquals(StopReason.CLICK_LIMIT, r.reason)
        assertEquals(25, m.received)
    }

    @Test
    fun e_berhentiSaatCheckout() {
        val screen = open(PrecisionTestActivity::class.java)
        val extra = (1..3).map {
            val (m, r) = runTest(screen, base.copy(gapMs = 40, stopAfterMs = 10_000), checkoutAfter = 15)
            assertEquals(StopReason.CHECKED_OUT, r.reason)
            assertEquals("Buat Pesanan", r.detail)
            m.afterCheckout
        }
        audit("checkout muncul di klik ke-15, klik yang masih masuk sesudahnya: $extra")
        assertTrue(extra.max() <= 8, "terlalu banyak klik setelah checkout: $extra")
        screenshot("checkout")
    }

    @Test
    fun f_aplikasiLainDanHalamanBaru() {
        val intent = Intent(Settings.ACTION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        inst.targetContext.startActivity(intent)
        val at = waitFor("menu Setelan") {
            service.rootInActiveWindow?.findAccessibilityNodeInfosByText("Network & internet")
                ?.firstOrNull { it.isVisibleToUser }
                ?.let { node -> Rect().also { node.getBoundsInScreen(it) } }
        }
        Thread.sleep(1500)
        val report = AtomicReference<RunReport>()
        val settings = base.copy(stopAfterMs = 10_000, pageKeywords = listOf("Airplane mode"))
        assertNull(onMain {
            service.controller.start(settings, PointF(at.exactCenterX(), at.exactCenterY()), immediate = true) { report.set(it) }
        })
        val r = waitFor("berhenti di halaman baru") { report.get() }
        audit("aplikasi lain (Setelan): halaman baru terdeteksi \"${r.detail}\" setelah ${r.clicks} klik, ${r.reason}")
        screenshot("aplikasi-lain")
        assertEquals(StopReason.CHECKED_OUT, r.reason)
    }

    @Test
    fun g_berhentiSaatPindahAplikasi() {
        val screen = open(PrecisionTestActivity::class.java)
        val report = AtomicReference<RunReport>()
        assertNull(onMain {
            service.controller.start(base.copy(stopAfterMs = 15_000), screen.padCenter(), immediate = true) { report.set(it) }
        })
        waitFor("klik berjalan") { if (service.controller.clicks > 5) true else null }
        shell("am start -a android.settings.SETTINGS")
        val r = waitFor("berhenti") { report.get() }
        audit("pindah aplikasi: ${r.reason} ke ${r.detail} setelah ${r.clicks} klik")
        assertEquals(StopReason.LEFT_APP, r.reason)
    }

    @Test
    fun h_tombolVolumeMenghentikan() {
        val screen = open(PrecisionTestActivity::class.java)
        val report = AtomicReference<RunReport>()
        assertNull(onMain {
            service.controller.start(base.copy(stopAfterMs = 15_000), screen.padCenter(), immediate = true) { report.set(it) }
        })
        waitFor("klik berjalan") { if (service.controller.clicks > 5) true else null }
        shell("input keyevent KEYCODE_VOLUME_DOWN")
        val r = waitFor("berhenti", 5_000) { report.get() }
        audit("tombol volume: ${r.reason} setelah ${r.clicks} klik")
        assertEquals(StopReason.USER_STOP, r.reason)
    }

    @Test
    fun i_tampilan() {
        val main = open(MainActivity::class.java)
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
}
