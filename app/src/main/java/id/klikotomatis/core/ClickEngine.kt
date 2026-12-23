package id.klikotomatis.core

enum class StopReason {
    DURATION, CLICK_LIMIT, CHECKED_OUT, LEFT_APP, USER_STOP, TOUCH_CONFLICT, SCREEN_OFF, SCREEN_ROTATED, GESTURE_FAILED,
    HARD_LIMIT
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

    /** Ketukan ditahan sampai waktu ini, dipakai saat halaman sedang berpindah. */
    @Volatile
    var holdUntilNanos: Long = Long.MIN_VALUE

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
)

data class EngineResult(
    val reason: StopReason,
    val clicks: Int,
    val cancelled: Int,
    /** Waktu kirim tiap ketukan (monotonic). */
    val dispatchedAt: LongArray,
    val endedAtNanos: Long,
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

        waiter.waitUntil(plan.fireAtNanos, FIRST_TAP_SPIN) { signals.stop == null }

        var slot = plan.fireAtNanos
        var reason = stopReason()
        while (reason == null) {
            if (signals.holdUntilNanos > clock.now()) {
                waiter.waitUntil(endAt) { signals.stop == null && signals.holdUntilNanos > clock.now() }
                reason = stopReason()
                continue
            }
            times[taps++] = clock.now()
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
            // Ketukan yang terlambat menggeser jadwal, tidak "dikejar" dengan rentetan rapat.
            slot = maxOf(slot + plan.gapNanos, clock.now())
            reason = stopReason()
            if (reason == null) {
                waiter.waitUntil(minOf(slot, endAt)) { signals.stop == null }
                reason = stopReason()
            }
        }
        return EngineResult(reason, clicks, cancelled, times.copyOf(taps), clock.now())
    }

    companion object {
        const val HARD_MAX_TAPS = 1500
        const val HARD_MAX_NANOS = 30 * NANOS_PER_SEC
        private const val FIRST_TAP_SPIN = 40 * NANOS_PER_MS
        private const val MAX_STREAK = 5
    }
}
