package id.klikotomatis

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import id.klikotomatis.RunController.Phase
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.CheckoutStage
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.PriceRules
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.Spot
import id.klikotomatis.core.SyncQuality

/**
 * Panel kontrol dan penanda titik klik yang melayang di atas aplikasi lain. Hanya dari thread utama,
 * kecuali anggota yang ditandai volatile.
 *
 * Memakai `TYPE_ACCESSIBILITY_OVERLAY`: tidak butuh izin "tampil di atas aplikasi lain", dan sentuhan
 * di bawahnya tidak diblokir aturan untrusted touch Android 12+.
 */
@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
class OverlayPanel(private val service: ClickerService) {
    private val ui = Ui(ContextThemeWrapper(service, R.style.AppTheme))
    private val windows = service.getSystemService(WindowManager::class.java)
    private val display = service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val handler = Handler(Looper.getMainLooper())
    private val store = SettingsStore(service)
    private val controller get() = service.controller

    var visible = false
        private set
    private var markerShown = false
    private var markerWanted = true
    private var message: String? = null
    internal val statusText: String get() = status.text.toString()
    private var alarmShown = false

    /** Peringatan harga yang sudah dijawab dengan mengetuk Mulai sekali lagi. */
    private var confirmed: String? = null

    /** Batas harga dan varian dari jadwal yang sedang terpasang. */
    private var armedProduct = ""

    @Volatile
    private var shownAt = 0L

    /** Jumlah ketukan pengukur yang sampai ke panel; dipakai audit. */
    internal var latencyTaps = 0
        private set

    /** Waktu monotonic saat ketukan uji terakhir diterima panel. */
    @Volatile
    var latencyTouchUp = 0L

    @Volatile
    private var latencyTest = false

    private val clock = ui.digits("--:--:--.---", 22f, ui.color(R.color.panel_ink))
    private val status = ui.text("", 13f, ui.color(R.color.panel_muted)).apply { maxLines = 8 }
    private val header = ui.row()
    internal val startButton = panelButton("Mulai", R.color.panel_accent) { start(immediate = false) }
    private val nowButton = panelButton("Langsung", R.color.panel_button) { start(immediate = true) }
    internal val checkButton = panelButton("Cek teks", R.color.panel_button) { checkText() }
    private val stopButton = panelButton("Batal", R.color.panel_stop) {}
    private val root = buildPanel()
    private val marker = MarkerView(ui)

    private val panelParams = params().apply {
        width = ui.dp(264)
        x = ui.dp(12)
        y = ui.dp(72)
    }
    private val markerParams = params().apply {
        width = ui.dp(MARKER_DP)
        height = ui.dp(MARKER_DP)
    }

    private fun params() = WindowManager.LayoutParams(
        WRAP,
        WRAP,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun panelButton(label: String, fill: Int, onClick: () -> Unit): TextView =
        ui.text(label, 14f, ui.color(R.color.panel_ink), bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = ui.dp(44)
            background = ui.rounded(ui.color(fill), 10)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun buildPanel(): LinearLayout {
        header.addView(clock, weight())
        header.addView(
            ui.text("✕", 18f, ui.color(R.color.panel_muted)).apply {
                gravity = Gravity.CENTER
                contentDescription = "Tutup panel"
                minWidth = ui.dp(40)
                minHeight = ui.dp(40)
                setOnClickListener {
                    controller.stop()
                    hide()
                }
            },
        )
        clock.setOnTouchListener(::onHeaderTouch)

        // Bereaksi saat jari menyentuh, bukan saat diangkat: ketukan otomatis berikutnya bisa
        // membatalkan sentuhan jari sebelum sempat menjadi "klik".
        stopButton.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) controller.stop()
            true
        }

        val gap = ui.dp(6)
        fun cell() = weight().apply { marginEnd = gap }
        val buttons = ui.row().apply {
            addView(startButton, cell())
            addView(nowButton, cell())
            addView(checkButton, weight())
            addView(stopButton, weight())
        }
        return ui.column().apply {
            setPadding(ui.dp(14), ui.dp(8), ui.dp(10), ui.dp(12))
            background = ui.rounded(ui.color(R.color.panel), 16)
            addView(header, full())
            addView(status, full().apply { bottomMargin = ui.dp(10) })
            addView(buttons, full())
        }
    }

    /** @param withMarker false untuk layar uji, yang titik kliknya sudah pasti. */
    fun show(withMarker: Boolean = true) {
        markerWanted = withMarker
        if (visible) {
            if (withMarker) showMarker() else hideMarker()
            return
        }
        visible = true
        message = null
        windows.addView(root, panelParams)
        shownAt = androidClock.now()
        showMarker()
        SyncManager.syncIfOlderThan(60)
        tick.run()
    }

    fun hide() {
        if (!visible) return
        visible = false
        handler.removeCallbacks(tick)
        hideMarker()
        windows.removeViewImmediate(root)
    }

    fun showMarker() {
        if (!visible || markerShown || !markerWanted) return
        val size = screen()
        val p = store.point ?: PointF(size.x * 0.72f, size.y * 0.78f)
        placeMarker(p.x.coerceIn(0f, size.x - 1f), p.y.coerceIn(0f, size.y - 1f))
        markerParams.flags = markerParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        windows.addView(marker, markerParams)
        markerShown = true
    }

    /** Dilepas total sebelum klik pertama supaya tidak ada apa pun di atas tombol target. */
    fun hideMarker() {
        if (!markerShown) return
        markerShown = false
        windows.removeViewImmediate(marker)
    }

    private fun placeMarker(x: Float, y: Float) {
        markerParams.x = (x - markerParams.width / 2f).toInt()
        markerParams.y = (y - markerParams.height / 2f).toInt()
    }

    /** Titik klik dalam koordinat layar. */
    fun targetPoint(): PointF {
        val at = IntArray(2)
        marker.getLocationOnScreen(at)
        return PointF(at[0] + marker.width / 2f, at[1] + marker.height / 2f)
    }

    fun rotation(): Int = display.rotation
    fun screenWidth(): Int = screen().x

    fun warnLostSchedule(title: String) {
        show()
        message = "Android menghentikan layanan. Jadwal $title batal atau terputus. Buka lagi halaman produk, lalu ketuk Mulai."
        render()
    }

    private fun screen(): Point = Point().also {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = windows.maximumWindowMetrics.bounds
            it.set(b.width(), b.height())
        } else {
            @Suppress("DEPRECATION")
            display.getRealSize(it)
        }
    }

    fun onScreenChanged() {
        if (!visible) return
        val size = screen()
        panelParams.x = panelParams.x.coerceIn(0, (size.x - root.width).coerceAtLeast(0))
        panelParams.y = panelParams.y.coerceIn(0, (size.y - root.height).coerceAtLeast(0))
        windows.updateViewLayout(root, panelParams)
        if (markerShown) {
            hideMarker()
            showMarker()
        }
    }

    /** Pindahkan panel kalau menutupi titik klik. */
    fun keepClearOf(point: PointF) {
        val at = IntArray(2)
        root.getLocationOnScreen(at)
        val margin = ui.dp(16)
        val height = maxOf(root.height, ui.dp(180))
        val area = Rect(at[0], at[1], at[0] + panelParams.width, at[1] + height)
        area.inset(-margin, -margin)
        if (!area.contains(point.x.toInt(), point.y.toInt())) return
        val size = screen()
        panelParams.y = if (point.y > size.y / 2) ui.dp(72) else size.y - height - ui.dp(96)
        windows.updateViewLayout(root, panelParams)
    }

    private var grabX = 0f
    private var grabY = 0f

    private fun onHeaderTouch(view: View, e: MotionEvent): Boolean {
        if (latencyTest) {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                latencyTaps++
                latencyTouchUp = androidClock.now()
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                grabX = e.rawX - panelParams.x
                grabY = e.rawY - panelParams.y
            }
            MotionEvent.ACTION_MOVE -> {
                val size = screen()
                panelParams.x = (e.rawX - grabX).toInt().coerceIn(0, (size.x - root.width).coerceAtLeast(0))
                panelParams.y = (e.rawY - grabY).toInt().coerceIn(0, (size.y - root.height).coerceAtLeast(0))
                windows.updateViewLayout(root, panelParams)
            }
            MotionEvent.ACTION_UP -> view.performClick()
        }
        return true
    }

    /** Panel yang baru dipasang belum menerima sentuhan; ketukan akan tembus ke aplikasi di bawahnya. */
    val readyForTouchAt: Long get() = shownAt + TOUCH_READY

    /** @return titik di panel yang aman diketuk, atau null kalau panel tidak tampil. */
    fun beginLatencyTest(): PointF? {
        if (!visible || clock.width == 0) return null
        latencyTaps = 0
        latencyTest = true
        val at = IntArray(2)
        clock.getLocationOnScreen(at)
        return PointF(at[0] + clock.width / 2f, at[1] + clock.height / 2f)
    }

    fun endLatencyTest() {
        latencyTest = false
    }

    private fun start(immediate: Boolean) {
        val point = targetPoint()
        store.point = point
        val settings = store.load()
        // "Langsung" berarti harga yang tampil sekarang memang yang mau dibeli.
        message = (if (immediate) null else priceWarning(settings, point)) ?: controller.start(settings, point, immediate)
        if (message == null) {
            armedProduct = productText(settings)
            // Penanda tetap terlihat selama menunggu, tapi tidak bisa tergeser tanpa sengaja.
            markerParams.flags = markerParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (markerShown) windows.updateViewLayout(marker, markerParams)
        }
        render()
    }

    /**
     * Batas yang tidak di bawah harga sekarang meloloskan harga normal. Ditolak kalau "Buat Pesanan" ditekan
     * otomatis; selain itu cukup dipastikan sekali, karena Anda sendiri yang memesan dan bacaannya bisa keliru.
     */
    private fun priceWarning(s: ClickSettings, point: PointF): String? {
        val limit = s.priceLimit ?: return null
        service.rootInActiveWindow?.let { readPrices(it, Spot(point.x, point.y), total = null) }
        val why = store.seen.refusal(limit) ?: return null
        if (s.checkoutStage == CheckoutStage.ORDER_PLACED) return why
        if (confirmed == why) return null
        confirmed = why
        return "$why\nKetuk Mulai sekali lagi kalau tetap mau."
    }

    /** Simpan harga yang terlihat untuk layar utama. @return kalimat untuk Cek teks, atau null kalau tidak berlaku. */
    private fun readPrices(window: AccessibilityNodeInfo, point: Spot, total: Long?): String? {
        val now = System.currentTimeMillis()
        if (total != null) {
            store.seen = store.seen.withTotal(total, now)
            return null
        }
        ScreenReader.reminderCard(window, point)?.let { texts ->
            val card = PriceRules.card(texts)
            store.seen = store.seen.withCard(card, now)
            return "Harga sesi: " + (card.session?.let { PriceRules.format(it) } ?: "disamarkan")
        }
        val atButton = CheckoutRules.isReminder(ScreenReader.labelAt(window, point)) ||
            ScreenReader.buttons(window, store.load().buyKeywords, HashMap()).any { point in it }
        if (!atButton) return null
        val price = PriceRules.productPrice(ScreenReader.allTexts(window)) ?: return "Harga produk: tidak terbaca"
        store.seen = store.seen.withProduct(price, now)
        return "Harga produk: ${PriceRules.format(price)}"
    }

    /** Buktikan kata kunci checkout benar-benar terbaca di layar yang sedang terbuka. */
    private fun checkText() {
        val s = store.load()
        val window = service.rootInActiveWindow
        message = if (window == null) {
            "Layar ini tidak bisa dibaca. Pakai batas durasi atau jumlah klik."
        } else {
            val found = (s.pageKeywords + s.orderKeywords).distinct().filter { ScreenReader.isVisible(window, it) }
            val point = targetPoint().let { Spot(it.x, it.y) }
            val buy = ScreenReader.buttons(window, s.buyKeywords, HashMap())
            val total = PriceRules.findTotal(ScreenReader.allTexts(window))
            if (s.pageKeywords.any { it in found } && window.packageName == MainActivity.SHOPEE_PACKAGE) store.checkoutChecked = true
            val price = readPrices(window, point, total)
            listOfNotNull(
                "Checkout: " + if (found.isEmpty()) "tidak terlihat" else found.joinToString { "\"$it\"" },
                "Total: " + (total?.let { PriceRules.format(it) + limitText(it, s.priceLimit) } ?: "tidak terbaca"),
                "Tombol beli: " + when {
                    buy.any { point in it } -> "ada di penanda"
                    CheckoutRules.isReminder(ScreenReader.labelAt(window, point)) -> "masih \"Ingatkan Saya\" di penanda"
                    buy.isEmpty() -> "tidak terlihat"
                    else -> "terlihat, tapi bukan di penanda"
                },
                price,
            ).joinToString("\n")
        }
        store.lastCheck = "Cek teks ${Schedule.formatClock(SyncManager.serverNow() ?: (System.currentTimeMillis() * NANOS_PER_MS))} " +
            "di ${window?.packageName}:\n$message"
        render()
    }

    /** Sebelum sesi mulai yang tampil adalah harga normal, jadi batas yang benar justru harus menolaknya. */
    private fun limitText(total: Long, limit: Long?): String = when {
        limit == null -> ""
        total > limit -> ", ditolak batas ${PriceRules.format(limit)}"
        else -> ", LOLOS batas ${PriceRules.format(limit)}. Kalau ini harga normal, turunkan batasnya."
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!visible) return
            render()
            // Saat klik berjalan thread utama dibiarkan longgar.
            handler.postDelayed(this, if (controller.phase == Phase.RUNNING) 200 else 47)
        }
    }

    private fun render() {
        val time = SyncManager.current
        val now = androidClock.now()
        clock.text = if (time == null) "--:--:--.---" else Schedule.formatClock(time.serverNanos(now))

        val phase = controller.phase
        val idle = phase == Phase.IDLE
        startButton.show(idle)
        nowButton.show(idle)
        checkButton.show(idle)
        stopButton.show(!idle)
        stopButton.text = if (phase == Phase.RUNNING) "STOP (atau tombol volume)" else "Batal"

        val problem = message
        val report = controller.lastReport
        val alarm = idle && problem == null && report?.alarm == true
        if (alarm != alarmShown) {
            alarmShown = alarm
            root.background = ui.rounded(ui.color(if (alarm) R.color.panel_stop else R.color.panel), 16)
        }
        val held = if (phase == Phase.RUNNING) controller.holdText else null
        val stuck = held != null && controller.heldMs >= STUCK_MS
        val warn = stuck || idle && (problem != null || report?.failed == true)
        status.setTextColor(ui.color(if (alarm) R.color.panel_ink else if (warn) R.color.panel_warn else R.color.panel_muted))
        status.text = when {
            held != null -> "Ditahan ${(controller.heldMs / 1000.0).oneDecimal()} detik: $held. ${controller.clicks} klik." +
                if (stuck) "\nKalau tombolnya terlihat, ketuk sendiri." else ""
            !idle && controller.clicks > 0 -> "Mengetuk: ${controller.clicks} klik"
            !idle -> {
                val at = controller.clickAtServerNanos
                val head = if (at == null || time == null) {
                    "Bersiap…"
                } else {
                    "Mulai ${Schedule.formatClock(at)}\n${Schedule.formatRemaining(at - time.serverNanos(now))} lagi$armedProduct"
                }
                controller.note?.let { "$head\n$it" } ?: head
            }
            problem != null -> problem
            report != null -> report.shortText()
            else -> idleText()
        }
        if (idle) SyncManager.syncIfOlderThan(240)
    }

    private fun idleText(): String {
        val s = store.load()
        return "Jadwal ${Schedule.format(s.startAt)}${productText(s)}\nSeret penanda ke tombol, lalu Mulai. ${syncText()}"
    }

    /** Harga dan varian berbeda tiap produk, jadi ditampilkan supaya sisa produk sebelumnya ketahuan. */
    private fun productText(s: ClickSettings): String {
        val limit = when {
            !s.stopOnCheckout -> "Tanpa deteksi checkout"
            !s.priceGuard -> "Penjaga harga mati"
            s.maxPrice == null -> "Batas harga belum diisi"
            else -> "Batas ${PriceRules.format(s.maxPrice)}"
        }
        val variants = when (s.hasVariants) {
            null -> "varian belum dipilih"
            true -> "punya varian"
            false -> "tanpa varian"
        }
        return "\n$limit, $variants"
    }

    private fun View.show(yes: Boolean) {
        visibility = if (yes) View.VISIBLE else View.GONE
    }

    private inner class MarkerView(private val ui: Ui) : View(ui.context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val thin = ui.dp(2).toFloat()
        private var dx = 0f
        private var dy = 0f

        init {
            contentDescription = "Titik klik. Seret ke tombol yang ingin diketuk."
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            val edge = thin * 2
            val end = width - edge
            val inner = c * 0.62f
            paint.style = Paint.Style.FILL
            paint.color = 0x33E0261B
            canvas.drawCircle(c, c, c - edge, paint)
            // Garis putih di bawah garis merah supaya terlihat di latar terang maupun oranye.
            for ((stroke, color) in listOf(thin * 2.4f to 0xFFFFFFFF.toInt(), thin * 1.2f to ui.color(R.color.marker))) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = stroke
                paint.color = color
                canvas.drawCircle(c, c, c - edge, paint)
                canvas.drawLine(c, edge, c, inner, paint)
                canvas.drawLine(c, end, c, width - inner, paint)
                canvas.drawLine(edge, c, inner, c, paint)
                canvas.drawLine(end, c, width - inner, c, paint)
            }
            paint.style = Paint.Style.FILL
            canvas.drawCircle(c, c, thin * 1.4f, paint)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX - markerParams.x
                    dy = e.rawY - markerParams.y
                }
                MotionEvent.ACTION_MOVE -> {
                    markerParams.x = (e.rawX - dx).toInt()
                    markerParams.y = (e.rawY - dy).toInt()
                    windows.updateViewLayout(this, markerParams)
                }
                MotionEvent.ACTION_UP -> {
                    store.point = targetPoint()
                    message = null
                    performClick()
                }
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()
    }

    private companion object {
        const val TOUCH_READY = 800 * NANOS_PER_MS
        const val MARKER_DP = 64

        /** Halaman yang sedang dimuat wajar tertahan sebentar. */
        const val STUCK_MS = 1_000
    }
}

/** Ringkasan mutu jam, dipakai panel dan layar utama. */
fun syncText(): String {
    val time = SyncManager.current
    val now = androidClock.now()
    return when {
        time == null && SyncManager.running -> "Mengukur jam server…"
        time == null && SyncManager.failed -> "Jam server gagal didapat."
        time == null -> "Jam belum disinkronkan."
        else -> {
            val error = "±${(time.errorAt(now) / NANOS_PER_MS).coerceAtLeast(1)} ms"
            when (time.quality(now)) {
                SyncQuality.GOOD -> "Jam teliti $error."
                SyncQuality.FAIR -> "Jam cukup, $error."
                SyncQuality.POOR -> "Jam kurang teliti, $error."
            }
        }
    }
}
