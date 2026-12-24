package id.klikotomatis

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock

/**
 * Memberi tahu pengguna kalau Android menghentikan layanan saat jadwal masih terpasang.
 *
 * Penjaga di proses yang sama ikut mati bersama layanannya, jadi jadwal dicatat di penyimpanan dan
 * diperiksa dari tiga arah: saat layanan dimatikan, saat layanan hidup lagi, dan lewat alarm sistem tiap
 * 30 detik yang tetap berbunyi walau prosesnya sudah tidak ada.
 */
@SuppressLint("ApplySharedPref") // harus sudah tertulis kalau prosesnya mati sesaat lagi
object Watchdog {
    private const val EVERY_MS = 30_000L
    private const val CHANNEL = "jadwal-terputus"
    private const val NOTIFICATION = 1
    private const val ARMED = "jadwal"

    private fun prefs(context: Context) = context.getSharedPreferences("penjaga", Context.MODE_PRIVATE)

    fun armed(context: Context, title: String) {
        prefs(context).edit().putString(ARMED, title).commit()
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
        scheduleCheck(context)
    }

    fun disarmed(context: Context) {
        prefs(context).edit().remove(ARMED).commit()
        context.getSystemService(AlarmManager::class.java).cancel(alarm(context))
    }

    /**
     * @param record catat ke Riwayat. Tidak perlu kalau run-nya masih sempat mencatat sendiri.
     * @return jadwal yang terputus, atau null kalau semuanya baik.
     */
    fun check(context: Context, record: Boolean = true): String? {
        val title = prefs(context).getString(ARMED, null) ?: return null
        val alive = ClickerService.instance?.controller?.phase.let { it != null && it != RunController.Phase.IDLE }
        if (alive) {
            scheduleCheck(context)
            return null
        }
        if (record) {
            RunHistory(context).add(title, "RUN GAGAL. Android menghentikan aplikasi sebelum klik selesai. Jumlah kliknya tidak diketahui.")
        }
        lost(context, title)
        return title
    }

    private fun lost(context: Context, title: String) {
        disarmed(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Jadwal terputus", NotificationManager.IMPORTANCE_HIGH).apply {
                // Lewat jalur alarm, supaya tetap terdengar di mode senyap.
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 400)
            },
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = "Android menghentikan layanan. Jadwal $title TIDAK jalan atau terputus. Buka aplikasi dan pasang lagi."
        manager.notify(
            NOTIFICATION,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_alert)
                .setContentTitle("Jadwal klik terputus")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun alarm(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, WatchdogReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    /** Mengganti alarm sebelumnya, jadi sekaligus menundanya. */
    fun scheduleCheck(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + EVERY_MS
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(context))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(context))
        }
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Watchdog.check(context)
    }
}
