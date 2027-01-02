package com.agam.pixelhub.university

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AttendanceMathTest {
    private fun subject(attended: Int, held: Int) = SubjectAttendance("Widgets", attended, held)

    @Test fun percentRoundsDown() {
        assertEquals(75, AttendanceMath.percent(3, 4))
        assertEquals(74, AttendanceMath.percent(749, 1000))
        assertEquals(0, AttendanceMath.percent(0, 5))
        assertEquals(100, AttendanceMath.percent(5, 5))
        assertNull(AttendanceMath.percent(0, 0))
        assertEquals(100, AttendanceMath.percent(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test fun aroundTheTarget() {
        // Exactly 75%: nothing to spare, nothing owed.
        assertEquals(0, AttendanceMath.canMiss(15, 20))
        assertEquals(0, AttendanceMath.mustAttend(15, 20))
        // Just above, but missing one would still drop below.
        assertEquals(0, AttendanceMath.canMiss(16, 21))
        assertEquals(1, AttendanceMath.canMiss(18, 23))
        // Just below.
        assertEquals(0, AttendanceMath.canMiss(14, 19))
        assertEquals(1, AttendanceMath.mustAttend(14, 19))
    }

    @Test fun nothingHeldOrAttended() {
        assertEquals(0, AttendanceMath.canMiss(0, 0))
        assertEquals(0, AttendanceMath.mustAttend(0, 0))
        assertEquals(0, AttendanceMath.canMiss(0, 4))
        assertEquals(12, AttendanceMath.mustAttend(0, 4))
        assertEquals(3, AttendanceMath.canMiss(9, 9))
        assertEquals(0, AttendanceMath.mustAttend(9, 9))
    }

    @Test fun matchesCountingOneClassAtATime() {
        fun ok(attended: Int, held: Int) = attended * 100 >= AttendanceMath.TARGET_PERCENT * held
        for (held in 1..40) for (attended in 0..held) {
            var miss = 0
            while (ok(attended, held + miss + 1)) miss++
            var attend = 0
            while (!ok(attended + attend, held + attend)) attend++
            assertEquals("can miss at $attended/$held", miss, AttendanceMath.canMiss(attended, held))
            assertEquals("must attend at $attended/$held", attend, AttendanceMath.mustAttend(attended, held))
        }
    }

    @Test fun overallCountsClassesNotSubjects() {
        // 50% of 2 and 100% of 8 is 9 of 10, not the 75% average.
        assertEquals(90, AttendanceMath.overallPercent(listOf(subject(1, 2), subject(8, 8), subject(0, 0))))
        assertNull(AttendanceMath.overallPercent(listOf(subject(0, 0))))
        assertNull(AttendanceMath.overallPercent(emptyList()))
    }
}
