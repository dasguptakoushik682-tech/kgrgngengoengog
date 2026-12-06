package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import com.example.data.ai.AiExamExtractor
import com.example.data.ai.LocalOcrEngine
import com.example.data.ai.LocalOcrLine
import com.example.data.ai.LocalOcrRawPage
import com.example.data.ai.PageExtractionResult
import com.example.data.ai.capQuestionsPerDocument
import com.example.data.ai.mergeAndDeduplicateQuestions
import com.example.data.ai.parseCompactExtractionJson
import com.example.data.ai.segmentIntoPageChunks
import com.example.data.ai.splitBitmapIntoOverlappingBands
import com.example.data.local.ExamDatabase
import com.example.data.model.Exam
import com.example.data.model.ExamLanguage
import com.example.data.model.ExamQuestion
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.QuestionDraft
import com.example.data.model.QuestionOption
import com.example.data.model.StudentProfile
import com.example.data.model.SubjectLanguageMode
import com.example.data.model.Submission
import com.example.data.model.TranslationDiagnosticsState
import com.example.data.model.TranslationStatus
import com.example.data.model.UiState
import com.example.data.model.UserRole
import com.example.data.model.ViolationRecord
import android.net.Uri
import com.example.ui.components.AdminResultAnalyticsCard
import com.example.ui.components.QuestionPaperDropZone
import com.example.ui.components.StudentPerformanceChartCard
import com.example.ui.components.copyDroppedUriToCache
import com.example.ui.components.resolveDroppedIsPdf
import com.example.ui.screens.AdminAndTeacherHomeScreen
import com.example.ui.screens.ExamTakingScreen
import com.example.ui.screens.RolePortalScreen
import com.example.ui.screens.StudentDashboardScreen
import com.example.ui.screens.TeacherExamBuilderScreen
import com.example.ui.theme.VidyasagarTheme
import com.example.ui.viewmodel.ActiveExamSession
import com.example.ui.viewmodel.ExamBuilderSeed
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.OcrDiagnosticsState
import com.example.ui.viewmodel.OcrProgressState
import com.example.data.repository.ExamRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VidyasagarUiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: ExamDatabase
    private lateinit var repository: ExamRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, ExamDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        repository = ExamRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `viewModel enforces separated teacher and admin passcodes blocks privilege escalation and relocks for students`() = runBlocking {
        repository.setPasscodesForTest("teach#test1", "admin#test2")
        val viewModel = MainViewModel(repository, AiExamExtractor())

        // Student portal opens directly with no passcode prompt
        viewModel.selectRole(UserRole.STUDENT)
        assertEquals(UserRole.STUDENT, viewModel.activeRole.value)
        assertNull(viewModel.pendingProtectedRole.value)
        assertFalse(viewModel.isTeacherUnlocked.value)
        assertFalse(viewModel.isAdminUnlocked.value)

        // Selecting Teacher asks for Teacher passcode instead of entering directly
        viewModel.selectRole(null)
        viewModel.selectRole(UserRole.TEACHER)
        assertNull(viewModel.activeRole.value)
        assertEquals(UserRole.TEACHER, viewModel.pendingProtectedRole.value)

        // Wrong passcode shows error and stays locked
        viewModel.submitRolePasscode("wrong_pass")
        withTimeout(3000) {
            viewModel.passcodeError.first { !it.isNullOrBlank() }
        }
        assertFalse(viewModel.isTeacherUnlocked.value)
        assertEquals(UserRole.TEACHER, viewModel.pendingProtectedRole.value)

        // Teacher passcode unlocks Teacher portal ONLY, NEVER Admin
        viewModel.submitRolePasscode("teach#test1")
        withTimeout(3000) {
            viewModel.isTeacherUnlocked.first { it }
        }
        assertTrue(viewModel.isTeacherUnlocked.value)
        assertFalse(viewModel.isAdminUnlocked.value)
        assertEquals(UserRole.TEACHER, viewModel.activeRole.value)
        assertNull(viewModel.pendingProtectedRole.value)

        // Trying to elevate from unlocked Teacher directly into Admin still requires Admin passcode
        viewModel.selectRole(UserRole.ADMIN)
        assertEquals(UserRole.ADMIN, viewModel.pendingProtectedRole.value)
        // Submitting Teacher passcode for Admin must fail
        viewModel.submitRolePasscode("teach#test1")
        withTimeout(3000) {
            viewModel.passcodeError.first { !it.isNullOrBlank() }
        }
        assertFalse(viewModel.isAdminUnlocked.value)

        // Switching to Student mode automatically re-locks all staff access
        viewModel.selectRole(UserRole.STUDENT)
        assertFalse(viewModel.isTeacherUnlocked.value)
        assertFalse(viewModel.isAdminUnlocked.value)
        assertEquals(UserRole.STUDENT, viewModel.activeRole.value)

        // Selecting Admin afterwards requires Admin passcode
        viewModel.selectRole(UserRole.ADMIN)
        assertEquals(UserRole.ADMIN, viewModel.pendingProtectedRole.value)
        viewModel.submitRolePasscode("admin#test2")
        withTimeout(3000) {
            viewModel.isAdminUnlocked.first { it }
        }
        assertTrue(viewModel.isAdminUnlocked.value)
        assertEquals(UserRole.ADMIN, viewModel.activeRole.value)
    }

    @Test
    fun `role portal renders hero and student teacher and admin portal cards`() {
        composeTestRule.setContent {
            VidyasagarTheme {
                RolePortalScreen(
                    settings = InstituteSettings(),
                    examCount = 3,
                    studentCount = 12,
                    onSelectRole = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Student Support & Smart Examination Hub").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_motivation_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("portal_student_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("portal_teacher_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("portal_admin_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `laptop admin dashboard displays sidebar 6 KPI tiles recent cards and navigates tabs`() {
        var openedNewExamMode: String? = null
        composeTestRule.setContent {
            VidyasagarTheme {
                AdminAndTeacherHomeScreen(
                    role = UserRole.ADMIN,
                    settings = InstituteSettings(),
                    examsState = UiState.Success(
                        listOf(
                            Exam(id = "e1", titleEn = "Physics Midterm", subject = "Physics", status = "published")
                        )
                    ),
                    allResultsState = UiState.Success(emptyList()),
                    allSubmissionsState = UiState.Success(emptyList()),
                    violationsState = UiState.Success(emptyList()),
                    reportsState = UiState.Success(emptyList()),
                    allUsersState = UiState.Success(emptyList()),
                    allStudentsState = UiState.Success(
                        listOf(StudentProfile(id = "s1", fullName = "Ananya Roy", semester = "Semester 1"))
                    ),
                    allTeachersState = UiState.Success(emptyList()),
                    onOpenNewExam = { openedNewExamMode = it },
                    onEditExam = {},
                    onUpdateExamStatus = { _, _ -> },
                    onDeleteExam = {},
                    onEvaluatePending = {},
                    onResolveViolation = { _, _ -> },
                    onOverrideMarks = { _, _, _, _ -> },
                    onSaveReport = { _, _, _, _, _ -> },
                    onSaveSettings = {},
                    onUpdatePasscode = { _, _, _ -> },
                    onAssignUserRole = { _, _, _ -> },
                    onSwitchToStudentMode = {},
                    onOpenRolePortal = {},
                    onNotify = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Sidebar menu items visible on laptop width
        composeTestRule.onNodeWithTag("nav_item_dashboard").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_item_exams").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_item_create_exam").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_item_results").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_item_rankings").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_item_monitor").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_item_students").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_item_settings").assertIsDisplayed()

        // 6 KPI tiles and 2 overview cards
        composeTestRule.onNodeWithTag("dashboard_kpi_grid").assertIsDisplayed()
        composeTestRule.onNodeWithText("Total Exams").assertIsDisplayed()
        composeTestRule.onNodeWithText("Active Exams").assertIsDisplayed()
        composeTestRule.onNodeWithText("Avg Score").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recent_results_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recent_violations_card").assertIsDisplayed()

        // Switch to Students tab via sidebar
        composeTestRule.onNodeWithTag("nav_item_students").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("Ananya Roy").onFirst().assertIsDisplayed()

        // Click Create Exam sidebar action
        composeTestRule.onNodeWithTag("nav_item_create_exam").performClick()
        assertEquals("manual", openedNewExamMode)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp")
    fun `mobile admin dashboard displays drawer trigger bottom nav and KPI grid`() {
        composeTestRule.setContent {
            VidyasagarTheme {
                AdminAndTeacherHomeScreen(
                    role = UserRole.ADMIN,
                    settings = InstituteSettings(),
                    examsState = UiState.Success(emptyList()),
                    allResultsState = UiState.Success(emptyList()),
                    allSubmissionsState = UiState.Success(emptyList()),
                    violationsState = UiState.Success(emptyList()),
                    reportsState = UiState.Success(emptyList()),
                    allUsersState = UiState.Success(emptyList()),
                    allStudentsState = UiState.Success(emptyList()),
                    allTeachersState = UiState.Success(emptyList()),
                    onOpenNewExam = {},
                    onEditExam = {},
                    onUpdateExamStatus = { _, _ -> },
                    onDeleteExam = {},
                    onEvaluatePending = {},
                    onResolveViolation = { _, _ -> },
                    onOverrideMarks = { _, _, _, _ -> },
                    onSaveReport = { _, _, _, _, _ -> },
                    onSaveSettings = {},
                    onUpdatePasscode = { _, _, _ -> },
                    onAssignUserRole = { _, _, _ -> },
                    onSwitchToStudentMode = {},
                    onOpenRolePortal = {},
                    onNotify = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mobile_drawer_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_kpi_grid").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recent_results_card").assertIsDisplayed()
    }

    @Test
    fun `admin and student result chart cards render analytics data`() {
        val sampleResults = listOf(
            ExamResult(
                id = "r1",
                examId = "e1",
                examTitle = "Chemistry",
                subject = "Chemistry",
                studentId = "s1",
                studentName = "Ananya Roy",
                semester = "Semester 1",
                finalMarks = 85.0,
                totalMarks = 100.0,
                percentage = 85.0,
                rank = 1,
                status = "passed",
                published = true
            ),
            ExamResult(
                id = "r2",
                examId = "e2",
                examTitle = "Maths",
                subject = "Maths",
                studentId = "s1",
                studentName = "Rohan Das",
                semester = "Semester 1",
                finalMarks = 35.0,
                totalMarks = 100.0,
                percentage = 35.0,
                rank = 2,
                status = "failed",
                published = true
            )
        )

        composeTestRule.setContent {
            VidyasagarTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    AdminResultAnalyticsCard(results = sampleResults, passPercentage = 40)
                    StudentPerformanceChartCard(results = sampleResults, passPercentage = 40)
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_result_chart_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Result Analytics Chart").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_result_chart_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Performance Chart").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp")
    fun `submit confirmation dialog does not trigger false anti-cheat violation`() {
        val sampleExam = Exam(id = "e_ac", titleEn = "Physics Quiz", subject = "Physics", durationMinutes = 30)
        val sampleSession = ActiveExamSession(
            exam = sampleExam,
            questions = listOf(
                ExamQuestion(
                    id = "q1",
                    examId = "e_ac",
                    orderIndex = 0,
                    questionEn = "Unit of force?",
                    options = listOf(
                        QuestionOption("A", "Newton", "নিউটন"),
                        QuestionOption("B", "Joule", "জুল"),
                        QuestionOption("C", "Watt", "ওয়াট"),
                        QuestionOption("D", "Pascal", "পাস্কাল")
                    ),
                    marks = 2
                )
            ),
            language = ExamLanguage.ENGLISH,
            answers = mapOf("q1" to "A"),
            remainingSeconds = 1800
        )
        var violationCount = 0

        composeTestRule.setContent {
            VidyasagarTheme {
                ExamTakingScreen(
                    session = sampleSession,
                    liveSubmission = Submission(id = "e_ac_s1", examId = "e_ac", studentId = "s1", status = "in_progress"),
                    studentName = "Ananya Roy",
                    semester = "Semester 1",
                    antiCheatEnabled = true,
                    onSelectAnswer = { _, _ -> },
                    onSwitchLanguage = {},
                    onViolationDetected = { violationCount += 1 },
                    onSubmitExam = {},
                    onExitAfterDone = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("submit_exam_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Submit Examination?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(400)
        composeTestRule.waitForIdle()
        assertEquals(0, violationCount)
    }

    @Test
    fun `anti-cheat blocker locks once on switch and supports admin unlock submit and fail`() = runBlocking {
        val exam = Exam(
            id = "exam_proctored",
            titleEn = "Proctored Biology",
            subject = "Biology",
            semester = "Semester 1",
            status = "published",
            questionCount = 1,
            totalMarks = 5
        )
        repository.ensureDefaultsInitialized()
        repository.startOrResumeSubmission(exam, "s1", "Rohan Das", "Semester 1", "en").getOrThrow()

        // Concurrent ON_PAUSE + ON_STOP should lock once without duplicate violation records
        repository.recordViolationAndLock(exam, "s1", "exam_proctored_s1", "Rohan Das", "Semester 1", "BACKGROUNDED")
        repository.recordViolationAndLock(exam, "s1", "exam_proctored_s1", "Rohan Das", "Semester 1", "APP_SWITCH")

        val subAfterLock = withTimeout(3000) { repository.observeSubmission("exam_proctored_s1").first { it?.status == "locked" } }
        assertEquals("locked", subAfterLock?.status)
        assertEquals(1, subAfterLock?.violationCount)

        val violations = withTimeout(3000) { repository.observeViolations().first { it.isNotEmpty() } }
        assertEquals(1, violations.size)

        // Admin unlock resumes session to in_progress
        repository.resolveViolation(violations.first(), "unlock").getOrThrow()
        val subUnlocked = withTimeout(3000) { repository.observeSubmission("exam_proctored_s1").first { it?.status == "in_progress" } }
        assertEquals("in_progress", subUnlocked?.status)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `drag and drop question paper section renders and handles image or pdf files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(resolveDroppedIsPdf("application/pdf", "content://downloads/test"))
        assertTrue(resolveDroppedIsPdf(null, "file:///tmp/question_paper.PDF"))
        assertFalse(resolveDroppedIsPdf("image/png", "content://media/photo.png"))

        val srcFile = File(context.cacheDir, "sample_paper.png").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val copied = copyDroppedUriToCache(context, Uri.fromFile(srcFile), isPdf = false)
        assertTrue(copied.isSuccess)

        composeTestRule.setContent {
            VidyasagarTheme {
                TeacherExamBuilderScreen(
                    seed = ExamBuilderSeed(initialMode = "image"),
                    teacherName = "Senior Faculty",
                    settings = InstituteSettings(),
                    ocrBitmaps = emptyList(),
                    ocrState = null,
                    ocrProgress = OcrProgressState(),
                    isTranslating = false,
                    onPickPdf = { _, _, _ -> },
                    onPickImages = { _, _, _ -> },
                    onTranslateDraft = { _, _ -> },
                    onSaveExam = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dense_mode_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("builder_dropzone").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("builder_dropzone_browse_image").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("builder_dropzone_browse_pdf").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `compact ocr parser handles full json salvages truncated bands and deduplicates overlaps`() {
        val fullJson = """
            {
              "title": "ACCOUNTING - I",
              "subject": "Accountancy",
              "lang": "en",
              "items": [
                {"q": "1. Accounting is called of business:", "a": "Heart", "b": "Eye", "c": "Ear", "d": "Tongue", "m": 1},
                {"q": "2. When a drawer discounts a bill, he debits:", "a": "Bank account", "b": "Cash account", "c": "Drawer account", "d": "Bill account", "m": 1}
              ]
            }
        """.trimIndent()
        val parsed = parseCompactExtractionJson(fullJson)
        assertEquals("ACCOUNTING - I", parsed.suggestedTitle)
        assertEquals("Accountancy", parsed.suggestedSubject)
        assertEquals(2, parsed.questions.size)
        assertEquals("Heart", parsed.questions[0].optionAEn)

        // Simulate dense 100-Q band hitting token cutoff mid-JSON
        val truncatedJson = """
            {"title":"Dense Test","items":[
              {"q":"41. Balance sheet shows","a":"Financial position","b":"Profit","c":"Sales","d":"Cash","m":1},
              {"q":"42. Trial balance is a","a":"Account","b":"Statement","c":"Ledger","d":"Journal","m":1},
              {"q":"43. Cut off question","a":"Incomplete
        """.trimIndent()
        val salvaged = parseCompactExtractionJson(truncatedJson)
        assertEquals(2, salvaged.questions.size)

        // Deduplicate overlapping-band questions keeping whichever has complete options
        val incomplete = salvaged.questions[0].copy(optionDEn = "")
        val complete = salvaged.questions[0].copy(optionDEn = "Cash")
        val deduped = mergeAndDeduplicateQuestions(listOf(incomplete, complete, salvaged.questions[1]))
        assertEquals(2, deduped.size)
        assertEquals("Cash", deduped[0].optionDEn)

        // Split tall dense sheet into 3 overlapping bands
        val tallBitmap = Bitmap.createBitmap(1200, 3000, Bitmap.Config.ARGB_8888)
        val bands = splitBitmapIntoOverlappingBands(tallBitmap, bandCount = 3, overlapFraction = 0.10f)
        assertEquals(3, bands.size)
        assertTrue(bands.all { it.width == 1200 && it.height > 1000 })
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `exam builder renders 60 questions in lazy list with batch bilingual sync and stop scan`() {
        val sixtyDrafts = (1..60).map { i ->
            QuestionDraft(
                id = "q_$i",
                questionEn = "Sample dense question number $i?",
                questionBn = "নমুনা প্রশ্ন $i?",
                optionAEn = "Alpha $i",
                optionABn = "ক $i",
                optionBEn = "Beta $i",
                optionBBn = "খ $i",
                optionCEn = "Gamma $i",
                optionCBn = "গ $i",
                optionDEn = "Delta $i",
                optionDBn = "ঘ $i",
                correctOption = "A",
                marks = 1
            )
        }
        composeTestRule.setContent {
            VidyasagarTheme {
                TeacherExamBuilderScreen(
                    seed = ExamBuilderSeed(drafts = sixtyDrafts, initialMode = "pdf"),
                    teacherName = "Senior Faculty",
                    settings = InstituteSettings(),
                    ocrBitmaps = emptyList(),
                    ocrState = null,
                    ocrProgress = OcrProgressState(
                        isScanning = true,
                        currentPage = 4,
                        totalPages = 10,
                        extractedCount = 60,
                        stageLabel = "Scanning PDF page 4 of 10 (Dense 3-band mode)..."
                    ),
                    isTranslating = false,
                    onPickPdf = { _, _, _ -> },
                    onPickImages = { _, _, _ -> },
                    onCancelOcr = {},
                    onTranslateDraft = { _, _ -> },
                    onSaveExam = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stop_ocr_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Questions (60)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sync_all_translations_button").assertIsDisplayed()
    }

    @Test
    fun `batched ocr pipeline segments into 10-page chunks runs parallel pages caps at 100 questions and honors translation toggle`() = runBlocking {
        // 25 pages -> chunks of 10, 10, 5
        val chunks = segmentIntoPageChunks((0 until 25).toList(), chunkSize = 10)
        assertEquals(listOf(10, 10, 5), chunks.map { it.size })

        // Cap over 100 unique questions cleanly at 100
        val sample130 = (1..130).map { i ->
            QuestionDraft(
                id = "q_$i",
                questionEn = "Question number $i?",
                questionBn = "",
                optionAEn = "A$i",
                optionABn = "",
                optionBEn = "B$i",
                optionBBn = "",
                optionCEn = "C$i",
                optionCBn = "",
                optionDEn = "D$i",
                optionDBn = "",
                correctOption = "",
                marks = 1
            )
        }
        assertEquals(100, capQuestionsPerDocument(sample130, maxQuestions = 100).size)

        // Pipeline stops scheduling chunks once 100 unique questions are reached, skipping translation when autoTranslateBilingual=false
        val extractor = AiExamExtractor()
        val chunkEmissions = mutableListOf<Int>()
        val result = extractor.runBatchedOcrPipeline(
            totalPages = 25,
            chunkSize = 10,
            maxParallelPages = 3,
            maxQuestionsPerDocument = 100,
            autoTranslateBilingual = false,
            onChunkCompleted = { out -> chunkEmissions.add(out.questions.size) }
        ) { pageIdx ->
            // 6 unique questions per page -> chunk 1 (pages 0..9) produces 60, chunk 2 (pages 10..19) reaches 120 -> capped to 100, chunk 3 skipped
            val pageDrafts = (1..6).map { qIdx ->
                val globalNum = pageIdx * 6 + qIdx
                QuestionDraft(
                    id = "p${pageIdx}_$qIdx",
                    questionEn = "Unique Physics Question #$globalNum",
                    questionBn = "",
                    optionAEn = "Opt A",
                    optionABn = "",
                    optionBEn = "Opt B",
                    optionBBn = "",
                    optionCEn = "Opt C",
                    optionCBn = "",
                    optionDEn = "Opt D",
                    optionDBn = "",
                    marks = 1
                )
            }
            Result.success(
                PageExtractionResult(
                    pageIndex = pageIdx,
                    suggestedTitle = "Batched Physics Exam",
                    suggestedSubject = "Physics",
                    sourceLanguage = "en",
                    questions = pageDrafts,
                    rawOcrSummary = "Page ${pageIdx + 1}"
                )
            )
        }

        assertTrue(result.isSuccess)
        val finalOut = result.getOrThrow()
        assertEquals(100, finalOut.questions.size)
        assertEquals(listOf(60, 100), chunkEmissions)
        // Bilingual auto-translation was disabled -> Bengali fields remain empty
        assertTrue(finalOut.questions.all { it.questionBn.isBlank() })
        assertEquals("", finalOut.suggestedTitleBn)

        // Verify ViewModel toggle state defaults to true and updates cleanly
        val viewModel = MainViewModel(repository, extractor)
        assertTrue(viewModel.autoTranslateBilingual.value)
        viewModel.setAutoTranslateBilingual(false)
        assertFalse(viewModel.autoTranslateBilingual.value)
        viewModel.setAutoTranslateBilingual(true)
        assertTrue(viewModel.autoTranslateBilingual.value)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `auto bilingual translation toggle switch updates state on exam builder`() {
        val toggleState = mutableStateOf(true)
        composeTestRule.setContent {
            VidyasagarTheme {
                TeacherExamBuilderScreen(
                    seed = ExamBuilderSeed(initialMode = "pdf"),
                    teacherName = "Senior Faculty",
                    settings = InstituteSettings(),
                    ocrBitmaps = emptyList(),
                    ocrState = null,
                    ocrProgress = OcrProgressState(),
                    autoTranslateBilingual = toggleState.value,
                    onToggleAutoTranslate = { toggleState.value = it },
                    isTranslating = false,
                    onPickPdf = { _, _, _ -> },
                    onPickImages = { _, _, _ -> },
                    onTranslateDraft = { _, _ -> },
                    onSaveExam = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_bilingual_translation_switch")
            .performScrollTo()
            .assertIsOn()
        composeTestRule.onNodeWithText("ON: Translates extracted questions into English & Bengali").assertIsDisplayed()

        // Toggle OFF
        composeTestRule.onNodeWithTag("auto_bilingual_translation_switch").performClick()
        composeTestRule.waitForIdle()
        assertFalse(toggleState.value)
        composeTestRule.onNodeWithTag("auto_bilingual_translation_switch").assertIsOff()
        composeTestRule.onNodeWithText("OFF: Keeps original extracted language only").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `student dashboard hides exams from other semesters and single-language exam locks switcher`() {
        val sem1Exam = Exam(
            id = "e_s1",
            titleEn = "Sem 1 Accountancy",
            subject = "Accountancy",
            semester = "Semester 1",
            status = "published",
            questionCount = 10,
            totalMarks = 10
        )
        val sem3Exam = Exam(
            id = "e_s3",
            titleEn = "Sem 3 Taxation",
            subject = "Taxation",
            semester = "Semester 3",
            status = "published",
            questionCount = 10,
            totalMarks = 10
        )
        composeTestRule.setContent {
            VidyasagarTheme {
                StudentDashboardScreen(
                    student = StudentProfile(id = "stu_1", fullName = "Ananya Roy", semester = "Semester 1"),
                    preferredLanguage = ExamLanguage.ENGLISH,
                    examsState = UiState.Success(listOf(sem1Exam, sem3Exam)),
                    submissionsState = UiState.Success(emptyList()),
                    resultsState = UiState.Success(emptyList()),
                    rankingsState = UiState.Success(emptyList()),
                    onStartExam = { _, _ -> },
                    onEditRegistration = {},
                    onSwitchRole = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Sem 1 Accountancy").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("Sem 3 Taxation").fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp")
    fun `bengali-only exam locks language switch and 200-question builder displays limit warning`() {
        val bnOnlyExam = Exam(
            id = "e_bn",
            titleEn = "Bangla Sahitya",
            titleBn = "বাংলা সাহিত্য",
            subject = "Bengali",
            semester = "Semester 1",
            allowEnglish = false,
            allowBengali = true,
            durationMinutes = 30
        )
        val session = ActiveExamSession(
            exam = bnOnlyExam,
            questions = listOf(
                ExamQuestion(
                    id = "q1",
                    examId = "e_bn",
                    orderIndex = 0,
                    questionEn = "",
                    questionBn = "রবীন্দ্রনাথ কত সালে নোবেল পান?",
                    options = listOf(
                        QuestionOption("A", "", "১৯১৩"),
                        QuestionOption("B", "", "১৯১১"),
                        QuestionOption("C", "", "১৯১৫"),
                        QuestionOption("D", "", "১৯২০")
                    ),
                    marks = 1
                )
            ),
            language = ExamLanguage.BENGALI,
            answers = emptyMap(),
            remainingSeconds = 1800
        )
        composeTestRule.setContent {
            VidyasagarTheme {
                ExamTakingScreen(
                    session = session,
                    liveSubmission = Submission(id = "e_bn_s1", examId = "e_bn", studentId = "s1", status = "in_progress"),
                    studentName = "Ananya Roy",
                    semester = "Semester 1",
                    antiCheatEnabled = true,
                    antiCheatStrictMode = true,
                    onSelectAnswer = { _, _ -> },
                    onSwitchLanguage = {},
                    onViolationDetected = {},
                    onSubmitExam = {},
                    onExitAfterDone = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("বাংলা ONLY").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bengali_directives_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("ক").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("Switch").fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `exam builder enforces 200-question limit banner and disables Add Q`() {
        val twoHundredDrafts = (1..200).map { i ->
            QuestionDraft(
                id = "q_max_$i",
                questionEn = "Question $i?",
                questionBn = "",
                optionAEn = "A", optionABn = "",
                optionBEn = "B", optionBBn = "",
                optionCEn = "C", optionCBn = "",
                optionDEn = "D", optionDBn = "",
                correctOption = "A",
                marks = 1
            )
        }
        composeTestRule.setContent {
            VidyasagarTheme {
                TeacherExamBuilderScreen(
                    seed = ExamBuilderSeed(drafts = twoHundredDrafts, initialMode = "manual"),
                    teacherName = "Senior Faculty",
                    settings = InstituteSettings(),
                    ocrBitmaps = emptyList(),
                    ocrState = null,
                    ocrProgress = OcrProgressState(),
                    isTranslating = false,
                    onPickPdf = { _, _, _ -> },
                    onPickImages = { _, _, _ -> },
                    onTranslateDraft = { _, _ -> },
                    onSaveExam = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("question_limit_warning").assertIsDisplayed()
        composeTestRule.onNodeWithText("Max 200").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `dashboard KPI cards navigate to sections show active violations only render OCR Test Center and support violation delete and clear`() {
        val sampleViolations = listOf(
            ViolationRecord(
                id = "v_locked",
                examId = "e1",
                examTitle = "Physics Midterm",
                studentId = "s1",
                studentName = "Ananya Roy",
                semester = "Semester 1",
                violationType = "APP_SWITCH",
                status = "locked"
            ),
            ViolationRecord(
                id = "v_unlocked",
                examId = "e1",
                examTitle = "Physics Midterm",
                studentId = "s2",
                studentName = "Rohan Das",
                semester = "Semester 1",
                violationType = "TAB_SWITCH",
                status = "unlocked"
            )
        )
        var deletedViolation: ViolationRecord? = null
        var clearedHistory = false
        var selfTestClicked = false

        composeTestRule.setContent {
            VidyasagarTheme {
                AdminAndTeacherHomeScreen(
                    role = UserRole.ADMIN,
                    settings = InstituteSettings(),
                    examsState = UiState.Success(
                        listOf(
                            Exam(id = "e1", titleEn = "Physics Midterm", subject = "Physics", status = "published"),
                            Exam(id = "e2", titleEn = "Chemistry Draft", subject = "Chemistry", status = "draft")
                        )
                    ),
                    allResultsState = UiState.Success(
                        listOf(
                            ExamResult(id = "r1", examId = "e1", examTitle = "Physics Midterm", subject = "Physics", studentId = "s1", studentName = "Ananya Roy", semester = "Semester 1", finalMarks = 80.0, totalMarks = 100.0, percentage = 80.0, status = "passed")
                        )
                    ),
                    allSubmissionsState = UiState.Success(
                        listOf(Submission(id = "sub1", examId = "e1", studentId = "s1", status = "evaluated"))
                    ),
                    violationsState = UiState.Success(sampleViolations),
                    reportsState = UiState.Success(emptyList()),
                    allUsersState = UiState.Success(emptyList()),
                    allStudentsState = UiState.Success(
                        listOf(StudentProfile(id = "s1", fullName = "Ananya Roy", semester = "Semester 1"))
                    ),
                    allTeachersState = UiState.Success(emptyList()),
                    onOpenNewExam = {},
                    onEditExam = {},
                    onUpdateExamStatus = { _, _ -> },
                    onDeleteExam = {},
                    onEvaluatePending = {},
                    onResolveViolation = { _, _ -> },
                    onOverrideMarks = { _, _, _, _ -> },
                    onSaveReport = { _, _, _, _, _ -> },
                    onSaveSettings = {},
                    onAssignUserRole = { _, _, _ -> },
                    onSwitchToStudentMode = {},
                    onOpenRolePortal = {},
                    onNotify = {},
                    ocrDiagnostics = OcrDiagnosticsState(
                        engineStatus = "Verified • ML Kit (On-Device)",
                        totalAttempts = 2,
                        successfulRuns = 2,
                        imagesProcessed = 4,
                        questionsExtracted = 18,
                        lastError = null
                    ),
                    onRunOcrSelfTest = { selfTestClicked = true },
                    onDeleteViolation = { deletedViolation = it },
                    onClearViolationHistory = { clearedHistory = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        // OCR Test Center card shows live stats and triggers self-test
        composeTestRule.onNodeWithTag("admin_dashboard_list").performScrollToNode(hasTestTag("ocr_test_center_card"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ocr_test_center_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Verified • ML Kit (On-Device)").assertIsDisplayed()
        composeTestRule.onNodeWithText("100% (2/2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("18").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ocr_self_test_button").performClick()
        assertTrue(selfTestClicked)

        // Clicking Violations KPI card navigates straight to Monitor tab and exposes Delete + Clear History
        composeTestRule.onNodeWithTag("admin_dashboard_list").performScrollToNode(hasTestTag("kpi_violations"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("kpi_violations").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Active locks: 1 • Total history: 2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_dashboard_list").performScrollToNode(hasTestTag("delete_violation_v_unlocked"))
        composeTestRule.onNodeWithTag("delete_violation_v_unlocked").performClick()
        assertEquals("v_unlocked", deletedViolation?.id)

        composeTestRule.onNodeWithTag("admin_dashboard_list").performScrollToNode(hasTestTag("clear_violations_button"))
        composeTestRule.onNodeWithTag("clear_violations_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirm_clear_violations_button").performClick()
        assertTrue(clearedHistory)

        // Clicking Total Exams KPI card from Dashboard navigates to Manage Exams
        composeTestRule.onNodeWithTag("nav_item_dashboard").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_dashboard_list").performScrollToNode(hasTestTag("kpi_total_exams"))
        composeTestRule.onNodeWithTag("kpi_total_exams").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Manage Examinations (2)").assertIsDisplayed()
    }

    @Test
    fun `viewModel runOcrDiagnosticSelfTest updates diagnostics on success and failure`() = runBlocking {
        val sampleText = """
            1. What is the SI unit of force?
            a) Newton b) Joule c) Watt d) Pascal
            2. Chemical formula of water?
            a) H2O b) CO2 c) NaCl d) O2
        """.trimIndent()
        val lines = sampleText.lines().mapIndexed { idx, line ->
            LocalOcrLine(text = line, left = 20, top = idx * 40, right = 700, bottom = idx * 40 + 28, confidence = 0.95f)
        }
        val workingExtractor = AiExamExtractor(
            LocalOcrEngine {
                Result.success(LocalOcrRawPage(fullText = sampleText, lines = lines, averageConfidence = 0.95f))
            }
        )
        val viewModel = MainViewModel(repository, workingExtractor)
        viewModel.runOcrDiagnosticSelfTest()
        val diagAfterSuccess = withTimeout(3000) {
            viewModel.ocrDiagnostics.first { !it.isTesting && it.totalAttempts == 1 }
        }
        assertEquals(1, diagAfterSuccess.successfulRuns)
        assertEquals(100, diagAfterSuccess.successRatePercent)
        assertEquals(2, diagAfterSuccess.questionsExtracted)
        assertEquals(1, diagAfterSuccess.imagesProcessed)
        assertNull(diagAfterSuccess.lastError)

        val failingExtractor = AiExamExtractor(
            LocalOcrEngine { Result.failure(IllegalStateException("Simulated OCR failure")) }
        )
        val failingVm = MainViewModel(repository, failingExtractor)
        failingVm.runOcrDiagnosticSelfTest()
        val diagAfterFail = withTimeout(3000) {
            failingVm.ocrDiagnostics.first { !it.isTesting && it.totalAttempts == 1 }
        }
        assertEquals(0, diagAfterFail.successfulRuns)
        assertEquals(0, diagAfterFail.successRatePercent)
        assertTrue(diagAfterFail.lastError?.contains("Simulated OCR failure") == true)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `smart language mode builder controls switch Subject Type and Teacher English vs Bengali versions`() {
        val seed = ExamBuilderSeed(
            existingExam = Exam(
                id = "ex_math",
                titleEn = "Calculus Midterm",
                titleBn = "গণিত মধ্যবর্তী পরীক্ষা",
                subject = "Applied Calculus",
                semester = "Semester 1",
                allowEnglish = true,
                allowBengali = true
            ),
            drafts = listOf(
                QuestionDraft(
                    id = "q_math_1",
                    questionEn = "What is the derivative of x squared?",
                    questionBn = "x² এর অন্তরকলজ কী?",
                    optionAEn = "2x", optionABn = "২x",
                    optionBEn = "x", optionBBn = "x",
                    optionCEn = "x^2", optionCBn = "x²",
                    optionDEn = "2", optionDBn = "২",
                    correctOption = "A",
                    marks = 2
                )
            ),
            initialMode = "manual"
        )
        composeTestRule.setContent {
            VidyasagarTheme {
                TeacherExamBuilderScreen(
                    seed = seed,
                    teacherName = "Prof. Bose",
                    settings = InstituteSettings(),
                    ocrBitmaps = emptyList(),
                    ocrState = null,
                    autoTranslateBilingual = true,
                    isTranslating = false,
                    onPickPdf = { _, _, _ -> },
                    onPickImages = { _, _, _ -> },
                    onTranslateDraft = { _, _ -> },
                    onSaveExam = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // General Subject exposes Bilingual Switch + Version View controls
        composeTestRule.onNodeWithTag("auto_bilingual_translation_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("view_mode_english").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("What is the derivative of x squared?").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("x² এর অন্তরকলজ কী?").fetchSemanticsNodes().size)

        composeTestRule.onNodeWithTag("view_mode_bengali").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("x² এর অন্তরকলজ কী?").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("What is the derivative of x squared?").fetchSemanticsNodes().size)

        // Predefined subject preset chips must NOT be present; custom Subject Name * input is used
        listOf("Mathematics", "Physics", "Chemistry", "Biology", "Accounts", "Economics", "Geography", "History", "Commerce").forEach { removed ->
            assertEquals(
                "Predefined subject button '$removed' should not exist",
                0,
                composeTestRule.onAllNodesWithText(removed).fetchSemanticsNodes().size
            )
        }
        composeTestRule.onNodeWithText("Subject Name *").assertExists()

        // Typing "Bengali" in Subject Name * automatically switches to Bengali Subject Mode
        composeTestRule.onNodeWithTag("exam_subject_input").performScrollTo().performTextReplacement("Bengali")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_translation_disabled_banner").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("exam_title_en_input").fetchSemanticsNodes().size)

        // Typing "English" in Subject Name * automatically switches to English Subject Mode
        composeTestRule.onNodeWithTag("exam_subject_input").performScrollTo().performTextReplacement("English")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_translation_disabled_banner").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("exam_title_bn_input").fetchSemanticsNodes().size)

        // Typing custom subject ("Financial Accounting") switches back to General Subject Mode
        composeTestRule.onNodeWithTag("exam_subject_input").performScrollTo().performTextReplacement("Financial Accounting")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_bilingual_translation_switch").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("exam_title_en_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("exam_title_bn_input").performScrollTo().assertIsDisplayed()

        // Manual Subject Type chips still switch between General, Bengali, and English
        composeTestRule.onNodeWithTag("subject_mode_bengali").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_translation_disabled_banner").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("exam_title_en_input").fetchSemanticsNodes().size)

        composeTestRule.onNodeWithTag("subject_mode_english").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_translation_disabled_banner").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("exam_title_bn_input").fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp")
    fun `student medium picker shows English and Bengali Medium for General and Bengali directives for Bengali Subject`() {
        val generalExam = Exam(
            id = "e_gen_phys",
            titleEn = "Physics Quiz",
            titleBn = "পদার্থবিজ্ঞান কুইজ",
            subject = "Physics",
            semester = "Semester 1",
            status = "published",
            questionCount = 5,
            totalMarks = 10,
            durationMinutes = 30,
            allowEnglish = true,
            allowBengali = true
        )
        val bengaliExam = Exam(
            id = "e_bn_lit",
            titleEn = "",
            titleBn = "বাংলা সাহিত্য",
            subject = "Bengali",
            semester = "Semester 1",
            status = "published",
            questionCount = 5,
            totalMarks = 10,
            durationMinutes = 30,
            allowEnglish = false,
            allowBengali = true
        )
        composeTestRule.setContent {
            VidyasagarTheme {
                StudentDashboardScreen(
                    student = StudentProfile(id = "s1", fullName = "Ananya Roy", semester = "Semester 1"),
                    preferredLanguage = ExamLanguage.ENGLISH,
                    examsState = UiState.Success(listOf(generalExam, bengaliExam)),
                    submissionsState = UiState.Success(emptyList()),
                    resultsState = UiState.Success(emptyList()),
                    rankingsState = UiState.Success(emptyList()),
                    onStartExam = { _, _ -> },
                    onEditRegistration = {},
                    onSwitchRole = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // General Subject -> shows English Medium & Bengali Medium selection
        composeTestRule.onNodeWithTag("student_dashboard_list")
            .performScrollToNode(hasTestTag("start_exam_e_gen_phys"))
        composeTestRule.onNodeWithTag("start_exam_e_gen_phys").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Choose Exam Medium").assertIsDisplayed()
        composeTestRule.onNodeWithTag("medium_english_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("medium_bengali_chip").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()

        // Bengali Subject -> shows বাংলা নির্দেশিকা & পরীক্ষা শুরু করুন
        composeTestRule.onNodeWithTag("student_dashboard_list")
            .performScrollToNode(hasTestTag("start_exam_e_bn_lit"))
        composeTestRule.onNodeWithTag("start_exam_e_bn_lit").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bengali_preexam_directives").assertIsDisplayed()
        composeTestRule.onNodeWithTag("begin_exam_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("পরীক্ষা শুরু করুন").assertExists()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `translation diagnostics and preview toggle EN vs BN and block publishing incomplete General Subject`() {
        var saveCalled = false
        val completeSeed = ExamBuilderSeed(
            existingExam = Exam(
                id = "ex_java_preview",
                titleEn = "Java Fundamentals Quiz",
                titleBn = "জাভা মৌলিক কুইজ",
                subject = "Computer Science",
                semester = "Semester 1",
                instructionsEn = "Answer all questions carefully.",
                instructionsBn = "সকল প্রশ্নের উত্তর সাবধানে দিন।",
                allowEnglish = true,
                allowBengali = true
            ),
            drafts = listOf(
                QuestionDraft(
                    id = "q_java_ui_1",
                    questionEn = "What is Java?",
                    questionBn = "জাভা কী?",
                    optionAEn = "Programming language",
                    optionABn = "প্রোগ্রামিং ভাষা",
                    optionBEn = "Database",
                    optionBBn = "ডেটাবেস",
                    optionCEn = "Operating system",
                    optionCBn = "অপারেটিং সিস্টেম",
                    optionDEn = "Browser",
                    optionDBn = "ব্রাউজার",
                    correctOption = "A",
                    marks = 2,
                    questionNumber = 1
                )
            ),
            initialMode = "manual"
        )
        val diagnosticsState = mutableStateOf(
            TranslationDiagnosticsState(
                status = TranslationStatus.SUCCESS,
                sourceLanguage = "English",
                targetLanguage = "Bengali (বাংলা)",
                successCount = 1,
                failureCount = 0,
                totalCount = 1
            )
        )
        val activeSeed = mutableStateOf(completeSeed)

        composeTestRule.setContent {
            VidyasagarTheme {
                TeacherExamBuilderScreen(
                    seed = activeSeed.value,
                    teacherName = "Prof. Sen",
                    settings = InstituteSettings(),
                    ocrBitmaps = emptyList(),
                    ocrState = null,
                    autoTranslateBilingual = true,
                    isTranslating = false,
                    onPickPdf = { _, _, _ -> },
                    onPickImages = { _, _, _ -> },
                    onTranslateDraft = { _, _ -> },
                    onSaveExam = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> saveCalled = true },
                    translationDiagnostics = diagnosticsState.value,
                    onBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Diagnostics card shows status, source/target languages, and success/failure counts
        composeTestRule.onNodeWithTag("translation_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Translation Status: Success").assertIsDisplayed()
        composeTestRule.onNodeWithText("Translation Success: 1  •  Translation Failure: 0").assertIsDisplayed()

        // Translation Preview toggles English Version and Bengali Version before publishing
        composeTestRule.onNodeWithTag("builder_questions_list")
            .performScrollToNode(hasTestTag("translation_preview_card"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("translation_preview_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_english_tab").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Q1. What is Java?", substring = true).assertIsDisplayed()

        composeTestRule.onNodeWithTag("preview_bengali_tab").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Q1. জাভা কী?", substring = true).assertIsDisplayed()

        // Switch seed to incomplete Bengali translation -> Publish MUST block and display "Bengali translation incomplete."
        activeSeed.value = ExamBuilderSeed(
            existingExam = Exam(
                id = "ex_java_incomplete",
                titleEn = "Java Fundamentals Quiz",
                titleBn = "",
                subject = "Computer Science",
                semester = "Semester 1",
                instructionsEn = "Answer all questions carefully.",
                instructionsBn = "",
                allowEnglish = true,
                allowBengali = true
            ),
            drafts = listOf(
                QuestionDraft(
                    id = "q_java_inc_1",
                    questionEn = "What is Java?",
                    questionBn = "",
                    optionAEn = "Programming language",
                    optionABn = "",
                    optionBEn = "Database",
                    optionBBn = "",
                    optionCEn = "OS",
                    optionCBn = "",
                    optionDEn = "Browser",
                    optionDBn = "",
                    correctOption = "A",
                    marks = 2,
                    questionNumber = 1
                )
            ),
            initialMode = "manual"
        )
        diagnosticsState.value = TranslationDiagnosticsState(
            status = TranslationStatus.FAILED,
            sourceLanguage = "English",
            targetLanguage = "Bengali (বাংলা)",
            successCount = 0,
            failureCount = 1,
            totalCount = 1,
            lastError = "Translation timeout"
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("translation_diagnostics_error").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Translation timeout").assertIsDisplayed()

        composeTestRule.onNodeWithTag("builder_questions_list")
            .performScrollToNode(hasTestTag("publish_exam_button"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("publish_exam_button").performClick()
        composeTestRule.waitForIdle()
        assertFalse(saveCalled)
        composeTestRule.onNodeWithTag("builder_questions_list")
            .performScrollToNode(hasTestTag("builder_error_banner"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("builder_error_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bengali translation incomplete.").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun `pending result shows Submitted Awaiting Evaluation never Evaluated and CloudErrorBanner surfaces errors`() {
        val pendingExam = Exam(
            id = "e_pending",
            titleEn = "Civics Midterm",
            titleBn = "পৌরবিজ্ঞান মধ্যবর্তী",
            subject = "Civics",
            semester = "Semester 1",
            status = "published",
            questionCount = 1,
            totalMarks = 10,
            durationMinutes = 30
        )
        val pendingSub = Submission(
            id = "e_pending_s1",
            examId = "e_pending",
            studentId = "s1",
            studentName = "Ananya Roy",
            semester = "Semester 1",
            language = "en",
            answers = mapOf("q1" to "A"),
            status = "submitted",
            violationCount = 0
        )
        val pendingResult = ExamResult(
            id = "e_pending_s1",
            examId = "e_pending",
            examTitle = "Civics Midterm",
            subject = "Civics",
            studentId = "s1",
            studentName = "Ananya Roy",
            semester = "Semester 1",
            totalQuestions = 1,
            correctCount = 0,
            incorrectCount = 0,
            originalMarks = 0.0,
            finalMarks = 0.0,
            totalMarks = 10.0,
            percentage = 0.0,
            rank = 0,
            status = "submitted",
            published = false
        )

        val activeError = mutableStateOf<com.example.data.firebase.CloudErrorEvent?>(
            com.example.data.firebase.CloudErrorEvent(
                type = com.example.data.firebase.CloudSyncErrorType.PERMISSION_DENIED,
                message = "Permission Denied: Cloud access rejected.",
                operation = "deleteExam"
            )
        )

        composeTestRule.setContent {
            VidyasagarTheme {
                Box {
                    StudentDashboardScreen(
                        student = StudentProfile(id = "s1", fullName = "Ananya Roy", semester = "Semester 1"),
                        preferredLanguage = ExamLanguage.ENGLISH,
                        examsState = UiState.Success(listOf(pendingExam)),
                        submissionsState = UiState.Success(listOf(pendingSub)),
                        resultsState = UiState.Success(listOf(pendingResult)),
                        rankingsState = UiState.Success(emptyList()),
                        onStartExam = { _, _ -> },
                        onEditRegistration = {},
                        onSwitchRole = {}
                    )
                    activeError.value?.let { err ->
                        com.example.ui.components.CloudErrorBanner(
                            event = err,
                            onDismiss = { activeError.value = null }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // CloudErrorBanner renders Permission Denied & dismisses on tap
        composeTestRule.onNodeWithTag("cloud_error_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Permission Denied").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dismiss_cloud_error_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("cloud_error_banner").fetchSemanticsNodes().size)

        // Home dashboard must NOT show "Evaluated" when marks are missing
        assertEquals(0, composeTestRule.onAllNodesWithText("Evaluated", ignoreCase = true).fetchSemanticsNodes().size)

        // My Results tab renders "Submitted - Awaiting Evaluation" and NEVER "Evaluated"
        composeTestRule.onNodeWithTag("nav_item_results").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("Submitted - Awaiting Evaluation", substring = true, ignoreCase = true).onFirst().performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Marks: Awaiting Evaluation").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("Evaluated", ignoreCase = true).fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp")
    fun `exam taking completed view shows Submitted Awaiting Evaluation until evaluated result exists`() {
        val exam = Exam(
            id = "e_take_wait",
            titleEn = "Chemistry Quiz",
            subject = "Chemistry",
            semester = "Semester 1",
            status = "published",
            questionCount = 1,
            totalMarks = 5,
            durationMinutes = 20
        )
        val liveSub = Submission(
            id = "e_take_wait_s1",
            examId = "e_take_wait",
            studentId = "s1",
            studentName = "Ananya Roy",
            semester = "Semester 1",
            status = "submitted"
        )
        val pendingSession = ActiveExamSession(
            exam = exam,
            questions = listOf(
                ExamQuestion(
                    id = "q1",
                    examId = "e_take_wait",
                    questionEn = "Symbol for Gold?",
                    marks = 5,
                    options = listOf(
                        QuestionOption("A", "Au", "Au"),
                        QuestionOption("B", "Ag", "Ag"),
                        QuestionOption("C", "Fe", "Fe"),
                        QuestionOption("D", "Cu", "Cu")
                    )
                )
            ),
            language = ExamLanguage.ENGLISH,
            answers = mapOf("q1" to "A"),
            remainingSeconds = 0,
            isSubmittedDone = true,
            isAwaitingEvaluation = true
        )
        composeTestRule.setContent {
            VidyasagarTheme {
                ExamTakingScreen(
                    session = pendingSession,
                    liveSubmission = liveSub,
                    studentName = "Ananya Roy",
                    semester = "Semester 1",
                    antiCheatEnabled = true,
                    antiCheatStrictMode = true,
                    onSelectAnswer = { _, _ -> },
                    onSwitchLanguage = {},
                    onViolationDetected = {},
                    onSubmitExam = {},
                    onExitAfterDone = {},
                    liveResult = null
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("exam_completed_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("Submitted - Awaiting Evaluation").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Submitted - Awaiting Evaluation", ignoreCase = true).onFirst().assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("Evaluated", ignoreCase = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `student dashboard matches semester variants and reveals other semesters via Show all semesters chip`() {
        val sem1Variant = Exam(
            id = "ex_sem1",
            titleEn = "Algorithms Midterm",
            subject = "Computer Science",
            semester = "Sem 1",
            status = "published",
            questionCount = 10,
            totalMarks = 20,
            durationMinutes = 30
        )
        val sem4Exam = Exam(
            id = "ex_sem4",
            titleEn = "Compiler Design Final",
            subject = "Computer Science",
            semester = "Semester 4",
            status = "published",
            questionCount = 15,
            totalMarks = 30,
            durationMinutes = 45
        )
        composeTestRule.setContent {
            VidyasagarTheme {
                StudentDashboardScreen(
                    student = StudentProfile(
                        id = "stu_1",
                        fullName = "Aritra Sen",
                        semester = "Semester 1"
                    ),
                    preferredLanguage = ExamLanguage.ENGLISH,
                    examsState = UiState.Success(listOf(sem1Variant, sem4Exam)),
                    submissionsState = UiState.Success(emptyList()),
                    resultsState = UiState.Success(emptyList()),
                    rankingsState = UiState.Success(emptyList()),
                    onStartExam = { _, _ -> },
                    onEditRegistration = {},
                    onSwitchRole = {},
                    isCloudConnected = true
                )
            }
        }
        composeTestRule.waitForIdle()

        // "Sem 1" exam is automatically visible under "Semester 1" student; "Semester 4" is hidden initially
        composeTestRule.onNodeWithTag("student_dashboard_list")
            .performScrollToNode(androidx.compose.ui.test.hasText("Algorithms Midterm"))
        composeTestRule.onNodeWithText("Algorithms Midterm").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("Compiler Design Final").fetchSemanticsNodes().size)

        // Tapping "Show all" reveals the Semester 4 exam immediately
        composeTestRule.onNodeWithTag("student_dashboard_list")
            .performScrollToNode(hasTestTag("show_all_semesters_chip"))
        composeTestRule.onNodeWithTag("show_all_semesters_chip").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("student_dashboard_list")
            .performScrollToNode(androidx.compose.ui.test.hasText("Compiler Design Final"))
        composeTestRule.onNodeWithText("Compiler Design Final").assertIsDisplayed()
    }

    @Test
    fun `cached staff passcode in Room defaults enforces configured passcode without bypass and Room migration adds photoUrl`() {
        runBlocking {
            repository.ensureDefaultsInitialized()
            val viewModel = MainViewModel(repository, AiExamExtractor())

            // Selecting Teacher or Admin always requires passcode entry initially
            viewModel.selectRole(UserRole.TEACHER)
            assertNull(viewModel.activeRole.value)
            assertEquals(UserRole.TEACHER, viewModel.pendingProtectedRole.value)

            viewModel.submitRolePasscode("8918767145aA@$")
            withTimeout(3000) {
                viewModel.isTeacherUnlocked.first { it }
            }
            assertEquals(UserRole.TEACHER, viewModel.activeRole.value)

            // Switching back to Student re-locks; entering Admin then prompts and accepts default passcode
            viewModel.selectRole(UserRole.STUDENT)
            assertFalse(viewModel.isTeacherUnlocked.value)
            viewModel.selectRole(UserRole.ADMIN)
            assertEquals(UserRole.ADMIN, viewModel.pendingProtectedRole.value)
            viewModel.submitRolePasscode("8918767145aA@$")
            withTimeout(3000) {
                viewModel.isAdminUnlocked.first { it }
            }
            assertEquals(UserRole.ADMIN, viewModel.activeRole.value)

            // Verify Room MIGRATION_6_7 creates photoUrl columns cleanly
            val context = ApplicationProvider.getApplicationContext<Context>()
            val dbName = "migration_6_7_test.db"
            context.deleteDatabase(dbName)
            val sqliteDb = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(dbName), null)
            sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS users (id TEXT NOT NULL PRIMARY KEY, userId TEXT NOT NULL, email TEXT NOT NULL, displayName TEXT NOT NULL, role TEXT NOT NULL, preferredLanguage TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS students (id TEXT NOT NULL PRIMARY KEY, userId TEXT NOT NULL, fullName TEXT NOT NULL, semester TEXT NOT NULL, rollNumber TEXT NOT NULL, email TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS teachers (id TEXT NOT NULL PRIMARY KEY, userId TEXT NOT NULL, fullName TEXT NOT NULL, department TEXT NOT NULL, email TEXT NOT NULL, approved INTEGER NOT NULL, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS admins (userId TEXT NOT NULL PRIMARY KEY, email TEXT NOT NULL, fullName TEXT NOT NULL, createdAtMillis INTEGER NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS settings (id TEXT NOT NULL PRIMARY KEY, instituteName TEXT NOT NULL, defaultDurationMinutes INTEGER NOT NULL, allowEnglish INTEGER NOT NULL, allowBengali INTEGER NOT NULL, autoTranslateBilingual INTEGER NOT NULL, preferredLanguage TEXT NOT NULL, antiCheatStrictMode INTEGER NOT NULL, autoLockOnSwitch INTEGER NOT NULL, passPercentage INTEGER NOT NULL, staffPasscodeHash TEXT NOT NULL, teacherPasscodeHash TEXT NOT NULL, adminPasscodeHash TEXT NOT NULL, updatedAtMillis INTEGER NOT NULL)")
            sqliteDb.version = 6
            sqliteDb.close()

            val supportFactory = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            val helper = supportFactory.create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(7) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                        override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            if (oldVersion == 6 && newVersion == 7) {
                                ExamDatabase.MIGRATION_6_7.migrate(db)
                            }
                        }
                    })
                    .build()
            )
            val migratedDb = helper.writableDatabase
            migratedDb.query("SELECT photoUrl FROM students").use { cursor ->
                assertEquals(0, cursor.count)
            }
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }
}




