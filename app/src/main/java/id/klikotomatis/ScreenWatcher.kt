package id.klikotomatis

import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.RunSignals
import id.klikotomatis.core.StopReason
import java.util.concurrent.locks.LockSupport

/** Kondisi layar sesaat sebelum mulai, supaya kata kunci yang memang sudah ada tidak dianggap checkout. */
data class Baseline(val packageName: String?, val alreadyVisible: Set<String>)

/**
 * Memantau layar selama proses klik: kata kunci checkout, pindah aplikasi, dan layar mati.
 *
 * Begitu ada halaman atau dialog baru, ketukan ditahan dulu sampai layar selesai diperiksa. Tanpa ini,
 * ketukan yang mengarah ke "Beli Sekarang" bisa mengenai "Buat Pesanan" yang muncul di titik yang sama.
 */
class ScreenWatcher(
    private val service: ClickerService,
    private val keywords: List<String>,
    private val signals: RunSignals,
) {
    private val power = service.getSystemService(PowerManager::class.java)

    @Volatile
    private var active = false

    @Volatile
    private var windowChanges = 0
    private var thread: Thread? = null

    @Volatile
    private var baseline = Baseline(null, emptySet())

    @Volatile
    var detail: String? = null
        private set

    fun captureBaseline(): Baseline {
        val root = service.rootInActiveWindow
        baseline = Baseline(
            root?.packageName?.toString(),
            if (root == null) emptySet() else keywords.filter { isVisible(root, it) }.toSet(),
        )
        return baseline
    }

    fun start() {
        active = true
        thread = Thread(::watch, "pemantau-layar").apply { start() }
    }

    fun stop() {
        active = false
        thread?.let { LockSupport.unpark(it) }
    }

    /** Dipanggil thread utama saat ada halaman atau dialog baru. */
    fun onWindowChanged(packageName: String?) {
        if (!active) return
        if (packageName == service.packageName && baseline.packageName != service.packageName) return
        windowChanges++
        signals.holdUntilNanos = androidClock.now() + MAX_HOLD
        thread?.let { LockSupport.unpark(it) }
    }

    private fun watch() {
        val watched = keywords - baseline.alreadyVisible
        var elsewhere = 0
        while (active && signals.stop == null) {
            val changesBefore = windowChanges
            if (!power.isInteractive) {
                signals.requestStop(StopReason.SCREEN_OFF)
                return
            }
            val root = service.rootInActiveWindow
            if (root != null) {
                val current = root.packageName?.toString()
                val left = baseline.packageName != null && current != null &&
                    current != baseline.packageName && current != service.packageName
                if (left) {
                    // Dua kali berturut-turut, karena saat transisi sistem bisa sekejap melaporkan jendela lain.
                    signals.holdUntilNanos = androidClock.now() + MAX_HOLD
                    if (++elsewhere >= 2) {
                        detail = current
                        signals.requestStop(StopReason.LEFT_APP)
                        return
                    }
                } else {
                    elsewhere = 0
                    val hit = watched.firstOrNull { isVisible(root, it) }
                    if (hit != null) {
                        detail = hit
                        signals.requestStop(StopReason.CHECKED_OUT)
                        return
                    }
                    if (windowChanges == changesBefore) signals.holdUntilNanos = Long.MIN_VALUE
                }
            }
            LockSupport.parkNanos(POLL)
        }
    }

    companion object {
        private const val POLL = 40 * NANOS_PER_MS
        private const val MAX_HOLD = 300 * NANOS_PER_MS

        fun isVisible(root: AccessibilityNodeInfo, keyword: String): Boolean =
            root.findAccessibilityNodeInfosByText(keyword).orEmpty().any {
                it.isVisibleToUser &&
                    (CheckoutRules.matches(it.text, keyword) || CheckoutRules.matches(it.contentDescription, keyword))
            }
    }
}
