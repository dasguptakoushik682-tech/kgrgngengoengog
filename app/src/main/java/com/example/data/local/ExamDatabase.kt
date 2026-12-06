package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.utils.StaffPasscodeHelper

@Database(
    entities = [
        UserEntity::class,
        StudentEntity::class,
        TeacherEntity::class,
        AdminEntity::class,
        ExamEntity::class,
        QuestionEntity::class,
        AnswerKeyEntity::class,
        SubmissionEntity::class,
        ResultEntity::class,
        ViolationEntity::class,
        ReportEntity::class,
        SettingsEntity::class,
        CloudFileEntity::class,
        QuestionBankEntity::class,
        TranslationCacheEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class ExamDatabase : RoomDatabase() {
    abstract fun examDao(): ExamDao

    companion object {
        @Volatile
        private var INSTANCE: ExamDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `admins` (
                        `userId` TEXT NOT NULL,
                        `email` TEXT NOT NULL,
                        `fullName` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cloud_files` (
                        `id` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `storagePath` TEXT NOT NULL,
                        `localCachePath` TEXT NOT NULL,
                        `downloadUrl` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `syncedToCloud` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `questions_v3` (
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
                        PRIMARY KEY(`examId`, `id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `questions_v3` (
                        id, examId, teacherId, published, orderIndex,
                        questionEn, questionBn, marks, optionsJson,
                        createdAtMillis, updatedAtMillis
                    )
                    SELECT id, examId, teacherId, published, orderIndex,
                           questionEn, questionBn, marks, optionsJson,
                           createdAtMillis, updatedAtMillis
                    FROM `questions`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `questions`")
                db.execSQL("ALTER TABLE `questions_v3` RENAME TO `questions`")

                db.execSQL("ALTER TABLE `settings` ADD COLUMN `autoTranslateBilingual` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `settings` ADD COLUMN `preferredLanguage` TEXT NOT NULL DEFAULT 'en'")
                db.execSQL(
                    "ALTER TABLE `settings` ADD COLUMN `teacherPasscodeHash` TEXT NOT NULL DEFAULT '${StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH}'"
                )
                db.execSQL(
                    "ALTER TABLE `settings` ADD COLUMN `adminPasscodeHash` TEXT NOT NULL DEFAULT '${StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH}'"
                )
                db.execSQL(
                    """
                    UPDATE `settings`
                    SET `adminPasscodeHash` = CASE
                        WHEN `staffPasscodeHash` IS NOT NULL AND length(`staffPasscodeHash`) > 0
                        THEN `staffPasscodeHash`
                        ELSE '${StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH}'
                    END
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `question_bank` (
                        `id` TEXT NOT NULL,
                        `teacherId` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `semester` TEXT NOT NULL,
                        `setName` TEXT NOT NULL,
                        `questionEn` TEXT NOT NULL,
                        `questionBn` TEXT NOT NULL,
                        `optionAEn` TEXT NOT NULL,
                        `optionABn` TEXT NOT NULL,
                        `optionBEn` TEXT NOT NULL,
                        `optionBBn` TEXT NOT NULL,
                        `optionCEn` TEXT NOT NULL,
                        `optionCBn` TEXT NOT NULL,
                        `optionDEn` TEXT NOT NULL,
                        `optionDBn` TEXT NOT NULL,
                        `correctOption` TEXT NOT NULL,
                        `marks` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `exams` ADD COLUMN `instructionsEn` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `exams` ADD COLUMN `instructionsBn` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `translation_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `sourceLang` TEXT NOT NULL,
                        `targetLang` TEXT NOT NULL,
                        `sourceText` TEXT NOT NULL,
                        `translatedText` TEXT NOT NULL,
                        `engineUsed` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `users` ADD COLUMN `photoUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `students` ADD COLUMN `photoUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `teachers` ADD COLUMN `photoUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `admins` ADD COLUMN `photoUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    UPDATE `settings`
                    SET `teacherPasscodeHash` = '${StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH}',
                        `adminPasscodeHash` = '${StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH}'
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): ExamDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ExamDatabase::class.java,
                    "vidyasagar_institute.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
