package com.agam.pixelhub.university

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TimetableRulesTest {
    private val monday = LocalDate.of(2026, 11, 2)

    private fun at(hour: Int, minute: Int = 0, day: LocalDate = monday): LocalDateTime = day.atTime(hour, minute)

    private fun session(title: String, start: LocalDateTime, end: LocalDateTime? = start.plusMinutes(55)) =
        ClassSession(title = title, start = start, end = end)

    private val first = session("First", at(9))
    private val second = session("Second", at(11))
    private val tomorrow = session("Tomorrow", at(9, day = monday.plusDays(1)))
    private val classes = listOf(tomorrow, second, first)

    @Test fun weekStartsOnMonday() {
        assertEquals(monday, TimetableRules.weekStart(monday))
        assertEquals(monday, TimetableRules.weekStart(monday.plusDays(6)))
        assertEquals(monday.plusDays(7), TimetableRules.weekStart(monday.plusDays(7)))
    }

    @Test fun missingOrImpossibleEndCountsAsAnHour() {
        assertEquals(at(9, 55), TimetableRules.endsAt(first))
        assertEquals(at(10), TimetableRules.endsAt(session("No end", at(9), end = null)))
        assertEquals(at(10), TimetableRules.endsAt(session("Same", at(9), end = at(9))))
        assertEquals(at(10), TimetableRules.endsAt(session("Backwards", at(9), end = at(8))))
    }

    @Test fun nowRunsFromTheStartUpToTheEnd() {
        assertFalse(TimetableRules.isNow(first, at(8, 59)))
        assertTrue(TimetableRules.isNow(first, at(9)))
        assertTrue(TimetableRules.isNow(first, at(9, 54)))
        assertFalse(TimetableRules.isNow(first, at(9, 55)))
        assertTrue(TimetableRules.isNow(session("No end", at(9), end = null), at(9, 59)))
    }

    @Test fun oneDayInOrder() {
        assertEquals(listOf(first, second), TimetableRules.on(classes, monday))
        assertEquals(listOf(tomorrow), TimetableRules.on(classes, monday.plusDays(1)))
        assertEquals(emptyList<ClassSession>(), TimetableRules.on(classes, monday.plusDays(2)))
    }

    @Test fun currentClassThenTheNextOne() {
        assertEquals(first, TimetableRules.currentOrNext(classes, at(8)))
        assertEquals(first, TimetableRules.currentOrNext(classes, at(9, 30)))
        // In the gap between two classes.
        assertEquals(second, TimetableRules.currentOrNext(classes, at(10, 30)))
        // After the day's last class.
        assertEquals(tomorrow, TimetableRules.currentOrNext(classes, at(18)))
        assertNull(TimetableRules.currentOrNext(classes, at(18, day = monday.plusDays(1))))
        assertNull(TimetableRules.currentOrNext(emptyList(), at(9)))
    }

    @Test fun overlappingClassesShowTheLatestStarted() {
        val long = session("Long lab", at(9), end = at(12))
        assertEquals(second, TimetableRules.currentOrNext(listOf(second, long), at(11, 10)))
        assertEquals(long, TimetableRules.currentOrNext(listOf(second, long), at(10, 30)))
    }
}
