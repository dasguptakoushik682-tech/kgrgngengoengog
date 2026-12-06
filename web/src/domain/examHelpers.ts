import type {
  Exam,
  ExamLanguage,
  ExamQuestion,
  ExamResult,
  QuestionBankItem,
  QuestionDraft,
  RankingEntry,
  SubjectLanguageMode,
} from '../types/models';
import { safeUuid } from './cryptoUtils';

export const MAX_EXAM_QUESTIONS = 200;

export const CLASS_AND_SEMESTER_PRESETS = [
  'Class V',
  'Class VI',
  'Class VII',
  'Class VIII',
  'Class IX',
  'Class X',
  'Class XI',
  'Class XII',
  'Semester 1',
  'Semester 2',
  'Semester 3',
  'Semester 4',
  'Semester 5',
  'Semester 6',
] as const;

export const STUDENT_MOTIVATION_QUOTES = [
  {
    quote: 'Every focused practice test today builds unstoppable confidence for tomorrow.',
    author: 'Vidyasagar Scholars Circle',
  },
  {
    quote: 'Small daily improvements over time create extraordinary academic results.',
    author: 'Discipline & Curiosity',
  },
  {
    quote: 'Read carefully, think clearly, and trust the preparation you put in.',
    author: 'Vidyasagar Mentors',
  },
  {
    quote: 'Mistakes in practice are stepping stones to mastery on exam day.',
    author: 'Keep Learning',
  },
] as const;

export const DEFAULT_INSTRUCTIONS_EN =
  'Read every question carefully and choose the best option (A, B, C, or D).';
export const DEFAULT_INSTRUCTIONS_BN =
  'প্রতিটি প্রশ্ন মনোযোগ সহকারে পড়ুন এবং সঠিক বিকল্প (ক, খ, গ বা ঘ) নির্বাচন করুন।';
export const BENGALI_TRANSLATION_INCOMPLETE_MSG = 'Bengali translation incomplete.';
export const TRANSLATION_UNAVAILABLE_MSG =
  'Translation unavailable. You can generate language versions later.';

export function inferSubjectLanguageMode(subject: string): SubjectLanguageMode {
  const normalized = subject.trim().toLowerCase();
  if (!normalized) return 'general';

  const isBengaliSubject =
    normalized === 'bengali' ||
    normalized === 'bangla' ||
    normalized === 'বাংলা' ||
    normalized.startsWith('bengali ') ||
    normalized.startsWith('bangla ') ||
    normalized.startsWith('বাংলা ');
  if (isBengaliSubject) return 'bengali';

  const isEnglishSubject =
    normalized === 'english' ||
    normalized.startsWith('english ') ||
    normalized === 'ইংরেজি' ||
    normalized.startsWith('ইংরেজি ');
  if (isEnglishSubject) return 'english';

  return 'general';
}

export function resolveSubjectLanguageMode(
  allowEnglish: boolean,
  allowBengali: boolean,
  subject: string
): SubjectLanguageMode {
  if (!allowEnglish && allowBengali) return 'bengali';
  if (allowEnglish && !allowBengali) return 'english';
  const inferred = inferSubjectLanguageMode(subject);
  if (!allowEnglish || !allowBengali) return inferred;
  return 'general';
}

export function modeAllowFlags(mode: SubjectLanguageMode): {
  allowEnglish: boolean;
  allowBengali: boolean;
  autoTranslate: boolean;
} {
  switch (mode) {
    case 'bengali':
      return { allowEnglish: false, allowBengali: true, autoTranslate: false };
    case 'english':
      return { allowEnglish: true, allowBengali: false, autoTranslate: false };
    default:
      return { allowEnglish: true, allowBengali: true, autoTranslate: true };
  }
}

export function sanitizeDraftForMode(
  draft: QuestionDraft,
  mode: SubjectLanguageMode
): QuestionDraft {
  if (mode === 'bengali') {
    return {
      ...draft,
      questionEn: '',
      questionBn: draft.questionBn.trim() || draft.questionEn.trim(),
      optionAEn: '',
      optionABn: draft.optionABn.trim() || draft.optionAEn.trim(),
      optionBEn: '',
      optionBBn: draft.optionBBn.trim() || draft.optionBEn.trim(),
      optionCEn: '',
      optionCBn: draft.optionCBn.trim() || draft.optionCEn.trim(),
      optionDEn: '',
      optionDBn: draft.optionDBn.trim() || draft.optionDEn.trim(),
    };
  }
  if (mode === 'english') {
    return {
      ...draft,
      questionEn: draft.questionEn.trim() || draft.questionBn.trim(),
      questionBn: '',
      optionAEn: draft.optionAEn.trim() || draft.optionABn.trim(),
      optionABn: '',
      optionBEn: draft.optionBEn.trim() || draft.optionBBn.trim(),
      optionBBn: '',
      optionCEn: draft.optionCEn.trim() || draft.optionCBn.trim(),
      optionCBn: '',
      optionDEn: draft.optionDEn.trim() || draft.optionDBn.trim(),
      optionDBn: '',
    };
  }
  return draft;
}

export function resolveAllowedExamLanguage(
  preferred: ExamLanguage,
  exam: Pick<Exam, 'allowEnglish' | 'allowBengali'>
): ExamLanguage {
  if (exam.allowBengali && !exam.allowEnglish) return 'bn';
  if (exam.allowEnglish && !exam.allowBengali) return 'en';
  return preferred;
}

export function displayExamTitle(
  exam: Pick<Exam, 'titleEn' | 'titleBn' | 'subject' | 'allowEnglish' | 'allowBengali'>,
  preferred?: ExamLanguage
): string {
  const effective = preferred
    ? resolveAllowedExamLanguage(preferred, exam)
    : resolveAllowedExamLanguage('en', exam);
  if (effective === 'bn') {
    return exam.titleBn.trim() || exam.titleEn.trim() || exam.subject.trim() || 'পরীক্ষা';
  }
  return exam.titleEn.trim() || exam.titleBn.trim() || exam.subject.trim() || 'Examination';
}

export function displayExamInstructions(
  exam: Pick<Exam, 'instructionsEn' | 'instructionsBn' | 'allowEnglish' | 'allowBengali'>,
  preferred?: ExamLanguage
): string {
  const effective = preferred
    ? resolveAllowedExamLanguage(preferred, exam)
    : resolveAllowedExamLanguage('en', exam);
  if (effective === 'bn') {
    return exam.instructionsBn.trim() || (exam.allowEnglish ? exam.instructionsEn.trim() : '');
  }
  return exam.instructionsEn.trim() || (exam.allowBengali ? exam.instructionsBn.trim() : '');
}

export function computeRemainingSeconds(
  startedAtMillis: number,
  durationMinutes: number,
  nowMillis: number = Date.now()
): number {
  const totalSeconds = Math.max(1, durationMinutes) * 60;
  const elapsedSeconds = Math.floor(Math.max(0, nowMillis - startedAtMillis) / 1000);
  return Math.max(0, totalSeconds - elapsedSeconds);
}

export function formatCountdown(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(totalSeconds));
  const hrs = Math.floor(safe / 3600);
  const mins = Math.floor((safe % 3600) / 60);
  const secs = safe % 60;
  if (hrs > 0) {
    return `${String(hrs).padStart(2, '0')}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function normalizeSemesterKey(raw: string): string {
  const cleaned = raw
    .trim()
    .toLowerCase()
    .replace(/[_\-./]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (
    !cleaned ||
    cleaned === 'all' ||
    cleaned === 'all semester' ||
    cleaned === 'all semesters' ||
    cleaned === 'any' ||
    cleaned === '*'
  ) {
    return 'all';
  }
  const withoutOrdinals = cleaned.replace(/\b(\d+)(?:st|nd|rd|th)\b/g, '$1');
  const semMatch = withoutOrdinals.match(/^(?:sem(?:ester)?\s*)?(\d{1,2})(?:\s*sem(?:ester)?)?$/);
  if (semMatch) {
    return `semester ${semMatch[1]}`;
  }
  if (withoutOrdinals === 'class xi' || withoutOrdinals === 'class 11' || withoutOrdinals === 'xi') {
    return 'class 11';
  }
  if (withoutOrdinals === 'class xii' || withoutOrdinals === 'class 12' || withoutOrdinals === 'xii') {
    return 'class 12';
  }
  return withoutOrdinals;
}

export function filterExamsBySemester(exams: Exam[], semester: string): Exam[] {
  const targetKey = normalizeSemesterKey(semester);
  if (targetKey === 'all') return exams;
  return exams.filter((e) => {
    const examKey = normalizeSemesterKey(e.semester);
    return examKey === 'all' || examKey === targetKey;
  });
}

export function validateGeneralSubjectTranslations(params: {
  titleEn: string;
  titleBn: string;
  instructionsEn: string;
  instructionsBn: string;
  allowEnglish: boolean;
  allowBengali: boolean;
  drafts: QuestionDraft[];
}): string | null {
  const {
    titleEn,
    titleBn,
    instructionsEn,
    instructionsBn,
    allowEnglish,
    allowBengali,
    drafts,
  } = params;

  if (!(allowEnglish && allowBengali)) return null;
  const hasEnglishContent =
    titleEn.trim().length > 0 ||
    instructionsEn.trim().length > 0 ||
    drafts.some(
      (d) =>
        d.questionEn.trim().length > 0 ||
        d.optionAEn.trim().length > 0 ||
        d.optionBEn.trim().length > 0 ||
        d.optionCEn.trim().length > 0 ||
        d.optionDEn.trim().length > 0
    );

  if (!hasEnglishContent) return null;
  if (titleEn.trim() && !titleBn.trim()) return BENGALI_TRANSLATION_INCOMPLETE_MSG;
  if (instructionsEn.trim() && !instructionsBn.trim()) return BENGALI_TRANSLATION_INCOMPLETE_MSG;
  if (drafts.length === 0) return BENGALI_TRANSLATION_INCOMPLETE_MSG;

  const allHaveBengali = drafts.every((d) => {
    const qOk = !d.questionEn.trim() || Boolean(d.questionBn.trim());
    const aOk = !d.optionAEn.trim() || Boolean(d.optionABn.trim());
    const bOk = !d.optionBEn.trim() || Boolean(d.optionBBn.trim());
    const cOk = !d.optionCEn.trim() || Boolean(d.optionCBn.trim());
    const dOk = !d.optionDEn.trim() || Boolean(d.optionDBn.trim());
    return qOk && aOk && bOk && cOk && dOk;
  });

  if (!allHaveBengali || !drafts.some((d) => d.questionBn.trim().length > 0)) {
    return BENGALI_TRANSLATION_INCOMPLETE_MSG;
  }
  return null;
}

export function validateExamForPublish(params: {
  titleEn: string;
  titleBn: string;
  subject: string;
  semester: string;
  instructionsEn: string;
  instructionsBn: string;
  allowEnglish: boolean;
  allowBengali: boolean;
  drafts: QuestionDraft[];
}): string | null {
  const {
    titleEn,
    titleBn,
    subject,
    semester,
    instructionsEn,
    instructionsBn,
    allowEnglish,
    allowBengali,
    drafts,
  } = params;
  if (!titleEn.trim() && !titleBn.trim()) return 'Enter an exam title in English or Bengali.';
  if (!subject.trim()) return 'Enter a subject name.';
  if (!semester.trim()) return 'Enter a semester.';
  if (drafts.length === 0) return 'Add at least 1 question before publishing.';
  if (drafts.length > MAX_EXAM_QUESTIONS) return `Maximum ${MAX_EXAM_QUESTIONS} questions per exam.`;

  for (let i = 0; i < drafts.length; i += 1) {
    const d = drafts[i];
    if (!d.questionEn.trim() && !d.questionBn.trim()) {
      return `Question #${i + 1} is missing question text.`;
    }
    if (!d.correctOption) {
      return `Question #${i + 1} is missing its correct answer key (A/B/C/D).`;
    }
    const hasOptA = d.optionAEn.trim().length > 0 || d.optionABn.trim().length > 0;
    const hasOptB = d.optionBEn.trim().length > 0 || d.optionBBn.trim().length > 0;
    if (!hasOptA || !hasOptB) {
      return `Question #${i + 1} needs at least Option A and Option B.`;
    }
  }

  return validateGeneralSubjectTranslations({
    titleEn,
    titleBn,
    instructionsEn,
    instructionsBn,
    allowEnglish,
    allowBengali,
    drafts,
  });
}

export function computeExamRanks(results: ExamResult[]): ExamResult[] {
  const evaluable = results
    .filter((r) => r.status === 'passed' || r.status === 'failed')
    .slice()
    .sort((a, b) => b.finalMarks - a.finalMarks || b.percentage - a.percentage);

  let currentRank = 1;
  const rankMap = new Map<string, number>();
  evaluable.forEach((res, idx) => {
    if (idx > 0 && res.finalMarks < evaluable[idx - 1].finalMarks) {
      currentRank = idx + 1;
    }
    rankMap.set(res.id, currentRank);
  });

  return results.map((res) => ({
    ...res,
    rank: rankMap.get(res.id) ?? 0,
  }));
}

export function computeSubjectRankings(results: ExamResult[]): RankingEntry[] {
  const evaluable = results.filter((r) => r.status === 'passed' || r.status === 'failed');
  const bySubject = new Map<string, ExamResult[]>();
  for (const r of evaluable) {
    const key = r.subject.trim() || 'General';
    const arr = bySubject.get(key) ?? [];
    arr.push(r);
    bySubject.set(key, arr);
  }

  const subjectRankByResultId = new Map<string, number>();
  for (const group of bySubject.values()) {
    const sorted = group
      .slice()
      .sort((a, b) => b.finalMarks - a.finalMarks || b.percentage - a.percentage);
    let currentRank = 1;
    sorted.forEach((res, idx) => {
      if (idx > 0 && res.finalMarks < sorted[idx - 1].finalMarks) {
        currentRank = idx + 1;
      }
      subjectRankByResultId.set(res.id, currentRank);
    });
  }

  return evaluable.map((res) => ({
    id: res.id,
    examId: res.examId,
    examTitle: res.examTitle,
    subject: res.subject,
    semester: res.semester,
    studentId: res.studentId,
    studentName: res.studentName,
    finalMarks: res.finalMarks,
    totalMarks: res.totalMarks,
    percentage: res.percentage,
    examRank: res.rank,
    subjectRank: subjectRankByResultId.get(res.id) ?? 0,
    published: res.published,
    updatedAtMillis: res.updatedAtMillis,
  }));
}

export function draftToQuestion(
  draft: QuestionDraft,
  examId: string,
  teacherId: string,
  orderIndex: number,
  published: boolean,
  nowMillis: number = Date.now()
): ExamQuestion {
  const qEn = draft.questionEn.trim() || (!draft.questionBn.trim() ? 'Question' : '');
  const qBn = draft.questionBn.trim();
  const safeAEn = draft.optionAEn.trim();
  const safeABn = draft.optionABn.trim();
  const ensureOptAEn = !safeAEn && !safeABn ? 'Option A' : safeAEn;

  return {
    id: draft.id,
    examId,
    teacherId,
    published,
    orderIndex,
    questionEn: qEn.slice(0, 2000),
    questionBn: qBn.slice(0, 3000),
    marks: Math.min(100, Math.max(1, draft.marks || 1)),
    options: [
      { key: 'A', textEn: ensureOptAEn.slice(0, 1000), textBn: safeABn.slice(0, 1500) },
      { key: 'B', textEn: draft.optionBEn.trim().slice(0, 1000), textBn: draft.optionBBn.trim().slice(0, 1500) },
      { key: 'C', textEn: draft.optionCEn.trim().slice(0, 1000), textBn: draft.optionCBn.trim().slice(0, 1500) },
      { key: 'D', textEn: draft.optionDEn.trim().slice(0, 1000), textBn: draft.optionDBn.trim().slice(0, 1500) },
    ],
    createdAtMillis: nowMillis,
    updatedAtMillis: nowMillis,
  };
}

export function questionToDraft(
  q: ExamQuestion,
  correctOption: string = ''
): QuestionDraft {
  const byKey = new Map(q.options.map((o) => [o.key, o]));
  const safeCorrect = ['A', 'B', 'C', 'D'].includes(correctOption)
    ? (correctOption as 'A' | 'B' | 'C' | 'D')
    : '';
  return {
    id: q.id,
    questionEn: q.questionEn,
    questionBn: q.questionBn,
    optionAEn: byKey.get('A')?.textEn ?? '',
    optionABn: byKey.get('A')?.textBn ?? '',
    optionBEn: byKey.get('B')?.textEn ?? '',
    optionBBn: byKey.get('B')?.textBn ?? '',
    optionCEn: byKey.get('C')?.textEn ?? '',
    optionCBn: byKey.get('C')?.textBn ?? '',
    optionDEn: byKey.get('D')?.textEn ?? '',
    optionDBn: byKey.get('D')?.textBn ?? '',
    correctOption: safeCorrect,
    marks: q.marks,
    questionNumber: q.orderIndex + 1,
    sourcePage: 0,
    ocrConfidence: 1,
    origin: 'manual',
  };
}

export function bankItemToDraft(item: QuestionBankItem): QuestionDraft {
  return {
    id: `q_${safeUuid().slice(0, 8)}`,
    questionEn: item.questionEn,
    questionBn: item.questionBn,
    optionAEn: item.optionAEn,
    optionABn: item.optionABn,
    optionBEn: item.optionBEn,
    optionBBn: item.optionBBn,
    optionCEn: item.optionCEn,
    optionCBn: item.optionCBn,
    optionDEn: item.optionDEn,
    optionDBn: item.optionDBn,
    correctOption: item.correctOption,
    marks: item.marks,
    questionNumber: 0,
    sourcePage: 0,
    ocrConfidence: 1,
    origin: 'bank',
  };
}

export function containsBengaliScript(text: string): boolean {
  return /[\u0980-\u09FF]/.test(text);
}

export function containsLatinLetters(text: string): boolean {
  return /[a-zA-Z]/.test(text);
}

export function buildRankingsCsv(rankings: RankingEntry[]): string {
  const header = [
    'Exam Rank',
    'Subject Rank',
    'Student Name',
    'Exam Title',
    'Subject',
    'Semester',
    'Marks',
    'Total Marks',
    'Percentage',
    'Published',
  ];
  const escape = (val: string | number | boolean) => {
    const str = String(val);
    return `"${str.replace(/"/g, '""')}"`;
  };
  const rows = rankings.map((r) => [
    r.examRank,
    r.subjectRank,
    r.studentName,
    r.examTitle,
    r.subject,
    r.semester,
    r.finalMarks.toFixed(1),
    r.totalMarks.toFixed(1),
    `${r.percentage.toFixed(1)}%`,
    r.published ? 'Yes' : 'No',
  ]);
  return [header, ...rows].map((row) => row.map(escape).join(',')).join('\n');
}
