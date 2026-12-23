package id.klikotomatis.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.SecureRandom

/** Satu tukar pesan NTP. [sentNanos]/[receivedNanos] jam monotonic lokal, sisanya waktu server (epoch ns). */
data class NtpSample(
    val sentNanos: Long,
    val receivedNanos: Long,
    val serverReceiveNanos: Long,
    val serverTransmitNanos: Long,
) {
    fun bounds() = OffsetBounds(
        lo = serverTransmitNanos - receivedNanos,
        hi = serverReceiveNanos - sentNanos,
    )
}

object Sntp {
    private const val UNIX_EPOCH_IN_NTP = 2_208_988_800L
    private const val PACKET_SIZE = 48

    fun request(nonce: Long): ByteArray = ByteBuffer.allocate(PACKET_SIZE).apply {
        put(0, 0x23) // versi 4, mode klien
        putLong(40, nonce)
    }.array()

    @Throws(IOException::class)
    fun parse(data: ByteArray, length: Int, nonce: Long, sent: Long, received: Long): NtpSample {
        if (length < PACKET_SIZE) throw IOException("Paket NTP terlalu pendek")
        val buf = ByteBuffer.wrap(data)
        val head = buf.get(0).toInt() and 0xff
        val stratum = buf.get(1).toInt() and 0xff
        if (head and 7 != 4) throw IOException("Bukan jawaban server NTP")
        if (head shr 6 == 3 || stratum !in 1..15) throw IOException("Server NTP belum sinkron")
        if (buf.getLong(24) != nonce) throw IOException("Jawaban NTP tidak cocok")
        val sample = NtpSample(sent, received, toEpochNanos(buf.getLong(32)), toEpochNanos(buf.getLong(40)))
        if (sample.bounds().width < 0) throw IOException("Cap waktu NTP mustahil")
        return sample
    }

    fun toEpochNanos(ntp: Long): Long {
        var seconds = ntp ushr 32
        // Penghitung NTP 32-bit kembali ke nol pada 2036.
        if (seconds < UNIX_EPOCH_IN_NTP) seconds += 1L shl 32
        val fraction = ntp and 0xffffffffL
        return (seconds - UNIX_EPOCH_IN_NTP) * NANOS_PER_SEC + ((fraction * NANOS_PER_SEC) ushr 32)
    }

    /** Tanyai beberapa server; server yang gagal dilewati. Null kalau tidak ada mayoritas yang sepakat. */
    fun sync(hosts: List<String>, clock: MonoClock, perHost: Int = 4, timeoutMs: Int = 1200): OffsetBounds? {
        val random = SecureRandom()
        val found = ArrayList<OffsetBounds>()
        for (host in hosts) {
            try {
                val address = InetAddress.getByName(host)
                DatagramSocket().use { socket ->
                    socket.soTimeout = timeoutMs
                    repeat(perHost) {
                        val nonce = random.nextLong()
                        val out = request(nonce)
                        val reply = ByteArray(128)
                        val packet = DatagramPacket(reply, reply.size)
                        val sent = clock.now()
                        socket.send(DatagramPacket(out, out.size, address, 123))
                        socket.receive(packet)
                        val received = clock.now()
                        found += parse(reply, packet.length, nonce, sent, received).bounds()
                    }
                }
            } catch (_: IOException) {
                // Coba server berikutnya.
            }
        }
        val best = bestAgreement(found) ?: return null
        return if (best.agreeing * 2 > best.total) best.bounds else null
    }
}
