package com.example.data.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.AdminEntity
import com.example.data.local.ExamDao
import com.example.data.local.TeacherEntity
import com.example.data.local.UserEntity
import com.example.data.model.AdminInvite
import com.example.data.model.Exam
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamQuestion
import com.example.data.model.ExamReport
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.QuestionBankItem
import com.example.data.model.StudentProfile
import com.example.data.model.Submission
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.ViolationRecord
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.tasks.await
import java.util.Date

private const val TAG = "FirestoreSyncRepo"

class FirestoreSyncRepository(
    context: Context
) {
    private val firestore: FirebaseFirestore by lazy {
        val dbId = context.getString(R.string.firestore_database_id)
        FirebaseFirestore.getInstance(dbId)
    }

    private var activeSyncJob: Job? = null

    private val _isCloudConnected = MutableStateFlow(false)
    val isCloudConnected: StateFlow<Boolean> = _isCloudConnected.asStateFlow()

    private val _cloudEmail = MutableStateFlow<String?>(null)
    val cloudEmail: StateFlow<String?> = _cloudEmail.asStateFlow()

    private val _cloudUid = MutableStateFlow<String?>(null)
    val cloudUid: StateFlow<String?> = _cloudUid.asStateFlow()

    private val _cloudRole = MutableStateFlow<UserRole?>(null)
    val cloudRole: StateFlow<UserRole?> = _cloudRole.asStateFlow()

    private val _lastSyncStatus = MutableStateFlow("Offline Cache Mode")
    val lastSyncStatus: StateFlow<String> = _lastSyncStatus.asStateFlow()

    private val _cloudError = MutableStateFlow<CloudErrorEvent?>(null)
    val cloudError: StateFlow<CloudErrorEvent?> = _cloudError.asStateFlow()

    private val _pendingEvaluationSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val pendingEvaluationSignal: SharedFlow<Unit> = _pendingEvaluationSignal.asSharedFlow()

    private val _cloudRankings = MutableStateFlow<List<ExamResult>>(emptyList())
    val cloudRankings: StateFlow<List<ExamResult>> = _cloudRankings.asStateFlow()

    private val _adminInvites = MutableStateFlow<List<AdminInvite>>(emptyList())
    val adminInvites: StateFlow<List<AdminInvite>> = _adminInvites.asStateFlow()

    fun clearCloudError() {
        _cloudError.value = null
    }

    fun reportCloudError(type: CloudSyncErrorType, message: String, operation: String) {
        _cloudError.value = CloudErrorEvent(type = type, message = message, operation = operation)
        _lastSyncStatus.value = "${type.label} ($operation)"
    }

    private fun recordError(e: Exception, operation: String, path: String): CloudSyncException {
        val classified = classifyFirestoreError(e, operation, path)
        _cloudError.value = classified
        _lastSyncStatus.value = "${classified.type.label} ($operation)"
        return CloudSyncException(classified.type, classified.message, e)
    }

    suspend fun bootstrapAndStartSync(
        user: FirebaseUser,
        dao: ExamDao,
        scope: CoroutineScope
    ): UserRole {
        stopSync()
        _cloudError.value = null
        _cloudEmail.value = user.email
        _cloudUid.value = user.uid

        val resolvedRole = resolveAndBootstrapUserRole(user, dao)
        _cloudRole.value = resolvedRole
        _isCloudConnected.value = true
        _lastSyncStatus.value = "Live Sync (${resolvedRole.label})"

        val syncParentJob = Job()
        val syncScope = CoroutineScope(scope.coroutineContext + syncParentJob)
        activeSyncJob = syncParentJob

        // 1. Live Institute Settings (public configuration fields; never exposes passcode hashes)
        observeDocumentSnapshots(
            firestore.collection(FirestoreCollections.SETTINGS).document("institute"),
            "settings/institute"
        ).onEach { snap ->
            if (snap != null && snap.exists()) {
                val doc = runCatching { snap.toObject(FirestoreSettingsDoc::class.java) }.getOrNull()
                if (doc != null) {
                    val local = dao.getSettings()
                    dao.upsertSettings(
                        doc.toEntity(
                            teacherHashFallback = local?.teacherPasscodeHash
                                ?: com.example.utils.StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH,
                            adminHashFallback = local?.adminPasscodeHash
                                ?: com.example.utils.StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH
                        )
                    )
                }
            }
        }.launchIn(syncScope)

        // 2. Live Exams delivery + DocumentChange.Type.REMOVED cascade cleanup in Room
        val examsQuery: Query = when (resolvedRole) {
            UserRole.ADMIN -> firestore.collection(FirestoreCollections.EXAMS)
            UserRole.TEACHER -> firestore.collection(FirestoreCollections.EXAMS)
                .whereEqualTo("teacherId", user.uid)
            UserRole.STUDENT -> firestore.collection(FirestoreCollections.EXAMS)
                .whereIn("status", listOf("published", "locked"))
        }
        observeQuerySnapshotChanges(examsQuery, "exams")
            .onEach { querySnapshot ->
                var needsPendingEval = false
                querySnapshot.documentChanges.forEach { change ->
                    val examId = change.document.id
                    if (change.type == DocumentChange.Type.REMOVED) {
                        cascadeDeleteExamLocally(examId, dao)
                    } else {
                        val doc = runCatching {
                            change.document.toObject(FirestoreExamDoc::class.java)
                        }.getOrNull()
                        if (doc != null) {
                            dao.upsertExam(doc.toEntity())
                            syncQuestionsForExam(doc.id, resolvedRole, dao)
                            if (resolvedRole != UserRole.STUDENT) {
                                syncAnswerKeyForExam(doc.id, dao)
                                needsPendingEval = true
                            }
                        }
                    }
                }
                if (needsPendingEval && resolvedRole != UserRole.STUDENT) {
                    _pendingEvaluationSignal.tryEmit(Unit)
                }
            }.launchIn(syncScope)

        // 3. Submissions (Admin/Teacher all, Student only own) + REMOVED sync + auto-eval trigger
        val submissionsQuery: Query = if (resolvedRole == UserRole.STUDENT) {
            firestore.collection(FirestoreCollections.SUBMISSIONS).whereEqualTo("studentId", user.uid)
        } else {
            firestore.collection(FirestoreCollections.SUBMISSIONS)
        }
        observeQuerySnapshotChanges(submissionsQuery, "submissions")
            .onEach { querySnapshot ->
                var hasPendingSubmitted = false
                querySnapshot.documentChanges.forEach { change ->
                    if (change.type == DocumentChange.Type.REMOVED) {
                        dao.deleteSubmission(change.document.id)
                    } else {
                        val doc = runCatching {
                            change.document.toObject(FirestoreSubmissionDoc::class.java)
                        }.getOrNull()
                        if (doc != null) {
                            dao.upsertSubmission(doc.toEntity())
                            if (doc.status == "submitted") {
                                hasPendingSubmitted = true
                            }
                        }
                    }
                }
                if (hasPendingSubmitted && resolvedRole != UserRole.STUDENT) {
                    _pendingEvaluationSignal.tryEmit(Unit)
                }
            }.launchIn(syncScope)

        // 4. Live Results (STRICT: Students ONLY read their own results; never other students' marks or overrides)
        val resultsQuery: Query = if (resolvedRole == UserRole.STUDENT) {
            firestore.collection(FirestoreCollections.RESULTS).whereEqualTo("studentId", user.uid)
        } else {
            firestore.collection(FirestoreCollections.RESULTS)
        }
        observeQuerySnapshotChanges(resultsQuery, "results")
            .onEach { querySnapshot ->
                querySnapshot.documentChanges.forEach { change ->
                    if (change.type == DocumentChange.Type.REMOVED) {
                        dao.deleteResult(change.document.id)
                    } else {
                        val doc = runCatching {
                            change.document.toObject(FirestoreResultDoc::class.java)
                        }.getOrNull()
                        if (doc != null) {
                            dao.upsertResult(doc.toEntity())
                        }
                    }
                }
            }.launchIn(syncScope)

        // 5. Live Anti-Cheat Violations + REMOVED deletion sync
        val violationsQuery: Query = if (resolvedRole == UserRole.STUDENT) {
            firestore.collection(FirestoreCollections.VIOLATIONS).whereEqualTo("studentId", user.uid)
        } else {
            firestore.collection(FirestoreCollections.VIOLATIONS)
        }
        observeQuerySnapshotChanges(violationsQuery, "violations")
            .onEach { querySnapshot ->
                querySnapshot.documentChanges.forEach { change ->
                    if (change.type == DocumentChange.Type.REMOVED) {
                        dao.deleteViolation(change.document.id)
                    } else {
                        val doc = runCatching {
                            change.document.toObject(FirestoreViolationDoc::class.java)
                        }.getOrNull()
                        if (doc != null) {
                            dao.upsertViolation(doc.toEntity())
                        }
                    }
                }
            }.launchIn(syncScope)

        // 5b. Live Own User & Student Profile (syncs photoUrl & profile fields across devices)
        observeDocumentSnapshots(
            firestore.collection(FirestoreCollections.USERS).document(user.uid),
            "users/${user.uid}"
        ).onEach { snap ->
            if (snap != null && snap.exists()) {
                val doc = runCatching { snap.toObject(FirestoreUserDoc::class.java) }.getOrNull()
                if (doc != null) {
                    dao.upsertUser(doc.toEntity())
                }
            }
        }.launchIn(syncScope)

        observeDocumentSnapshots(
            firestore.collection(FirestoreCollections.STUDENTS).document(user.uid),
            "students/${user.uid}"
        ).onEach { snap ->
            if (snap != null && snap.exists()) {
                val doc = runCatching { snap.toObject(FirestoreStudentDoc::class.java) }.getOrNull()
                if (doc != null) {
                    dao.upsertStudent(doc.toEntity())
                }
            }
        }.launchIn(syncScope)

        if (resolvedRole != UserRole.STUDENT) {
            observeDocumentSnapshots(
                firestore.collection(FirestoreCollections.TEACHERS).document(user.uid),
                "teachers/${user.uid}"
            ).onEach { snap ->
                if (snap != null && snap.exists()) {
                    val doc = runCatching { snap.toObject(FirestoreTeacherDoc::class.java) }.getOrNull()
                    if (doc != null) dao.upsertTeacher(doc.toEntity())
                }
            }.launchIn(syncScope)
        }

        // 5c. Live Merit Rankings (Students read published == true; Staff read all)
        val rankingsQuery: Query = if (resolvedRole == UserRole.STUDENT) {
            firestore.collection(FirestoreCollections.RANKINGS).whereEqualTo("published", true)
        } else {
            firestore.collection(FirestoreCollections.RANKINGS)
        }
        observeQuerySnapshotChanges(rankingsQuery, "rankings")
            .onEach { querySnapshot ->
                val list = querySnapshot.documents.mapNotNull { docSnap ->
                    runCatching { docSnap.toObject(FirestoreRankingDoc::class.java)?.toExamResult() }.getOrNull()
                }
                _cloudRankings.value = list
            }.launchIn(syncScope)

        // 6. Staff-only directory, reports & question bank sync
        if (resolvedRole != UserRole.STUDENT) {
            observeQuerySnapshotChanges(firestore.collection(FirestoreCollections.STUDENTS), "students")
                .onEach { querySnapshot ->
                    querySnapshot.documentChanges.forEach { change ->
                        if (change.type != DocumentChange.Type.REMOVED) {
                            val doc = runCatching {
                                change.document.toObject(FirestoreStudentDoc::class.java)
                            }.getOrNull()
                            if (doc != null) dao.upsertStudent(doc.toEntity())
                        }
                    }
                }.launchIn(syncScope)

            observeQuerySnapshotChanges(firestore.collection(FirestoreCollections.REPORTS), "reports")
                .onEach { querySnapshot ->
                    querySnapshot.documentChanges.forEach { change ->
                        if (change.type != DocumentChange.Type.REMOVED) {
                            val doc = runCatching {
                                change.document.toObject(FirestoreReportDoc::class.java)
                            }.getOrNull()
                            if (doc != null) dao.insertReport(doc.toEntity())
                        }
                    }
                }.launchIn(syncScope)

            // Reusable Question Bank (strictly Teachers & Admins) + REMOVED deletion sync
            observeQuerySnapshotChanges(firestore.collection(FirestoreCollections.QUESTION_BANK), "question_bank")
                .onEach { querySnapshot ->
                    val toUpsert = mutableListOf<com.example.data.local.QuestionBankEntity>()
                    querySnapshot.documentChanges.forEach { change ->
                        if (change.type == DocumentChange.Type.REMOVED) {
                            dao.deleteQuestionBankItem(change.document.id)
                        } else {
                            runCatching {
                                change.document.toObject(FirestoreQuestionBankDoc::class.java)?.toEntity()
                            }.getOrNull()?.let(toUpsert::add)
                        }
                    }
                    if (toUpsert.isNotEmpty()) {
                        dao.upsertQuestionBankItems(toUpsert)
                    }
                }.launchIn(syncScope)
        }

        if (resolvedRole == UserRole.ADMIN) {
            observeQuerySnapshotChanges(firestore.collection(FirestoreCollections.USERS), "users")
                .onEach { querySnapshot ->
                    querySnapshot.documentChanges.forEach { change ->
                        if (change.type != DocumentChange.Type.REMOVED) {
                            val doc = runCatching {
                                change.document.toObject(FirestoreUserDoc::class.java)
                            }.getOrNull()
                            if (doc != null) dao.upsertUser(doc.toEntity())
                        }
                    }
                }.launchIn(syncScope)

            observeQuerySnapshotChanges(firestore.collection(FirestoreCollections.TEACHERS), "teachers")
                .onEach { querySnapshot ->
                    querySnapshot.documentChanges.forEach { change ->
                        if (change.type == DocumentChange.Type.REMOVED) {
                            dao.deleteTeacher(change.document.id)
                        } else {
                            val doc = runCatching {
                                change.document.toObject(FirestoreTeacherDoc::class.java)
                            }.getOrNull()
                            if (doc != null) dao.upsertTeacher(doc.toEntity())
                        }
                    }
                }.launchIn(syncScope)

            observeQuerySnapshotChanges(firestore.collection(FirestoreCollections.ADMINS), "admins")
                .onEach { querySnapshot ->
                    querySnapshot.documentChanges.forEach { change ->
                        if (change.type == DocumentChange.Type.REMOVED) {
                            dao.deleteAdmin(change.document.id)
                        } else {
                            val doc = runCatching {
                                change.document.toObject(FirestoreAdminDoc::class.java)
                            }.getOrNull()
                            if (doc != null) dao.upsertAdmin(doc.toEntity())
                        }
                    }
                }.launchIn(syncScope)

            observeQuerySnapshotChanges(firestore.collection(FirestoreCollections.ADMIN_INVITES), "admin_invites")
                .onEach { querySnapshot ->
                    _adminInvites.value = querySnapshot.documents.mapNotNull { d ->
                        val email = d.getString("email").orEmpty().ifBlank { d.id }
                        if (email.isBlank()) null else AdminInvite(
                            email = email,
                            fullName = d.getString("fullName").orEmpty(),
                            invitedBy = d.getString("invitedBy").orEmpty(),
                            createdAtMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                        )
                    }.sortedByDescending { it.createdAtMillis }
                }.launchIn(syncScope)
        }

        return resolvedRole
    }

    private suspend fun cascadeDeleteExamLocally(examId: String, dao: ExamDao) {
        dao.deleteQuestionsForExam(examId)
        dao.deleteAnswerKey(examId)
        dao.deleteResultsForExam(examId)
        dao.deleteViolationsForExam(examId)
        dao.deleteSubmissionsForExam(examId)
        dao.deleteExam(examId)
    }

    fun stopSync() {
        activeSyncJob?.cancel()
        activeSyncJob = null
        _isCloudConnected.value = false
        _cloudEmail.value = null
        _cloudUid.value = null
        _cloudRole.value = null
        _cloudRankings.value = emptyList()
        _adminInvites.value = emptyList()
        _lastSyncStatus.value = "Offline Cache Mode"
    }

    private suspend fun resolveAndBootstrapUserRole(
        user: FirebaseUser,
        dao: ExamDao
    ): UserRole {
        val now = System.currentTimeMillis()
        val email = user.email.orEmpty()
        val displayName = user.displayName?.takeIf { it.isNotBlank() }
            ?: email.substringBefore("@").ifBlank { "Scholar" }

        val normalizedEmail = email.trim().lowercase()
        val isBootstrapAdmin = normalizedEmail == GoogleAuthHelper.BOOTSTRAPPED_ADMIN_EMAIL.lowercase() &&
            user.isEmailVerified

        return try {
            val adminSnap = runCatching {
                firestore.collection(FirestoreCollections.ADMINS).document(user.uid).get().await()
            }.getOrNull()
            val inviteSnap = if (!isBootstrapAdmin && (adminSnap == null || !adminSnap.exists()) &&
                normalizedEmail.contains("@") && user.isEmailVerified
            ) {
                runCatching {
                    firestore.collection(FirestoreCollections.ADMIN_INVITES).document(normalizedEmail).get().await()
                }.getOrNull()
            } else null
            val isInvitedAdmin = inviteSnap != null && inviteSnap.exists()

            if (isBootstrapAdmin || isInvitedAdmin || (adminSnap != null && adminSnap.exists())) {
                val adminName = inviteSnap?.getString("fullName")?.takeIf { it.isNotBlank() } ?: displayName
                val existingPhoto = adminSnap?.getString("photoUrl").orEmpty()
                if ((isBootstrapAdmin || isInvitedAdmin) && (adminSnap == null || !adminSnap.exists())) {
                    firestore.collection(FirestoreCollections.ADMINS).document(user.uid)
                        .set(
                            mapOf(
                                "userId" to user.uid,
                                "email" to email,
                                "fullName" to adminName,
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    firestore.collection(FirestoreCollections.TEACHERS).document(user.uid)
                        .set(
                            mapOf(
                                "userId" to user.uid,
                                "fullName" to adminName,
                                "department" to "Administration",
                                "email" to email,
                                "approved" to true,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            ),
                            SetOptions.merge()
                        ).await()
                }
                upsertCloudUserDoc(user.uid, email, adminName, UserRole.ADMIN.wireValue)
                dao.upsertAdmin(AdminEntity(user.uid, email, adminName, now, existingPhoto))
                dao.upsertUser(UserEntity(user.uid, email, adminName, UserRole.ADMIN.wireValue, "en", now, now, existingPhoto))
                return UserRole.ADMIN
            }

            val teacherSnap = runCatching {
                firestore.collection(FirestoreCollections.TEACHERS).document(user.uid).get().await()
            }.getOrNull()
            if (teacherSnap != null && teacherSnap.exists()) {
                val approved = teacherSnap.getBoolean("approved") ?: true
                if (approved) {
                    val tPhoto = teacherSnap.getString("photoUrl").orEmpty()
                    dao.upsertTeacher(
                        TeacherEntity(
                            userId = user.uid,
                            fullName = teacherSnap.getString("fullName") ?: displayName,
                            department = teacherSnap.getString("department") ?: "Academic Faculty",
                            email = email,
                            approved = true,
                            createdAtMillis = now,
                            updatedAtMillis = now,
                            photoUrl = tPhoto
                        )
                    )
                    dao.upsertUser(UserEntity(user.uid, email, displayName, UserRole.TEACHER.wireValue, "en", now, now, tPhoto))
                    return UserRole.TEACHER
                }
            }

            upsertCloudUserDoc(user.uid, email, displayName, UserRole.STUDENT.wireValue)
            dao.upsertUser(UserEntity(user.uid, email, displayName, UserRole.STUDENT.wireValue, "en", now, now))
            UserRole.STUDENT
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e, "bootstrapUserRole", "users/${user.uid}")
            if (isBootstrapAdmin) UserRole.ADMIN else UserRole.STUDENT
        }
    }

    private suspend fun upsertCloudUserDoc(
        uid: String,
        email: String,
        displayName: String,
        roleWire: String
    ) {
        val ref = firestore.collection(FirestoreCollections.USERS).document(uid)
        val snap = runCatching { ref.get().await() }.getOrNull()
        if (snap == null || !snap.exists()) {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "role" to roleWire,
                    "preferredLanguage" to "en",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            val existingRole = snap.getString("role").orEmpty()
            val updateMap = mutableMapOf<String, Any>(
                "displayName" to displayName,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (roleWire == UserRole.ADMIN.wireValue && existingRole != UserRole.ADMIN.wireValue) {
                updateMap["role"] = UserRole.ADMIN.wireValue
            }
            ref.set(updateMap, SetOptions.merge()).await()
        }
    }

    suspend fun refreshQuestionsForExam(examId: String, role: UserRole, dao: ExamDao): Boolean {
        if (_cloudUid.value == null) return false
        syncQuestionsForExam(examId, role, dao)
        val entities = if (role == UserRole.STUDENT) {
            dao.getPublishedQuestionsForExam(examId)
        } else {
            dao.getQuestionsForExam(examId)
        }
        return entities.isNotEmpty()
    }

    private suspend fun syncQuestionsForExam(examId: String, role: UserRole, dao: ExamDao) {
        try {
            val qRef = firestore.collection(FirestoreCollections.EXAMS).document(examId)
                .collection(FirestoreCollections.QUESTIONS)
            val query = if (role == UserRole.STUDENT) {
                qRef.whereEqualTo("published", true)
            } else {
                qRef
            }
            val snap = query.get().await()
            val entities = snap.documents.mapNotNull { docSnap ->
                runCatching { docSnap.toObject(FirestoreQuestionDoc::class.java)?.toEntity() }.getOrNull()
            }
            dao.deleteQuestionsForExam(examId)
            if (entities.isNotEmpty()) {
                dao.upsertQuestions(entities)
            }
            Log.d(TAG, "Synced ${entities.size} question(s) for exam=$examId role=$role")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e, "syncQuestionsForExam", "exams/$examId/questions")
        }
    }

    suspend fun fetchAndCacheAnswerKey(examId: String, dao: ExamDao): Boolean {
        val uid = _cloudUid.value ?: return false
        val role = _cloudRole.value ?: return false
        if (role == UserRole.STUDENT || uid.isBlank()) return false
        return syncAnswerKeyForExam(examId, dao)
    }

    private suspend fun syncAnswerKeyForExam(examId: String, dao: ExamDao): Boolean {
        return try {
            val snap = firestore.collection(FirestoreCollections.ANSWER_KEYS).document(examId).get().await()
            if (snap.exists()) {
                val doc = runCatching { snap.toObject(FirestoreAnswerKeyDoc::class.java) }.getOrNull()
                if (doc != null) {
                    dao.upsertAnswerKey(doc.toEntity())
                    return true
                }
            }
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e, "syncAnswerKeyForExam", "answer_keys/$examId")
            false
        }
    }

    // --- SNAPSHOT HELPERS WITH TWO-TIER CANCELLATION & EXPLICIT CLOUD ERROR PROPAGATION ---

    private fun observeQuerySnapshotChanges(
        query: Query,
        label: String
    ): Flow<QuerySnapshot> =
        kotlinx.coroutines.flow.flow {
            query.snapshots(MetadataChanges.INCLUDE).collect { snapshot ->
                emit(snapshot)
            }
        }.catch { err ->
            if (err is CancellationException) throw err
            val ex = if (err is Exception) err else Exception(err.localizedMessage ?: "Sync error")
            recordError(ex, "observe_$label", label)
        }

    private fun observeDocumentSnapshots(
        docRef: DocumentReference,
        label: String
    ): Flow<com.google.firebase.firestore.DocumentSnapshot?> =
        kotlinx.coroutines.flow.flow {
            docRef.snapshots(MetadataChanges.INCLUDE).collect { snapshot ->
                emit(snapshot)
            }
        }.catch { err ->
            if (err is CancellationException) throw err
            val ex = if (err is Exception) err else Exception(err.localizedMessage ?: "Sync error")
            recordError(ex, "observe_$label", label)
        }

    // --- CLOUD WRITE & DELETE OPERATIONS (ALL RETURN Result<Unit>, NEVER SWALLOW ERRORS) ---

    suspend fun pushStudent(student: StudentProfile): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        return try {
            val ref = firestore.collection(FirestoreCollections.STUDENTS).document(uid)
            val snap = runCatching { ref.get().await() }.getOrNull()
            val created = snap?.getTimestamp("createdAt")
            val existingEmail = snap?.getString("email").orEmpty()
            val resolvedEmail = existingEmail.ifBlank {
                student.email.ifBlank { _cloudEmail.value.orEmpty() }
            }
            val cloudStudent = student.copy(
                userId = uid,
                email = resolvedEmail
            )
            ref.set(FirestorePayloadMapper.studentToMap(cloudStudent, created)).await()
            Log.d(TAG, "Synced student profile to students/$uid")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushStudent", "students/$uid"))
        }
    }

    suspend fun pushExamBundle(
        exam: Exam,
        questions: List<ExamQuestion>,
        answerKeyMap: Map<String, String>
    ): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        return try {
            val cloudTeacherId = if (exam.teacherId == "local_teacher" || exam.teacherId == "local_admin") uid else exam.teacherId
            val examRef = firestore.collection(FirestoreCollections.EXAMS).document(exam.id)
            val existingSnap = examRef.get().await()
            val examCreatedAt = if (existingSnap.exists()) existingSnap.getTimestamp("createdAt") else null
            val existingQuestions = examRef.collection(FirestoreCollections.QUESTIONS).get().await()
            val existingQuestionCreatedAt = existingQuestions.documents.associate { it.id to it.getTimestamp("createdAt") }

            val cloudExam = exam.copy(teacherId = cloudTeacherId)

            // Remove stale questions removed during edit
            val newIds = questions.map { it.id }.toSet()
            val staleRefs = existingQuestions.documents.filter { it.id !in newIds }.map { it.reference }
            staleRefs.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it) }
                batch.commit().await()
            }

            // Write questions & answer key BEFORE setting exam status = published so student listeners
            // triggered by exams/{examId} immediately find published == true questions.
            questions.chunked(200).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { q ->
                    val qRef = examRef.collection(FirestoreCollections.QUESTIONS).document(q.id)
                    batch.set(
                        qRef,
                        FirestorePayloadMapper.questionToMap(
                            q.copy(teacherId = cloudTeacherId),
                            existingQuestionCreatedAt[q.id]
                        )
                    )
                }
                batch.commit().await()
            }

            val keyRef = firestore.collection(FirestoreCollections.ANSWER_KEYS).document(exam.id)
            val existingKeySnap = runCatching { keyRef.get().await() }.getOrNull()
            val keyCreatedAt = if (existingKeySnap?.exists() == true) existingKeySnap.getTimestamp("createdAt") else null
            keyRef.set(FirestorePayloadMapper.answerKeyToMap(exam.id, cloudTeacherId, answerKeyMap, keyCreatedAt)).await()

            examRef.set(FirestorePayloadMapper.examToMap(cloudExam, examCreatedAt)).await()
            Log.d(TAG, "Pushed exam bundle id=${exam.id} status=${cloudExam.status} semester=${cloudExam.semester} questions=${questions.size}")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushExamBundle", "exams/${exam.id}"))
        }
    }

    suspend fun examExistsInCloud(examId: String): Boolean {
        if (_cloudUid.value == null) return false
        return runCatching {
            firestore.collection(FirestoreCollections.EXAMS).document(examId).get().await().exists()
        }.getOrDefault(false)
    }

    suspend fun pushExamStatus(examId: String, status: String, publishedFlag: Boolean): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        return try {
            val examRef = firestore.collection(FirestoreCollections.EXAMS).document(examId)
            val qSnaps = examRef.collection(FirestoreCollections.QUESTIONS).get().await()
            if (publishedFlag) {
                if (!qSnaps.isEmpty) {
                    qSnaps.documents.chunked(400).forEach { chunk ->
                        val batch = firestore.batch()
                        chunk.forEach { d ->
                            batch.update(
                                d.reference,
                                mapOf(
                                    "published" to true,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        batch.commit().await()
                    }
                }
                examRef.update(
                    mapOf(
                        "status" to status,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                examRef.update(
                    mapOf(
                        "status" to status,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                if (!qSnaps.isEmpty) {
                    qSnaps.documents.chunked(400).forEach { chunk ->
                        val batch = firestore.batch()
                        chunk.forEach { d ->
                            batch.update(
                                d.reference,
                                mapOf(
                                    "published" to false,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        batch.commit().await()
                    }
                }
            }
            Log.d(TAG, "Updated cloud exam status id=$examId status=$status publishedQuestions=${qSnaps.size()}")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushExamStatus", "exams/$examId"))
        }
    }

    /**
     * Full Cascade Exam Delete in Firestore:
     * Deletes Questions subcollection, Answer Key, Results, Rankings, Violations, Submissions, and Exam doc.
     */
    suspend fun deleteExamCloud(examId: String): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        return try {
            val refsToDelete = mutableListOf<DocumentReference>()
            val examRef = firestore.collection(FirestoreCollections.EXAMS).document(examId)

            val qSnaps = examRef.collection(FirestoreCollections.QUESTIONS).get().await()
            qSnaps.documents.forEach { refsToDelete.add(it.reference) }

            val keyRef = firestore.collection(FirestoreCollections.ANSWER_KEYS).document(examId)
            if (runCatching { keyRef.get().await().exists() }.getOrDefault(false)) {
                refsToDelete.add(keyRef)
            }

            listOf(
                FirestoreCollections.RESULTS,
                FirestoreCollections.RANKINGS,
                FirestoreCollections.VIOLATIONS,
                FirestoreCollections.SUBMISSIONS
            ).forEach { collectionName ->
                val snaps = firestore.collection(collectionName)
                    .whereEqualTo("examId", examId)
                    .get()
                    .await()
                snaps.documents.forEach { refsToDelete.add(it.reference) }
            }

            refsToDelete.add(examRef)

            refsToDelete.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { ref -> batch.delete(ref) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "deleteExamCloud", "exams/$examId"))
        }
    }

    /**
     * NEVER overwrites sub.studentId on updates. Preserves the original student owner and exact server startedAt.
     */
    suspend fun pushSubmission(sub: Submission, isCreate: Boolean): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        return try {
            val ref = firestore.collection(FirestoreCollections.SUBMISSIONS).document(sub.id)
            val existingSnap = runCatching { ref.get().await() }.getOrNull()
            val existsInCloud = existingSnap?.exists() == true

            if (isCreate && !existsInCloud) {
                val resolvedOwnerId = if (
                    sub.studentId.isBlank() ||
                    sub.studentId == "student_primary" ||
                    sub.studentId.startsWith("local_")
                ) {
                    uid
                } else {
                    sub.studentId
                }
                val createPayload = FirestorePayloadMapper.submissionToMap(
                    sub.copy(studentId = resolvedOwnerId),
                    isCreate = true
                )
                ref.set(createPayload).await()
            } else if (!existsInCloud) {
                // Offline-started attempt now syncing a status transition while online as the student owner
                val resolvedOwnerId = if (
                    sub.studentId.isBlank() ||
                    sub.studentId == "student_primary" ||
                    sub.studentId.startsWith("local_")
                ) {
                    uid
                } else {
                    sub.studentId
                }
                if (resolvedOwnerId == uid) {
                    val baseCreate = FirestorePayloadMapper.submissionToMap(
                        sub.copy(
                            studentId = resolvedOwnerId,
                            status = "in_progress",
                            violationCount = 0,
                            submittedAtMillis = null
                        ),
                        isCreate = true
                    )
                    ref.set(baseCreate).await()
                }
                val updatePayload = FirestorePayloadMapper.submissionToMap(
                    sub.copy(studentId = resolvedOwnerId),
                    isCreate = false
                )
                ref.set(updatePayload, SetOptions.merge()).await()
            } else {
                // Update existing submission: DO NOT alter studentId, examId, or startedAt
                val updatePayload = FirestorePayloadMapper.submissionToMap(
                    sub,
                    isCreate = false
                )
                ref.set(updatePayload, SetOptions.merge()).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushSubmission", "submissions/${sub.id}"))
        }
    }

    suspend fun pushSubmissionEvaluatedStatus(submissionId: String): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        return try {
            firestore.collection(FirestoreCollections.SUBMISSIONS)
                .document(submissionId)
                .set(FirestorePayloadMapper.submissionEvaluatedStatusMap(), SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushSubmissionEvaluatedStatus", "submissions/$submissionId"))
        }
    }

    suspend fun pushPendingResult(result: ExamResult): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        return try {
            val ref = firestore.collection(FirestoreCollections.RESULTS).document(result.id)
            val existingSnap = runCatching { ref.get().await() }.getOrNull()
            val ownerId = if (
                result.studentId.isBlank() ||
                result.studentId == "student_primary" ||
                result.studentId.startsWith("local_")
            ) {
                uid
            } else {
                result.studentId
            }
            val pendingDoc = result.copy(
                studentId = ownerId,
                status = "submitted",
                published = false,
                originalMarks = 0.0,
                finalMarks = 0.0,
                percentage = 0.0,
                rank = 0
            )
            if (existingSnap?.exists() == true) {
                ref.set(
                    FirestorePayloadMapper.resultToMap(pendingDoc, includeCreatedAt = false),
                    SetOptions.merge()
                ).await()
            } else {
                ref.set(
                    FirestorePayloadMapper.resultToMap(pendingDoc, includeCreatedAt = true)
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushPendingResult", "results/${result.id}"))
        }
    }

    suspend fun pushResultsAndRankings(results: List<ExamResult>): Result<Unit> {
        if (_cloudUid.value == null || results.isEmpty()) return Result.success(Unit)
        return try {
            val rankingEntries = ExamDomainHelpers.computeSubjectRankings(results)
            val rankingById = rankingEntries.associateBy { it.id }

            results.chunked(200).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { res ->
                    val resRef = firestore.collection(FirestoreCollections.RESULTS).document(res.id)
                    val existingSnap = runCatching { resRef.get().await() }.getOrNull()
                    if (existingSnap?.exists() == true) {
                        batch.set(
                            resRef,
                            FirestorePayloadMapper.resultToMap(res, includeCreatedAt = false),
                            SetOptions.merge()
                        )
                    } else {
                        batch.set(
                            resRef,
                            FirestorePayloadMapper.resultToMap(res, Timestamp(Date(res.createdAtMillis)), includeCreatedAt = true),
                            SetOptions.merge()
                        )
                    }
                    rankingById[res.id]?.let { rankEntry ->
                        val rankRef = firestore.collection(FirestoreCollections.RANKINGS).document(rankEntry.id)
                        batch.set(rankRef, FirestorePayloadMapper.rankingToMap(rankEntry), SetOptions.merge())
                    }
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushResultsAndRankings", "results/batch(${results.size})"))
        }
    }

    suspend fun pushViolation(v: ViolationRecord, isCreate: Boolean): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        return try {
            val ref = firestore.collection(FirestoreCollections.VIOLATIONS).document(v.id)
            val existingSnap = if (!isCreate) runCatching { ref.get().await() }.getOrNull() else null
            if (isCreate || existingSnap == null || !existingSnap.exists()) {
                val cloudViolation = if (
                    isCreate && (v.studentId.isBlank() || v.studentId == "student_primary" || v.studentId.startsWith("local_"))
                ) {
                    v.copy(studentId = uid)
                } else {
                    v
                }
                ref.set(
                    FirestorePayloadMapper.violationToMap(cloudViolation, createdAt = null, includeCreatedAt = true),
                    SetOptions.merge()
                ).await()
            } else {
                ref.set(
                    FirestorePayloadMapper.violationToMap(v, createdAt = null, includeCreatedAt = false),
                    SetOptions.merge()
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushViolation", "violations/${v.id}"))
        }
    }

    suspend fun pushReport(report: ExamReport): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        return try {
            firestore.collection(FirestoreCollections.REPORTS).document(report.id)
                .set(FirestorePayloadMapper.reportToMap(report.copy(createdBy = uid)))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushReport", "reports/${report.id}"))
        }
    }

    suspend fun pushSettings(settings: InstituteSettings): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        return try {
            firestore.collection(FirestoreCollections.SETTINGS).document("institute")
                .set(FirestorePayloadMapper.settingsToMap(settings), SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushSettings", "settings/institute"))
        }
    }

    suspend fun pushAssignUserRole(targetUser: UserProfile, newRole: UserRole, department: String): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        return try {
            val uid = targetUser.userId
            firestore.collection(FirestoreCollections.USERS).document(uid)
                .set(
                    mapOf(
                        "role" to newRole.wireValue,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()

            when (newRole) {
                UserRole.ADMIN -> {
                    firestore.collection(FirestoreCollections.ADMINS).document(uid).set(
                        mapOf(
                            "userId" to uid,
                            "email" to targetUser.email,
                            "fullName" to targetUser.displayName.ifBlank { "Administrator" },
                            "createdAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                    firestore.collection(FirestoreCollections.TEACHERS).document(uid).set(
                        mapOf(
                            "userId" to uid,
                            "fullName" to targetUser.displayName.ifBlank { "Administrator" },
                            "department" to department.ifBlank { "Administration" },
                            "email" to targetUser.email,
                            "approved" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }
                UserRole.TEACHER -> {
                    runCatching { firestore.collection(FirestoreCollections.ADMINS).document(uid).delete().await() }
                    val cleanEmail = targetUser.email.trim().lowercase()
                    if (cleanEmail.contains("@")) {
                        runCatching { firestore.collection(FirestoreCollections.ADMIN_INVITES).document(cleanEmail).delete().await() }
                    }
                    firestore.collection(FirestoreCollections.TEACHERS).document(uid).set(
                        mapOf(
                            "userId" to uid,
                            "fullName" to targetUser.displayName.ifBlank { "Faculty" },
                            "department" to department.ifBlank { "Academic Faculty" },
                            "email" to targetUser.email,
                            "approved" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }
                UserRole.STUDENT -> {
                    runCatching { firestore.collection(FirestoreCollections.ADMINS).document(uid).delete().await() }
                    val cleanEmail = targetUser.email.trim().lowercase()
                    if (cleanEmail.contains("@")) {
                        runCatching { firestore.collection(FirestoreCollections.ADMIN_INVITES).document(cleanEmail).delete().await() }
                    }
                    runCatching { firestore.collection(FirestoreCollections.TEACHERS).document(uid).delete().await() }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushAssignUserRole", "users/${targetUser.userId}"))
        }
    }

    suspend fun pushUserPhotoUrl(uid: String, role: UserRole, photoUrl: String): Result<Unit> {
        if (_cloudUid.value == null || photoUrl.isBlank() || photoUrl.startsWith("file://")) {
            return Result.success(Unit)
        }
        return try {
            val userRef = firestore.collection(FirestoreCollections.USERS).document(uid)
            val userSnap = runCatching { userRef.get().await() }.getOrNull()
            if (userSnap != null && userSnap.exists()) {
                userRef.update(mapOf("photoUrl" to photoUrl.take(1000), "updatedAt" to FieldValue.serverTimestamp())).await()
            }
            val studentRef = firestore.collection(FirestoreCollections.STUDENTS).document(uid)
            val studentSnap = runCatching { studentRef.get().await() }.getOrNull()
            if (studentSnap != null && studentSnap.exists()) {
                studentRef.update(mapOf("photoUrl" to photoUrl.take(1000), "updatedAt" to FieldValue.serverTimestamp())).await()
            }
            if (role == UserRole.TEACHER || role == UserRole.ADMIN) {
                val teacherRef = firestore.collection(FirestoreCollections.TEACHERS).document(uid)
                val teacherSnap = runCatching { teacherRef.get().await() }.getOrNull()
                if (teacherSnap != null && teacherSnap.exists()) {
                    teacherRef.update(mapOf("photoUrl" to photoUrl.take(1000), "updatedAt" to FieldValue.serverTimestamp())).await()
                }
            }
            if (role == UserRole.ADMIN) {
                val adminRef = firestore.collection(FirestoreCollections.ADMINS).document(uid)
                val adminSnap = runCatching { adminRef.get().await() }.getOrNull()
                if (adminSnap != null && adminSnap.exists()) {
                    adminRef.update(mapOf("photoUrl" to photoUrl.take(1000))).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushUserPhotoUrl", "users/$uid"))
        }
    }

    suspend fun inviteAdminByEmail(email: String, fullName: String): Result<Unit> {
        val inviterUid = _cloudUid.value ?: return Result.success(Unit)
        val normalized = email.trim().lowercase()
        return try {
            firestore.collection(FirestoreCollections.ADMIN_INVITES).document(normalized)
                .set(
                    mapOf(
                        "email" to normalized,
                        "fullName" to fullName.trim().ifBlank { normalized.substringBefore("@") }.take(100),
                        "invitedBy" to inviterUid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "inviteAdminByEmail", "admin_invites/$normalized"))
        }
    }

    suspend fun removeAdminInvite(email: String): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        val normalized = email.trim().lowercase()
        return try {
            firestore.collection(FirestoreCollections.ADMIN_INVITES).document(normalized).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "removeAdminInvite", "admin_invites/$normalized"))
        }
    }

    suspend fun pushQuestionBankItems(items: List<QuestionBankItem>): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        if (items.isEmpty()) return Result.success(Unit)
        return try {
            items.chunked(200).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { item ->
                    val cloudTeacherId = if (item.teacherId.isBlank() || item.teacherId == "local_teacher" || item.teacherId == "local_admin") {
                        uid
                    } else {
                        item.teacherId
                    }
                    val ref = firestore.collection(FirestoreCollections.QUESTION_BANK).document(item.id)
                    val existingSnap = runCatching { ref.get().await() }.getOrNull()
                    batch.set(
                        ref,
                        FirestorePayloadMapper.questionBankToMap(
                            item.copy(teacherId = cloudTeacherId),
                            includeCreatedAt = existingSnap?.exists() != true
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "pushQuestionBankItems", "question_bank(${items.size})"))
        }
    }

    suspend fun deleteQuestionBankItemCloud(itemId: String): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        return try {
            firestore.collection(FirestoreCollections.QUESTION_BANK).document(itemId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "deleteQuestionBankItemCloud", "question_bank/$itemId"))
        }
    }

    suspend fun deleteViolationCloud(violationId: String): Result<Unit> {
        if (_cloudUid.value == null) return Result.success(Unit)
        return try {
            firestore.collection(FirestoreCollections.VIOLATIONS).document(violationId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "deleteViolationCloud", "violations/$violationId"))
        }
    }

    suspend fun clearViolationsCloud(violationIds: List<String>): Result<Unit> {
        if (_cloudUid.value == null || violationIds.isEmpty()) return Result.success(Unit)
        return try {
            violationIds.chunked(200).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { vId ->
                    batch.delete(firestore.collection(FirestoreCollections.VIOLATIONS).document(vId))
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(recordError(e, "clearViolationsCloud", "violations(${violationIds.size})"))
        }
    }

    suspend fun getTranslationCacheEntry(cacheKey: String): String? {
        if (_cloudUid.value == null || cacheKey.isBlank()) return null
        return try {
            val snap = firestore.collection(FirestoreCollections.TRANSLATION_CACHE)
                .document(cacheKey)
                .get()
                .await()
            if (snap.exists()) {
                snap.getString("translatedText")?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Firestore translation_cache lookup skipped for $cacheKey: ${e.message}")
            null
        }
    }

    suspend fun pushTranslationCacheEntry(
        cacheKey: String,
        sourceLang: String,
        targetLang: String,
        sourceText: String,
        translatedText: String,
        engineUsed: String
    ): Result<Unit> {
        val uid = _cloudUid.value ?: return Result.success(Unit)
        val role = _cloudRole.value
        if (role != UserRole.ADMIN && role != UserRole.TEACHER) {
            return Result.success(Unit)
        }
        if (cacheKey.isBlank() || sourceText.isBlank() || translatedText.isBlank()) {
            return Result.success(Unit)
        }
        return try {
            val ref = firestore.collection(FirestoreCollections.TRANSLATION_CACHE).document(cacheKey)
            val existing = runCatching { ref.get().await() }.getOrNull()
            val payload = FirestorePayloadMapper.translationCacheToMap(
                cacheKey = cacheKey,
                sourceLang = sourceLang,
                targetLang = targetLang,
                sourceText = sourceText,
                translatedText = translatedText,
                engineUsed = engineUsed,
                createdBy = uid,
                includeCreatedAt = existing?.exists() != true
            )
            ref.set(payload, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Firestore translation_cache write skipped for $cacheKey: ${e.message}")
            Result.failure(e)
        }
    }
}
