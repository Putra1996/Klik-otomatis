package id.klikotomatis

import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.RunSignals
import id.klikotomatis.core.ScreenGuard
import id.klikotomatis.core.StopReason
import java.util.concurrent.locks.LockSupport

/** Kondisi layar sebelum mulai, supaya kata kunci yang memang sudah ada tidak dianggap checkout. */
data class Baseline(val packageName: String?, val windowId: Int, val alreadyVisible: Set<String>)

/** Memantau layar selama proses klik: kata kunci checkout, pindah aplikasi, dan layar mati. */
class ScreenWatcher(
    private val service: ClickerService,
    private val settings: ClickSettings,
    private val signals: RunSignals,
    private val guard: ScreenGuard,
) {
    private val power = service.getSystemService(PowerManager::class.java)
    private val probeTimes = ArrayList<Long>()

    @Volatile
    private var active = false

    @Volatile
    private var windowChanges = 0

    @Volatile
    private var tapped = false
    private var thread: Thread? = null

    @Volatile
    private var baseline = Baseline(null, -1, emptySet())

    @Volatile
    var detail: String? = null
        private set

    /** Dijalankan dua kali: yang pertama menghangatkan jalur aksesibilitas di aplikasi target. */
    fun captureBaseline(): Baseline {
        repeat(2) {
            val root = activeRoot()
            baseline = Baseline(
                root?.packageName?.toString(),
                root?.windowId ?: -1,
                if (root == null) emptySet() else settings.activeKeywords.filter { isVisible(root, it) }.toSet(),
            )
        }
        return baseline
    }

    fun start() {
        active = true
        val t = Thread(::watch, "pemantau-layar")
        thread = t
        guard.onTapDone = {
            tapped = true
            LockSupport.unpark(t)
        }
        t.start()
    }

    fun stop() {
        active = false
        thread?.let {
            LockSupport.unpark(it)
            it.join(100)
        }
    }

    fun typicalProbeMs(): Double? = synchronized(probeTimes) {
        if (probeTimes.isEmpty()) null else probeTimes.sorted()[probeTimes.size / 2] / 1e6
    }

    /** Dipanggil thread utama saat ada halaman atau dialog baru. */
    fun onWindowChanged(packageName: String?) {
        if (!active || !tapped) return
        if (packageName == service.packageName && baseline.packageName != service.packageName) return
        guard.windowChanged(androidClock.now())
        windowChanges++
        thread?.let { LockSupport.unpark(it) }
    }

    /** Di Android 13+ akar layar bisa diambil tanpa ikut menyalin puluhan elemen di bawahnya. */
    private fun activeRoot(): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            service.getRootInActiveWindow(0)
        } else {
            service.rootInActiveWindow
        }

    private fun watch() {
        while (active && !tapped) LockSupport.parkNanos(20 * NANOS_PER_MS)
        val watched = CheckoutRules.watchList(settings, baseline.alreadyVisible)
        var windowId = baseline.windowId
        var elsewhere = 0

        while (active && signals.stop == null) {
            if (!power.isInteractive) {
                signals.requestStop(StopReason.SCREEN_OFF)
                return
            }
            val started = androidClock.now()
            val changes = windowChanges
            guard.probeStarted(started)
            // Selalu diambil ulang: referensi lama tetap menjawab "bersih" walau halamannya sudah tertutup.
            val root = activeRoot()
            val current = root?.packageName?.toString()
            val left = current != null && baseline.packageName != null &&
                current != baseline.packageName && current != service.packageName
            if (left) {
                guard.probeEnded(clean = false)
                guard.hold(androidClock.now() + 300 * NANOS_PER_MS)
                // Dua kali berturut-turut, karena saat transisi sistem bisa sekejap melaporkan jendela lain.
                if (++elsewhere >= 2) {
                    detail = current
                    signals.requestStop(StopReason.LEFT_APP)
                    return
                }
                LockSupport.parkNanos(30 * NANOS_PER_MS)
                continue
            }
            elsewhere = 0
            val hit = root?.let { r -> watched.firstOrNull { isVisible(r, it) } }
            if (hit != null) {
                detail = hit
                signals.requestStop(StopReason.CHECKED_OUT)
                return
            }
            if (root != null && root.windowId != windowId) {
                // Jendela berganti sebelum kabarnya sampai lewat event.
                windowId = root.windowId
                guard.windowChanged(androidClock.now())
            }
            guard.probeEnded(clean = root != null && changes == windowChanges)
            val took = androidClock.now() - started
            synchronized(probeTimes) { probeTimes += took }
            // Dibangunkan lebih awal oleh ketukan berikutnya atau halaman baru.
            LockSupport.parkNanos(maxOf(POLL, took))
        }
    }

    companion object {
        private const val POLL = 40 * NANOS_PER_MS

        fun isVisible(root: AccessibilityNodeInfo, keyword: String): Boolean =
            root.findAccessibilityNodeInfosByText(keyword).orEmpty().any {
                it.isVisibleToUser &&
                    (CheckoutRules.matches(it.text, keyword) || CheckoutRules.matches(it.contentDescription, keyword))
            }
    }
}
