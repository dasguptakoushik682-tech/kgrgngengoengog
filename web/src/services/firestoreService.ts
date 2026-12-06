import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
  type DocumentData,
  type Firestore,
  type Unsubscribe,
} from 'firebase/firestore';
import {
  deleteObject,
  getDownloadURL,
  ref as storageRef,
  uploadBytes,
  type FirebaseStorage,
} from 'firebase/storage';
import type { User } from 'firebase/auth';
import {
  BOOTSTRAPPED_ADMIN_EMAIL,
  FIREBASE_STORAGE_BUCKET,
} from '../firebase/config';
import type {
  AdminInvite,
  AdminProfile,
  AnswerKey,
  Exam,
  ExamLanguage,
  ExamQuestion,
  ExamReport,
  ExamResult,
  InstituteSettings,
  OverrideLogEntry,
  QuestionBankItem,
  QuestionDraft,
  RankingEntry,
  StorageCategoryFolder,
  StorageDiagnosticReport,
  StudentProfile,
  Submission,
  TeacherProfile,
  UserProfile,
  UserRole,
  ViolationRecord,
} from '../types/models';
import {
  computeExamRanks,
  computeSubjectRankings,
  displayExamTitle,
  draftToQuestion,
} from '../domain/examHelpers';
import { safeUuid } from '../domain/cryptoUtils';

export const COLLECTIONS = {
  USERS: 'users',
  STUDENTS: 'students',
  TEACHERS: 'teachers',
  ADMINS: 'admins',
  ADMIN_INVITES: 'admin_invites',
  EXAMS: 'exams',
  QUESTIONS: 'questions',
  ANSWER_KEYS: 'answer_keys',
  SUBMISSIONS: 'submissions',
  RESULTS: 'results',
  RANKINGS: 'rankings',
  VIOLATIONS: 'violations',
  REPORTS: 'reports',
  SETTINGS: 'settings',
  QUESTION_BANK: 'question_bank',
} as const;

function tsToMillis(val: unknown, fallback = Date.now()): number {
  if (val instanceof Timestamp) return val.toMillis();
  if (val && typeof val === 'object' && 'toMillis' in val && typeof (val as { toMillis: unknown }).toMillis === 'function') {
    return (val as { toMillis: () => number }).toMillis();
  }
  return fallback;
}

function makeId(prefix: string): string {
  return `${prefix}_${safeUuid().replace(/-/g, '').slice(0, 12)}`;
}

// --- MAPPERS FROM FIRESTORE ---

export function mapExamDoc(id: string, d: DocumentData): Exam {
  return {
    id,
    titleEn: String(d.titleEn ?? ''),
    titleBn: String(d.titleBn ?? ''),
    subject: String(d.subject ?? ''),
    semester: String(d.semester ?? ''),
    examDate: String(d.examDate ?? ''),
    durationMinutes: Number(d.durationMinutes ?? 30),
    passPercentage: Number(d.passPercentage ?? 40),
    status: (d.status as Exam['status']) || 'draft',
    teacherId: String(d.teacherId ?? ''),
    teacherName: String(d.teacherName ?? ''),
    questionCount: Number(d.questionCount ?? 0),
    totalMarks: Number(d.totalMarks ?? 0),
    allowEnglish: d.allowEnglish !== false,
    allowBengali: d.allowBengali !== false,
    instructionsEn: String(d.instructionsEn ?? ''),
    instructionsBn: String(d.instructionsBn ?? ''),
    createdAtMillis: tsToMillis(d.createdAt),
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

export function mapQuestionDoc(id: string, d: DocumentData): ExamQuestion {
  const rawOpts = Array.isArray(d.options) ? d.options : [];
  const options = (['A', 'B', 'C', 'D'] as const).map((key) => {
    const found = rawOpts.find((o: Record<string, unknown>) => o?.key === key) as
      | Record<string, unknown>
      | undefined;
    return {
      key,
      textEn: String(found?.textEn ?? ''),
      textBn: String(found?.textBn ?? ''),
    };
  });
  return {
    id,
    examId: String(d.examId ?? ''),
    teacherId: String(d.teacherId ?? ''),
    published: Boolean(d.published),
    orderIndex: Number(d.orderIndex ?? 0),
    questionEn: String(d.questionEn ?? ''),
    questionBn: String(d.questionBn ?? ''),
    marks: Math.max(1, Number(d.marks ?? 1)),
    options,
    createdAtMillis: tsToMillis(d.createdAt),
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

export function mapSubmissionDoc(id: string, d: DocumentData): Submission {
  const rawAnswers = (d.answers && typeof d.answers === 'object' ? d.answers : {}) as Record<string, unknown>;
  const answers: Record<string, string> = {};
  Object.entries(rawAnswers).forEach(([k, v]) => {
    if (typeof v === 'string') answers[k] = v;
  });
  return {
    id,
    examId: String(d.examId ?? ''),
    studentId: String(d.studentId ?? ''),
    studentName: String(d.studentName ?? ''),
    semester: String(d.semester ?? ''),
    language: d.language === 'bn' ? 'bn' : 'en',
    answers,
    status: (d.status as Submission['status']) || 'in_progress',
    violationCount: Number(d.violationCount ?? 0),
    startedAtMillis: tsToMillis(d.startedAt),
    submittedAtMillis: d.submittedAt ? tsToMillis(d.submittedAt) : null,
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

export function mapResultDoc(id: string, d: DocumentData): ExamResult {
  const rawLogs = Array.isArray(d.overrideLogs) ? d.overrideLogs : [];
  const overrideLogs: OverrideLogEntry[] = rawLogs.map((m: Record<string, unknown>) => ({
    originalMarks: Number(m.originalMarks ?? 0),
    updatedMarks: Number(m.updatedMarks ?? 0),
    delta: Number(m.delta ?? 0),
    mode: String(m.mode ?? ''),
    reason: String(m.reason ?? ''),
    adminName: String(m.adminName ?? ''),
    adminId: String(m.adminId ?? ''),
    timestampMillis: Number(m.timestampMillis ?? 0),
  }));
  return {
    id,
    examId: String(d.examId ?? ''),
    examTitle: String(d.examTitle ?? ''),
    subject: String(d.subject ?? ''),
    studentId: String(d.studentId ?? ''),
    studentName: String(d.studentName ?? ''),
    semester: String(d.semester ?? ''),
    totalQuestions: Number(d.totalQuestions ?? 0),
    correctCount: Number(d.correctCount ?? 0),
    incorrectCount: Number(d.incorrectCount ?? 0),
    originalMarks: Number(d.originalMarks ?? 0),
    finalMarks: Number(d.finalMarks ?? 0),
    totalMarks: Number(d.totalMarks ?? 0),
    percentage: Number(d.percentage ?? 0),
    rank: Number(d.rank ?? 0),
    status: (d.status as ExamResult['status']) || 'submitted',
    published: Boolean(d.published),
    overrideLogs,
    createdAtMillis: tsToMillis(d.createdAt),
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

export function mapRankingDoc(id: string, d: DocumentData): RankingEntry {
  return {
    id,
    examId: String(d.examId ?? ''),
    examTitle: String(d.examTitle ?? ''),
    subject: String(d.subject ?? ''),
    semester: String(d.semester ?? ''),
    studentId: String(d.studentId ?? ''),
    studentName: String(d.studentName ?? ''),
    finalMarks: Number(d.finalMarks ?? 0),
    totalMarks: Number(d.totalMarks ?? 0),
    percentage: Number(d.percentage ?? 0),
    examRank: Number(d.examRank ?? 0),
    subjectRank: Number(d.subjectRank ?? 0),
    published: Boolean(d.published),
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

export function mapViolationDoc(id: string, d: DocumentData): ViolationRecord {
  return {
    id,
    examId: String(d.examId ?? ''),
    examTitle: String(d.examTitle ?? ''),
    submissionId: String(d.submissionId ?? ''),
    studentId: String(d.studentId ?? ''),
    studentName: String(d.studentName ?? ''),
    semester: String(d.semester ?? ''),
    violationType: (d.violationType as ViolationRecord['violationType']) || 'APP_SWITCH',
    status: (d.status as ViolationRecord['status']) || 'locked',
    createdAtMillis: tsToMillis(d.createdAt),
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

export function mapReportDoc(id: string, d: DocumentData): ExamReport {
  return {
    id,
    reportType: (d.reportType as ExamReport['reportType']) || 'exam',
    title: String(d.title ?? ''),
    examId: String(d.examId ?? ''),
    semester: String(d.semester ?? ''),
    summaryText: String(d.summaryText ?? ''),
    totalParticipants: Number(d.totalParticipants ?? 0),
    averagePercentage: Number(d.averagePercentage ?? 0),
    highestMarks: Number(d.highestMarks ?? 0),
    createdBy: String(d.createdBy ?? ''),
    createdAtMillis: tsToMillis(d.createdAt),
  };
}

export function mapQuestionBankDoc(id: string, d: DocumentData): QuestionBankItem {
  const c = String(d.correctOption ?? '');
  return {
    id,
    teacherId: String(d.teacherId ?? ''),
    subject: String(d.subject ?? ''),
    semester: String(d.semester ?? ''),
    setName: String(d.setName ?? 'General Bank'),
    questionEn: String(d.questionEn ?? ''),
    questionBn: String(d.questionBn ?? ''),
    optionAEn: String(d.optionAEn ?? ''),
    optionABn: String(d.optionABn ?? ''),
    optionBEn: String(d.optionBEn ?? ''),
    optionBBn: String(d.optionBBn ?? ''),
    optionCEn: String(d.optionCEn ?? ''),
    optionCBn: String(d.optionCBn ?? ''),
    optionDEn: String(d.optionDEn ?? ''),
    optionDBn: String(d.optionDBn ?? ''),
    correctOption: ['A', 'B', 'C', 'D'].includes(c) ? (c as QuestionBankItem['correctOption']) : '',
    marks: Math.max(1, Number(d.marks ?? 1)),
    createdAtMillis: tsToMillis(d.createdAt),
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

// --- ROLE BOOTSTRAPPING ---

export async function resolveAndBootstrapUserRole(
  db: Firestore,
  user: User
): Promise<UserRole> {
  const email = user.email ?? '';
  const normalizedEmail = email.trim().toLowerCase();
  const displayName =
    user.displayName?.trim() || email.split('@')[0] || 'Scholar';
  const fallbackPhotoUrl = (user.photoURL ?? '').trim().slice(0, 1000);
  const isBootstrapAdmin =
    normalizedEmail === BOOTSTRAPPED_ADMIN_EMAIL.toLowerCase() &&
    user.emailVerified;

  const inviteSnap =
    normalizedEmail && user.emailVerified
      ? await getDoc(doc(db, COLLECTIONS.ADMIN_INVITES, normalizedEmail)).catch(() => null)
      : null;
  const isInvitedAdmin = Boolean(inviteSnap?.exists());

  const adminSnap = await getDoc(doc(db, COLLECTIONS.ADMINS, user.uid)).catch(() => null);
  if (isBootstrapAdmin || isInvitedAdmin || adminSnap?.exists()) {
    if (!adminSnap?.exists()) {
      const adminPayload: Record<string, unknown> = {
        userId: user.uid,
        email: email.slice(0, 200),
        fullName: displayName.slice(0, 100),
        createdAt: serverTimestamp(),
      };
      if (fallbackPhotoUrl) {
        adminPayload.photoUrl = fallbackPhotoUrl;
      }
      await setDoc(doc(db, COLLECTIONS.ADMINS, user.uid), adminPayload).catch(() => undefined);
    }
    const teacherSnap = await getDoc(doc(db, COLLECTIONS.TEACHERS, user.uid)).catch(() => null);
    if (!teacherSnap?.exists()) {
      const teacherPayload: Record<string, unknown> = {
        userId: user.uid,
        fullName: displayName.slice(0, 100),
        department: 'Administration',
        email: email.slice(0, 200),
        approved: true,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      };
      if (fallbackPhotoUrl) {
        teacherPayload.photoUrl = fallbackPhotoUrl;
      }
      await setDoc(doc(db, COLLECTIONS.TEACHERS, user.uid), teacherPayload).catch(() => undefined);
    }
    await upsertUserDoc(db, user.uid, email, displayName, 'admin', fallbackPhotoUrl);
    return 'admin';
  }

  const teacherSnap = await getDoc(doc(db, COLLECTIONS.TEACHERS, user.uid)).catch(() => null);
  if (teacherSnap?.exists() && teacherSnap.data().approved !== false) {
    return 'teacher';
  }

  await upsertUserDoc(db, user.uid, email, displayName, 'student', fallbackPhotoUrl);
  return 'student';
}

async function upsertUserDoc(
  db: Firestore,
  uid: string,
  email: string,
  displayName: string,
  role: UserRole,
  fallbackPhotoUrl: string = ''
): Promise<void> {
  const ref = doc(db, COLLECTIONS.USERS, uid);
  const existing = await getDoc(ref).catch(() => null);
  const safeName = displayName.trim().slice(0, 100) || 'Scholar';
  if (!existing || !existing.exists()) {
    const payload: Record<string, unknown> = {
      userId: uid,
      email: email.slice(0, 200),
      displayName: safeName,
      role,
      preferredLanguage: 'en',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    };
    if (fallbackPhotoUrl) {
      payload.photoUrl = fallbackPhotoUrl.slice(0, 1000);
    }
    await setDoc(ref, payload);
  } else {
    const existingData = existing.data();
    const shouldPromoteAdmin = role === 'admin' && existingData.role !== 'admin';
    const updatePayload: Record<string, unknown> = {
      displayName: safeName,
      updatedAt: serverTimestamp(),
    };
    if (!existingData.photoUrl && fallbackPhotoUrl) {
      updatePayload.photoUrl = fallbackPhotoUrl.slice(0, 1000);
    }
    if (shouldPromoteAdmin) {
      updatePayload.role = 'admin';
    }
    await updateDoc(ref, updatePayload).catch(() => undefined);
  }
}

// --- LIVE LISTENERS ---

export interface PortalSubscriptionsCallbacks {
  onSettings: (settings: InstituteSettings) => void;
  onExams: (exams: Exam[]) => void;
  onSubmissions: (subs: Submission[]) => void;
  onResults: (results: ExamResult[]) => void;
  onRankings: (rankings: RankingEntry[]) => void;
  onViolations: (violations: ViolationRecord[]) => void;
  onStudents: (students: StudentProfile[]) => void;
  onReports: (reports: ExamReport[]) => void;
  onQuestionBank: (items: QuestionBankItem[]) => void;
  onUsers: (users: UserProfile[]) => void;
  onTeachers: (teachers: TeacherProfile[]) => void;
  onAdmins: (admins: AdminProfile[]) => void;
  onAdminInvites?: (invites: AdminInvite[]) => void;
  onMyUserProfile?: (profile: UserProfile | null) => void;
  onMyStudentProfile: (student: StudentProfile | null) => void;
  onError: (msg: string) => void;
}

export function subscribePortalCollections(
  db: Firestore,
  uid: string,
  role: UserRole,
  cb: PortalSubscriptionsCallbacks
): () => void {
  const unsubs: Unsubscribe[] = [];
  const handleErr = (label: string) => (err: Error) => {
    cb.onError(`Sync Warning (${label}): ${err.message}`);
  };

  // 1. Institute settings
  unsubs.push(
    onSnapshot(
      doc(db, COLLECTIONS.SETTINGS, 'institute'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          cb.onSettings({
            id: 'institute',
            instituteName: String(d.instituteName ?? 'Vidyasagar Institute'),
            defaultDurationMinutes: Number(d.defaultDurationMinutes ?? 30),
            allowEnglish: d.allowEnglish !== false,
            allowBengali: d.allowBengali !== false,
            autoTranslateBilingual: d.autoTranslateBilingual !== false,
            preferredLanguage: d.preferredLanguage === 'bn' ? 'bn' : 'en',
            antiCheatStrictMode: d.antiCheatStrictMode !== false,
            autoLockOnSwitch: d.autoLockOnSwitch !== false,
            passPercentage: Number(d.passPercentage ?? 40),
            updatedAtMillis: tsToMillis(d.updatedAt),
          });
        }
      },
      handleErr('settings')
    )
  );

  // 1b. Own user profile (live photoUrl & role sync)
  if (cb.onMyUserProfile) {
    unsubs.push(
      onSnapshot(
        doc(db, COLLECTIONS.USERS, uid),
        (snap) => {
          if (!snap.exists()) {
            cb.onMyUserProfile?.(null);
          } else {
            const d = snap.data();
            cb.onMyUserProfile?.({
              userId: String(d.userId ?? snap.id),
              email: String(d.email ?? ''),
              displayName: String(d.displayName ?? ''),
              role: (d.role as UserRole) || 'student',
              preferredLanguage: d.preferredLanguage === 'bn' ? 'bn' : 'en',
              photoUrl: typeof d.photoUrl === 'string' ? d.photoUrl : '',
              createdAtMillis: tsToMillis(d.createdAt),
              updatedAtMillis: tsToMillis(d.updatedAt),
            });
          }
        },
        handleErr('my_user_profile')
      )
    );
  }

  // 2. Own student profile (especially for students)
  unsubs.push(
    onSnapshot(
      doc(db, COLLECTIONS.STUDENTS, uid),
      (snap) => {
        if (!snap.exists()) {
          cb.onMyStudentProfile(null);
        } else {
          const d = snap.data();
          cb.onMyStudentProfile({
            userId: String(d.userId ?? snap.id),
            fullName: String(d.fullName ?? ''),
            semester: String(d.semester ?? ''),
            rollNumber: String(d.rollNumber ?? ''),
            email: String(d.email ?? ''),
            photoUrl: typeof d.photoUrl === 'string' ? d.photoUrl : '',
            createdAtMillis: tsToMillis(d.createdAt),
            updatedAtMillis: tsToMillis(d.updatedAt),
          });
        }
      },
      handleErr('my_student_profile')
    )
  );

  // 3. Exams (scoped per role rules)
  const examsQ =
    role === 'admin'
      ? collection(db, COLLECTIONS.EXAMS)
      : role === 'teacher'
      ? query(collection(db, COLLECTIONS.EXAMS), where('teacherId', '==', uid))
      : query(collection(db, COLLECTIONS.EXAMS), where('status', 'in', ['published', 'locked']));
  unsubs.push(
    onSnapshot(
      examsQ,
      (snap) => {
        const list = snap.docs
          .map((d) => mapExamDoc(d.id, d.data()))
          .sort((a, b) => b.updatedAtMillis - a.updatedAtMillis);
        cb.onExams(list);
      },
      handleErr('exams')
    )
  );

  // 4. Submissions
  const subsQ =
    role === 'student'
      ? query(collection(db, COLLECTIONS.SUBMISSIONS), where('studentId', '==', uid))
      : collection(db, COLLECTIONS.SUBMISSIONS);
  unsubs.push(
    onSnapshot(
      subsQ,
      (snap) => {
        cb.onSubmissions(
          snap.docs
            .map((d) => mapSubmissionDoc(d.id, d.data()))
            .sort((a, b) => b.updatedAtMillis - a.updatedAtMillis)
        );
      },
      handleErr('submissions')
    )
  );

  // 5. Results (Students strictly read only their own results)
  const resQ =
    role === 'student'
      ? query(collection(db, COLLECTIONS.RESULTS), where('studentId', '==', uid))
      : collection(db, COLLECTIONS.RESULTS);
  unsubs.push(
    onSnapshot(
      resQ,
      (snap) => {
        cb.onResults(
          snap.docs
            .map((d) => mapResultDoc(d.id, d.data()))
            .sort((a, b) => b.updatedAtMillis - a.updatedAtMillis)
        );
      },
      handleErr('results')
    )
  );

  // 6. Rankings (Students read all published merit rankings; unpublished rankings remain staff-only)
  const rankQ =
    role === 'student'
      ? query(collection(db, COLLECTIONS.RANKINGS), where('published', '==', true))
      : collection(db, COLLECTIONS.RANKINGS);
  unsubs.push(
    onSnapshot(
      rankQ,
      (snap) => {
        cb.onRankings(
          snap.docs
            .map((d) => mapRankingDoc(d.id, d.data()))
            .sort((a, b) => a.examRank - b.examRank || b.finalMarks - a.finalMarks)
        );
      },
      handleErr('rankings')
    )
  );

  // 7. Violations
  const violQ =
    role === 'student'
      ? query(collection(db, COLLECTIONS.VIOLATIONS), where('studentId', '==', uid))
      : collection(db, COLLECTIONS.VIOLATIONS);
  unsubs.push(
    onSnapshot(
      violQ,
      (snap) => {
        cb.onViolations(
          snap.docs
            .map((d) => mapViolationDoc(d.id, d.data()))
            .sort((a, b) => b.updatedAtMillis - a.updatedAtMillis)
        );
      },
      handleErr('violations')
    )
  );

  // 8. Staff-only collections (Students, Reports, Question Bank)
  if (role !== 'student') {
    unsubs.push(
      onSnapshot(
        collection(db, COLLECTIONS.STUDENTS),
        (snap) => {
          cb.onStudents(
            snap.docs.map((docSnap) => {
              const d = docSnap.data();
              return {
                userId: String(d.userId ?? docSnap.id),
                fullName: String(d.fullName ?? ''),
                semester: String(d.semester ?? ''),
                rollNumber: String(d.rollNumber ?? ''),
                email: String(d.email ?? ''),
                photoUrl: typeof d.photoUrl === 'string' ? d.photoUrl : '',
                createdAtMillis: tsToMillis(d.createdAt),
                updatedAtMillis: tsToMillis(d.updatedAt),
              };
            })
          );
        },
        handleErr('students')
      )
    );

    unsubs.push(
      onSnapshot(
        collection(db, COLLECTIONS.REPORTS),
        (snap) => {
          cb.onReports(
            snap.docs
              .map((d) => mapReportDoc(d.id, d.data()))
              .sort((a, b) => b.createdAtMillis - a.createdAtMillis)
          );
        },
        handleErr('reports')
      )
    );

    unsubs.push(
      onSnapshot(
        collection(db, COLLECTIONS.QUESTION_BANK),
        (snap) => {
          cb.onQuestionBank(
            snap.docs
              .map((d) => mapQuestionBankDoc(d.id, d.data()))
              .sort((a, b) => b.updatedAtMillis - a.updatedAtMillis)
          );
        },
        handleErr('question_bank')
      )
    );
  }

  // 9. Admin-only collections (Users, Teachers, Admins, Admin Invites)
  if (role === 'admin') {
    unsubs.push(
      onSnapshot(
        collection(db, COLLECTIONS.USERS),
        (snap) => {
          cb.onUsers(
            snap.docs.map((docSnap) => {
              const d = docSnap.data();
              return {
                userId: String(d.userId ?? docSnap.id),
                email: String(d.email ?? ''),
                displayName: String(d.displayName ?? ''),
                role: (d.role as UserRole) || 'student',
                preferredLanguage: d.preferredLanguage === 'bn' ? 'bn' : 'en',
                photoUrl: typeof d.photoUrl === 'string' ? d.photoUrl : '',
                createdAtMillis: tsToMillis(d.createdAt),
                updatedAtMillis: tsToMillis(d.updatedAt),
              };
            })
          );
        },
        handleErr('users')
      )
    );

    unsubs.push(
      onSnapshot(
        collection(db, COLLECTIONS.TEACHERS),
        (snap) => {
          cb.onTeachers(
            snap.docs.map((docSnap) => {
              const d = docSnap.data();
              return {
                userId: String(d.userId ?? docSnap.id),
                fullName: String(d.fullName ?? ''),
                department: String(d.department ?? ''),
                email: String(d.email ?? ''),
                approved: d.approved !== false,
                photoUrl: typeof d.photoUrl === 'string' ? d.photoUrl : '',
                createdAtMillis: tsToMillis(d.createdAt),
                updatedAtMillis: tsToMillis(d.updatedAt),
              };
            })
          );
        },
        handleErr('teachers')
      )
    );

    unsubs.push(
      onSnapshot(
        collection(db, COLLECTIONS.ADMINS),
        (snap) => {
          cb.onAdmins(
            snap.docs.map((docSnap) => {
              const d = docSnap.data();
              return {
                userId: String(d.userId ?? docSnap.id),
                email: String(d.email ?? ''),
                fullName: String(d.fullName ?? ''),
                photoUrl: typeof d.photoUrl === 'string' ? d.photoUrl : '',
                createdAtMillis: tsToMillis(d.createdAt),
              };
            })
          );
        },
        handleErr('admins')
      )
    );

    if (cb.onAdminInvites) {
      unsubs.push(
        onSnapshot(
          collection(db, COLLECTIONS.ADMIN_INVITES),
          (snap) => {
            cb.onAdminInvites?.(
              snap.docs
                .map((docSnap) => {
                  const d = docSnap.data();
                  return {
                    email: String(d.email ?? docSnap.id),
                    fullName: String(d.fullName ?? ''),
                    invitedBy: String(d.invitedBy ?? ''),
                    createdAtMillis: tsToMillis(d.createdAt),
                  };
                })
                .sort((a, b) => b.createdAtMillis - a.createdAtMillis)
            );
          },
          handleErr('admin_invites')
        )
      );
    }
  }

  return () => {
    unsubs.forEach((fn) => fn());
  };
}

// --- EXAM QUESTIONS & ANSWER KEY LOADERS ---

export async function fetchQuestionsForExam(
  db: Firestore,
  examId: string,
  role: UserRole
): Promise<ExamQuestion[]> {
  const qCol = collection(db, COLLECTIONS.EXAMS, examId, COLLECTIONS.QUESTIONS);
  const q = role === 'student' ? query(qCol, where('published', '==', true)) : qCol;
  const snap = await getDocs(q);
  return snap.docs
    .map((d) => mapQuestionDoc(d.id, d.data()))
    .sort((a, b) => a.orderIndex - b.orderIndex);
}

export async function fetchAnswerKeyForExam(
  db: Firestore,
  examId: string
): Promise<AnswerKey | null> {
  const snap = await getDoc(doc(db, COLLECTIONS.ANSWER_KEYS, examId));
  if (!snap.exists()) return null;
  const d = snap.data();
  const raw = (d.answers && typeof d.answers === 'object' ? d.answers : {}) as Record<string, unknown>;
  const answers: Record<string, string> = {};
  Object.entries(raw).forEach(([k, v]) => {
    if (typeof v === 'string') answers[k] = v;
  });
  return {
    examId: String(d.examId ?? examId),
    teacherId: String(d.teacherId ?? ''),
    answers,
    createdAtMillis: tsToMillis(d.createdAt),
    updatedAtMillis: tsToMillis(d.updatedAt),
  };
}

// --- EXAM AUTHORING & MANAGEMENT ---

export async function saveExamBundle(
  db: Firestore,
  params: {
    examId?: string;
    teacherId: string;
    teacherName: string;
    titleEn: string;
    titleBn: string;
    subject: string;
    semester: string;
    examDate: string;
    durationMinutes: number;
    passPercentage: number;
    status: 'draft' | 'published' | 'locked';
    allowEnglish: boolean;
    allowBengali: boolean;
    instructionsEn: string;
    instructionsBn: string;
    drafts: QuestionDraft[];
  }
): Promise<string> {
  const examId = params.examId?.trim() || makeId('exam');
  const examRef = doc(db, COLLECTIONS.EXAMS, examId);
  const existingExamSnap = await getDoc(examRef).catch(() => null);
  const existingCreatedAt = existingExamSnap?.exists()
    ? existingExamSnap.data().createdAt
    : null;
  const ownerTeacherId =
    existingExamSnap?.exists() && existingExamSnap.data().teacherId
      ? String(existingExamSnap.data().teacherId)
      : params.teacherId;

  const totalMarks = params.drafts.reduce((sum, d) => sum + Math.max(1, d.marks || 1), 0);
  const publishedFlag = params.status === 'published' || params.status === 'locked';

  const rawTitleEn = params.titleEn.trim().slice(0, 200);
  const rawTitleBn = params.titleBn.trim().slice(0, 300);

  const examPayload: Record<string, unknown> = {
    titleEn: !rawTitleEn && !rawTitleBn ? 'Exam' : rawTitleEn,
    titleBn: rawTitleBn,
    subject: params.subject.trim().slice(0, 120) || 'General',
    semester: params.semester.trim().slice(0, 40) || 'Semester 1',
    examDate: params.examDate.trim().slice(0, 40) || new Date().toISOString().slice(0, 10),
    durationMinutes: Math.min(600, Math.max(1, Math.round(params.durationMinutes))),
    passPercentage: Math.min(100, Math.max(0, Math.round(params.passPercentage))),
    status: params.status,
    teacherId: ownerTeacherId,
    teacherName: params.teacherName.trim().slice(0, 100) || 'Faculty',
    questionCount: Math.min(200, params.drafts.length),
    totalMarks: Math.min(2000, totalMarks),
    allowEnglish: params.allowEnglish,
    allowBengali: params.allowBengali,
    createdAt: existingCreatedAt ?? serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (params.instructionsEn.trim()) {
    examPayload.instructionsEn = params.instructionsEn.trim().slice(0, 2000);
  }
  if (params.instructionsBn.trim()) {
    examPayload.instructionsBn = params.instructionsBn.trim().slice(0, 3000);
  }

  // Fetch existing questions first to preserve per-question createdAt & remove stale docs
  const existingQs = await getDocs(collection(db, COLLECTIONS.EXAMS, examId, COLLECTIONS.QUESTIONS));
  const existingQCreatedAt = new Map<string, unknown>();
  existingQs.docs.forEach((docSnap) => {
    existingQCreatedAt.set(docSnap.id, docSnap.data().createdAt);
  });
  const newIds = new Set(params.drafts.map((d) => d.id));
  const staleDocs = existingQs.docs.filter((docSnap) => !newIds.has(docSnap.id));
  for (let i = 0; i < staleDocs.length; i += 400) {
    const batch = writeBatch(db);
    staleDocs.slice(i, i + 400).forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }

  const answerKeyMap: Record<string, string> = {};
  const questions = params.drafts.map((d, idx) => {
    if (d.correctOption) answerKeyMap[d.id] = d.correctOption;
    return draftToQuestion(d, examId, ownerTeacherId, idx, publishedFlag);
  });

  // Write questions & answer key BEFORE setting exam status = published so student snapshot listeners
  // triggered by exams/{examId} immediately find published == true questions.
  for (let i = 0; i < questions.length; i += 200) {
    const batch = writeBatch(db);
    questions.slice(i, i + 200).forEach((q) => {
      const qRef = doc(db, COLLECTIONS.EXAMS, examId, COLLECTIONS.QUESTIONS, q.id);
      batch.set(qRef, {
        examId: q.examId,
        teacherId: q.teacherId,
        published: q.published,
        orderIndex: q.orderIndex,
        questionEn: q.questionEn,
        questionBn: q.questionBn,
        marks: q.marks,
        options: q.options,
        createdAt: existingQCreatedAt.get(q.id) ?? serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    });
    await batch.commit();
  }

  const keyRef = doc(db, COLLECTIONS.ANSWER_KEYS, examId);
  const existingKeySnap = await getDoc(keyRef).catch(() => null);
  await setDoc(keyRef, {
    examId,
    teacherId: ownerTeacherId,
    answers: answerKeyMap,
    createdAt: existingKeySnap?.exists() ? existingKeySnap.data().createdAt : serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  await setDoc(examRef, examPayload);

  return examId;
}

export async function updateExamStatus(
  db: Firestore,
  examId: string,
  status: 'draft' | 'published' | 'locked'
): Promise<void> {
  const publishedFlag = status === 'published' || status === 'locked';
  const qSnaps = await getDocs(collection(db, COLLECTIONS.EXAMS, examId, COLLECTIONS.QUESTIONS));
  if (publishedFlag) {
    for (let i = 0; i < qSnaps.docs.length; i += 400) {
      const batch = writeBatch(db);
      qSnaps.docs.slice(i, i + 400).forEach((d) => {
        batch.update(d.ref, {
          published: true,
          updatedAt: serverTimestamp(),
        });
      });
      await batch.commit();
    }
    await updateDoc(doc(db, COLLECTIONS.EXAMS, examId), {
      status,
      updatedAt: serverTimestamp(),
    });
  } else {
    await updateDoc(doc(db, COLLECTIONS.EXAMS, examId), {
      status,
      updatedAt: serverTimestamp(),
    });
    for (let i = 0; i < qSnaps.docs.length; i += 400) {
      const batch = writeBatch(db);
      qSnaps.docs.slice(i, i + 400).forEach((d) => {
        batch.update(d.ref, {
          published: false,
          updatedAt: serverTimestamp(),
        });
      });
      await batch.commit();
    }
  }
}

export async function cascadeDeleteExam(db: Firestore, examId: string): Promise<void> {
  const refs = [];
  const qSnaps = await getDocs(collection(db, COLLECTIONS.EXAMS, examId, COLLECTIONS.QUESTIONS));
  qSnaps.docs.forEach((d) => refs.push(d.ref));

  const keyRef = doc(db, COLLECTIONS.ANSWER_KEYS, examId);
  if ((await getDoc(keyRef)).exists()) refs.push(keyRef);

  for (const col of [
    COLLECTIONS.RESULTS,
    COLLECTIONS.RANKINGS,
    COLLECTIONS.VIOLATIONS,
    COLLECTIONS.SUBMISSIONS,
  ]) {
    const snaps = await getDocs(query(collection(db, col), where('examId', '==', examId)));
    snaps.docs.forEach((d) => refs.push(d.ref));
  }

  refs.push(doc(db, COLLECTIONS.EXAMS, examId));

  for (let i = 0; i < refs.length; i += 400) {
    const batch = writeBatch(db);
    refs.slice(i, i + 400).forEach((r) => batch.delete(r));
    await batch.commit();
  }
}

// --- QUESTION BANK CRUD ---

export async function saveQuestionBankItem(
  db: Firestore,
  item: Omit<QuestionBankItem, 'id' | 'createdAtMillis' | 'updatedAtMillis'> & { id?: string }
): Promise<void> {
  const id = item.id?.trim() || makeId('qb');
  const ref = doc(db, COLLECTIONS.QUESTION_BANK, id);
  const snap = await getDoc(ref).catch(() => null);
  const safeQEn = item.questionEn.trim().slice(0, 2000);
  const safeQBn = item.questionBn.trim().slice(0, 3000);
  await setDoc(ref, {
    teacherId: item.teacherId,
    subject: item.subject.trim().slice(0, 120) || 'General Studies',
    semester: item.semester.trim().slice(0, 40) || 'Semester 1',
    setName: item.setName.trim().slice(0, 120) || 'General Bank',
    questionEn: !safeQEn && !safeQBn ? 'Question' : safeQEn,
    questionBn: safeQBn,
    optionAEn: item.optionAEn.trim().slice(0, 1000),
    optionABn: item.optionABn.trim().slice(0, 1500),
    optionBEn: item.optionBEn.trim().slice(0, 1000),
    optionBBn: item.optionBBn.trim().slice(0, 1500),
    optionCEn: item.optionCEn.trim().slice(0, 1000),
    optionCBn: item.optionCBn.trim().slice(0, 1500),
    optionDEn: item.optionDEn.trim().slice(0, 1000),
    optionDBn: item.optionDBn.trim().slice(0, 1500),
    correctOption: ['A', 'B', 'C', 'D'].includes(item.correctOption) ? item.correctOption : '',
    marks: Math.min(100, Math.max(1, item.marks || 1)),
    createdAt: snap?.exists() ? snap.data().createdAt : serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
}

export async function deleteQuestionBankItem(db: Firestore, id: string): Promise<void> {
  await deleteDoc(doc(db, COLLECTIONS.QUESTION_BANK, id));
}

// --- STUDENT REGISTRATION & EXAM TAKING ---

export async function saveStudentProfile(
  db: Firestore,
  params: {
    userId: string;
    fullName: string;
    semester: string;
    rollNumber: string;
    email: string;
    photoUrl?: string;
  }
): Promise<void> {
  const ref = doc(db, COLLECTIONS.STUDENTS, params.userId);
  const existing = await getDoc(ref).catch(() => null);
  const existingEmail =
    existing?.exists() && typeof existing.data().email === 'string'
      ? existing.data().email.trim()
      : '';
  const existingPhoto =
    existing?.exists() && typeof existing.data().photoUrl === 'string'
      ? existing.data().photoUrl.trim()
      : '';
  const resolvedEmail = existingEmail || params.email.trim().slice(0, 200);
  const resolvedPhoto = (params.photoUrl ?? existingPhoto).trim().slice(0, 1000);
  const payload: Record<string, unknown> = {
    userId: params.userId,
    fullName: params.fullName.trim().slice(0, 100) || 'Student',
    semester: params.semester.trim().slice(0, 40) || 'Class X',
    email: resolvedEmail,
    createdAt: existing?.exists() ? existing.data().createdAt : serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (params.rollNumber.trim()) {
    payload.rollNumber = params.rollNumber.trim().slice(0, 40);
  }
  if (resolvedPhoto) {
    payload.photoUrl = resolvedPhoto;
  }
  await setDoc(ref, payload);
}

export async function startOrResumeSubmission(
  db: Firestore,
  params: {
    exam: Exam;
    studentId: string;
    studentName: string;
    semester: string;
    language: ExamLanguage;
  }
): Promise<Submission> {
  const existingQ = query(
    collection(db, COLLECTIONS.SUBMISSIONS),
    where('examId', '==', params.exam.id),
    where('studentId', '==', params.studentId)
  );
  const existingSnap = await getDocs(existingQ);
  if (!existingSnap.empty) {
    const docSnap = existingSnap.docs[0];
    return mapSubmissionDoc(docSnap.id, docSnap.data());
  }

  const subId = `${params.exam.id}_${params.studentId}`.replace(/[^A-Za-z0-9_-]/g, '_').slice(0, 120);
  await setDoc(doc(db, COLLECTIONS.SUBMISSIONS, subId), {
    examId: params.exam.id,
    studentId: params.studentId,
    studentName: params.studentName.trim().slice(0, 100) || 'Student',
    semester: params.semester.trim().slice(0, 40) || 'Semester 1',
    language: params.language,
    answers: {},
    status: 'in_progress',
    violationCount: 0,
    startedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  const created = await getDoc(doc(db, COLLECTIONS.SUBMISSIONS, subId));
  return mapSubmissionDoc(subId, created.data() ?? {});
}

export async function saveSubmissionProgress(
  db: Firestore,
  submissionId: string,
  answers: Record<string, string>,
  language: ExamLanguage
): Promise<void> {
  await updateDoc(doc(db, COLLECTIONS.SUBMISSIONS, submissionId), {
    answers,
    language,
    updatedAt: serverTimestamp(),
  });
}

export async function submitStudentExam(
  db: Firestore,
  params: {
    exam: Exam;
    submission: Submission;
    answers: Record<string, string>;
    language: ExamLanguage;
    studentName: string;
    semester: string;
    role: UserRole;
  }
): Promise<{ evaluated: boolean }> {
  await updateDoc(doc(db, COLLECTIONS.SUBMISSIONS, params.submission.id), {
    answers: params.answers,
    language: params.language,
    status: 'submitted',
    submittedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  const resRef = doc(db, COLLECTIONS.RESULTS, params.submission.id);
  const existingRes = await getDoc(resRef).catch(() => null);
  if (!existingRes?.exists()) {
    await setDoc(resRef, {
      examId: params.exam.id,
      examTitle: displayExamTitle(params.exam, params.language).slice(0, 200),
      subject: params.exam.subject.slice(0, 120) || 'Subject',
      studentId: params.submission.studentId,
      studentName: params.studentName.trim().slice(0, 100) || 'Student',
      semester: params.semester.trim().slice(0, 40) || 'Semester 1',
      totalQuestions: params.exam.questionCount,
      correctCount: 0,
      incorrectCount: 0,
      originalMarks: 0,
      finalMarks: 0,
      totalMarks: params.exam.totalMarks,
      percentage: 0,
      rank: 0,
      status: 'submitted',
      published: false,
      overrideLogs: [],
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }

  // Staff preview can evaluate immediately; students remain "Submitted - Awaiting Evaluation"
  if (params.role !== 'student') {
    const count = await evaluateSubmissionsForExam(db, params.exam.id);
    return { evaluated: count > 0 };
  }
  return { evaluated: false };
}

export async function recordAntiCheatViolation(
  db: Firestore,
  params: {
    exam: Exam;
    submission: Submission;
    violationType: ViolationRecord['violationType'];
  }
): Promise<void> {
  if (params.submission.status !== 'in_progress') return;
  await updateDoc(doc(db, COLLECTIONS.SUBMISSIONS, params.submission.id), {
    status: 'locked',
    violationCount: Math.min(100, params.submission.violationCount + 1),
    updatedAt: serverTimestamp(),
  });

  const violId = makeId('viol');
  await setDoc(doc(db, COLLECTIONS.VIOLATIONS, violId), {
    examId: params.exam.id,
    examTitle: displayExamTitle(params.exam).slice(0, 200),
    submissionId: params.submission.id,
    studentId: params.submission.studentId,
    studentName: params.submission.studentName.slice(0, 100) || 'Student',
    semester: params.submission.semester.slice(0, 40) || 'Semester 1',
    violationType: params.violationType,
    status: 'locked',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
}

// --- EVALUATION, RANKINGS & ADMIN OVERRIDES ---

export async function evaluateSubmissionsForExam(
  db: Firestore,
  examId: string
): Promise<number> {
  const examSnap = await getDoc(doc(db, COLLECTIONS.EXAMS, examId));
  if (!examSnap.exists()) return 0;
  const exam = mapExamDoc(examSnap.id, examSnap.data());

  const questions = await fetchQuestionsForExam(db, examId, 'admin');
  const answerKey = await fetchAnswerKeyForExam(db, examId);
  if (!answerKey || questions.length === 0) return 0;

  const subsSnap = await getDocs(
    query(collection(db, COLLECTIONS.SUBMISSIONS), where('examId', '==', examId))
  );
  const subs = subsSnap.docs.map((d) => mapSubmissionDoc(d.id, d.data()));
  const pendingSubs = subs.filter((s) => s.status === 'submitted');
  if (pendingSubs.length === 0) return 0;

  const existingResultsSnap = await getDocs(
    query(collection(db, COLLECTIONS.RESULTS), where('examId', '==', examId))
  );
  const existingResultsById = new Map(
    existingResultsSnap.docs.map((d) => [d.id, mapResultDoc(d.id, d.data())])
  );

  for (const sub of pendingSubs) {
    let correct = 0;
    let incorrect = 0;
    let earned = 0;
    let possible = 0;
    for (const q of questions) {
      possible += q.marks;
      const expected = answerKey.answers[q.id];
      const chosen = sub.answers[q.id];
      if (expected && chosen === expected) {
        correct += 1;
        earned += q.marks;
      } else {
        incorrect += 1;
      }
    }
    const finalPossible = possible > 0 ? possible : Math.max(1, exam.totalMarks);
    const pct = Math.min(100, Math.max(0, (earned / finalPossible) * 100));
    const status: ExamResult['status'] = pct >= exam.passPercentage ? 'passed' : 'failed';

    const existingRes = existingResultsById.get(sub.id);
    const evaluatedRes: ExamResult = {
      id: sub.id,
      examId,
      examTitle: displayExamTitle(exam).slice(0, 200),
      subject: exam.subject.slice(0, 120) || 'Subject',
      studentId: sub.studentId,
      studentName: sub.studentName || 'Student',
      semester: sub.semester || 'Semester 1',
      totalQuestions: questions.length,
      correctCount: correct,
      incorrectCount: incorrect,
      originalMarks: earned,
      finalMarks: earned,
      totalMarks: finalPossible,
      percentage: pct,
      rank: existingRes?.rank ?? 0,
      status,
      published: true,
      overrideLogs: existingRes?.overrideLogs ?? [],
      createdAtMillis: existingRes?.createdAtMillis ?? Date.now(),
      updatedAtMillis: Date.now(),
    };
    existingResultsById.set(sub.id, evaluatedRes);

    await updateDoc(doc(db, COLLECTIONS.SUBMISSIONS, sub.id), {
      status: 'evaluated',
      updatedAt: serverTimestamp(),
    });
  }

  await persistResultsAndRankings(db, Array.from(existingResultsById.values()));
  return pendingSubs.length;
}

export async function persistResultsAndRankings(
  db: Firestore,
  examResults: ExamResult[]
): Promise<void> {
  if (examResults.length === 0) return;
  const rankedResults = computeExamRanks(examResults);
  const rankingEntries = computeSubjectRankings(rankedResults);
  const rankingById = new Map(rankingEntries.map((r) => [r.id, r]));

  for (let i = 0; i < rankedResults.length; i += 200) {
    const chunk = rankedResults.slice(i, i + 200);
    const batch = writeBatch(db);
    for (const res of chunk) {
      const resRef = doc(db, COLLECTIONS.RESULTS, res.id);
      const snap = await getDoc(resRef).catch(() => null);
      batch.set(
        resRef,
        {
          examId: res.examId,
          examTitle: res.examTitle.slice(0, 200) || 'Exam',
          subject: res.subject.slice(0, 120) || 'Subject',
          studentId: res.studentId,
          studentName: res.studentName.slice(0, 100) || 'Student',
          semester: res.semester.slice(0, 40) || 'Semester 1',
          totalQuestions: res.totalQuestions,
          correctCount: res.correctCount,
          incorrectCount: res.incorrectCount,
          originalMarks: res.originalMarks,
          finalMarks: res.finalMarks,
          totalMarks: res.totalMarks,
          percentage: res.percentage,
          rank: res.rank,
          status: res.status,
          published: res.published,
          overrideLogs: res.overrideLogs.slice(-50),
          createdAt: snap?.exists() ? snap.data().createdAt : serverTimestamp(),
          updatedAt: serverTimestamp(),
        },
        { merge: true }
      );
      const rankEntry = rankingById.get(res.id);
      if (rankEntry) {
        batch.set(
          doc(db, COLLECTIONS.RANKINGS, rankEntry.id),
          {
            examId: rankEntry.examId,
            examTitle: rankEntry.examTitle.slice(0, 200) || 'Exam',
            subject: rankEntry.subject.slice(0, 120) || 'Subject',
            semester: rankEntry.semester.slice(0, 40) || 'Semester 1',
            studentId: rankEntry.studentId,
            studentName: rankEntry.studentName.slice(0, 100) || 'Student',
            finalMarks: rankEntry.finalMarks,
            totalMarks: rankEntry.totalMarks,
            percentage: rankEntry.percentage,
            examRank: rankEntry.examRank,
            subjectRank: rankEntry.subjectRank,
            published: rankEntry.published,
            updatedAt: serverTimestamp(),
          },
          { merge: true }
        );
      }
    }
    await batch.commit();
  }
}

export async function overrideResultMarks(
  db: Firestore,
  params: {
    result: ExamResult;
    mode: 'Increase Marks' | 'Decrease Marks';
    amount: number;
    reason: string;
    adminName: string;
    adminId: string;
    passPercentage: number;
  }
): Promise<void> {
  if (!params.reason.trim()) throw new Error('Enter a reason for overriding marks.');
  if (params.amount < 0) throw new Error('Amount must be zero or positive.');

  const delta = params.mode === 'Decrease Marks' ? -params.amount : params.amount;
  const maxMarks = Math.max(1, params.result.totalMarks);
  const updatedMarks = Math.min(maxMarks, Math.max(0, params.result.finalMarks + delta));
  const updatedPct = Math.min(100, Math.max(0, (updatedMarks / maxMarks) * 100));
  const updatedStatus: ExamResult['status'] =
    updatedPct >= params.passPercentage ? 'passed' : 'failed';

  const logEntry: OverrideLogEntry = {
    originalMarks: params.result.finalMarks,
    updatedMarks,
    delta: updatedMarks - params.result.finalMarks,
    mode: params.mode,
    reason: params.reason.trim().slice(0, 200),
    adminName: params.adminName.trim().slice(0, 100) || 'Administrator',
    adminId: params.adminId,
    timestampMillis: Date.now(),
  };

  const allExamResSnap = await getDocs(
    query(collection(db, COLLECTIONS.RESULTS), where('examId', '==', params.result.examId))
  );
  const allExamRes = allExamResSnap.docs.map((d) => mapResultDoc(d.id, d.data()));
  const updatedList = allExamRes.map((r) =>
    r.id === params.result.id
      ? {
          ...r,
          finalMarks: updatedMarks,
          percentage: updatedPct,
          status: updatedStatus,
          published: true,
          overrideLogs: [...r.overrideLogs, logEntry].slice(-50),
          updatedAtMillis: Date.now(),
        }
      : r
  );
  await persistResultsAndRankings(db, updatedList);
}

// --- VIOLATION MANAGEMENT ---

export async function resolveViolation(
  db: Firestore,
  params: {
    violation: ViolationRecord;
    action: 'unlock' | 'submit' | 'fail';
    exam?: Exam;
  }
): Promise<void> {
  const { violation, action, exam } = params;
  const violRef = doc(db, COLLECTIONS.VIOLATIONS, violation.id);
  const subRef = doc(db, COLLECTIONS.SUBMISSIONS, violation.submissionId);
  const subSnap = await getDoc(subRef).catch(() => null);

  if (action === 'unlock') {
    await updateDoc(violRef, { status: 'unlocked', updatedAt: serverTimestamp() });
    if (subSnap?.exists()) {
      await updateDoc(subRef, { status: 'in_progress', updatedAt: serverTimestamp() });
    }
    return;
  }

  if (action === 'submit') {
    await updateDoc(violRef, { status: 'submitted', updatedAt: serverTimestamp() });
    if (subSnap?.exists()) {
      await updateDoc(subRef, {
        status: 'submitted',
        submittedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    }
    const evaluated = await evaluateSubmissionsForExam(db, violation.examId);
    if (evaluated === 0) {
      const resRef = doc(db, COLLECTIONS.RESULTS, violation.submissionId);
      const resSnap = await getDoc(resRef).catch(() => null);
      if (!resSnap?.exists()) {
        await setDoc(resRef, {
          examId: violation.examId,
          examTitle: violation.examTitle.slice(0, 200) || 'Exam',
          subject: exam?.subject.slice(0, 120) || 'Examination',
          studentId: violation.studentId,
          studentName: violation.studentName.slice(0, 100) || 'Student',
          semester: violation.semester.slice(0, 40) || 'Semester 1',
          totalQuestions: exam?.questionCount ?? 0,
          correctCount: 0,
          incorrectCount: 0,
          originalMarks: 0,
          finalMarks: 0,
          totalMarks: exam?.totalMarks ?? 0,
          percentage: 0,
          rank: 0,
          status: 'submitted',
          published: false,
          overrideLogs: [],
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      }
    }
    return;
  }

  // fail
  await updateDoc(violRef, { status: 'failed', updatedAt: serverTimestamp() });
  if (subSnap?.exists()) {
    await updateDoc(subRef, { status: 'evaluated', updatedAt: serverTimestamp() });
  }
  const qCount = exam?.questionCount ?? 0;
  const resRef = doc(db, COLLECTIONS.RESULTS, violation.submissionId);
  const resSnap = await getDoc(resRef).catch(() => null);
  await setDoc(resRef, {
    examId: violation.examId,
    examTitle: violation.examTitle.slice(0, 200) || 'Exam',
    subject: exam?.subject.slice(0, 120) || 'Examination',
    studentId: violation.studentId,
    studentName: violation.studentName.slice(0, 100) || 'Student',
    semester: violation.semester.slice(0, 40) || 'Semester 1',
    totalQuestions: qCount,
    correctCount: 0,
    incorrectCount: qCount,
    originalMarks: 0,
    finalMarks: 0,
    totalMarks: exam?.totalMarks ?? 0,
    percentage: 0,
    rank: 0,
    status: 'failed',
    published: true,
    overrideLogs: resSnap?.exists() ? resSnap.data().overrideLogs ?? [] : [],
    createdAt: resSnap?.exists() ? resSnap.data().createdAt : serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  const allExamResSnap = await getDocs(
    query(collection(db, COLLECTIONS.RESULTS), where('examId', '==', violation.examId))
  );
  await persistResultsAndRankings(
    db,
    allExamResSnap.docs.map((d) => mapResultDoc(d.id, d.data()))
  );
}

export async function deleteViolationRecord(
  db: Firestore,
  violation: ViolationRecord
): Promise<void> {
  await deleteDoc(doc(db, COLLECTIONS.VIOLATIONS, violation.id));
  const remaining = await getDocs(
    query(
      collection(db, COLLECTIONS.VIOLATIONS),
      where('submissionId', '==', violation.submissionId)
    )
  );
  const subRef = doc(db, COLLECTIONS.SUBMISSIONS, violation.submissionId);
  const subSnap = await getDoc(subRef).catch(() => null);
  if (subSnap?.exists()) {
    const d = subSnap.data();
    const hasLocked = remaining.docs.some((v) => v.data().status === 'locked');
    await updateDoc(subRef, {
      status: d.status === 'locked' && !hasLocked ? 'in_progress' : d.status,
      violationCount: remaining.size,
      updatedAt: serverTimestamp(),
    });
  }
}

export async function clearAllViolations(db: Firestore): Promise<number> {
  const allViols = await getDocs(collection(db, COLLECTIONS.VIOLATIONS));
  const allSubs = await getDocs(collection(db, COLLECTIONS.SUBMISSIONS));
  const refsToDelete = allViols.docs.map((d) => d.ref);
  for (let i = 0; i < refsToDelete.length; i += 400) {
    const batch = writeBatch(db);
    refsToDelete.slice(i, i + 400).forEach((r) => batch.delete(r));
    await batch.commit();
  }
  for (const s of allSubs.docs) {
    const d = s.data();
    if (d.status === 'locked' || Number(d.violationCount ?? 0) > 0) {
      await updateDoc(s.ref, {
        status: d.status === 'locked' ? 'in_progress' : d.status,
        violationCount: 0,
        updatedAt: serverTimestamp(),
      });
    }
  }
  return allViols.size;
}

// --- REPORTS, SETTINGS & USER ROLE MANAGEMENT ---

export async function createExamReport(
  db: Firestore,
  params: {
    reportType: ExamReport['reportType'];
    title: string;
    examId?: string;
    semester?: string;
    summaryText: string;
    totalParticipants: number;
    averagePercentage: number;
    highestMarks: number;
    createdBy: string;
  }
): Promise<void> {
  const id = makeId('rep');
  const payload: Record<string, unknown> = {
    reportType: params.reportType,
    title: params.title.trim().slice(0, 200) || 'Report',
    summaryText: params.summaryText.trim().slice(0, 5000) || params.title,
    totalParticipants: Math.max(0, Math.round(params.totalParticipants)),
    averagePercentage: Math.min(100, Math.max(0, params.averagePercentage)),
    highestMarks: Math.max(0, params.highestMarks),
    createdBy: params.createdBy,
    createdAt: serverTimestamp(),
  };
  if (params.examId?.trim()) payload.examId = params.examId.trim().slice(0, 128);
  if (params.semester?.trim()) payload.semester = params.semester.trim().slice(0, 40);
  await setDoc(doc(db, COLLECTIONS.REPORTS, id), payload);
}

export async function saveInstituteSettings(
  db: Firestore,
  settings: InstituteSettings
): Promise<void> {
  await setDoc(doc(db, COLLECTIONS.SETTINGS, 'institute'), {
    instituteName: settings.instituteName.trim().slice(0, 120) || 'Vidyasagar Institute',
    defaultDurationMinutes: Math.min(600, Math.max(1, Math.round(settings.defaultDurationMinutes))),
    allowEnglish: settings.allowEnglish,
    allowBengali: settings.allowBengali,
    autoTranslateBilingual: settings.autoTranslateBilingual,
    preferredLanguage: settings.preferredLanguage === 'bn' ? 'bn' : 'en',
    antiCheatStrictMode: settings.antiCheatStrictMode,
    autoLockOnSwitch: settings.autoLockOnSwitch,
    passPercentage: Math.min(100, Math.max(0, Math.round(settings.passPercentage))),
    updatedAt: serverTimestamp(),
  });
}

export async function assignUserRole(
  db: Firestore,
  targetUser: UserProfile,
  newRole: UserRole,
  department: string = 'Academic Faculty'
): Promise<void> {
  const uid = targetUser.userId;
  await updateDoc(doc(db, COLLECTIONS.USERS, uid), {
    role: newRole,
    updatedAt: serverTimestamp(),
  });

  if (newRole === 'admin') {
    const adminRef = doc(db, COLLECTIONS.ADMINS, uid);
    const existingAdmin = await getDoc(adminRef).catch(() => null);
    const adminPayload: Record<string, unknown> = {
      userId: uid,
      email: targetUser.email,
      fullName: targetUser.displayName.slice(0, 100) || 'Administrator',
      createdAt: existingAdmin?.exists() ? existingAdmin.data().createdAt : serverTimestamp(),
    };
    if (targetUser.photoUrl) adminPayload.photoUrl = targetUser.photoUrl.slice(0, 1000);
    await setDoc(adminRef, adminPayload);

    const teacherRef = doc(db, COLLECTIONS.TEACHERS, uid);
    const existingTeacher = await getDoc(teacherRef).catch(() => null);
    const teacherPayload: Record<string, unknown> = {
      userId: uid,
      fullName: targetUser.displayName.slice(0, 100) || 'Administrator',
      department: department.trim().slice(0, 80) || 'Administration',
      email: targetUser.email,
      approved: true,
      createdAt: existingTeacher?.exists() ? existingTeacher.data().createdAt : serverTimestamp(),
      updatedAt: serverTimestamp(),
    };
    if (targetUser.photoUrl) teacherPayload.photoUrl = targetUser.photoUrl.slice(0, 1000);
    await setDoc(teacherRef, teacherPayload);
  } else if (newRole === 'teacher') {
    await deleteDoc(doc(db, COLLECTIONS.ADMINS, uid)).catch(() => undefined);
    const teacherRef = doc(db, COLLECTIONS.TEACHERS, uid);
    const existingTeacher = await getDoc(teacherRef).catch(() => null);
    const teacherPayload: Record<string, unknown> = {
      userId: uid,
      fullName: targetUser.displayName.slice(0, 100) || 'Faculty',
      department: department.trim().slice(0, 80) || 'Academic Faculty',
      email: targetUser.email,
      approved: true,
      createdAt: existingTeacher?.exists() ? existingTeacher.data().createdAt : serverTimestamp(),
      updatedAt: serverTimestamp(),
    };
    if (targetUser.photoUrl) teacherPayload.photoUrl = targetUser.photoUrl.slice(0, 1000);
    await setDoc(teacherRef, teacherPayload);
  } else {
    await deleteDoc(doc(db, COLLECTIONS.ADMINS, uid)).catch(() => undefined);
    await deleteDoc(doc(db, COLLECTIONS.TEACHERS, uid)).catch(() => undefined);
  }
}

export async function inviteAdminByEmail(
  db: Firestore,
  params: {
    email: string;
    fullName: string;
    invitedByUid: string;
    allUsers: UserProfile[];
  }
): Promise<'promoted_existing' | 'invited_pending'> {
  const normalizedEmail = params.email.trim().toLowerCase();
  if (!normalizedEmail || !normalizedEmail.includes('@')) {
    throw new Error('Enter a valid Google email address for the administrator.');
  }
  const safeName = params.fullName.trim().slice(0, 100) || normalizedEmail.split('@')[0] || 'Administrator';
  await setDoc(doc(db, COLLECTIONS.ADMIN_INVITES, normalizedEmail), {
    email: normalizedEmail.slice(0, 200),
    fullName: safeName,
    invitedBy: params.invitedByUid,
    createdAt: serverTimestamp(),
  });

  const existingUser = params.allUsers.find(
    (u) => u.email.trim().toLowerCase() === normalizedEmail
  );
  if (existingUser && existingUser.role !== 'admin') {
    await assignUserRole(db, existingUser, 'admin', 'Administration');
    return 'promoted_existing';
  }
  return 'invited_pending';
}

export async function removeAdminInvite(db: Firestore, email: string): Promise<void> {
  const normalizedEmail = email.trim().toLowerCase();
  if (!normalizedEmail) return;
  await deleteDoc(doc(db, COLLECTIONS.ADMIN_INVITES, normalizedEmail));
}

// --- PROFILE PICTURE COMPRESSION & UPLOAD ---

async function compressAvatarToJpegBlob(file: File): Promise<Blob> {
  const dataUrl = await new Promise<string>((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result ?? ''));
    reader.onerror = () => reject(new Error('Failed to read selected image file.'));
    reader.readAsDataURL(file);
  });

  const img = await new Promise<HTMLImageElement>((resolve, reject) => {
    const image = new Image();
    image.onload = () => resolve(image);
    image.onerror = () => reject(new Error('Unsupported or corrupted image file.'));
    image.src = dataUrl;
  });

  const maxSide = 512;
  const scale = Math.min(1, maxSide / Math.max(img.width || 1, img.height || 1));
  const width = Math.max(1, Math.round((img.width || maxSide) * scale));
  const height = Math.max(1, Math.round((img.height || maxSide) * scale));

  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext('2d');
  if (!ctx) return file;
  ctx.drawImage(img, 0, 0, width, height);

  return await new Promise<Blob>((resolve) => {
    canvas.toBlob(
      (blob) => resolve(blob || file),
      'image/jpeg',
      0.85
    );
  });
}

export async function uploadProfilePicture(
  db: Firestore,
  storage: FirebaseStorage,
  params: {
    uid: string;
    role: UserRole;
    file: File;
  }
): Promise<string> {
  if (!params.file.type.startsWith('image/')) {
    throw new Error('Please choose an image file (JPG, PNG, or WEBP).');
  }

  const jpegBlob = await compressAvatarToJpegBlob(params.file);
  if (jpegBlob.size <= 0 || jpegBlob.size > 5 * 1024 * 1024) {
    throw new Error('Profile photo must be under 5 MB.');
  }

  const avatarPath = `vidyasagar/profile_pictures/${params.uid}/avatar.jpg`;
  const ref = storageRef(storage, avatarPath);
  await uploadBytes(ref, jpegBlob, {
    contentType: 'image/jpeg',
    customMetadata: {
      ownerId: params.uid,
      category: 'profile_pictures',
    },
  });

  const downloadUrl = (await getDownloadURL(ref)).slice(0, 1000);

  // Sync photoUrl across existing user/student/teacher/admin docs
  const userRef = doc(db, COLLECTIONS.USERS, params.uid);
  const userSnap = await getDoc(userRef).catch(() => null);
  if (userSnap?.exists()) {
    await updateDoc(userRef, {
      photoUrl: downloadUrl,
      updatedAt: serverTimestamp(),
    }).catch(() => undefined);
  }

  const studentRef = doc(db, COLLECTIONS.STUDENTS, params.uid);
  const studentSnap = await getDoc(studentRef).catch(() => null);
  if (studentSnap?.exists()) {
    await updateDoc(studentRef, {
      photoUrl: downloadUrl,
      updatedAt: serverTimestamp(),
    }).catch(() => undefined);
  }

  const teacherRef = doc(db, COLLECTIONS.TEACHERS, params.uid);
  const teacherSnap = await getDoc(teacherRef).catch(() => null);
  if (teacherSnap?.exists()) {
    await updateDoc(teacherRef, {
      photoUrl: downloadUrl,
      updatedAt: serverTimestamp(),
    }).catch(() => undefined);
  }

  if (params.role === 'admin') {
    const adminRef = doc(db, COLLECTIONS.ADMINS, params.uid);
    const adminSnap = await getDoc(adminRef).catch(() => null);
    if (adminSnap?.exists()) {
      await updateDoc(adminRef, {
        photoUrl: downloadUrl,
      }).catch(() => undefined);
    }
  }

  return downloadUrl;
}

// --- FIREBASE STORAGE UPLOAD & DIAGNOSTICS ---

export async function uploadPaperToStorage(
  storage: FirebaseStorage,
  file: File,
  category: StorageCategoryFolder,
  ownerUid: string
): Promise<{ storagePath: string; downloadUrl: string | null; error: string | null }> {
  const safeName = file.name.replace(/[^a-zA-Z0-9._-]/g, '_').slice(0, 80) || 'upload.bin';
  const fileId = makeId('file');
  const path = `vidyasagar/${category}/${fileId}_${safeName}`;
  if (file.size <= 0 || file.size > 25 * 1024 * 1024) {
    return {
      storagePath: path,
      downloadUrl: null,
      error: 'File must be between 1 byte and 25 MB for Firebase Storage rules.',
    };
  }
  const ref = storageRef(storage, path);
  try {
    await uploadBytes(ref, file, {
      contentType: file.type || 'application/octet-stream',
      customMetadata: {
        ownerId: ownerUid,
        category,
      },
    });
    const downloadUrl = await getDownloadURL(ref);
    return { storagePath: path, downloadUrl, error: null };
  } catch (err) {
    return {
      storagePath: path,
      downloadUrl: null,
      error: err instanceof Error ? err.message : 'Storage upload failed',
    };
  }
}

export async function runStorageDiagnosticTest(
  storage: FirebaseStorage,
  ownerUid: string
): Promise<StorageDiagnosticReport> {
  const path = `vidyasagar/exported_pdfs/web_diag_${Date.now()}.txt`;
  const ref = storageRef(storage, path);
  const blob = new Blob(['Vidyasagar Institute Web Storage Diagnostic OK'], {
    type: 'text/plain',
  });
  try {
    await uploadBytes(ref, blob, {
      contentType: 'text/plain',
      customMetadata: { ownerId: ownerUid },
    });
    const url = await getDownloadURL(ref);
    await deleteDocFromStorageSafe(ref);
    return {
      storageBucketName: FIREBASE_STORAGE_BUCKET,
      uploadPath: path,
      fileLocation: `gs://${FIREBASE_STORAGE_BUCKET}/${path}`,
      uploadResult: 'Upload succeeded (Storage writable)',
      downloadUrlResult: url ? 'Download URL verified' : 'No download URL returned',
      testedAtMillis: Date.now(),
    };
  } catch (err) {
    return {
      storageBucketName: FIREBASE_STORAGE_BUCKET,
      uploadPath: path,
      fileLocation: `gs://${FIREBASE_STORAGE_BUCKET}/${path}`,
      uploadResult: `Upload failed: ${err instanceof Error ? err.message : String(err)}`,
      downloadUrlResult: 'Unavailable',
      testedAtMillis: Date.now(),
    };
  }
}

async function deleteDocFromStorageSafe(ref: ReturnType<typeof storageRef>): Promise<void> {
  try {
    await deleteObject(ref);
  } catch {
    // Non-critical diagnostic cleanup
  }
}
