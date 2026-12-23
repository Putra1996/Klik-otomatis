package id.klikotomatis

import android.content.Context
import android.graphics.PointF
import id.klikotomatis.core.CheckoutRules
import id.klikotomatis.core.CheckoutStage
import id.klikotomatis.core.ClickSettings
import id.klikotomatis.core.Schedule
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeParseException

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("setelan", Context.MODE_PRIVATE)

    /** Nilai batas tetap disimpan walau sakelarnya mati, supaya tidak hilang saat dinyalakan lagi. */
    var durationMs: Long
        get() = prefs.getLong("durasi", 5_000)
        set(v) = prefs.edit().putLong("durasi", v).apply()
    var clickLimit: Int
        get() = prefs.getInt("jumlah", 100)
        set(v) = prefs.edit().putInt("jumlah", v).apply()

    var maxPrice: Long
        get() = prefs.getLong("harga_maks", 100_000)
        set(v) = prefs.edit().putLong("harga_maks", v).apply()

    /** Kata kunci checkout pernah terbukti terbaca di Shopee di HP ini. */
    var checkoutChecked: Boolean
        get() = prefs.getBoolean("checkout_terbaca", false)
        set(v) = prefs.edit().putBoolean("checkout_terbaca", v).apply()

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
            openerMs = if (prefs.getBoolean("pembuka", false)) ClickSettings.DEFAULT_OPENER_MS else null,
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
            maxPrice = if (prefs.getBoolean("pakai_harga", false)) maxPrice else null,
        )
    }

    fun save(s: ClickSettings) {
        prefs.edit()
            .putString("mulai", Schedule.format(s.startAt))
            .putBoolean("lead_otomatis", s.autoLead)
            .putBoolean("pembuka", s.openerMs != null)
            .putInt("jeda", s.gapMs)
            .putBoolean("pakai_durasi", s.stopAfterMs != null)
            .putBoolean("pakai_jumlah", s.stopAfterClicks != null)
            .putBoolean("pakai_checkout", s.stopOnCheckout)
            .putBoolean("sampai_pesanan", s.checkoutStage == CheckoutStage.ORDER_PLACED)
            .putString("kata_halaman", s.pageKeywords.joinToString("\n"))
            .putString("kata_pesanan", s.orderKeywords.joinToString("\n"))
            .putString("kata_beli", s.buyKeywords.joinToString("\n"))
            .putBoolean("pakai_harga", s.maxPrice != null)
            .apply()
        s.stopAfterMs?.let { durationMs = it }
        s.stopAfterClicks?.let { clickLimit = it }
        s.maxPrice?.let { maxPrice = it }
    }

    private fun keywords(key: String, default: List<String>) =
        prefs.getString(key, null)?.let { CheckoutRules.parseKeywords(it) } ?: default

    private companion object {
        val DEFAULT_TIME: LocalTime = LocalTime.NOON
    }
}
