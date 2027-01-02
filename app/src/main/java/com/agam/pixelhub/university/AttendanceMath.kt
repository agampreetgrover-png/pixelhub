package com.agam.pixelhub.university

/** Pure attendance maths (unit-tested). Whole numbers only, so exactly 75% counts as 75%. */
object AttendanceMath {
    /** The attendance the university asks for, in percent: 3 classes out of every 4. */
    const val TARGET_PERCENT = 75

    /** Rounded down, so 74.9% never reads as 75%; null when nothing was held. */
    fun percent(attended: Int, held: Int): Int? = percent(attended.toLong(), held.toLong())

    /** How many of the next classes can be missed in a row without dropping below the target. */
    fun canMiss(attended: Int, held: Int): Int {
        if (held == 0) return 0
        // attended / (held + m) >= 3/4, solved for m.
        return ((4L * attended - 3L * held) / 3).coerceAtLeast(0).toInt()
    }

    /** How many of the next classes must be attended in a row to get back to the target. */
    fun mustAttend(attended: Int, held: Int): Int {
        if (held == 0) return 0
        // (attended + n) / (held + n) >= 3/4, solved for n.
        return (3L * held - 4L * attended).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    }

    /** All subjects together, by classes: a subject with more classes counts for more. */
    fun overallPercent(subjects: List<SubjectAttendance>): Int? =
        percent(subjects.sumOf { it.attended.toLong() }, subjects.sumOf { it.held.toLong() })

    private fun percent(attended: Long, held: Long): Int? =
        if (held == 0L) null else (attended * 100 / held).toInt()
}
