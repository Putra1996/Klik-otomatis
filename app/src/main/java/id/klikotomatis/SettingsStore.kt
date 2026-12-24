package id.klikotomatis

import android.content.Context
import android.graphics.PointF
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.CheckoutStage
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.SeenPrices
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeParseException

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("setelan", Context.MODE_PRIVATE)

    init {
        if (prefs.getInt("versi", 1) < VERSION) upgrade()
    }

    /** Pemberitahuan sekali saja tentang setelan lama yang disesuaikan, atau null. */
    var notice: String?
        get() = prefs.getString("kabar", null)
        set(v) = prefs.edit().putString("kabar", v).apply()

    /**
     * Setelan yang tersimpan mengalahkan nilai bawaan, jadi tanpa langkah ini pengguna versi lama tetap
     * tanpa penjaga harga. Dijalankan sekali; sesudahnya pilihan pengguna tidak diubah lagi.
     */
    private fun upgrade() {
        val e = prefs.edit().putInt("versi", VERSION)
        if (prefs.all.isNotEmpty()) {
            val news = ArrayList<String>()
            if (!prefs.getBoolean("pakai_harga", false)) {
                e.putBoolean("pakai_harga", true).remove("harga_maks")
                news += "Penjaga harga sekarang menyala. Isi batasnya di bagian Berhenti otomatis."
            } else if (prefs.getLong("harga_maks", OLD_DEFAULT_PRICE) == OLD_DEFAULT_PRICE) {
                // Angka bawaan lama, belum tentu pilihan pengguna.
                e.remove("harga_maks")
                news += "Isi ulang harga maksimum di bagian Berhenti otomatis."
            }
            if (prefs.getBoolean("pembuka", false)) e.putBoolean("varian", true)
            val start = prefs.getString("mulai", null)?.let { runCatching { Schedule.parse(it) }.getOrNull() }
            if (start != null && !prefs.getBoolean("lead_otomatis", false) && start.nano >= 500 * NANOS_PER_MS) {
                val sale = Schedule.nextWholeSecond(start)
                e.putBoolean("lead_otomatis", true).putString("mulai", Schedule.format(sale))
                news += "Jadwal ${Schedule.formatTime(start)} menjadi ${Schedule.formatTime(sale)}. Klik dimajukan otomatis " +
                    "setengah ping. Kalau tetap mau waktu lama, pilih Waktu klik manual."
            }
            if (news.isNotEmpty()) e.putString("kabar", news.joinToString("\n"))
        }
        e.apply()
    }

    /** Nilai batas tetap disimpan walau sakelarnya mati, supaya tidak hilang saat dinyalakan lagi. */
    var durationMs: Long
        get() = prefs.getLong("durasi", 5_000)
        set(v) = prefs.edit().putLong("durasi", v).apply()
    var clickLimit: Int
        get() = prefs.getInt("jumlah", 100)
        set(v) = prefs.edit().putInt("jumlah", v).apply()

    /** Kata kunci checkout pernah terbukti terbaca di Shopee di HP ini. */
    var checkoutChecked: Boolean
        get() = prefs.getBoolean("checkout_terbaca", false)
        set(v) = prefs.edit().putBoolean("checkout_terbaca", v).apply()

    /** Hasil Cek teks terakhir, ikut di Salin laporan. */
    var lastCheck: String?
        get() = prefs.getString("cek_teks", null)
        set(v) = prefs.edit().putString("cek_teks", v).apply()

    /** Harga yang terakhir terbaca di Shopee. Kosong kalau sudah lama. */
    var seen: SeenPrices
        get() {
            fun read(key: String) = if (prefs.contains(key)) prefs.getLong(key, 0) else null
            return SeenPrices(read("lihat_harga"), read("lihat_total"), read("lihat_sesi"), prefs.getLong("lihat_waktu", 0))
                .freshAt(System.currentTimeMillis())
        }
        set(v) {
            val e = prefs.edit().putLong("lihat_waktu", v.atMillis)
            for ((key, price) in listOf("lihat_harga" to v.product, "lihat_total" to v.total, "lihat_sesi" to v.session)) {
                if (price == null) e.remove(key) else e.putLong(key, price)
            }
            e.apply()
        }

    var point: PointF?
        get() = if (prefs.contains("x")) PointF(prefs.getFloat("x", 0f), prefs.getFloat("y", 0f)) else null
        set(v) {
            if (v != null) prefs.edit().putFloat("x", v.x).putFloat("y", v.y).apply()
        }

    fun load(): ClickSettings {
        val fallback = Schedule.next(LocalDateTime.now(Schedule.WIB), DEFAULT_TIME)
        val startAt = try {
            prefs.getString("mulai", null)?.let { Schedule.parse(it) } ?: fallback
        } catch (_: DateTimeParseException) {
            fallback
        }
        return ClickSettings(
            startAt = startAt,
            autoLead = prefs.getBoolean("lead_otomatis", true),
            hasVariants = if (prefs.contains("varian")) prefs.getBoolean("varian", false) else null,
            gapMs = prefs.getInt("jeda", 40),
            stopAfterMs = if (prefs.getBoolean("pakai_durasi", true)) durationMs else null,
            stopAfterClicks = if (prefs.getBoolean("pakai_jumlah", false)) clickLimit else null,
            stopOnCheckout = prefs.getBoolean("pakai_checkout", true),
            checkoutStage = if (prefs.getBoolean("sampai_pesanan", false)) {
                CheckoutStage.ORDER_PLACED
            } else {
                CheckoutStage.PAGE_OPENED
            },
            pageKeywords = keywords("kata_halaman", CheckoutRules.PAGE_KEYWORDS),
            orderKeywords = keywords("kata_pesanan", CheckoutRules.ORDER_KEYWORDS),
            buyKeywords = keywords("kata_beli", CheckoutRules.BUY_KEYWORDS),
            maxPrice = if (prefs.contains("harga_maks")) prefs.getLong("harga_maks", 0) else null,
            priceGuard = prefs.getBoolean("pakai_harga", true),
        )
    }

    fun save(s: ClickSettings) {
        prefs.edit()
            .putString("mulai", Schedule.format(s.startAt))
            .putBoolean("lead_otomatis", s.autoLead)
            .putInt("jeda", s.gapMs)
            .putBoolean("pakai_durasi", s.stopAfterMs != null)
            .putBoolean("pakai_jumlah", s.stopAfterClicks != null)
            .putBoolean("pakai_checkout", s.stopOnCheckout)
            .putBoolean("sampai_pesanan", s.checkoutStage == CheckoutStage.ORDER_PLACED)
            .putString("kata_halaman", s.pageKeywords.joinToString("\n"))
            .putString("kata_pesanan", s.orderKeywords.joinToString("\n"))
            .putString("kata_beli", s.buyKeywords.joinToString("\n"))
            .putBoolean("pakai_harga", s.priceGuard)
            .apply {
                if (s.maxPrice == null) remove("harga_maks") else putLong("harga_maks", s.maxPrice)
                if (s.hasVariants == null) remove("varian") else putBoolean("varian", s.hasVariants)
            }
            .apply()
        s.stopAfterMs?.let { durationMs = it }
        s.stopAfterClicks?.let { clickLimit = it }
    }

    private fun keywords(key: String, default: List<String>) =
        prefs.getString(key, null)?.let { CheckoutRules.parseKeywords(it) } ?: default

    private companion object {
        val DEFAULT_TIME: LocalTime = LocalTime.NOON

        /** Dinaikkan hanya kalau setelan yang sudah tersimpan perlu disesuaikan. */
        const val VERSION = 2
        const val OLD_DEFAULT_PRICE = 100_000L
    }
}
