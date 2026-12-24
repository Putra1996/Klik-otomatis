package id.klikotomatis

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.PointF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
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
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.percentile
import kotlin.math.abs

/**
 * Layar latihan dengan tombol tiruan. Yang diukur adalah kapan klik benar-benar *diterima*, bukan kapan
 * dikirim. Berjalan di proses terpisah, lihat [TestBridge].
 *
 * Alur belinya meniru Shopee: lembar pilihan varian dengan tombol "Beli Sekarang" di tempat lain, lalu
 * halaman checkout yang butuh waktu memuat, dengan "Buat Pesanan" tepat di titik klik semula.
 */
@SuppressLint("SetTextI18n", "ClickableViewAccessibility")
class PrecisionTestActivity : Activity() {
    /** Variasi alur beli. Pengguna selalu mendapat [MOVED]; sisanya dipakai audit. */
    enum class Scene {
        /** Tombol di lembar varian lebih tinggi daripada tombol di halaman produk. */
        MOVED,

        /** Tombol di lembar varian tepat di titik yang sama. */
        SAME_SPOT,

        /** Lembar dan halaman checkout digambar di jendela yang sama, seperti aplikasi React Native. */
        INLINE,

        /** Tombol berubah jadi "Buat Pesanan" seketika, tanpa halaman baru. */
        SWAP,

        /** Tombolnya "Ingatkan Saya" sampai sesaat setelah jam mulai. */
        REMINDER,

        /** Lembar varian tertutup sendiri di tengah klik, lalu terbuka lagi. */
        REOPEN,

        /** Dua tombol "Beli Sekarang" di lembar varian. Yang lebih jauh dari titik klik tidak berfungsi. */
        TWO_BUTTONS,

        /** Bukan lembar varian yang terbuka, tapi halaman pemeriksaan keamanan. Aplikasinya sempat sibuk dulu. */
        BLOCKED,

        /** Aplikasinya sibuk, lalu halaman checkout langsung muncul dengan "Buat Pesanan" yang aktif. */
        INSTANT,

        /** Halaman checkout lama dimuat. */
        SLOW,

        /** Pesanan ternyata jadi setelah klik berhenti, seperti kalau ketukan terakhir mengenai "Buat Pesanan". */
        LATE_ORDER,

        /** Halaman produk dengan harga normal, sebelum sesi mulai. */
        PRODUCT,

        /** Daftar flash sale yang akan datang. Harga sesi di kartu kedua disamarkan. */
        LIST,
    }

    private val ui by lazy { Ui(this) }
    private val received = ArrayList<Long>()

    private lateinit var screen: View
    private lateinit var pad: TextView
    private lateinit var result: TextView
    private lateinit var runButton: TextView
    private lateinit var seriesButton: TextView
    private lateinit var copyButton: View
    private lateinit var flowSwitch: Switch

    private val dialogs = ArrayList<Dialog>()
    private val layers = ArrayList<View>()
    private var sheetClicks = 0
    private var sheetOpens = 0
    private var productClicks = 0
    private var wrongClicks = 0
    private var orderClicks = 0
    private var reminderClicks = 0
    private var checkoutShown = false

    /** Jumlah uji sejak layar ini dibuka. */
    private var runs = 0

    private val scene: Scene?
        get() = intent.getStringExtra(EXTRA_SCENE)?.let { Scene.valueOf(it) } ?: Scene.MOVED.takeIf { flowSwitch.isChecked }
    private val seriesRuns: Int get() = intent.getIntExtra(EXTRA_RUNS, SERIES_RUNS)
    private val sheetAfter: Int get() = intent.getIntExtra(EXTRA_SHEET_AFTER, 10)

    /** Kesalahan klik pertama tiap jadwal, jeda antar klik, dan jumlah klik di "Uji 20 kali". */
    private class Series {
        val firsts = ArrayList<Double>()
        val gaps = ArrayList<Double>()
        var sent = 0
        var received = 0
    }

    private var series: Series? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = buildScreen()
        setContentView(screen)
        reset()
    }

    private fun buildScreen(): View {
        pad = pad { onProductClick() }
        result = ui.text(
            "Uji memakai kecepatan dan aturan berhenti dari setelan Anda. Klik pertama dijadwalkan beberapa " +
                "detik setelah Mulai uji, tepat di milidetik yang Anda atur.",
            15f,
        )
        runButton = ui.button("Mulai uji", primary = true) { runTest() }
        seriesButton = ui.button("Uji $SERIES_RUNS kali") {
            if (series == null) startSeries() else stopSeries()
        }
        copyButton = ui.button("Salin hasil") {
            val text = "${DeviceInfo.describe(this)}\n${result.text}"
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Uji presisi", text))
        }.apply { visibility = View.GONE }
        flowSwitch = Switch(this).apply {
            text = "Tiru alur beli sampai checkout"
            textSize = 15f
            setTextColor(ui.color(R.color.ink))
            minHeight = ui.dp(48)
        }
        val top = ui.column().apply {
            addView(ui.text("Uji presisi", 20f, bold = true))
            addView(ui.space(8))
            addView(result, full())
            addView(ui.space(8))
            addView(copyButton, LinearLayout.LayoutParams(WRAP, WRAP))
            when (scene) {
                Scene.PRODUCT -> {
                    addView(ui.text("Rp90.000", 30f, bold = true))
                    addView(ui.text("Hemat Rp10.000 dengan voucher", 14f))
                    addView(ui.text("Rp150.000", 16f))
                }
                Scene.LIST -> {
                    addView(productCard("Botol minum", "Rp79.000", "Rp90.000"), full())
                    addView(productCard("Lampu meja", "Rp?9.000", "Rp120.000"), full())
                }
                else -> Unit
            }
        }
        val side = ui.dp(16)
        return ui.column(16).apply {
            setBackgroundColor(ui.color(R.color.bg))
            // Ruang kosong di atas untuk panel melayang.
            addView(View(context), full(ui.dp(172)))
            addView(ScrollView(context).apply { addView(top) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(flowSwitch, full())
            addView(ui.row().apply {
                addView(runButton, weight().apply { marginEnd = ui.dp(8) })
                addView(seriesButton, weight())
            }, full())
            addView(pad, full(ui.dp(120)).apply { topMargin = ui.dp(12) })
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

    private fun productCard(name: String, price: String, before: String): View = ui.row().apply {
        isClickable = true
        addView(ui.column().apply {
            addView(ui.text(name, 15f))
            addView(ui.row().apply {
                addView(ui.text(price, 17f, bold = true).apply { setPadding(0, 0, ui.dp(8), 0) })
                addView(ui.text(before, 13f))
            })
        }, weight())
        addView(ui.text("Ingatkan Saya", 14f, bold = true).apply {
            gravity = Gravity.CENTER
            isClickable = true
        }, LinearLayout.LayoutParams(ui.dp(120), ui.dp(48)))
    }

    override fun onStop() {
        stopSeries()
        super.onStop()
    }

    override fun onDestroy() {
        closePages()
        super.onDestroy()
    }

    // ---- Tombol dan halaman tiruan ----

    private fun pad(onClick: (TextView) -> Unit): TextView = ui.text("", 20f, ui.color(R.color.on_accent), bold = true).apply {
        gravity = Gravity.CENTER
        isClickable = true
        setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                received += androidClock.now()
                onClick(v as TextView)
            }
            true
        }
    }

    private fun TextView.become(label: String, color: Int) {
        text = label
        background = ui.rounded(ui.color(color), 14)
    }

    private fun reset() {
        closePages()
        received.clear()
        sheetClicks = 0
        sheetOpens = 0
        productClicks = 0
        wrongClicks = 0
        orderClicks = 0
        reminderClicks = 0
        checkoutShown = false
        if (scene == Scene.REMINDER) pad.become("Ingatkan Saya", R.color.muted) else pad.become("Beli Sekarang", R.color.accent)
    }

    private fun closePages() {
        dialogs.forEach { it.dismiss() }
        dialogs.clear()
        layers.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        layers.clear()
        screen.visibility = View.VISIBLE
    }

    private fun onProductClick() {
        when (scene) {
            null -> Unit
            Scene.REMINDER -> if (pad.text != "Beli Sekarang") reminderClicks++
            Scene.SWAP -> when {
                checkoutShown -> onOrderClick()
                received.size == SWAP_AFTER -> {
                    checkoutShown = true
                    pad.become("Buat Pesanan", R.color.warn)
                }
            }
            else -> if (++productClicks % sheetAfter == 0 && dialogs.isEmpty() && layers.isEmpty()) {
                beBusy()
                if (scene == Scene.BLOCKED) openBlocker() else openSheet()
            }
        }
    }

    /** Aplikasi asli menyiapkan halaman baru dulu, dan selama itu tidak menjawab apa pun. */
    private fun beBusy() {
        if (scene == Scene.BLOCKED || scene == Scene.INSTANT) SystemClock.sleep(BUSY_MS[runs % BUSY_MS.size])
    }

    private fun onOrderClick() {
        orderClicks++
    }

    private fun openSheet() {
        val closeEarly = scene == Scene.REOPEN && ++sheetOpens == 1
        sheetClicks = 0
        val button = pad {
            sheetClicks++
            if (closeEarly && sheetClicks == CLOSE_AFTER) closePages() else if (sheetClicks == SHEET_CLICKS) { beBusy(); openCheckout() }
        }
        button.become("Beli Sekarang", R.color.accent)
        val lift = if (scene == Scene.SAME_SPOT || scene == Scene.PRODUCT) 0 else ui.dp(190)
        val content = ui.column().apply {
            addView(ui.text("Pilih varian", 18f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }, full())
            if (scene == Scene.TWO_BUTTONS) {
                addView(pad { wrongClicks++ }.apply { become("Beli Sekarang", R.color.accent) }, full(pad.height))
            }
        }
        openPage(0x99000000.toInt(), button, lift, content)
    }

    private fun openBlocker() {
        val button = pad { wrongClicks++ }
        button.become("Retry", R.color.muted)
        val content = ui.column(24).apply {
            addView(ui.text("Pemeriksaan Keamanan", 18f, bold = true))
            addView(ui.text("Jaringan bermasalah. Mohon ubah ke koneksi yang tersedia.", 15f))
        }
        openPage(ui.color(R.color.bg), button, 0, content)
    }

    private fun openCheckout() {
        closePages()
        val title = ui.text("Memuat halaman pembayaran", 18f, bold = true)
        val button = pad { onOrderClick(); title.text = CheckoutRules.ORDER_KEYWORDS.first() }
        button.become("Buat Pesanan", R.color.warn)
        val total = ui.row().apply {
            addView(ui.text("Total Pembayaran", 16f), weight())
            addView(ui.text("Rp99.000", 16f, bold = true))
        }
        val content = ui.column(24).apply {
            gravity = Gravity.CENTER
            addView(title)
            addView(ui.space(16))
            addView(total, full())
        }
        if (scene == Scene.INSTANT) {
            checkoutShown = true
            openPage(ui.color(R.color.bg), button, 0, content)
            return
        }
        button.visibility = View.INVISIBLE
        total.visibility = View.INVISIBLE
        openPage(ui.color(R.color.bg), button, 0, content)
        // Seperti navigasi React Native: halaman sebelumnya disembunyikan, bukan ditutup.
        if (scene == Scene.INLINE) screen.visibility = View.INVISIBLE
        button.postDelayed({
            if (!button.isAttachedToWindow) return@postDelayed
            checkoutShown = true
            title.text = "Checkout pesanan Anda hari ini di toko latihan"
            button.visibility = View.VISIBLE
            total.visibility = View.VISIBLE
            if (scene == Scene.LATE_ORDER) {
                button.postDelayed({
                    title.text = CheckoutRules.ORDER_KEYWORDS.first()
                    button.visibility = View.INVISIBLE
                }, LATE_ORDER_MS)
            }
        }, if (scene == Scene.SLOW) SLOW_LOAD_MS else CHECKOUT_LOAD_MS)
    }

    /** Halaman baru dengan [button] tepat di atas tombol produk, atau [lift] piksel lebih tinggi. */
    private fun openPage(background: Int, button: TextView, lift: Int, content: View) {
        val spot = IntArray(2)
        pad.getLocationOnScreen(spot)
        val frame = FrameLayout(this).apply {
            setBackgroundColor(background)
            isClickable = true
            addView(content, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            addView(button, FrameLayout.LayoutParams(pad.width, pad.height))
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val at = IntArray(2)
                v.getLocationOnScreen(at)
                button.translationX = (spot[0] - at[0]).toFloat()
                button.translationY = (spot[1] - at[1] - lift).toFloat()
            }
        }
        if (scene == Scene.INLINE) {
            layers += frame
            addContentView(frame, ViewGroup.LayoutParams(MATCH, MATCH))
        } else {
            dialogs += Dialog(this, android.R.style.Theme_Translucent_NoTitleBar).apply {
                setContentView(frame, ViewGroup.LayoutParams(MATCH, MATCH))
                show()
            }
        }
    }

    // ---- Menjalankan uji ----

    private fun runTest() {
        reset()
        runs++
        runButton.isEnabled = false
        if (series == null) seriesButton.isEnabled = false
        copyButton.visibility = View.GONE
        val at = IntArray(2)
        pad.getLocationOnScreen(at)
        val center = PointF(at[0] + pad.width / 2f, at[1] + pad.height / 2f)
        TestBridge.request(this, center, quick = series != null, object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(code: Int, data: Bundle) {
                when (code) {
                    TestBridge.PROBLEM -> {
                        result.text = data.getString(TestBridge.TEXT)
                        series = null
                        ready()
                    }
                    TestBridge.SCHEDULED -> onScheduled(data)
                    // Beri waktu ketukan terakhir masuk sebelum dihitung.
                    TestBridge.FINISHED -> pad.postDelayed({ finish(data) }, if (scene == Scene.LATE_ORDER) LATE_ORDER_MS * 4 else 200)
                }
            }
        })
    }

    private fun onScheduled(data: Bundle) {
        val s = series
        result.text = if (s == null) {
            "Klik pertama dijadwalkan pada ${data.getString(TestBridge.TEXT)}.\nJangan sentuh layar."
        } else {
            "Uji ke-${s.firsts.size + 1} dari $seriesRuns. Jangan sentuh layar."
        }
        if (scene == Scene.REMINDER) {
            val wait = (data.getLong(TestBridge.TARGET) - androidClock.now()) / NANOS_PER_MS + SALE_LATE_MS
            pad.postDelayed({ pad.become("Beli Sekarang", R.color.accent) }, wait)
        }
    }

    private fun ready() {
        runButton.isEnabled = true
        seriesButton.isEnabled = true
        seriesButton.text = if (series == null) "Uji $SERIES_RUNS kali" else "Hentikan uji"
    }

    private fun finish(data: Bundle) {
        closePages()
        val target = if (data.containsKey(TestBridge.TARGET)) data.getLong(TestBridge.TARGET) else null
        // Ketukan pembuka datang jauh sebelum jadwal dan bukan klik pertama.
        val main = if (target == null) received else received.filter { it > target - 250 * NANOS_PER_MS }
        val first = main.firstOrNull()?.let { t -> target?.let { (t - it) / 1e6 } }
        android.util.Log.i("JEJAK", "terima t0=$target " + main.joinToString(" ") { "${(it - (target ?: 0)) / 1_000_000}" })
        val gaps = main.zipWithNext { a, b -> (b - a) / 1e6 }
        val s = series
        if (s != null) {
            continueSeries(s, data, first, gaps)
            return
        }
        ready()
        copyButton.visibility = View.VISIBLE
        val reason = data.getString(TestBridge.TEXT)
        result.text = buildString {
            data.getString(TestBridge.PRICE)?.takeIf { it.isNotEmpty() }?.let { append(it).append('\n') }
            if (received.isEmpty()) {
                append("Tidak ada klik yang diterima. Berhenti: $reason.")
                return@buildString
            }
            first?.let { append("Klik pertama diterima ${it.signedMs()} dari jadwal.\n") }
            append("${received.size} klik diterima dari ${data.getInt(TestBridge.CLICKS)} yang dikirim.\n")
            if (gaps.isNotEmpty()) {
                append("Jeda rata-rata ${gaps.average().oneDecimal()} ms, ${tail(gaps)}.\n")
            }
            append("Latensi sentuhan ${data.getDouble(TestBridge.LATENCY).oneDecimal()} ms (sudah dikompensasi).\n")
            append("Berhenti: $reason.")
            if (checkoutShown) append("\n$orderClicks klik mengenai Buat Pesanan.")
            if (scene == Scene.BLOCKED) append("\n$wrongClicks klik di halaman pemeriksaan keamanan.")
            if (scene == Scene.TWO_BUTTONS) append("\n$wrongClicks klik di tombol yang salah.")
            if (scene == Scene.REMINDER) append("\n$reminderClicks klik mengenai Ingatkan Saya.")
        }
    }

    /** p99 hanya berarti kalau datanya cukup; di bawah 100 nilainya sama saja dengan yang terburuk. */
    private fun tail(values: List<Double>): String = buildString {
        append("p95 ${values.percentile(95.0).oneDecimal()} ms")
        if (values.size >= 100) append(", p99 ${values.percentile(99.0).oneDecimal()} ms")
        append(", terburuk ${values.max().oneDecimal()} ms")
    }

    // ---- Uji 20 kali ----

    private fun startSeries() {
        flowSwitch.isChecked = false
        series = Series()
        runTest()
        ready()
        runButton.isEnabled = false
    }

    private fun stopSeries() {
        val s = series ?: return
        series = null
        showSeries(s)
        // Jadwal yang sedang berjalan akan selesai sendiri; tombol STOP ada di panel.
        ready()
    }

    private fun continueSeries(s: Series, data: Bundle, first: Double?, gaps: List<Double>) {
        if (first != null) s.firsts += first
        s.gaps += gaps
        s.sent += data.getInt(TestBridge.CLICKS)
        s.received += received.size
        if (data.getBoolean(TestBridge.ABORTED) || s.firsts.size >= seriesRuns) stopSeries() else runTest()
    }

    private fun showSeries(s: Series) {
        if (s.firsts.isEmpty()) return
        val errors = s.firsts.map { abs(it) }
        copyButton.visibility = View.VISIBLE
        result.text = buildString {
            append("Hasil ${s.firsts.size} jadwal.\n")
            append("Klik pertama meleset: median ${errors.percentile(50.0).oneDecimal()} ms, ")
            append("${tail(errors)}.\n")
            if (s.gaps.isNotEmpty()) {
                append("Jeda klik (${s.gaps.size} jeda): median ${s.gaps.percentile(50.0).oneDecimal()} ms, ${tail(s.gaps)}.\n")
            }
            append("Klik hilang: ${s.sent - s.received} dari ${s.sent}.\n")
            append("Diukur terhadap jam server versi aplikasi. Jam Shopee sendiri hanya diketahui sampai ±0,1 detik.\n")
            if (s.firsts.size <= SERIES_RUNS) append("Rincian: ${s.firsts.joinToString("  ") { it.oneDecimal() }}")
        }
    }

    companion object {
        /** Nama [Scene]; dipakai audit. */
        const val EXTRA_SCENE = "alur"
        const val EXTRA_SHEET_AFTER = "lembar-setelah"
        const val EXTRA_RUNS = "jumlah-uji"
        const val SERIES_RUNS = 20
        private const val SHEET_CLICKS = 10
        private const val CLOSE_AFTER = 4
        private const val SWAP_AFTER = 20
        private const val CHECKOUT_LOAD_MS = 700L
        private val BUSY_MS = longArrayOf(100, 0, 30, 60)
        private const val SLOW_LOAD_MS = 2_500L
        private const val LATE_ORDER_MS = 600L
        private const val SALE_LATE_MS = 300L
    }
}
