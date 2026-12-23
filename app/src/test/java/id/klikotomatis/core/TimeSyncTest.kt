package id.klikotomatis.core

import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimeSyncTest {
    private fun ms(v: Double) = (v * NANOS_PER_MS).toLong()

    /** Server tiruan: jam benar = mono + offset, ping acak dan tidak simetris, kadang tersendat. */
    private class FakeNetwork(seed: Int, val offset: Long, val baseRttMs: Double) {
        val random = Random(seed)
        var now = random.nextLong(0, 1L shl 40)
        val clock = MonoClock { now }
        val sleep: (Long) -> Unit = { now = maxOf(now, it) }
        val probe = DateProbe {
            val spike = if (random.nextInt(8) == 0) random.nextDouble(100.0, 900.0) else 0.0
            val rtt = baseRttMs * random.nextDouble(1.0, 1.4) + spike
            val forward = rtt * random.nextDouble(0.35, 0.65)
            val sent = now
            val served = sent + (forward * NANOS_PER_MS).toLong()
            now = sent + (rtt * NANOS_PER_MS).toLong()
            DateSample(sent, now, Math.floorDiv(served + offset, NANOS_PER_SEC))
        }
    }

    @Test
    fun `jam server terukur sampai milidetik dari header Date yang hanya berisi detik`() {
        var worstError = 0L
        var worstWidth = 0L
        repeat(2000) { seed ->
            val offset = 1_798_000_000L * NANOS_PER_SEC + Random(seed * 31 + 7).nextLong(0, 100 * NANOS_PER_SEC)
            val net = FakeNetwork(seed, offset, baseRttMs = 30.0)
            val r = assertNotNull(HttpDateSync(net.probe, net.clock, net.sleep).run())
            assertTrue(offset in r.bounds.lo..r.bounds.hi, "offset asli harus selalu di dalam batas (seed $seed)")
            worstError = maxOf(worstError, abs(r.bounds.mid - offset))
            worstWidth = maxOf(worstWidth, r.bounds.width)
        }
        assertTrue(worstError < ms(40.0), "kesalahan terburuk ${worstError / 1e6} ms")
        println("AUDIT sim HTTP Date, ping 30-42 ms + lonjakan: kesalahan terburuk %.1f ms, lebar batas terburuk %.1f ms"
            .format(worstError / 1e6, worstWidth / 1e6))
    }

    @Test
    fun `koneksi putus sesekali tetap berhasil dan putus total menghasilkan null`() {
        val net = FakeNetwork(1, 5_000 * NANOS_PER_SEC, 25.0)
        var n = 0
        val flaky = DateProbe { if (n++ % 4 == 0) throw IOException("putus") else net.probe.sample() }
        assertNotNull(HttpDateSync(flaky, net.clock, net.sleep).run())
        assertNull(HttpDateSync({ throw IOException("mati") }, net.clock, net.sleep).run())
    }

    @Test
    fun `server yang jamnya ngawur kalah suara`() {
        val good = List(4) { OffsetBounds(100L - it, 120L + it) }
        val liar = OffsetBounds(9_000, 9_010)
        val a = assertNotNull(bestAgreement(good + liar))
        assertEquals(OffsetBounds(100, 120), a.bounds)
        assertEquals(4, a.agreeing)
        assertNull(bestAgreement(emptyList()))
    }

    @Test
    fun `membaca jam lewat koneksi HTTP sungguhan`() {
        val skew = 37 * NANOS_PER_SEC + 412 * NANOS_PER_MS
        val fmt = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC)
        val clock = MonoClock { System.nanoTime() }
        val base = 1_790_000_000L * NANOS_PER_SEC - System.nanoTime()
        ServerSocket(0).use { server ->
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val s = try { server.accept() } catch (_: IOException) { break }
                    thread(isDaemon = true) {
                        val input = s.getInputStream().bufferedReader()
                        var served = 0
                        while (true) {
                            var line = input.readLine() ?: break
                            while (line.isNotEmpty()) line = input.readLine() ?: break
                            Thread.sleep(4)
                            val now = clock.now() + base + skew
                            Thread.sleep(4)
                            val last = ++served == 5 // paksa menyambung ulang di tengah jalan
                            s.getOutputStream().write(
                                ("HTTP/1.1 200 OK\r\nDATE: ${fmt.format(Instant.ofEpochSecond(now / NANOS_PER_SEC))}\r\n" +
                                    (if (last) "Connection: close\r\n" else "") + "Content-Length: 99\r\n\r\n").toByteArray(),
                            )
                            if (last) break
                        }
                        s.close()
                    }
                }
            }
            HttpsDateProbe("contoh", clock) { Socket("127.0.0.1", server.localPort) }.use { probe ->
                val r = assertNotNull(
                    HttpDateSync(probe, clock) { t -> while (clock.now() < t) Thread.sleep(1) }.run(),
                )
                val error = (r.bounds.mid - (base + skew)) / 1e6
                println("AUDIT soket lokal, ping ~8 ms: kesalahan %.2f ms, batas ±%.1f ms, %d sampel"
                    .format(error, r.bounds.width / 2e6, r.samples))
                assertTrue(abs(error) < 12, "kesalahan $error ms")
            }
        }
    }

    @Test
    fun `header Date rusak ditolak`() {
        assertEquals(1_798_039_462L, HttpsDateProbe.parseHttpDate("Wed, 23 Dec 2026 15:24:22 GMT"))
        assertFailsWith<IOException> { HttpsDateProbe.parseHttpDate("kemarin") }
    }

    private fun ntpReply(nonce: Long, recv: Long, xmit: Long, head: Int = 0x24, stratum: Int = 1): ByteArray {
        fun stamp(ns: Long) = ((ns / NANOS_PER_SEC + 2_208_988_800L) shl 32) or
            (((ns % NANOS_PER_SEC) shl 32) / NANOS_PER_SEC)
        return ByteBuffer.allocate(48).apply {
            put(0, head.toByte()); put(1, stratum.toByte())
            putLong(24, nonce); putLong(32, stamp(recv)); putLong(40, stamp(xmit))
        }.array()
    }

    @Test
    fun `paket NTP dihitung benar dan jawaban palsu ditolak`() {
        val offset = 1_798_039_462L * NANOS_PER_SEC
        val sent = ms(1000.0)
        val reply = ntpReply(42, offset + sent + ms(12.0), offset + sent + ms(12.5))
        val b = Sntp.parse(reply, 48, 42, sent, sent + ms(24.5)).bounds()
        assertTrue(offset in b.lo..b.hi)
        assertTrue(abs(b.mid - offset) < 1000)
        assertTrue(abs(b.width - ms(24.0)) < 1000)

        assertFailsWith<IOException> { Sntp.parse(reply, 48, 43, sent, sent + ms(24.5)) }
        assertFailsWith<IOException> { Sntp.parse(reply, 20, 42, sent, sent + ms(24.5)) }
        assertFailsWith<IOException> { Sntp.parse(ntpReply(42, offset, offset, stratum = 0), 48, 42, sent, sent + 5) }
        assertFailsWith<IOException> { Sntp.parse(ntpReply(42, offset, offset, head = 0xE4), 48, 42, sent, sent + 5) }
    }

    @Test
    fun `NTP mempertajam jam Shopee tetapi tidak pernah mengalahkannya`() {
        val shopee = HttpDateResult(OffsetBounds(ms(100.0), ms(140.0)), ms(40.0), 9)
        val agree = ServerTime.fuse(shopee, OffsetBounds(ms(108.0), ms(116.0)), 0)!!
        assertEquals(TimeSource.SHOPEE_AND_NTP, agree.source)
        assertEquals(ms(112.0), agree.offsetNanos)
        assertEquals(ms(4.0), agree.errorNanos)

        val differ = ServerTime.fuse(shopee, OffsetBounds(ms(900.0), ms(910.0)), 0)!!
        assertEquals(TimeSource.SHOPEE_DIFFERS_FROM_NTP, differ.source)
        assertEquals(ms(120.0), differ.offsetNanos)

        assertEquals(TimeSource.NTP_ONLY, ServerTime.fuse(null, OffsetBounds(0, 10), 0)!!.source)
        assertEquals(TimeSource.SHOPEE_ONLY, ServerTime.fuse(shopee, null, 0)!!.source)
        assertNull(ServerTime.fuse(null, null, 0))
    }

    @Test
    fun `hasil sinkron yang tua turun kualitasnya`() {
        val t = ServerTime(0, ms(20.0), TimeSource.SHOPEE_AND_NTP, 0, null, null)
        assertEquals(SyncQuality.GOOD, t.quality(0))
        assertEquals(ms(20.0) + ms(15.0), t.errorAt(300 * NANOS_PER_SEC))
        assertEquals(SyncQuality.FAIR, t.quality(1000 * NANOS_PER_SEC))
        assertEquals(SyncQuality.POOR, t.quality(3600 * NANOS_PER_SEC))
    }

    /** Hanya jalan kalau LIVE_TIME=1, karena butuh internet. */
    @Test
    fun `pengukuran langsung ke shopee`() {
        if (System.getenv("LIVE_TIME") != "1") return
        val clock = MonoClock { System.nanoTime() }
        val wait: (Long) -> Unit = { t -> while (clock.now() < t) Thread.sleep(1) }
        val shopee = HttpsDateProbe("shopee.co.id", clock).use { HttpDateSync(it, clock, wait).run() }
        val ntp = Sntp.sync(listOf("time.google.com", "time.cloudflare.com", "id.pool.ntp.org"), clock)
        println("AUDIT live Shopee: " + (shopee?.let {
            "batas ±%.1f ms, ping %.1f ms, %d sampel".format(it.bounds.width / 2e6, it.medianRttNanos / 1e6, it.samples)
        } ?: "gagal"))
        println("AUDIT live NTP: " + (ntp?.let { "batas ±%.1f ms".format(it.width / 2e6) } ?: "gagal"))
        ServerTime.fuse(shopee, ntp, clock.now())?.let {
            println("AUDIT live gabungan: ${it.source}, Shopee - NTP = %s ms, batas ±%.1f ms".format(
                it.shopeeMinusNtpNanos?.let { d -> "%.1f".format(d / 1e6) } ?: "-", it.errorNanos / 1e6))
        }
    }
}
