package id.klikotomatis

import android.app.KeyguardManager
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import id.klikotomatis.core.CheckoutStage
import id.klikotomatis.core.ClickEngine
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.Hold
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.NANOS_PER_SEC
import id.klikotomatis.core.PreciseWaiter
import id.klikotomatis.core.Refusal
import id.klikotomatis.core.RunPlan
import id.klikotomatis.core.RunSignals
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.ScreenGuard
import id.klikotomatis.core.ServerTime
import id.klikotomatis.core.Spot
import id.klikotomatis.core.StopReason
import id.klikotomatis.core.SyncQuality
import id.klikotomatis.core.TapResult
import id.klikotomatis.core.TapTarget
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Mengurus satu run dari pasang jadwal sampai selesai:
 *
 * - sampai T-4,5 dtk: hitung mundur, sinkron ulang di T-75 dan T-28 dtk
 * - T-4,5 dtk: jam server dikunci, latensi sentuhan diukur dengan mengetuk panel sendiri
 * - lalu: catat kondisi layar, sembunyikan penanda, dan jalankan [ClickEngine]
 */
class RunController(private val service: ClickerService) {
    enum class Phase { IDLE, ARMED, RUNNING }

    private val main = Handler(Looper.getMainLooper())
    private val power = service.getSystemService(PowerManager::class.java)

    @Volatile
    var phase = Phase.IDLE
        private set

    /** Waktu server saat klik pertama harus terdaftar; null untuk mulai langsung. */
    @Volatile
    var clickAtServerNanos: Long? = null
        private set

    @Volatile
    var lastReport: RunReport? = null
        private set

    /** Catatan untuk ditampilkan di panel selama menunggu. */
    @Volatile
    var note: String? = null
        private set

    @Volatile
    private var signals = RunSignals()

    @Volatile
    private var watcher: ScreenWatcher? = null

    val clicks: Int get() = signals.clicks
    /** Alasan ketukan sedang ditahan, atau null. */
    val holdText: String? get() = watcher?.let { if (it.unreadable) Refusal.UNREADABLE.text() else it.hold?.text() }
    val heldMs: Long get() = (watcher?.heldAt(androidClock.now()) ?: 0) / NANOS_PER_MS

    /**
     * Pasang jadwal, atau mulai segera kalau [immediate]. Panggil dari thread utama.
     * @return pesan masalah, atau null kalau berhasil dipasang.
     */
    fun start(
        settings: ClickSettings,
        point: PointF,
        immediate: Boolean,
        isTest: Boolean = false,
        record: Boolean = true,
        onFinished: (RunReport) -> Unit = {},
    ): String? {
        if (phase != Phase.IDLE) return "Masih ada proses yang berjalan."
        settings.problem(immediate)?.let { return it }
        if (!power.isInteractive) return "Layar mati."
        if (service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return "Layar masih terkunci."
        if (!immediate) schedulingProblem(settings)?.let { return it }
        if (settings.stopOnCheckout && service.rootInActiveWindow == null) {
            return "Layar ini tidak terbaca, jadi checkout tidak akan terdeteksi. Coba lagi. Kalau tetap begini, " +
                "matikan \"Saat produk ter-checkout\" dan pakai batas detik atau jumlah klik."
        }

        if (isTest) service.panel.show(withMarker = false) else if (!service.panel.visible) service.panel.show()
        service.panel.keepClearOf(point)
        signals = RunSignals()
        note = null
        lastReport = null
        clickAtServerNanos = if (immediate) null else clickTime(settings, SyncManager.current)
        phase = Phase.ARMED
        service.setVolumeKeyStops(true)
        val title = when {
            isTest -> "Uji ${Schedule.format(settings.startAt)}"
            immediate -> "Mulai langsung"
            else -> Schedule.format(settings.startAt)
        }
        Watchdog.armed(service, title)
        Thread({ execute(settings, point, immediate, title, record, onFinished) }, "klik").start()
        return null
    }

    fun stop(reason: StopReason = StopReason.USER_STOP) = signals.requestStop(reason)

    fun onWindowChanged(packageName: String?) {
        watcher?.onWindowChanged(packageName)
    }

    private fun schedulingProblem(settings: ClickSettings): String? {
        val now = androidClock.now()
        val time = SyncManager.current
            ?: return if (SyncManager.running) "Jam server masih disinkronkan. Coba lagi sebentar." else "Jam server belum didapat. Periksa internet."
        if (time.quality(now) == SyncQuality.POOR) {
            SyncManager.sync()
            return "Jam server kurang teliti (±${time.errorAt(now) / NANOS_PER_MS} ms). Sedang disinkronkan ulang."
        }
        val left = Schedule.toEpochNanos(settings.startAt) - time.serverNanos(now)
        return when {
            left <= 0 -> "Waktu ${Schedule.format(settings.startAt)} sudah lewat."
            left < MIN_LEAD -> "Terlalu mepet. Pasang minimal 6 detik sebelum waktunya."
            else -> null
        }
    }

    /** Mode otomatis memajukan klik setengah ping supaya permintaan tiba di server tepat pada jamnya. */
    private fun clickTime(settings: ClickSettings, time: ServerTime?): Long {
        val oneWay = if (settings.autoLead) (time?.shopeeRttNanos ?: 0) / 2 else 0
        return Schedule.toEpochNanos(settings.startAt) - oneWay
    }

    private fun execute(
        settings: ClickSettings,
        point: PointF,
        immediate: Boolean,
        title: String,
        record: Boolean,
        onFinished: (RunReport) -> Unit,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        val wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "klikotomatis:run")
        wakeLock.acquire(24 * 60 * 60 * 1000L)
        var seenBy: ScreenWatcher? = null
        val report = try {
            perform(settings, point, immediate, title).also { seenBy = watcher }
        } finally {
            watcher?.stop()
            watcher = null
            if (wakeLock.isHeld) wakeLock.release()
        }
        val cancelledEarly = report.clicks == 0 && report.reason == StopReason.USER_STOP
        if (record && !cancelledEarly) RunHistory(service).add(report)
        lastReport = report
        main.post {
            phase = Phase.IDLE
            // Kalau layanannya yang dimatikan, catatan jadwal sudah diurus saat itu juga.
            if (ClickerService.instance === service) {
                Watchdog.disarmed(service)
                service.setVolumeKeyStops(false)
            }
            service.panel.showMarker()
            onFinished(report)
        }
        if (report.atCheckoutPage && !report.ordered) seenBy?.let { followUp(it, report, record) }
    }

    /** Hasilnya sudah tampil; ini hanya memastikan ketukan terakhir tidak terlanjur membuat pesanan. */
    private fun followUp(watcher: ScreenWatcher, report: RunReport, record: Boolean) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
        if (!watcher.waitForOrder(ORDER_WATCH_MS) { lastReport === report }) return
        val updated = report.copy(ordered = true)
        if (record) RunHistory(service).replace(report, updated)
        main.post { if (lastReport === report) lastReport = updated }
    }

    private fun perform(settings: ClickSettings, point: PointF, immediate: Boolean, title: String): RunReport {
        val signals = signals
        fun aborted(reason: StopReason) = RunReport(title, 0, 0, reason, null, null, null, 0.0, null)

        if (!immediate) {
            countDown(settings, signals)
            signals.stop?.let { return aborted(it) }
        }
        Watchdog.scheduleCheck(service) // jangan berbunyi tepat di waktu mulai
        // Mulai titik ini jam tidak lagi diubah, supaya jadwal tidak melompat di detik terakhir.
        val time = SyncManager.current
        val latency = measureLatency(settings.touchMs, signals)
        signals.stop?.let { return aborted(it) }
        if (latency == null) return aborted(StopReason.GESTURE_FAILED)

        val guard = ScreenGuard(
            strict = settings.stopOnCheckout,
            patient = settings.checkoutStage == CheckoutStage.ORDER_PLACED,
        )
        val original = Spot(point.x, point.y)
        val target = TapTarget(original)
        val watcher = ScreenWatcher(service, settings, original, target, service.panel.screenWidth(), signals, guard)
        val baseline = watcher.captureBaseline()
        note = when {
            baseline.picker.startedOnReminder && settings.stopOnCheckout ->
                "Tombolnya masih \"${baseline.label}\". Klik dimulai begitu berubah jadi tombol beli."
            baseline.alreadyVisible.isNotEmpty() ->
                "\"${baseline.alreadyVisible.first()}\" sudah ada di layar, jadi diabaikan."
            else -> null
        }
        onMain { service.panel.hideMarker() }

        val clickAt = if (immediate) null else clickTime(settings, time)
        clickAtServerNanos = clickAt
        val fireAt = if (clickAt == null || time == null) {
            androidClock.now() + 250 * NANOS_PER_MS
        } else {
            time.toMono(clickAt) - latency
        }
        this.watcher = watcher
        phase = Phase.RUNNING
        val waiter = PreciseWaiter(androidClock)
        // Pemantau baru bekerja setelah ketukan pertama, supaya T0 tidak berebut thread layar target.
        watcher.start()
        val tapper = GestureTapper(service, target, settings.touchMs)

        ScreenGuard.Companion.cara = GestureTapper.ke++ % 2
        GestureTapper.jejak.clear()
        val result = ClickEngine(androidClock, waiter, tapper, signals, guard)
            .run(
                RunPlan(
                    fireAtNanos = fireAt,
                    gapNanos = settings.gapMs * NANOS_PER_MS,
                    stopAfterNanos = settings.stopAfterMs?.let { it * NANOS_PER_MS },
                    stopAfterClicks = settings.stopAfterClicks,
                    openerAtNanos = settings.openerMs?.takeIf { !immediate }?.let { fireAt - it * NANOS_PER_MS },
                ),
            )
        android.util.Log.i("JEJAK", "kirim cara=${ScreenGuard.Companion.cara} t0=${fireAt + latency} lat=${latency / 1_000_000} " +
            GestureTapper.jejak.joinToString(" ") { "${(it.first - fireAt) / 1_000_000}+${(it.second - it.first) / 1_000_000}${it.third.name[0]}${it.third.name[1]}" })
        val atCheckoutPage = result.reason == StopReason.CHECKED_OUT && settings.checkoutStage == CheckoutStage.PAGE_OPENED &&
            watcher.detail in settings.pageKeywords
        if (atCheckoutPage) watcher.waitForTotal(if (settings.priceLimit != null) 2_500 else 600)
        return RunReport(
            title = title,
            clicks = result.clicks,
            cancelled = result.cancelled,
            reason = result.reason,
            detail = watcher.detail,
            hold = watcher.hold,
            openerSent = result.openerSent,
            firstHeldBy = result.firstHeldBy,
            total = watcher.total,
            maxPrice = settings.priceLimit,
            longestHoldMs = result.longestHoldNanos / NANOS_PER_MS,
            longestHoldText = when (result.longestHoldBy) {
                null -> null
                Refusal.NO_TARGET -> (watcher.holds.longestWhy ?: Hold.NO_BUY_BUTTON).text()
                else -> result.longestHoldBy.text()
            },
            guessed = watcher.guessed != null,
            unreadableMs = watcher.unreadableMs,
            atCheckoutPage = atCheckoutPage,
            ordered = result.reason == StopReason.CHECKED_OUT && watcher.detail in settings.orderKeywords,
            firstClickErrorMs = if (immediate) null else result.firstDispatchNanos?.let { (it - fireAt) / 1e6 },
            averageGapMs = result.averageGapNanos?.let { it / 1e6 },
            latencyMs = latency / 1e6,
            clockErrorMs = if (immediate) null else time?.let { it.errorAt(androidClock.now()) / 1e6 },
            probeMs = watcher.typicalProbeMs(),
            time = time,
        )
    }

    private fun countDown(settings: ClickSettings, signals: RunSignals) {
        val rotation = service.panel.rotation()
        val pendingSyncs = ArrayDeque(listOf(75 * NANOS_PER_SEC, 28 * NANOS_PER_SEC))
        while (signals.stop == null) {
            val time = SyncManager.current ?: return
            val clickAt = clickTime(settings, time)
            clickAtServerNanos = clickAt
            val left = clickAt - time.serverNanos(androidClock.now())
            if (left <= LOCK_BEFORE) return
            if (!power.isInteractive) signals.requestStop(StopReason.SCREEN_OFF)
            if (service.panel.rotation() != rotation) signals.requestStop(StopReason.SCREEN_ROTATED)
            var due = false
            while (pendingSyncs.isNotEmpty() && left <= pendingSyncs.first()) {
                pendingSyncs.removeFirst()
                due = true
            }
            // Jangan mulai sinkron yang tidak akan selesai sebelum jam dikunci.
            if (due && left > 20 * NANOS_PER_SEC) SyncManager.sync()
            if (left > 90 * NANOS_PER_SEC) SyncManager.syncIfOlderThan(240)
            Thread.sleep(minOf(100, (left - LOCK_BEFORE) / NANOS_PER_MS + 1))
        }
    }

    /**
     * Ketuk panel sendiri beberapa kali dan ukur berapa lama sampai jari "diangkat" diterima aplikasi.
     * Sekaligus memastikan jalur sentuhan hidup sebelum waktu mulai, bukan saat waktu mulai.
     *
     * Ketukan yang tidak sampai ke panel berarti mendarat di aplikasi lain, jadi pengukuran langsung
     * dihentikan. Klik tetap jalan dengan perkiraan umum.
     */
    private fun measureLatency(touchMs: Long, signals: RunSignals): Long? {
        val panel = service.panel
        while (androidClock.now() < panel.readyForTouchAt) Thread.sleep(20)
        var spot: PointF? = null
        onMain { spot = panel.beginLatencyTest() }
        try {
            val target = spot ?: return null
            val tapper = GestureTapper(service, TapTarget(Spot(target.x, target.y)), touchMs)
            val samples = ArrayList<Long>()
            repeat(LATENCY_TAPS) {
                if (signals.stop != null) return null
                panel.latencyTouchUp = 0
                val sent = androidClock.now()
                val result = tapper.tap()
                val giveUp = androidClock.now() + 500 * NANOS_PER_MS
                while (panel.latencyTouchUp == 0L && androidClock.now() < giveUp) Thread.sleep(1)
                if (panel.latencyTouchUp == 0L) {
                    if (samples.size < 2 && result != TapResult.COMPLETED) return null
                    return (samples.drop(1).minOrNull() ?: (touchMs * NANOS_PER_MS)).coerceAtMost(MAX_LATENCY)
                }
                samples += panel.latencyTouchUp - sent
                Thread.sleep(25)
            }
            // Ketukan pertama selalu lambat (kode belum hangat), jadi tidak ikut dihitung.
            val warm = samples.drop(1).sorted()
            return warm[warm.size / 2].coerceAtMost(MAX_LATENCY)
        } finally {
            onMain { panel.endLatencyTest() }
        }
    }

    private fun onMain(action: () -> Unit) {
        val done = CountDownLatch(1)
        main.post {
            try {
                action()
            } finally {
                done.countDown()
            }
        }
        done.await(1, TimeUnit.SECONDS)
    }

    companion object {
        private const val LOCK_BEFORE = 4_500 * NANOS_PER_MS
        private const val MIN_LEAD = 6 * NANOS_PER_SEC
        private const val ORDER_WATCH_MS = 5_000L
        private const val LATENCY_TAPS = 8
        private const val MAX_LATENCY = 150 * NANOS_PER_MS
    }
}
