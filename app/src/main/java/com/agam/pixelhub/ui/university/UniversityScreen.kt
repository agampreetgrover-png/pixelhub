package com.agam.pixelhub.ui.university

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agam.pixelhub.calendar.CalendarAgenda
import com.agam.pixelhub.ui.BackButton
import com.agam.pixelhub.ui.EmptyState
import com.agam.pixelhub.ui.Gutter
import com.agam.pixelhub.ui.QuietButton
import com.agam.pixelhub.ui.ScreenScaffold
import com.agam.pixelhub.ui.calendar.rememberNow
import com.agam.pixelhub.ui.hubCard
import com.agam.pixelhub.ui.motion.LocalReducedMotion
import com.agam.pixelhub.ui.motion.Motion
import com.agam.pixelhub.ui.motion.hubAnimateItem
import com.agam.pixelhub.ui.motion.pressable
import com.agam.pixelhub.ui.motion.quickFade
import com.agam.pixelhub.ui.motion.rememberStagger
import com.agam.pixelhub.ui.motion.staggerIn
import com.agam.pixelhub.ui.motion.toggleSpec
import com.agam.pixelhub.ui.theme.Hub
import com.agam.pixelhub.ui.theme.HubType
import com.agam.pixelhub.university.AttendanceData
import com.agam.pixelhub.university.AttendanceMath
import com.agam.pixelhub.university.ProblemKind
import com.agam.pixelhub.university.SyncProblem
import com.agam.pixelhub.university.SyncStatus
import com.agam.pixelhub.university.TimetableData
import com.agam.pixelhub.university.TimetableRules
import com.agam.pixelhub.university.UniversitySource
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The two halves of the page. */
private enum class Part(val label: String) { TIMETABLE("Timetable"), ATTENDANCE("Attendance") }

/**
 * Amizone's timetable and attendance, from the copy saved on the phone: when it was last read,
 * what went wrong if the last refresh didn't work, then the days or the subjects.
 */
@Composable
fun UniversityScreen(university: UniversitySource, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val state by university.state.collectAsStateWithLifecycle()
    val nowMillis = rememberNow()
    // The zone is read again on every tick and resume, so "now" follows a trip.
    val now = remember(nowMillis) { LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault()) }
    val today = now.toLocalDate()
    val stagger = rememberStagger()

    var part by rememberSaveable { mutableStateOf(Part.TIMETABLE) }
    // Null until a day is tapped, so the page opens on the right day. Counts only on the day it was
    // tapped: a saved value also comes back days later, whatever rememberSaveable's inputs say.
    var picked by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var pickedOn by rememberSaveable { mutableStateOf(today) }

    val running = state.sync as? SyncStatus.Running
    val timetable = state.data.timetable
    val attendance = state.data.attendance
    val updatedAt = if (part == Part.TIMETABLE) timetable?.updatedAt else attendance?.updatedAt
    val status = when {
        running != null -> running.step.label
        updatedAt != null -> updatedText(context, updatedAt)
        else -> "Not updated yet"
    }

    ScreenScaffold(
        title = "University",
        navigationIcon = { BackButton(onBack) },
        actions = {
            if (state.connected) RefreshButton(running = running != null, onClick = university::refresh)
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
        ) {
            if (!state.loaded) return@LazyColumn
            if (!state.connected) {
                item(key = "connect") {
                    EmptyState(
                        title = "Connect Amizone",
                        body = "Save your Amizone login in Settings to see your timetable and attendance here.",
                        accent = Hub.colors.dawn,
                        action = { QuietButton("Open Settings", onClick = onOpenSettings) },
                    )
                }
                return@LazyColumn
            }

            item(key = "status") {
                StatusBlock(
                    status = status,
                    // What the last refresh ran into is old news while a new one is going on.
                    problem = state.data.problem.takeIf { running == null },
                    onAction = { kind ->
                        when (kind) {
                            ProblemKind.NEEDS_USER -> university.openLogin(context)
                            else -> university.refresh()
                        }
                    },
                    modifier = Modifier.padding(horizontal = Gutter).staggerIn(stagger, "status", 0),
                )
            }
            item(key = "parts") {
                PartSwitch(
                    selected = part,
                    onSelect = { part = it },
                    modifier = Modifier.padding(horizontal = Gutter).padding(top = 14.dp).staggerIn(stagger, "parts", 1),
                )
            }

            when (part) {
                Part.TIMETABLE -> if (timetable == null) {
                    item(key = "no-timetable") {
                        NeverRead("timetable", running != null, state.data.problem != null, hubAnimateItem())
                    }
                } else {
                    val days = stripDays(timetable, today)
                    val day = picked?.takeIf { pickedOn == today && it in days } ?: openingDay(timetable, now)
                    item(key = "strip") {
                        DayStrip(
                            days = days,
                            today = today,
                            selected = day,
                            timetable = timetable,
                            onSelect = {
                                picked = it
                                pickedOn = today
                            },
                            modifier = hubAnimateItem().padding(top = 18.dp),
                        )
                    }
                    item(key = "day") {
                        DayCard(
                            day = day,
                            now = now,
                            timetable = timetable,
                            modifier = hubAnimateItem().padding(horizontal = Gutter).padding(top = 14.dp),
                        )
                    }
                }
                Part.ATTENDANCE -> if (attendance == null) {
                    item(key = "no-attendance") {
                        NeverRead("attendance", running != null, state.data.problem != null, hubAnimateItem())
                    }
                } else {
                    item(key = "overall") {
                        OverallCard(attendance, hubAnimateItem().padding(horizontal = Gutter).padding(top = 18.dp))
                    }
                    if (attendance.subjects.isNotEmpty()) {
                        item(key = "subjects") {
                            Column(
                                hubAnimateItem()
                                    .padding(horizontal = Gutter)
                                    .padding(top = 14.dp)
                                    .fillMaxWidth()
                                    .hubCard(Hub.colors.raised)
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                            ) {
                                attendance.subjects.forEach { SubjectRow(it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Refreshes now; turns into a progress ring, and can't be tapped, while a refresh runs. */
@Composable
private fun RefreshButton(running: Boolean, onClick: () -> Unit) {
    val c = Hub.colors
    val reduced = LocalReducedMotion.current
    Box(
        Modifier
            .size(48.dp)
            .pressable(onClick = onClick, enabled = !running, pressedScale = 0.92f, showRipple = false, onClickLabel = "Refresh")
            .semantics { contentDescription = if (running) "Refreshing" else "Refresh" },
        contentAlignment = Alignment.Center,
    ) {
        if (running && !reduced) {
            CircularProgressIndicator(Modifier.size(20.dp), color = c.ink, trackColor = c.raised2, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = if (running) c.inkMuted else c.ink, modifier = Modifier.size(22.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Status
// ---------------------------------------------------------------------------------------------

/** When this part was read, or the step a refresh is at; under it the problem and its way forward. */
@Composable
private fun StatusBlock(
    status: String,
    problem: SyncProblem?,
    onAction: (ProblemKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Hub.colors
    Column(modifier.fillMaxWidth()) {
        Text(
            status,
            style = HubType.small,
            color = c.inkMuted,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        AnimatedContent(
            targetState = problem,
            contentKey = { it?.kind to it?.message },
            transitionSpec = { quickFade() },
            label = "problem",
        ) { shown ->
            if (shown == null) {
                Spacer(Modifier.fillMaxWidth())
            } else {
                Column(
                    Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .hubCard(c.raised)
                        .padding(18.dp),
                ) {
                    Text(shown.message, style = HubType.body, color = c.ink)
                    Spacer(Modifier.height(12.dp))
                    QuietButton(
                        when (shown.kind) {
                            ProblemKind.NEEDS_USER -> "Open login page"
                            else -> "Try again"
                        },
                        onClick = { onAction(shown.kind) },
                    )
                }
            }
        }
    }
}

/** In place of a part that has never been read. Any problem is already shown above it. */
@Composable
private fun NeverRead(what: String, running: Boolean, failed: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(horizontal = Gutter)
            .padding(top = 18.dp)
            .fillMaxWidth()
            .hubCard(Hub.colors.raised)
            .padding(horizontal = 6.dp, vertical = 10.dp),
    ) {
        when {
            running -> NoteBlock("Reading your $what", "The first refresh is running. This can take a minute.")
            failed -> NoteBlock("No $what yet", "It shows here once a refresh works.")
            else -> NoteBlock("No $what yet", "The first refresh hasn't happened yet. Tap the refresh button to start it.")
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Timetable or attendance
// ---------------------------------------------------------------------------------------------

@Composable
private fun PartSwitch(selected: Part, onSelect: (Part) -> Unit, modifier: Modifier = Modifier) {
    val c = Hub.colors
    Row(
        modifier.fillMaxWidth().clip(CircleShape).background(c.raised).selectableGroup(),
    ) {
        Part.entries.forEach { part ->
            val on = part == selected
            val fill by animateColorAsState(if (on) c.ink else c.raised, Motion.toggleSpec(), label = "partFill")
            val text by animateColorAsState(if (on) c.ground else c.ink, Motion.toggleSpec(), label = "partText")
            // The 4dp inset is on the fill, not the half, so each half stays a full 48dp to tap.
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .pressable(onClick = { onSelect(part) }, pressedScale = 0.96f, showRipple = false, role = Role.Tab)
                    .semantics { this.selected = on }
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(part.label, style = HubType.button, color = text, textAlign = TextAlign.Center)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Timetable
// ---------------------------------------------------------------------------------------------

private fun TimetableData.covers(day: LocalDate): Boolean = day >= from && day < until

/** The saved days, and today even when the saved copy is too old to reach it. */
private fun stripDays(timetable: TimetableData, today: LocalDate): List<LocalDate> {
    val saved = generateSequence(timetable.from) { it.plusDays(1) }.takeWhile { it < timetable.until }.toList()
    return if (timetable.covers(today)) saved else (saved + today).sorted()
}

/** Today if it has classes, else the day of the next class, else today. */
private fun openingDay(timetable: TimetableData, now: LocalDateTime): LocalDate {
    val today = now.toLocalDate()
    if (TimetableRules.on(timetable.classes, today).isNotEmpty()) return today
    return TimetableRules.currentOrNext(timetable.classes, now)?.start?.toLocalDate() ?: today
}

/** The days to pick from, in the look of the Calendar page's strip. */
@Composable
private fun DayStrip(
    days: List<LocalDate>,
    today: LocalDate,
    selected: LocalDate,
    timetable: TimetableData,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val counts = remember(timetable) { timetable.classes.groupingBy { it.start.toLocalDate() }.eachCount() }
    // A refresh that moves on to new weeks starts the strip over, with the chosen day in view.
    key(days.first()) {
        LazyRow(
            modifier.fillMaxWidth().selectableGroup(),
            state = rememberLazyListState(initialFirstVisibleItemIndex = (days.indexOf(selected) - 3).coerceAtLeast(0)),
            contentPadding = PaddingValues(horizontal = Gutter - 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(days, key = { it.toEpochDay() }) { day ->
                DayWell(
                    day = day,
                    isToday = day == today,
                    isSelected = day == selected,
                    count = if (timetable.covers(day)) counts[day] ?: 0 else null,
                    onClick = { onSelect(day) },
                )
            }
        }
    }
}

/** One day of the strip. [count] is null for a day that hasn't been read. */
@Composable
private fun DayWell(day: LocalDate, isToday: Boolean, isSelected: Boolean, count: Int?, onClick: () -> Unit) {
    val c = Hub.colors
    val locale = Locale.getDefault()
    val weekday = remember(day, locale) { day.format(DateTimeFormatter.ofPattern("EEE", locale)) }
    val spoken = remember(day, count, isToday, locale) {
        val date = day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale))
        val classes = when (count) {
            null -> "not loaded yet"
            0 -> "no classes"
            1 -> "1 class"
            else -> "$count classes"
        }
        (if (isToday) "Today, " else "") + "$date, $classes"
    }
    val fill by animateColorAsState(if (isSelected) c.ink else c.raised, Motion.toggleSpec(), label = "dayFill")
    val figure by animateColorAsState(if (isSelected) c.ground else c.ink, Motion.toggleSpec(), label = "dayFigure")
    Column(
        Modifier
            // At least 50dp, wider when a large font needs it, so "Today" isn't cut short.
            .widthIn(min = 50.dp)
            .clip(CircleShape)
            .pressable(onClick = onClick, pressedScale = 0.92f, showRipple = false, role = null)
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                role = Role.Tab
                this.selected = isSelected
            }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (isToday) "Today" else weekday,
            style = HubType.small.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = if (isToday) FontWeight.Medium else FontWeight.Normal),
            color = if (isToday) c.ink else c.inkMuted,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(fill)
                // Today keeps a ring when not selected, so it reads without relying on colour.
                .then(if (isToday && !isSelected) Modifier.border(1.5.dp, c.ink, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text("${day.dayOfMonth}", style = HubType.button.copy(fontFeatureSettings = "tnum"), color = figure)
        }
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(if (count != null && count > 0) c.ink else Color.Transparent),
        )
    }
}

/** The chosen day's classes, in order, with the current or next one lifted. */
@Composable
private fun DayCard(day: LocalDate, now: LocalDateTime, timetable: TimetableData, modifier: Modifier = Modifier) {
    val c = Hub.colors
    val context = LocalContext.current
    val today = now.toLocalDate()
    val isNear = day == today || day == today.plusDays(1)
    val classes = remember(timetable, day) { TimetableRules.on(timetable.classes, day) }
    val focus = TimetableRules.currentOrNext(timetable.classes, now)
    Column(modifier.fillMaxWidth().hubCard(c.raised).padding(horizontal = 6.dp, vertical = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(CalendarAgenda.dayLabel(day, today), style = HubType.section, color = c.ink, modifier = Modifier.weight(1f))
            if (isNear) {
                Text(
                    day.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())),
                    style = HubType.small,
                    color = c.inkMuted,
                    maxLines = 1,
                )
            }
        }
        when {
            !timetable.covers(day) -> DayNote("This day isn't loaded yet. It shows here after the next refresh.")
            classes.isEmpty() -> DayNote("No classes")
            else -> classes.forEach { session ->
                ClassRow(
                    session = session,
                    time = timeText(context, session),
                    label = when {
                        TimetableRules.isNow(session, now) -> "Now"
                        session == focus -> "Next"
                        else -> null
                    },
                )
            }
        }
    }
}

@Composable
private fun DayNote(text: String) {
    Text(text, style = HubType.body, color = Hub.colors.inkMuted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
}

// ---------------------------------------------------------------------------------------------
// Attendance
// ---------------------------------------------------------------------------------------------

/** Every subject together: the percentage and the classes behind it. */
@Composable
private fun OverallCard(attendance: AttendanceData, modifier: Modifier = Modifier) {
    val c = Hub.colors
    val percent = AttendanceMath.overallPercent(attendance.subjects)
    val below = belowTarget(percent)
    Column(
        modifier
            .fillMaxWidth()
            .hubCard(c.raised)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text("Overall attendance", style = HubType.small, color = c.inkMuted)
        if (percent == null) {
            Text("No classes held yet", style = HubType.section, color = c.ink)
        } else {
            Text("$percent%", style = HubType.clockLarge, color = if (below) c.danger else c.ink, maxLines = 1)
            val attended = attendance.subjects.sumOf { it.attended }
            val held = attendance.subjects.sumOf { it.held }
            Text("$attended of $held classes attended", style = HubType.small, color = c.inkMuted)
            if (below) Text("Below ${AttendanceMath.TARGET_PERCENT}%", style = HubType.small, color = c.danger)
        }
    }
}
