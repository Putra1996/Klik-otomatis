package id.klikotomatis

import android.os.SystemClock
import id.klikotomatis.core.HttpDateSync
import id.klikotomatis.core.HttpsDateProbe
import id.klikotomatis.core.MonoClock
import id.klikotomatis.core.NANOS_PER_SEC
import id.klikotomatis.core.OffsetBounds
import id.klikotomatis.core.ServerTime
import id.klikotomatis.core.Sntp
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.locks.LockSupport

/** Jam monotonic seluruh aplikasi. Tetap berjalan saat HP tidur dan tidak terpengaruh ubahan jam sistem. */
val androidClock = MonoClock { SystemClock.elapsedRealtimeNanos() }

/** Menyimpan jam server terakhir. UI membaca [current] secara berkala; tidak ada callback. */
object SyncManager {
    const val SHOPEE_HOST = "shopee.co.id"
    private val NTP_HOSTS = listOf("time.google.com", "time.cloudflare.com", "id.pool.ntp.org")

    private val worker = Executors.newSingleThreadExecutor()
    private val ntpWorker = Executors.newSingleThreadExecutor()

    @Volatile
    var current: ServerTime? = null
        internal set

    @Volatile
    var running = false
        private set

    /** true kalau percobaan terakhir sama sekali tidak menghasilkan jam. */
    @Volatile
    var failed = false
        private set

    fun serverNow(): Long? = current?.serverNanos(androidClock.now())

    @Synchronized
    fun sync() {
        if (running) return
        running = true
        worker.execute {
            try {
                val ntp = ntpWorker.submit(Callable<OffsetBounds?> { Sntp.sync(NTP_HOSTS, androidClock) })
                val shopee = HttpsDateProbe(SHOPEE_HOST, androidClock).use {
                    HttpDateSync(it, androidClock, ::sleepUntil).run()
                }
                val now = androidClock.now()
                val result = ServerTime.fuse(shopee, ntp.get(), now)
                failed = result == null
                if (result != null && result.shouldReplace(current, now)) current = result
            } catch (_: Exception) {
                failed = true
            } finally {
                running = false
            }
        }
    }

    /** Sinkron ulang kalau hasil terakhir lebih tua dari [seconds]. */
    fun syncIfOlderThan(seconds: Long) {
        val c = current
        if (c == null || androidClock.now() - c.measuredAtNanos > seconds * NANOS_PER_SEC) sync()
    }

    private fun sleepUntil(target: Long) {
        while (true) {
            val left = target - androidClock.now()
            if (left <= 0) return
            LockSupport.parkNanos(left)
        }
    }
}
