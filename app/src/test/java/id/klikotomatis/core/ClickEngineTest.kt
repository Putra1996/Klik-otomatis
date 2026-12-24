package id.klikotomatis.core

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClickEngineTest {
    private fun ms(v: Long) = v * NANOS_PER_MS

    /** Dunia dengan waktu tiruan: tidur bisa kebablasan, ketukan makan waktu acak. */
    private inner class World(seed: Int = 1, val oversleepMs: Long = 0, val tapMs: LongRange = 14L..20L) {
        val random = Random(seed)
        var now = ms(10_000)
        val clock = MonoClock { now }
        val signals = RunSignals()
        val taps = ArrayList<Long>()
        var result: (Int) -> TapResult = { TapResult.COMPLETED }
        val events = sortedMapOf<Long, () -> Unit>()

        private fun advance(by: Long) {
            val end = now + by
            while (events.isNotEmpty() && events.firstKey() <= end) {
                val at = events.firstKey()
                now = maxOf(now, at)
                events.remove(at)!!.invoke()
            }
            now = maxOf(now, end)
        }

        val waiter = PreciseWaiter(
            clock,
            park = { advance(it + if (oversleepMs == 0L) 0 else random.nextLong(0, ms(oversleepMs))) },
            relax = { advance(20_000) },
        )
        var guard = ScreenGuard(strict = false)
        val engine get() = ClickEngine(clock, waiter, {
            taps += now
            advance(ms(random.nextLong(tapMs.first, tapMs.last + 1)))
            result(taps.size)
        }, signals, guard)

        fun run(gap: Long, duration: Long? = null, clicks: Int? = null, startIn: Long = 3_000, opener: Long? = null) =
            engine.run(
                RunPlan(now + ms(startIn), ms(gap), duration?.let { ms(it) }, clicks, opener?.let { now + ms(startIn - it) }),
            )
    }

    @Test
    fun `ketukan pertama tepat waktu walau thread terlambat bangun`() {
        repeat(200) { seed ->
            val w = World(seed, oversleepMs = 18)
            val target = w.now + ms(3_000)
            w.run(gap = 40, clicks = 1)
            assertTrue(abs(w.taps.first() - target) < ms(1), "meleset ${(w.taps.first() - target) / 1e6} ms")
        }
    }

    @Test
    fun `jeda 30 40 50 ms tidak bergeser`() {
        for (gap in listOf(30L, 40L, 50L)) {
            val w = World()
            val target = w.now + ms(3_000)
            w.run(gap, clicks = 100)
            w.taps.forEachIndexed { i, t ->
                assertTrue(abs(t - (target + ms(gap) * i)) < ms(1), "ketukan $i pada jeda $gap")
            }
        }
    }

    @Test
    fun `berhenti tepat di jumlah klik`() {
        for (n in listOf(1, 7, 120)) {
            val w = World()
            val r = w.run(gap = 40, clicks = n)
            assertEquals(n, w.taps.size)
            assertEquals(n, r.clicks)
            assertEquals(StopReason.CLICK_LIMIT, r.reason)
        }
    }

    @Test
    fun `berhenti setelah durasi`() {
        for (d in listOf(3_000L, 5_000L)) {
            val w = World()
            val r = w.run(gap = 40, duration = d)
            assertEquals(StopReason.DURATION, r.reason)
            assertEquals((d / 40).toInt(), r.clicks)
            assertTrue(w.taps.last() - w.taps.first() < ms(d))
        }
    }

    @Test
    fun `aturan pertama yang terpenuhi menang`() {
        assertEquals(StopReason.CLICK_LIMIT, World().run(gap = 40, duration = 5_000, clicks = 10).reason)
        assertEquals(StopReason.DURATION, World().run(gap = 40, duration = 1_000, clicks = 500).reason)
    }

    @Test
    fun `tidak ada ketukan lagi setelah checkout terdeteksi`() {
        val w = World()
        val at = w.now + ms(3_000 + 517)
        w.events[at] = { w.signals.requestStop(StopReason.CHECKED_OUT) }
        val r = w.run(gap = 40, duration = 5_000)
        assertEquals(StopReason.CHECKED_OUT, r.reason)
        assertTrue(w.taps.all { it <= at })
    }

    /** Aplikasi tiruan: pemeriksaan layar dimulai setelah tiap ketukan dan makan waktu [probeMs]. */
    private fun World.probing(probeMs: Long, hitAt: Long = Long.MAX_VALUE) {
        guard = ScreenGuard(strict = true)
        guard.onTapDone = {
            val started = now
            guard.probeStarted(started)
            events[started + ms(probeMs)] = {
                if (now >= hitAt) signals.requestStop(StopReason.CHECKED_OUT) else guard.probeEnded(clean = true)
            }
        }
    }

    @Test
    fun `pemeriksaan layar yang cepat tidak mengurangi kecepatan`() {
        val w = World()
        w.probing(probeMs = 8)
        assertEquals(75, w.run(gap = 40, duration = 3_000).clicks)
    }

    @Test
    fun `di aplikasi berat tiap ketukan menunggu jawaban layar`() {
        val w = World()
        w.probing(probeMs = 90)
        val r = w.run(gap = 40, duration = 3_000)
        assertTrue(r.clicks in 27..33, "${r.clicks} klik")
        assertTrue(w.taps.zipWithNext { a, b -> b - a }.all { it >= ms(90) })
    }

    /** Terjadi di Android 14: aplikasi sibuk membuka halaman, dan satu ketukan lagi mendarat di halaman itu. */
    @Test
    fun `tidak ada ketukan selama aplikasi belum menjawab sesudah ketukan terakhir`() {
        for (busy in listOf(30L, 60L, 119L, 121L, 400L)) {
            val w = World()
            w.probing(probeMs = 8)
            val normal = w.guard.onTapDone
            var opened = 0L
            w.guard.onTapDone = {
                if (w.taps.size == 5) {
                    opened = w.now
                    w.guard.probeStarted(opened)
                    w.events[opened + ms(busy)] = { w.guard.probeEnded(clean = false, blocked = true) }
                } else normal()
            }
            w.run(gap = 40, duration = 2_000)
            assertEquals(5, w.taps.size, "sibuk $busy ms")
        }
    }

    @Test
    fun `paling banyak satu ketukan lolos setelah checkout muncul`() {
        repeat(40) { i ->
            val w = World(seed = i)
            val shown = w.now + ms(3_000) + ms(500) + ms(i.toLong())
            w.probing(probeMs = 10, hitAt = shown)
            val r = w.run(gap = 40, duration = 5_000)
            assertEquals(StopReason.CHECKED_OUT, r.reason)
            assertTrue(w.taps.count { it > shown } <= 1)
        }
    }

    @Test
    fun `ketukan ditahan saat halaman berpindah lalu lanjut`() {
        val w = World()
        w.probing(probeMs = 8)
        val at = w.now + ms(3_000 + 205)
        w.events[at] = { w.guard.windowChanged(at) }
        w.events[at + ms(210)] = { w.guard.probeStarted(at + ms(210)) }
        w.events[at + ms(218)] = { w.guard.probeEnded(clean = true) }
        val r = w.run(gap = 40, duration = 2_000)
        assertTrue(w.taps.none { it > at && it < at + ms(200) })
        assertTrue(w.taps.any { it >= at + ms(200) })
        assertEquals(StopReason.DURATION, r.reason)
    }

    @Test
    fun `halaman baru yang tidak terbaca tidak pernah diketuk`() {
        val w = World()
        w.guard = ScreenGuard(strict = true) // tidak ada pemeriksaan yang pernah berhasil
        val at = w.now + ms(3_000 + 205)
        w.events[at] = { w.guard.windowChanged(at) }
        assertEquals(StopReason.DURATION, w.run(gap = 40, duration = 3_000).reason)
        assertTrue(w.taps.isNotEmpty() && w.taps.none { it > at })
    }

    /** Terjadi di Android 16: halaman terbaca "bersih" saat masih kosong, lalu diketuk setelah isinya muncul. */
    @Test
    fun `hasil bersih dari halaman yang masih kosong tidak berlaku lagi`() {
        val w = World()
        w.probing(probeMs = 8)
        val at = w.now + ms(3_000 + 205)
        w.events[at] = { w.guard.windowChanged(at) }
        // Satu pemeriksaan sempat berjalan saat halaman baru masih kosong, sesudah itu tidak ada lagi.
        w.events[at + ms(50)] = { w.guard.probeStarted(at + ms(50)) }
        w.events[at + ms(58)] = { w.guard.probeEnded(clean = true) }
        assertEquals(StopReason.DURATION, w.run(gap = 40, duration = 3_000).reason)
        assertTrue(w.taps.none { it > at }, "${w.taps.count { it > at }} ketukan di halaman baru")
    }

    @Test
    fun `halaman yang macet tidak ditumpuki ketukan`() {
        val w = World()
        w.probing(probeMs = 8)
        val normal = w.guard.onTapDone
        val at = w.now + ms(3_000 + 205)
        w.events[at] = { w.guard.probeStarted(at); w.guard.onTapDone = {} }
        w.events[at + ms(900)] = { w.guard.probeEnded(clean = true); w.guard.onTapDone = normal; normal() }
        w.run(gap = 40, duration = 2_000)
        assertTrue(w.taps.count { it > at && it < at + ms(900) } <= 1)
        assertTrue(w.taps.any { it >= at + ms(900) })
    }

    @Test
    fun `ketukan pembuka lalu rentetan tepat pada jamnya`() {
        val w = World()
        w.probing(probeMs = 8)
        val target = w.now + ms(3_000)
        val r = w.run(gap = 40, clicks = 5, opener = 800)
        assertTrue(abs(w.taps[0] - (target - ms(800))) < ms(1))
        assertTrue(abs(w.taps[1] - target) < ms(1))
        assertEquals(6, w.taps.size)
        assertEquals(5, r.clicks)
        assertTrue(r.openerSent)
    }

    @Test
    fun `ketukan yang diblokir menunggu sampai titiknya layak`() {
        val w = World()
        w.probing(probeMs = 8)
        w.guard.block()
        val ready = w.now + ms(3_000 + 320)
        w.events[ready] = { w.guard.probeStarted(ready); w.guard.probeEnded(clean = true) }
        val r = w.run(gap = 40, duration = 1_000)
        assertTrue(w.taps.first() in ready..ready + ms(2))
        assertEquals(StopReason.DURATION, r.reason)
        // Pemeriksaan yang gagal membaca layar tidak membuka blokir.
        val g = ScreenGuard(strict = true).apply { block(); probeFailed() }
        assertTrue(!g.mayTap(ms(99_000)))
    }

    @Test
    fun `layar yang tidak terbaca menahan ketukan juga di halaman awal`() {
        val w = World()
        w.probing(probeMs = 8)
        val blind = w.now + ms(3_000 + 312) // di antara dua pemeriksaan
        w.events[blind] = { w.guard.probeFailed() }
        w.events[blind + ms(500)] = { w.guard.probeStarted(blind + ms(500)); w.guard.probeEnded(clean = true) }
        val r = w.run(gap = 40, duration = 1_500)
        assertTrue(w.taps.any { it < blind })
        assertEquals(0, w.taps.count { it > blind && it < blind + ms(500) }, "ketukan buta")
        assertTrue(w.taps.any { it >= blind + ms(500) }, "tidak lanjut setelah terbaca lagi")
        assertEquals(Refusal.UNREADABLE, r.longestHoldBy)
        assertTrue(r.longestHoldNanos in ms(450)..ms(501), "${r.longestHoldNanos / 1e6}")
        // Pengguna yang mematikan deteksi checkout memang memilih mengetuk tanpa membaca layar.
        assertTrue(ScreenGuard(strict = false).apply { probeFailed() }.mayTap(ms(9_000)))
    }

    @Test
    fun `layar tidak terbaca baru berarti gagal kalau terus-menerus`() {
        val b = BlindWatch()
        assertFalse(b.failed(ms(100)))
        assertFalse(b.failed(ms(120)))
        assertFalse(b.failed(ms(140)), "tiga pembacaan dalam 40 ms masih bisa pergantian halaman")
        b.readable()
        assertEquals(0, b.since)
        assertFalse(b.failed(ms(5_000)))
        assertFalse(b.failed(ms(6_100)), "baru dua pembacaan")
        assertTrue(b.failed(ms(6_200)))
        assertEquals(ms(1_200), b.longest)
    }

    @Test
    fun `lama penahanan dihitung per alasan`() {
        val t = HoldTimer()
        assertEquals(0, t.update(Hold.NO_BUY_BUTTON, ms(1_000)))
        assertEquals(ms(700), t.update(Hold.NO_BUY_BUTTON, ms(1_700)))
        assertEquals(0, t.update(Hold.MANY_BUY_BUTTONS, ms(1_710)))
        assertEquals(ms(300), t.update(Hold.MANY_BUY_BUTTONS, ms(2_010)))
        assertEquals(0, t.update(null, ms(2_020)))
        assertEquals(0, t.heldAt(ms(9_000)))
        assertEquals(ms(700), t.longest)
        assertEquals(Hold.NO_BUY_BUTTON, t.longestWhy)
    }

    @Test
    fun `kalau Buat Pesanan boleh ditekan tiap ketukan menunggu pemeriksaan`() {
        val usual = ScreenGuard(strict = true).apply { tapDone(0) }
        val patient = ScreenGuard(strict = true, patient = true).apply { tapDone(0) }
        for (g in listOf(usual, patient)) {
            assertFalse(g.mayTap(ms(500)), "layar belum diperiksa sesudah ketukan terakhir")
            g.probeStarted(ms(510))
            g.probeEnded(clean = true)
            assertTrue(g.mayTap(ms(520)))
        }
        assertTrue(usual.mayTap(ms(700)))
        assertFalse(patient.mayTap(ms(700)), "pemeriksaannya sudah basi")
    }

    @Test
    fun `Buat Pesanan tidak ditekan dua kali beruntun`() {
        val g = ScreenGuard(strict = true, patient = true).apply { orderNext = true }
        assertTrue(g.mayTap(ms(100)))
        g.tapDone(ms(110))
        // Pemeriksaan sesudah ketukan bisa belum melihat "Pesanan Berhasil".
        g.probeStarted(ms(112))
        g.probeEnded(clean = true)
        assertFalse(g.mayTap(ms(150)))
        g.windowChanged(ms(200)) // kotak "memproses" muncul lalu hilang
        g.probeStarted(ms(410))
        g.probeEnded(clean = true)
        assertFalse(g.mayTap(ms(420)))
        g.hold(ms(730)) // jendela aplikasi lain muncul sekejap
        g.probeStarted(ms(740))
        g.probeEnded(clean = true)
        assertFalse(g.mayTap(ms(750)))
        assertFalse(g.mayTap(ms(1_609)))
        assertFalse(g.mayTap(ms(1_615)), "layar harus diperiksa lagi sesudah jeda")
        g.probeStarted(ms(1_620))
        g.probeEnded(clean = true)
        assertTrue(g.mayTap(ms(1_630)), "ketukan pertama bisa saja tidak masuk, jadi boleh dicoba lagi")
    }

    @Test
    fun `lembar varian yang sudah diperiksa diketuk tepat waktu walau ada pemeriksaan berjalan`() {
        val g = ScreenGuard(strict = true).apply { quietFrom = ms(900) }
        g.tapDone(ms(200)) // ketukan pembuka
        g.probeStarted(ms(210))
        g.probeEnded(clean = true) // masih halaman produk
        g.windowChanged(ms(300))
        assertEquals(Refusal.NOT_CHECKED_YET, g.refusal(ms(600)), "lembar varian belum diperiksa")
        assertFalse(g.quietAt(ms(950)))
        g.probeStarted(ms(510))
        g.probeEnded(clean = true)
        assertTrue(g.quietAt(ms(950)))
        g.probeStarted(ms(820)) // tidak pernah selesai
        assertTrue(g.mayTap(ms(1000)))
        g.tapDone(ms(1010))
        assertFalse(g.mayTap(ms(1060)), "hanya satu ketukan per pemeriksaan")
    }

    @Test
    fun `halaman baru menjelang waktu mulai tetap ditahan`() {
        val g = ScreenGuard(strict = true)
        g.tapDone(ms(200))
        g.windowChanged(ms(300))
        g.probeStarted(ms(510))
        g.probeEnded(clean = true)
        g.windowChanged(ms(990)) // misalnya checkout yang baru terbuka
        assertEquals(Refusal.PAGE_SETTLING, g.refusal(ms(1000)))
        assertEquals(Refusal.NOT_CHECKED_YET, g.refusal(ms(1200)))
        g.probeStarted(ms(1200))
        g.probeEnded(clean = false, blocked = true)
        assertEquals(Refusal.NO_TARGET, g.refusal(ms(1210)))
    }

    @Test
    fun `penahanan tidak melewati batas durasi`() {
        val w = World()
        w.guard.hold(Long.MAX_VALUE)
        val start = w.now
        val r = w.run(gap = 40, duration = 1_000)
        assertEquals(StopReason.DURATION, r.reason)
        assertEquals(0, r.clicks)
        assertTrue(w.now - start < ms(4_010))
    }

    @Test
    fun `dibatalkan sebelum mulai berarti nol ketukan`() {
        val w = World()
        w.events[w.now + ms(1_000)] = { w.signals.requestStop(StopReason.USER_STOP) }
        val r = w.run(gap = 40, duration = 5_000)
        assertEquals(StopReason.USER_STOP, r.reason)
        assertEquals(0, w.taps.size)
    }

    @Test
    fun `HP lambat melambat tanpa rentetan rapat`() {
        val w = World(tapMs = 45L..70L)
        val r = w.run(gap = 30, clicks = 40)
        val gaps = w.taps.zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { it >= ms(45) })
        assertEquals(40, r.clicks)
    }

    @Test
    fun `sentuhan jari menghentikan klik dan ketukan batal tidak dihitung`() {
        val held = World().apply { result = { TapResult.CANCELLED } }
        val r = held.run(gap = 40, duration = 5_000)
        assertEquals(StopReason.TOUCH_CONFLICT, r.reason)
        assertEquals(0, r.clicks)

        val brushed = World().apply { result = { if (it == 3) TapResult.CANCELLED else TapResult.COMPLETED } }
        val r2 = brushed.run(gap = 40, clicks = 10)
        assertEquals(10, r2.clicks)
        assertEquals(1, r2.cancelled)
    }

    @Test
    fun `layanan mati dilaporkan`() {
        val w = World().apply { result = { TapResult.REJECTED } }
        assertEquals(StopReason.GESTURE_FAILED, w.run(gap = 40, duration = 5_000).reason)
    }

    @Test
    fun `rem darurat membatasi semuanya`() {
        val r = World().run(gap = 20, clicks = null, duration = null)
        assertEquals(StopReason.HARD_LIMIT, r.reason)
        assertTrue(r.clicks <= ClickEngine.HARD_MAX_TAPS)
    }

    @Test
    fun `penunggu presisi di jam sungguhan`() {
        val clock = MonoClock { System.nanoTime() }
        val waiter = PreciseWaiter(clock)
        val errors = (1..60).map {
            val t = clock.now() + ms(23)
            waiter.waitUntil(t) { true }
            (clock.now() - t) / 1e6
        }.sorted()
        println("AUDIT penunggu di JVM: median %.3f ms, p95 %.3f ms".format(errors[30], errors[56]))
        assertTrue(errors.first() >= 0)
        assertTrue(errors[30] < 1.0)
    }
}
