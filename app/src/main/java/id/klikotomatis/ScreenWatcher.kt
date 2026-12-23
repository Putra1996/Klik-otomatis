package id.klikotomatis

import android.graphics.PointF
import android.graphics.Rect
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

/**
 * Kondisi layar sebelum mulai, supaya kata kunci yang memang sudah ada tidak dianggap checkout.
 * [label] adalah teks tombol di titik klik, kalau terbaca.
 */
data class Baseline(val packageName: String?, val windowId: Int, val alreadyVisible: Set<String>, val label: String?)

/**
 * Memantau layar selama proses klik: kata kunci checkout, pindah aplikasi, dan layar mati.
 *
 * Di jendela baru ketukan hanya dilanjutkan kalau tombol beli terlihat di titik klik, misalnya di lembar
 * pilihan varian. "Tidak ada tanda checkout" saja tidak cukup: halaman checkout yang sedang dimuat juga
 * begitu, lalu "Buat Pesanan" muncul tepat saat ketukan berikutnya mendarat.
 */
class ScreenWatcher(
    private val service: ClickerService,
    private val settings: ClickSettings,
    private val point: PointF,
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
    private var baseline = Baseline(null, NO_WINDOW, emptySet(), null)

    @Volatile
    var detail: String? = null
        private set

    /** Ketukan sedang ditahan karena halamannya sudah berganti dan tombol belinya tidak ada. */
    @Volatile
    var pausedOnNewPage = false
        private set

    /** Dijalankan dua kali: yang pertama menghangatkan jalur aksesibilitas di aplikasi target. */
    fun captureBaseline(): Baseline {
        repeat(2) {
            val root = activeRoot()
            baseline = Baseline(
                root?.packageName?.toString(),
                root?.windowId ?: NO_WINDOW,
                if (root == null) emptySet() else settings.activeKeywords.filter { isVisible(root, it) }.toSet(),
                root?.let { labelAt(it) },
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
        var home = baseline.windowId
        var windowId = home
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
            if (root != null && home == NO_WINDOW) {
                home = root.windowId
                windowId = home
            }
            if (root != null && root.windowId != windowId) {
                // Jendela berganti sebelum kabarnya sampai lewat event.
                windowId = root.windowId
                guard.windowChanged(androidClock.now())
            }
            pausedOnNewPage = guard.strict && root != null && root.windowId != home && !hasBuyButton(root)
            guard.probeEnded(clean = root != null && !pausedOnNewPage && changes == windowChanges)
            val took = androidClock.now() - started
            synchronized(probeTimes) { probeTimes += took }
            // Dibangunkan lebih awal oleh ketukan berikutnya atau halaman baru.
            LockSupport.parkNanos(maxOf(POLL, took))
        }
    }

    /** Teks paling spesifik di titik klik. Cabang yang tidak memuat titik itu dilewati supaya cepat. */
    private fun labelAt(root: AccessibilityNodeInfo): String? {
        var best: String? = null
        var bestArea = Long.MAX_VALUE
        var visited = 0
        val bounds = Rect()
        fun visit(node: AccessibilityNodeInfo) {
            if (++visited > MAX_NODES || !node.isVisibleToUser) return
            node.getBoundsInScreen(bounds)
            if (!bounds.contains(point.x.toInt(), point.y.toInt())) return
            val area = bounds.width().toLong() * bounds.height()
            val text = (node.text ?: node.contentDescription)?.toString()
            if (!text.isNullOrBlank() && area <= bestArea) {
                best = text
                bestArea = area
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        visit(root)
        return best
    }

    private fun hasBuyButton(root: AccessibilityNodeInfo): Boolean =
        listOfNotNull(CheckoutRules.BUY_WORD, baseline.label).any { word ->
            root.findAccessibilityNodeInfosByText(word).orEmpty().any { node ->
                node.isVisibleToUser &&
                    (CheckoutRules.isBuyButton(node.text, baseline.label) ||
                        CheckoutRules.isBuyButton(node.contentDescription, baseline.label)) &&
                    coversPoint(node)
            }
        }

    /** Teks tombol sering lebih kecil daripada tombolnya, jadi wadah yang bisa diklik ikut dihitung. */
    private fun coversPoint(text: AccessibilityNodeInfo): Boolean {
        val bounds = Rect()
        var node: AccessibilityNodeInfo? = text
        repeat(MAX_PARENTS) {
            val n = node ?: return false
            n.getBoundsInScreen(bounds)
            if ((n === text || n.isClickable) && bounds.contains(point.x.toInt(), point.y.toInt())) return true
            if (n.isClickable) return false
            node = n.parent
        }
        return false
    }

    companion object {
        private const val POLL = 40 * NANOS_PER_MS
        private const val NO_WINDOW = -1
        private const val MAX_NODES = 300
        private const val MAX_PARENTS = 4

        fun isVisible(root: AccessibilityNodeInfo, keyword: String): Boolean =
            root.findAccessibilityNodeInfosByText(keyword).orEmpty().any {
                it.isVisibleToUser &&
                    (CheckoutRules.matches(it.text, keyword) || CheckoutRules.matches(it.contentDescription, keyword))
            }
    }
}
