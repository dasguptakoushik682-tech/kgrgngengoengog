package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamLanguage
import com.example.data.model.StudentProfile
import com.example.ui.components.SkyBlueGradientBanner
import com.example.ui.components.UserAvatar
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudentRegistrationScreen(
    initialName: String,
    initialSemester: String,
    initialRoll: String,
    initialLanguage: ExamLanguage,
    existingStudents: List<StudentProfile>,
    activeStudentId: String,
    onSelectExistingStudent: (String) -> Unit,
    onSave: (fullName: String, semester: String, rollNumber: String, language: ExamLanguage, asNewStudent: Boolean) -> Unit,
    onSwitchRole: () -> Unit,
    isCloudConnected: Boolean = false,
    initialPhotoUrl: String = "",
    isUploadingPhoto: Boolean = false,
    onUploadPhoto: (Uri) -> Unit = {}
) {
    BackHandler { onSwitchRole() }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var fullName by remember(initialName, activeStudentId) { mutableStateOf(initialName) }
    var semester by remember(initialSemester, activeStudentId) {
        mutableStateOf(initialSemester.ifBlank { "Class X" })
    }
    var rollNumber by remember(initialRoll, activeStudentId) { mutableStateOf(initialRoll) }
    var selectedLang by remember(initialLanguage, activeStudentId) { mutableStateOf(initialLanguage) }
    var registerAsNew by remember(activeStudentId) { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadPhoto(uri)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentAlignment = Alignment.TopCenter
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_hero_banner),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.22f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF040B16).copy(alpha = 0.78f),
                            ObsidianBlack.copy(alpha = 0.94f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .widthIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Student Section Setup",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                TextButton(
                    onClick = onSwitchRole,
                    modifier = Modifier.testTag("registration_switch_role_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.SwapHoriz,
                        contentDescription = "Back to Sections",
                        tint = SkyBluePrimary
                    )
                    Text(" Sections", color = SkyBlueBright)
                }
            }

            SkyBlueGradientBanner(
                badge = "VIDYASAGAR SCHOLAR",
                title = "Welcome, Future Achiever!",
                subtitle = "Select your Class, add your profile picture, and step into focused learning. Teachers & Admins can recognize you across every leaderboard."
            )

            // Profile Picture Picker Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianCard.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    UserAvatar(
                        photoUrl = initialPhotoUrl,
                        displayName = fullName.ifBlank { "Scholar" },
                        size = 72.dp,
                        isUploading = isUploadingPhoto,
                        editable = true,
                        onClick = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("student_reg_avatar")
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Profile Picture",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isUploadingPhoto) {
                                "Uploading profile photo to cloud..."
                            } else {
                                "Shown on your Student Dashboard and visible to Teachers & Administrators."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        OutlinedButton(
                            onClick = {
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isUploadingPhoto,
                            border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("student_pick_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = null,
                                tint = SkyBluePrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (initialPhotoUrl.isNotBlank()) "Change Profile Photo" else "Add Profile Photo",
                                color = SkyBlueBright
                            )
                        }
                    }
                }
            }

            if (!isCloudConnected && existingStudents.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Quick Switch Registered Scholar",
                        style = MaterialTheme.typography.labelMedium,
                        color = SkyBlueBright
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        existingStudents.forEach { s ->
                            FilterChip(
                                selected = !registerAsNew && s.userId == activeStudentId,
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    registerAsNew = false
                                    onSelectExistingStudent(s.userId)
                                },
                                label = { Text("${s.fullName} (${s.semester})") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        FilterChip(
                            selected = registerAsNew,
                            onClick = {
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                registerAsNew = true
                                fullName = ""
                                rollNumber = ""
                            },
                            label = { Text("+ New Student") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SkyBlueMuted,
                                selectedLabelColor = SkyBlueBright
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianCard.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it; validationError = null },
                        label = { Text("Full Name *") },
                        leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SkyBluePrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = SkyBlueBright
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_full_name_input")
                    )

                    OutlinedTextField(
                        value = semester,
                        onValueChange = { semester = it; validationError = null },
                        label = { Text("Select Your Class / Semester *") },
                        leadingIcon = { Icon(Icons.Filled.School, contentDescription = null) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SkyBluePrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = SkyBlueBright
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_semester_input")
                    )

                    Text(
                        text = "Select Class or Semester",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ExamDomainHelpers.CLASS_AND_SEMESTER_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = semester.equals(preset, ignoreCase = true),
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    semester = preset
                                    validationError = null
                                },
                                label = { Text(preset, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("student_class_chip_${preset.replace(" ", "_")}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = rollNumber,
                        onValueChange = { rollNumber = it },
                        label = { Text("Roll / Registration No. (Optional)") },
                        leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SkyBluePrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = SkyBlueBright
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_roll_input")
                    )

                    Text(
                        text = "Preferred Exam Language",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ExamLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = selectedLang == lang,
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    selectedLang = lang
                                },
                                label = { Text("${lang.displayName} (${lang.nativeLabel})") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            )
                        }
                    }

                    if (validationError != null) {
                        Text(
                            text = validationError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            if (fullName.trim().isEmpty()) {
                                validationError = "Please enter your Full Name."
                                return@Button
                            }
                            if (semester.trim().isEmpty()) {
                                validationError = "Please select your Class or Semester."
                                return@Button
                            }
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            onSave(fullName, semester, rollNumber, selectedLang, registerAsNew)
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SkyBluePrimary,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("student_register_submit_button")
                    ) {
                        Text(
                            text = "Continue to Student Dashboard",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
