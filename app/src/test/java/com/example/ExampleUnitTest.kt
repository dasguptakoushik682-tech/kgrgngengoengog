package com.example

import com.example.data.model.ExamLanguage
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.UserRole
import com.example.utils.LoginRateLimiter
import com.example.utils.ReportExportHelper
import com.example.utils.StaffPasscodeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `staff passcode helper uses distinct PBKDF2 hashes for admin vs teacher and enforces rate limiter`() {
        val settings = InstituteSettings()
        assertEquals(StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH, settings.teacherPasscodeHash)
        assertEquals(StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH, settings.adminPasscodeHash)
        assertNotEquals(settings.teacherPasscodeHash, settings.adminPasscodeHash)
        assertTrue(settings.adminPasscodeHash.startsWith("pbkdf2$"))
        assertTrue(settings.teacherPasscodeHash.startsWith("pbkdf2$"))

        val teacherHash = StaffPasscodeHelper.hashPasscode("TeacherSec#11")
        val adminHash = StaffPasscodeHelper.hashPasscode("AdminSec#22")
        assertNotEquals(teacherHash, adminHash)
        assertTrue(StaffPasscodeHelper.verifyPasscode("TeacherSec#11", teacherHash))
        assertFalse(StaffPasscodeHelper.verifyPasscode("TeacherSec#11", adminHash))
        assertTrue(StaffPasscodeHelper.verifyPasscode("AdminSec#22", adminHash))
        assertFalse(StaffPasscodeHelper.verifyPasscode("", teacherHash))

        val limiter = LoginRateLimiter(maxAttemptsBeforeLock = 3, baseCooldownMillis = 30_000L)
        assertEquals(0, limiter.recordFailure("role:admin", nowMillis = 1_000L))
        assertEquals(0, limiter.recordFailure("role:admin", nowMillis = 2_000L))
        assertEquals(30, limiter.recordFailure("role:admin", nowMillis = 3_000L))
        assertTrue(limiter.remainingCooldownSeconds("role:admin", nowMillis = 10_000L) > 0)
        limiter.recordSuccess("role:admin")
        assertEquals(0, limiter.remainingCooldownSeconds("role:admin", nowMillis = 10_000L))
    }

    @Test
    fun `roles languages and merit whatsapp share formatting work accurately`() {
        assertEquals(UserRole.ADMIN, UserRole.fromWire("admin"))
        assertEquals(UserRole.TEACHER, UserRole.fromWire("teacher"))
        assertEquals(UserRole.STUDENT, UserRole.fromWire("unknown"))

        assertEquals(ExamLanguage.BENGALI, ExamLanguage.fromCode("bn"))
        assertEquals(ExamLanguage.ENGLISH, ExamLanguage.fromCode(null))

        val results = listOf(
            ExamResult(
                id = "r1",
                examId = "e1",
                examTitle = "Physics",
                subject = "Physics",
                studentId = "s1",
                studentName = "Ananya Roy",
                semester = "Semester 1",
                finalMarks = 92.0,
                totalMarks = 100.0,
                percentage = 92.0,
                rank = 1,
                status = "passed"
            ),
            ExamResult(
                id = "r2",
                examId = "e1",
                examTitle = "Physics",
                subject = "Physics",
                studentId = "s2",
                studentName = "Rohan Das",
                semester = "Semester 1",
                finalMarks = 28.0,
                totalMarks = 100.0,
                percentage = 28.0,
                rank = 2,
                status = "failed"
            )
        )

        val summary = ReportExportHelper.buildMeritShareSummary("Physics Merit List", results)
        assertTrue(summary.contains("VIDYASAGAR INSTITUTE"))
        assertTrue(summary.contains("Rank 1 | Ananya Roy (Semester 1)"))
        assertTrue(summary.contains("92.0/100.0"))
        assertTrue(summary.contains("[FAILED]"))
    }

    @Test
    fun `default staff passcode and class presets match configured requirements`() {
        assertTrue(
            StaffPasscodeHelper.verifyPasscode(
                "8918767145aA@$",
                StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH
            )
        )
        assertTrue(
            StaffPasscodeHelper.verifyPasscode(
                "8918767145aA@$",
                StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH
            )
        )
        assertFalse(
            StaffPasscodeHelper.verifyPasscode(
                "wrong-pass",
                StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH
            )
        )

        val presets = com.example.data.model.ExamDomainHelpers.CLASS_AND_SEMESTER_PRESETS
        assertTrue(presets.containsAll(listOf("Class V", "Class X", "Class XII", "Semester 1", "Semester 6")))
        assertEquals("class x", com.example.data.model.ExamDomainHelpers.normalizeSemesterKey("Class X"))
        assertEquals("class 11", com.example.data.model.ExamDomainHelpers.normalizeSemesterKey("Class XI"))
    }
}
