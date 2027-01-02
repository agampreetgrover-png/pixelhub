package com.agam.pixelhub.ui.university

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.agam.pixelhub.ui.Fmt
import com.agam.pixelhub.ui.alarms.dawnCard
import com.agam.pixelhub.ui.theme.Hub
import com.agam.pixelhub.ui.theme.HubType
import com.agam.pixelhub.university.AttendanceMath
import com.agam.pixelhub.university.ClassMark
import com.agam.pixelhub.university.ClassSession
import com.agam.pixelhub.university.ProblemKind
import com.agam.pixelhub.university.SubjectAttendance
import com.agam.pixelhub.university.SyncStep

// ---------------------------------------------------------------------------------------------
// Words shared by the University page, the Home card and Settings
// ---------------------------------------------------------------------------------------------

internal const val SEP = " · "

/** What a running refresh is doing, in words. */
internal val SyncStep.label: String
    get() = when (this) {
        SyncStep.OPENING -> "Opening Amizone"
        SyncStep.TIMETABLE -> "Reading the timetable"
        SyncStep.ATTENDANCE -> "Reading attendance"
    }

/** A problem in a few words, for the Home card; the page shows its full message. */
internal val ProblemKind.shortLabel: String
    get() = when (this) {
        ProblemKind.OFFLINE -> "Couldn't reach Amizone"
        ProblemKind.SITE_ERROR -> "Amizone had an error"
        ProblemKind.NEEDS_USER -> "Amizone needs you to log in"
        ProblemKind.UNREADABLE -> "Couldn't read Amizone's page"
        ProblemKind.OTHER -> "The last refresh didn't finish"
    }

internal fun updatedText(context: Context, at: Long): String = "Last updated ${Fmt.whenText(context, at)}"

/** "9:15 AM – 10:10 AM", or just the start when Amizone gives no usable end. */
internal fun timeText(context: Context, session: ClassSession): String {
    val start = Fmt.time(context, session.start.toLocalTime())
    val end = session.end?.takeIf { it.isAfter(session.start) } ?: return start
    return "$start – ${Fmt.time(context, end.toLocalTime())}"
}

/** Whether [percent] is below the attendance target; false while nothing has been held. */
internal fun belowTarget(percent: Int?): Boolean = percent != null && percent < AttendanceMath.TARGET_PERCENT

/** What the numbers mean for the next classes: "Can miss 2", "Attend next 3". */
internal fun attendanceAdvice(subject: SubjectAttendance): String {
    val percent = AttendanceMath.percent(subject.attended, subject.held)
    val canMiss = AttendanceMath.canMiss(subject.attended, subject.held)
    return when {
        percent == null -> "No classes held yet"
        belowTarget(percent) -> "Attend next ${AttendanceMath.mustAttend(subject.attended, subject.held)}"
        canMiss == 0 -> "Can't miss the next one"
        else -> "Can miss $canMiss"
    }
}

// ---------------------------------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------------------------------

/**
 * One class: its time, title, room, faculty and how you were marked. [label] ("Now" or "Next")
 * lifts the row onto a tint with a pill. Long names wrap rather than being cut.
 */
@Composable
internal fun ClassRow(session: ClassSession, time: String, label: String?, modifier: Modifier = Modifier) {
    val c = Hub.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (label != null) c.dawnSoft else Color.Transparent)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(time, style = HubType.clockSmall, color = c.ink, modifier = Modifier.weight(1f))
            if (label != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    label,
                    style = HubType.small.copy(fontWeight = FontWeight.Medium),
                    color = c.onDawn,
                    maxLines = 1,
                    modifier = Modifier.clip(CircleShape).background(c.dawnCard).padding(horizontal = 10.dp, vertical = 2.dp),
                )
            }
        }
        Text(session.title, style = HubType.bodyStrong, color = c.ink)
        session.room?.let { IconLine(Icons.Outlined.Place, "Room", it) }
        session.faculty?.let { IconLine(Icons.Outlined.Person, "Faculty", it) }
        when (session.mark) {
            ClassMark.PRESENT -> IconLine(Icons.Outlined.CheckCircle, null, "Present", c.ok)
            ClassMark.ABSENT -> IconLine(Icons.Outlined.Cancel, null, "Absent", c.danger)
            ClassMark.PENDING -> IconLine(Icons.Outlined.Schedule, null, "Not marked yet")
            ClassMark.UNKNOWN -> IconLine(Icons.Outlined.RemoveCircleOutline, null, "No attendance mark")
        }
    }
}

/** A small icon and its text; [description] says what the text is when the icon alone tells it. */
@Composable
private fun IconLine(icon: ImageVector, description: String?, text: String, color: Color = Hub.colors.inkMuted) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = description, tint = color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = HubType.small, color = color)
    }
}

/** One subject: name and code, attended out of held, the percentage and what it allows. */
@Composable
internal fun SubjectRow(subject: SubjectAttendance, modifier: Modifier = Modifier) {
    val c = Hub.colors
    val percent = AttendanceMath.percent(subject.attended, subject.held)
    val below = belowTarget(percent)
    Row(
        modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(subject.name, style = HubType.bodyStrong, color = c.ink)
            subject.code?.let { Text(it, style = HubType.small, color = c.inkMuted) }
            Text(attendanceAdvice(subject), style = HubType.small, color = if (below) c.danger else c.inkMuted)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (percent != null) {
                Text("$percent%", style = HubType.section, color = if (below) c.danger else c.ink, maxLines = 1)
            }
            Text(
                "${subject.attended}/${subject.held}",
                style = HubType.small.copy(fontFeatureSettings = "tnum"),
                color = c.inkMuted,
                maxLines = 1,
                modifier = Modifier.semantics { contentDescription = "${subject.attended} of ${subject.held} attended" },
            )
        }
    }
}

/** An icon in the round well that starts a row of the Home card. */
@Composable
internal fun RowWell(icon: ImageVector) {
    val c = Hub.colors
    Box(Modifier.size(42.dp).clip(CircleShape).background(c.well), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = c.ink, modifier = Modifier.size(20.dp))
    }
}

/** A heading and one sentence, for a part that has nothing to show yet. */
@Composable
internal fun NoteBlock(title: String, body: String?, modifier: Modifier = Modifier) {
    val c = Hub.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(title, style = HubType.section, color = c.ink)
        if (body != null) {
            Spacer(Modifier.height(4.dp))
            Text(body, style = HubType.body, color = c.inkMuted)
        }
    }
}
