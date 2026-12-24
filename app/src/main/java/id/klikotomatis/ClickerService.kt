package id.klikotomatis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import id.klikotomatis.core.StopReason

class ClickerService : AccessibilityService() {
    lateinit var controller: RunController
        private set
    lateinit var panel: OverlayPanel
        private set

    /** Dipakai audit untuk meniru layar yang tiba-tiba tidak terbaca. */
    @Volatile
    internal var pretendUnreadable = false
    @Volatile internal var blindAfterMs: Long? = null // EKSPERIMEN

    override fun onServiceConnected() {
        controller = RunController(this)
        panel = OverlayPanel(this)
        // Tanpa cache, perubahan layar aplikasi lain tidak lagi memblokir thread utama layanan ini.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setCacheEnabled(false)
        instance = this
        // Android bisa mematikan lalu menghidupkan layanan ini tanpa kabar. Jadwalnya sudah hilang.
        Watchdog.check(this)?.let { panel.warnLostSchedule(it) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && ::controller.isInitialized) {
            controller.onWindowChanged(event.packageName?.toString())
        }
    }

    override fun onInterrupt() = Unit

    /** Tombol volume = rem darurat, hanya selama proses klik berlangsung. */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val volume = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!volume || controller.phase != RunController.Phase.RUNNING) return false
        controller.stop()
        return true
    }

    fun setVolumeKeyStops(enabled: Boolean) {
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        info.flags = if (enabled) info.flags or flag else info.flags and flag.inv()
        serviceInfo = info
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::panel.isInitialized) panel.onScreenChanged()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutDown()
        super.onDestroy()
    }

    private fun shutDown() {
        if (instance !== this) return
        instance = null
        // Run yang terputus mencatat sendiri hasilnya ke Riwayat.
        Watchdog.check(this, record = false)
        controller.stop(StopReason.SERVICE_STOPPED)
        panel.hide()
    }

    companion object {
        /** Hanya diisi selama layanan aktif dan terhubung ke sistem. Dibaca dari thread utama. */
        @Volatile
        var instance: ClickerService? = null
            private set
    }
}
