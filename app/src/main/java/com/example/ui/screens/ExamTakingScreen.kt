package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.ExamLanguage
import com.example.data.model.ExamResult
import com.example.data.model.Submission
import com.example.data.model.displayInstructions
import com.example.data.model.displayTitle
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.RoseContainer
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.ActiveExamSession
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExamTakingScreen(
    session: ActiveExamSession,
    liveSubmission: Submission?,
    studentName: String,
    semester: String,
    antiCheatEnabled: Boolean,
    antiCheatStrictMode: Boolean = antiCheatEnabled,
    onSelectAnswer: (questionId: String, optionKey: String) -> Unit,
    onSwitchLanguage: (ExamLanguage) -> Unit,
    onViolationDetected: (violationType: String) -> Unit,
    onSubmitExam: () -> Unit,
    onExitAfterDone: () -> Unit,
    liveResult: ExamResult? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var currentIndex by remember { mutableIntStateOf(0) }
    var showSubmitConfirm by remember { mutableStateOf(false) }
    var showExitWarnDialog by remember { mutableStateOf(false) }
    var armedAntiCheat by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        runCatching { focusRequester.requestFocus() }
    }

    val isInAppDialogOpen by rememberUpdatedState(showSubmitConfirm || showExitWarnDialog)
    val latestLiveStatus by rememberUpdatedState(liveSubmission?.status ?: "in_progress")

    // Respect antiCheatStrictMode for FLAG_SECURE screen capture blocking
    DisposableEffect(antiCheatStrictMode) {
        val window = (context as? Activity)?.window
        if (antiCheatStrictMode) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        armedAntiCheat = true
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Anti-Cheating Lifecycle Observer (App Switching / Window Minimization / Backgrounding)
    DisposableEffect(lifecycleOwner, antiCheatEnabled, session.isSubmittedDone) {
        val observer = LifecycleEventObserver { _, event ->
            if (!antiCheatEnabled || !armedAntiCheat || session.isSubmittedDone) return@LifecycleEventObserver
            if (latestLiveStatus != "in_progress") return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_STOP -> onViolationDetected("APP_SWITCH")
                Lifecycle.Event.ON_PAUSE -> onViolationDetected("BACKGROUNDED")
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Monitor window focus loss (ignores in-app Confirm/Exit dialogs which open a Compose DialogWindow)
    LaunchedEffect(windowInfo.isWindowFocused, armedAntiCheat, antiCheatEnabled, session.isSubmittedDone) {
        if (antiCheatEnabled && armedAntiCheat && !windowInfo.isWindowFocused && !session.isSubmittedDone) {
            delay(250L)
            if (!windowInfo.isWindowFocused && !isInAppDialogOpen && latestLiveStatus == "in_progress") {
                onViolationDetected("WINDOW_MINIMIZED")
            }
        }
    }

    BackHandler(enabled = !session.isSubmittedDone) {
        if (liveSubmission?.status == "locked") {
            onExitAfterDone()
        } else {
            showExitWarnDialog = true
        }
    }

    val subStatus = liveSubmission?.status ?: "in_progress"
    val isLocked = subStatus == "locked"
    val isCompleted = session.isSubmittedDone || subStatus == "submitted" || subStatus == "evaluated"
    val isEvaluatedWithMarks = liveResult != null && liveResult.published &&
        (liveResult.status == "passed" || liveResult.status == "failed")
    val isAwaitingEvaluation = session.isAwaitingEvaluation || (isCompleted && !isEvaluatedWithMarks)
    val isBengaliSubjectMode = !session.exam.allowEnglish && session.exam.allowBengali

    val currentQuestion = session.questions.getOrNull(currentIndex)
    val minutes = session.remainingSeconds / 60
    val seconds = session.remainingSeconds % 60
    val timerText = String.format(Locale.US, "%02d:%02d", minutes, seconds)
    val timerColor = when {
        session.remainingSeconds <= 120 -> RoseAlert
        session.remainingSeconds <= 300 -> AmberWarn
        else -> SkyBluePrimary
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .systemBarsPadding()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (isLocked || isCompleted || event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                val qId = currentQuestion?.id
                when (event.key) {
                    Key.DirectionLeft -> {
                        if (currentIndex > 0) currentIndex -= 1
                        true
                    }
                    Key.DirectionRight -> {
                        if (currentIndex < session.questions.lastIndex) currentIndex += 1
                        true
                    }
                    Key.One, Key.A -> {
                        if (qId != null) onSelectAnswer(qId, "A")
                        true
                    }
                    Key.Two, Key.B -> {
                        if (qId != null) onSelectAnswer(qId, "B")
                        true
                    }
                    Key.Three, Key.C -> {
                        if (qId != null) onSelectAnswer(qId, "C")
                        true
                    }
                    Key.Four, Key.D -> {
                        if (qId != null) onSelectAnswer(qId, "D")
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.TopCenter
    ) {
        if (isCompleted) {
            ExamCompletedCard(
                examTitle = session.exam.displayTitle(session.language),
                subject = session.exam.subject,
                answeredCount = session.answers.size,
                totalCount = session.questions.size,
                isBengaliSubjectMode = isBengaliSubjectMode,
                isAwaitingEvaluation = isAwaitingEvaluation,
                onBackToDashboard = onExitAfterDone
            )
            return@BoxWithConstraints
        }

        if (isLocked) {
            ExamLockedOverlay(
                studentName = studentName,
                semester = semester,
                examTitle = session.exam.displayTitle(session.language),
                violationCount = liveSubmission?.violationCount ?: 1,
                onLeave = onExitAfterDone
            )
            return@BoxWithConstraints
        }

        val isLaptopSplit = maxWidth >= 900.dp

        val headerCard: @Composable () -> Unit = {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianCard,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.exam.displayTitle(session.language),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${session.exam.subject} • ${session.exam.examDate}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SkyBlueBright
                            )
                            Text(
                                text = "$studentName • $semester",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = timerColor.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, timerColor.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = "Remaining Time",
                                    tint = timerColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = timerText,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = timerColor,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = "Anti-Cheat Active",
                                tint = EmeraldPass,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (isBengaliSubjectMode) {
                                    "প্রোক্টরড • অ্যাপ পরিবর্তন করবেন না"
                                } else {
                                    "Proctored • Do not switch apps"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldPass
                            )
                        }

                        if (session.exam.allowEnglish && session.exam.allowBengali) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SkyBlueMuted,
                                modifier = Modifier
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable {
                                        val next = if (session.language == ExamLanguage.ENGLISH) {
                                            ExamLanguage.BENGALI
                                        } else ExamLanguage.ENGLISH
                                        onSwitchLanguage(next)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Translate,
                                        contentDescription = "Switch Language",
                                        tint = SkyBlueBright,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (session.language == ExamLanguage.ENGLISH) "EN → বাংলা" else "বাংলা → EN",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SkyBlueBright
                                    )
                                }
                            }
                        } else {
                            StatusBadge(
                                text = "${session.language.nativeLabel} Only",
                                color = SkyBlueBright,
                                containerColor = SkyBlueMuted
                            )
                        }
                    }

                    val activeInstructions = session.exam.displayInstructions(session.language)
                    if (activeInstructions.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = activeInstructions,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.testTag("exam_instructions_banner")
                        )
                    }
                    if (isBengaliSubjectMode) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SkyBlueMuted.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bengali_directives_banner")
                        ) {
                            Text(
                                text = "বাংলা নির্দেশিকা: সকল প্রশ্ন ও বিকল্প শুধুমাত্র বাংলায় প্রদর্শিত হচ্ছে। সঠিক বিকল্প নির্বাচন করে জমা দিন।",
                                style = MaterialTheme.typography.labelSmall,
                                color = SkyBlueBright,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        val navBubble: @Composable (Int, com.example.data.model.ExamQuestion) -> Unit = { idx, q ->
            val answered = session.answers.containsKey(q.id)
            val isCurrent = idx == currentIndex
            val bg = when {
                isCurrent -> SkyBluePrimary
                answered -> EmeraldContainer
                else -> ObsidianCard
            }
            val fg = when {
                isCurrent -> ObsidianBlack
                answered -> EmeraldPass
                else -> TextSecondary
            }
            val border = when {
                isCurrent -> SkyBluePrimary
                answered -> EmeraldPass.copy(alpha = 0.5f)
                else -> ObsidianBorder
            }
            Surface(
                shape = CircleShape,
                color = bg,
                border = BorderStroke(1.dp, border),
                modifier = Modifier
                    .size(40.dp)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        currentIndex = idx
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "${idx + 1}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = fg
                    )
                }
            }
        }

        val activeQuestionPane: @Composable (Modifier) -> Unit = { colModifier ->
            Column(
                modifier = colModifier,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (currentQuestion != null) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ObsidianCardContainer(highlighted = true) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusBadge(
                                    text = if (isBengaliSubjectMode) {
                                        "বাংলা প্রশ্ন ${currentIndex + 1} / ${session.questions.size}"
                                    } else {
                                        "Question ${currentIndex + 1} of ${session.questions.size}"
                                    },
                                    color = SkyBlueBright,
                                    containerColor = SkyBlueMuted
                                )
                                StatusBadge(
                                    text = if (isBengaliSubjectMode) "${currentQuestion.marks} নম্বর" else "${currentQuestion.marks} Marks",
                                    color = AmberWarn,
                                    containerColor = AmberContainer
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = if (isBengaliSubjectMode || session.language == ExamLanguage.BENGALI) {
                                    currentQuestion.questionBn.ifBlank { currentQuestion.questionEn }
                                } else {
                                    currentQuestion.questionEn
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        val chosenKey = session.answers[currentQuestion.id]
                        currentQuestion.options.forEach { opt ->
                            val isSelected = chosenKey == opt.key
                            val displayOptKey = if (isBengaliSubjectMode) {
                                when (opt.key) {
                                    "A" -> "ক"
                                    "B" -> "খ"
                                    "C" -> "গ"
                                    "D" -> "ঘ"
                                    else -> opt.key
                                }
                            } else {
                                opt.key
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) SkyBlueMuted else ObsidianCard,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) SkyBluePrimary else ObsidianBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable {
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        onSelectAnswer(currentQuestion.id, opt.key)
                                    }
                                    .testTag("exam_option_${opt.key}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) SkyBluePrimary else ObsidianElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = displayOptKey,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) ObsidianBlack else SkyBlueBright
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = if (isBengaliSubjectMode || session.language == ExamLanguage.BENGALI) {
                                            opt.textBn.ifBlank { opt.textEn }
                                        } else {
                                            opt.textEn
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isSelected) MaterialTheme.colorScheme.onBackground else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom Navigation & Submit
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { if (currentIndex > 0) currentIndex -= 1 },
                        enabled = currentIndex > 0,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous")
                        Spacer(Modifier.width(4.dp))
                        Text(if (isBengaliSubjectMode) "পূর্ববর্তী" else "Prev")
                    }

                    if (currentIndex < session.questions.lastIndex) {
                        Button(
                            onClick = { currentIndex += 1 },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ObsidianElevated,
                                contentColor = SkyBlueBright
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Text(if (isBengaliSubjectMode) "পরবর্তী প্রশ্ন" else "Next Question")
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next")
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    Button(
                        onClick = { showSubmitConfirm = true },
                        enabled = !session.isSubmitting,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SkyBluePrimary,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("submit_exam_button")
                    ) {
                        if (session.isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = ObsidianBlack,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(if (isBengaliSubjectMode) "জমা দিন" else "Submit", fontWeight = FontWeight.Bold)
                        }
                    }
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
                        .width(340.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    headerCard()
                    ObsidianCardContainer {
                        Text(
                            text = if (isBengaliSubjectMode) {
                                "প্রশ্ন নেভিগেটর (${session.answers.size}/${session.questions.size})"
                            } else {
                                "Question Navigator (${session.answers.size}/${session.questions.size})"
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            session.questions.forEachIndexed { idx, q ->
                                navBubble(idx, q)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Shortcuts: Keys A–D or 1–4 select answer • ← / → switch question",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
                activeQuestionPane(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                headerCard()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    session.questions.forEachIndexed { idx, q ->
                        navBubble(idx, q)
                    }
                }
                activeQuestionPane(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }

    if (showSubmitConfirm) {
        AlertDialog(
            onDismissRequest = { showSubmitConfirm = false },
            containerColor = ObsidianCard,
            title = { Text(if (isBengaliSubjectMode) "পরীক্ষা জমা দেবেন?" else "Submit Examination?") },
            text = {
                Text(
                    if (isBengaliSubjectMode) {
                        "আপনি ${session.questions.size}টি প্রশ্নের মধ্যে ${session.answers.size}টির উত্তর দিয়েছেন। জমা দেওয়ার পর উত্তর পরিবর্তন করা যাবে না।"
                    } else {
                        "You have answered ${session.answers.size} of ${session.questions.size} questions. Once submitted, answers cannot be edited."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSubmitConfirm = false
                        onSubmitExam()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SkyBluePrimary,
                        contentColor = ObsidianBlack
                    )
                ) {
                    Text(if (isBengaliSubjectMode) "নিশ্চিত জমা দিন" else "Confirm Submit", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSubmitConfirm = false }) {
                    Text(if (isBengaliSubjectMode) "উত্তর দেখুন" else "Review Answers", color = TextSecondary)
                }
            }
        )
    }

    if (showExitWarnDialog) {
        AlertDialog(
            onDismissRequest = { showExitWarnDialog = false },
            containerColor = ObsidianCard,
            title = { Text("Active Examination") },
            text = {
                Text("Leaving an active proctored exam triggers an anti-cheating violation and locks your session. Please submit your exam instead.")
            },
            confirmButton = {
                Button(
                    onClick = { showExitWarnDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SkyBluePrimary,
                        contentColor = ObsidianBlack
                    )
                ) {
                    Text("Continue Exam", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExitWarnDialog = false
                    onSubmitExam()
                }) {
                    Text("Submit Now", color = AmberWarn)
                }
            }
        )
    }
}

@Composable
private fun ExamLockedOverlay(
    studentName: String,
    semester: String,
    examTitle: String,
    violationCount: Int,
    onLeave: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = RoseContainer,
            border = BorderStroke(1.5.dp, RoseAlert),
            modifier = Modifier.widthIn(max = 480.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Exam Locked",
                    tint = RoseAlert,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = "EXAM LOCKED",
                    style = MaterialTheme.typography.headlineMedium,
                    color = RoseAlert,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Anti-cheating protection detected screen exit or app switching during $examTitle.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Student: $studentName", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text("Semester: $semester", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text("Violations Recorded: $violationCount", style = MaterialTheme.typography.bodySmall, color = RoseAlert)
                        Text(
                            "Status: Waiting for Administrator action (Unlock / Continue / Submit).",
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyBlueBright
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = AmberWarn,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "This screen automatically unlocks when Admin approves.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberWarn
                    )
                }
                OutlinedButton(
                    onClick = onLeave,
                    border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Return to Dashboard", color = RoseAlert)
                }
            }
        }
    }
}

@Composable
private fun ExamCompletedCard(
    examTitle: String,
    subject: String,
    answeredCount: Int,
    totalCount: Int,
    isBengaliSubjectMode: Boolean = false,
    isAwaitingEvaluation: Boolean = false,
    onBackToDashboard: () -> Unit
) {
    val accentColor = if (isAwaitingEvaluation) AmberWarn else EmeraldPass
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = ObsidianCard,
            border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.6f)),
            modifier = Modifier.widthIn(max = 480.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = if (isAwaitingEvaluation) "Submitted - Awaiting Evaluation" else "Evaluated",
                    tint = accentColor,
                    modifier = Modifier.size(56.dp)
                )
                Text(
                    text = when {
                        isBengaliSubjectMode && isAwaitingEvaluation -> "জমা হয়েছে — মূল্যায়নের অপেক্ষায়"
                        isBengaliSubjectMode -> "পরীক্ষা মূল্যায়ন হয়েছে"
                        isAwaitingEvaluation -> "Submitted - Awaiting Evaluation"
                        else -> "Examination Evaluated"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                StatusBadge(
                    text = if (isAwaitingEvaluation) "Submitted - Awaiting Evaluation" else "Evaluated",
                    color = accentColor,
                    containerColor = if (isAwaitingEvaluation) AmberContainer else EmeraldContainer,
                    modifier = Modifier.testTag("exam_completed_status_badge")
                )
                Text(
                    text = "$examTitle ($subject)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SkyBlueBright
                )
                Text(
                    text = if (isBengaliSubjectMode) {
                        if (isAwaitingEvaluation) {
                            "মোট ${totalCount}টি প্রশ্নের মধ্যে ${answeredCount}টি প্রশ্নের উত্তর সংরক্ষিত হয়েছে। উত্তরপত্র মূল্যায়ন সম্পন্ন হলে ফলাফল প্রকাশিত হবে।"
                        } else {
                            "মোট ${totalCount}টি প্রশ্নের মধ্যে ${answeredCount}টি প্রশ্নের উত্তর মূল্যায়ন করা হয়েছে।"
                        }
                    } else {
                        if (isAwaitingEvaluation) {
                            "Attempted $answeredCount of $totalCount questions. Your responses are saved to Cloud and awaiting evaluation."
                        } else {
                            "Attempted $answeredCount of $totalCount questions. Your responses have been evaluated and added to Merit Rankings."
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Button(
                    onClick = onBackToDashboard,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SkyBluePrimary,
                        contentColor = ObsidianBlack
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(
                        text = if (isBengaliSubjectMode) "ড্যাশবোর্ড ও ফলাফল দেখুন" else "View Dashboard & Results",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
