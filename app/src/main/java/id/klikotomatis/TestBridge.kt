package id.klikotomatis

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.PointF
import android.os.Bundle
import android.os.ResultReceiver
import id.klikotomatis.core.NANOS_PER_MS
import id.klikotomatis.core.NANOS_PER_SEC
import id.klikotomatis.core.Schedule
import id.klikotomatis.core.StopReason

/**
 * Menghubungkan layar uji dengan layanan klik. Layar uji sengaja berjalan di proses terpisah, sehingga
 * bagi layanan ia benar-benar "aplikasi lain", sama seperti Shopee.
 */
class TestBridge : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        @Suppress("DEPRECATION")
        val reply = intent.getParcelableExtra<ResultReceiver>(REPLY) ?: return
        fun problem(text: String) = reply.send(PROBLEM, Bundle().apply { putString(TEXT, text) })

        val service = ClickerService.instance ?: return problem("Aktifkan layanan aksesibilitas dulu di layar utama.")
        val now = SyncManager.serverNow()
        if (now == null) {
            SyncManager.sync()
            return problem("Jam server belum didapat. Tunggu sebentar lalu coba lagi.")
        }
        // Milidetik tetap memakai setelan pengguna, misalnya .858.
        val base = SettingsStore(context).load()
        val ms = base.startAt.nano / NANOS_PER_MS
        val at = Schedule.fromEpochNanos((now / NANOS_PER_SEC + 8) * NANOS_PER_SEC + ms * NANOS_PER_MS)
        val quick = intent.getBooleanExtra(QUICK, false)
        // Produknya tiruan, jadi harga dan varian yang belum diisi tidak menghalangi uji.
        val settings = base.copy(
            startAt = at,
            autoLead = false,
            priceGuard = base.priceGuard && base.maxPrice != null,
            hasVariants = base.hasVariants ?: false,
        ).let { if (quick) it.copy(stopAfterClicks = QUICK_CLICKS, hasVariants = false) else it }
        val point = PointF(intent.getFloatExtra(X, 0f), intent.getFloatExtra(Y, 0f))

        val refused = service.controller.start(settings, point, immediate = false, isTest = true, record = !quick) { r ->
            reply.send(FINISHED, Bundle().apply {
                putInt(CLICKS, r.clicks + if (r.openerSent) 1 else 0)
                putBoolean(ABORTED, r.reason in ABORT_REASONS)
                putDouble(LATENCY, r.latencyMs)
                putString(TEXT, r.reasonText())
                putString(PRICE, r.shortText().substringBefore('\n', ""))
                r.time?.let { putLong(TARGET, it.toMono(Schedule.toEpochNanos(at))) }
            })
        }
        if (refused != null) return problem(refused)
        reply.send(SCHEDULED, Bundle().apply {
            putString(TEXT, Schedule.format(at))
            SyncManager.current?.let { putLong(TARGET, it.toMono(Schedule.toEpochNanos(at))) }
        })
    }

    companion object {
        const val PROBLEM = 1
        const val SCHEDULED = 2
        const val FINISHED = 3
        const val TEXT = "teks"
        const val CLICKS = "klik"
        const val LATENCY = "latensi"
        const val TARGET = "target"
        const val ABORTED = "dihentikan"
        const val PRICE = "harga"
        private const val QUICK = "singkat"
        private const val QUICK_CLICKS = 25
        private val ABORT_REASONS = setOf(
            StopReason.USER_STOP, StopReason.TOUCH_CONFLICT, StopReason.LEFT_APP, StopReason.SCREEN_OFF,
            StopReason.SCREEN_ROTATED, StopReason.GESTURE_FAILED, StopReason.SCREEN_UNREADABLE, StopReason.BLOCKED_PAGE,
            StopReason.SERVICE_STOPPED,
        )
        private const val REPLY = "balasan"
        private const val X = "x"
        private const val Y = "y"

        /** @param quick uji pendek untuk "Uji 20 kali", tanpa masuk riwayat. */
        fun request(context: Context, point: PointF, quick: Boolean, reply: ResultReceiver) {
            // Diparsel ulang supaya kelas turunan ResultReceiver tidak perlu dikenal proses penerima.
            val parcel = android.os.Parcel.obtain()
            reply.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val plain = ResultReceiver.CREATOR.createFromParcel(parcel)
            parcel.recycle()
            context.sendBroadcast(
                Intent(context, TestBridge::class.java)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(REPLY, plain)
                    .putExtra(QUICK, quick)
                    .putExtra(X, point.x)
                    .putExtra(Y, point.y),
            )
        }
    }
}
