package id.klikotomatis

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.PointF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import id.klikotomatis.core.CheckoutRules
import kotlin.math.sqrt

/**
 * Layar latihan dengan tombol tiruan. Yang diukur adalah kapan klik benar-benar *diterima*, bukan kapan
 * dikirim. Berjalan di proses terpisah, lihat [TestBridge].
 */
@SuppressLint("SetTextI18n", "ClickableViewAccessibility")
class PrecisionTestActivity : Activity() {
    private val ui by lazy { Ui(this) }
    private val received = ArrayList<Long>()

    private lateinit var pad: TextView
    private lateinit var result: TextView
    private lateinit var runButton: TextView
    private lateinit var checkoutSwitch: Switch
    private var checkoutAt = 0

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
            text = "Tiru halaman checkout setelah $CHECKOUT_AFTER klik"
            textSize = 15f
            setTextColor(ui.color(R.color.ink))
            minHeight = ui.dp(48)
        }
        val top = ui.column().apply {
            addView(ui.text("Uji presisi", 20f, bold = true))
            addView(ui.space(8))
            addView(result, full())
        }
        val side = ui.dp(16)
        return ui.column(16).apply {
            setBackgroundColor(ui.color(R.color.bg))
            // Ruang kosong di atas untuk panel melayang.
            addView(View(context), full(ui.dp(172)))
            addView(ScrollView(context).apply { addView(top) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(checkoutSwitch, full())
            addView(runButton, full())
            addView(pad, full(ui.dp(150)).apply { topMargin = ui.dp(12) })
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(side + bars.left, side + bars.top, side + bars.right, side + bars.bottom)
                    WindowInsets.CONSUMED
                } else {
                    insets
                }
            }
        }
    }

    private fun resetPad() {
        received.clear()
        checkoutAt = 0
        pad.text = "Beli Sekarang"
        pad.background = ui.rounded(ui.color(R.color.accent), 14)
    }

    private fun onPadClick(at: Long) {
        received += at
        if (checkoutSwitch.isChecked && received.size == CHECKOUT_AFTER) {
            checkoutAt = CHECKOUT_AFTER
            pad.text = CheckoutRules.PAGE_KEYWORDS.first()
            pad.background = ui.rounded(ui.color(R.color.warn), 14)
        }
    }

    private fun runTest() {
        resetPad()
        runButton.isEnabled = false
        val at = IntArray(2)
        pad.getLocationOnScreen(at)
        val center = PointF(at[0] + pad.width / 2f, at[1] + pad.height / 2f)
        TestBridge.request(this, center, object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(code: Int, data: Bundle) {
                when (code) {
                    TestBridge.PROBLEM -> {
                        result.text = data.getString(TestBridge.TEXT)
                        runButton.isEnabled = true
                    }
                    TestBridge.SCHEDULED ->
                        result.text = "Klik pertama dijadwalkan pada ${data.getString(TestBridge.TEXT)}.\nJangan sentuh layar."
                    // Beri waktu ketukan terakhir masuk sebelum dihitung.
                    TestBridge.FINISHED -> pad.postDelayed({ finish(data) }, 200)
                }
            }
        })
    }

    private fun finish(data: Bundle) {
        runButton.isEnabled = true
        val reason = data.getString(TestBridge.TEXT)
        val first = received.firstOrNull()
        result.text = if (first == null) {
            "Tidak ada klik yang diterima. Berhenti: $reason."
        } else {
            buildString {
                if (data.containsKey(TestBridge.TARGET)) {
                    val error = (first - data.getLong(TestBridge.TARGET)) / 1e6
                    append("Klik pertama diterima ${error.signedMs()} dari jadwal.\n")
                }
                append("${received.size} klik diterima dari ${data.getInt(TestBridge.CLICKS)} yang dikirim.\n")
                val gaps = received.zipWithNext { a, b -> (b - a) / 1e6 }
                if (gaps.isNotEmpty()) {
                    val mean = gaps.average()
                    val jitter = sqrt(gaps.sumOf { (it - mean) * (it - mean) } / gaps.size)
                    append("Jeda rata-rata ${mean.oneDecimal()} ms, goyangan ${jitter.oneDecimal()} ms.\n")
                }
                append("Latensi sentuhan ${data.getDouble(TestBridge.LATENCY).oneDecimal()} ms (sudah dikompensasi).\n")
                append("Berhenti: $reason.")
                if (checkoutAt > 0) {
                    append("\n${received.size - checkoutAt} klik masih masuk setelah halaman checkout muncul.")
                }
            }
        }
    }

    private companion object {
        const val CHECKOUT_AFTER = 20
    }
}
