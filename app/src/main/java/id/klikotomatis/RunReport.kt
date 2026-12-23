package id.klikotomatis

import android.content.Context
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
    /** Saat berakhir, ketukan sedang ditahan karena halaman sudah berganti tanpa tombol beli. */
    val pausedOnNewPage: Boolean = false,
) {
    fun reasonText(): String = when (reason) {
        StopReason.DURATION ->
            if (pausedOnNewPage) "batas durasi. Klik ditahan karena halaman berganti dan tombol beli tidak ada di titik klik" else "batas durasi"
        StopReason.CLICK_LIMIT -> "jumlah klik tercapai"
        StopReason.CHECKED_OUT -> "checkout terdeteksi (\"$detail\")"
        StopReason.LEFT_APP -> "pindah ke aplikasi lain ($detail)"
        StopReason.USER_STOP -> "Anda hentikan"
        StopReason.TOUCH_CONFLICT -> "layar disentuh jari"
        StopReason.SCREEN_OFF -> "layar mati"
        StopReason.SCREEN_ROTATED -> "layar berputar"
        StopReason.GESTURE_FAILED -> "sistem menolak sentuhan. Matikan lalu nyalakan lagi layanan aksesibilitas"
        StopReason.HARD_LIMIT -> "batas pengaman 30 detik"
    }

    fun shortText(): String = "$clicks klik. Berhenti: ${reasonText()}."

    fun fullText(): String = buildString {
        append(shortText())
        firstClickErrorMs?.let { append("\nKlik pertama dikirim ${it.signedMs()} dari jadwal") }
        averageGapMs?.let { append("\nJeda rata-rata ${it.oneDecimal()} ms") }
        append("\nLatensi sentuhan ${latencyMs.oneDecimal()} ms")
        clockErrorMs?.let { append(", jam server ±${it.oneDecimal()} ms") }
        probeMs?.let { append("\nPemeriksaan layar ${it.oneDecimal()} ms") }
        if (cancelled > 0) append("\n$cancelled ketukan batal karena layar disentuh")
    }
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
