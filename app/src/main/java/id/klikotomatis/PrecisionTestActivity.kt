package id.klikotomatis

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.PointF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import id.klikotomatis.core.CheckoutRules
import kotlin.math.sqrt

/**
 * Layar latihan dengan tombol tiruan. Alur belinya meniru Shopee: lembar pilihan varian dengan tombol
 * "Beli Sekarang" lagi, lalu halaman checkout yang butuh waktu memuat, dan ketiga tombolnya ada di titik
 * yang sama. Yang diukur adalah kapan klik benar-benar *diterima*, bukan kapan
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
    private val pages = ArrayList<Dialog>()
    private var checkoutAt = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildScreen())
        resetPad()
    }

    private fun buildScreen(): View {
        pad = pad()
        result = ui.text(
            "Uji memakai kecepatan dan aturan berhenti dari setelan Anda. Klik pertama dijadwalkan beberapa " +
                "detik setelah Mulai uji, tepat di milidetik yang Anda atur.",
            15f,
        )
        runButton = ui.button("Mulai uji", primary = true) { runTest() }
        checkoutSwitch = Switch(this).apply {
            text = "Tiru alur beli sampai checkout"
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

    override fun onDestroy() {
        closePages()
        super.onDestroy()
    }

    private fun pad(): TextView = ui.text("", 20f, ui.color(R.color.on_accent), bold = true).apply {
        gravity = Gravity.CENTER
        setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) onPadClick(androidClock.now())
            true
        }
    }

    private fun showBuy(target: TextView) {
        target.text = "Beli Sekarang"
        target.background = ui.rounded(ui.color(R.color.accent), 14)
    }

    private fun showCheckout(target: TextView) {
        checkoutAt = received.size
        target.text = CheckoutRules.PAGE_KEYWORDS.first()
        target.background = ui.rounded(ui.color(R.color.warn), 14)
    }

    private fun resetPad() {
        closePages()
        received.clear()
        checkoutAt = 0
        showBuy(pad)
    }

    private fun closePages() {
        pages.forEach { it.dismiss() }
        pages.clear()
    }

    private fun onPadClick(at: Long) {
        received += at
        if (!checkoutSwitch.isChecked) return
        val samePage = intent.getBooleanExtra(EXTRA_SAME_PAGE, false)
        when (received.size) {
            SHEET_AFTER -> if (!samePage) openPage("Pilih varian", 0x99000000.toInt()).let(::showBuy)
            CHECKOUT_AFTER -> if (samePage) {
                showCheckout(pad)
            } else {
                val button = openPage("Memuat halaman pembayaran", ui.color(R.color.bg))
                button.visibility = View.INVISIBLE
                button.postDelayed({
                    if (pages.isNotEmpty()) {
                        button.visibility = View.VISIBLE
                        showCheckout(button)
                    }
                }, CHECKOUT_LOAD_MS)
            }
        }
    }

    /** Halaman baru di jendela sendiri, dengan tombol persis di atas tombol yang lama. */
    private fun openPage(title: String, background: Int): TextView {
        val target = IntArray(2)
        pad.getLocationOnScreen(target)
        val button = pad()
        val frame = FrameLayout(this).apply {
            setBackgroundColor(background)
            addView(button, FrameLayout.LayoutParams(pad.width, pad.height))
            addView(
                ui.text(title, 18f, if (background == ui.color(R.color.bg)) ui.color(R.color.ink) else Color.WHITE, bold = true),
                FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER),
            )
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val at = IntArray(2)
                v.getLocationOnScreen(at)
                button.translationX = (target[0] - at[0]).toFloat()
                button.translationY = (target[1] - at[1]).toFloat()
            }
        }
        pages += Dialog(this, android.R.style.Theme_Translucent_NoTitleBar).apply {
            setContentView(frame, ViewGroup.LayoutParams(MATCH, MATCH))
            show()
        }
        return button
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
        closePages()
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
                    append("\n${received.size - checkoutAt} klik masih masuk setelah tombol Buat Pesanan muncul.")
                }
            }
        }
    }

    companion object {
        /** Tombol berubah di halaman yang sama, tanpa lembar varian. Dipakai audit. */
        const val EXTRA_SAME_PAGE = "satu-halaman"
        private const val SHEET_AFTER = 10
        private const val CHECKOUT_AFTER = 20
        private const val CHECKOUT_LOAD_MS = 700L
    }
}
