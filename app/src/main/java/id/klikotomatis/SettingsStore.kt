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
            autoLead = prefs.getBoolean("lead_otomatis", false),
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
            .apply()
        s.stopAfterMs?.let { durationMs = it }
        s.stopAfterClicks?.let { clickLimit = it }
    }

    private fun keywords(key: String, default: List<String>) =
        prefs.getString(key, null)?.let { CheckoutRules.parseKeywords(it) } ?: default

    private companion object {
        val DEFAULT_TIME: LocalTime = LocalTime.of(11, 59, 59, 858_000_000)
    }
}
