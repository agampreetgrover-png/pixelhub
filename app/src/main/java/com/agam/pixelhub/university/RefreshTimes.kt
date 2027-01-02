package com.agam.pixelhub.university

import java.time.DayOfWeek
import java.time.ZonedDateTime

/** When Amizone is refreshed by itself: on weekdays, hourly through the college day and twice after it; at the weekend, once in the evening. */
object RefreshTimes {
    private val WEEKDAY_HOURS = (9..17) + listOf(20, 22)
    private val WEEKEND_HOURS = listOf(22)
    private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

    /** The first refresh time strictly after [after], in its time zone. */
    fun next(after: ZonedDateTime): ZonedDateTime =
        generateSequence(after.toLocalDate()) { it.plusDays(1) }
            // Built from the date and hour each time, so a clock change can't shift it.
            .flatMap { day ->
                val hours = if (day.dayOfWeek in WEEKEND) WEEKEND_HOURS else WEEKDAY_HOURS
                hours.asSequence().map { day.atTime(it, 0).atZone(after.zone) }
            }
            .first { it.isAfter(after) }
}
