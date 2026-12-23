package id.klikotomatis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import id.klikotomatis.core.TapResult
import id.klikotomatis.core.Tapper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Satu ketukan lewat `dispatchGesture`. Dipanggil dari thread klik, bukan thread utama. */
class GestureTapper(
    private val service: AccessibilityService,
    x: Float,
    y: Float,
    touchMs: Long,
) : Tapper {
    private val gesture: GestureDescription = GestureDescription.Builder()
        .addStroke(
            GestureDescription.StrokeDescription(
                Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) },
                0,
                touchMs,
            ),
        )
        .build()

    override fun tap(): TapResult {
        val finished = CountDownLatch(1)
        var completed = false
        val accepted = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(description: GestureDescription?) {
                    completed = true
                    finished.countDown()
                }

                override fun onCancelled(description: GestureDescription?) = finished.countDown()
            },
            null,
        )
        if (!accepted) return TapResult.REJECTED
        if (!finished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) return TapResult.TIMEOUT
        return if (completed) TapResult.COMPLETED else TapResult.CANCELLED
    }

    private companion object {
        /**
         * Ketukan sendiri selesai dalam belasan ms. Kabarnya lewat thread utama yang bisa tertahan, jadi
         * jangan biarkan itu menahan ketukan berikutnya lama-lama.
         */
        const val TIMEOUT_MS = 150L
    }
}
