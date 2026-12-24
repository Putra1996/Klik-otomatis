package id.klikotomatis

import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import id.klikotomatis.core.BlindWatch
import id.klikotomatis.core.BlockerRules
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.CheckoutStage
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.Hold
import id.klikotomatis.core.HoldTimer
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.Pick
import id.klikotomatis.core.PriceRules
import id.klikotomatis.core.RunSignals
import id.klikotomatis.core.ScreenGuard
import id.klikotomatis.core.ScreenText
import id.klikotomatis.core.Spot
import id.klikotomatis.core.StopReason
import id.klikotomatis.core.TapTarget
import id.klikotomatis.core.TargetPicker
import java.util.concurrent.locks.LockSupport

/** Kondisi layar sebelum mulai, supaya kata kunci yang memang sudah ada tidak dianggap checkout. */
class Baseline(
    val packageName: String?,
    val windowId: Int,
    val alreadyVisible: Set<String>,
    /** Teks di titik klik, kalau terbaca. */
    val label: String?,
    val picker: TargetPicker,
)

/**
 * Memantau layar selama proses klik: kata kunci checkout, letak tombol beli, total harga, pindah
 * aplikasi, dan layar mati.
 *
 * Di halaman baru ketukan hanya dilanjutkan kalau tombol beli terlihat. "Tidak ada tanda checkout" saja
 * tidak cukup: halaman checkout yang sedang dimuat juga begitu, lalu "Buat Pesanan" muncul tepat saat
 * ketukan berikutnya mendarat. Pernah dicoba melanjutkan ke target terakhir setelah ditahan 400 ms: di
 * emulator, 15 dari 36 run menekan "Buat Pesanan". Jadi penahanan ini berlaku sampai batas durasi, kecuali
 * halamannya dikenali sebagai penghalang ([BlockerRules]).
 */
class ScreenWatcher(
    private val service: ClickerService,
    private val settings: ClickSettings,
    private val original: Spot,
    private val target: TapTarget,
    private val screenWidth: Int,
    private val signals: RunSignals,
    private val guard: ScreenGuard,
) {
    private val power = service.getSystemService(PowerManager::class.java)
    private val probeTimes = ArrayList<Long>()
    private val boxes = HashMap<ScreenText, ScreenText>()

    @Volatile
    private var active = false

    @Volatile
    private var windowChanges = 0

    @Volatile
    private var tapped = false
    private var thread: Thread? = null

    @Volatile
    private var baseline = Baseline(null, NO_WINDOW, emptySet(), null, TargetPicker(original, emptyList(), null, screenWidth))
    private var overLimitSince = 0L
    private var nextBlockerCheck = 0L
    private var lastTrace = 0L
    private val blind = BlindWatch()
    val holds = HoldTimer()

    /** Tombol yang dipilih saat ada beberapa tombol beli, atau null kalau tidak pernah ragu. */
    @Volatile
    var guessed: Spot? = null
        private set

    @Volatile
    var detail: String? = null
        private set

    /** Alasan ketukan sedang ditahan, atau null. */
    @Volatile
    var hold: Hold? = null
        private set

    /** Total yang terakhir terbaca di halaman checkout. */
    @Volatile
    var total: Long? = null
        private set

    /** Tombolnya belum boleh diketuk bahkan untuk ketukan pertama. */
    private val watchBeforeFirstTap: Boolean
        get() = guard.strict && (baseline.picker.startedOnReminder || priceGuarded && settings.pageKeywords.any { it in baseline.alreadyVisible })

    private val priceGuarded = settings.checkoutStage == CheckoutStage.ORDER_PLACED && settings.priceLimit != null

    /** Waktu terlama layar tidak terbaca di run ini. */
    val unreadableMs: Double get() = blind.longest / 1e6
    val unreadable: Boolean get() = blind.since != 0L

    fun heldAt(now: Long): Long = blind.since.let { if (it != 0L) now - it else holds.heldAt(now) }

    /** Dijalankan dua kali: yang pertama menghangatkan jalur aksesibilitas di aplikasi target. */
    fun captureBaseline(): Baseline {
        repeat(2) {
            val root = activeRoot()
            val label = root?.let { ScreenReader.labelAt(it, original) }
            val buttons = root?.let { ScreenReader.buttons(it, settings.tappableWords, boxes) }.orEmpty()
            val keywords = (settings.activeKeywords + settings.pageKeywords).distinct()
            baseline = Baseline(
                root?.packageName?.toString(),
                root?.windowId ?: NO_WINDOW,
                if (root == null) emptySet() else keywords.filter { ScreenReader.isVisible(root, it) }.toSet(),
                label,
                TargetPicker(original, buttons, label, screenWidth),
            )
        }
        return baseline
    }

    fun start() {
        active = true
        if (watchBeforeFirstTap) {
            guard.block()
            tapped = true
        }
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

    /** Totalnya bisa muncul belakangan daripada tombolnya, jadi dicoba sampai [timeoutMs]. */
    fun waitForTotal(timeoutMs: Long): Long? {
        val end = androidClock.now() + timeoutMs * NANOS_PER_MS
        do {
            activeRoot()?.let { PriceRules.findTotal(ScreenReader.allTexts(it)) }?.let {
                total = it
                return it
            }
            Thread.sleep(60)
        } while (androidClock.now() < end)
        return null
    }

    /**
     * Klik sudah berhenti di halaman checkout, tapi satu ketukan bisa terlanjur jalan. Kalau ketukan itu (atau
     * pengguna sendiri) menekan "Buat Pesanan", tanda pesanan berhasil muncul beberapa saat kemudian.
     */
    fun waitForOrder(timeoutMs: Long, stillWanted: () -> Boolean): Boolean {
        val end = androidClock.now() + timeoutMs * NANOS_PER_MS
        val signs = settings.orderKeywords - baseline.alreadyVisible
        while (androidClock.now() < end && stillWanted()) {
            val root = activeRoot()?.takeIf { baseline.packageName == null || it.packageName?.toString() == baseline.packageName }
            if (root != null && signs.any { ScreenReader.isVisible(root, it) }) return true
            Thread.sleep(150)
        }
        return false
    }

    /** Di Android 13+ akar layar bisa diambil tanpa ikut menyalin puluhan elemen di bawahnya. */
    private fun activeRoot(): AccessibilityNodeInfo? = try {
        when {
            service.pretendUnreadable -> null
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> service.getRootInActiveWindow(0)
            else -> service.rootInActiveWindow
        }
    } catch (_: RuntimeException) {
        null // layanannya sedang dimatikan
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
            if (guard.quietAt(started)) {
                LockSupport.parkNanos(20 * NANOS_PER_MS) // ketukan atau halaman baru membangunkannya lebih awal
                continue
            }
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
            val hit = root?.let { r -> watched.firstOrNull { ScreenReader.isVisible(r, it) } }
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
            if (root == null) {
                guard.probeFailed()
                if (guard.strict && blind.failed(androidClock.now())) {
                    signals.requestStop(StopReason.SCREEN_UNREADABLE)
                    return
                }
            } else {
                blind.readable()
                hold = if (guard.strict) aim(root, sameWindow = root.windowId == home) else null
                val held = holds.update(hold, androidClock.now())
                if (hold == Hold.NO_BUY_BUTTON && held >= HoldTimer.BLOCKED_AFTER) {
                    blocker(root)?.let {
                        detail = it
                        signals.requestStop(StopReason.BLOCKED_PAGE)
                        return
                    }
                }
                if (hold == Hold.PRICE_TOO_HIGH && overLimitFor(OVER_LIMIT_CONFIRM)) {
                    signals.requestStop(StopReason.PRICE_TOO_HIGH)
                    return
                }
                guard.probeEnded(clean = hold == null && changes == windowChanges, blocked = hold != null)
            }
            val took = androidClock.now() - started
            if (took > 100 * NANOS_PER_MS || started - lastTrace > 150 * NANOS_PER_MS) android.util.Log.i("JEJAK", "lambat: baca ${took / 1_000_000} ms, sejak bacaan lalu ${(started - lastTrace) / 1_000_000} ms, hold=$hold jendela=${root?.windowId}")
            lastTrace = androidClock.now()
            synchronized(probeTimes) { probeTimes += took }
            // Dibangunkan lebih awal oleh ketukan berikutnya atau halaman baru.
            LockSupport.parkNanos(maxOf(if (hold != null && root != null) POLL_HELD else POLL, took))
        }
    }

    /** Arahkan ketukan berikutnya. @return alasan menahan, atau null kalau boleh mengetuk. */
    private fun aim(root: AccessibilityNodeInfo, sameWindow: Boolean): Hold? {
        // Di halaman baru, teks yang sama dengan yang dipilih pengguna juga boleh, apa pun bunyinya.
        val label = baseline.label?.takeUnless { sameWindow || baseline.picker.startedOnReminder }
        val words = (settings.tappableWords + listOfNotNull(CheckoutRules.clean(label))).distinct()
        val buttons = ScreenReader.buttons(root, words, boxes)
        val reminder = sameWindow && baseline.picker.startedOnReminder && buttons.none { original in it }
        when (val pick = baseline.picker.pick(sameWindow, buttons, reminder)) {
            is Pick.Wait -> return pick.why
            is Pick.Tap -> target.spot = pick.spot
            is Pick.Unsure -> target.spot = decide(pick) ?: return Hold.MANY_BUY_BUTTONS
        }
        guard.orderNext = buttons.any { target.spot in it && CheckoutRules.isOrderButton(it.text, settings.pageKeywords) }
        if (!priceGuarded || buttons.none { CheckoutRules.isButton(it.text, settings.pageKeywords) }) return null
        val now = PriceRules.findTotal(ScreenReader.allTexts(root)) ?: return Hold.PRICE_UNKNOWN
        total = now
        if (now > settings.priceLimit!!) {
            if (overLimitSince == 0L) overLimitSince = androidClock.now()
            return Hold.PRICE_TOO_HIGH
        }
        overLimitSince = 0
        return null
    }

    /**
     * Beberapa tombol beli sekaligus: tahan sebentar, lalu pakai yang terdekat dengan target terakhir. Semua
     * pilihannya tombol beli yang terlihat, jadi ini bukan ketukan buta. Tidak berlaku kalau "Buat Pesanan"
     * juga boleh ditekan, karena produk yang salah bisa langsung terbeli.
     */
    private fun decide(pick: Pick.Unsure): Spot? {
        guessed?.let { g -> if (pick.options.any { g in it }) return g }
        if (settings.checkoutStage == CheckoutStage.ORDER_PLACED) return null
        if (holds.update(Hold.MANY_BUY_BUTTONS, androidClock.now()) < HoldTimer.DECIDE_AFTER) return null
        return pick.nearest(target.spot).center.also { guessed = it }
    }

    /** Membaca semua teks itu berat bagi aplikasi yang sedang memuat, jadi cukup sesekali. */
    private fun blocker(root: AccessibilityNodeInfo): String? {
        val now = androidClock.now()
        if (now < nextBlockerCheck) return null
        nextBlockerCheck = now + BLOCKER_EVERY
        // SEMENTARA: jejak
        val texts = ScreenReader.allTexts(root)
        val t1 = androidClock.now()
        val direct = root.findAccessibilityNodeInfosByText("Pemeriksaan Keamanan").orEmpty().map { it.isVisibleToUser }
        val t2 = androidClock.now()
        val kids = root.childCount
        val fresh = root.refresh()
        val again = ScreenReader.allTexts(root)
        val t3 = androidClock.now()
        android.util.Log.i("JEJAK", "blokir ditahan=${holds.heldAt(now) / 1_000_000} jendela=${root.windowId} anak=$kids->${root.childCount} cache=${texts.map { it.text }} (${(t1 - now) / 1000} us) langsung=$direct (${(t2 - t1) / 1000} us) segar=$fresh ${again.map { it.text }} (${(t3 - t2) / 1000} us)")
        return BlockerRules.find(texts)
    }

    /** Potongan harga bisa baru masuk sesaat setelah halaman tampil, jadi jangan menyerah di bacaan pertama. */
    private fun overLimitFor(nanos: Long) = overLimitSince != 0L && androidClock.now() - overLimitSince >= nanos

    companion object {
        private const val POLL = 40 * NANOS_PER_MS
        private const val POLL_HELD = 12 * NANOS_PER_MS
        private const val OVER_LIMIT_CONFIRM = 1_000 * NANOS_PER_MS
        private const val BLOCKER_EVERY = 200 * NANOS_PER_MS
        private const val NO_WINDOW = -1
    }
}
