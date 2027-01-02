package com.agam.pixelhub.university

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * Reads Amizone's pages (unit-tested). Anything unexpected throws [UnreadablePageException] rather
 * than coming back as an empty answer, which would replace good data. JSON and date errors quote
 * the text they failed on, so they are never passed on.
 */
object AmizoneParser {
    /** True for the login form, which Amizone also sends in place of any page once logged out. */
    fun isLoginPage(html: String): Boolean = Jsoup.parse(html).getElementById("loginform") != null

    /**
     * The classes in a GetDiaryEvents answer that start on the days from [from] up to, not
     * including, [until]; the endpoint can add neighbouring days. An empty list is a real answer.
     */
    fun timetable(json: String, from: LocalDate, until: LocalDate): List<ClassSession> {
        val root = try {
            Json.parseToJsonElement(json)
        } catch (_: SerializationException) {
            null
        }
        val entries = (root as? JsonArray ?: unreadable(TIMETABLE)).map { it as? JsonObject ?: unreadable(TIMETABLE) }
        val types = entries.map { it.text("sType")?.trim() }
        if (entries.isNotEmpty() && types.none { it in KNOWN_TYPES }) unreadable(TIMETABLE)

        val classEntries = entries.filterIndexed { i, _ -> types[i] == CLASS }
        // A class without a start can't be placed on a day.
        val classes = classEntries.mapNotNull { entry -> entry.time("start")?.let { entry.toSession(it) } }
        if (classEntries.isNotEmpty() && classes.isEmpty()) unreadable(TIMETABLE)
        return classes
            .filter { it.start.toLocalDate() >= from && it.start.toLocalDate() < until }
            .sortedWith(compareBy({ it.start }, { it.title }))
    }

    /** The subjects in the "My Attendance" box of the /Home page. */
    fun attendance(html: String): List<SubjectAttendance> {
        val header = Jsoup.parse(html).select(".widget-header").firstOrNull { "My Attendance" in it.text() }
        val rows = header?.parent()?.select("ul#tasks li").orEmpty()
        // A blank count is a subject with nothing held yet, but a page of only those is a broken one.
        if (rows.all { it.countText().isEmpty() }) unreadable(ATTENDANCE)
        return rows.map { it.toSubject() }
    }

    private const val TIMETABLE = "Amizone's timetable looks different from what PixelHub expects."
    private const val ATTENDANCE = "Amizone's attendance page looks different from what PixelHub expects."

    private const val CLASS = "C"
    /** Class, event and holiday. */
    private val KNOWN_TYPES = setOf(CLASS, "E", "H")

    // Strict, or 31 February would quietly become the 28th.
    private val TIMES = listOf("uuuu/MM/dd hh:mm:ss a", "uuuu-MM-dd HH:mm:ss").map {
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it)
            .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    }

    private val COUNT = Regex("([0-9]+)\\s*/\\s*([0-9]+)")

    /** The staff number after a name: "Dr Example[123456]" or "Dr Example (12345)". */
    private val STAFF_ID = Regex("\\s*[\\[(][0-9]+[])]")

    private fun unreadable(message: String): Nothing = throw UnreadablePageException(message)

    private fun JsonObject.toSession(start: LocalDateTime): ClassSession {
        val code = clean(text("CourseCode"))
        return ClassSession(
            title = clean(text("title")) ?: code ?: "Class",
            start = start,
            end = time("end"),
            code = code,
            faculty = clean(text("FacultyName")?.replace(STAFF_ID, "")),
            room = clean(text("RoomNo")),
            mark = when (text("AttndColor")?.trim()?.uppercase(Locale.ROOT)) {
                "#F00", "#FF0000" -> ClassMark.ABSENT
                "#3A87AD" -> ClassMark.PENDING
                "#4FCC4F" -> ClassMark.PRESENT
                else -> ClassMark.UNKNOWN
            },
        )
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    /** Null when the time is left out; one that is there but unreadable throws, so no class just vanishes. */
    private fun JsonObject.time(key: String): LocalDateTime? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        val raw = (value as? JsonPrimitive ?: unreadable(TIMETABLE)).content.trim()
        if (raw.isEmpty()) return null
        return TIMES.firstNotNullOfOrNull { parseTime(raw, it) } ?: unreadable(TIMETABLE)
    }

    private fun parseTime(raw: String, format: DateTimeFormatter): LocalDateTime? = try {
        LocalDateTime.parse(raw, format)
    } catch (_: DateTimeParseException) {
        null
    }

    /** Plain text without tags, entities or repeated spaces; null when nothing is left. */
    private fun clean(raw: String?): String? = raw?.let { Jsoup.parse(it).text().trim() }?.ifEmpty { null }

    private fun Element.textOf(selector: String): String = selectFirst(selector)?.text()?.trim().orEmpty()

    /** "12/20", which Amizone puts in double quotes. */
    private fun Element.countText(): String =
        textOf("div.class-count span").trim { it.isWhitespace() || it == '"' }

    private fun Element.toSubject(): SubjectAttendance {
        val code = textOf("span.sub-code")
        // The label is the code, a space and the name.
        val label = textOf("span.lbl")
        val name = when {
            code.isNotEmpty() && label.startsWith(code) -> label.removePrefix(code).trim()
            else -> label.substringAfter(' ').trim()
        }.ifEmpty { code }
        if (name.isEmpty()) unreadable(ATTENDANCE)

        val count = countText()
        val (attended, held) = if (count.isEmpty()) {
            0 to 0
        } else {
            val numbers = COUNT.matchEntire(count)?.destructured?.toList()?.mapNotNull { it.toIntOrNull() }
            if (numbers?.size != 2 || numbers[0] > numbers[1]) unreadable(ATTENDANCE)
            numbers[0] to numbers[1]
        }
        return SubjectAttendance(name = name, attended = attended, held = held, code = code.ifEmpty { null })
    }
}
