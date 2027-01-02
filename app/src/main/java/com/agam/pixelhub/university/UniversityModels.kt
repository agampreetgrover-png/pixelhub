@file:UseSerializers(LocalDateSerializer::class, LocalDateTimeSerializer::class)

package com.agam.pixelhub.university

import android.content.Context
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate
import java.time.LocalDateTime

/** How Amizone marked you for one class; UNKNOWN when it gives no colour, or a new one. */
enum class ClassMark { PRESENT, ABSENT, PENDING, UNKNOWN }

/** One class in the timetable. Times are wall-clock, as Amizone prints them. */
@Serializable
data class ClassSession(
    val title: String,
    val start: LocalDateTime,
    /** Null when Amizone leaves it out; see [TimetableRules.endsAt]. */
    val end: LocalDateTime? = null,
    val code: String? = null,
    val faculty: String? = null,
    val room: String? = null,
    val mark: ClassMark = ClassMark.UNKNOWN,
)

/** The classes of the days from [from] up to, not including, [until]. Outside them nothing is known. */
@Serializable
data class TimetableData(
    val classes: List<ClassSession>,
    val from: LocalDate,
    val until: LocalDate,
    /** When it was read from Amizone, epoch millis. */
    val updatedAt: Long,
)

@Serializable
data class SubjectAttendance(
    val name: String,
    val attended: Int,
    val held: Int,
    val code: String? = null,
)

@Serializable
data class AttendanceData(
    val subjects: List<SubjectAttendance>,
    /** When it was read from Amizone, epoch millis. */
    val updatedAt: Long,
)

/** Why the last refresh didn't fully work. Screens choose the way forward from the kind. */
enum class ProblemKind {
    /** No connection, or Amizone didn't answer in time. */
    OFFLINE,
    /** Amizone answered with an error page. */
    SITE_ERROR,
    /** Amizone has logged the user out, or wants its Cloudflare check tapped: open the login page. */
    NEEDS_USER,
    /** Amizone's page no longer looks the way PixelHub expects. */
    UNREADABLE,
    /** Android stopped the refresh, or something unexpected went wrong. */
    OTHER,
}

/** [message] is a full sentence for the user. It never holds the ID, password or page contents. */
@Serializable
data class SyncProblem(val kind: ProblemKind, val message: String, val at: Long)

/** Everything kept in the cache file. A null part has never been read. */
@Serializable
data class UniversityData(
    val timetable: TimetableData? = null,
    val attendance: AttendanceData? = null,
    /** The last refresh's problem; null once a refresh fully works. Either part may still be new. */
    val problem: SyncProblem? = null,
) {
    /** "Last updated" for both together: the older of the two. */
    val updatedAt: Long? get() = listOfNotNull(timetable?.updatedAt, attendance?.updatedAt).minOrNull()
}

/** What a running refresh is doing. */
enum class SyncStep { OPENING, TIMETABLE, ATTENDANCE }

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data class Running(val step: SyncStep) : SyncStatus
}

/** What the screens show. Never log it: it holds the Amizone ID. */
data class UniversityState(
    /** False until the saved data has been read; screens wait instead of flashing "Connect". */
    val loaded: Boolean = false,
    /** The saved Amizone ID; null when not connected. */
    val userId: String? = null,
    val data: UniversityData = UniversityData(),
    val sync: SyncStatus = SyncStatus.Idle,
) {
    val connected: Boolean get() = userId != null
}

/**
 * What the screens need from the Amizone connection. Calls return at once and finish even if the
 * screen goes away; results arrive in [state]. Implemented by UniversityRepository.
 */
interface UniversitySource {
    val state: StateFlow<UniversityState>

    /** Saves the login (also used to correct it) and turns the schedule on; [openLogin] comes next. */
    fun connect(userId: String, password: String)

    /** Refreshes now. Joins a refresh that is already running; does nothing when not connected. */
    fun refresh()

    /** Opens Amizone's own login page, filled in, for the user to tap "Login"; then it refreshes. */
    fun openLogin(context: Context)

    /** Deletes the password, the Amizone session, the saved data and the schedule. */
    fun disconnect()
}

/** An Amizone page that isn't in the expected form. [message] is for the user: no page contents. */
class UnreadablePageException(message: String) : Exception(message)

internal object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

internal object LocalDateTimeSerializer : KSerializer<LocalDateTime> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDateTime", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDateTime) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDateTime = LocalDateTime.parse(decoder.decodeString())
}
