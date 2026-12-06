package com.example

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiExamExtractor
import com.example.data.ai.BilingualExamTranslator
import com.example.data.ai.LocalOcrEngine
import com.example.data.ai.LocalOcrLine
import com.example.data.ai.LocalOcrRawPage
import com.example.data.ai.PageExtractionResult
import com.example.data.ai.TranslationBatchOutput
import com.example.data.ai.TranslationFailureException
import com.example.data.ai.parseLocalOcrTextToQuestions
import com.example.data.firebase.FirestorePayloadMapper
import com.example.data.firebase.FirestoreRankingDoc
import com.example.data.local.CloudFileEntity
import com.example.data.local.ExamDatabase
import com.example.data.model.Exam
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamLanguage
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.QuestionDraft
import com.example.data.model.StorageCategory
import com.example.data.model.SubjectLanguageMode
import com.example.data.model.Submission
import com.example.data.model.TranslationStatus
import com.example.data.model.UserRole
import com.example.data.model.displayInstructions
import com.example.data.model.displayTitle
import com.example.data.repository.ExamRepository
import com.example.ui.screens.buildFilteredReportDataset
import com.example.ui.viewmodel.MainViewModel
import com.example.utils.LoginRateLimiter
import com.example.utils.ReportExportHelper
import com.example.utils.StaffPasscodeHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: ExamDatabase
    private lateinit var repository: ExamRepository

    @Before
    fun setUp() {
        clearFileProviderCache()
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, ExamDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ExamRepository(database)
    }

    @After
    fun tearDown() {
        clearFileProviderCache()
        database.close()
    }

    private fun clearFileProviderCache() {
        runCatching {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        }
    }

    @Test
    fun `app name matches Vidyasagar Institute`() {
        val appName = context.getString(R.string.app_name)
        assertEquals("Vidyasagar Institute", appName)
    }

    @Test
    fun `role-separated passcodes lock admin against teacher credentials enforce rate limiting and upgrade legacy hashes`() = runBlocking {
        repository.ensureDefaultsInitialized()
        repository.setPasscodesForTest("teach#test1", "admin#test2")

        // Teacher passcode unlocks TEACHER only, never ADMIN
        assertTrue(repository.verifyRolePasscode(UserRole.TEACHER, "teach#test1").success)
        assertFalse(repository.verifyRolePasscode(UserRole.ADMIN, "teach#test1").success)
        assertFalse(repository.verifyRolePasscode(UserRole.TEACHER, "wrong").success)
        assertFalse(repository.verifyRolePasscode(UserRole.TEACHER, "").success)

        // Admin passcode unlocks ADMIN
        assertTrue(repository.verifyRolePasscode(UserRole.ADMIN, "admin#test2").success)

        // Saving regular settings preserves both role passcode hashes and persists translation & language prefs
        repository.saveSettings(
            InstituteSettings(
                instituteName = "Vidyasagar Test Campus",
                defaultDurationMinutes = 45,
                passPercentage = 50,
                autoTranslateBilingual = false,
                preferredLanguage = "bn",
                antiCheatStrictMode = true,
                autoLockOnSwitch = true
            )
        ).getOrThrow()
        val persisted = repository.observeSettings().first()
        assertFalse(persisted.autoTranslateBilingual)
        assertEquals("bn", persisted.preferredLanguage)
        assertTrue(repository.verifyRolePasscode(UserRole.TEACHER, "teach#test1").success)
        assertTrue(repository.verifyRolePasscode(UserRole.ADMIN, "admin#test2").success)

        // Updating admin passcode requires current admin passcode & min length 8
        assertTrue(repository.updateAdminPasscode("wrong", "NewAdmin#123").isFailure)
        assertTrue(repository.updateAdminPasscode("admin#test2", "short").isFailure)
        assertTrue(repository.updateAdminPasscode("admin#test2", "AdminNew#2026").isSuccess)
        assertFalse(repository.verifyRolePasscode(UserRole.ADMIN, "admin#test2").success)
        assertTrue(repository.verifyRolePasscode(UserRole.ADMIN, "AdminNew#2026").success)

        // Updating teacher passcode requires min length 6 and rotates cleanly
        assertTrue(repository.updateTeacherPasscode("TeachNew#26", authorizedByAdmin = true).isSuccess)
        assertTrue(repository.verifyRolePasscode(UserRole.TEACHER, "TeachNew#26").success)
        assertTrue(
            StaffPasscodeHelper.verifyPasscode(
                "AdminNew#2026",
                repository.observeSettings().first().adminPasscodeHash
            )
        )

        // Rate limiter enforces cooldown after 5 consecutive failures
        val limiter = LoginRateLimiter()
        var lastResult = repository.verifyRolePasscode(UserRole.TEACHER, "TeachNew#26")
        assertTrue(lastResult.success)
        val rateLimitedRepo = ExamRepository(database, rateLimiter = limiter)
        repeat(5) {
            lastResult = rateLimitedRepo.verifyRolePasscode(UserRole.TEACHER, "bad_guess_$it")
            assertFalse(lastResult.success)
        }
        assertTrue(lastResult.cooldownSeconds > 0)
        val blocked = rateLimitedRepo.verifyRolePasscode(UserRole.TEACHER, "TeachNew#26")
        assertFalse(blocked.success)
        assertTrue(blocked.cooldownSeconds > 0)
    }

    @Test
    fun `teacher cannot publish exam until all questions have answer keys`() = runBlocking {
        val incompleteDraft = QuestionDraft(
            id = "q1",
            questionEn = "What is the capital of West Bengal?",
            questionBn = "পশ্চিমবঙ্গের রাজধানী কী?",
            optionAEn = "Kolkata",
            optionABn = "কলকাতা",
            optionBEn = "Siliguri",
            optionBBn = "শিলিগুড়ি",
            optionCEn = "Howrah",
            optionCBn = "হাওড়া",
            optionDEn = "Durgapur",
            optionDBn = "দুর্গাপুর",
            correctOption = "",
            marks = 5
        )

        val publishAttempt = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "General Knowledge",
            titleBn = "সাধারণ জ্ঞান",
            subject = "GK",
            semester = "Semester 1",
            examDate = "2026-05-10",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(incompleteDraft),
            teacherId = "local_teacher",
            teacherName = "Senior Faculty"
        )
        assertTrue(publishAttempt.isFailure)

        val draftId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "General Knowledge",
            titleBn = "সাধারণ জ্ঞান",
            subject = "GK",
            semester = "Semester 1",
            examDate = "2026-05-10",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = false,
            drafts = listOf(incompleteDraft),
            teacherId = "local_teacher",
            teacherName = "Senior Faculty"
        ).getOrThrow()

        // Updating status to published also enforces complete answer key
        assertTrue(repository.updateExamStatus(draftId, "published").isFailure)

        // Adding answer key allows publishing
        repository.saveExamWithQuestionsAndKey(
            existingExamId = draftId,
            titleEn = "General Knowledge",
            titleBn = "সাধারণ জ্ঞান",
            subject = "GK",
            semester = "Semester 1",
            examDate = "2026-05-10",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(incompleteDraft.copy(correctOption = "A")),
            teacherId = "local_teacher",
            teacherName = "Senior Faculty"
        ).getOrThrow()

        val studentExams = repository.observeExams(UserRole.STUDENT).first()
        assertEquals(1, studentExams.size)
        assertEquals("published", studentExams.first().status)
    }

    @Test
    fun `automatic evaluation ranking marks override anti cheat and export work end to end`() = runBlocking {
        repository.ensureDefaultsInitialized()

        val q1 = QuestionDraft(
            id = "q_1",
            questionEn = "2 + 2 = ?",
            questionBn = "২ + ২ = ?",
            optionAEn = "3", optionABn = "৩",
            optionBEn = "4", optionBBn = "৪",
            optionCEn = "5", optionCBn = "৫",
            optionDEn = "6", optionDBn = "৬",
            correctOption = "B",
            marks = 5
        )
        val q2 = QuestionDraft(
            id = "q_2",
            questionEn = "Water formula?",
            questionBn = "জলের সংকেত?",
            optionAEn = "H2O", optionABn = "H2O",
            optionBEn = "CO2", optionBBn = "CO2",
            optionCEn = "O2", optionCBn = "O2",
            optionDEn = "NaCl", optionDBn = "NaCl",
            correctOption = "A",
            marks = 5
        )

        val examId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Science Quiz",
            titleBn = "বিজ্ঞান কুইজ",
            subject = "Science",
            semester = "Semester 2",
            examDate = "2026-05-12",
            durationMinutes = 30,
            passPercentage = 50,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(q1, q2),
            teacherId = "local_teacher",
            teacherName = "Faculty"
        ).getOrThrow()

        val exam = repository.observeExams(UserRole.STUDENT).first().first()

        // Student 1 scores 10/10 (Rank 1)
        val s1Id = repository.saveStudentProfile("s1", "Ananya Roy", "Semester 2", "R-101", "bn").getOrThrow()
        val sub1 = repository.startOrResumeSubmission(exam, s1Id, "Ananya Roy", "Semester 2", "bn").getOrThrow()
        repository.submitExam(
            exam = exam,
            studentId = s1Id,
            submissionId = sub1.id,
            answers = mapOf("q_1" to "B", "q_2" to "A"),
            languageCode = "bn",
            studentName = "Ananya Roy",
            semester = "Semester 2"
        ).getOrThrow()

        // Student 2 scores 0/10 (Failed, Rank 2)
        val s2Id = repository.saveStudentProfile("s2", "Rohan Das", "Semester 2", "R-102", "en").getOrThrow()
        val sub2 = repository.startOrResumeSubmission(exam, s2Id, "Rohan Das", "Semester 2", "en").getOrThrow()
        repository.submitExam(
            exam = exam,
            studentId = s2Id,
            submissionId = sub2.id,
            answers = mapOf("q_1" to "A", "q_2" to "B"),
            languageCode = "en",
            studentName = "Rohan Das",
            semester = "Semester 2"
        ).getOrThrow()

        val resultsAfterEval = repository.observePublishedRankings().first()
        assertEquals(2, resultsAfterEval.size)
        assertEquals("Ananya Roy", resultsAfterEval[0].studentName)
        assertEquals(1, resultsAfterEval[0].rank)
        assertEquals("passed", resultsAfterEval[0].status)
        assertEquals("Rohan Das", resultsAfterEval[1].studentName)
        assertEquals(2, resultsAfterEval[1].rank)
        assertEquals("failed", resultsAfterEval[1].status)

        // Admin overrides Rohan's marks with +6 Bonus Marks -> becomes Passed & Audit Log stored
        repository.overrideResultMarks(
            result = resultsAfterEval[1],
            mode = "Bonus Marks",
            amount = 6.0,
            reason = "Syllabus ambiguity grace adjustment",
            adminName = "Administrator"
        ).getOrThrow()

        val afterOverride = repository.observeStudentResults(s2Id).first().first()
        assertEquals(6.0, afterOverride.finalMarks, 0.01)
        assertEquals(60.0, afterOverride.percentage, 0.01)
        assertEquals("passed", afterOverride.status)
        assertEquals(1, afterOverride.overrideLogs.size)
        assertEquals("Bonus Marks", afterOverride.overrideLogs.first().mode)

        // Student 3 triggers anti-cheat lock & Admin resolves it
        val s3Id = repository.saveStudentProfile("s3", "Suman Paul", "Semester 2", "R-103", "en").getOrThrow()
        val sub3 = repository.startOrResumeSubmission(exam, s3Id, "Suman Paul", "Semester 2", "en").getOrThrow()
        repository.recordViolationAndLock(
            exam = exam,
            studentId = s3Id,
            submissionId = sub3.id,
            studentName = "Suman Paul",
            semester = "Semester 2",
            violationType = "APP_SWITCH"
        ).getOrThrow()

        val lockedViolations = repository.observeViolations().first()
        assertEquals(1, lockedViolations.size)
        assertEquals("locked", lockedViolations.first().status)
        assertEquals("locked", repository.observeSubmission(sub3.id).first()?.status)

        repository.resolveViolation(lockedViolations.first(), "unlock").getOrThrow()
        assertEquals("unlocked", repository.observeViolations().first().first().status)
        assertEquals("in_progress", repository.observeSubmission(sub3.id).first()?.status)

        // Export CSV & verify generated file contents
        val rankedNow = repository.observePublishedRankings().first()
        val csvUri = ReportExportHelper.generateResultsCsvForExcel(context, "Science Merit", rankedNow).getOrThrow()
        assertNotNull(csvUri)
        val csvFile = java.io.File(context.cacheDir, "reports")
            .listFiles { f -> f.name.endsWith(".csv") }
            ?.maxByOrNull { it.lastModified() }
        assertNotNull(csvFile)
        val csvContent = csvFile!!.readText()
        assertTrue(csvContent.contains("Ananya Roy"))
        assertTrue(csvContent.contains("Rohan Das"))
        assertTrue(ReportExportHelper.buildMeritShareSummary("Science Merit", rankedNow).contains("Ananya Roy"))

        // LocalJsonCodec bilingual options & override logs roundtrip
        val decodedOverrides = com.example.data.local.LocalJsonCodec.decodeOverrideLogs(
            com.example.data.local.LocalJsonCodec.encodeOverrideLogs(afterOverride.overrideLogs)
        )
        assertEquals(afterOverride.overrideLogs, decodedOverrides)

        repository.createReport(
            reportType = "ranking",
            title = "Science Quiz Merit",
            examId = examId,
            semester = "Semester 2",
            summaryText = "2 passed",
            totalParticipants = rankedNow.size,
            averagePercentage = rankedNow.map { it.percentage }.average(),
            highestMarks = rankedNow.maxOf { it.finalMarks }
        ).getOrThrow()
        assertEquals(1, repository.observeReports().first().size)
    }

    @Test
    fun `timer resume preserves wall-clock start across restarts and unlocks and report filters return distinct subsets`() = runBlocking {
        repository.ensureDefaultsInitialized()

        // 1. Timer remaining math from original startedAtMillis
        val now = 1_700_000_000_000L
        val started10MinAgo = now - 600_000L
        assertEquals(1200, ExamDomainHelpers.computeRemainingSeconds(started10MinAgo, durationMinutes = 30, nowMillis = now))
        assertEquals(0, ExamDomainHelpers.computeRemainingSeconds(now - 2_000_000L, durationMinutes = 30, nowMillis = now))

        // 2. Unlocking submission preserves startedAtMillis in Room
        val draft = QuestionDraft(
            id = "q_t1", questionEn = "Q1", questionBn = "প্র১",
            optionAEn = "A", optionABn = "ক", optionBEn = "B", optionBBn = "খ",
            optionCEn = "C", optionCBn = "গ", optionDEn = "D", optionDBn = "ঘ",
            correctOption = "A", marks = 5
        )
        val examId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null, titleEn = "Physics Timer Exam", titleBn = "পদার্থবিজ্ঞান",
            subject = "Physics", semester = "Semester 1", examDate = "2026-06-01",
            durationMinutes = 30, passPercentage = 40, allowEnglish = true, allowBengali = false,
            publishImmediately = true, drafts = listOf(draft), teacherId = "t1", teacherName = "Faculty"
        ).getOrThrow()
        val exam = repository.observeExams(UserRole.STUDENT).first().first()
        val sub = repository.startOrResumeSubmission(exam, "stu_1", "Mira Sen", "Semester 1", "en").getOrThrow()
        val originalStart = sub.startedAtMillis

        // Resuming returns the exact same startedAtMillis
        val resumed = repository.startOrResumeSubmission(exam, "stu_1", "Mira Sen", "Semester 1", "en").getOrThrow()
        assertEquals(originalStart, resumed.startedAtMillis)

        // Locking and admin unlock preserves startedAtMillis
        repository.recordViolationAndLock(exam, "stu_1", sub.id, "Mira Sen", "Semester 1", "APP_SWITCH").getOrThrow()
        val viol = repository.observeViolations().first().first()
        repository.resolveViolation(viol, "unlock").getOrThrow()
        val afterUnlock = repository.observeSubmission(sub.id).first()!!
        assertEquals("in_progress", afterUnlock.status)
        assertEquals(originalStart, afterUnlock.startedAtMillis)

        // 3. Language lock: English-only forces ENGLISH even when preferred is BENGALI
        assertEquals(ExamLanguage.ENGLISH, ExamDomainHelpers.resolveAllowedExamLanguage(ExamLanguage.BENGALI, exam))
        assertFalse(ExamDomainHelpers.isLanguageSwitchAllowed(exam))
        val bnOnly = exam.copy(allowEnglish = false, allowBengali = true)
        assertEquals(ExamLanguage.BENGALI, ExamDomainHelpers.resolveAllowedExamLanguage(ExamLanguage.ENGLISH, bnOnly))

        // 4. Semester filtering hides exams from other semesters
        val sem3Exam = exam.copy(id = "e_sem3", semester = "Semester 3")
        val filteredSem1 = ExamDomainHelpers.filterExamsBySemester(listOf(exam, sem3Exam), "Semester 1")
        assertEquals(1, filteredSem1.size)
        assertEquals(examId, filteredSem1.first().id)

        // 5. Distinct Report Filtering + Subject Rankings
        val mixedResults = listOf(
            ExamResult(id = "r1", examId = "ex1", examTitle = "Physics 1", subject = "Physics", studentId = "s1", studentName = "Ananya", semester = "Semester 1", finalMarks = 90.0, totalMarks = 100.0, percentage = 90.0, rank = 1, status = "passed"),
            ExamResult(id = "r2", examId = "ex1", examTitle = "Physics 1", subject = "Physics", studentId = "s2", studentName = "Rohan", semester = "Semester 1", finalMarks = 70.0, totalMarks = 100.0, percentage = 70.0, rank = 2, status = "passed"),
            ExamResult(id = "r3", examId = "ex2", examTitle = "Chemistry 1", subject = "Chemistry", studentId = "s1", studentName = "Ananya", semester = "Semester 2", finalMarks = 95.0, totalMarks = 100.0, percentage = 95.0, rank = 1, status = "passed")
        )
        val examRep = buildFilteredReportDataset("exam", mixedResults, selectedExamId = "ex1")
        assertEquals(2, examRep.results.size)
        assertTrue(examRep.results.all { it.examId == "ex1" })

        val studentRep = buildFilteredReportDataset("student", mixedResults, selectedStudentId = "s1")
        assertEquals(2, studentRep.results.size)
        assertTrue(studentRep.results.all { it.studentId == "s1" })

        val subjectRep = buildFilteredReportDataset("subject", mixedResults, selectedSubject = "Chemistry")
        assertEquals(1, subjectRep.results.size)
        assertEquals("Chemistry", subjectRep.results.first().subject)

        // 6. Cloud Vault local file DAO persistence
        database.examDao().upsertCloudFile(
            CloudFileEntity(
                id = "cf_1",
                fileName = "test_paper.pdf",
                category = StorageCategory.QUESTION_PAPER_PDF.folderName,
                mimeType = "application/pdf",
                storagePath = "vidyasagar/question_papers_pdf/cf_1_test_paper.pdf",
                localCachePath = "/tmp/test_paper.pdf",
                downloadUrl = "",
                sizeBytes = 2048L,
                syncedToCloud = false,
                createdAtMillis = System.currentTimeMillis()
            )
        )
        assertEquals(1, repository.observeCloudFiles().first().size)
    }

    @Test
    fun `room MIGRATION_2_3 preserves existing exams questions and settings non-destructively`() {
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.delete()

        val callbackV2 = object : SupportSQLiteOpenHelper.Callback(2) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `questions` (
                        `id` TEXT NOT NULL,
                        `examId` TEXT NOT NULL,
                        `teacherId` TEXT NOT NULL,
                        `published` INTEGER NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `questionEn` TEXT NOT NULL,
                        `questionBn` TEXT NOT NULL,
                        `marks` INTEGER NOT NULL,
                        `optionsJson` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `settings` (
                        `id` TEXT NOT NULL,
                        `instituteName` TEXT NOT NULL,
                        `defaultDurationMinutes` INTEGER NOT NULL,
                        `allowEnglish` INTEGER NOT NULL,
                        `allowBengali` INTEGER NOT NULL,
                        `antiCheatStrictMode` INTEGER NOT NULL,
                        `autoLockOnSwitch` INTEGER NOT NULL,
                        `passPercentage` INTEGER NOT NULL,
                        `staffPasscodeHash` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `questions` VALUES (
                        'q_legacy', 'ex_legacy', 't1', 1, 0,
                        'Legacy Question?', 'পুরানো প্রশ্ন?', 2, '[]', 1000, 1000
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `settings` VALUES (
                        'institute', 'Legacy Campus', 45, 1, 1, 1, 1, 40, 'legacy_hash_val', 1000
                    )
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callbackV2)
                .build()
        )
        val rawDb = helper.writableDatabase
        ExamDatabase.MIGRATION_2_3.migrate(rawDb)

        rawDb.query("SELECT questionEn FROM questions WHERE examId = 'ex_legacy' AND id = 'q_legacy'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Legacy Question?", cursor.getString(0))
        }
        rawDb.query("SELECT instituteName, adminPasscodeHash, autoTranslateBilingual, preferredLanguage FROM settings WHERE id = 'institute'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Legacy Campus", cursor.getString(0))
            assertEquals("legacy_hash_val", cursor.getString(1))
            assertEquals(1, cursor.getInt(2))
            assertEquals("en", cursor.getString(3))
        }
        helper.close()
        dbFile.delete()
    }

    @Test
    fun `local ocr parses varied question numbering inline options and unnumbered questions cleanly`() {
        val rawText = """
            MIDTERM GENERAL SCIENCE
            1. Capital of India? a) Delhi b) Mumbai [c] Kolkata d: Chennai
            (2) Boiling point of water in Celsius is:
            (a) 50   (b) 90
            c. 100   d. 120
            Q.3. Largest planet in the solar system?
            A) Earth
            B) Jupiter
            C) Mars
            D) Venus
        """.trimIndent()
        val lines = rawText.lines().mapIndexed { idx, line ->
            LocalOcrLine(text = line, left = 20, top = idx * 40, right = 800, bottom = idx * 40 + 28, confidence = 0.92f)
        }
        val parsed = parseLocalOcrTextToQuestions(
            rawPage = LocalOcrRawPage(fullText = rawText, lines = lines, averageConfidence = 0.92f),
            pageIndex = 0
        )
        assertEquals(3, parsed.questions.size)
        assertTrue(parsed.questions[0].questionEn.contains("Capital of India?"))
        assertEquals("Delhi", parsed.questions[0].optionAEn)
        assertEquals("Mumbai", parsed.questions[0].optionBEn)
        assertEquals("Kolkata", parsed.questions[0].optionCEn)
        assertEquals("Chennai", parsed.questions[0].optionDEn)

        assertTrue(parsed.questions[1].questionEn.contains("Boiling point of water"))
        assertEquals("50", parsed.questions[1].optionAEn)
        assertEquals("90", parsed.questions[1].optionBEn)
        assertEquals("100", parsed.questions[1].optionCEn)
        assertEquals("120", parsed.questions[1].optionDEn)

        assertTrue(parsed.questions[2].questionEn.contains("Largest planet"))
        assertEquals("Jupiter", parsed.questions[2].optionBEn)

        // Multi-question unnumbered block fallback
        val unnumberedRaw = """
            Who invented the telephone?
            a) Bell b) Edison c) Tesla d) Marconi
            Which gas is essential for respiration?
            a) Nitrogen b) Oxygen c) Argon d) Helium
        """.trimIndent()
        val unnumberedLines = unnumberedRaw.lines().mapIndexed { idx, line ->
            LocalOcrLine(text = line, left = 20, top = idx * 40, right = 800, bottom = idx * 40 + 28, confidence = 0.88f)
        }
        val unnumberedParsed = parseLocalOcrTextToQuestions(
            rawPage = LocalOcrRawPage(fullText = unnumberedRaw, lines = unnumberedLines, averageConfidence = 0.88f),
            pageIndex = 0
        )
        assertEquals(2, unnumberedParsed.questions.size)
        assertEquals("Bell", unnumberedParsed.questions[0].optionAEn)
        assertEquals("Oxygen", unnumberedParsed.questions[1].optionBEn)
    }

    @Test
    fun `deleteViolation and clearViolationHistory normalize locked submissions and preserve startedAtMillis`() = runBlocking {
        repository.ensureDefaultsInitialized()
        val exam = Exam(
            id = "ex_v",
            titleEn = "Violation Cleanup Test",
            subject = "Physics",
            semester = "Semester 1",
            status = "published",
            durationMinutes = 30
        )
        val sub1 = repository.startOrResumeSubmission(exam, "stu_v1", "Aarav Sen", "Semester 1", "en").getOrThrow()
        val sub2 = repository.startOrResumeSubmission(exam, "stu_v2", "Diya Das", "Semester 1", "en").getOrThrow()
        val start1 = sub1.startedAtMillis
        val start2 = sub2.startedAtMillis

        repository.recordViolationAndLock(exam, "stu_v1", sub1.id, "Aarav Sen", "Semester 1", "APP_SWITCH").getOrThrow()
        repository.recordViolationAndLock(exam, "stu_v2", sub2.id, "Diya Das", "Semester 1", "TAB_SWITCH").getOrThrow()

        val initialViolations = repository.observeViolations().first()
        assertEquals(2, initialViolations.size)
        assertEquals(2, initialViolations.count { it.status == "locked" })

        // Delete single violation for Aarav -> his submission returns to in_progress with violationCount = 0 and preserved start time
        val v1 = initialViolations.first { it.studentId == "stu_v1" }
        repository.deleteViolation(v1).getOrThrow()

        val remainingViolations = repository.observeViolations().first()
        assertEquals(1, remainingViolations.size)
        assertEquals("stu_v2", remainingViolations.first().studentId)
        val sub1AfterDelete = repository.observeSubmission(sub1.id).first()!!
        assertEquals("in_progress", sub1AfterDelete.status)
        assertEquals(0, sub1AfterDelete.violationCount)
        assertEquals(start1, sub1AfterDelete.startedAtMillis)

        // Clear all violation history -> removes Diya's violation, resets sub2 to in_progress, preserves start2
        repository.clearViolationHistory().getOrThrow()
        assertTrue(repository.observeViolations().first().isEmpty())
        val sub2AfterClear = repository.observeSubmission(sub2.id).first()!!
        assertEquals("in_progress", sub2AfterClear.status)
        assertEquals(0, sub2AfterClear.violationCount)
        assertEquals(start2, sub2AfterClear.startedAtMillis)
    }

    @Test
    fun `smart language mode infers subjects enforces repository isolation and blocks language-subject auto translation`() = runBlocking {
        // 1. Custom non-language subjects default to GENERAL (Dual Language EN + বাংলা)
        val customGeneralSubjects = listOf(
            "Financial Accounting",
            "Cost Accounting",
            "Taxation",
            "Java Programming",
            "Computer Networks",
            "Artificial Intelligence",
            "Political Science",
            "Entrance Test",
            "Mock Test"
        )
        customGeneralSubjects.forEach { subj ->
            assertEquals(
                "Expected GENERAL for $subj",
                SubjectLanguageMode.GENERAL,
                ExamDomainHelpers.inferSubjectLanguageMode(subj)
            )
        }
        assertEquals(SubjectLanguageMode.BENGALI_SUBJECT, ExamDomainHelpers.inferSubjectLanguageMode("Bengali"))
        assertEquals(SubjectLanguageMode.BENGALI_SUBJECT, ExamDomainHelpers.inferSubjectLanguageMode("বাংলা"))
        assertEquals(SubjectLanguageMode.ENGLISH_SUBJECT, ExamDomainHelpers.inferSubjectLanguageMode("English"))
        assertEquals(SubjectLanguageMode.ENGLISH_SUBJECT, ExamDomainHelpers.inferSubjectLanguageMode("ইংরেজি"))

        // 2. Repository preserves Bengali-only isolation (no English fields leaked)
        val bnDraft = QuestionDraft(
            id = "q_bn_1",
            questionEn = "Should be stripped",
            questionBn = "বিদ্যাসাগরের জন্মস্থান কোথায়?",
            optionAEn = "Strip A", optionABn = "বীরসিংহ",
            optionBEn = "Strip B", optionBBn = "কলকাতা",
            optionCEn = "Strip C", optionCBn = "নবদ্বীপ",
            optionDEn = "Strip D", optionDBn = "শান্তিপুর",
            correctOption = "A",
            marks = 2
        )
        val bnExamId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Should not stay",
            titleBn = "বাংলা সাহিত্য পরীক্ষা",
            subject = "Bengali",
            semester = "Semester 1",
            examDate = "2026-07-01",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = false,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(bnDraft),
            teacherId = "t_bn",
            teacherName = "Bangla Faculty"
        ).getOrThrow()
        val bnExam = repository.observeExams(UserRole.STUDENT).first().first { it.id == bnExamId }
        assertEquals("", bnExam.titleEn)
        assertEquals("বাংলা সাহিত্য পরীক্ষা", bnExam.titleBn)
        assertEquals("বাংলা সাহিত্য পরীক্ষা", bnExam.displayTitle())
        val bnQuestion = repository.getExamQuestionsForSession(bnExamId, UserRole.STUDENT).getOrThrow().first()
        assertEquals("", bnQuestion.questionEn)
        assertEquals("বিদ্যাসাগরের জন্মস্থান কোথায়?", bnQuestion.questionBn)
        assertTrue(bnQuestion.options.all { it.textEn.isEmpty() && it.textBn.isNotEmpty() })

        // 3. Repository preserves English-only isolation (no Bengali fields leaked)
        val enDraft = QuestionDraft(
            id = "q_en_1",
            questionEn = "Who wrote Hamlet?",
            questionBn = "হ্যামলেট কে লিখেছেন?",
            optionAEn = "Shakespeare", optionABn = "শেক্সপিয়ার",
            optionBEn = "Milton", optionBBn = "মিল্টন",
            optionCEn = "Wordsworth", optionCBn = "ওয়ার্ডসওয়ার্থ",
            optionDEn = "Keats", optionDBn = "কিটস",
            correctOption = "A",
            marks = 2
        )
        val enExamId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "English Literature",
            titleBn = "ইংরেজি সাহিত্য",
            subject = "English",
            semester = "Semester 1",
            examDate = "2026-07-02",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = false,
            publishImmediately = true,
            drafts = listOf(enDraft),
            teacherId = "t_en",
            teacherName = "English Faculty"
        ).getOrThrow()
        val enExam = repository.observeExams(UserRole.STUDENT).first().first { it.id == enExamId }
        assertEquals("English Literature", enExam.titleEn)
        assertEquals("", enExam.titleBn)
        val enQuestion = repository.getExamQuestionsForSession(enExamId, UserRole.STUDENT).getOrThrow().first()
        assertEquals("Who wrote Hamlet?", enQuestion.questionEn)
        assertEquals("", enQuestion.questionBn)
        assertTrue(enQuestion.options.all { it.textBn.isEmpty() && it.textEn.isNotEmpty() })

        // 4. AiExamExtractor disables auto-translation for Bengali/English Subject Modes even if flag is true
        val extractor = AiExamExtractor()
        val bnPipelineOut = extractor.runBatchedOcrPipeline(
            totalPages = 1,
            autoTranslateBilingual = true,
            subjectMode = SubjectLanguageMode.BENGALI_SUBJECT
        ) { idx ->
            Result.success(
                PageExtractionResult(
                    pageIndex = idx,
                    suggestedTitle = "বাংলা ব্যাকরণ",
                    suggestedSubject = "Bengali",
                    sourceLanguage = "bn",
                    questions = listOf(bnDraft),
                    rawOcrSummary = "বাংলা"
                )
            )
        }.getOrThrow()
        assertEquals("", bnPipelineOut.suggestedTitleEn)
        assertEquals("বাংলা ব্যাকরণ", bnPipelineOut.suggestedTitleBn)
        assertEquals("", bnPipelineOut.questions.first().questionEn)
        assertTrue(extractor.translateQuestionBilingual(bnDraft, SubjectLanguageMode.BENGALI_SUBJECT).isFailure)
        assertTrue(extractor.translateQuestionsBatch(listOf(enDraft), SubjectLanguageMode.ENGLISH_SUBJECT).isFailure)
    }

    @Test
    fun `room MIGRATION_4_5 preserves exams and adds instructionsEn and instructionsBn columns`() {
        val dbName = "migration_4_5_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.delete()

        val callbackV4 = object : SupportSQLiteOpenHelper.Callback(4) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exams` (
                        `id` TEXT NOT NULL,
                        `titleEn` TEXT NOT NULL,
                        `titleBn` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `semester` TEXT NOT NULL,
                        `examDate` TEXT NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `passPercentage` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `teacherId` TEXT NOT NULL,
                        `teacherName` TEXT NOT NULL,
                        `questionCount` INTEGER NOT NULL,
                        `totalMarks` INTEGER NOT NULL,
                        `allowEnglish` INTEGER NOT NULL,
                        `allowBengali` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `exams` VALUES (
                        'ex_v4', 'V4 Physics', 'পদার্থবিজ্ঞান', 'Physics', 'Semester 1',
                        '2026-08-01', 45, 40, 'published', 't1', 'Prof', 5, 10, 1, 1, 1000, 1000
                    )
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callbackV4)
                .build()
        )
        val rawDb = helper.writableDatabase
        ExamDatabase.MIGRATION_4_5.migrate(rawDb)

        rawDb.query("SELECT titleEn, instructionsEn, instructionsBn FROM exams WHERE id = 'ex_v4'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("V4 Physics", cursor.getString(0))
            assertEquals("", cursor.getString(1))
            assertEquals("", cursor.getString(2))
        }
        helper.close()
        dbFile.delete()
    }

    @Test
    fun `bengali translation pipeline translates sample Java question to জাভা কী with options title instructions Room and Firestore storage`() = runBlocking {
        repository.ensureDefaultsInitialized()
        repository.setPasscodesForTest("teach#test1", "admin#test2")

        val javaTranslator = object : BilingualExamTranslator {
            override suspend fun translateBatch(
                rawTitle: String,
                rawInstructions: String,
                drafts: List<QuestionDraft>,
                includeHeader: Boolean
            ): Result<TranslationBatchOutput> {
                val translatedDrafts = drafts.map { d ->
                    d.copy(
                        questionEn = d.questionEn.ifBlank { "What is Java?" },
                        questionBn = if (d.questionEn.contains("Java", ignoreCase = true)) "জাভা কী?" else "বাংলা প্রশ্ন",
                        optionAEn = d.optionAEn,
                        optionABn = "একটি উচ্চ-স্তরের প্রোগ্রামিং ভাষা",
                        optionBEn = d.optionBEn,
                        optionBBn = "একটি রিলেশনাল ডেটাবেস",
                        optionCEn = d.optionCEn,
                        optionCBn = "একটি অপারেটিং সিস্টেম",
                        optionDEn = d.optionDEn,
                        optionDBn = "একটি ওয়েব ব্রাউজার"
                    )
                }
                return Result.success(
                    TranslationBatchOutput(
                        titleEn = rawTitle.ifBlank { "Java Fundamentals Verification Quiz" },
                        titleBn = "জাভা মৌলিক যাচাইকরণ কুইজ",
                        instructionsEn = rawInstructions.ifBlank { ExamDomainHelpers.DEFAULT_INSTRUCTIONS_EN },
                        instructionsBn = "প্রতিটি প্রশ্ন মনোযোগ সহকারে পড়ুন এবং সঠিক উত্তর নির্বাচন করুন।",
                        drafts = translatedDrafts,
                        sourceLanguage = "English",
                        targetLanguage = "Bengali (বাংলা)",
                        successCount = translatedDrafts.size,
                        failureCount = 0
                    )
                )
            }

            override suspend fun translateSingle(draft: QuestionDraft): Result<QuestionDraft> {
                return Result.success(
                    draft.copy(
                        questionBn = "জাভা কী?",
                        optionABn = "একটি উচ্চ-স্তরের প্রোগ্রামিং ভাষা",
                        optionBBn = "একটি রিলেশনাল ডেটাবেস",
                        optionCBn = "একটি অপারেটিং সিস্টেম",
                        optionDBn = "একটি ওয়েব ব্রাউজার"
                    )
                )
            }
        }

        val extractor = AiExamExtractor(translator = javaTranslator)

        // 1. Verify OCR -> Automatic Translation pipeline output includes Bengali title, instructions, question & options
        val javaDraft = QuestionDraft(
            id = "q_java_ocr",
            questionEn = "What is Java?",
            questionBn = "",
            optionAEn = "A high-level programming language",
            optionABn = "",
            optionBEn = "A relational database",
            optionBBn = "",
            optionCEn = "An operating system",
            optionCBn = "",
            optionDEn = "A web browser",
            optionDBn = "",
            correctOption = "A",
            marks = 2
        )
        val ocrOut = extractor.runBatchedOcrPipeline(
            totalPages = 1,
            autoTranslateBilingual = true,
            subjectMode = SubjectLanguageMode.GENERAL
        ) { idx ->
            Result.success(
                PageExtractionResult(
                    pageIndex = idx,
                    suggestedTitle = "Java Fundamentals Quiz",
                    suggestedSubject = "Computer Science",
                    sourceLanguage = "en",
                    questions = listOf(javaDraft),
                    rawOcrSummary = "1. What is Java?",
                    suggestedInstructions = "Read each question carefully."
                )
            )
        }.getOrThrow()

        assertEquals("Java Fundamentals Quiz", ocrOut.suggestedTitleEn)
        assertEquals("জাভা মৌলিক যাচাইকরণ কুইজ", ocrOut.suggestedTitleBn)
        assertEquals("প্রতিটি প্রশ্ন মনোযোগ সহকারে পড়ুন এবং সঠিক উত্তর নির্বাচন করুন।", ocrOut.suggestedInstructionsBn)
        assertEquals("জাভা কী?", ocrOut.questions.first().questionBn)
        assertEquals("একটি উচ্চ-স্তরের প্রোগ্রামিং ভাষা", ocrOut.questions.first().optionABn)
        assertEquals(1, ocrOut.translationSuccessCount)
        assertEquals(0, ocrOut.translationFailureCount)
        assertEquals(null, ocrOut.translationError)

        // 2. Verify MainViewModel sample Java exam creation + diagnostics + Room + Firestore payload
        val vm = MainViewModel(repository, extractor)
        vm.selectRole(UserRole.TEACHER)
        vm.submitRolePasscode("teach#test1")
        repeat(40) {
            if (!vm.isTeacherUnlocked.value) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(10)
            }
        }
        assertTrue("Teacher role should unlock after valid passcode", vm.isTeacherUnlocked.value)

        val savedExamId = vm.createAndVerifySampleJavaExam(publish = true).getOrThrow()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val diag = vm.translationDiagnostics.value
        assertEquals(TranslationStatus.SUCCESS, diag.status)
        assertEquals("English", diag.sourceLanguage)
        assertEquals("Bengali (বাংলা)", diag.targetLanguage)
        assertEquals(1, diag.successCount)
        assertEquals(0, diag.failureCount)
        assertEquals(null, diag.lastError)

        val storedExam = repository.observeExams(UserRole.STUDENT).first().first { it.id == savedExamId }
        assertEquals("জাভা মৌলিক যাচাইকরণ কুইজ", storedExam.titleBn)
        assertEquals("প্রতিটি প্রশ্ন মনোযোগ সহকারে পড়ুন এবং সঠিক উত্তর নির্বাচন করুন।", storedExam.instructionsBn)
        assertEquals(
            "প্রতিটি প্রশ্ন মনোযোগ সহকারে পড়ুন এবং সঠিক উত্তর নির্বাচন করুন।",
            storedExam.displayInstructions(ExamLanguage.BENGALI)
        )

        val storedQuestion = repository.getExamQuestionsForSession(savedExamId, UserRole.STUDENT).getOrThrow().first()
        assertEquals("What is Java?", storedQuestion.questionEn)
        assertEquals("জাভা কী?", storedQuestion.questionBn)
        assertEquals("একটি উচ্চ-স্তরের প্রোগ্রামিং ভাষা", storedQuestion.options.first { it.key == "A" }.textBn)

        // Verify Firestore serialization preserves all Bengali fields without loss or English substitution
        val firestoreExamMap = FirestorePayloadMapper.examToMap(storedExam)
        assertEquals("জাভা মৌলিক যাচাইকরণ কুইজ", firestoreExamMap["titleBn"])
        assertEquals(
            "প্রতিটি প্রশ্ন মনোযোগ সহকারে পড়ুন এবং সঠিক উত্তর নির্বাচন করুন।",
            firestoreExamMap["instructionsBn"]
        )
        val firestoreQuestionMap = FirestorePayloadMapper.questionToMap(storedQuestion)
        assertEquals("জাভা কী?", firestoreQuestionMap["questionBn"])
        @Suppress("UNCHECKED_CAST")
        val fsOptions = firestoreQuestionMap["options"] as List<Map<String, Any>>
        assertEquals("একটি উচ্চ-স্তরের প্রোগ্রামিং ভাষা", fsOptions.first { it["key"] == "A" }["textBn"])
    }

    @Test
    fun `translation pipeline surfaces exact error without silent swallow and blocks publishing incomplete General exam`() = runBlocking {
        repository.ensureDefaultsInitialized()

        // 1. Throwing translator must return Result.failure (no silent swallow) and populate translationError
        val errorMsg = "Gemini Quota Exceeded (429): retry in 30s"
        val failingTranslator = object : BilingualExamTranslator {
            override suspend fun translateBatch(
                rawTitle: String,
                rawInstructions: String,
                drafts: List<QuestionDraft>,
                includeHeader: Boolean
            ): Result<TranslationBatchOutput> = Result.failure(IllegalStateException(errorMsg))

            override suspend fun translateSingle(draft: QuestionDraft): Result<QuestionDraft> =
                Result.failure(IllegalStateException(errorMsg))
        }
        val failingExtractor = AiExamExtractor(translator = failingTranslator)
        val englishOnlyJava = QuestionDraft(
            id = "q_java_en_only",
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
            marks = 2
        )

        val batchFail = failingExtractor.translateExamBilingualBatch(
            rawTitle = "Java Quiz",
            rawInstructions = "Answer carefully.",
            drafts = listOf(englishOnlyJava)
        )
        assertTrue(batchFail.isFailure)
        val batchEx = batchFail.exceptionOrNull() as TranslationFailureException
        assertEquals(errorMsg, batchEx.message)
        assertEquals(1, batchEx.failureCount)
        assertEquals(0, batchEx.successCount)

        val ocrWithFailedTrans = failingExtractor.runBatchedOcrPipeline(
            totalPages = 1,
            autoTranslateBilingual = true,
            subjectMode = SubjectLanguageMode.GENERAL
        ) { idx ->
            Result.success(
                PageExtractionResult(
                    pageIndex = idx,
                    suggestedTitle = "Java Quiz",
                    suggestedSubject = "Computer Science",
                    sourceLanguage = "en",
                    questions = listOf(englishOnlyJava),
                    rawOcrSummary = "1. What is Java?"
                )
            )
        }.getOrThrow()
        assertEquals(errorMsg, ocrWithFailedTrans.translationError)
        assertEquals(1, ocrWithFailedTrans.translationFailureCount)
        assertEquals("", ocrWithFailedTrans.questions.first().questionBn) // Never fakes Bengali with English copy

        // 2. Empty Bengali fields returned from translator must also fail validation
        val blankTranslator = object : BilingualExamTranslator {
            override suspend fun translateBatch(
                rawTitle: String,
                rawInstructions: String,
                drafts: List<QuestionDraft>,
                includeHeader: Boolean
            ): Result<TranslationBatchOutput> = Result.success(
                TranslationBatchOutput(
                    titleEn = rawTitle,
                    titleBn = "",
                    instructionsEn = rawInstructions,
                    instructionsBn = "",
                    drafts = drafts
                )
            )

            override suspend fun translateSingle(draft: QuestionDraft): Result<QuestionDraft> =
                Result.success(draft.copy(questionBn = ""))
        }
        val blankExtractor = AiExamExtractor(translator = blankTranslator)
        assertTrue(blankExtractor.translateQuestionBilingual(englishOnlyJava).isFailure)
        assertTrue(
            blankExtractor.translateExamBilingualBatch(
                rawTitle = "Java Quiz",
                rawInstructions = "Read carefully.",
                drafts = listOf(englishOnlyJava)
            ).isFailure
        )

        // 3. Repository prevents publishing a General Subject exam with missing Bengali translation
        val publishBlocked = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Java Quiz",
            titleBn = "",
            subject = "Computer Science",
            semester = "Semester 1",
            examDate = "2026-08-10",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(englishOnlyJava),
            teacherId = "t1",
            teacherName = "Prof",
            instructionsEn = "Answer carefully.",
            instructionsBn = ""
        )
        assertTrue(publishBlocked.isFailure)
        assertEquals(
            ExamDomainHelpers.BENGALI_TRANSLATION_INCOMPLETE_MSG,
            publishBlocked.exceptionOrNull()?.message
        )

        // Draft save succeeds, then transitioning draft -> published also rejects incomplete Bengali translation
        val draftId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Java Quiz",
            titleBn = "",
            subject = "Computer Science",
            semester = "Semester 1",
            examDate = "2026-08-10",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = false,
            drafts = listOf(englishOnlyJava),
            teacherId = "t1",
            teacherName = "Prof",
            instructionsEn = "Answer carefully.",
            instructionsBn = ""
        ).getOrThrow()

        val storedDraft = repository.observeExams(UserRole.TEACHER).first().first { it.id == draftId }
        assertEquals("", storedDraft.titleBn) // Never fell back to English titleEn
        val storedDraftQ = repository.getExamQuestionsForSession(draftId, UserRole.TEACHER).getOrThrow().first()
        assertEquals("", storedDraftQ.questionBn) // Never fell back to English questionEn

        val promoteBlocked = repository.updateExamStatus(draftId, "published")
        assertTrue(promoteBlocked.isFailure)
        assertEquals(
            ExamDomainHelpers.BENGALI_TRANSLATION_INCOMPLETE_MSG,
            promoteBlocked.exceptionOrNull()?.message
        )
    }

    @Test
    fun `pushSubmission preserves studentId on updates and cross-device submit without answer key stays awaiting evaluation until evaluated`() = runBlocking {
        repository.ensureDefaultsInitialized()

        val draft = QuestionDraft(
            id = "q_xd_1",
            questionEn = "Capital of India?",
            questionBn = "ভারতের রাজধানী কী?",
            optionAEn = "New Delhi", optionABn = "নয়াদিল্লি",
            optionBEn = "Mumbai", optionBBn = "মুম্বাই",
            optionCEn = "Kolkata", optionCBn = "কলকাতা",
            optionDEn = "Chennai", optionDBn = "চেন্নাই",
            correctOption = "A",
            marks = 10
        )

        val examId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Cross-Device Civics",
            titleBn = "পৌরবিজ্ঞান পরীক্ষা",
            subject = "Civics",
            semester = "Semester 1",
            examDate = "2026-12-01",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(draft),
            teacherId = "teacher_uid_1",
            teacherName = "Prof. Sen"
        ).getOrThrow()

        // Verify FirestorePayloadMapper.submissionToMap preserves studentId on create, and omits immutable owner fields on update
        val subSample = com.example.data.model.Submission(
            id = "${examId}_student_uid_9",
            examId = examId,
            studentId = "student_uid_9",
            studentName = "Ananya Roy",
            semester = "Semester 1",
            language = "en",
            answers = mapOf("q_xd_1" to "A"),
            status = "in_progress",
            violationCount = 0,
            startedAtMillis = 1_700_000_000_000L,
            updatedAtMillis = 1_700_000_001_000L
        )
        val createMap = FirestorePayloadMapper.submissionToMap(subSample, isCreate = true)
        assertEquals("student_uid_9", createMap["studentId"])
        assertEquals(examId, createMap["examId"])
        assertTrue(createMap.containsKey("startedAt"))

        val updateMap = FirestorePayloadMapper.submissionToMap(subSample.copy(status = "locked"), isCreate = false)
        assertFalse("Update map must NEVER overwrite studentId", updateMap.containsKey("studentId"))
        assertFalse("Update map must NEVER overwrite examId", updateMap.containsKey("examId"))
        assertFalse("Update map must NEVER overwrite startedAt", updateMap.containsKey("startedAt"))
        assertEquals("locked", updateMap["status"])

        val evalMap = FirestorePayloadMapper.submissionEvaluatedStatusMap()
        assertEquals(setOf("status", "updatedAt"), evalMap.keys)
        assertEquals("evaluated", evalMap["status"])

        // Simulate Student device where AnswerKey is NOT locally cached yet
        database.examDao().deleteAnswerKey(examId)
        val exam = repository.observeExams(UserRole.STUDENT).first().first { it.id == examId }
        val studentSub = repository.startOrResumeSubmission(exam, "student_uid_9", "Ananya Roy", "Semester 1", "en").getOrThrow()

        val outcome = repository.submitExam(
            exam = exam,
            studentId = "student_uid_9",
            submissionId = studentSub.id,
            answers = mapOf("q_xd_1" to "A"),
            languageCode = "en",
            studentName = "Ananya Roy",
            semester = "Semester 1"
        ).getOrThrow()

        assertFalse("Without answer key, submitExam must leave result awaiting evaluation", outcome.evaluated)
        val pendingResult = repository.observeStudentResults("student_uid_9").first().first()
        assertEquals("submitted", pendingResult.status)
        assertFalse(pendingResult.published)
        assertEquals(0.0, pendingResult.finalMarks, 0.01)
        assertEquals("submitted", repository.observeSubmission(studentSub.id).first()?.status)

        // Now staff syncs/restores the AnswerKey and runs automatic evaluation
        val nowMs = System.currentTimeMillis()
        database.examDao().upsertAnswerKey(
            com.example.data.local.AnswerKeyEntity(
                examId = examId,
                teacherId = "teacher_uid_1",
                answersJson = com.example.data.local.LocalJsonCodec.encodeStringMap(mapOf("q_xd_1" to "A")),
                createdAtMillis = nowMs,
                updatedAtMillis = nowMs
            )
        )
        val evaluatedCount = repository.evaluateAllPendingSubmissions().getOrThrow()
        assertEquals(1, evaluatedCount)

        val finalResult = repository.observeStudentResults("student_uid_9").first().first()
        assertEquals("passed", finalResult.status)
        assertTrue(finalResult.published)
        assertEquals(10.0, finalResult.finalMarks, 0.01)
        assertEquals(1, finalResult.rank)
        assertEquals("evaluated", repository.observeSubmission(studentSub.id).first()?.status)
    }

    @Test
    fun `deleteExam cascades deletion across questions answer keys submissions results and violations`() = runBlocking {
        repository.ensureDefaultsInitialized()

        val draft = QuestionDraft(
            id = "q_del_1",
            questionEn = "2 * 3 = ?",
            questionBn = "২ * ৩ = ?",
            optionAEn = "6", optionABn = "৬",
            optionBEn = "5", optionBBn = "৫",
            optionCEn = "4", optionCBn = "৪",
            optionDEn = "8", optionDBn = "৮",
            correctOption = "A",
            marks = 5
        )
        val examId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Cascade Delete Exam",
            titleBn = "ক্যাসকেড ডিলিট",
            subject = "Mathematics",
            semester = "Semester 1",
            examDate = "2026-12-02",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(draft),
            teacherId = "teacher_1",
            teacherName = "Prof. Sen"
        ).getOrThrow()

        val exam = repository.observeExams(UserRole.ADMIN).first().first { it.id == examId }
        val sub = repository.startOrResumeSubmission(exam, "stu_del_1", "Suman Paul", "Semester 1", "en").getOrThrow()
        repository.recordViolationAndLock(exam, "stu_del_1", sub.id, "Suman Paul", "Semester 1", "APP_SWITCH").getOrThrow()
        repository.submitExam(exam, "stu_del_1", sub.id, mapOf("q_del_1" to "A"), "en", "Suman Paul", "Semester 1").getOrThrow()

        assertEquals(1, repository.observeAllResults().first().count { it.examId == examId })
        assertEquals(1, repository.observeViolations().first().count { it.examId == examId })
        assertEquals(1, repository.observeAllSubmissions().first().count { it.examId == examId })

        repository.deleteExam(examId).getOrThrow()

        assertTrue(repository.observeExams(UserRole.ADMIN).first().none { it.id == examId })
        assertTrue(database.examDao().getQuestionsForExam(examId).isEmpty())
        assertEquals(null, database.examDao().getAnswerKey(examId))
        assertTrue(repository.observeAllSubmissions().first().none { it.examId == examId })
        assertTrue(repository.observeAllResults().first().none { it.examId == examId })
        assertTrue(repository.observeViolations().first().none { it.id == examId })
    }

    @Test
    fun `hybrid translation prioritizes local model, reuses Room cache without Gemini, and degrades gracefully on failure`() = runBlocking {
        repository.ensureDefaultsInitialized()
        val roomCache = com.example.data.ai.RoomTranslationCacheStore(database.examDao())

        val dictionary = mapOf(
            "en|bn|Java Quiz" to "জাভা কুইজ",
            "en|bn|Answer all questions carefully." to "সকল প্রশ্নের উত্তর সাবধানে দিন।",
            "en|bn|What is Java?" to "জাভা কী?",
            "en|bn|A high-level programming language" to "একটি উচ্চ-স্তরের প্রোগ্রামিং ভাষা",
            "en|bn|A relational database" to "একটি রিলেশনাল ডেটাবেস",
            "en|bn|An operating system" to "একটি অপারেটিং সিস্টেম",
            "en|bn|A web browser" to "একটি ওয়েব ব্রাউজার",
            "bn|en|পাইথন কী?" to "What is Python?"
        )
        val workingLocal = object : com.example.data.ai.LocalTextTranslator {
            override suspend fun translateText(
                text: String,
                sourceLangCode: String,
                targetLangCode: String
            ): Result<String> {
                val key = "${sourceLangCode.lowercase()}|${targetLangCode.lowercase()}|${text.trim()}"
                val hit = dictionary[key]
                return if (hit != null) Result.success(hit) else Result.failure(IllegalStateException("Missing term"))
            }
        }
        var geminiCalls = 0
        val trackingGemini = object : BilingualExamTranslator {
            override suspend fun translateBatch(
                rawTitle: String,
                rawInstructions: String,
                drafts: List<QuestionDraft>,
                includeHeader: Boolean
            ): Result<com.example.data.ai.TranslationBatchOutput> {
                geminiCalls += 1
                return Result.failure(IllegalStateException("Gemini Quota Exceeded (429)"))
            }

            override suspend fun translateSingle(draft: QuestionDraft): Result<QuestionDraft> {
                geminiCalls += 1
                return Result.failure(IllegalStateException("Gemini Quota Exceeded (429)"))
            }
        }

        // 1. Primary Local On-Device Translation succeeds offline without touching Gemini & populates Room cache
        val localFirstExtractor = AiExamExtractor(
            translator = trackingGemini,
            localTranslator = workingLocal,
            translationCache = roomCache,
            enableGeminiFallback = true
        )
        val enDraft = QuestionDraft(
            id = "q_hybrid_1",
            questionEn = "What is Java?",
            questionBn = "",
            optionAEn = "A high-level programming language",
            optionABn = "",
            optionBEn = "A relational database",
            optionBBn = "",
            optionCEn = "An operating system",
            optionCBn = "",
            optionDEn = "A web browser",
            optionDBn = "",
            correctOption = "A",
            marks = 2
        )

        val localOut = localFirstExtractor.translateExamBilingualBatch(
            rawTitle = "Java Quiz",
            rawInstructions = "Answer all questions carefully.",
            drafts = listOf(enDraft),
            subjectMode = SubjectLanguageMode.GENERAL
        ).getOrThrow()

        assertEquals(0, geminiCalls)
        assertEquals("Local (On-Device)", localOut.engineUsed)
        assertEquals("জাভা কুইজ", localOut.titleBn)
        assertEquals("জাভা কী?", localOut.drafts.first().questionBn)
        assertEquals("একটি উচ্চ-স্তরের প্রোগ্রামিং ভাষা", localOut.drafts.first().optionABn)
        assertTrue(roomCache.count() >= 7)

        // Bidirectional check: BN -> EN also works via Local translator without Gemini
        val bnSource = QuestionDraft(
            id = "q_bn_src",
            questionEn = "",
            questionBn = "পাইথন কী?",
            optionAEn = "", optionABn = "",
            optionBEn = "", optionBBn = "",
            optionCEn = "", optionCBn = "",
            optionDEn = "", optionDBn = "",
            correctOption = "A",
            marks = 1
        )
        val bnTranslated = localFirstExtractor.translateQuestionBilingual(bnSource).getOrThrow()
        assertEquals("What is Python?", bnTranslated.questionEn)
        assertEquals(0, geminiCalls)

        // 2. Identical question later when Local translator is unavailable hits Room Cache and NEVER calls Gemini
        val unavailableLocal = object : com.example.data.ai.LocalTextTranslator {
            override suspend fun translateText(
                text: String,
                sourceLangCode: String,
                targetLangCode: String
            ): Result<String> = Result.failure(IllegalStateException("Offline model not loaded"))
        }
        val cacheExtractor = AiExamExtractor(
            translator = trackingGemini,
            localTranslator = unavailableLocal,
            translationCache = roomCache,
            enableGeminiFallback = true
        )
        val cachedOut = cacheExtractor.translateExamBilingualBatch(
            rawTitle = "Java Quiz",
            rawInstructions = "Answer all questions carefully.",
            drafts = listOf(enDraft),
            subjectMode = SubjectLanguageMode.GENERAL
        ).getOrThrow()

        assertEquals(0, geminiCalls)
        assertEquals("Translation Cache", cachedOut.engineUsed)
        assertTrue(cachedOut.cacheHits >= 7)
        assertEquals("জাভা কী?", cachedOut.drafts.first().questionBn)

        // 3. When ALL translation tiers fail on unseen question, OCR pipeline continues and ViewModel saves Draft with exact message
        val unseenDraft = QuestionDraft(
            id = "q_unseen_1",
            questionEn = "Explain virtual memory paging.",
            questionBn = "",
            optionAEn = "Fixed frame allocation", optionABn = "",
            optionBEn = "Disk mirroring", optionBBn = "",
            optionCEn = "DNS caching", optionCBn = "",
            optionDEn = "Thread locking", optionDBn = "",
            correctOption = "A",
            marks = 2
        )
        val ocrWithFallbackFailure = cacheExtractor.runBatchedOcrPipeline(
            totalPages = 1,
            autoTranslateBilingual = true,
            subjectMode = SubjectLanguageMode.GENERAL
        ) { idx ->
            Result.success(
                PageExtractionResult(
                    pageIndex = idx,
                    suggestedTitle = "OS Midterm",
                    suggestedSubject = "Computer Science",
                    sourceLanguage = "en",
                    questions = listOf(unseenDraft),
                    rawOcrSummary = "1. Explain virtual memory paging."
                )
            )
        }.getOrThrow()

        assertEquals(1, ocrWithFallbackFailure.questions.size)
        assertEquals("Explain virtual memory paging.", ocrWithFallbackFailure.questions.first().questionEn)
        assertTrue(!ocrWithFallbackFailure.translationError.isNullOrBlank())

        // MainViewModel continues creating/saving Draft exam even when translation service fails
        repository.setPasscodesForTest("teach#test1", "admin#test2")
        val unavailableExtractor = AiExamExtractor(
            translator = trackingGemini,
            localTranslator = unavailableLocal,
            translationCache = com.example.data.ai.InMemoryTranslationCacheStore(),
            enableGeminiFallback = false
        )
        val vm = MainViewModel(repository, unavailableExtractor)
        vm.selectRole(UserRole.TEACHER)
        vm.submitRolePasscode("teach#test1")
        repeat(40) {
            if (!vm.isTeacherUnlocked.value) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(10)
            }
        }
        assertTrue(vm.isTeacherUnlocked.value)

        val draftSaveResult = vm.createAndVerifySampleJavaExam(publish = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(draftSaveResult.isSuccess)
        assertEquals(
            ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG,
            vm.snackbarMessage.value
        )
        assertEquals(TranslationStatus.UNAVAILABLE, vm.translationDiagnostics.value.status)
    }

    @Test
    fun `room MIGRATION_5_6 adds translation_cache non-destructively`() {
        val dbFile = context.getDatabasePath("test_mig_5_6.db")
        if (dbFile.exists()) dbFile.delete()
        val sqliteDb = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `exams` (
                `id` TEXT NOT NULL PRIMARY KEY,
                `titleEn` TEXT NOT NULL
            )
            """.trimIndent()
        )
        sqliteDb.execSQL("INSERT INTO `exams` (`id`, `titleEn`) VALUES ('ex_keep_1', 'Physics Test')")

        val supportDb = object : androidx.sqlite.db.SupportSQLiteDatabase by
            androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name("test_mig_5_6_wrapper.db")
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(5) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("CREATE TABLE IF NOT EXISTS `exams` (`id` TEXT NOT NULL PRIMARY KEY, `titleEn` TEXT NOT NULL)")
                            db.execSQL("INSERT INTO `exams` (`id`, `titleEn`) VALUES ('ex_keep_1', 'Physics Test')")
                        }

                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    }).build()
            ).writableDatabase {}

        ExamDatabase.MIGRATION_5_6.migrate(supportDb)

        supportDb.query("SELECT COUNT(*) FROM `exams` WHERE `id` = 'ex_keep_1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }
        supportDb.execSQL(
            """
            INSERT INTO `translation_cache`
            (`cacheKey`, `sourceLang`, `targetLang`, `sourceText`, `translatedText`, `engineUsed`, `createdAtMillis`, `updatedAtMillis`)
            VALUES ('k1', 'en', 'bn', 'What is Java?', 'জাভা কী?', 'Local (On-Device)', 1000, 1000)
            """.trimIndent()
        )
        supportDb.query("SELECT `translatedText` FROM `translation_cache` WHERE `cacheKey` = 'k1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("জাভা কী?", c.getString(0))
        }
        supportDb.close()
        sqliteDb.close()
        context.deleteDatabase("test_mig_5_6.db")
        context.deleteDatabase("test_mig_5_6_wrapper.db")
    }

    @Test
    fun `storage repository generates PDF, Image, Camera paths, resolves FileProvider preview URI, and runs diagnostics`(): Unit = runBlocking {
        repository.ensureDefaultsInitialized()
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(
                context,
                com.google.firebase.FirebaseOptions.Builder()
                    .setApplicationId("1:1032651806944:android:6754980f7f400f0bd887b4")
                    .setApiKey("AIzaSyTestDummyKeyForRobolectric123456")
                    .setProjectId("gen-lang-client-0599956093")
                    .setStorageBucket("gen-lang-client-0599956093.firebasestorage.app")
                    .build()
            )
        }
        val storageRepo = com.example.data.firebase.FirebaseStorageRepository(context, database.examDao())

        assertEquals("gen-lang-client-0599956093.firebasestorage.app", storageRepo.configuredBucketName())
        assertEquals(
            "vidyasagar/question_papers_pdf/id1_Midterm_Paper.pdf",
            storageRepo.buildStoragePath(StorageCategory.QUESTION_PAPER_PDF, "id1", "Midterm Paper.pdf")
        )
        assertEquals(
            "vidyasagar/ocr_images/id2_page1.jpg",
            storageRepo.buildStoragePath(StorageCategory.OCR_IMAGE, "id2", "page1.jpg")
        )
        assertEquals(
            "vidyasagar/camera_captures/id3_scan.jpg",
            storageRepo.buildStoragePath(StorageCategory.CAMERA_CAPTURE, "id3", "scan.jpg")
        )

        // Stage a camera photo into local cloud_vault and verify Room + FileProvider URI resolution
        val tempInput = java.io.File(context.cacheDir, "camera_raw_test.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4))
        }
        val staged = storageRepo.stageUriToLocalVault(
            uri = android.net.Uri.fromFile(tempInput),
            category = StorageCategory.CAMERA_CAPTURE,
            preferredName = "camera_scan_test.jpg",
            mimeType = "image/jpeg"
        ).getOrThrow()

        assertTrue(staged.storagePath.startsWith("vidyasagar/camera_captures/"))
        assertTrue(java.io.File(staged.localCachePath).exists())
        assertTrue(staged.sizeBytes > 0L)

        val previewUri = storageRepo.getPreviewUri(staged).getOrThrow()
        assertEquals("content", previewUri.scheme)
        assertTrue(previewUri.toString().contains("cloud_vault"))

        val diagnostic = storageRepo.runStorageDiagnostic(testCloudUpload = false)
        assertEquals("gen-lang-client-0599956093.firebasestorage.app", diagnostic.storageBucketName)
        assertTrue(diagnostic.uploadPath.startsWith("vidyasagar/question_papers_pdf/"))
        assertTrue(diagnostic.fileLocation.contains("FileProvider=OK"))
        assertTrue(diagnostic.uploadResult.contains("Local Vault Staging OK"))
        assertTrue(diagnostic.verifiedPathsSummary.contains("question_papers_pdf"))
        assertTrue(diagnostic.verifiedPathsSummary.contains("ocr_images"))
        assertTrue(diagnostic.verifiedPathsSummary.contains("camera_captures"))

        tempInput.delete()
        java.io.File(staged.localCachePath).delete()
    }

    @Test
    fun `dual translation cache store persists locally and falls back cleanly without cloud sync`(): Unit = runBlocking {
        repository.ensureDefaultsInitialized()
        val roomStore = com.example.data.ai.RoomTranslationCacheStore(database.examDao())
        val dualCache = com.example.data.ai.DualTranslationCacheStore(
            roomStore = roomStore,
            cloudSync = null
        )

        dualCache.put(
            sourceLangCode = "en",
            targetLangCode = "bn",
            sourceText = "What is polymorphism?",
            translatedText = "পলিমরফিজম কী?",
            engineUsed = "Local (On-Device)"
        )

        val hit = dualCache.get("en", "bn", "What is polymorphism?")
        assertEquals("পলিমরফিজম কী?", hit)
        assertTrue(dualCache.count() >= 1)
    }

    @Test
    fun `processImagesForExam stages camera captures cleanly without blocking OCR when cloud storage is unprovisioned`(): Unit = runBlocking {
        repository.ensureDefaultsInitialized()
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(
                context,
                com.google.firebase.FirebaseOptions.Builder()
                    .setApplicationId("1:1032651806944:android:6754980f7f400f0bd887b4")
                    .setApiKey("AIzaSyTestDummyKeyForRobolectric123456")
                    .setProjectId("gen-lang-client-0599956093")
                    .setStorageBucket("gen-lang-client-0599956093.firebasestorage.app")
                    .build()
            )
        }
        val storageRepo = com.example.data.firebase.FirebaseStorageRepository(context, database.examDao())
        val repoWithStorage = ExamRepository(
            database = database,
            dao = database.examDao(),
            cloudSync = null,
            storageRepo = storageRepo
        )
        val extractor = AiExamExtractor(
            translationCache = com.example.data.ai.DualTranslationCacheStore(
                roomStore = com.example.data.ai.RoomTranslationCacheStore(database.examDao()),
                cloudSync = null
            ),
            enableGeminiFallback = false
        )
        val vm = MainViewModel(
            repository = repoWithStorage,
            aiExtractor = extractor,
            syncRepo = null,
            storageRepo = storageRepo,
            dao = database.examDao()
        )

        val bmp = android.graphics.Bitmap.createBitmap(240, 120, android.graphics.Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
        }
        val imgFile = java.io.File(context.cacheDir, "cam_ocr_stage_test.png")
        imgFile.outputStream().use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        vm.processImagesForExam(
            context = context,
            uris = listOf(android.net.Uri.fromFile(imgFile)),
            storageCategory = StorageCategory.CAMERA_CAPTURE,
            subjectMode = SubjectLanguageMode.ENGLISH_SUBJECT
        )
        repeat(60) {
            if (vm.storageDiagnostics.value.lastTestedAtMillis == 0L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(15)
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val diag = vm.storageDiagnostics.value
        assertEquals("gen-lang-client-0599956093.firebasestorage.app", diag.storageBucketName)
        assertTrue(diag.uploadPath.startsWith("vidyasagar/camera_captures/"))
        assertTrue(diag.fileLocation.contains("cloud_vault/camera_captures"))
        // Should NOT pop a fatal cloud error banner when staging/sync runs during OCR
        assertEquals(null, vm.cloudError.value)

        imgFile.delete()
    }

    @Test
    fun `draft to publish flow sets published flags syncs Room student view normalizes semester and builds rules-compliant Firestore payloads`() = runBlocking {
        repository.ensureDefaultsInitialized()

        // 1. Teacher creates a draft with "Sem 1" (variant format)
        val draftQ = QuestionDraft(
            id = "q_vis_1",
            questionEn = "Which layer handles Firestore security?",
            questionBn = "কোন স্তর Firestore নিরাপত্তা পরিচালনা করে?",
            optionAEn = "Security Rules", optionABn = "সিকিউরিটি রুলস",
            optionBEn = "CSS", optionBBn = "সিএসএস",
            optionCEn = "HTML", optionCBn = "এইচটিএমএল",
            optionDEn = "DNS", optionDBn = "ডিএনএস",
            correctOption = "A",
            marks = 4
        )
        val examId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Cloud Security Quiz",
            titleBn = "ক্লাউড সিকিউরিটি কুইজ",
            subject = "Computer Science",
            semester = "Sem 1",
            examDate = "2026-11-27",
            durationMinutes = 25,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = false,
            drafts = listOf(draftQ),
            teacherId = "local_teacher",
            teacherName = "Senior Faculty"
        ).getOrThrow()

        // Draft must NOT appear in student Room query
        assertTrue(repository.observeExams(UserRole.STUDENT).first().none { it.id == examId })

        // 2. Publish draft via updateExamStatus
        repository.updateExamStatus(examId, "published").getOrThrow()

        val studentVisibleExams = repository.observeExams(UserRole.STUDENT).first()
        val publishedExam = studentVisibleExams.firstOrNull { it.id == examId }
        assertNotNull(publishedExam)
        assertEquals("published", publishedExam!!.status)

        val publishedQuestions = repository.getExamQuestionsForSession(examId, UserRole.STUDENT).getOrThrow()
        assertEquals(1, publishedQuestions.size)
        assertTrue(publishedQuestions.first().published)

        // 3. Student registered as "Semester 1" matches exam saved as "Sem 1", "1st Semester", or "All Semesters"
        val matched = ExamDomainHelpers.filterExamsBySemester(
            listOf(
                publishedExam,
                publishedExam.copy(id = "e_all", semester = "All Semesters"),
                publishedExam.copy(id = "e_sem4", semester = "Semester 4")
            ),
            "Semester 1"
        )
        assertEquals(listOf(examId, "e_all"), matched.map { it.id })
        assertEquals("class 11", ExamDomainHelpers.normalizeSemesterKey("Class XI"))

        // 4. Verify Firestore payload keys stay 100% inside firestore.rules isValidExam & isValidQuestion whitelists
        val examMap = FirestorePayloadMapper.examToMap(publishedExam)
        val allowedExamKeys = setOf(
            "titleEn", "titleBn", "subject", "semester", "examDate",
            "durationMinutes", "passPercentage", "status", "teacherId", "teacherName",
            "questionCount", "totalMarks", "allowEnglish", "allowBengali",
            "instructionsEn", "instructionsBn", "createdAt", "updatedAt"
        )
        assertTrue(examMap.keys.all { it in allowedExamKeys })
        assertEquals("published", examMap["status"])

        val qMap = FirestorePayloadMapper.questionToMap(publishedQuestions.first())
        val allowedQKeys = setOf(
            "examId", "teacherId", "published", "orderIndex",
            "questionEn", "questionBn", "marks", "options", "createdAt", "updatedAt"
        )
        assertTrue(qMap.keys.all { it in allowedQKeys })
        assertEquals(true, qMap["published"])
    }

    @Test
    fun `student submission update payload matches firestore rules allowlist and student history results and rankings populate`() = runBlocking {
        repository.ensureDefaultsInitialized()

        // 1. Submission update payload must strictly match firestore.rules affectedKeys allowlist
        val sampleSub = Submission(
            id = "ex1_uid_123",
            examId = "ex1",
            studentId = "uid_123",
            studentName = "Updated Scholar Name",
            semester = "Semester 2",
            language = "bn",
            answers = mapOf("q1" to "A"),
            status = "submitted",
            violationCount = 0,
            submittedAtMillis = 1_760_000_000_000L
        )
        val updateKeys = FirestorePayloadMapper.submissionToMap(sampleSub, isCreate = false).keys
        val allowedStudentUpdateKeys = setOf("answers", "language", "status", "violationCount", "submittedAt", "updatedAt")
        assertTrue(updateKeys.all { it in allowedStudentUpdateKeys })
        assertFalse("examId" in updateKeys)
        assertFalse("studentId" in updateKeys)
        assertFalse("studentName" in updateKeys)
        assertFalse("semester" in updateKeys)
        assertFalse("startedAt" in updateKeys)

        val createKeys = FirestorePayloadMapper.submissionToMap(
            sampleSub.copy(status = "in_progress", submittedAtMillis = null),
            isCreate = true
        ).keys
        assertTrue(setOf("examId", "studentId", "studentName", "semester", "startedAt", "language", "answers", "status", "violationCount", "updatedAt").all { it in createKeys })
        assertFalse("submittedAt" in createKeys)

        // 2. FirestoreRankingDoc maps published cloud ranking cleanly with zero overrideLogs leak
        val cloudRank = FirestoreRankingDoc(
            id = "ex1_uid_123",
            examId = "ex1",
            examTitle = "Physics Midterm",
            subject = "Physics",
            semester = "Semester 1",
            studentId = "uid_123",
            studentName = "Ananya Roy",
            finalMarks = 9.0,
            totalMarks = 10.0,
            percentage = 90.0,
            examRank = 1,
            subjectRank = 1,
            published = true
        ).toExamResult()
        assertEquals(1, cloudRank.rank)
        assertTrue(cloudRank.published)
        assertTrue(cloudRank.overrideLogs.isEmpty())
        assertEquals("uid_123", cloudRank.studentId)

        // 3. End-to-end UID-bound student registration -> submission -> pending result -> evaluation -> rankings
        val q = QuestionDraft(
            id = "q_perm_1",
            questionEn = "SI unit of force?",
            questionBn = "বলের এসআই একক কী?",
            optionAEn = "Newton", optionABn = "নিউটন",
            optionBEn = "Joule", optionBBn = "জুল",
            optionCEn = "Watt", optionCBn = "ওয়াট",
            optionDEn = "Pascal", optionDBn = "পাস্কাল",
            correctOption = "A",
            marks = 10
        )
        val examId = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = "Mechanics Quiz",
            titleBn = "বলবিদ্যা কুইজ",
            subject = "Physics",
            semester = "Semester 1",
            examDate = "2026-11-27",
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = true,
            drafts = listOf(q),
            teacherId = "teacher_uid",
            teacherName = "Prof. Bose"
        ).getOrThrow()
        val exam = repository.observeExams(UserRole.STUDENT).first().first { it.id == examId }

        val uid = "google_uid_abc"
        val savedId = repository.saveStudentProfile(
            studentId = uid,
            fullName = "Souvik Sen",
            semester = "Semester 1",
            rollNumber = "VSI-09",
            preferredLanguageCode = "en",
            email = "souvik@example.com"
        ).getOrThrow()
        assertEquals(uid, savedId)

        val sub = repository.startOrResumeSubmission(exam, uid, "Souvik Sen", "Semester 1", "en").getOrThrow()
        assertEquals(uid, sub.studentId)

        val submitOutcome = repository.submitExam(
            exam = exam,
            studentId = uid,
            submissionId = sub.id,
            answers = mapOf("q_perm_1" to "A"),
            languageCode = "en",
            studentName = "Souvik Sen",
            semester = "Semester 1"
        ).getOrThrow()
        assertTrue(submitOutcome.evaluated)

        val history = repository.observeStudentSubmissions(uid).first()
        assertEquals(1, history.size)
        assertEquals("evaluated", history.first().status)

        val results = repository.observeStudentResults(uid).first()
        assertEquals(1, results.size)
        assertEquals(10.0, results.first().finalMarks, 0.01)
        assertTrue(results.first().published)

        val rankings = repository.observePublishedRankings().first()
        assertTrue(rankings.any { it.studentId == uid && it.rank == 1 && it.published })
    }
}

