package com.agam.pixelhub.university

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

class UniversityStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "university.json") }
    private val tmp by lazy { File(folder.root, "university.json.tmp") }
    private val monday = LocalDate.of(2026, 11, 2)

    private val data = UniversityData(
        timetable = TimetableData(
            classes = listOf(
                ClassSession("Introduction to Widgets", monday.atTime(9, 15), monday.atTime(10, 10), "CS101", "Dr. Example", "E1-101", ClassMark.PRESENT),
                ClassSession("Widgets Lab", monday.atTime(11, 0)),
            ),
            from = monday,
            until = monday.plusDays(14),
            updatedAt = 1_000,
        ),
        attendance = AttendanceData(listOf(SubjectAttendance("Introduction to Widgets", 12, 20, "CS101")), updatedAt = 2_000),
        problem = SyncProblem(ProblemKind.OFFLINE, "No internet.", at = 3_000),
    )

    @Test fun savedDataComesBack() = runBlocking {
        UniversityStore(file).save(data)
        assertEquals(data, UniversityStore(file).load())
        assertFalse(tmp.exists())
    }

    @Test fun savingAgainReplacesIt() = runBlocking {
        val store = UniversityStore(file)
        store.save(data)
        store.save(data.copy(timetable = null, problem = null))
        assertEquals(data.copy(timetable = null, problem = null), store.load())
    }

    @Test fun missingOrDamagedFileIsEmpty() = runBlocking {
        val store = UniversityStore(file)
        assertEquals(UniversityData(), store.load())
        for (bad in listOf("", "{\"timetable\":{\"cla", "[]", "{\"problem\":{\"kind\":\"GONE\",\"message\":\"\",\"at\":1}}")) {
            file.writeText(bad)
            assertEquals(UniversityData(), store.load())
        }
    }

    @Test fun unknownKeysAreIgnored() = runBlocking {
        file.writeText("""{"later":1,"attendance":{"subjects":[],"updatedAt":5}}""")
        assertEquals(UniversityData(attendance = AttendanceData(emptyList(), 5)), UniversityStore(file).load())
    }

    @Test fun failedSaveIsReportedAndKeepsTheOldData() {
        val store = UniversityStore(file)
        runBlocking { store.save(data) }
        // A folder in the way of the temporary file makes the write fail.
        assertTrue(tmp.mkdir())
        assertThrows(IOException::class.java) { runBlocking { store.save(UniversityData()) } }
        assertEquals(data, runBlocking { store.load() })
    }

    @Test fun clearDeletesEverything() = runBlocking {
        val store = UniversityStore(file)
        store.save(data)
        tmp.writeText("left over")
        store.clear()
        assertFalse(file.exists() || tmp.exists())
        assertEquals(UniversityData(), store.load())
        store.clear()
    }
}
