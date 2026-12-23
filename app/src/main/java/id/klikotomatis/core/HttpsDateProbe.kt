package id.klikotomatis.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Membaca header `Date` lewat satu koneksi yang dijaga tetap terbuka, jadi yang terukur hanya
 * perjalanan pulang-pergi (bukan DNS + jabat tangan TLS). Memakai `HEAD` supaya tidak mengunduh apa pun.
 */
class HttpsDateProbe(
    private val host: String,
    private val clock: MonoClock,
    private val connect: () -> Socket = { openTls(host) },
) : DateProbe, Closeable {

    private var socket: Socket? = null

    override fun sample(): DateSample {
        val s = socket ?: connect().also { socket = it }
        try {
            val request = "HEAD / HTTP/1.1\r\nHost: $host\r\nUser-Agent: KlikOtomatis\r\n" +
                "Accept: */*\r\nConnection: keep-alive\r\n\r\n"
            val out = s.getOutputStream()
            val sent = clock.now()
            out.write(request.toByteArray(Charsets.US_ASCII))
            out.flush()
            val input = s.getInputStream()
            val first = input.read()
            val received = clock.now()
            if (first < 0) throw IOException("Koneksi ditutup server")
            val headers = readHeaders(input, first)
            if (headers["connection"].equals("close", ignoreCase = true)) close()
            val date = headers["date"] ?: throw IOException("Header Date tidak ada")
            return DateSample(sent, received, parseHttpDate(date))
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    override fun close() {
        try {
            socket?.close()
        } catch (_: IOException) {
        }
        socket = null
    }

    private fun readHeaders(input: InputStream, first: Int): Map<String, String> {
        val raw = StringBuilder().append(first.toChar())
        while (!raw.endsWith("\r\n\r\n")) {
            val c = input.read()
            if (c < 0) throw IOException("Jawaban terpotong")
            raw.append(c.toChar())
            if (raw.length > MAX_HEADER_BYTES) throw IOException("Header terlalu besar")
        }
        return raw.lineSequence().drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null
            else line.substring(0, colon).trim().lowercase(Locale.ROOT) to line.substring(colon + 1).trim()
        }.toMap()
    }

    companion object {
        private const val MAX_HEADER_BYTES = 64 * 1024
        private const val TIMEOUT_MS = 4000

        fun parseHttpDate(value: String): Long = try {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
        } catch (e: DateTimeParseException) {
            throw IOException("Header Date tidak valid: $value", e)
        }

        private fun openTls(host: String): Socket {
            val plain = Socket()
            try {
                plain.tcpNoDelay = true
                plain.soTimeout = TIMEOUT_MS
                plain.connect(InetSocketAddress(host, 443), TIMEOUT_MS)
                val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(plain, host, 443, true) as SSLSocket
                tls.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.session)) {
                    throw IOException("Sertifikat tidak cocok untuk $host")
                }
                return tls
            } catch (e: IOException) {
                plain.close()
                throw e
            }
        }
    }
}
