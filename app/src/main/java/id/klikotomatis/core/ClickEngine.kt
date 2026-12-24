package id.klikotomatis.core

enum class StopReason {
    DURATION, CLICK_LIMIT, CHECKED_OUT, LEFT_APP, USER_STOP, TOUCH_CONFLICT, SCREEN_OFF, SCREEN_ROTATED, GESTURE_FAILED,
    HARD_LIMIT, PRICE_TOO_HIGH, SCREEN_UNREADABLE, BLOCKED_PAGE, SERVICE_STOPPED
}

enum class TapResult { COMPLETED, CANCELLED, REJECTED, TIMEOUT }

fun interface Tapper {
    /** Kirim satu ketukan dan tunggu sampai jari "diangkat". */
    fun tap(): TapResult
}

/** Diisi dari thread lain (pemantau layar, tombol STOP), dibaca mesin klik sebelum setiap ketukan. */
class RunSignals {
    @Volatile
    var stop: StopReason? = null
        private set

    @Volatile
    var clicks: Int = 0

    @Synchronized
    fun requestStop(reason: StopReason) {
        if (stop == null) stop = reason
    }
}

data class RunPlan(
    /** Waktu monotonic untuk mengirim ketukan pertama. */
    val fireAtNanos: Long,
    val gapNanos: Long,
    val stopAfterNanos: Long?,
    val stopAfterClicks: Int?,
    /** Waktu ketukan pembuka; tidak dihitung sebagai klik. */
    val openerAtNanos: Long? = null,
)

data class EngineResult(
    val reason: StopReason,
    val clicks: Int,
    val cancelled: Int,
    /** Waktu kirim tiap ketukan (monotonic). */
    val dispatchedAt: LongArray,
    val endedAtNanos: Long,
    val openerSent: Boolean = false,
    /** Yang menahan klik pertama tepat di waktu mulai, atau null kalau langsung terkirim. */
    val firstHeldBy: Refusal? = null,
    /** Penahanan terlama selama run, dihitung sejak ketukan berikutnya seharusnya terkirim. */
    val longestHoldNanos: Long = 0,
    val longestHoldBy: Refusal? = null,
) {
    val firstDispatchNanos: Long? get() = dispatchedAt.firstOrNull()
    val averageGapNanos: Long?
        get() = if (dispatchedAt.size < 2) null else (dispatchedAt.last() - dispatchedAt.first()) / (dispatchedAt.size - 1)
}

/**
 * Mengetuk pada jadwal tetap (`mulai + n * jeda`) sampai salah satu aturan berhenti terpenuhi.
 *
 * Satu gesture = satu ketukan. Beberapa ketukan memang bisa digabung dalam satu gesture, tapi gabungan
 * itu tidak bisa ditarik kembali: saat checkout terdeteksi, sisa ketukannya tetap mendarat, dan di
 * halaman checkout tombol "Buat Pesanan" bisa berada di titik yang sama.
 */
class ClickEngine(
    private val clock: MonoClock,
    private val waiter: PreciseWaiter,
    private val tapper: Tapper,
    private val signals: RunSignals,
    private val guard: ScreenGuard,
) {
    fun run(plan: RunPlan): EngineResult {
        val times = LongArray(HARD_MAX_TAPS)
        var taps = 0
        var clicks = 0
        var cancelled = 0
        var cancelStreak = 0
        var rejectStreak = 0
        val endAt = plan.fireAtNanos + (plan.stopAfterNanos ?: HARD_MAX_NANOS).coerceAtMost(HARD_MAX_NANOS)
        val endReason = if (plan.stopAfterNanos != null) StopReason.DURATION else StopReason.HARD_LIMIT

        fun stopReason(): StopReason? = signals.stop ?: when {
            plan.stopAfterClicks != null && clicks >= plan.stopAfterClicks -> StopReason.CLICK_LIMIT
            clock.now() >= endAt -> endReason
            cancelStreak >= MAX_STREAK -> StopReason.TOUCH_CONFLICT
            rejectStreak >= MAX_STREAK -> StopReason.GESTURE_FAILED
            taps >= HARD_MAX_TAPS -> StopReason.HARD_LIMIT
            else -> null
        }

        var openerSent = false
        if (plan.openerAtNanos != null) {
            guard.quietFrom = plan.fireAtNanos - QUIET_BEFORE
            waiter.waitUntil(plan.openerAtNanos, FIRST_TAP_SPIN) { signals.stop == null }
            if (signals.stop == null && guard.mayTap(clock.now())) {
                openerSent = tapper.tap() != TapResult.REJECTED
                guard.tapDone(clock.now())
            }
        }
        waiter.waitUntil(plan.fireAtNanos, FIRST_TAP_SPIN) { signals.stop == null }

        var slot = plan.fireAtNanos
        var reason = stopReason()
        var firstHeldBy: Refusal? = null
        var heldSince = 0L
        var longestHold = 0L
        var longestHoldBy: Refusal? = null
        while (reason == null) {
            val refusal = guard.refusal(clock.now())
            if (refusal != null) {
                if (taps == 0 && firstHeldBy == null) firstHeldBy = refusal
                val now = clock.now()
                if (heldSince == 0L) heldSince = now
                if (now - heldSince > longestHold) {
                    longestHold = now - heldSince
                    longestHoldBy = refusal
                }
                waiter.waitUntil(minOf(clock.now() + NANOS_PER_MS, endAt)) { signals.stop == null }
                reason = stopReason()
                continue
            }
            heldSince = 0L
            val sent = clock.now()
            times[taps++] = sent
            when (tapper.tap()) {
                // TIMEOUT dihitung sebagai klik: lebih baik kurang satu daripada kelebihan.
                TapResult.COMPLETED, TapResult.TIMEOUT -> {
                    clicks++
                    signals.clicks = clicks
                    cancelStreak = 0
                    rejectStreak = 0
                }
                TapResult.CANCELLED -> {
                    cancelled++
                    cancelStreak++
                }
                TapResult.REJECTED -> rejectStreak++
            }
            guard.tapDone(clock.now())
            // Ketukan yang terlambat menggeser jadwal, tidak "dikejar" dengan rentetan rapat.
            val base = if (sent - slot > MAX_SLIP) sent else slot
            slot = maxOf(base + plan.gapNanos, clock.now())
            reason = stopReason()
            if (reason == null) {
                waiter.waitUntil(minOf(slot, endAt)) { signals.stop == null }
                reason = stopReason()
            }
        }
        return EngineResult(reason, clicks, cancelled, times.copyOf(taps), clock.now(), openerSent, firstHeldBy, longestHold, longestHoldBy)
    }

    companion object {
        const val HARD_MAX_TAPS = 1500
        const val HARD_MAX_NANOS = 30 * NANOS_PER_SEC

        /**
         * Sejauh ini sebelum klik pertama thread sudah berputar aktif. Thread yang tidur bisa telat
         * dibangunkan lebih dari 100 ms saat sistem sibuk, dan inti CPU perlu waktu untuk naik frekuensi.
         */
        private const val FIRST_TAP_SPIN = 400 * NANOS_PER_MS
        private const val QUIET_BEFORE = 100 * NANOS_PER_MS
        private const val MAX_SLIP = 3 * NANOS_PER_MS
        private const val MAX_STREAK = 5
    }
}
