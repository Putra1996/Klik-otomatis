package id.klikotomatis

import android.content.Context
import id.klikotomatis.core.Hold
import id.klikotomatis.core.PriceRules
import id.klikotomatis.core.Refusal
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
    /** Berhenti di halaman checkout, dan "Buat Pesanan" belum ditekan. */
    val atCheckoutPage: Boolean = false,
) {
    /** Harga di halaman checkout melewati batas pengguna. */
    val tooExpensive: Boolean
        get() = reason == StopReason.PRICE_TOO_HIGH || atCheckoutPage && maxPrice != null && total != null && total > maxPrice

    private fun priceText(): String? {
        val sum = total?.let { PriceRules.format(it) }
        val limit = maxPrice?.let { PriceRules.format(it) }
        return when {
            tooExpensive -> "JANGAN BELI: total $sum melewati batas $limit."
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
        StopReason.PRICE_TOO_HIGH -> "harga melewati batas. Buat Pesanan tidak ditekan"
    }

    fun shortText(): String = buildString {
        priceText()?.let { append(it).append('\n') }
        append("$clicks klik. Berhenti: ${reasonText()}.")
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
        append("\nLatensi sentuhan ${latencyMs.oneDecimal()} ms")
        clockErrorMs?.let { append(", jam server ±${it.oneDecimal()} ms") }
        probeMs?.let { append("\nPemeriksaan layar ${it.oneDecimal()} ms") }
        if (cancelled > 0) append("\n$cancelled ketukan batal karena layar disentuh")
    }
}

fun Hold.text(): String = when (this) {
    Hold.SALE_NOT_STARTED -> "tombolnya masih \"Ingatkan Saya\""
    Hold.NO_BUY_BUTTON -> "tombol beli tidak terlihat di halaman ini"
    Hold.PRICE_UNKNOWN -> "total harga belum terbaca"
    Hold.PRICE_TOO_HIGH -> "total harga melewati batas"
}

fun Refusal.text(): String = when (this) {
    Refusal.NO_TARGET -> "tombol beli belum terlihat"
    Refusal.PAGE_SETTLING -> "halaman baru saja berganti"
    Refusal.APP_STALLED -> "aplikasinya tidak menjawab"
    Refusal.NOT_CHECKED_YET -> "layar belum selesai diperiksa ulang"
}

/** Riwayat beberapa run terakhir, disimpan sebagai teks di HP saja. */
class RunHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("riwayat", Context.MODE_PRIVATE)

    fun all(): List<String> = prefs.getString("isi", "").orEmpty().split(SEPARATOR).filter { it.isNotBlank() }

    fun add(report: RunReport) {
        val entries = listOf("${report.title}\n${report.fullText()}") + all()
        prefs.edit().putString("isi", entries.take(MAX).joinToString(SEPARATOR)).apply()
    }

    fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val SEPARATOR = "\u001E"
        const val MAX = 10
    }
}
