package id.klikotomatis.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Semua jadwal dibaca sebagai WIB, apa pun zona waktu HP. */
object Schedule {
    val WIB: ZoneId = ZoneId.of("Asia/Jakarta")
    private val full = DateTimeFormatter.ofPattern("dd-MM-uuuu '||' HH:mm:ss.SSS")
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    fun format(at: LocalDateTime): String = full.format(at)
    fun parse(text: String): LocalDateTime = LocalDateTime.parse(text.trim(), full)
    fun toEpochNanos(at: LocalDateTime): Long {
        val i = at.atZone(WIB).toInstant()
        return i.epochSecond * NANOS_PER_SEC + i.nano
    }

    fun fromEpochNanos(epochNanos: Long): LocalDateTime = LocalDateTime.ofInstant(
        Instant.ofEpochSecond(Math.floorDiv(epochNanos, NANOS_PER_SEC), Math.floorMod(epochNanos, NANOS_PER_SEC)),
        WIB,
    )

    fun formatClock(epochNanos: Long): String = clock.format(fromEpochNanos(epochNanos))
    fun formatTime(at: LocalDateTime): String = clock.format(at)

    /** 11:59:59.858 menjadi 12:00:00.000: jam mulai yang dimaksud oleh waktu klik manual. */
    fun nextWholeSecond(at: LocalDateTime): LocalDateTime = if (at.nano == 0) at else at.withNano(0).plusSeconds(1)

    /** Kemunculan [time] berikutnya setelah [now]. */
    fun next(now: LocalDateTime, time: LocalTime): LocalDateTime {
        val today = now.toLocalDate().atTime(time)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /** Hitung mundur ringkas, mis. `2 hr 03:04:05`. */
    fun formatRemaining(nanos: Long): String {
        val s = (nanos.coerceAtLeast(0) + NANOS_PER_SEC - 1) / NANOS_PER_SEC
        val hms = "%02d:%02d:%02d".format(s % 86400 / 3600, s % 3600 / 60, s % 60)
        return if (s >= 86400) "${s / 86400} hr $hms" else hms
    }
}
