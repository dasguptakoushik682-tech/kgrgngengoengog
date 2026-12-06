package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminInvite
import com.example.data.model.CloudFileRecord
import com.example.data.model.InstituteSettings
import com.example.data.model.StorageCategory
import com.example.data.model.StudentProfile
import com.example.data.model.Submission
import com.example.data.model.TeacherProfile
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.ViolationRecord
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.UserAvatar
import com.example.ui.components.statusColorsFor
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun LazyListScope.adminMonitoringTabContent(
    role: UserRole,
    violations: List<ViolationRecord>,
    submissions: List<Submission>,
    students: List<StudentProfile>,
    onResolveViolation: (ViolationRecord, String) -> Unit,
    onDeleteViolation: (ViolationRecord) -> Unit = {},
    onClearViolationHistory: () -> Unit = {}
) {
    item {
        var showClearHistoryDialog by remember { mutableStateOf(false) }
        val activeLockCount = violations.count { it.status == "locked" }
        SectionHeader(
            title = "Live Exam & Violation Monitor",
            subtitle = "Active locks: $activeLockCount • Total history: ${violations.size}",
            trailing = if (role == UserRole.ADMIN && violations.isNotEmpty()) {
                {
                    OutlinedButton(
                        onClick = { showClearHistoryDialog = true },
                        border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clear_violations_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = "Clear Violation History",
                            tint = RoseAlert,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Clear History", color = RoseAlert)
                    }
                }
            } else {
                null
            }
        )

        if (showClearHistoryDialog) {
            AlertDialog(
                onDismissRequest = { showClearHistoryDialog = false },
                containerColor = ObsidianCard,
                title = { Text("Clear Violation History?") },
                text = {
                    Text(
                        "Remove all ${violations.size} violation record(s), reset active exam locks back to in-progress, and reset student violation counts?"
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showClearHistoryDialog = false
                            onClearViolationHistory()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RoseAlert),
                        modifier = Modifier.testTag("confirm_clear_violations_button")
                    ) {
                        Text("Clear All", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearHistoryDialog = false }) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            )
        }
    }

    if (violations.isEmpty()) {
        item {
            ObsidianCardContainer {
                Text("No anti-cheating violations recorded.", color = EmeraldPass)
                Text(
                    "Tab switches, app switching, and window minimizations during exams appear here in real time.",
                    color = TextSecondary,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
            }
        }
    } else {
        items(violations, key = { it.id }) { viol ->
            val (color, container) = statusColorsFor(viol.status)
            val tsText = SimpleDateFormat("MMM dd, HH:mm:ss", Locale.US).format(Date(viol.createdAtMillis))

            ObsidianCardContainer(highlighted = viol.status == "locked") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(viol.studentName, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                        Text("${viol.semester} • ${viol.examTitle}", style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text("Violation: ${viol.violationType} • $tsText", style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = AmberWarn)
                    }
                    StatusBadge(viol.status, color, container)
                }

                if (role == UserRole.ADMIN) {
                    Spacer(Modifier.height(10.dp))
                    if (viol.status == "locked") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = { onResolveViolation(viol, "unlock") },
                                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Unlock / Continue", maxLines = 1, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { onResolveViolation(viol, "submit") },
                                border = BorderStroke(1.dp, EmeraldPass.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Submit", color = EmeraldPass)
                            }
                            OutlinedButton(
                                onClick = { onResolveViolation(viol, "fail") },
                                border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Fail", color = RoseAlert)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = { onDeleteViolation(viol) },
                            border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("delete_violation_${viol.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete Violation Record",
                                tint = RoseAlert,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Delete Record", color = RoseAlert)
                        }
                    }
                }
            }
        }
    }

    item {
        SectionHeader("Student Exam Sessions (${submissions.size})", "Registered students: ${students.size}")
    }

    items(submissions.take(20), key = { it.id }) { sub ->
        val (color, container) = statusColorsFor(sub.status)
        ObsidianCardContainer {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(sub.studentName, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                    Text(
                        "${sub.semester} • Answered: ${sub.answers.size} • Violations: ${sub.violationCount}",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                StatusBadge(sub.status, color, container)
            }
        }
    }
}

fun LazyListScope.adminSettingsTabContent(
    settings: InstituteSettings,
    users: List<UserProfile>,
    teachers: List<TeacherProfile>,
    students: List<StudentProfile>,
    onSaveSettings: (InstituteSettings) -> Unit,
    onUpdateTeacherPasscode: (currentPasscode: String?, newPasscode: String, onSuccess: () -> Unit) -> Unit = { _, _, _ -> },
    onUpdateAdminPasscode: (currentPasscode: String, newPasscode: String, onSuccess: () -> Unit) -> Unit = { _, _, _ -> },
    cloudFiles: List<CloudFileRecord> = emptyList(),
    onUploadVaultUri: (Uri, StorageCategory, String, String) -> Unit = { _, _, _, _ -> },
    onDeleteCloudFile: (CloudFileRecord) -> Unit = {},
    onPreviewCloudFile: (CloudFileRecord) -> Unit = {},
    onAssignRole: (UserProfile, UserRole, String) -> Unit,
    adminInvites: List<AdminInvite> = emptyList(),
    onInviteAdmin: (email: String, fullName: String, onSuccess: () -> Unit) -> Unit = { _, _, _ -> },
    onRemoveAdminInvite: (email: String) -> Unit = {}
) {
    item {
        SettingsConfigCard(settings = settings, onSaveSettings = onSaveSettings)
    }

    item {
        TeacherPasscodeSettingsCard(onUpdateTeacherPasscode = onUpdateTeacherPasscode)
    }

    item {
        AdminPasscodeSettingsCard(onUpdateAdminPasscode = onUpdateAdminPasscode)
    }

    item {
        AddAdministratorInviteCard(
            adminInvites = adminInvites,
            onInviteAdmin = onInviteAdmin,
            onRemoveAdminInvite = onRemoveAdminInvite
        )
    }

    item {
        CloudFileVaultSection(
            cloudFiles = cloudFiles,
            onUploadVaultUri = onUploadVaultUri,
            onDeleteCloudFile = onDeleteCloudFile,
            onPreviewCloudFile = onPreviewCloudFile
        )
    }

    item {
        SectionHeader(
            title = "User & Role Directory (${users.size})",
            subtitle = "Teachers: ${teachers.size} • Students: ${students.size}"
        )
    }

    items(users, key = { it.userId }) { user ->
        val role = UserRole.fromWire(user.role)
        val (color, container) = statusColorsFor(
            when (role) {
                UserRole.ADMIN -> "published"
                UserRole.TEACHER -> "submitted"
                UserRole.STUDENT -> "in_progress"
            }
        )
        ObsidianCardContainer {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    UserAvatar(
                        photoUrl = user.photoUrl,
                        displayName = user.displayName.ifBlank { user.email },
                        size = 42.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(user.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(user.email, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
                StatusBadge(role.label, color, container)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UserRole.entries.forEach { targetRole ->
                    FilterChip(
                        selected = role == targetRole,
                        onClick = {
                            if (role != targetRole) {
                                onAssignRole(user, targetRole, "Vidyasagar Faculty")
                            }
                        },
                        label = { Text(targetRole.label.take(7)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SkyBlueMuted,
                            selectedLabelColor = SkyBlueBright
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsConfigCard(
    settings: InstituteSettings,
    onSaveSettings: (InstituteSettings) -> Unit
) {
    var name by remember(settings) { mutableStateOf(settings.instituteName) }
    var duration by remember(settings) { mutableStateOf(settings.defaultDurationMinutes.toString()) }
    var passPct by remember(settings) { mutableStateOf(settings.passPercentage.toString()) }
    var allowEn by remember(settings) { mutableStateOf(settings.allowEnglish) }
    var allowBn by remember(settings) { mutableStateOf(settings.allowBengali) }
    var autoTranslate by remember(settings) { mutableStateOf(settings.autoTranslateBilingual) }
    var preferredLanguage by remember(settings) { mutableStateOf(settings.preferredLanguage.ifBlank { "en" }) }
    var strictMode by remember(settings) { mutableStateOf(settings.antiCheatStrictMode) }
    var autoLock by remember(settings) { mutableStateOf(settings.autoLockOnSwitch) }
    var langNotice by remember { mutableStateOf<String?>(null) }

    ObsidianCardContainer(highlighted = true) {
        Text("Institute Platform Settings", style = MaterialTheme.typography.titleLarge)
        Text("Manage languages, translations, default timers, pass marks & anti-cheating", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Institute Name") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = duration,
                onValueChange = { duration = it.filter { c -> c.isDigit() } },
                label = { Text("Default Timer (min)") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = passPct,
                onValueChange = { passPct = it.filter { c -> c.isDigit() } },
                label = { Text("Pass %") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("Default Portal Language", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = preferredLanguage == "en",
                onClick = { preferredLanguage = "en" },
                label = { Text("English (EN)") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SkyBlueMuted,
                    selectedLabelColor = SkyBlueBright
                ),
                modifier = Modifier.testTag("settings_pref_lang_en")
            )
            FilterChip(
                selected = preferredLanguage == "bn",
                onClick = { preferredLanguage = "bn" },
                label = { Text("বাংলা (Bengali)") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SkyBlueMuted,
                    selectedLabelColor = SkyBlueBright
                ),
                modifier = Modifier.testTag("settings_pref_lang_bn")
            )
        }

        Spacer(Modifier.height(8.dp))
        SettingToggleRow("Allow English Exams", allowEn) { checked ->
            if (!checked && !allowBn) {
                langNotice = "At least one exam language must stay enabled."
            } else {
                langNotice = null
                allowEn = checked
            }
        }
        SettingToggleRow("Allow Bengali (বাংলা) Exams", allowBn) { checked ->
            if (!checked && !allowEn) {
                langNotice = "At least one exam language must stay enabled."
            } else {
                langNotice = null
                allowBn = checked
            }
        }
        SettingToggleRow("Auto Bilingual Translation (EN ↔ বাংলা)", autoTranslate) { autoTranslate = it }
        SettingToggleRow("Anti-Cheat Strict Mode (FLAG_SECURE)", strictMode) { strictMode = it }
        SettingToggleRow("Auto-Lock on App/Tab Switch", autoLock) { autoLock = it }

        if (langNotice != null) {
            Spacer(Modifier.height(4.dp))
            Text(langNotice.orEmpty(), color = RoseAlert, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                onSaveSettings(
                    settings.copy(
                        instituteName = name.ifBlank { "Vidyasagar Institute" },
                        defaultDurationMinutes = duration.toIntOrNull()?.coerceIn(1, 600) ?: 30,
                        passPercentage = passPct.toIntOrNull()?.coerceIn(0, 100) ?: 40,
                        allowEnglish = allowEn,
                        allowBengali = allowBn,
                        autoTranslateBilingual = autoTranslate,
                        preferredLanguage = preferredLanguage,
                        antiCheatStrictMode = strictMode,
                        autoLockOnSwitch = autoLock
                    )
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("save_settings_button")
        ) {
            Text("Save Settings", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun TeacherPasscodeSettingsCard(
    onUpdateTeacherPasscode: (currentPasscode: String?, newPasscode: String, onSuccess: () -> Unit) -> Unit
) {
    var newPasscode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    ObsidianCardContainer {
        Text(
            text = "Teacher Portal Passcode",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Grants faculty access to create, edit, and publish exams. Teacher passcodes never unlock Administrator settings or tools.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = newPasscode,
            onValueChange = { newPasscode = it; errorMsg = null },
            label = { Text("New Teacher Passcode (min 6 chars)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        )
        if (errorMsg != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = errorMsg.orEmpty(),
                color = RoseAlert,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                if (newPasscode.length < 6) {
                    errorMsg = "New teacher passcode must be at least 6 characters."
                    return@OutlinedButton
                }
                onUpdateTeacherPasscode(null, newPasscode) {
                    newPasscode = ""
                }
            },
            border = BorderStroke(1.dp, EmeraldPass.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("update_teacher_passcode_button")
        ) {
            Text("Update Teacher Passcode", color = EmeraldPass, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AdminPasscodeSettingsCard(
    onUpdateAdminPasscode: (currentPasscode: String, newPasscode: String, onSuccess: () -> Unit) -> Unit
) {
    var currentPasscode by remember { mutableStateOf("") }
    var newPasscode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    ObsidianCardContainer {
        Text(
            text = "Administrator Passcode Lock",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Controls Administrator access (user roles, settings, marks override, violation resolution, exam deletion).",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = currentPasscode,
            onValueChange = { currentPasscode = it; errorMsg = null },
            label = { Text("Current Admin Passcode") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newPasscode,
            onValueChange = { newPasscode = it; errorMsg = null },
            label = { Text("New Admin Passcode (min 8 chars)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        )
        if (errorMsg != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = errorMsg.orEmpty(),
                color = RoseAlert,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                if (currentPasscode.isBlank()) {
                    errorMsg = "Enter the current Admin passcode first."
                    return@OutlinedButton
                }
                if (newPasscode.length < 8) {
                    errorMsg = "New Admin passcode must be at least 8 characters."
                    return@OutlinedButton
                }
                onUpdateAdminPasscode(currentPasscode, newPasscode) {
                    currentPasscode = ""
                    newPasscode = ""
                }
            },
            border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("update_admin_passcode_button")
        ) {
            Text("Update Admin Passcode", color = SkyBlueBright, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddAdministratorInviteCard(
    adminInvites: List<AdminInvite>,
    onInviteAdmin: (email: String, fullName: String, onSuccess: () -> Unit) -> Unit,
    onRemoveAdminInvite: (email: String) -> Unit
) {
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    ObsidianCardContainer(highlighted = true) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.PersonAdd,
                contentDescription = "Add Administrator",
                tint = AmberWarn,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Add Administrator",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Grant immediate Admin privileges if registered, or pre-authorize a Google email so they become Administrator on sign-in.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it; errorMsg = null },
            label = { Text("Administrator Name") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("invite_admin_name_input")
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; errorMsg = null },
            label = { Text("Google Account Email *") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SkyBluePrimary, unfocusedBorderColor = ObsidianBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("invite_admin_email_input")
        )
        if (errorMsg != null) {
            Spacer(Modifier.height(6.dp))
            Text(text = errorMsg.orEmpty(), color = RoseAlert, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val trimmed = email.trim()
                if (!trimmed.contains("@") || !trimmed.contains(".")) {
                    errorMsg = "Enter a valid Google email address."
                    return@Button
                }
                onInviteAdmin(trimmed, fullName.trim().ifBlank { trimmed.substringBefore("@") }) {
                    fullName = ""
                    email = ""
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("invite_admin_submit_button")
        ) {
            Text("Add / Invite Admin", fontWeight = FontWeight.Bold)
        }

        if (adminInvites.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Authorized / Pending Admin Invites (${adminInvites.size})",
                style = MaterialTheme.typography.labelMedium,
                color = SkyBlueBright
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                adminInvites.forEach { invite ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = invite.fullName.ifBlank { invite.email },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = invite.email,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        IconButton(onClick = { onRemoveAdminInvite(invite.email) }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Revoke Admin Invite",
                                tint = RoseAlert
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudFileVaultSection(
    cloudFiles: List<CloudFileRecord>,
    onUploadVaultUri: (Uri, StorageCategory, String, String) -> Unit,
    onDeleteCloudFile: (CloudFileRecord) -> Unit,
    onPreviewCloudFile: (CloudFileRecord) -> Unit
) {
    var selectedCategory by remember { mutableStateOf<StorageCategory?>(null) }

    val pdfUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onUploadVaultUri(
                uri,
                StorageCategory.QUESTION_PAPER_PDF,
                "question_paper_${System.currentTimeMillis()}.pdf",
                "application/pdf"
            )
        }
    }

    val imageUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadVaultUri(
                uri,
                StorageCategory.OCR_IMAGE,
                "ocr_scan_${System.currentTimeMillis()}.jpg",
                "image/jpeg"
            )
        }
    }

    val filteredFiles = if (selectedCategory == null) {
        cloudFiles
    } else {
        cloudFiles.filter { it.category == selectedCategory?.folderName }
    }

    ObsidianCardContainer {
        Text(
            text = "Cloud Storage & File Vault (${cloudFiles.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Upload, preview, download, and manage PDF question papers, OCR images, camera captures & exported reports.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { pdfUploadLauncher.launch(arrayOf("application/pdf")) },
                border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("vault_upload_pdf_button")
            ) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                Spacer(Modifier.width(6.dp))
                Text("Upload PDF", color = SkyBlueBright)
            }
            OutlinedButton(
                onClick = {
                    imageUploadLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                border = BorderStroke(1.dp, EmeraldPass.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("vault_upload_image_button")
            ) {
                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp), tint = EmeraldPass)
                Spacer(Modifier.width(6.dp))
                Text("Upload Image", color = EmeraldPass)
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("All (${cloudFiles.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SkyBlueMuted,
                    selectedLabelColor = SkyBlueBright
                )
            )
            StorageCategory.entries.forEach { cat ->
                val count = cloudFiles.count { it.category == cat.folderName }
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text("${cat.displayLabel} ($count)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SkyBlueMuted,
                        selectedLabelColor = SkyBlueBright
                    )
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        if (filteredFiles.isEmpty()) {
            Text(
                text = "No files stored in this category yet.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredFiles.take(15).forEach { file ->
                    val kb = maxOf(1L, file.sizeBytes / 1024L)
                    val catLabel = StorageCategory.fromFolder(file.category).displayLabel
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(
                                    imageVector = if (file.syncedToCloud) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                                    contentDescription = if (file.syncedToCloud) "Synced" else "Local Vault",
                                    tint = if (file.syncedToCloud) EmeraldPass else AmberWarn,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "$catLabel • ${kb} KB • ${if (file.syncedToCloud) "Cloud Synced" else "Local Cache"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        IconButton(onClick = { onPreviewCloudFile(file) }) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = "Download or Preview", tint = SkyBlueBright)
                        }
                        IconButton(onClick = { onDeleteCloudFile(file) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete File", tint = RoseAlert)
                        }
                    }
                }
            }
        }
    }
}
