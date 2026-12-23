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
        val settings = base.copy(startAt = at, autoLead = false)
        val point = PointF(intent.getFloatExtra(X, 0f), intent.getFloatExtra(Y, 0f))

        val refused = service.controller.start(settings, point, immediate = false, isTest = true) { r ->
            reply.send(FINISHED, Bundle().apply {
                putInt(CLICKS, r.clicks)
                putDouble(LATENCY, r.latencyMs)
                putString(TEXT, r.reasonText())
                r.time?.let { putLong(TARGET, it.toMono(Schedule.toEpochNanos(at))) }
            })
        }
        if (refused != null) return problem(refused)
        reply.send(SCHEDULED, Bundle().apply { putString(TEXT, Schedule.format(at)) })
    }

    companion object {
        const val PROBLEM = 1
        const val SCHEDULED = 2
        const val FINISHED = 3
        const val TEXT = "teks"
        const val CLICKS = "klik"
        const val LATENCY = "latensi"
        const val TARGET = "target"
        private const val REPLY = "balasan"
        private const val X = "x"
        private const val Y = "y"

        fun request(context: Context, point: PointF, reply: ResultReceiver) {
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
                    .putExtra(X, point.x)
                    .putExtra(Y, point.y),
            )
        }
    }
}
