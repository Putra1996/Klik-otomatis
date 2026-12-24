package id.klikotomatis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import id.klikotomatis.core.Spot
import id.klikotomatis.core.TapResult
import id.klikotomatis.core.TapTarget
import id.klikotomatis.core.Tapper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Satu ketukan lewat `dispatchGesture`. Dipanggil dari thread klik, bukan thread utama. */
class GestureTapper(
    private val service: AccessibilityService,
    private val target: TapTarget,
    private val touchMs: Long,
) : Tapper {
    private var spot = target.spot
    private var gesture = gestureAt(spot)

    private fun gestureAt(s: Spot): GestureDescription = GestureDescription.Builder()
        .addStroke(
            GestureDescription.StrokeDescription(
                Path().apply { moveTo(s.x.coerceAtLeast(0f), s.y.coerceAtLeast(0f)) },
                0,
                touchMs,
            ),
        )
        .build()

    override fun tap(): TapResult {
        val a = androidClock.now()
        return tap0().also { jejak += Triple(a, androidClock.now(), it) }
    }

    private fun tap0(): TapResult {
        val now = target.spot
        if (now != spot) {
            spot = now
            gesture = gestureAt(now)
        }
        val finished = CountDownLatch(1)
        var completed = false
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(description: GestureDescription?) {
                completed = true
                finished.countDown()
            }

            override fun onCancelled(description: GestureDescription?) = finished.countDown()
        }
        val accepted = try {
            service.dispatchGesture(gesture, callback, null)
        } catch (_: RuntimeException) {
            // Android 10 melempar NullPointerException kalau layanannya dimatikan tepat saat ini.
            false
        }
        if (!accepted) return TapResult.REJECTED
        if (!finished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) return TapResult.TIMEOUT
        return if (completed) TapResult.COMPLETED else TapResult.CANCELLED
    }

    companion object {
        val jejak = java.util.concurrent.CopyOnWriteArrayList<Triple<Long, Long, TapResult>>() // SEMENTARA
        var ke = 0
        /**
         * Ketukan sendiri selesai dalam belasan ms. Kabarnya lewat thread utama yang bisa tertahan, jadi
         * jangan biarkan itu menahan ketukan berikutnya lama-lama.
         */
        const val TIMEOUT_MS = 150L
    }
}
