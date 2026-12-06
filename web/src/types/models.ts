export type UserRole = 'admin' | 'teacher' | 'student';
export type ExamLanguage = 'en' | 'bn';
export type SubjectLanguageMode = 'general' | 'bengali' | 'english';
export type StorageCategoryFolder =
  | 'question_papers_pdf'
  | 'ocr_images'
  | 'camera_captures'
  | 'generated_reports'
  | 'exported_pdfs';

export interface UserProfile {
  userId: string;
  email: string;
  displayName: string;
  role: UserRole;
  preferredLanguage: ExamLanguage;
  photoUrl?: string;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface StudentProfile {
  userId: string;
  fullName: string;
  semester: string;
  rollNumber: string;
  email: string;
  photoUrl?: string;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface TeacherProfile {
  userId: string;
  fullName: string;
  department: string;
  email: string;
  approved: boolean;
  photoUrl?: string;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface AdminProfile {
  userId: string;
  email: string;
  fullName: string;
  photoUrl?: string;
  createdAtMillis: number;
}

export interface AdminInvite {
  email: string;
  fullName: string;
  invitedBy: string;
  createdAtMillis: number;
}

export interface Exam {
  id: string;
  titleEn: string;
  titleBn: string;
  subject: string;
  semester: string;
  examDate: string;
  durationMinutes: number;
  passPercentage: number;
  status: 'draft' | 'published' | 'locked';
  teacherId: string;
  teacherName: string;
  questionCount: number;
  totalMarks: number;
  allowEnglish: boolean;
  allowBengali: boolean;
  instructionsEn: string;
  instructionsBn: string;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface QuestionOption {
  key: 'A' | 'B' | 'C' | 'D';
  textEn: string;
  textBn: string;
}

export interface ExamQuestion {
  id: string;
  examId: string;
  teacherId: string;
  published: boolean;
  orderIndex: number;
  questionEn: string;
  questionBn: string;
  marks: number;
  options: QuestionOption[];
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface AnswerKey {
  examId: string;
  teacherId: string;
  answers: Record<string, string>;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface QuestionDraft {
  id: string;
  questionEn: string;
  questionBn: string;
  optionAEn: string;
  optionABn: string;
  optionBEn: string;
  optionBBn: string;
  optionCEn: string;
  optionCBn: string;
  optionDEn: string;
  optionDBn: string;
  correctOption: '' | 'A' | 'B' | 'C' | 'D';
  marks: number;
  questionNumber: number;
  sourcePage: number;
  ocrConfidence: number;
  origin: 'manual' | 'ocr' | 'bank' | 'bulk';
}

export interface QuestionBankItem {
  id: string;
  teacherId: string;
  subject: string;
  semester: string;
  setName: string;
  questionEn: string;
  questionBn: string;
  optionAEn: string;
  optionABn: string;
  optionBEn: string;
  optionBBn: string;
  optionCEn: string;
  optionCBn: string;
  optionDEn: string;
  optionDBn: string;
  correctOption: '' | 'A' | 'B' | 'C' | 'D';
  marks: number;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface Submission {
  id: string;
  examId: string;
  studentId: string;
  studentName: string;
  semester: string;
  language: ExamLanguage;
  answers: Record<string, string>;
  status: 'in_progress' | 'submitted' | 'locked' | 'evaluated';
  violationCount: number;
  startedAtMillis: number;
  submittedAtMillis: number | null;
  updatedAtMillis: number;
}

export interface OverrideLogEntry {
  originalMarks: number;
  updatedMarks: number;
  delta: number;
  mode: string;
  reason: string;
  adminName: string;
  adminId: string;
  timestampMillis: number;
}

export interface ExamResult {
  id: string;
  examId: string;
  examTitle: string;
  subject: string;
  studentId: string;
  studentName: string;
  semester: string;
  totalQuestions: number;
  correctCount: number;
  incorrectCount: number;
  originalMarks: number;
  finalMarks: number;
  totalMarks: number;
  percentage: number;
  rank: number;
  status: 'submitted' | 'passed' | 'failed' | 'locked';
  published: boolean;
  overrideLogs: OverrideLogEntry[];
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface RankingEntry {
  id: string;
  examId: string;
  examTitle: string;
  subject: string;
  semester: string;
  studentId: string;
  studentName: string;
  finalMarks: number;
  totalMarks: number;
  percentage: number;
  examRank: number;
  subjectRank: number;
  published: boolean;
  updatedAtMillis: number;
}

export interface ViolationRecord {
  id: string;
  examId: string;
  examTitle: string;
  submissionId: string;
  studentId: string;
  studentName: string;
  semester: string;
  violationType: 'APP_SWITCH' | 'SCREEN_EXIT' | 'WINDOW_MINIMIZED' | 'BACKGROUNDED';
  status: 'locked' | 'unlocked' | 'submitted' | 'failed';
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface ExamReport {
  id: string;
  reportType: 'exam' | 'student' | 'subject' | 'ranking';
  title: string;
  examId: string;
  semester: string;
  summaryText: string;
  totalParticipants: number;
  averagePercentage: number;
  highestMarks: number;
  createdBy: string;
  createdAtMillis: number;
}

export interface InstituteSettings {
  id: string;
  instituteName: string;
  defaultDurationMinutes: number;
  allowEnglish: boolean;
  allowBengali: boolean;
  autoTranslateBilingual: boolean;
  preferredLanguage: ExamLanguage;
  antiCheatStrictMode: boolean;
  autoLockOnSwitch: boolean;
  passPercentage: number;
  updatedAtMillis: number;
}

export type TranslationStatus =
  | 'Idle'
  | 'Translating'
  | 'Success'
  | 'Unavailable'
  | 'Failed'
  | 'Disabled';

export interface TranslationDiagnosticsState {
  status: TranslationStatus;
  sourceLanguage: string;
  targetLanguage: string;
  successCount: number;
  failureCount: number;
  totalCount: number;
  lastError: string | null;
  sampleExamTitle: string | null;
  sampleSourceQuestion: string | null;
  sampleBengaliResult: string | null;
  engineUsed: string;
  cacheHits: number;
}

export interface StorageDiagnosticReport {
  storageBucketName: string;
  uploadPath: string;
  fileLocation: string;
  uploadResult: string;
  downloadUrlResult: string;
  testedAtMillis: number;
}
