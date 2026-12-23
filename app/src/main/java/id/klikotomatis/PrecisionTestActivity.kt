package id.klikotomatis

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.PointF
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.NANOS_PER_SEC
import id.klikotomatis.core.Schedule
import java.time.temporal.ChronoField
import kotlin.math.sqrt

/** Hasil ukur dari sisi penerima: kapan klik benar-benar sampai di aplikasi, bukan kapan dikirim. */
data class Measured(
    val received: Int,
    val firstErrorMs: Double?,
    val averageGapMs: Double?,
    val jitterMs: Double?,
    val afterCheckout: Int,
)

/** Layar latihan dengan tombol tiruan. Memakai mesin dan jalur sentuhan yang sama dengan di Shopee. */
@SuppressLint("SetTextI18n", "ClickableViewAccessibility")
class PrecisionTestActivity : Activity() {
    private val ui by lazy { Ui(this) }
    private val store by lazy { SettingsStore(this) }
    private val received = ArrayList<Long>()

    lateinit var pad: TextView
        private set
    private lateinit var result: TextView
    private lateinit var runButton: TextView
    private lateinit var checkoutSwitch: Switch

    /** Setelah sekian klik, tombol berubah menjadi "Buat Pesanan". 0 = tidak pernah. */
    var checkoutAfter = 0
    private var checkoutAt = -1

    var measured: Measured? = null
        private set
    var report: RunReport? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildScreen())
        resetPad()
    }

    private fun buildScreen(): View {
        pad = ui.text("", 20f, ui.color(R.color.on_accent), bold = true).apply {
            gravity = Gravity.CENTER
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_UP) onPadClick(androidClock.now())
                true
            }
        }
        result = ui.text(
            "Uji memakai kecepatan dan aturan berhenti dari setelan Anda. Klik pertama dijadwalkan beberapa " +
                "detik setelah Mulai uji, tepat di milidetik yang Anda atur.",
            15f,
        )
        runButton = ui.button("Mulai uji", primary = true) { runTest() }
        checkoutSwitch = Switch(this).apply {
            text = "Tiru halaman checkout setelah 20 klik"
            textSize = 15f
            setTextColor(ui.color(R.color.ink))
            minHeight = ui.dp(48)
        }
        val top = ui.column().apply {
            addView(ui.text("Uji presisi", 20f, bold = true))
            addView(ui.space(8))
            addView(result, full())
        }
        return ui.column().apply {
            setBackgroundColor(ui.color(R.color.bg))
            // Ruang kosong di atas untuk panel melayang.
            addView(View(context), full(ui.dp(188)))
            addView(ScrollView(context).apply { addView(top) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(checkoutSwitch, full())
            addView(runButton, full())
            addView(pad, full(ui.dp(150)).apply { topMargin = ui.dp(12) })
            setOnApplyWindowInsetsListener { v, insets ->
                val side = ui.dp(16)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(side + bars.left, bars.top, side + bars.right, side + bars.bottom)
                    WindowInsets.CONSUMED
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(side, insets.systemWindowInsetTop, side, side + insets.systemWindowInsetBottom)
                    insets
                }
            }
        }
    }

    private fun resetPad() {
        received.clear()
        checkoutAt = -1
        pad.text = "Beli Sekarang"
        pad.background = ui.rounded(ui.color(R.color.accent), 14)
    }

    private fun onPadClick(at: Long) {
        received += at
        if (checkoutAfter > 0 && received.size == checkoutAfter) {
            checkoutAt = received.size
            pad.text = CheckoutRules.PAGE_KEYWORDS.first()
            pad.background = ui.rounded(ui.color(R.color.warn), 14)
        }
    }

    fun padCenter(): PointF {
        val at = IntArray(2)
        pad.getLocationOnScreen(at)
        return PointF(at[0] + pad.width / 2f, at[1] + pad.height / 2f)
    }

    private fun runTest() {
        checkoutAfter = if (checkoutSwitch.isChecked) 20 else 0
        val problem = begin(store.load())
        if (problem != null) result.text = problem
    }

    /** @return pesan masalah, atau null kalau uji berjalan. */
    fun begin(base: ClickSettings): String? {
        val service = ClickerService.instance ?: return "Aktifkan layanan aksesibilitas dulu di layar utama."
        val now = SyncManager.serverNow() ?: return "Jam server belum didapat. Tunggu sebentar lalu coba lagi."
        resetPad()
        measured = null
        report = null
        // Milidetik tetap memakai setelan pengguna, misalnya .858.
        val ms = base.startAt.getLong(ChronoField.MILLI_OF_SECOND)
        val at = Schedule.fromEpochNanos(((now / NANOS_PER_SEC + 8) * 1000 + ms) * NANOS_PER_MS)
        val settings = base.copy(startAt = at, autoLead = false)
        val problem = service.controller.start(settings, padCenter(), immediate = false) { report ->
            // Beri waktu ketukan terakhir masuk sebelum dihitung.
            pad.postDelayed({ finish(settings, report) }, 200)
        }
        if (problem == null) {
            result.text = "Klik pertama dijadwalkan pada ${Schedule.format(at)}. Jangan sentuh layar."
            runButton.isEnabled = false
        }
        return problem
    }

    private fun finish(settings: ClickSettings, report: RunReport) {
        val time = report.time
        val target = Schedule.toEpochNanos(settings.startAt)
        val gaps = received.zipWithNext { a, b -> (b - a) / 1e6 }
        val mean = if (gaps.isEmpty()) null else gaps.average()
        val m = Measured(
            received = received.size,
            firstErrorMs = if (time == null) null else received.firstOrNull()?.let { (time.serverNanos(it) - target) / 1e6 },
            averageGapMs = mean,
            jitterMs = mean?.let { avg -> sqrt(gaps.sumOf { (it - avg) * (it - avg) } / gaps.size) },
            afterCheckout = if (checkoutAt < 0) 0 else received.size - checkoutAt,
        )
        runButton.isEnabled = true
        result.text = describe(m, report)
        measured = m
        this.report = report
    }

    private fun describe(m: Measured, r: RunReport): String = buildString {
        if (m.received == 0) {
            append("Tidak ada klik yang diterima. Berhenti: ${r.reasonText()}.")
            return@buildString
        }
        append("Klik pertama diterima ${m.firstErrorMs?.signedMs()} dari jadwal.\n")
        append("${m.received} klik diterima dari ${r.clicks} yang dikirim.\n")
        if (m.averageGapMs != null && m.jitterMs != null) {
            append("Jeda rata-rata ${m.averageGapMs.oneDecimal()} ms, goyangan ${m.jitterMs.oneDecimal()} ms.\n")
        }
        append("Latensi sentuhan HP ini ${r.latencyMs.oneDecimal()} ms (sudah dikompensasi).\n")
        append("Berhenti: ${r.reasonText()}.")
        if (checkoutAt >= 0) append("\n${m.afterCheckout} klik masih masuk setelah halaman checkout muncul.")
    }
}
