package app.aroma.testing

import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

/** Monday, 23 November 2026, at half past six in the evening: when the tests take place. */
val MONDAY_EVENING: LocalDateTime = LocalDateTime.of(2026, 11, 23, 18, 30)

/**
 * A clock that stands at [start] and moves on a second at each reading, so what a test makes one
 * after another is apart in time, as when a person makes it.
 */
class SteppingClock(
    start: Instant = MONDAY_EVENING.atZone(ZoneId.systemDefault()).toInstant(),
    private val zone: ZoneId = ZoneId.systemDefault(),
) : Clock() {
    private val next = AtomicLong(start.toEpochMilli())

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = SteppingClock(Instant.ofEpochMilli(next.get()), zone)

    override fun instant(): Instant = Instant.ofEpochMilli(next.getAndAdd(STEP_MILLIS))

    private companion object {
        const val STEP_MILLIS = 1_000L
    }
}
