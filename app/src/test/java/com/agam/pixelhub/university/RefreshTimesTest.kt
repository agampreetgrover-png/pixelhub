package com.agam.pixelhub.university

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RefreshTimesTest {
    private val india = ZoneId.of("Asia/Kolkata")

    /** 2–8 November 2026 is a Monday to Sunday. */
    private fun next(from: String, zone: ZoneId = india): String =
        RefreshTimes.next(LocalDateTime.parse(from).atZone(zone)).also { assertEquals(zone, it.zone) }
            .toLocalDateTime().toString()

    @Test fun hourlyThroughTheDay() {
        assertEquals("2026-11-02T09:00", next("2026-11-02T00:00"))
        assertEquals("2026-11-02T09:00", next("2026-11-02T08:59:59"))
        assertEquals("2026-11-02T13:00", next("2026-11-02T12:30"))
    }

    @Test fun exactlyOnATimeGivesTheOneAfter() {
        assertEquals("2026-11-02T10:00", next("2026-11-02T09:00"))
        assertEquals("2026-11-02T10:00", next("2026-11-02T09:00:00.001"))
    }

    @Test fun twiceInTheEvening() {
        assertEquals("2026-11-02T20:00", next("2026-11-02T17:00"))
        assertEquals("2026-11-02T22:00", next("2026-11-02T20:00"))
        assertEquals("2026-11-03T09:00", next("2026-11-02T22:00"))
    }

    @Test fun onlyTenInTheEveningAtTheWeekend() {
        assertEquals("2026-11-06T22:00", next("2026-11-06T21:00"))
        assertEquals("2026-11-07T22:00", next("2026-11-06T22:00"))
        assertEquals("2026-11-07T22:00", next("2026-11-07T10:30"))
        assertEquals("2026-11-08T22:00", next("2026-11-07T22:00"))
        assertEquals("2026-11-09T09:00", next("2026-11-08T22:00"))
        assertEquals("2026-11-09T09:00", next("2026-11-08T23:59"))
    }

    @Test fun aWeekHasElevenTimesAWeekdayAndOneADayAtTheWeekend() {
        val monday = LocalDateTime.parse("2026-11-02T00:00").atZone(india)
        val week = generateSequence(RefreshTimes.next(monday)) { RefreshTimes.next(it) }
            .takeWhile { it.isBefore(monday.plusWeeks(1)) }.toList()
        assertEquals(57, week.size)
        assertEquals(
            listOf(9, 10, 11, 12, 13, 14, 15, 16, 17, 20, 22),
            week.take(11).map { it.hour },
        )
        assertEquals(listOf(22, 22), week.takeLast(2).map { it.hour })
    }

    @Test fun clockChangeKeepsTheWallClockTime() {
        // New York goes back an hour on Sunday 1 November 2026 and forward on Sunday 14 March 2027.
        val newYork = ZoneId.of("America/New_York")
        assertEquals("2026-11-01T22:00", next("2026-10-31T22:00", newYork))
        assertEquals("2027-03-14T22:00", next("2027-03-13T22:00", newYork))
        // Cairo's clocks change on a Friday, a refresh day: 24 April 2026 at midnight.
        assertEquals("2026-04-24T09:00", next("2026-04-23T22:00", ZoneId.of("Africa/Cairo")))
    }
}
