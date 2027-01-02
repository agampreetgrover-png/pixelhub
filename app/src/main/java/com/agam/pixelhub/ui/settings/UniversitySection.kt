package com.agam.pixelhub.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agam.pixelhub.ui.HubSheet
import com.agam.pixelhub.ui.HubTextField
import com.agam.pixelhub.ui.PrimaryButton
import com.agam.pixelhub.ui.QuietButton
import com.agam.pixelhub.ui.calendar.rememberNow
import com.agam.pixelhub.ui.motion.Motion
import com.agam.pixelhub.ui.motion.StatusSwap
import com.agam.pixelhub.ui.motion.toggleSpec
import com.agam.pixelhub.ui.theme.Hub
import com.agam.pixelhub.ui.theme.HubType
import com.agam.pixelhub.ui.university.label
import com.agam.pixelhub.ui.university.updatedText
import com.agam.pixelhub.university.ProblemKind
import com.agam.pixelhub.university.SyncStatus
import com.agam.pixelhub.university.UniversitySource

private const val REFRESH_TIMES = "Weekdays hourly from 9 to 5, then 8 pm and 10 pm. Weekends at 10 pm"

/**
 * Amizone in Settings: connect with an ID and password; once connected, how the last refresh
 * went, the password, Amizone's own login page, a refresh now, and disconnecting.
 */
@Composable
fun UniversitySection(university: UniversitySource, modifier: Modifier = Modifier) {
    val c = Hub.colors
    val context = LocalContext.current
    val state by university.state.collectAsStateWithLifecycle()
    // Read so that "Last updated Today" turns into "Yesterday" while the page stays open.
    val now = rememberNow()
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }

    val userId = state.userId
    val running = state.sync as? SyncStatus.Running
    val problem = state.data.problem
    val updatedAt = state.data.updatedAt
    val updated = remember(now, updatedAt) { updatedAt?.let { updatedText(context, it) } }
    val needsUser = problem?.kind == ProblemKind.NEEDS_USER
    val tint by animateColorAsState(
        when {
            userId == null -> c.ink
            problem != null && running == null -> c.danger
            else -> c.ok
        },
        Motion.toggleSpec(), label = "amizoneTint",
    )

    SettingsCard(modifier) {
        val connect: () -> Unit = { editing = true }
        val canConnect = state.loaded && userId == null
        SettingRow(
            icon = Icons.Outlined.School,
            title = when {
                userId != null -> "Amizone · $userId"
                canConnect -> "Connect Amizone"
                else -> "Amizone"
            },
            meta = when {
                !state.loaded -> "Checking"
                // The problem here is a login that couldn't be saved.
                userId == null -> problem?.message ?: "Timetable and attendance, refreshed by itself"
                running != null -> running.step.label
                problem != null -> problem.message
                else -> updated ?: "Not refreshed yet"
            },
            iconTint = tint,
            onClick = if (canConnect) connect else null,
            onClickLabel = "Connect Amizone",
            trailing = if (canConnect) ({ RowAction("Connect", onClick = connect, onClickLabel = "Connect Amizone") }) else null,
            // A problem is a full sentence, often with what to do in its second half.
            metaMaxLines = 6,
        )
        Expandable(userId != null) {
            Column(Modifier.fillMaxWidth()) {
                SettingRow(
                    icon = Icons.Outlined.Key,
                    title = "Change password",
                    meta = "Encrypted on this phone",
                    onClick = { editing = true },
                    onClickLabel = "Change password",
                    trailing = { Chevron() },
                )
                SettingRow(
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    title = "Open login page",
                    meta = if (needsUser) "Amizone is waiting for you to log in" else "To log in again yourself",
                    iconTint = if (needsUser) c.danger else c.ink,
                    iconTone = if (needsUser) c.dangerSoft else c.well,
                    onClick = { university.openLogin(context) },
                    onClickLabel = "Open Amizone's login page",
                    trailing = {
                        StatusSwap(needsUser) { needed ->
                            if (needed) {
                                RowAction("Open", onClick = { university.openLogin(context) }, onClickLabel = "Open Amizone's login page")
                            } else Chevron()
                        }
                    },
                )
                SettingRow(
                    icon = Icons.Outlined.Sync,
                    title = if (running != null) "Refreshing" else "Refresh now",
                    meta = REFRESH_TIMES,
                    iconTint = if (running != null) c.inkMuted else c.ink,
                    onClick = if (running != null) null else university::refresh,
                    onClickLabel = "Refresh now",
                )
                QuietButton(
                    "Disconnect",
                    onClick = { confirmDisconnect = true },
                    color = c.danger,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp),
                )
            }
        }
    }

    if (editing) {
        LoginSheet(
            savedId = userId.orEmpty(),
            title = if (userId == null) "Connect Amizone" else "Change password",
            onSave = { id, password ->
                editing = false
                university.connect(id, password)
                university.openLogin(context)
            },
            onDismiss = { editing = false },
        )
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            containerColor = c.raised,
            shape = RoundedCornerShape(32.dp),
            title = { Text("Disconnect Amizone?", style = HubType.section, color = c.ink) },
            text = {
                Text(
                    "This deletes your password, the Amizone login and the saved timetable and attendance from this phone. " +
                        "Automatic refreshes stop.",
                    style = HubType.body,
                    color = c.inkMuted,
                )
            },
            confirmButton = {
                QuietButton(
                    "Disconnect",
                    onClick = {
                        confirmDisconnect = false
                        university.disconnect()
                    },
                    color = c.danger,
                )
            },
            dismissButton = { QuietButton("Cancel", onClick = { confirmDisconnect = false }, color = c.inkMuted) },
        )
    }
}

/** The Amizone ID and password. The saved password is never shown; it can only be typed again. */
@Composable
private fun LoginSheet(
    savedId: String,
    title: String,
    onSave: (id: String, password: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Hub.colors
    var id by rememberSaveable { mutableStateOf(savedId) }
    // Never rememberSaveable: that would write the password to the saved instance state.
    // Rotating the phone clears it, which is fine.
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val canSave = id.isNotBlank() && password.isNotEmpty()
    val save = { if (canSave) onSave(id.trim(), password) }

    HubSheet(onDismiss = onDismiss, dirty = id != savedId || password.isNotEmpty()) {
        // Scrolls on its own: in landscape or at a large font, the keyboard would otherwise hide the button.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(title, style = HubType.title, color = c.ink)
            Spacer(Modifier.height(16.dp))
            HubTextField(
                value = id,
                onValueChange = { id = it },
                label = "Amizone ID",
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                ),
            )
            Spacer(Modifier.height(12.dp))
            HubTextField(
                value = password,
                onValueChange = { password = it },
                label = "Password",
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { save() }),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (visible) "Hide password" else "Show password",
                            tint = c.inkMuted,
                        )
                    }
                },
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "Your password is encrypted on this phone, kept out of backups and only filled in on s.amizone.net.",
                style = HubType.small,
                color = c.inkMuted,
            )
            Spacer(Modifier.height(6.dp))
            Text("Next, Amizone's login page opens with both filled in. Tap Login there; after that it refreshes by itself.", style = HubType.small, color = c.inkMuted)
            Spacer(Modifier.height(20.dp))
            PrimaryButton("Continue", enabled = canSave, onClick = { save() }, modifier = Modifier.fillMaxWidth())
        }
    }
}
