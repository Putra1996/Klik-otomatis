package id.klikotomatis

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.CheckoutStage
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.NANOS_PER_SEC
import id.klikotomatis.core.PriceRules
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.SeenPrices
import id.klikotomatis.core.TimeSource
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private val ui by lazy { Ui(this) }
    private val store by lazy { SettingsStore(this) }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var settings: ClickSettings

    /** true saat kode (bukan pengguna) mengisi kolom, supaya pengawas teks tidak menyimpan balik. */
    private var filling = false

    private lateinit var clock: TextView
    private lateinit var clockInfo: TextView
    private lateinit var syncButton: View
    private lateinit var setupCard: View
    private lateinit var accessibilityRow: View
    private lateinit var batteryRow: View
    private lateinit var notificationRow: View
    private lateinit var checkRow: View
    private lateinit var dateButton: TextView
    private lateinit var timeFields: List<EditText>
    private lateinit var scheduleInfo: TextView
    private lateinit var modeChips: Map<Boolean, TextView>
    private lateinit var modeInfo: TextView
    private lateinit var variantChips: Map<Boolean, TextView>
    private lateinit var variantInfo: TextView
    private lateinit var alarmCard: View
    private lateinit var alarmTitle: TextView
    private lateinit var alarmText: TextView
    private lateinit var noticeCard: View
    private lateinit var noticeText: TextView
    private lateinit var gapField: EditText
    private lateinit var gapInfo: TextView
    private lateinit var gapChips: Map<Int, TextView>
    private lateinit var durationSwitch: Switch
    private lateinit var durationField: EditText
    private lateinit var clicksSwitch: Switch
    private lateinit var clicksField: EditText
    private lateinit var checkoutSwitch: Switch
    private lateinit var checkoutOptions: View
    private lateinit var stageChips: Map<CheckoutStage, TextView>
    private lateinit var stageInfo: TextView
    private lateinit var keywordField: EditText
    private lateinit var priceSwitch: Switch
    private lateinit var priceField: EditText
    private lateinit var priceInfo: TextView
    private lateinit var seenInfo: TextView
    private lateinit var seenActions: View
    private lateinit var sessionButton: TextView

    /** Batas yang diketik tapi tidak disimpan karena meloloskan harga normal. */
    private var refusedPrice: Long? = null
    private lateinit var buyField: EditText
    private lateinit var historyList: LinearLayout
    private lateinit var historyCard: View
    private lateinit var problemText: TextView
    private lateinit var openButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = store.load()
        setContentView(buildScreen())
        fillFields()
    }

    override fun onResume() {
        super.onResume()
        SyncManager.syncIfOlderThan(60)
        // Harga di Shopee bisa baru dibaca lewat panel, jadi batas yang tertulis diperiksa ulang.
        savePrice(priceField.text.toString())
        renderSetup()
        renderHistory()
        tick.run()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        renderSetup()
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    private val tick = object : Runnable {
        override fun run() {
            renderClock()
            renderSchedule()
            handler.postDelayed(this, 47)
        }
    }

    // ---- Susunan layar ----

    private fun buildScreen(): View {
        val content = ui.column(16)
        listOf(alarmCard(), noticeCard(), clockCard(), setupCard(), scheduleCard(), speedCard(), stopCard(), testCard(), historyCard(), aboutCard())
            .forEach { content.addView(it, full().apply { bottomMargin = ui.dp(12) }) }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        val bottom = bottomBar()
        val screen = ui.column().apply {
            setBackgroundColor(ui.color(R.color.bg))
            addView(scroll, weightedHeight())
            addView(bottom, full())
        }
        // Android 15 menggambar aplikasi sampai ke tepi layar, jadi jarak ke bilah sistem diatur sendiri.
        screen.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
                )
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                bottom.visibility = if (insets.isVisible(WindowInsets.Type.ime())) View.GONE else View.VISIBLE
                WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom,
                )
                insets
            }
        }
        return screen
    }

    private fun weightedHeight() = LinearLayout.LayoutParams(MATCH, 0, 1f)

    private fun card(title: String?): LinearLayout = ui.column(16).apply {
        background = ui.rounded(ui.color(R.color.surface), 16, ui.color(R.color.line))
        if (title != null) {
            addView(ui.text(title, 17f, bold = true).apply { isAccessibilityHeadingCompat() })
            addView(ui.space(12))
        }
    }

    private fun TextView.isAccessibilityHeadingCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
    }

    private fun alarmCard(): View {
        val white = ui.color(R.color.panel_ink)
        alarmTitle = ui.text("", 24f, white, bold = true)
        alarmText = ui.text("", 16f, white)
        alarmCard = ui.column(20).apply {
            background = ui.rounded(ui.color(R.color.panel_stop), 16)
            addView(alarmTitle, full())
            addView(ui.space(8))
            addView(alarmText, full())
            addView(ui.space(14))
            addView(ui.button("Sudah saya cek") {
                RunHistory(context).alarm = null
                renderHistory()
            }, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        return alarmCard
    }

    private fun noticeCard(): View {
        noticeText = ui.text("", 14f)
        noticeCard = card("Setelan lama disesuaikan").apply {
            addView(noticeText, full())
            addView(ui.space(10))
            addView(ui.button("Mengerti") {
                store.notice = null
                noticeCard.visibility = View.GONE
            }, LinearLayout.LayoutParams(WRAP, WRAP))
            visibility = View.GONE
        }
        return noticeCard
    }

    private fun clockCard(): View = card(null).apply {
        addView(ui.text("Jam server Shopee (WIB)", 14f, ui.color(R.color.muted)))
        val line = ui.row()
        clock = ui.digits("--:--:--.---", 34f)
        line.addView(clock, weight())
        syncButton = ui.button("Sinkron") { SyncManager.sync() }
        line.addView(syncButton)
        addView(line, full())
        clockInfo = ui.text("", 14f, ui.color(R.color.muted))
        addView(clockInfo, full())
    }

    private fun setupCard(): View {
        val c = card("Sebelum dipakai")
        accessibilityRow = setupRow(
            "Aktifkan layanan aksesibilitas",
            "Dipakai untuk mengetuk layar dan memeriksa apakah halaman checkout sudah terbuka. " +
                "Isi layar tidak disimpan atau dikirim.\n\n" +
                "Kalau pilihannya terkunci: buka Info aplikasi, ketuk ⋮ di kanan atas, lalu Izinkan setelan terbatas.",
            "Buka setelan" to { openSystem(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            "Info aplikasi" to {
                openSystem(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            },
        )
        @SuppressLint("BatteryLife")
        batteryRow = setupRow(
            "Matikan penghematan baterai",
            "Supaya sistem tidak menghentikan aplikasi saat menunggu jadwal.",
            "Izinkan" to {
                openSystem(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                )
            },
        )
        c.addView(accessibilityRow, full())
        notificationRow = setupRow(
            "Izinkan notifikasi",
            "Dipakai satu kali saja: memberi tahu kalau Android menghentikan layanan saat jadwal terpasang.",
            "Izinkan" to {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
                }
            },
        )
        checkRow = setupRow(
            "Cek deteksi checkout di Shopee",
            "Buka panel, masuk ke halaman checkout satu produk tanpa memesan, lalu ketuk Cek teks. Kalau " +
                "\"Buat Pesanan\" tidak terbaca, klik hanya berhenti di batas detik atau jumlah klik.",
            "Buka panel di Shopee" to { openPanel() },
        )
        c.addView(batteryRow, full())
        c.addView(notificationRow, full())
        c.addView(checkRow, full())
        setupCard = c
        return c
    }

    private fun setupRow(title: String, detail: String, vararg actions: Pair<String, () -> Unit>): View =
        ui.column().apply {
            addView(ui.text(title, 15f, bold = true))
            addView(ui.text(detail, 14f, ui.color(R.color.muted)))
            addView(ui.space(8))
            addView(
                ui.row().apply {
                    actions.forEachIndexed { i, (label, action) ->
                        addView(
                            ui.button(label, primary = i == 0) { action() },
                            LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = ui.dp(8) },
                        )
                    }
                },
            )
            addView(ui.space(14))
        }

    private fun scheduleCard(): View = card("Waktu mulai").apply {
        modeChips = mapOf(true to "Jam flash sale", false to "Waktu klik manual").mapValues { (auto, label) ->
            ui.chip(label) { pickMode(auto) }
        }
        addView(chipRow(modeChips.values.toList()), full())
        addView(ui.space(8))
        modeInfo = ui.text("", 14f, ui.color(R.color.muted))
        addView(modeInfo, full())
        addView(ui.space(12))
        dateButton = ui.chip("") { pickDate() }.apply { textSize = 16f }
        addView(dateButton, full())
        addView(ui.space(8))

        val labels = listOf("Jam", "Menit", "Detik", "Milidetik")
        timeFields = labels.mapIndexed { i, label ->
            numberField(if (i == 3) 3 else 2, 24f) { readTime() }.apply {
                contentDescription = label
                gravity = Gravity.CENTER
                fontFeatureSettings = "tnum"
                imeOptions = if (i == 3) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
            }
        }
        val fields = ui.row()
        val captions = ui.row()
        timeFields.forEachIndexed { i, f ->
            val w = if (i == 3) 1.35f else 1f
            fields.addView(f, weight(w))
            captions.addView(
                ui.text(labels[i], 12f, ui.color(R.color.muted)).apply { gravity = Gravity.CENTER },
                weight(w),
            )
            if (i < 3) {
                fields.addView(
                    ui.text(if (i == 2) "." else ":", 24f).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(ui.dp(14), WRAP),
                )
                captions.addView(View(context), LinearLayout.LayoutParams(ui.dp(14), 1))
            }
        }
        addView(fields, full())
        addView(captions, full().apply { topMargin = ui.dp(2) })
        addView(ui.space(12))

        addView(ui.text("Isi cepat untuk sesi flash sale", 14f, ui.color(R.color.muted)))
        addView(ui.space(6))
        addView(chipRow(SESSIONS.map { h -> ui.chip("%02d.00".format(h)) { pickSession(h) } }), full())
        addView(ui.space(12))
        scheduleInfo = ui.text("", 15f, bold = true)
        addView(scheduleInfo, full())
        addView(ui.divider())
        addView(ui.text("Produknya punya varian (warna, ukuran)?", 15f, bold = true))
        addView(ui.space(8))
        variantChips = mapOf(true to "Punya varian", false to "Tanpa varian").mapValues { (yes, label) ->
            ui.chip(label) { update { it.copy(hasVariants = yes) } }
        }
        addView(chipRow(variantChips.values.toList()), full())
        addView(ui.space(8))
        variantInfo = ui.text("", 14f, ui.color(R.color.muted))
        addView(variantInfo, full())
    }

    private fun speedCard(): View = card("Kecepatan klik").apply {
        val line = ui.row()
        gapField = numberField(4, 20f) { text ->
            text.toIntOrNull()?.let { v -> update { it.copy(gapMs = v) } }
        }.apply {
            contentDescription = "Jeda antar klik dalam milidetik"
            gravity = Gravity.CENTER
        }
        line.addView(gapField, LinearLayout.LayoutParams(ui.dp(88), WRAP))
        gapInfo = ui.text("", 15f).apply { setPadding(ui.dp(12), 0, 0, 0) }
        line.addView(gapInfo, weight())
        addView(line, full())
        addView(ui.space(10))
        gapChips = listOf(30, 40, 50, 100).associateWith { ms ->
            ui.chip("$ms ms") {
                update { it.copy(gapMs = ms) }
                fillFields()
            }
        }
        addView(chipRow(gapChips.values.toList()), full())
    }

    private fun stopCard(): View = card("Berhenti otomatis").apply {
        addView(ui.text("Berhenti di aturan yang terpenuhi lebih dulu.", 14f, ui.color(R.color.muted)))
        addView(ui.space(12))

        durationSwitch = Switch(context)
        durationField = numberField(4, 16f, decimal = true) { text ->
            val ms = text.replace(',', '.').toDoubleOrNull()?.let { (it * 1000).toLong() } ?: return@numberField
            store.durationMs = ms
            if (durationSwitch.isChecked) update { it.copy(stopAfterMs = ms) }
        }
        addView(ruleRow("Setelah", durationField, "detik", durationSwitch) { on ->
            update { it.copy(stopAfterMs = if (on) store.durationMs else null) }
        }, full())
        addView(ui.divider())

        clicksSwitch = Switch(context)
        clicksField = numberField(4, 16f) { text ->
            val n = text.toIntOrNull() ?: return@numberField
            store.clickLimit = n
            if (clicksSwitch.isChecked) update { it.copy(stopAfterClicks = n) }
        }
        addView(ruleRow("Setelah", clicksField, "klik", clicksSwitch) { on ->
            update { it.copy(stopAfterClicks = if (on) store.clickLimit else null) }
        }, full())
        addView(ui.divider())

        checkoutSwitch = Switch(context)
        addView(
            switchRow("Saat produk ter-checkout", "Layar diperiksa terus selama klik berjalan.", checkoutSwitch) { on ->
                update { it.copy(stopOnCheckout = on) }
            },
            full(),
        )
        checkoutOptions = ui.column().apply {
            addView(ui.space(12))
            stageChips = mapOf(
                CheckoutStage.PAGE_OPENED to "Halaman checkout terbuka",
                CheckoutStage.ORDER_PLACED to "Pesanan dibuat",
            ).mapValues { (stage, label) ->
                ui.chip(label) {
                    update { it.copy(checkoutStage = stage) }
                    fillFields()
                }
            }
            addView(chipRow(stageChips.values.toList()), full())
            addView(ui.space(8))
            stageInfo = ui.text("", 14f, ui.color(R.color.muted))
            addView(stageInfo, full())
            addView(ui.space(10))
            addView(ui.text("Kata kunci di layar, satu per baris. Kata tunggal harus persis sama.", 14f, ui.color(R.color.muted)))
            addView(ui.space(4))
            keywordField = wordsField("Kata kunci checkout") { words ->
                update {
                    if (it.checkoutStage == CheckoutStage.PAGE_OPENED) it.copy(pageKeywords = words)
                    else it.copy(orderKeywords = words)
                }
            }
            addView(keywordField, full())
            addView(ui.space(12))
            addView(ui.text("Teks tombol beli, satu per baris", 14f, ui.color(R.color.muted)))
            addView(ui.space(4))
            buyField = wordsField("Teks tombol beli") { words -> update { it.copy(buyKeywords = words) } }
            addView(buyField, full())
            addView(ui.divider())

            priceSwitch = Switch(context)
            priceField = numberField(9, 16f) { savePrice(it) }.apply {
                hint = "wajib diisi"
                setHintTextColor(ui.color(R.color.muted))
                contentDescription = "Harga maksimum dalam rupiah"
                gravity = Gravity.CENTER
            }
            addView(
                ui.row().apply {
                    addView(ui.text("Harga maks. Rp", 15f, bold = true))
                    addView(priceField, weight().apply { marginStart = ui.dp(10) })
                    addView(
                        priceSwitch.apply { contentDescription = "Pakai harga maksimum" }.wired { on ->
                            update { it.copy(priceGuard = on) }
                            savePrice(priceField.text.toString())
                        },
                        switchParams(),
                    )
                },
                full(),
            )
            addView(ui.space(6))
            seenInfo = ui.text("", 14f, bold = true)
            addView(seenInfo, full())
            seenActions = ui.row().apply {
                sessionButton = ui.button("") { store.seen.session?.let { priceField.setText(it.toString()) } }
                addView(sessionButton, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = ui.dp(8) })
                addView(ui.button("Produk lain") {
                    store.seen = SeenPrices()
                    savePrice(priceField.text.toString())
                }, LinearLayout.LayoutParams(WRAP, WRAP))
            }
            addView(seenActions, full().apply { topMargin = ui.dp(6) })
            addView(ui.space(6))
            priceInfo = ui.text("", 14f, ui.color(R.color.muted))
            addView(priceInfo, full())
        }
        addView(checkoutOptions, full())
    }

    private fun testCard(): View = card("Uji presisi di HP ini").apply {
        addView(
            ui.text(
                "Menjalankan jadwal dan setelan di atas pada layar latihan, lalu mengukur selisih klik yang " +
                    "benar-benar diterima. Jalankan \"Uji 20 kali\" sekali sebelum flash sale.",
                14f, ui.color(R.color.muted),
            ),
        )
        addView(ui.space(12))
        addView(ui.button("Buka layar uji") { startActivity(Intent(context, PrecisionTestActivity::class.java)) }, full())
    }

    private fun historyCard(): View {
        historyList = ui.column()
        historyCard = card("Riwayat").apply {
            addView(historyList, full())
            addView(ui.row().apply {
                addView(ui.button("Salin laporan", primary = true) { copyReport() }, weight().apply { marginEnd = ui.dp(8) })
                addView(ui.button("Hapus riwayat") {
                    RunHistory(context).clear()
                    renderHistory()
                }, weight())
            }, full())
        }
        return historyCard
    }

    private fun aboutCard(): View = card("Tentang").apply {
        addView(ui.text("Klik Otomatis ${DeviceInfo.version(context)}", 15f, bold = true), full())
        addView(ui.space(8))
        addView(ui.text("SHA-256 APK yang terpasang", 14f, ui.color(R.color.muted)), full())
        val hash = ui.text("…", 14f).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        addView(hash, full())
        Thread {
            val value = DeviceInfo.apkHash(applicationContext)
            runOnUiThread { hash.text = value }
        }.start()
        addView(ui.space(8))
        addView(ui.text(
            "© 2026 Pura Hutama Putra. Kode sumber: github.com/Putra1996/Klik-otomatis\n\n" +
                "Memuat Kotlin Standard Library dan JetBrains Annotations, © JetBrains s.r.o. dan kontributornya, lisensi " +
                "Apache-2.0. Teks lisensinya ada di dalam APK, assets/Apache-2.0.txt.",
            14f, ui.color(R.color.muted),
        ), full())
    }

    private fun bottomBar(): View = ui.column().apply {
        setBackgroundColor(ui.color(R.color.surface))
        addView(View(context).apply { setBackgroundColor(ui.color(R.color.line)) }, full(1))
        addView(
            ui.column().apply {
                setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(12))
                problemText = ui.text("", 14f, ui.color(R.color.danger)).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, ui.dp(8))
                }
                addView(problemText, full())
                openButton = ui.button("", primary = true) { openPanel() }
                addView(openButton, full())
            },
            full(),
        )
    }

    // ---- Potongan yang dipakai berulang ----

    private fun chipRow(chips: List<View>): View = ui.row().apply {
        chips.forEachIndexed { i, chip ->
            addView(chip, weight(height = MATCH).apply { if (i > 0) marginStart = ui.dp(8) })
        }
    }

    private fun switchRow(title: String, detail: String, switch: Switch, onChange: (Boolean) -> Unit): View =
        ui.row().apply {
            addView(
                ui.column().apply {
                    addView(ui.text(title, 15f, bold = true))
                    addView(ui.text(detail, 14f, ui.color(R.color.muted)))
                },
                weight(),
            )
            addView(switch.apply { contentDescription = title }.wired(onChange), switchParams())
        }

    private fun ruleRow(before: String, field: EditText, after: String, switch: Switch, onChange: (Boolean) -> Unit): View =
        ui.row().apply {
            addView(ui.text(before, 15f, bold = true))
            field.gravity = Gravity.CENTER
            field.contentDescription = "$before berapa $after"
            addView(field, LinearLayout.LayoutParams(ui.dp(76), WRAP).apply {
                marginStart = ui.dp(10)
                marginEnd = ui.dp(10)
            })
            addView(ui.text(after, 15f, bold = true), weight())
            addView(switch.apply { contentDescription = "Berhenti setelah sejumlah $after" }.wired(onChange), switchParams())
        }

    private fun switchParams() = LinearLayout.LayoutParams(WRAP, ui.dp(48)).apply { marginStart = ui.dp(12) }

    private fun Switch.wired(onChange: (Boolean) -> Unit): Switch = apply {
        setOnCheckedChangeListener { _, on -> if (!filling) onChange(on) }
    }

    private fun wordsField(label: String, onChange: (List<String>) -> Unit) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        textSize = 15f
        setTextColor(ui.color(R.color.ink))
        background = ui.rounded(ui.color(R.color.field), 10)
        setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        contentDescription = label
        onEdited { onChange(CheckoutRules.parseKeywords(it)) }
    }

    private fun numberField(digits: Int, size: Float, decimal: Boolean = false, onChange: (String) -> Unit) =
        EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
            filters = arrayOf(InputFilter.LengthFilter(digits))
            textSize = size
            isSingleLine = true
            setSelectAllOnFocus(true)
            setTextColor(ui.color(R.color.ink))
            background = ui.rounded(ui.color(R.color.field), 10)
            setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(10))
            onEdited(onChange)
        }

    private fun EditText.onEdited(action: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable) {
            if (!filling) action(s.toString())
        }
    })

    // ---- Perubahan setelan ----

    private fun update(change: (ClickSettings) -> ClickSettings) {
        settings = change(settings)
        store.save(settings)
        renderChoices()
    }

    /**
     * Batas yang tidak di bawah harga sekarang tidak disimpan selama sesinya belum mulai, karena harga normal akan
     * lolos. Selama tidak tersimpan, Mulai menolak jalan.
     */
    private fun savePrice(text: String) {
        val limit = text.toLongOrNull()
        val guarded = settings.priceGuard && settings.stopOnCheckout && timeLeft() > 0
        refusedPrice = limit?.takeIf { guarded && store.seen.refuses(it) }
        update { it.copy(maxPrice = if (refusedPrice == null) limit else null) }
    }

    private fun readTime() {
        val (h, m, s, ms) = timeFields.map { it.text.toString().toIntOrNull() ?: 0 }
        timeFields[0].markValid(h < 24)
        timeFields[1].markValid(m < 60)
        timeFields[2].markValid(s < 60)
        if (h >= 24 || m >= 60 || s >= 60) return
        val time = LocalTime.of(h, m, s, ms * NANOS_PER_MS.toInt())
        update { it.copy(startAt = it.startAt.toLocalDate().atTime(time)) }
    }

    private fun EditText.markValid(ok: Boolean) = setTextColor(ui.color(if (ok) R.color.ink else R.color.danger))

    private fun nowWib(): LocalDateTime =
        SyncManager.serverNow()?.let { Schedule.fromEpochNanos(it) } ?: LocalDateTime.now(Schedule.WIB)

    private fun pickDate() {
        val d = settings.startAt.toLocalDate().coerceAtLeast(nowWib().toLocalDate())
        DatePickerDialog(this, { _, y, m, day ->
            update { it.copy(startAt = LocalDateTime.of(y, m + 1, day, 0, 0).toLocalDate().atTime(it.startAt.toLocalTime())) }
            fillFields()
        }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
            datePicker.minDate = System.currentTimeMillis() - 1000
        }.show()
    }

    /** Pindah mode sekaligus menyesuaikan jam: 12:00:00.000 <-> 11:59:59.858. */
    private fun pickMode(auto: Boolean) {
        if (settings.autoLead == auto) return
        update {
            val exact = it.startAt.nano == 0
            it.copy(
                autoLead = auto,
                startAt = when {
                    auto -> Schedule.nextWholeSecond(it.startAt)
                    exact -> it.startAt.minusNanos(MANUAL_LEAD_MS * NANOS_PER_MS)
                    else -> it.startAt
                },
            )
        }
        fillFields()
    }

    private fun copyReport() {
        val parts = listOfNotNull(DeviceInfo.describe(this) + "\n${syncText()}", "Setelan: $settings", "${store.seen}", store.lastCheck)
        val report = (parts + RunHistory(this).all()).joinToString("\n\n")
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Laporan Klik Otomatis", report))
        Toast.makeText(this, "Laporan disalin. Tempel di chat.", Toast.LENGTH_SHORT).show()
    }

    /** Sesi 12.00 menjadi 11:59:59.858, atau persis 12:00:00.000 dalam mode otomatis. */
    private fun pickSession(hour: Int) {
        val time = if (settings.autoLead) {
            LocalTime.of(hour, 0)
        } else {
            val ms = settings.startAt.nano / NANOS_PER_MS.toInt()
            LocalTime.of((hour + 23) % 24, 59, 59, (if (ms >= 500) ms else 858) * NANOS_PER_MS.toInt())
        }
        update { it.copy(startAt = Schedule.next(nowWib(), time)) }
        fillFields()
    }

    private fun openPanel() {
        val service = ClickerService.instance
        if (service == null) {
            openSystem(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        service.panel.show()
        val shopee = packageManager.getLaunchIntentForPackage(SHOPEE_PACKAGE)
        if (shopee != null) startActivity(shopee) else moveTaskToBack(true)
    }

    private fun openSystem(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Setelan ini tidak tersedia. Buka lewat Setelan HP.", Toast.LENGTH_LONG).show()
        }
    }

    // ---- Tampilan ----

    private fun fillFields() {
        filling = true
        val t = settings.startAt
        listOf(t.hour, t.minute, t.second, t.nano / NANOS_PER_MS.toInt()).forEachIndexed { i, v ->
            timeFields[i].setText(if (i == 3) "%03d".format(v) else "%02d".format(v))
            timeFields[i].markValid(true)
        }
        gapField.setText(settings.gapMs.toString())
        durationSwitch.isChecked = settings.stopAfterMs != null
        durationField.setText((store.durationMs / 1000.0).let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() })
        clicksSwitch.isChecked = settings.stopAfterClicks != null
        clicksField.setText(store.clickLimit.toString())
        checkoutSwitch.isChecked = settings.stopOnCheckout
        val words = if (settings.checkoutStage == CheckoutStage.PAGE_OPENED) settings.pageKeywords else settings.orderKeywords
        keywordField.setText(words.joinToString("\n"))
        buyField.setText(settings.buyKeywords.joinToString("\n"))
        priceSwitch.isChecked = settings.priceGuard
        priceField.setText((settings.maxPrice ?: refusedPrice)?.toString().orEmpty())
        store.notice.let {
            noticeText.text = it.orEmpty()
            noticeCard.visibility = if (it == null) View.GONE else View.VISIBLE
        }
        filling = false
        renderChoices()
    }

    private fun renderChoices() {
        dateButton.text = DATE_LABEL.format(settings.startAt)
        modeChips.forEach { (auto, chip) -> ui.styleChip(chip, settings.autoLead == auto) }
        modeInfo.text = if (settings.autoLead) {
            "Isi jam mulainya persis, misalnya 12:00:00.000. Klik dimajukan setengah ping supaya permintaan tiba di " +
                "server tepat pada jamnya."
        } else {
            "Klik pertama mendarat persis di waktu ini, misalnya 11:59:59.858. Klik sebelum jam mulai bisa membuka " +
                "halaman beli dengan harga normal."
        }
        gapChips.forEach { (ms, chip) -> ui.styleChip(chip, settings.gapMs == ms) }
        gapInfo.text = if (settings.gapMs in ClickSettings.GAP_RANGE) {
            "ms sekali klik\n${settings.clicksPerSecond.oneDecimal()} klik per detik"
        } else {
            "ms sekali klik"
        }
        stageChips.forEach { (stage, chip) -> ui.styleChip(chip, settings.checkoutStage == stage) }
        checkoutOptions.visibility = if (settings.stopOnCheckout) View.VISIBLE else View.GONE
        val pageStage = settings.checkoutStage == CheckoutStage.PAGE_OPENED
        stageInfo.setTextColor(ui.color(if (pageStage) R.color.muted else R.color.warn))
        stageInfo.text = if (pageStage) {
            "Berhenti begitu halaman checkout muncul. Anda sendiri yang menekan Buat Pesanan."
        } else {
            "Klik terus berjalan di halaman checkout dan bisa menekan Buat Pesanan. Itu pembelian sungguhan."
        }
        variantChips.forEach { (yes, chip) -> ui.styleChip(chip, settings.hasVariants == yes) }
        variantInfo.text = when (settings.hasVariants) {
            null -> "Wajib dipilih, karena menentukan ketukan pembuka."
            true ->
                "Ketukan pembuka menyala: satu ketukan ${ClickSettings.OPENER_MS} ms lebih awal supaya lembar varian sudah " +
                    "terbuka. Pilih variannya dulu, karena aplikasi ini hanya mengetuk tombol beli."
            false -> "Ketukan pembuka mati. Tanpa varian, ketukan itu membuka checkout sebelum sesi mulai dan sesinya terlewat."
        }
        val seen = store.seen
        seenInfo.text = when {
            seen.normal == null -> "Harga sekarang: belum dibaca"
            seen.total == null -> "Harga sekarang: ${PriceRules.format(seen.normal!!)}, belum termasuk ongkir"
            else -> "Harga sekarang: " + listOfNotNull(seen.product, seen.total).joinToString(", total checkout ") { PriceRules.format(it) }
        }
        sessionButton.text = seen.session?.let { "Isi harga sesi ${PriceRules.format(it)}" }
        sessionButton.visibility = if (seen.session == null) View.GONE else View.VISIBLE
        seenActions.visibility = if (seen == SeenPrices()) View.GONE else View.VISIBLE
        val limit = settings.maxPrice
        val refused = refusedPrice
        priceInfo.setTextColor(ui.color(if (refused != null) R.color.danger else if (settings.priceGuard) R.color.muted else R.color.warn))
        priceInfo.text = when {
            refused != null -> "Tidak disimpan. ${seen.refusal(refused).orEmpty()}"
            !settings.priceGuard -> "Penjaga harga mati. Harga normal tidak akan ditandai."
            limit == null ->
                "Isi harga flash sale ditambah ongkir. Harga sekarang masih harga normal, jadi batasnya harus di bawah itu. " +
                    "Supaya diperiksa otomatis, buka produknya di Shopee dan ketuk Cek teks di panel."
            limit == seen.session -> "${PriceRules.format(limit)} baru harga barangnya. Tambahkan ongkir dan biaya layanan."
            pageStage -> "${PriceRules.format(limit)}. Kalau total di halaman checkout melewati batas ini, panel berubah merah."
            else -> "${PriceRules.format(limit)}. Buat Pesanan hanya ditekan kalau totalnya terbaca dan tidak melewati batas ini."
        }
        renderSchedule()
    }

    private fun renderClock() {
        val time = SyncManager.current
        val now = androidClock.now()
        syncButton.isEnabled = !SyncManager.running
        syncButton.alpha = if (SyncManager.running) 0.5f else 1f
        clock.text = if (time == null) "--:--:--.---" else Schedule.formatClock(time.serverNanos(now))
        clockInfo.text = buildString {
            append(syncText())
            if (time == null) return@buildString
            append(
                when (time.source) {
                    TimeSource.SHOPEE_AND_NTP -> " Sumber: Shopee, dicek dengan NTP."
                    TimeSource.SHOPEE_ONLY -> " Sumber: Shopee."
                    TimeSource.SHOPEE_DIFFERS_FROM_NTP -> " Sumber: Shopee (berbeda dari NTP)."
                    TimeSource.NTP_ONLY -> " Sumber: NTP. Server Shopee tidak terjangkau."
                },
            )
            val phoneAhead = System.currentTimeMillis() - time.serverNanos(now) / NANOS_PER_MS
            val word = if (phoneAhead >= 0) "lebih cepat" else "lebih lambat"
            append("\nJam HP $word ${abs(phoneAhead)} ms.")
            time.shopeeRttNanos?.let { append(" Ping Shopee ${it / NANOS_PER_MS} ms.") }
        }
    }

    private fun timeLeft(): Long =
        Schedule.toEpochNanos(settings.startAt) - (SyncManager.serverNow() ?: (System.currentTimeMillis() * NANOS_PER_MS))

    private fun renderSchedule() {
        val left = timeLeft()
        val past = left <= 0
        scheduleInfo.setTextColor(ui.color(if (past) R.color.danger else R.color.ink))
        scheduleInfo.text = "${Schedule.format(settings.startAt)}\n" +
            if (past) "Sudah lewat. Pilih waktu lain." else "${Schedule.formatRemaining(left)} lagi"

        val ready = ClickerService.instance != null
        val problem = settings.problem() ?: when {
            settings.autoLead && settings.startAt.nano != 0 && left > NANOS_PER_SEC ->
                "Mode Jam flash sale: isi jam mulainya persis (.000)."
            else -> null
        }
        problemText.text = problem.orEmpty()
        problemText.visibility = if (problem == null) View.GONE else View.VISIBLE
        openButton.text = if (ready) "Buka panel di Shopee" else "Aktifkan layanan aksesibilitas"
        if (accessibilityRow.visibility == View.VISIBLE && ready) renderSetup()
    }

    private fun renderSetup() {
        val serviceReady = ClickerService.instance != null
        val batteryReady = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        accessibilityRow.visibility = if (serviceReady) View.GONE else View.VISIBLE
        batteryRow.visibility = if (batteryReady) View.GONE else View.VISIBLE
        val notificationReady = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        notificationRow.visibility = if (notificationReady) View.GONE else View.VISIBLE
        checkRow.visibility = if (store.checkoutChecked || !serviceReady) View.GONE else View.VISIBLE
        setupCard.visibility = if (serviceReady && batteryReady && notificationReady && store.checkoutChecked) View.GONE else View.VISIBLE
    }

    private fun renderHistory() {
        val history = RunHistory(this)
        val alarm = history.alarm
        alarmCard.visibility = if (alarm == null) View.GONE else View.VISIBLE
        if (alarm != null) {
            // Baris pertama adalah jadwalnya; peringatannya sendiri mulai di baris kedua.
            val lines = alarm.split('\n', limit = 3)
            alarmTitle.text = lines.getOrElse(1) { "" }
            alarmText.text = lines.getOrElse(2) { "" } + "\nJadwal: ${lines[0]}"
        }
        val entries = history.all()
        historyCard.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        historyList.removeAllViews()
        entries.forEach { entry ->
            historyList.addView(ui.text(entry.substringBefore('\n'), 15f, bold = true))
            val detail = ui.text(entry.substringAfter('\n'), 14f, ui.color(R.color.muted))
            if (history.isAlarm(entry)) {
                detail.setTextColor(ui.color(R.color.panel_ink))
                detail.background = ui.rounded(ui.color(R.color.panel_stop), 10)
                detail.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            }
            historyList.addView(detail, full())
            historyList.addView(ui.space(12))
        }
    }

    companion object {
        const val SHOPEE_PACKAGE = "com.shopee.id"
        private const val MANUAL_LEAD_MS = 142
        private val SESSIONS = listOf(0, 12, 18, 21)
        private val DATE_LABEL = DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu", ID_LOCALE)
    }
}
