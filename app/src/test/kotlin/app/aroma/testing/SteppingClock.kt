package app.aroma.testing

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class SteppingClock(
    start: Instant = LocalDateTime.of(2026, 11, 23, 18, 30).atZone(ZoneId.systemDefault()).toInstant(),
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val step: Duration = Duration.ofSeconds(1),
) : Clock() {
    private var next = start

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = throw UnsupportedOperationException()

    @Synchronized
    override fun instant(): Instant = next.also { next += step }
}
