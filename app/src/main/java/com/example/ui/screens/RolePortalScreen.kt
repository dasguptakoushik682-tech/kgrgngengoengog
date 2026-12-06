package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.InstituteSettings
import com.example.data.model.UserRole
import com.example.ui.components.UserAvatar
import com.example.ui.components.VidyasagarBrandEmblem
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val DAILY_MOTIVATIONS = listOf(
    "\"Success is the sum of small efforts, repeated day in and day out.\" — Keep learning, Vidyasagar Scholar!",
    "\"Every question you master today builds confidence for tomorrow's triumph.\"",
    "\"Focus on progress, stay curious, and trust your preparation — greatness follows consistency.\""
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RolePortalScreen(
    settings: InstituteSettings,
    examCount: Int,
    studentCount: Int,
    isCloudConnected: Boolean = false,
    cloudEmail: String? = null,
    cloudRole: UserRole? = null,
    isSigningIn: Boolean = false,
    userPhotoUrl: String = "",
    userDisplayName: String = "",
    isUploadingPhoto: Boolean = false,
    onUploadProfilePhoto: (Uri) -> Unit = {},
    onGoogleSignIn: () -> Unit = {},
    onGoogleSignOut: () -> Unit = {},
    onSelectRole: (UserRole) -> Unit
) {
    var quoteIndex by remember { mutableIntStateOf(0) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadProfilePhoto(uri)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        // Restored atmospheric obsidian banner background
        Image(
            painter = painterResource(id = R.drawable.img_hero_banner),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.32f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF040B16).copy(alpha = 0.72f),
                            ObsidianBlack.copy(alpha = 0.88f),
                            ObsidianBlack.copy(alpha = 0.96f)
                        )
                    )
                )
        )

        val isWideScreen = maxWidth >= 840.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Streamlined Top Header: Crest + Cloud Sync + Profile Picture Uploader (no redundant nav links)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1220.dp)
                    .padding(horizontal = if (isWideScreen) 32.dp else 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                VidyasagarBrandEmblem(
                    instituteName = settings.instituteName.substringBefore(" ").ifBlank { "VIDYASAGAR" },
                    subtitle = "INSTITUTE"
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (isCloudConnected) onGoogleSignOut() else onGoogleSignIn() },
                        enabled = !isSigningIn,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isCloudConnected) EmeraldPass.copy(alpha = 0.6f) else ObsidianBorder
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .testTag("google_cloud_sync_button")
                    ) {
                        if (isSigningIn) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = SkyBlueBright,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (isCloudConnected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                                contentDescription = if (isCloudConnected) "Cloud Sync Connected" else "Connect Google Cloud Sync",
                                tint = if (isCloudConnected) EmeraldPass else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                isSigningIn -> "Connecting..."
                                isCloudConnected -> cloudRole?.label?.take(7) ?: "Synced"
                                else -> "Cloud Sign-In"
                            },
                            color = if (isCloudConnected) EmeraldPass else TextPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    UserAvatar(
                        photoUrl = userPhotoUrl,
                        displayName = userDisplayName.ifBlank { cloudEmail ?: "Scholar" },
                        size = 48.dp,
                        isUploading = isUploadingPhoto,
                        editable = true,
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("front_profile_avatar_button")
                    )
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))

            // Supportive Front Hub with 3 Primary Sections: Student, Teacher, Admin
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1160.dp)
                    .padding(
                        horizontal = if (isWideScreen) 32.dp else 18.dp,
                        vertical = if (isWideScreen) 36.dp else 22.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = SkyBlueMuted.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = SkyBlueBright,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Student Support & Smart Examination Hub",
                            style = MaterialTheme.typography.labelLarge,
                            color = SkyBlueBright
                        )
                    }
                }

                val heroText = buildAnnotatedString {
                    withStyle(SpanStyle(color = TextPrimary)) {
                        append("Learn Boldly. Rise with ")
                    }
                    withStyle(SpanStyle(color = SkyBluePrimary)) {
                        append("Confidence.")
                    }
                }

                Text(
                    text = heroText,
                    fontSize = if (isWideScreen) 44.sp else 30.sp,
                    lineHeight = if (isWideScreen) 52.sp else 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 780.dp)
                )

                Text(
                    text = "Choose your section below to begin. Students select their class & upload a profile photo to start timed bilingual exams; Teachers & Administrators unlock full academic tools securely.",
                    style = if (isWideScreen) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 700.dp)
                )

                // Motivating Student Encouragement Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianCard.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 780.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { quoteIndex = (quoteIndex + 1) % DAILY_MOTIVATIONS.size }
                        .testTag("student_motivation_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(AmberWarn.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.EmojiEvents,
                                contentDescription = "Daily Motivation",
                                tint = AmberWarn,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "DAILY MOTIVATION FOR SCHOLARS (Tap to inspire)",
                                style = MaterialTheme.typography.labelSmall,
                                color = SkyBlueBright,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = DAILY_MOTIVATIONS[quoteIndex],
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PortalFeatureChip(Icons.Filled.AutoAwesome, "$examCount Live Exams")
                    PortalFeatureChip(Icons.Filled.School, "$studentCount Scholars")
                    PortalFeatureChip(Icons.Filled.Translate, "EN & বাংলা Bilingual")
                    if (isCloudConnected && !cloudEmail.isNullOrBlank()) {
                        PortalFeatureChip(Icons.Filled.CloudDone, "Synced: $cloudEmail")
                    }
                }

                Spacer(Modifier.height(4.dp))

                // 3 Primary Sections directly on the Front Screen
                if (isWideScreen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        RoleSelectionCard(
                            title = "Student Section",
                            subtitle = "Select your Class (V–XII / Semester), upload profile picture, take EN/বাংলা exams & track scores.",
                            icon = Icons.Filled.School,
                            accentColor = SkyBluePrimary,
                            isProtected = false,
                            testTag = "portal_student_button",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onSelectRole(UserRole.STUDENT) }
                        )
                        RoleSelectionCard(
                            title = "Teacher Section",
                            subtitle = "Passcode protected. OCR paper scanning, question builder, inspect students by Class & view profiles.",
                            icon = Icons.AutoMirrored.Filled.MenuBook,
                            accentColor = EmeraldPass,
                            isProtected = true,
                            testTag = "portal_teacher_button",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onSelectRole(UserRole.TEACHER) }
                        )
                        RoleSelectionCard(
                            title = "Admin Section",
                            subtitle = "Passcode protected. Create exams, add Admins, view student profiles by Class, results & security.",
                            icon = Icons.Filled.AdminPanelSettings,
                            accentColor = AmberWarn,
                            isProtected = true,
                            testTag = "portal_admin_button",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onSelectRole(UserRole.ADMIN) }
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RoleSelectionCard(
                            title = "Student Section",
                            subtitle = "Select your Class (V–XII / Semester), add profile photo, attempt EN/বাংলা exams & view merit rankings.",
                            icon = Icons.Filled.School,
                            accentColor = SkyBluePrimary,
                            isProtected = false,
                            testTag = "portal_student_button",
                            onClick = { onSelectRole(UserRole.STUDENT) }
                        )
                        RoleSelectionCard(
                            title = "Teacher Section",
                            subtitle = "Passcode protected. Create/OCR exams, publish papers, and browse student profiles grouped by Class.",
                            icon = Icons.AutoMirrored.Filled.MenuBook,
                            accentColor = EmeraldPass,
                            isProtected = true,
                            testTag = "portal_teacher_button",
                            onClick = { onSelectRole(UserRole.TEACHER) }
                        )
                        RoleSelectionCard(
                            title = "Admin Section",
                            subtitle = "Passcode protected. Create exams, add Administrators, inspect students by Class & manage governance.",
                            icon = Icons.Filled.AdminPanelSettings,
                            accentColor = AmberWarn,
                            isProtected = true,
                            testTag = "portal_admin_button",
                            onClick = { onSelectRole(UserRole.ADMIN) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoleSelectionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    isProtected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ObsidianCard.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.28f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    if (isProtected) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Passcode Protected",
                            tint = accentColor,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Enter $title",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun PortalFeatureChip(icon: ImageVector, label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ObsidianCard.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = SkyBlueBright,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )
        }
    }
}
