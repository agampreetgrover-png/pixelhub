package com.agam.pixelhub.university

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

/** Pure timetable logic (unit-tested). */
object TimetableRules {
    /** How many days are fetched from [weekStart]: this week and next. */
    const val DAYS = 14L

    /** The Monday on or before [day]. */
    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /**
     * When a class ends, taken as an hour long if Amizone gives no usable end. Only for finding the
     * current class: never show it, as it can be a guess.
     */
    fun endsAt(session: ClassSession): LocalDateTime =
        session.end?.takeIf { it.isAfter(session.start) } ?: session.start.plusHours(1)

    fun isNow(session: ClassSession, now: LocalDateTime): Boolean =
        !now.isBefore(session.start) && now.isBefore(endsAt(session))

    /** The classes of one day, in order. */
    fun on(classes: List<ClassSession>, day: LocalDate): List<ClassSession> =
        classes.filter { it.start.toLocalDate() == day }.sortedBy { it.start }

    /**
     * The class going on (the one that started last, if they overlap), or else the next one on any
     * day. Null when none is left.
     */
    fun currentOrNext(classes: List<ClassSession>, now: LocalDateTime): ClassSession? =
        classes.filter { isNow(it, now) }.maxByOrNull { it.start }
            ?: classes.filter { it.start.isAfter(now) }.minByOrNull { it.start }
}
