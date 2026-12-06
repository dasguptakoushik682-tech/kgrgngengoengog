package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.ai.ExtractedExamOutput
import com.example.data.ai.mergeAndDeduplicateQuestions
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.InstituteSettings
import com.example.data.model.QuestionBankItem
import com.example.data.model.QuestionDraft
import com.example.data.model.SubjectLanguageMode
import com.example.data.model.TranslationDiagnosticsState
import com.example.data.model.TranslationStatus
import com.example.data.model.UiState
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.QuestionPaperDropZone
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.RoseContainer
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.ExamBuilderSeed
import com.example.ui.viewmodel.OcrProgressState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherExamBuilderScreen(
    seed: ExamBuilderSeed,
    teacherName: String,
    settings: InstituteSettings,
    ocrBitmaps: List<Bitmap>,
    ocrState: UiState<ExtractedExamOutput>?,
    ocrProgress: OcrProgressState = OcrProgressState(),
    autoTranslateBilingual: Boolean = true,
    onToggleAutoTranslate: (Boolean) -> Unit = {},
    isTranslating: Boolean,
    questionBankItems: List<QuestionBankItem> = emptyList(),
    isPolishingWithAi: Boolean = false,
    onPickPdf: (Uri, denseMode: Boolean, append: Boolean) -> Unit,
    onPickImages: (List<Uri>, denseMode: Boolean, append: Boolean) -> Unit,
    onPickPdfWithMode: ((Uri, denseMode: Boolean, append: Boolean, subjectMode: SubjectLanguageMode) -> Unit)? = null,
    onPickImagesWithMode: ((List<Uri>, denseMode: Boolean, append: Boolean, subjectMode: SubjectLanguageMode) -> Unit)? = null,
    onPickCameraImagesWithMode: ((List<Uri>, denseMode: Boolean, append: Boolean, subjectMode: SubjectLanguageMode) -> Unit)? = null,
    onCancelOcr: () -> Unit = {},
    onPolishWithAi: (List<QuestionDraft>, String, (List<QuestionDraft>) -> Unit) -> Unit = { _, _, _ -> },
    onSaveToQuestionBank: (drafts: List<QuestionDraft>, subject: String, semester: String, setName: String) -> Unit = { _, _, _, _ -> },
    onDeleteBankItem: (String) -> Unit = {},
    onDeleteBankSet: (String) -> Unit = {},
    onTranslateDraft: (QuestionDraft, (QuestionDraft) -> Unit) -> Unit,
    onTranslateAllDrafts: (List<QuestionDraft>, (List<QuestionDraft>) -> Unit) -> Unit = { _, _ -> },
    onTranslateDraftWithMode: ((QuestionDraft, SubjectLanguageMode, (QuestionDraft) -> Unit) -> Unit)? = null,
    onTranslateAllDraftsWithMode: ((List<QuestionDraft>, SubjectLanguageMode, (List<QuestionDraft>) -> Unit) -> Unit)? = null,
    onSaveExam: (
        existingExamId: String?,
        titleEn: String,
        titleBn: String,
        subject: String,
        semester: String,
        examDate: String,
        durationMinutes: Int,
        passPercentage: Int,
        allowEnglish: Boolean,
        allowBengali: Boolean,
        publishImmediately: Boolean,
        drafts: List<QuestionDraft>,
        teacherName: String
    ) -> Unit,
    translationDiagnostics: TranslationDiagnosticsState = TranslationDiagnosticsState(),
    onTranslateHeaderAndDrafts: (
        (
            titleEn: String,
            titleBn: String,
            instructionsEn: String,
            instructionsBn: String,
            drafts: List<QuestionDraft>,
            mode: SubjectLanguageMode,
            onDone: (String, String, String, String, List<QuestionDraft>) -> Unit
        ) -> Unit
    )? = null,
    onSaveExamWithInstructions: (
        (
            existingExamId: String?,
            titleEn: String,
            titleBn: String,
            subject: String,
            semester: String,
            examDate: String,
            durationMinutes: Int,
            passPercentage: Int,
            allowEnglish: Boolean,
            allowBengali: Boolean,
            publishImmediately: Boolean,
            drafts: List<QuestionDraft>,
            teacherName: String,
            instructionsEn: String,
            instructionsBn: String
        ) -> Unit
    )? = null,
    onCreateSampleJavaExam: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    BackHandler { onBack() }

    val existing = seed.existingExam
    var activeMethod by remember(seed) { mutableStateOf(seed.initialMode) } // manual | pdf | image
    var titleEn by remember(seed) { mutableStateOf(existing?.titleEn.orEmpty()) }
    var titleBn by remember(seed) { mutableStateOf(existing?.titleBn.orEmpty()) }
    var instructionsEn by remember(seed) { mutableStateOf(existing?.instructionsEn.orEmpty()) }
    var instructionsBn by remember(seed) { mutableStateOf(existing?.instructionsBn.orEmpty()) }
    var subject by remember(seed) { mutableStateOf(existing?.subject.orEmpty()) }
    var semester by remember(seed) { mutableStateOf(existing?.semester ?: "Semester 1") }
    var examDate by remember(seed) {
        mutableStateOf(
            existing?.examDate ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        )
    }
    var durationMinutes by remember(seed) {
        mutableIntStateOf(existing?.durationMinutes ?: settings.defaultDurationMinutes)
    }
    var customDurationText by remember(seed) { mutableStateOf(durationMinutes.toString()) }
    var passPercentage by remember(seed) {
        mutableIntStateOf(existing?.passPercentage ?: settings.passPercentage)
    }
    var subjectMode by remember(seed) {
        mutableStateOf(
            if (existing != null) {
                ExamDomainHelpers.resolveSubjectLanguageMode(
                    existing.allowEnglish,
                    existing.allowBengali,
                    existing.subject
                )
            } else {
                ExamDomainHelpers.resolveSubjectLanguageMode(
                    settings.allowEnglish,
                    settings.allowBengali,
                    ""
                )
            }
        )
    }
    var allowEnglish by remember(seed) { mutableStateOf(existing?.allowEnglish ?: subjectMode.allowEnglish) }
    var allowBengali by remember(seed) { mutableStateOf(existing?.allowBengali ?: subjectMode.allowBengali) }
    var languageViewFilter by remember(seed) {
        mutableStateOf(
            when (subjectMode) {
                SubjectLanguageMode.BENGALI_SUBJECT -> "bn"
                SubjectLanguageMode.ENGLISH_SUBJECT -> "en"
                SubjectLanguageMode.GENERAL -> "both"
            }
        )
    }

    fun selectSubjectMode(newMode: SubjectLanguageMode, syncSubjectName: Boolean) {
        subjectMode = newMode
        allowEnglish = newMode.allowEnglish
        allowBengali = newMode.allowBengali
        languageViewFilter = when (newMode) {
            SubjectLanguageMode.BENGALI_SUBJECT -> "bn"
            SubjectLanguageMode.ENGLISH_SUBJECT -> "en"
            SubjectLanguageMode.GENERAL -> "both"
        }
        if (syncSubjectName) {
            when (newMode) {
                SubjectLanguageMode.BENGALI_SUBJECT -> {
                    if (subject.isBlank() || ExamDomainHelpers.inferSubjectLanguageMode(subject) != SubjectLanguageMode.BENGALI_SUBJECT) {
                        subject = "Bengali"
                    }
                }
                SubjectLanguageMode.ENGLISH_SUBJECT -> {
                    if (subject.isBlank() || ExamDomainHelpers.inferSubjectLanguageMode(subject) != SubjectLanguageMode.ENGLISH_SUBJECT) {
                        subject = "English"
                    }
                }
                SubjectLanguageMode.GENERAL -> {
                    if (ExamDomainHelpers.inferSubjectLanguageMode(subject) != SubjectLanguageMode.GENERAL) {
                        subject = ""
                    }
                }
            }
        }
    }

    fun launchPdfOcr(uri: Uri, dense: Boolean, append: Boolean) {
        val withMode = onPickPdfWithMode
        if (withMode != null) {
            withMode(uri, dense, append, subjectMode)
        } else {
            onPickPdf(uri, dense, append)
        }
    }

    fun launchImageOcr(uris: List<Uri>, dense: Boolean, append: Boolean) {
        val withMode = onPickImagesWithMode
        if (withMode != null) {
            withMode(uris, dense, append, subjectMode)
        } else {
            onPickImages(uris, dense, append)
        }
    }

    fun launchCameraOcr(uris: List<Uri>, dense: Boolean, append: Boolean) {
        val withCamera = onPickCameraImagesWithMode
        if (withCamera != null) {
            withCamera(uris, dense, append, subjectMode)
        } else {
            launchImageOcr(uris, dense, append)
        }
    }

    fun launchTranslateDraft(draft: QuestionDraft, cb: (QuestionDraft) -> Unit) {
        val withMode = onTranslateDraftWithMode
        if (withMode != null) {
            withMode(draft, subjectMode, cb)
        } else {
            onTranslateDraft(draft, cb)
        }
    }

    fun launchTranslateAll(list: List<QuestionDraft>, cb: (List<QuestionDraft>) -> Unit) {
        val withMode = onTranslateAllDraftsWithMode
        if (withMode != null) {
            withMode(list, subjectMode, cb)
        } else {
            onTranslateAllDrafts(list, cb)
        }
    }

    var denseMode by remember(seed) { mutableStateOf(false) }
    var appendMode by remember(seed) { mutableStateOf(false) }
    var activeBatchId by remember(seed) { mutableLongStateOf(-1L) }
    var preBatchDrafts by remember(seed) { mutableStateOf<List<QuestionDraft>>(emptyList()) }
    var lastPdfUri by remember(seed) { mutableStateOf<Uri?>(null) }
    var lastImageUris by remember(seed) { mutableStateOf<List<Uri>>(emptyList()) }
    var lastImageWasCamera by remember(seed) { mutableStateOf(false) }

    var rawOcrText by remember(seed) { mutableStateOf("") }
    var showRawOcr by remember { mutableStateOf(false) }
    var errorBanner by remember { mutableStateOf<String?>(null) }

    var showBulkEntryDialog by remember { mutableStateOf(false) }
    var showQuestionBankBrowser by remember { mutableStateOf(false) }
    var bankSaveTargetDrafts by remember { mutableStateOf<List<QuestionDraft>?>(null) }
    var reviewFilter by remember { mutableStateOf("all") }

    val drafts = remember(seed) {
        mutableStateListOf<QuestionDraft>().apply {
            if (seed.drafts.isNotEmpty()) {
                addAll(seed.drafts)
            } else if (seed.initialMode == "manual") {
                add(createBlankDraft())
            }
        }
    }

    // Apply extracted OCR questions progressively (page by page) and merge cleanly on Append / Hybrid runs
    LaunchedEffect(ocrState, ocrProgress.appendBatchId) {
        if (ocrProgress.appendBatchId != 0L && ocrProgress.appendBatchId != activeBatchId) {
            activeBatchId = ocrProgress.appendBatchId
            preBatchDrafts = if (ocrProgress.appendToExisting) {
                drafts.filterNot { it.isEffectivelyBlank() }
            } else {
                emptyList()
            }
        }
        when (ocrState) {
            is UiState.Loading -> {
                errorBanner = null
            }
            is UiState.Error -> {
                errorBanner = ocrState.message
            }
            is UiState.Success -> {
                val out = ocrState.data
                rawOcrText = out.rawOcrText
                if (subject.isBlank() && out.suggestedSubject.isNotBlank()) {
                    subject = out.suggestedSubject
                    val inferred = ExamDomainHelpers.inferSubjectLanguageMode(out.suggestedSubject)
                    if (inferred != SubjectLanguageMode.GENERAL && subjectMode == SubjectLanguageMode.GENERAL) {
                        selectSubjectMode(inferred, syncSubjectName = false)
                    }
                }
                if (subjectMode != SubjectLanguageMode.BENGALI_SUBJECT && titleEn.isBlank()) {
                    titleEn = out.suggestedTitleEn
                }
                if (subjectMode != SubjectLanguageMode.ENGLISH_SUBJECT && titleBn.isBlank()) {
                    titleBn = out.suggestedTitleBn
                }
                if (subjectMode != SubjectLanguageMode.BENGALI_SUBJECT && instructionsEn.isBlank()) {
                    instructionsEn = out.suggestedInstructionsEn
                }
                if (subjectMode != SubjectLanguageMode.ENGLISH_SUBJECT && instructionsBn.isBlank()) {
                    instructionsBn = out.suggestedInstructionsBn
                }

                val sanitizedOut = out.questions.map { ExamDomainHelpers.sanitizeDraftForMode(it, subjectMode) }
                val combined = if (ocrProgress.appendToExisting && preBatchDrafts.isNotEmpty()) {
                    mergeAndDeduplicateQuestions(preBatchDrafts + sanitizedOut)
                } else {
                    sanitizedOut
                }
                errorBanner = when {
                    !out.translationError.isNullOrBlank() -> ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
                    combined.size > ExamDomainHelpers.MAX_EXAM_QUESTIONS ->
                        "${combined.size} questions detected. Trim extras or save sets to Question Bank so the published exam stays within ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions."
                    else -> null
                }
                drafts.clear()
                drafts.addAll(combined)
            }
            null -> Unit
        }
    }

    // PDF Picker (SAF OpenDocument - zero permissions, supports unlimited multi-page PDFs)
    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            activeMethod = "pdf"
            lastPdfUri = uri
            lastImageUris = emptyList()
            lastImageWasCamera = false
            val shouldAppend = drafts.any { !it.isEffectivelyBlank() } && appendMode
            launchPdfOcr(uri, denseMode, shouldAppend)
        }
    }

    // Unlimited Bulk Multi-Image Document Picker (JPEG/JPG/PNG — removes Photo Picker 30-item cap)
    val multiImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            activeMethod = "image"
            lastPdfUri = null
            lastImageUris = uris
            lastImageWasCamera = false
            val shouldAppend = drafts.any { !it.isEffectivelyBlank() } && appendMode
            launchImageOcr(uris, denseMode, shouldAppend)
        }
    }

    // Camera Capture with FileProvider + CAMERA permission (supports multi-page scanning)
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            activeMethod = "image"
            lastPdfUri = null
            lastImageUris = listOf(uri)
            lastImageWasCamera = true
            val shouldAppend = drafts.any { !it.isEffectivelyBlank() } && appendMode
            appendMode = true // keep appending subsequent camera shots automatically
            launchCameraOcr(listOf(uri), denseMode, shouldAppend)
        }
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createTempCameraUri(context)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            errorBanner = "Camera permission is required to scan a question paper."
        }
    }

    Scaffold(
        containerColor = ObsidianBlack,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (existing != null) "Edit Exam" else "Create Examination",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianSurface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .systemBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            val isLaptopSplit = maxWidth >= 900.dp

            val setupSection: @Composable () -> Unit = {
                SectionHeader("Creation Method", "Manual entry, multi-page PDF, batch images, or Camera OCR")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MethodChip(
                        selected = activeMethod == "manual",
                        icon = Icons.Filled.EditNote,
                        label = "Manual",
                        onClick = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            activeMethod = "manual"
                        },
                        modifier = Modifier.weight(1f)
                    )
                    MethodChip(
                        selected = activeMethod == "pdf",
                        icon = Icons.Filled.PictureAsPdf,
                        label = "PDF Upload",
                        onClick = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            activeMethod = "pdf"
                            pdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        modifier = Modifier.weight(1f)
                    )
                    MethodChip(
                        selected = activeMethod == "image",
                        icon = Icons.Filled.Image,
                        label = "Image(s) OCR",
                        onClick = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            activeMethod = "image"
                            multiImagePickerLauncher.launch(
                                arrayOf("image/jpeg", "image/jpg", "image/png", "image/*")
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Scan Options: Dense 3-Band Mode (40-100 Qs/page) + Append Multi-Page mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = denseMode,
                        onClick = { denseMode = !denseMode },
                        label = { Text("Dense Paper (40–100 Qs/page)") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.GridView,
                                contentDescription = "Dense mode",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SkyBlueMuted,
                            selectedLabelColor = SkyBlueBright,
                            selectedLeadingIconColor = SkyBlueBright
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("dense_mode_chip")
                    )

                    if (drafts.isNotEmpty()) {
                        FilterChip(
                            selected = appendMode,
                            onClick = { appendMode = !appendMode },
                            label = { Text("+ Append Pages") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Layers,
                                    contentDescription = "Append mode",
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldContainer,
                                selectedLabelColor = EmeraldPass,
                                selectedLeadingIconColor = EmeraldPass
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("append_mode_chip")
                        )
                    }
                }

                // Smart Language Mode Banner / Auto Bilingual Translation Switch
                if (subjectMode == SubjectLanguageMode.GENERAL) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianCard,
                        border = BorderStroke(
                            1.dp,
                            if (autoTranslateBilingual) SkyBluePrimary.copy(alpha = 0.45f) else ObsidianBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Translate,
                                    contentDescription = "Bilingual Translation",
                                    tint = if (autoTranslateBilingual) SkyBluePrimary else TextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Auto Bilingual Translation (EN ↔ বাংলা)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (autoTranslateBilingual) {
                                            "ON: Translates extracted questions into English & Bengali"
                                        } else {
                                            "OFF: Keeps original extracted language only"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = autoTranslateBilingual,
                                onCheckedChange = onToggleAutoTranslate,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianBlack,
                                    checkedTrackColor = SkyBluePrimary
                                ),
                                modifier = Modifier.testTag("auto_bilingual_translation_switch")
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SkyBlueMuted.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auto_translation_disabled_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Translate,
                                contentDescription = null,
                                tint = SkyBlueBright,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "${subjectMode.label} • Auto-Translation Disabled",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = SkyBlueBright,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) {
                                        "শুধুমাত্র বাংলা প্রশ্ন, বাংলা অপশন ও বাংলা নির্দেশিকা ব্যবহৃত হবে"
                                    } else {
                                        "Only English questions & options will be created (no Bengali translation)"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            val uri = createTempCameraUri(context)
                            pendingCameraUri = uri
                            takePictureLauncher.launch(uri)
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("camera_scan_button")
                ) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = "Camera Scan", tint = SkyBluePrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (drafts.any { !it.isEffectivelyBlank() } && appendMode) {
                            "+ Scan Next Page (Camera)"
                        } else {
                            "Scan Question Paper with Camera"
                        },
                        color = SkyBlueBright
                    )
                }

                QuestionPaperDropZone(
                    title = "Drag & Drop Question Paper(s) from Folder",
                    subtitle = "Drop unlimited JPG/JPEG/PNG page images or multi-page PDFs — scanned locally on-device with zero quota limits.",
                    testTag = "builder_dropzone",
                    onFilesReady = { imageUris, pdfUri ->
                        errorBanner = null
                        val shouldAppend = drafts.any { !it.isEffectivelyBlank() } && appendMode
                        if (pdfUri != null) {
                            activeMethod = "pdf"
                            lastPdfUri = pdfUri
                            lastImageUris = emptyList()
                            lastImageWasCamera = false
                            launchPdfOcr(pdfUri, denseMode, shouldAppend)
                        } else if (imageUris.isNotEmpty()) {
                            activeMethod = "image"
                            lastPdfUri = null
                            lastImageUris = imageUris
                            lastImageWasCamera = false
                            launchImageOcr(imageUris, denseMode, shouldAppend)
                        }
                    },
                    onError = { msg -> errorBanner = msg }
                )

                // Dedicated OCR Review Center (Thumbnails + Zoom, Engine & Confidence Score, AI Cleanup)
                if (ocrBitmaps.isNotEmpty() || ocrState != null || ocrProgress.isScanning) {
                    OcrReviewCenterCard(
                        ocrBitmaps = ocrBitmaps,
                        ocrState = ocrState,
                        ocrProgress = ocrProgress,
                        drafts = drafts,
                        rawOcrText = rawOcrText,
                        showRawOcr = showRawOcr,
                        isPolishingWithAi = isPolishingWithAi,
                        denseMode = denseMode,
                        canRetry = lastPdfUri != null || lastImageUris.isNotEmpty(),
                        onToggleRawOcr = { showRawOcr = !showRawOcr },
                        onCancelOcr = onCancelOcr,
                        onRetryDenseMode = {
                            denseMode = true
                            val pdf = lastPdfUri
                            val shouldAppend = drafts.any { !it.isEffectivelyBlank() } && appendMode
                            if (pdf != null) {
                                launchPdfOcr(pdf, true, shouldAppend)
                            } else if (lastImageUris.isNotEmpty()) {
                                if (lastImageWasCamera) {
                                    launchCameraOcr(lastImageUris, true, shouldAppend)
                                } else {
                                    launchImageOcr(lastImageUris, true, shouldAppend)
                                }
                            }
                        },
                        onPolishWithAi = {
                            onPolishWithAi(drafts.toList(), rawOcrText) { polished ->
                                drafts.clear()
                                drafts.addAll(polished)
                            }
                        }
                    )
                }

                // Exam Header, Subject Type Selection & Timer System
                ObsidianCardContainer {
                    Text("Exam Details & Subject Type", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = "Subject Type (Smart Language Mode)",
                        style = MaterialTheme.typography.labelMedium,
                        color = SkyBlueBright
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SubjectLanguageMode.entries.forEach { modeOption ->
                            val tag = when (modeOption) {
                                SubjectLanguageMode.GENERAL -> "subject_mode_general"
                                SubjectLanguageMode.BENGALI_SUBJECT -> "subject_mode_bengali"
                                SubjectLanguageMode.ENGLISH_SUBJECT -> "subject_mode_english"
                            }
                            FilterChip(
                                selected = subjectMode == modeOption,
                                onClick = { selectSubjectMode(modeOption, syncSubjectName = true) },
                                label = { Text(modeOption.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(tag)
                            )
                        }
                    }
                    Text(
                        text = subjectMode.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))

                    if (subjectMode != SubjectLanguageMode.BENGALI_SUBJECT) {
                        OutlinedTextField(
                            value = titleEn,
                            onValueChange = { titleEn = it },
                            label = {
                                Text(
                                    if (subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT) {
                                        "Exam Title (English) *"
                                    } else {
                                        "Exam Title (English) *"
                                    }
                                )
                            },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("exam_title_en_input")
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    if (subjectMode != SubjectLanguageMode.ENGLISH_SUBJECT) {
                        OutlinedTextField(
                            value = titleBn,
                            onValueChange = { titleBn = it },
                            label = {
                                Text(
                                    if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) {
                                        "পরীক্ষার নাম (বাংলা) *"
                                    } else {
                                        "Exam Title (বাংলা - Bengali)"
                                    }
                                )
                            },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("exam_title_bn_input")
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    if (subjectMode != SubjectLanguageMode.BENGALI_SUBJECT) {
                        OutlinedTextField(
                            value = instructionsEn,
                            onValueChange = { instructionsEn = it },
                            label = { Text("Exam Instructions (English)") },
                            maxLines = 3,
                            colors = fieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("exam_instructions_en_input")
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    if (subjectMode != SubjectLanguageMode.ENGLISH_SUBJECT) {
                        OutlinedTextField(
                            value = instructionsBn,
                            onValueChange = { instructionsBn = it },
                            label = {
                                Text(
                                    if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) {
                                        "বাংলা নির্দেশিকা"
                                    } else {
                                        "Exam Instructions (বাংলা - Bengali)"
                                    }
                                )
                            },
                            maxLines = 3,
                            colors = fieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("exam_instructions_bn_input")
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = subject,
                            onValueChange = { typed ->
                                subject = typed
                                val inferred = ExamDomainHelpers.inferSubjectLanguageMode(typed)
                                if (typed.isNotBlank() && inferred != subjectMode) {
                                    selectSubjectMode(inferred, syncSubjectName = false)
                                }
                            },
                            label = { Text("Subject Name *") },
                            placeholder = {
                                Text(
                                    text = "e.g., Financial Accounting, Java Programming",
                                    maxLines = 1
                                )
                            },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("exam_subject_input")
                        )
                        OutlinedTextField(
                            value = semester,
                            onValueChange = { semester = it },
                            label = { Text("Class / Semester *") },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("exam_semester_input")
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Quick Select Class / Semester",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ExamDomainHelpers.CLASS_AND_SEMESTER_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = semester.equals(preset, ignoreCase = true),
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    semester = preset
                                },
                                label = { Text(preset) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = examDate,
                            onValueChange = { examDate = it },
                            label = { Text("Exam Date") },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = passPercentage.toString(),
                            onValueChange = { v ->
                                passPercentage = v.toIntOrNull()?.coerceIn(0, 100) ?: 40
                            },
                            label = { Text("Pass %") },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier.weight(0.6f)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Duration Timer (Minutes)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(15, 30, 60, 90, 120, 180).forEach { mins ->
                            FilterChip(
                                selected = durationMinutes == mins,
                                onClick = {
                                    durationMinutes = mins
                                    customDurationText = mins.toString()
                                },
                                label = { Text("${mins}m") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                )
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = customDurationText,
                        onValueChange = { txt ->
                            customDurationText = txt.filter { it.isDigit() }
                            customDurationText.toIntOrNull()?.let {
                                if (it in 1..600) durationMinutes = it
                            }
                        },
                        label = { Text("Custom Duration (Minutes)") },
                        singleLine = true,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = allowEnglish,
                            enabled = subjectMode == SubjectLanguageMode.GENERAL,
                            onCheckedChange = { checked ->
                                if (!checked && !allowBengali) {
                                    errorBanner = "At least one exam language (English or Bengali) must stay enabled."
                                } else {
                                    errorBanner = null
                                    allowEnglish = checked
                                }
                            }
                        )
                        Text("English Medium", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(12.dp))
                        Checkbox(
                            checked = allowBengali,
                            enabled = subjectMode == SubjectLanguageMode.GENERAL,
                            onCheckedChange = { checked ->
                                if (!checked && !allowEnglish) {
                                    errorBanner = "At least one exam language (English or Bengali) must stay enabled."
                                } else {
                                    errorBanner = null
                                    allowBengali = checked
                                }
                            }
                        )
                        Text("Bengali Medium (বাংলা)", style = MaterialTheme.typography.bodySmall)
                    }
                }

                // Translation Diagnostics Card
                ObsidianCardContainer(
                    modifier = Modifier.testTag("translation_diagnostics_card")
                ) {
                    val diagColor = when (translationDiagnostics.status) {
                        TranslationStatus.SUCCESS -> EmeraldPass
                        TranslationStatus.FAILED -> RoseAlert
                        TranslationStatus.UNAVAILABLE, TranslationStatus.TRANSLATING -> AmberWarn
                        TranslationStatus.DISABLED, TranslationStatus.IDLE -> TextSecondary
                    }
                    val diagContainer = when (translationDiagnostics.status) {
                        TranslationStatus.SUCCESS -> EmeraldContainer
                        TranslationStatus.FAILED -> RoseContainer
                        TranslationStatus.UNAVAILABLE, TranslationStatus.TRANSLATING -> AmberContainer
                        TranslationStatus.DISABLED, TranslationStatus.IDLE -> ObsidianSurface
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Translate,
                                contentDescription = "Translation Diagnostics",
                                tint = diagColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Translation Diagnostics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        StatusBadge(
                            text = translationDiagnostics.status.label,
                            color = diagColor,
                            containerColor = diagContainer
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Translation Status: ${translationDiagnostics.status.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = diagColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("translation_status_text")
                    )
                    Text(
                        text = "Source Language: ${translationDiagnostics.sourceLanguage}  •  Target Language: ${translationDiagnostics.targetLanguage}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Engine: ${translationDiagnostics.engineUsed}  •  Cache Hits: ${translationDiagnostics.cacheHits}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.testTag("translation_engine_text")
                    )
                    Text(
                        text = "Offline Models: ${translationDiagnostics.offlineModelsStatus}",
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldPass,
                        modifier = Modifier.testTag("translation_offline_models_text")
                    )
                    Text(
                        text = "Translation Success: ${translationDiagnostics.successCount}  •  Translation Failure: ${translationDiagnostics.failureCount}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = TextPrimary,
                        modifier = Modifier.testTag("translation_counts_text")
                    )
                    if (!translationDiagnostics.lastError.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = RoseContainer,
                            border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("translation_diagnostics_error")
                        ) {
                            Text(
                                text = translationDiagnostics.lastError.orEmpty(),
                                color = RoseAlert,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    if (onCreateSampleJavaExam != null) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onCreateSampleJavaExam,
                            enabled = !isTranslating && !ocrProgress.isScanning,
                            border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("create_sample_java_exam_button")
                        ) {
                            Icon(Icons.Filled.Translate, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Verify Sample Translation (What is Java?)", color = SkyBlueBright)
                        }
                    }
                }
            }

            fun LazyListScope.questionsListItems() {
                item(key = "questions_header") {
                    val atLimit = drafts.size >= ExamDomainHelpers.MAX_EXAM_QUESTIONS
                    val nearLimit = drafts.size >= (ExamDomainHelpers.MAX_EXAM_QUESTIONS - 20)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(
                            title = "Questions (${drafts.size})",
                            subtitle = "Max ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} Qs • Total Marks: ${drafts.sumOf { it.marks }} • Tap A/B/C/D to set key",
                            trailing = {
                                Button(
                                    onClick = {
                                        if (drafts.size < ExamDomainHelpers.MAX_EXAM_QUESTIONS) {
                                            drafts.add(createBlankDraft())
                                        } else {
                                            errorBanner = "Maximum limit of ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions reached."
                                        }
                                    },
                                    enabled = !atLimit,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SkyBlueMuted,
                                        contentColor = SkyBlueBright
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("add_question_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Add Question", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (atLimit) "Max ${ExamDomainHelpers.MAX_EXAM_QUESTIONS}" else "Add Q")
                                }
                            }
                        )
                        if (nearLimit) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (atLimit) RoseContainer else AmberContainer,
                                border = BorderStroke(1.dp, if (atLimit) RoseAlert.copy(alpha = 0.6f) else AmberWarn.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("question_limit_warning")
                            ) {
                                Text(
                                    text = if (atLimit) {
                                        "Maximum limit of ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions reached. Remove a question before adding another."
                                    } else {
                                        "Approaching ${ExamDomainHelpers.MAX_EXAM_QUESTIONS}-question exam limit (${drafts.size}/${ExamDomainHelpers.MAX_EXAM_QUESTIONS})."
                                    },
                                    color = if (atLimit) RoseAlert else AmberWarn,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        // Bulk Manual Entry + Reusable Question Bank + Hybrid Tools
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showBulkEntryDialog = true },
                                enabled = !atLimit,
                                border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("bulk_manual_entry_button")
                            ) {
                                Icon(Icons.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                                Spacer(Modifier.width(6.dp))
                                Text("Bulk Entry", color = SkyBlueBright, maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = { showQuestionBankBrowser = true },
                                border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("open_question_bank_button")
                            ) {
                                Icon(Icons.Filled.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                                Spacer(Modifier.width(6.dp))
                                Text("Question Bank (${questionBankItems.size})", color = SkyBlueBright, maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    val saveable = drafts.filter { !it.isEffectivelyBlank() }
                                    if (saveable.isEmpty()) {
                                        errorBanner = "Enter or scan at least 1 question before saving a set to Question Bank."
                                    } else {
                                        bankSaveTargetDrafts = saveable
                                    }
                                },
                                border = BorderStroke(1.dp, EmeraldPass.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("save_to_question_bank_button")
                            ) {
                                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp), tint = EmeraldPass)
                                Spacer(Modifier.width(6.dp))
                                Text("Save Set to Bank", color = EmeraldPass, maxLines = 1)
                            }
                        }

                        if (drafts.isNotEmpty()) {
                            val lowConfCount = drafts.count { it.sourcePage > 0 && it.ocrConfidence < 0.78f }
                            val missingKeyCount = drafts.count { it.correctOption !in listOf("A", "B", "C", "D") }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = reviewFilter == "all",
                                    onClick = { reviewFilter = "all" },
                                    label = { Text("All (${drafts.size})") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SkyBlueMuted,
                                        selectedLabelColor = SkyBlueBright
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("review_filter_all")
                                )
                                FilterChip(
                                    selected = reviewFilter == "low_conf",
                                    onClick = { reviewFilter = if (reviewFilter == "low_conf") "all" else "low_conf" },
                                    label = { Text("Low Confidence ($lowConfCount)") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AmberContainer,
                                        selectedLabelColor = AmberWarn
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("review_filter_low_conf")
                                )
                                FilterChip(
                                    selected = reviewFilter == "missing_key",
                                    onClick = { reviewFilter = if (reviewFilter == "missing_key") "all" else "missing_key" },
                                    label = { Text("Missing Key ($missingKeyCount)") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AmberContainer,
                                        selectedLabelColor = AmberWarn
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("review_filter_missing_key")
                                )
                            }

                            if (subjectMode == SubjectLanguageMode.GENERAL) {
                                // Teacher Control: View & Edit English Version, Bengali Version, or Both before publishing
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = languageViewFilter == "both",
                                        onClick = { languageViewFilter = "both" },
                                        label = { Text("View Both (EN + বাংলা)") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SkyBlueMuted,
                                            selectedLabelColor = SkyBlueBright
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("view_mode_both")
                                    )
                                    FilterChip(
                                        selected = languageViewFilter == "en",
                                        onClick = { languageViewFilter = "en" },
                                        label = { Text("English Version") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SkyBlueMuted,
                                            selectedLabelColor = SkyBlueBright
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("view_mode_english")
                                    )
                                    FilterChip(
                                        selected = languageViewFilter == "bn",
                                        onClick = { languageViewFilter = "bn" },
                                        label = { Text("Bengali Version (বাংলা)") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SkyBlueMuted,
                                            selectedLabelColor = SkyBlueBright
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("view_mode_bengali")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            errorBanner = null
                                            val headerFn = onTranslateHeaderAndDrafts
                                            if (headerFn != null) {
                                                headerFn(
                                                    titleEn,
                                                    titleBn,
                                                    instructionsEn,
                                                    instructionsBn,
                                                    drafts.toList(),
                                                    subjectMode
                                                ) { newTEn, newTBn, newIEn, newIBn, updated ->
                                                    if (newTEn.isNotBlank()) titleEn = newTEn
                                                    if (newTBn.isNotBlank()) titleBn = newTBn
                                                    if (newIEn.isNotBlank()) instructionsEn = newIEn
                                                    if (newIBn.isNotBlank()) instructionsBn = newIBn
                                                    drafts.clear()
                                                    drafts.addAll(updated)
                                                }
                                            } else {
                                                launchTranslateAll(drafts.toList()) { updated ->
                                                    drafts.clear()
                                                    drafts.addAll(updated)
                                                }
                                            }
                                        },
                                        enabled = !isTranslating && !ocrProgress.isScanning,
                                        border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("sync_all_translations_button")
                                    ) {
                                        Icon(Icons.Filled.Translate, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (isTranslating) "Translating..." else "Sync EN ↔ বাংলা All (${drafts.size})",
                                            color = SkyBlueBright,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val filteredIndexedDrafts = drafts.mapIndexed { idx, d -> idx to d }
                    .filter { (_, d) ->
                        when (reviewFilter) {
                            "low_conf" -> d.sourcePage > 0 && d.ocrConfidence < 0.78f
                            "missing_key" -> d.correctOption !in listOf("A", "B", "C", "D")
                            else -> true
                        }
                    }

                items(filteredIndexedDrafts, key = { (_, d) -> d.id }) { (actualIdx, draft) ->
                    QuestionDraftEditorCard(
                        index = actualIdx,
                        draft = draft,
                        isTranslating = isTranslating,
                        subjectMode = subjectMode,
                        languageViewFilter = languageViewFilter,
                        canMoveUp = actualIdx > 0,
                        canMoveDown = actualIdx < drafts.lastIndex,
                        canMergeWithNext = actualIdx < drafts.lastIndex,
                        onUpdate = { updated ->
                            if (actualIdx in drafts.indices) drafts[actualIdx] = updated
                        },
                        onMoveUp = {
                            if (actualIdx in 1 until drafts.size) {
                                val prev = drafts[actualIdx - 1]
                                drafts[actualIdx - 1] = drafts[actualIdx]
                                drafts[actualIdx] = prev
                            }
                        },
                        onMoveDown = {
                            if (actualIdx in 0 until drafts.lastIndex) {
                                val next = drafts[actualIdx + 1]
                                drafts[actualIdx + 1] = drafts[actualIdx]
                                drafts[actualIdx] = next
                            }
                        },
                        onDuplicate = {
                            if (drafts.size >= ExamDomainHelpers.MAX_EXAM_QUESTIONS) {
                                errorBanner = "Maximum limit of ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions reached."
                            } else if (actualIdx in drafts.indices) {
                                val clone = draft.copy(
                                    id = "q_${UUID.randomUUID().toString().take(8)}",
                                    questionNumber = 0
                                )
                                drafts.add(actualIdx + 1, clone)
                            }
                        },
                        onMergeWithNext = {
                            if (actualIdx in 0 until drafts.lastIndex) {
                                drafts[actualIdx] = mergeConsecutiveDrafts(drafts[actualIdx], drafts[actualIdx + 1])
                                drafts.removeAt(actualIdx + 1)
                            }
                        },
                        onSaveToBank = {
                            if (draft.isEffectivelyBlank()) {
                                errorBanner = "Enter question text before saving to Question Bank."
                            } else {
                                bankSaveTargetDrafts = listOf(draft)
                            }
                        },
                        onTranslate = {
                            launchTranslateDraft(draft) { translated ->
                                if (actualIdx in drafts.indices) drafts[actualIdx] = translated
                            }
                        },
                        onRemove = {
                            if (actualIdx in drafts.indices) drafts.removeAt(actualIdx)
                        }
                    )
                }

                item(key = "translation_preview") {
                    val sanitizedForPreview = drafts.map { ExamDomainHelpers.sanitizeDraftForMode(it, subjectMode) }
                        .filterNot { it.isEffectivelyBlank() }
                    if (sanitizedForPreview.isNotEmpty() || titleEn.isNotBlank() || titleBn.isNotBlank()) {
                        var previewLang by remember(seed) {
                            mutableStateOf(
                                when {
                                    subjectMode == SubjectLanguageMode.BENGALI_SUBJECT -> "bn"
                                    subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT -> "en"
                                    !allowEnglish && allowBengali -> "bn"
                                    else -> "en"
                                }
                            )
                        }
                        LaunchedEffect(languageViewFilter, subjectMode, allowEnglish, allowBengali) {
                            previewLang = when {
                                subjectMode == SubjectLanguageMode.BENGALI_SUBJECT -> "bn"
                                subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT -> "en"
                                languageViewFilter == "en" -> "en"
                                languageViewFilter == "bn" -> "bn"
                                !allowEnglish && allowBengali -> "bn"
                                allowEnglish && !allowBengali -> "en"
                                else -> previewLang
                            }
                        }

                        val completenessErr = ExamDomainHelpers.validateGeneralSubjectTranslations(
                            titleEn = titleEn,
                            titleBn = titleBn,
                            instructionsEn = instructionsEn,
                            instructionsBn = instructionsBn,
                            allowEnglish = allowEnglish,
                            allowBengali = allowBengali,
                            drafts = sanitizedForPreview
                        )

                        ObsidianCardContainer(
                            modifier = Modifier.testTag("translation_preview_card")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Translation Preview",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                StatusBadge(
                                    text = if (completenessErr == null) "Ready" else "Incomplete",
                                    color = if (completenessErr == null) EmeraldPass else RoseAlert,
                                    containerColor = if (completenessErr == null) EmeraldContainer else RoseContainer
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (allowEnglish && subjectMode != SubjectLanguageMode.BENGALI_SUBJECT) {
                                    FilterChip(
                                        selected = previewLang == "en",
                                        onClick = { previewLang = "en" },
                                        label = { Text("English Version") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SkyBlueMuted,
                                            selectedLabelColor = SkyBlueBright
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("preview_english_tab")
                                    )
                                }
                                if (allowBengali && subjectMode != SubjectLanguageMode.ENGLISH_SUBJECT) {
                                    FilterChip(
                                        selected = previewLang == "bn",
                                        onClick = { previewLang = "bn" },
                                        label = { Text("Bengali Version (বাংলা)") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SkyBlueMuted,
                                            selectedLabelColor = SkyBlueBright
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("preview_bengali_tab")
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            val showBn = previewLang == "bn"
                            val pTitle = if (showBn) titleBn else titleEn
                            val pInstr = if (showBn) instructionsBn else instructionsEn
                            Text(
                                text = "Title: ${pTitle.ifBlank { if (showBn) "[Missing Bengali Title]" else "[Missing English Title]" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (pTitle.isBlank()) RoseAlert else SkyBlueBright,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("preview_title_text")
                            )
                            if (instructionsEn.isNotBlank() || instructionsBn.isNotBlank()) {
                                Text(
                                    text = "Instructions: ${pInstr.ifBlank { if (showBn) "[Missing Bengali Instructions]" else "[Missing English Instructions]" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (pInstr.isBlank()) RoseAlert else TextSecondary,
                                    modifier = Modifier.testTag("preview_instructions_text")
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            sanitizedForPreview.take(15).forEachIndexed { idx, d ->
                                val num = if (d.questionNumber > 0) d.questionNumber else idx + 1
                                val stem = if (showBn) d.questionBn else d.questionEn
                                val optA = if (showBn) d.optionABn else d.optionAEn
                                val optB = if (showBn) d.optionBBn else d.optionBEn
                                val optC = if (showBn) d.optionCBn else d.optionCEn
                                val optD = if (showBn) d.optionDBn else d.optionDEn
                                val stemMissing = stem.isBlank()
                                Text(
                                    text = "Q$num. ${stem.ifBlank { if (showBn) "[Missing Bengali translation]" else "[Missing English question]" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (stemMissing) RoseAlert else TextPrimary
                                )
                                Text(
                                    text = "   A) ${optA.ifBlank { "—" }}   B) ${optB.ifBlank { "—" }}   C) ${optC.ifBlank { "—" }}   D) ${optD.ifBlank { "—" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (optA.isBlank() || optB.isBlank() || optC.isBlank() || optD.isBlank()) AmberWarn else TextSecondary
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                            if (sanitizedForPreview.size > 15) {
                                Text(
                                    text = "... +${sanitizedForPreview.size - 15} more questions in preview",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }

                item(key = "publish_footer") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (errorBanner != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = RoseContainer,
                                border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("builder_error_banner")
                            ) {
                                Text(
                                    text = errorBanner.orEmpty(),
                                    color = RoseAlert,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    errorBanner = null
                                    val hasRequiredTitle = when (subjectMode) {
                                        SubjectLanguageMode.BENGALI_SUBJECT -> titleBn.isNotBlank() || titleEn.isNotBlank()
                                        SubjectLanguageMode.ENGLISH_SUBJECT -> titleEn.isNotBlank()
                                        SubjectLanguageMode.GENERAL -> titleEn.isNotBlank() || titleBn.isNotBlank()
                                    }
                                    if (!hasRequiredTitle || subject.isBlank() || semester.isBlank()) {
                                        errorBanner = "Please fill Exam Title, Subject, and Semester."
                                        return@OutlinedButton
                                    }
                                    if (!allowEnglish && !allowBengali) {
                                        errorBanner = "Enable at least English or Bengali for the exam."
                                        return@OutlinedButton
                                    }
                                    if (drafts.size > ExamDomainHelpers.MAX_EXAM_QUESTIONS) {
                                        errorBanner = "Exam cannot exceed ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions. Delete extra items or save a set to Question Bank."
                                        return@OutlinedButton
                                    }
                                    val sanitizedDrafts = drafts.map { ExamDomainHelpers.sanitizeDraftForMode(it, subjectMode) }
                                    val outTitleEn = if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "" else titleEn
                                    val outTitleBn = if (subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT) "" else titleBn
                                    val outInstrEn = if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "" else instructionsEn
                                    val outInstrBn = if (subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT) "" else instructionsBn
                                    val withInstr = onSaveExamWithInstructions
                                    if (withInstr != null) {
                                        withInstr(
                                            existing?.id, outTitleEn, outTitleBn, subject, semester, examDate,
                                            durationMinutes, passPercentage, allowEnglish, allowBengali,
                                            false, sanitizedDrafts, teacherName, outInstrEn, outInstrBn
                                        )
                                    } else {
                                        onSaveExam(
                                            existing?.id, outTitleEn, outTitleBn, subject, semester, examDate,
                                            durationMinutes, passPercentage, allowEnglish, allowBengali,
                                            false, sanitizedDrafts, teacherName
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("save_draft_button")
                            ) {
                                Text("Save Draft", color = TextSecondary)
                            }

                            Button(
                                onClick = {
                                    errorBanner = null
                                    val hasRequiredTitle = when (subjectMode) {
                                        SubjectLanguageMode.BENGALI_SUBJECT -> titleBn.isNotBlank() || titleEn.isNotBlank()
                                        SubjectLanguageMode.ENGLISH_SUBJECT -> titleEn.isNotBlank()
                                        SubjectLanguageMode.GENERAL -> titleEn.isNotBlank() || titleBn.isNotBlank()
                                    }
                                    if (!hasRequiredTitle || subject.isBlank() || semester.isBlank()) {
                                        errorBanner = "Please fill Exam Title, Subject, and Semester."
                                        return@Button
                                    }
                                    if (!allowEnglish && !allowBengali) {
                                        errorBanner = "Enable at least English or Bengali for the exam."
                                        return@Button
                                    }
                                    if (drafts.isEmpty()) {
                                        errorBanner = "Add or extract at least 1 question before publishing."
                                        return@Button
                                    }
                                    if (drafts.size > ExamDomainHelpers.MAX_EXAM_QUESTIONS) {
                                        errorBanner = "Exam cannot exceed ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions."
                                        return@Button
                                    }
                                    val missing = drafts.mapIndexedNotNull { idx, q ->
                                        if (q.correctOption !in listOf("A", "B", "C", "D")) idx + 1 else null
                                    }
                                    if (missing.isNotEmpty()) {
                                        val previewMissing = if (missing.size > 8) {
                                            "Q${missing.take(8).joinToString(", Q")} (+${missing.size - 8} more)"
                                        } else {
                                            "Q${missing.joinToString(", Q")}"
                                        }
                                        errorBanner = "Select the correct answer for every question before publishing (Missing: $previewMissing)."
                                        return@Button
                                    }
                                    val sanitizedDrafts = drafts.map { ExamDomainHelpers.sanitizeDraftForMode(it, subjectMode) }
                                    val outTitleEn = if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "" else titleEn
                                    val outTitleBn = if (subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT) "" else titleBn
                                    val outInstrEn = if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "" else instructionsEn
                                    val outInstrBn = if (subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT) "" else instructionsBn
                                    val translationErr = ExamDomainHelpers.validateGeneralSubjectTranslations(
                                        titleEn = outTitleEn,
                                        titleBn = outTitleBn,
                                        instructionsEn = outInstrEn,
                                        instructionsBn = outInstrBn,
                                        allowEnglish = allowEnglish,
                                        allowBengali = allowBengali,
                                        drafts = sanitizedDrafts
                                    )
                                    if (translationErr != null) {
                                        errorBanner = translationErr
                                        return@Button
                                    }
                                    val withInstr = onSaveExamWithInstructions
                                    if (withInstr != null) {
                                        withInstr(
                                            existing?.id, outTitleEn, outTitleBn, subject, semester, examDate,
                                            durationMinutes, passPercentage, allowEnglish, allowBengali,
                                            true, sanitizedDrafts, teacherName, outInstrEn, outInstrBn
                                        )
                                    } else {
                                        onSaveExam(
                                            existing?.id, outTitleEn, outTitleBn, subject, semester, examDate,
                                            durationMinutes, passPercentage, allowEnglish, allowBengali,
                                            true, sanitizedDrafts, teacherName
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SkyBluePrimary,
                                    contentColor = ObsidianBlack
                                ),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(52.dp)
                                    .testTag("publish_exam_button")
                            ) {
                                Text("Publish Exam", fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }

            if (isLaptopSplit) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1280.dp)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.43f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        setupSection()
                    }
                    LazyColumn(
                        modifier = Modifier
                            .weight(0.57f)
                            .fillMaxHeight()
                            .testTag("builder_questions_list"),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        questionsListItems()
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 820.dp)
                        .testTag("builder_questions_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item(key = "setup_section") {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            setupSection()
                        }
                    }
                    questionsListItems()
                }
            }
        }
    }

    if (showBulkEntryDialog) {
        val currentNonBlank = drafts.count { !it.isEffectivelyBlank() }
        BulkManualEntryDialog(
            startingQuestionCount = currentNonBlank,
            defaultSubject = subject,
            defaultSemester = semester,
            subjectMode = subjectMode,
            onAddQuestion = { newDraft, alsoSave, setName ->
                if (drafts.size == 1 && drafts[0].isEffectivelyBlank()) {
                    drafts[0] = newDraft
                } else {
                    drafts.add(newDraft)
                }
                if (alsoSave) {
                    onSaveToQuestionBank(
                        listOf(newDraft),
                        subject.ifBlank { "General Studies" },
                        semester.ifBlank { "Semester 1" },
                        setName.ifBlank { "Bulk Exam Set" }
                    )
                }
            },
            onDismiss = { showBulkEntryDialog = false }
        )
    }

    if (showQuestionBankBrowser) {
        QuestionBankBrowserDialog(
            bankItems = questionBankItems,
            initialSubjectFilter = subject,
            initialSemesterFilter = semester,
            onImportSelected = { importedDrafts ->
                val cleanExisting = drafts.filterNot { it.isEffectivelyBlank() }
                val merged = mergeAndDeduplicateQuestions(cleanExisting + importedDrafts)
                if (merged.size > ExamDomainHelpers.MAX_EXAM_QUESTIONS) {
                    errorBanner = "${merged.size} total questions combined. Trim extras so published exam stays within ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions."
                }
                drafts.clear()
                drafts.addAll(merged)
                appendMode = true
            },
            onDeleteBankItem = onDeleteBankItem,
            onDeleteBankSet = onDeleteBankSet,
            onDismiss = { showQuestionBankBrowser = false }
        )
    }

    bankSaveTargetDrafts?.let { saveTarget ->
        SaveToQuestionBankDialog(
            questionCount = saveTarget.size,
            initialSubject = subject,
            initialSemester = semester,
            initialSetName = "${subject.trim().ifBlank { "Exam" }} Set",
            onConfirmSave = { subj, sem, setName ->
                onSaveToQuestionBank(saveTarget, subj, sem, setName)
            },
            onDismiss = { bankSaveTargetDrafts = null }
        )
    }
}

private fun QuestionDraft.isEffectivelyBlank(): Boolean =
    questionEn.isBlank() && questionBn.isBlank() &&
        optionAEn.isBlank() && optionABn.isBlank() &&
        optionBEn.isBlank() && optionBBn.isBlank()

private fun mergeConsecutiveDrafts(first: QuestionDraft, second: QuestionDraft): QuestionDraft {
    val mergedQEn = listOf(first.questionEn, second.questionEn).filter { it.isNotBlank() }.joinToString(" ").trim()
    val mergedQBn = listOf(first.questionBn, second.questionBn).filter { it.isNotBlank() }.joinToString(" ").trim()
    return first.copy(
        questionEn = mergedQEn,
        questionBn = mergedQBn,
        optionAEn = first.optionAEn.ifBlank { second.optionAEn },
        optionABn = first.optionABn.ifBlank { second.optionABn },
        optionBEn = first.optionBEn.ifBlank { second.optionBEn },
        optionBBn = first.optionBBn.ifBlank { second.optionBBn },
        optionCEn = first.optionCEn.ifBlank { second.optionCEn },
        optionCBn = first.optionCBn.ifBlank { second.optionCBn },
        optionDEn = first.optionDEn.ifBlank { second.optionDEn },
        optionDBn = first.optionDBn.ifBlank { second.optionDBn },
        correctOption = first.correctOption.ifBlank { second.correctOption },
        ocrConfidence = ((first.ocrConfidence + second.ocrConfidence) / 2f).coerceIn(0.4f, 1.0f)
    )
}

@Composable
private fun MethodChip(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) SkyBlueMuted else ObsidianCard,
        border = BorderStroke(1.dp, if (selected) SkyBluePrimary else ObsidianBorder),
        modifier = modifier
            .height(52.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) SkyBlueBright else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) SkyBlueBright else TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = SkyBluePrimary,
    unfocusedBorderColor = ObsidianBorder,
    focusedLabelColor = SkyBlueBright,
    unfocusedLabelColor = TextMuted
)

private fun createBlankDraft(): QuestionDraft = QuestionDraft(
    id = "q_${UUID.randomUUID().toString().take(8)}",
    questionEn = "",
    questionBn = "",
    optionAEn = "",
    optionABn = "",
    optionBEn = "",
    optionBBn = "",
    optionCEn = "",
    optionCBn = "",
    optionDEn = "",
    optionDBn = "",
    correctOption = "",
    marks = 1
)

private fun createTempCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
    val photoFile = File(dir, "scan_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
}
