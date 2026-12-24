package id.klikotomatis

import android.content.Context
import id.klikotomatis.core.Hold
import id.klikotomatis.core.PriceRules
import id.klikotomatis.core.Refusal
import id.klikotomatis.core.SeenPrices
import id.klikotomatis.core.ServerTime
import id.klikotomatis.core.StopReason
import java.util.Locale

val ID_LOCALE: Locale = Locale.forLanguageTag("id-ID")

fun Double.oneDecimal(): String = String.format(ID_LOCALE, "%.1f", this)
fun Double.signedMs(): String = String.format(ID_LOCALE, "%+.1f ms", this)

data class RunReport(
    /** Teks jadwal, atau "Mulai langsung". */
    val title: String,
    val clicks: Int,
    val cancelled: Int,
    val reason: StopReason,
    /** Kata kunci atau aplikasi yang memicu berhenti. */
    val detail: String?,
    /** Selisih waktu kirim klik pertama terhadap rencana; null kalau tidak dijadwalkan atau tidak ada klik. */
    val firstClickErrorMs: Double?,
    val averageGapMs: Double?,
    /** Jeda kirim sampai klik diterima, diukur di HP ini sesaat sebelum mulai. */
    val latencyMs: Double,
    val clockErrorMs: Double?,
    /** Lama satu pemeriksaan layar, yaitu waktu yang diambil dari aplikasi target. */
    val probeMs: Double? = null,
    /** Jam server yang dikunci untuk run ini. */
    val time: ServerTime? = null,
    /** Alasan ketukan sedang ditahan saat proses berakhir. */
    val hold: Hold? = null,
    val openerSent: Boolean = false,
    /** Yang menahan klik pertama tepat di waktu mulai. */
    val firstHeldBy: Refusal? = null,
    /** Total di halaman checkout, kalau terbaca. */
    val total: Long? = null,
    val maxPrice: Long? = null,
    /** Berhenti di halaman checkout, sebelum "Buat Pesanan" sengaja ditekan. */
    val atCheckoutPage: Boolean = false,
    /** Tanda pesanan berhasil terlihat di layar. */
    val ordered: Boolean = false,
    /** Selang terlama ketukan ditahan, dan alasannya. */
    val longestHoldMs: Long = 0,
    val longestHoldText: String? = null,
    /** Titik klik dipilih di antara beberapa tombol beli. */
    val guessed: Boolean = false,
    /** Waktu terlama layar tidak terbaca. */
    val unreadableMs: Double = 0.0,
) {
    /** Terputus karena gangguan, bukan karena aturan berhenti atau keputusan pengguna. */
    val failed: Boolean
        get() = when (reason) {
            StopReason.SCREEN_UNREADABLE, StopReason.SERVICE_STOPPED, StopReason.GESTURE_FAILED, StopReason.BLOCKED_PAGE -> true
            StopReason.DURATION, StopReason.HARD_LIMIT -> hold == Hold.NO_BUY_BUTTON
            else -> false
        }

    /** Harga di halaman checkout melewati batas pengguna. */
    val tooExpensive: Boolean
        get() = reason == StopReason.PRICE_TOO_HIGH || (atCheckoutPage || ordered) && maxPrice != null && total != null && total > maxPrice

    /** Perlu dilihat pengguna sekarang juga: panel merah, spanduk di layar utama, dan merah di Riwayat. */
    val alarm: Boolean get() = tooExpensive || ordered && maxPrice != null && total == null

    private fun priceText(): String? {
        val sum = total?.let { PriceRules.format(it) }
        val limit = maxPrice?.let { PriceRules.format(it) }
        return when {
            ordered && alarm -> "$ORDERED_ALARM\n" + if (sum == null) "Totalnya tidak terbaca." else "Total $sum melewati batas $limit."
            tooExpensive -> "$PRICE_ALARM: total $sum melewati batas $limit."
            ordered -> "Pesanan sudah dibuat." + if (sum == null) "" else " Total $sum."
            !atCheckoutPage -> null
            sum == null -> "Total tidak terbaca. Periksa harganya sendiri sebelum Buat Pesanan."
            limit != null -> "Total $sum, masih di bawah batas $limit."
            else -> "Total $sum. Periksa dulu sebelum Buat Pesanan."
        }
    }

    fun reasonText(): String = when (reason) {
        StopReason.DURATION ->
            hold?.let { "batas durasi. Klik ditahan karena ${it.text()}" } ?: "batas durasi"
        StopReason.CLICK_LIMIT -> "jumlah klik tercapai"
        StopReason.CHECKED_OUT -> "checkout terdeteksi (\"$detail\")"
        StopReason.LEFT_APP -> "pindah ke aplikasi lain ($detail)"
        StopReason.USER_STOP -> "Anda hentikan"
        StopReason.TOUCH_CONFLICT -> "layar disentuh jari"
        StopReason.SCREEN_OFF -> "layar mati"
        StopReason.SCREEN_ROTATED -> "layar berputar"
        StopReason.GESTURE_FAILED -> "sistem menolak sentuhan. Matikan lalu nyalakan lagi layanan aksesibilitas"
        StopReason.HARD_LIMIT -> "batas pengaman 30 detik"
        StopReason.SCREEN_UNREADABLE -> "layar tidak terbaca, jadi klik tidak diteruskan"
        StopReason.BLOCKED_PAGE -> "layar menampilkan \"$detail\". Selesaikan sendiri, lalu lanjutkan manual"
        StopReason.SERVICE_STOPPED -> "layanan aksesibilitas dimatikan. Nyalakan lagi di setelan HP"
        StopReason.PRICE_TOO_HIGH -> "harga melewati batas. Buat Pesanan tidak ditekan"
    }

    fun shortText(): String = buildString {
        priceText()?.let { append(it).append('\n') }
        if (failed) append("RUN GAGAL. ")
        append("$clicks klik. Berhenti: ${reasonText()}.")
        if (guessed) append(" Ada beberapa tombol beli, yang terdekat dipakai. Periksa produknya.")
        if (openerSent && clicks == 0 && atCheckoutPage) {
            append(" Halaman ini dibuka ketukan pembuka, sebelum jamnya. Harganya mungkin masih normal.")
        }
    }

    fun fullText(): String = buildString {
        append(shortText())
        firstClickErrorMs?.let {
            append("\nKlik pertama dikirim ${it.signedMs()} dari jadwal")
            if (firstHeldBy != null) append(", ditahan karena ${firstHeldBy.text()}")
        }
        averageGapMs?.let { append("\nJeda rata-rata ${it.oneDecimal()} ms") }
        if (longestHoldMs >= LONG_HOLD_MS && longestHoldText != null) {
            append("\nDitahan paling lama ${(longestHoldMs / 1000.0).oneDecimal()} detik karena $longestHoldText")
        }
        if (unreadableMs > 0) append("\nLayar sempat tidak terbaca ${unreadableMs.oneDecimal()} ms")
        append("\nLatensi sentuhan ${latencyMs.oneDecimal()} ms")
        clockErrorMs?.let { append(", jam server ±${it.oneDecimal()} ms") }
        probeMs?.let { append("\nPemeriksaan layar ${it.oneDecimal()} ms") }
        if (cancelled > 0) append("\n$cancelled ketukan batal karena layar disentuh")
    }

    private companion object {
        const val LONG_HOLD_MS = 400
    }
}

private const val ORDERED_ALARM = "PESANAN SUDAH DIBUAT — CEK HARGA"
private const val PRICE_ALARM = "JANGAN BELI"

/** @return kenapa [limit] ditolak, atau null kalau batasnya di bawah harga normal yang terbaca. */
fun SeenPrices.refusal(limit: Long): String? = normal?.takeIf { refuses(limit) }?.let {
    "Batas ${PriceRules.format(limit)} tidak di bawah " +
        (if (total != null) "total checkout" else "harga") + " sekarang (${PriceRules.format(it)}), jadi harga normal bisa lolos." +
        if (total == null) " Kalau selisihnya karena ongkir, buka checkout produk ini lalu ketuk Cek teks." else ""
}

fun Hold.text(): String = when (this) {
    Hold.SALE_NOT_STARTED -> "tombolnya masih \"Ingatkan Saya\""
    Hold.NO_BUY_BUTTON -> "tombol beli tidak terlihat di halaman ini"
    Hold.MANY_BUY_BUTTONS -> "ada beberapa tombol beli"
    Hold.PRICE_UNKNOWN -> "total harga belum terbaca"
    Hold.PRICE_TOO_HIGH -> "total harga melewati batas"
}

fun Refusal.text(): String = when (this) {
    Refusal.NO_TARGET -> "tombol beli belum terlihat"
    Refusal.UNREADABLE -> "layar tidak terbaca"
    Refusal.PAGE_SETTLING -> "halaman baru saja berganti"
    Refusal.APP_STALLED -> "aplikasinya tidak menjawab"
    Refusal.NOT_CHECKED_YET -> "layar belum selesai diperiksa ulang"
}

/** Riwayat beberapa run terakhir, disimpan sebagai teks di HP saja. */
class RunHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("riwayat", Context.MODE_PRIVATE)

    fun all(): List<String> = prefs.getString("isi", "").orEmpty().split(SEPARATOR).filter { it.isNotBlank() }

    /** Peringatan harga yang belum ditandai "sudah dicek", atau null. */
    var alarm: String?
        get() = prefs.getString("peringatan", null)
        set(v) = prefs.edit().putString("peringatan", v).apply()

    fun add(report: RunReport) {
        add(report.title, report.fullText())
        raise(report)
    }

    /** Kabar yang datang belakangan tentang run yang sudah tercatat. */
    fun replace(old: RunReport, new: RunReport) {
        val was = entry(old.title, old.fullText())
        save(all().map { if (it == was) entry(new.title, new.fullText()) else it })
        raise(new)
    }

    private fun raise(report: RunReport) {
        if (report.alarm) alarm = entry(report.title, report.shortText())
    }

    fun isAlarm(entry: String): Boolean = entry.substringAfter('\n').let { it.startsWith(ORDERED_ALARM) || it.startsWith(PRICE_ALARM) }

    private fun entry(title: String, text: String) = "$title\n$text"

    fun add(title: String, text: String) {
        save(listOf(entry(title, text)) + all())
    }

    private fun save(entries: List<String>) = prefs.edit().putString("isi", entries.take(MAX).joinToString(SEPARATOR)).apply()

    fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val SEPARATOR = "\u001E"
        const val MAX = 10
    }
}
