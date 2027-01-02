package com.agam.pixelhub.ui.university

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agam.pixelhub.ui.Fmt
import com.agam.pixelhub.ui.calendar.EventMetaStyle
import com.agam.pixelhub.ui.calendar.EventTitleStyle
import com.agam.pixelhub.ui.calendar.SmallInkButton
import com.agam.pixelhub.ui.calendar.rememberNow
import com.agam.pixelhub.ui.hubCard
import com.agam.pixelhub.ui.motion.LocalReducedMotion
import com.agam.pixelhub.ui.motion.Motion
import com.agam.pixelhub.ui.motion.pressable
import com.agam.pixelhub.ui.theme.Hub
import com.agam.pixelhub.ui.theme.HubType
import com.agam.pixelhub.university.AttendanceMath
import com.agam.pixelhub.university.SyncStatus
import com.agam.pixelhub.university.TimetableRules
import com.agam.pixelhub.university.UniversitySource
import com.agam.pixelhub.university.UniversityState
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Kept while the saved data is read, so Home doesn't jump when it arrives. */
private val BodyHeight = 78.dp

/** What the card is showing; each swaps for the next as a whole. */
private enum class CardState { LOADING, NOT_CONNECTED, CONNECTED }

private val UniversityState.card: CardState
    get() = when {
        !loaded -> CardState.LOADING
        !connected -> CardState.NOT_CONNECTED
        else -> CardState.CONNECTED
    }

/** The current or next class and the overall attendance on Home. Tapping it opens the page. */
@Composable
fun UniversityHomeCard(
    university: UniversitySource,
    onOpen: () -> Unit,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Hub.colors
    val reduced = LocalReducedMotion.current
    val state by university.state.collectAsStateWithLifecycle()
    val now = rememberNow()
    Column(
        modifier
            .fillMaxWidth()
            .hubCard(c.raised)
            .padding(horizontal = 6.dp, vertical = 10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("University", style = HubType.section, color = c.ink, modifier = Modifier.weight(1f))
            Text(
                "View all",
                style = HubType.small,
                color = c.inkMuted,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .pressable(onClick = onOpen, onClickLabel = "Open University")
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        AnimatedContent(
            targetState = state,
            contentKey = { it.card },
            transitionSpec = {
                if (reduced) {
                    (fadeIn(tween(120)) togetherWith fadeOut(tween(80)))
                        .using(SizeTransform(clip = false) { _, _ -> snap() })
                } else {
                    (fadeIn(tween(180, delayMillis = 40)) togetherWith fadeOut(tween(90)))
                        .using(SizeTransform(clip = false) { _, _ -> tween(220, easing = Motion.EaseOut) })
                }
            },
            label = "university",
        ) { shown ->
            when (shown.card) {
                CardState.LOADING -> Spacer(Modifier.fillMaxWidth().heightIn(min = BodyHeight))
                CardState.NOT_CONNECTED -> ConnectRow(onConnect)
                CardState.CONNECTED -> ConnectedBody(shown, now, onOpen)
            }
        }
    }
}

@Composable
private fun ConnectRow(onConnect: () -> Unit) {
    val c = Hub.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowWell(Icons.Outlined.School)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Connect Amizone", style = EventTitleStyle, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("See your classes and attendance here", style = EventMetaStyle, color = c.inkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        SmallInkButton("Connect", onClick = onConnect)
    }
}

@Composable
private fun ConnectedBody(state: UniversityState, nowMillis: Long, onOpen: () -> Unit) {
    val c = Hub.colors
    val context = LocalContext.current
    val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
    val timetable = state.data.timetable
    val session = timetable?.let { TimetableRules.currentOrNext(it.classes, now) }
    val percent = state.data.attendance?.let { AttendanceMath.overallPercent(it.subjects) }
    val running = state.sync as? SyncStatus.Running
    val problem = state.data.problem.takeIf { running == null }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = BodyHeight)
            .clip(RoundedCornerShape(18.dp))
            .pressable(onClick = onOpen, pressedScale = 0.98f, onClickLabel = "Open University")
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowWell(Icons.Outlined.School)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    session != null -> session.title
                    timetable != null -> "No classes left in the saved days"
                    else -> "No timetable loaded yet"
                },
                style = EventTitleStyle,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (session != null) {
                val at = if (TimetableRules.isNow(session, now)) "Now" else Fmt.whenText(context, session.start)
                Text(
                    listOfNotNull(at, session.room).joinToString(SEP),
                    style = EventMetaStyle,
                    color = c.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (problem != null) {
                Text(problem.kind.shortLabel, style = EventMetaStyle, color = c.danger, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val updated = state.data.updatedAt
            val status = when {
                running != null -> running.step.label
                updated != null -> "Updated ${Fmt.whenText(context, updated)}"
                else -> null
            }
            if (status != null) {
                Text(status, style = EventMetaStyle, color = c.inkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (percent != null) {
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("$percent%", style = HubType.section, color = if (belowTarget(percent)) c.danger else c.ink, maxLines = 1)
                Text(
                    if (belowTarget(percent)) "below ${AttendanceMath.TARGET_PERCENT}%" else "attendance",
                    style = EventMetaStyle,
                    color = c.inkMuted,
                    maxLines = 1,
                )
            }
        }
    }
}
