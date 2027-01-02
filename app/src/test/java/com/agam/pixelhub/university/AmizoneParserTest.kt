package com.agam.pixelhub.university

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Every name, code and room here is made up. */
class AmizoneParserTest {
    private val monday = LocalDate.of(2026, 11, 2)
    private val until = monday.plusDays(14)

    private val loginPage = """
        <html><body><form id="loginform" action="/">
        <input name="_UserName"><input name="_Password" type="password">
        </form></body></html>
    """

    private fun timetable(json: String) = AmizoneParser.timetable(json, monday, until)

    /** One class entry; [start] and [end] are raw JSON, so they can be null. */
    private fun entry(
        start: String = "\"2026/11/02 09:15:00 AM\"",
        end: String = "\"2026/11/02 10:10:00 AM\"",
        title: String = "Introduction to Widgets",
        color: String = "\"#3A87AD\"",
        type: String = "C",
    ) = """{"sType":"$type","title":"$title","CourseCode":"CS101","FacultyName":"Dr. Example","RoomNo":"E1-101",
        "start":$start,"end":$end,"AttndColor":$color}"""

    private fun startOf(raw: String) = timetable("[${entry(start = "\"$raw\"", end = "null")}]").single().start

    private fun assertUnreadable(vararg secrets: String, block: () -> Unit) {
        val e = assertThrows(UnreadablePageException::class.java) { block() }
        assertTrue(e.message!!.startsWith("Amizone's "))
        assertNull(e.cause)
        secrets.forEach { assertFalse(e.message!!.contains(it, ignoreCase = true)) }
    }

    // ---- login page ----

    @Test fun knowsTheLoginPage() {
        assertTrue(AmizoneParser.isLoginPage(loginPage))
        assertFalse(AmizoneParser.isLoginPage(home(row())))
        // The words alone aren't the form.
        assertFalse(AmizoneParser.isLoginPage("<p class=\"loginform\">loginform</p>"))
        assertFalse(AmizoneParser.isLoginPage(""))
    }

    @Test fun loginPageIsNeitherATimetableNorAttendance() {
        assertUnreadable("loginform", "_UserName") { timetable(loginPage) }
        assertUnreadable("loginform", "_UserName") { AmizoneParser.attendance(loginPage) }
    }

    // ---- timetable ----

    @Test fun readsAClass() {
        assertEquals(
            listOf(
                ClassSession(
                    title = "Introduction to Widgets",
                    start = LocalDateTime.of(2026, 11, 2, 9, 15),
                    end = LocalDateTime.of(2026, 11, 2, 10, 10),
                    code = "CS101",
                    faculty = "Dr. Example",
                    room = "E1-101",
                    mark = ClassMark.PENDING,
                ),
            ),
            timetable("[${entry()}]"),
        )
    }

    @Test fun readsBothDateFormats() {
        assertEquals(LocalDateTime.of(2026, 11, 3, 14, 15), startOf("2026/11/03 02:15:00 PM"))
        assertEquals(LocalDateTime.of(2026, 11, 3, 14, 15), startOf("2026/11/03 02:15:00 pm"))
        assertEquals(LocalDateTime.of(2026, 11, 3, 14, 15), startOf("2026-11-03 14:15:00"))
        assertEquals(LocalDateTime.of(2026, 11, 3, 0, 0), startOf("2026/11/03 12:00:00 AM"))
        assertEquals(LocalDateTime.of(2026, 11, 3, 12, 0), startOf("2026/11/03 12:00:00 PM"))
    }

    @Test fun unreadableTimesThrow() {
        for (raw in listOf("\"3rd of Nov\"", "\"2026/02/31 09:00:00 AM\"", "\"2026-11-03\"", "1762160000", "{}")) {
            assertUnreadable("Nov", "2026", "1762") { timetable("[${entry()},${entry(start = raw)}]") }
            assertUnreadable("Nov", "2026", "1762") { timetable("[${entry()},${entry(end = raw)}]") }
        }
    }

    @Test fun missingEndIsKeptAsUnknown() {
        assertNull(timetable("[${entry(end = "null")}]").single().end)
        assertNull(timetable("""[{"sType":"C","title":"Widgets","start":"2026-11-02 09:00:00"}]""").single().end)
    }

    @Test fun classWithoutAStartIsSkippedUnlessNoneHasOne() {
        assertEquals(listOf("Kept"), timetable("[${entry(start = "null")},${entry(title = "Kept")}]").map { it.title })
        assertUnreadable { timetable("[${entry(start = "null")}]") }
        assertUnreadable { timetable("""[{"sType":"C","title":"Widgets"},${entry(type = "H")}]""") }
    }

    @Test fun nullsMissingKeysAndNumbersAreFine() {
        val bare = """{"sType":"C","title":null,"CourseCode":null,"RoomNo":204,"extra":[1],"start":"2026-11-02 09:00:00"}"""
        assertEquals(
            ClassSession(title = "Class", start = LocalDateTime.of(2026, 11, 2, 9, 0), room = "204"),
            timetable("[$bare]").single(),
        )
        val noTitle = """{"sType":"C","title":" ","CourseCode":"CS101","start":"2026-11-02 09:00:00"}"""
        assertEquals("CS101", timetable("[$noTitle]").single().title)
    }

    @Test fun textLosesTagsEntitiesAndExtraSpaces() {
        val title = "<b>Widgets</b>  &amp;<br/>Gadgets&nbsp; "
        assertEquals("Widgets & Gadgets", timetable("[${entry(title = title)}]").single().title)
    }

    @Test fun readsEachColour() {
        fun mark(color: String) = timetable("[${entry(color = color)}]").single().mark
        assertEquals(ClassMark.ABSENT, mark("\"#F00\""))
        assertEquals(ClassMark.ABSENT, mark("\"#ff0000\""))
        assertEquals(ClassMark.PENDING, mark("\" #3a87ad \""))
        assertEquals(ClassMark.PRESENT, mark("\"#4FCC4F\""))
        assertEquals(ClassMark.UNKNOWN, mark("\"#123456\""))
        assertEquals(ClassMark.UNKNOWN, mark("null"))
    }

    @Test fun eventsAndHolidaysAreDropped() {
        val json = "[${entry(type = "E", title = "Fest")},${entry()},${entry(type = "H", title = "Holiday")}]"
        assertEquals(listOf("Introduction to Widgets"), timetable(json).map { it.title })
    }

    @Test fun onlyTheDaysAskedForAreKept() {
        val json = listOf(
            "2026-11-01 23:59:59", "2026-11-02 00:00:00", "2026-11-15 23:00:00", "2026-11-16 00:00:00",
        ).joinToString(",", "[", "]") { entry(start = "\"$it\"", end = "null") }
        assertEquals(
            listOf(LocalDateTime.of(2026, 11, 2, 0, 0), LocalDateTime.of(2026, 11, 15, 23, 0)),
            timetable(json).map { it.start },
        )
        // Readable, just for other days.
        assertEquals(emptyList<ClassSession>(), timetable("[${entry(start = "\"2026-10-30 09:00:00\"")}]"))
    }

    @Test fun sortsByStartThenTitle() {
        val late = "\"2026/11/02 01:00:00 PM\""
        val json = "[${entry(late, title = "B")},${entry(late, title = "A")},${entry(title = "C")}]"
        assertEquals(listOf("C", "A", "B"), timetable(json).map { it.title })
    }

    @Test fun noClassesIsARealAnswer() {
        assertEquals(emptyList<ClassSession>(), timetable("[]"))
        assertEquals(emptyList<ClassSession>(), timetable("[${entry(type = "E")},${entry(type = "H")}]"))
    }

    @Test fun otherAnswersThrow() {
        val answers = listOf(
            "", "null", "{}", "\"Secret\"", "Secret", "[", "[\"Secret\"]", "[null]", "[${entry()},1]",
            """{"error":"Secret"}""", """[{"title":"Secret"}]""", """[{"sType":null}]""", "[${entry(type = "Secret")}]",
        )
        answers.forEach { assertUnreadable("Secret") { timetable(it) } }
    }

    // ---- attendance ----

    private fun row(
        count: String = "\"12/20\"",
        code: String = "CS101",
        label: String = "$code Introduction to Widgets",
    ) = """<li><label><span class="lbl">$label</span><span class="sub-code">$code</span></label>
        <div class="pull-right class-count"><span>$count</span></div></li>"""

    private fun home(vararg rows: String) = """
        <html><body>
        <div class="widget-box"><div class="widget-header"><h4>My Tasks</h4></div>
          <ul id="tasks"><li><span class="lbl">Not a subject</span></li></ul></div>
        <div class="widget-box"><div class="widget-header"><h4><i></i> My Attendance</h4></div>
          <div class="widget-body"><ul id="tasks">${rows.joinToString("")}</ul></div></div>
        </body></html>
    """

    @Test fun readsSubjects() {
        val page = home(row(), row("7 / 7", "MA 102", "MA 102 Made-up Maths"))
        assertEquals(
            listOf(
                SubjectAttendance("Introduction to Widgets", 12, 20, "CS101"),
                SubjectAttendance("Made-up Maths", 7, 7, "MA 102"),
            ),
            AmizoneParser.attendance(page),
        )
    }

    @Test fun nameAndCodeStandInForEachOther() {
        fun subject(code: String, label: String) = AmizoneParser.attendance(home(row(code = code, label = label))).single()
        assertEquals("CS101", subject("CS101", "").name)
        assertEquals("CS101", subject("CS101", "CS101").name)
        // The code inside the label, with no space after it.
        assertEquals("Widgets Lab", subject("CS101", "<span>CS101</span>Widgets Lab").name)
        assertEquals(SubjectAttendance("Widgets", 12, 20, null), subject("", "CS101 Widgets"))
        assertUnreadable { subject("", "") }
    }

    @Test fun blankCountMeansNothingHeldYet() {
        val page = home(row(), row(" ", "CS102"), row("\"\"", "CS103"))
        assertEquals(listOf(20, 0, 0), AmizoneParser.attendance(page).map { it.held })
        assertUnreadable { AmizoneParser.attendance(home(row(""), row(" ", "CS102"))) }
    }

    @Test fun badCountsThrow() {
        for (bad in listOf("12", "12/", "a/b", "-1/20", "12.5/20", "1/2/3", "21/20", "12/99999999999", "60%")) {
            assertUnreadable("Widgets", "CS101", bad) { AmizoneParser.attendance(home(row(), row(bad))) }
        }
    }

    @Test fun missingBoxOrRowsThrow() {
        assertUnreadable { AmizoneParser.attendance("") }
        assertUnreadable { AmizoneParser.attendance(home()) }
        assertUnreadable("Widgets") { AmizoneParser.attendance(home(row()).replace("My Attendance", "Something else")) }
    }

    // ---- the live site's own layout (seen January 2027), with made-up content ----

    @Test fun readsALiveTimetableAnswer() {
        fun live(type: String, title: String, code: String, faculty: String, color: String) =
            """{"id":1,"title":"$title","start":"2026/11/02 02:15:00 PM","end":"2026/11/02 03:10:00 PM","color":"x","CourseCode":"$code","sType":"$type",
            "className":"x","FacultyName":"$faculty","RoomNo":"E1-1AB2","AttndColor":"$color","url":"","allDay":false}"""
        val json = "[${live("H", "New Year\\u0027s Day", "", "", "")}," +
            "${live("C", "Widgets", "CS101 ", "Prof.(Dr) Asha Example[123456]", "#3a87ad")}]"
        val session = timetable(json).single()
        assertEquals("CS101", session.code)
        assertEquals("Prof.(Dr) Asha Example", session.faculty)
        assertEquals(LocalDateTime.of(2026, 11, 2, 14, 15), session.start)
        assertEquals(ClassMark.PENDING, session.mark)
    }

    @Test fun readsALiveAttendanceBox() {
        val page = """
            <div class="widget-body"><h4 class="widget-header ">My Attendance</h4>
            <div class="widget-main scrollable"><ul id="tasks" class="item-list"><li class="item-green clearfix">
              <label class="inline"><span class="lbl"><span class="sub-code">CS101 </span>       Made-up Widgets</span></label>
              <div class="pull-right percentage"><span class="percent">87.50</span>%</div>
              <div class="pull-right class-count"><span>7/8  </span></div>
            </li></ul></div></div>
        """
        assertEquals(listOf(SubjectAttendance("Made-up Widgets", 7, 8, "CS101")), AmizoneParser.attendance(page))
    }
}
