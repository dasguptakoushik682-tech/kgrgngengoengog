import { useMemo, useRef, useState } from 'react';
import {
  BookOpen,
  Camera,
  CheckCircle2,
  Database,
  Edit3,
  FileText,
  Image as ImageIcon,
  Languages,
  Plus,
  Send,
  Sparkles,
  Trash2,
  Upload,
} from 'lucide-react';
import type { Firestore } from 'firebase/firestore';
import type { FirebaseStorage } from 'firebase/storage';
import type {
  Exam,
  ExamResult,
  InstituteSettings,
  QuestionBankItem,
  QuestionDraft,
  StudentProfile,
  Submission,
  SubjectLanguageMode,
  TranslationDiagnosticsState,
  UserRole,
} from '../types/models';
import {
  CLASS_AND_SEMESTER_PRESETS,
  DEFAULT_INSTRUCTIONS_BN,
  DEFAULT_INSTRUCTIONS_EN,
  TRANSLATION_UNAVAILABLE_MSG,
  bankItemToDraft,
  displayExamTitle,
  inferSubjectLanguageMode,
  modeAllowFlags,
  questionToDraft,
  resolveSubjectLanguageMode,
  sanitizeDraftForMode,
  validateExamForPublish,
} from '../domain/examHelpers';
import {
  deleteQuestionBankItem,
  evaluateSubmissionsForExam,
  fetchAnswerKeyForExam,
  fetchQuestionsForExam,
  saveExamBundle,
  saveQuestionBankItem,
  updateExamStatus,
  uploadPaperToStorage,
} from '../services/firestoreService';
import type { OcrProgressUpdate } from '../services/ocrService';
import { safeUuid } from '../domain/cryptoUtils';
import {
  SharedTranslationCache,
  translateExamDraftsBilingual,
} from '../services/translationService';
import { StudentDirectoryPanel } from './StudentDirectoryPanel';

export type TeacherTab = 'exams' | 'builder' | 'bank' | 'results' | 'students';

interface TeacherPortalProps {
  db: Firestore;
  storage: FirebaseStorage;
  uid: string;
  teacherName: string;
  role: UserRole;
  activeTab: TeacherTab;
  onChangeTab: (tab: TeacherTab) => void;
  exams: Exam[];
  submissions: Submission[];
  results: ExamResult[];
  questionBank: QuestionBankItem[];
  students?: StudentProfile[];
  settings: InstituteSettings;
  onNotify: (msg: string) => void;
}

const createBlankDraft = (): QuestionDraft => ({
  id: `q_${safeUuid().slice(0, 8)}`,
  questionEn: '',
  questionBn: '',
  optionAEn: '',
  optionABn: '',
  optionBEn: '',
  optionBBn: '',
  optionCEn: '',
  optionCBn: '',
  optionDEn: '',
  optionDBn: '',
  correctOption: 'A',
  marks: 1,
  questionNumber: 0,
  sourcePage: 0,
  ocrConfidence: 1,
  origin: 'manual',
});

export function TeacherPortal({
  db,
  storage,
  uid,
  teacherName,
  role,
  activeTab,
  onChangeTab,
  exams,
  submissions,
  results,
  questionBank,
  students = [],
  settings,
  onNotify,
}: TeacherPortalProps) {
  // Exam Builder State
  const [editingExamId, setEditingExamId] = useState<string | undefined>(undefined);
  const [titleEn, setTitleEn] = useState('');
  const [titleBn, setTitleBn] = useState('');
  const [subject, setSubject] = useState('');
  const [semester, setSemester] = useState('Class X');
  const [examDate, setExamDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [durationMinutes, setDurationMinutes] = useState(settings.defaultDurationMinutes || 30);
  const [passPercentage, setPassPercentage] = useState(settings.passPercentage || 40);
  const [languageMode, setLanguageMode] = useState<SubjectLanguageMode>('general');
  const [manualModeOverride, setManualModeOverride] = useState(false);
  const [instructionsEn, setInstructionsEn] = useState(DEFAULT_INSTRUCTIONS_EN);
  const [instructionsBn, setInstructionsBn] = useState(DEFAULT_INSTRUCTIONS_BN);
  const [drafts, setDrafts] = useState<QuestionDraft[]>([createBlankDraft()]);
  const [expandedDraftIds, setExpandedDraftIds] = useState<Set<string>>(() => new Set());
  const [savingExam, setSavingExam] = useState(false);

  // OCR & Translation State
  const [ocrProgress, setOcrProgress] = useState<OcrProgressUpdate | null>(null);
  const [ocrBusy, setOcrBusy] = useState(false);
  const [rawOcrText, setRawOcrText] = useState('');
  const [lastUploadInfo, setLastUploadInfo] = useState<string | null>(null);
  const [translationDiag, setTranslationDiag] = useState<TranslationDiagnosticsState>({
    status: 'Idle',
    sourceLanguage: 'English',
    targetLanguage: 'Bengali (বাংলা)',
    successCount: 0,
    failureCount: 0,
    totalCount: 0,
    lastError: null,
    sampleExamTitle: null,
    sampleSourceQuestion: null,
    sampleBengaliResult: null,
    engineUsed: 'Browser + Firestore Cache',
    cacheHits: 0,
  });

  // Question Bank Quick Add State
  const [bankFilter, setBankFilter] = useState('');
  const [newBankQEn, setNewBankQEn] = useState('');
  const [newBankQBn, setNewBankQBn] = useState('');
  const [newBankSubject, setNewBankSubject] = useState('Computer Science');
  const [newBankSet, setNewBankSet] = useState('General Bank');
  const [newBankA, setNewBankA] = useState('');
  const [newBankB, setNewBankB] = useState('');
  const [newBankC, setNewBankC] = useState('');
  const [newBankD, setNewBankD] = useState('');
  const [newBankCorrect, setNewBankCorrect] = useState<'A' | 'B' | 'C' | 'D'>('A');

  const pdfInputRef = useRef<HTMLInputElement>(null);
  const imageInputRef = useRef<HTMLInputElement>(null);
  const cameraInputRef = useRef<HTMLInputElement>(null);

  const allowFlags = modeAllowFlags(languageMode);

  const myExams = useMemo(
    () => (role === 'admin' ? exams : exams.filter((e) => e.teacherId === uid)),
    [exams, role, uid]
  );

  const pendingSubmissionsCount = useMemo(
    () => submissions.filter((s) => s.status === 'submitted').length,
    [submissions]
  );

  const handleSubjectChange = (val: string) => {
    setSubject(val);
    if (!manualModeOverride) {
      setLanguageMode(inferSubjectLanguageMode(val));
    }
  };

  const blurActiveElement = () => {
    if (document.activeElement instanceof HTMLElement) {
      document.activeElement.blur();
    }
  };

  const toggleDraftExpanded = (id: string) => {
    setExpandedDraftIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const resetBuilder = () => {
    const fresh = createBlankDraft();
    setEditingExamId(undefined);
    setTitleEn('');
    setTitleBn('');
    setSubject('');
    setSemester('Class X');
    setExamDate(new Date().toISOString().slice(0, 10));
    setDurationMinutes(settings.defaultDurationMinutes || 30);
    setPassPercentage(settings.passPercentage || 40);
    setLanguageMode('general');
    setManualModeOverride(false);
    setInstructionsEn(DEFAULT_INSTRUCTIONS_EN);
    setInstructionsBn(DEFAULT_INSTRUCTIONS_BN);
    setDrafts([fresh]);
    setExpandedDraftIds(new Set([fresh.id]));
    setRawOcrText('');
    setLastUploadInfo(null);
  };

  const handleLoadExamForEdit = async (exam: Exam) => {
    try {
      const [qs, key] = await Promise.all([
        fetchQuestionsForExam(db, exam.id, role),
        fetchAnswerKeyForExam(db, exam.id),
      ]);
      setEditingExamId(exam.id);
      setTitleEn(exam.titleEn);
      setTitleBn(exam.titleBn);
      setSubject(exam.subject);
      setSemester(exam.semester);
      setExamDate(exam.examDate);
      setDurationMinutes(exam.durationMinutes);
      setPassPercentage(exam.passPercentage);
      setLanguageMode(resolveSubjectLanguageMode(exam.allowEnglish, exam.allowBengali, exam.subject));
      setManualModeOverride(true);
      setInstructionsEn(exam.instructionsEn || DEFAULT_INSTRUCTIONS_EN);
      setInstructionsBn(exam.instructionsBn || DEFAULT_INSTRUCTIONS_BN);
      setDrafts(
        qs.length > 0
          ? qs.map((q) => questionToDraft(q, key?.answers[q.id] ?? ''))
          : [createBlankDraft()]
      );
      setExpandedDraftIds(new Set());
      onChangeTab('builder');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to load exam for editing.');
    }
  };

  const runBilingualTranslation = async (params: {
    tEn: string;
    tBn: string;
    iEn: string;
    iBn: string;
    currentDrafts: QuestionDraft[];
    mode: SubjectLanguageMode;
  }) => {
    if (params.mode !== 'general') {
      setTranslationDiag((prev) => ({
        ...prev,
        status: 'Disabled',
        lastError: null,
        engineUsed: `Single Language (${params.mode})`,
      }));
      return {
        titleEn: params.tEn,
        titleBn: params.tBn,
        instructionsEn: params.iEn,
        instructionsBn: params.iBn,
        drafts: params.currentDrafts.map((d) => sanitizeDraftForMode(d, params.mode)),
      };
    }

    setTranslationDiag((prev) => ({ ...prev, status: 'Translating', lastError: null }));
    const cache = new SharedTranslationCache(db, uid, true);
    const res = await translateExamDraftsBilingual({
      titleEn: params.tEn,
      titleBn: params.tBn,
      instructionsEn: params.iEn,
      instructionsBn: params.iBn,
      drafts: params.currentDrafts,
      cache,
    });
    setTranslationDiag(res.diagnostics);
    if (res.diagnostics.failureCount > 0 && res.diagnostics.successCount === 0) {
      onNotify(TRANSLATION_UNAVAILABLE_MSG);
    } else if (res.diagnostics.successCount > 0) {
      onNotify(
        `Translated ${res.diagnostics.successCount} item(s) (${res.diagnostics.cacheHits} cache hits).`
      );
    }
    return {
      titleEn: res.titleEn,
      titleBn: res.titleBn,
      instructionsEn: res.instructionsEn,
      instructionsBn: res.instructionsBn,
      drafts: res.drafts,
    };
  };

  const handleOcrFile = async (
    file: File,
    kind: 'pdf' | 'image' | 'camera'
  ) => {
    setOcrBusy(true);
    setOcrProgress({
      stageLabel: `Uploading ${file.name} & starting OCR...`,
      completedPages: 0,
      totalPages: 1,
      extractedCount: 0,
    });

    const storageCat =
      kind === 'pdf'
        ? 'question_papers_pdf'
        : kind === 'camera'
        ? 'camera_captures'
        : 'ocr_images';

    // Non-blocking Storage upload in parallel with browser OCR
    const uploadPromise = uploadPaperToStorage(storage, file, storageCat, uid);

    try {
      const { runBrowserImageOcr, runBrowserPdfOcr } = await import('../services/ocrService');
      const ocrOutcome =
        kind === 'pdf'
          ? await runBrowserPdfOcr({
              file,
              includeBengaliOcr: true,
              onProgress: setOcrProgress,
            })
          : await runBrowserImageOcr({
              file,
              category: kind === 'camera' ? 'camera_captures' : 'ocr_images',
              includeBengaliOcr: true,
              onProgress: setOcrProgress,
            });

      const uploadRes = await uploadPromise;
      setLastUploadInfo(
        uploadRes.downloadUrl
          ? `Uploaded to Storage (${uploadRes.storagePath})`
          : `OCR Complete (Storage skipped: ${uploadRes.error || 'offline'})`
      );

      setRawOcrText(ocrOutcome.rawText);

      const nextSubject = subject.trim() || ocrOutcome.suggestedSubject || '';
      const nextMode = manualModeOverride
        ? languageMode
        : inferSubjectLanguageMode(nextSubject);
      if (!subject.trim() && ocrOutcome.suggestedSubject) {
        setSubject(ocrOutcome.suggestedSubject);
        if (!manualModeOverride) setLanguageMode(nextMode);
      }

      const rawTEn = titleEn.trim() || (ocrOutcome.sourceLanguage === 'en' ? ocrOutcome.suggestedTitle : '');
      const rawTBn = titleBn.trim() || (ocrOutcome.sourceLanguage === 'bn' ? ocrOutcome.suggestedTitle : '');

      const extracted = ocrOutcome.questions.length > 0 ? ocrOutcome.questions : [createBlankDraft()];

      // Trigger EN <-> BN translation after OCR extraction when enabled in institute settings
      const translated =
        nextMode !== 'general' || settings.autoTranslateBilingual
          ? await runBilingualTranslation({
              tEn: rawTEn,
              tBn: rawTBn,
              iEn: instructionsEn || ocrOutcome.suggestedInstructionsEn,
              iBn: instructionsBn || ocrOutcome.suggestedInstructionsBn,
              currentDrafts: extracted,
              mode: nextMode,
            })
          : {
              titleEn: rawTEn,
              titleBn: rawTBn,
              instructionsEn: instructionsEn || ocrOutcome.suggestedInstructionsEn,
              instructionsBn: instructionsBn || ocrOutcome.suggestedInstructionsBn,
              drafts: extracted,
            };

      setTitleEn(translated.titleEn);
      setTitleBn(translated.titleBn);
      setInstructionsEn(translated.instructionsEn);
      setInstructionsBn(translated.instructionsBn);
      setDrafts(translated.drafts);
      // Keep OCR questions collapsed for clean A/B/C/D tap review without opening keyboard
      setExpandedDraftIds(new Set());
      blurActiveElement();

      onNotify(
        `OCR extracted ${ocrOutcome.questions.length} question(s) via ${ocrOutcome.engineUsed}. Tap options cleanly to review answer keys.`
      );
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'OCR processing failed.');
    } finally {
      setOcrBusy(false);
    }
  };

  const handleSaveOrPublish = async (targetStatus: 'draft' | 'published') => {
    const cleanedDrafts = drafts.map((d) => sanitizeDraftForMode(d, languageMode));
    if (targetStatus === 'published') {
      const validationErr = validateExamForPublish({
        titleEn,
        titleBn,
        subject,
        semester,
        instructionsEn,
        instructionsBn,
        allowEnglish: allowFlags.allowEnglish,
        allowBengali: allowFlags.allowBengali,
        drafts: cleanedDrafts,
      });
      if (validationErr) {
        onNotify(validationErr);
        return;
      }
    } else if (!titleEn.trim() && !titleBn.trim()) {
      onNotify('Enter at least a title before saving draft.');
      return;
    }

    setSavingExam(true);
    try {
      const id = await saveExamBundle(db, {
        examId: editingExamId,
        teacherId: uid,
        teacherName,
        titleEn:
          languageMode === 'bengali'
            ? ''
            : titleEn.trim() || titleBn.trim() || subject.trim() || 'Exam',
        titleBn: languageMode === 'english' ? '' : titleBn.trim(),
        subject: subject.trim() || 'General',
        semester: semester.trim() || 'Semester 1',
        examDate,
        durationMinutes,
        passPercentage,
        status: targetStatus,
        allowEnglish: allowFlags.allowEnglish,
        allowBengali: allowFlags.allowBengali,
        instructionsEn: languageMode === 'bengali' ? '' : instructionsEn,
        instructionsBn: languageMode === 'english' ? '' : instructionsBn,
        drafts: cleanedDrafts,
      });
      setEditingExamId(id);
      onNotify(
        targetStatus === 'published'
          ? 'Exam published live to Firestore! Students can now access it.'
          : 'Exam draft saved to Firestore.'
      );
      if (targetStatus === 'published') onChangeTab('exams');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to save exam.');
    } finally {
      setSavingExam(false);
    }
  };

  const handleEvaluateExam = async (examId: string) => {
    try {
      const count = await evaluateSubmissionsForExam(db, examId);
      onNotify(
        count > 0
          ? `Evaluated ${count} pending submission(s) and updated rankings.`
          : 'No pending submissions found for this exam.'
      );
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Evaluation failed.');
    }
  };

  const updateDraft = (idx: number, patch: Partial<QuestionDraft>) => {
    setDrafts((prev) => prev.map((d, i) => (i === idx ? { ...d, ...patch } : d)));
  };

  if (activeTab === 'bank') {
    const filteredBank = questionBank.filter((item) => {
      const q = bankFilter.trim().toLowerCase();
      if (!q) return true;
      return (
        item.subject.toLowerCase().includes(q) ||
        item.setName.toLowerCase().includes(q) ||
        item.questionEn.toLowerCase().includes(q) ||
        item.questionBn.toLowerCase().includes(q)
      );
    });

    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        <div className="card">
          <h2 style={{ margin: '0 0 12px', fontSize: 18 }}>Add Question to Cloud Bank</h2>
          <div className="grid-3">
            <div className="field">
              <label>Subject</label>
              <input
                className="input"
                value={newBankSubject}
                onChange={(e) => setNewBankSubject(e.target.value)}
              />
            </div>
            <div className="field">
              <label>Set Name</label>
              <input
                className="input"
                value={newBankSet}
                onChange={(e) => setNewBankSet(e.target.value)}
              />
            </div>
            <div className="field">
              <label>Correct Option</label>
              <select
                className="select"
                value={newBankCorrect}
                onChange={(e) => setNewBankCorrect(e.target.value as 'A' | 'B' | 'C' | 'D')}
              >
                <option value="A">Option A</option>
                <option value="B">Option B</option>
                <option value="C">Option C</option>
                <option value="D">Option D</option>
              </select>
            </div>
          </div>
          <div className="grid-2" style={{ marginTop: 12 }}>
            <div className="field">
              <label>Question (English)</label>
              <input
                className="input"
                value={newBankQEn}
                onChange={(e) => setNewBankQEn(e.target.value)}
                placeholder="Enter question in English"
              />
            </div>
            <div className="field">
              <label>Question (বাংলা)</label>
              <input
                className="input"
                value={newBankQBn}
                onChange={(e) => setNewBankQBn(e.target.value)}
                placeholder="বাংলায় প্রশ্ন লিখুন"
              />
            </div>
          </div>
          <div className="grid-2" style={{ marginTop: 12 }}>
            <input
              className="input"
              placeholder="Option A"
              value={newBankA}
              onChange={(e) => setNewBankA(e.target.value)}
            />
            <input
              className="input"
              placeholder="Option B"
              value={newBankB}
              onChange={(e) => setNewBankB(e.target.value)}
            />
            <input
              className="input"
              placeholder="Option C"
              value={newBankC}
              onChange={(e) => setNewBankC(e.target.value)}
            />
            <input
              className="input"
              placeholder="Option D"
              value={newBankD}
              onChange={(e) => setNewBankD(e.target.value)}
            />
          </div>
          <div style={{ marginTop: 14 }}>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => {
                if (!newBankQEn.trim() && !newBankQBn.trim()) {
                  onNotify('Enter question text first.');
                  return;
                }
                void saveQuestionBankItem(db, {
                  teacherId: uid,
                  subject: newBankSubject,
                  semester: 'Semester 1',
                  setName: newBankSet,
                  questionEn: newBankQEn,
                  questionBn: newBankQBn,
                  optionAEn: newBankA,
                  optionABn: '',
                  optionBEn: newBankB,
                  optionBBn: '',
                  optionCEn: newBankC,
                  optionCBn: '',
                  optionDEn: newBankD,
                  optionDBn: '',
                  correctOption: newBankCorrect,
                  marks: 1,
                }).then(() => {
                  setNewBankQEn('');
                  setNewBankQBn('');
                  setNewBankA('');
                  setNewBankB('');
                  setNewBankC('');
                  setNewBankD('');
                  onNotify('Saved to Cloud Question Bank.');
                });
              }}
            >
              <Plus size={15} /> Save to Question Bank
            </button>
          </div>
        </div>

        <div className="card">
          <div className="flex-between" style={{ marginBottom: 14 }}>
            <div className="flex-row">
              <Database size={18} style={{ color: 'var(--sky)' }} />
              <h3 style={{ margin: 0 }}>Reusable Question Bank ({filteredBank.length})</h3>
            </div>
            <input
              className="input"
              style={{ maxWidth: 280 }}
              placeholder="Filter by subject, set, or text..."
              value={bankFilter}
              onChange={(e) => setBankFilter(e.target.value)}
            />
          </div>

          <div style={{ display: 'grid', gap: 10 }}>
            {filteredBank.map((item) => (
              <div key={item.id} className="card-elevated flex-between">
                <div>
                  <div className="flex-row" style={{ marginBottom: 6 }}>
                    <span className="badge badge-sky">{item.subject}</span>
                    <span className="badge badge-indigo">{item.setName}</span>
                    <span className="badge badge-emerald">Key: {item.correctOption || '—'}</span>
                  </div>
                  <div style={{ fontWeight: 600 }}>{item.questionEn || item.questionBn}</div>
                  {item.questionBn && item.questionEn && (
                    <div style={{ fontSize: 13, color: 'var(--text-secondary)', marginTop: 3 }}>
                      {item.questionBn}
                    </div>
                  )}
                </div>
                <div className="flex-row">
                  <button
                    type="button"
                    className="btn btn-sm btn-primary"
                    onClick={() => {
                      setDrafts((prev) => [...prev, bankItemToDraft(item)]);
                      onChangeTab('builder');
                      onNotify('Question imported into current exam draft.');
                    }}
                  >
                    Import to Exam
                  </button>
                  <button
                    type="button"
                    className="btn btn-sm btn-danger"
                    onClick={() => void deleteQuestionBankItem(db, item.id)}
                  >
                    <Trash2 size={14} />
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>
    );
  }

  if (activeTab === 'results') {
    return (
      <div className="card">
        <div className="flex-between" style={{ marginBottom: 14 }}>
          <h2 style={{ margin: 0, fontSize: 18 }}>Student Submissions &amp; Results</h2>
          <span className="badge badge-amber">{pendingSubmissionsCount} awaiting evaluation</span>
        </div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Student</th>
                <th>Exam</th>
                <th>Status</th>
                <th>Marks</th>
                <th>Percentage</th>
                <th>Rank</th>
              </tr>
            </thead>
            <tbody>
              {results.map((r) => (
                <tr key={r.id}>
                  <td>
                    <div style={{ fontWeight: 700 }}>{r.studentName}</div>
                    <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>{r.semester}</div>
                  </td>
                  <td>{r.examTitle}</td>
                  <td>
                    <span
                      className={`badge ${
                        r.status === 'passed'
                          ? 'badge-emerald'
                          : r.status === 'failed'
                          ? 'badge-rose'
                          : 'badge-amber'
                      }`}
                    >
                      {r.status}
                    </span>
                  </td>
                  <td className="mono">
                    {r.finalMarks.toFixed(1)} / {r.totalMarks.toFixed(1)}
                  </td>
                  <td className="mono">{r.percentage.toFixed(1)}%</td>
                  <td className="mono">{r.rank > 0 ? `#${r.rank}` : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    );
  }

  if (activeTab === 'students') {
    return (
      <StudentDirectoryPanel
        students={students}
        submissions={submissions}
        results={results}
        title="Students by Class (Teacher Directory)"
      />
    );
  }

  if (activeTab === 'builder') {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        {/* OCR Upload Studio */}
        <div className="card">
          <div className="flex-between" style={{ marginBottom: 12 }}>
            <div>
              <h2 style={{ margin: 0, fontSize: 18 }}>
                OCR Question Extractor (PDF, Image &amp; Camera)
              </h2>
              <p style={{ margin: '4px 0 0', fontSize: 12, color: 'var(--text-secondary)' }}>
                Runs quota-free in your browser (PDF.js + Tesseract EN/বাংলা), uploads paper to
                Firebase Storage, and translates automatically via Shared Firestore Cache.
              </p>
            </div>
            {editingExamId && (
              <button type="button" className="btn btn-sm" onClick={resetBuilder}>
                Start New Exam
              </button>
            )}
          </div>

          <input
            ref={pdfInputRef}
            type="file"
            accept="application/pdf"
            className="sr-only"
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) void handleOcrFile(file, 'pdf');
              e.target.value = '';
            }}
          />
          <input
            ref={imageInputRef}
            type="file"
            accept="image/*"
            className="sr-only"
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) void handleOcrFile(file, 'image');
              e.target.value = '';
            }}
          />
          <input
            ref={cameraInputRef}
            type="file"
            accept="image/*"
            capture="environment"
            className="sr-only"
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) void handleOcrFile(file, 'camera');
              e.target.value = '';
            }}
          />

          <div className="flex-row">
            <button
              type="button"
              className="btn btn-primary"
              disabled={ocrBusy}
              onClick={() => pdfInputRef.current?.click()}
            >
              <FileText size={16} /> Upload PDF Question Paper
            </button>
            <button
              type="button"
              className="btn"
              disabled={ocrBusy}
              onClick={() => imageInputRef.current?.click()}
            >
              <ImageIcon size={16} /> Upload Image Scan
            </button>
            <button
              type="button"
              className="btn"
              disabled={ocrBusy}
              onClick={() => cameraInputRef.current?.click()}
            >
              <Camera size={16} /> Camera Capture
            </button>
            <button
              type="button"
              className="btn btn-emerald"
              disabled={ocrBusy || languageMode !== 'general'}
              onClick={() =>
                void runBilingualTranslation({
                  tEn: titleEn,
                  tBn: titleBn,
                  iEn: instructionsEn,
                  iBn: instructionsBn,
                  currentDrafts: drafts,
                  mode: languageMode,
                }).then((res) => {
                  setTitleEn(res.titleEn);
                  setTitleBn(res.titleBn);
                  setInstructionsEn(res.instructionsEn);
                  setInstructionsBn(res.instructionsBn);
                  setDrafts(res.drafts);
                })
              }
            >
              <Languages size={16} /> Translate Drafts (EN ↔ বাংলা)
            </button>
          </div>

          {ocrProgress && (
            <div style={{ marginTop: 14 }}>
              <div className="flex-between" style={{ fontSize: 12, marginBottom: 6 }}>
                <span>{ocrProgress.stageLabel}</span>
                <span className="mono">
                  Page {ocrProgress.completedPages}/{ocrProgress.totalPages} ·{' '}
                  {ocrProgress.extractedCount} Qs
                </span>
              </div>
              <div className="progress-track">
                <div
                  className="progress-fill"
                  style={{
                    width: `${Math.round(
                      (ocrProgress.completedPages / Math.max(1, ocrProgress.totalPages)) * 100
                    )}%`,
                  }}
                />
              </div>
            </div>
          )}

          {lastUploadInfo && (
            <div className="banner banner-sky" style={{ marginTop: 12 }}>
              <span className="flex-row">
                <Upload size={15} /> {lastUploadInfo}
              </span>
            </div>
          )}
        </div>

        {/* Translation Diagnostics & Preview */}
        {translationDiag.status !== 'Idle' && (
          <div className="card-elevated">
            <div className="flex-between" style={{ marginBottom: 8 }}>
              <strong className="flex-row" style={{ fontSize: 14 }}>
                <Sparkles size={15} style={{ color: 'var(--sky)' }} /> Translation Diagnostics &amp;
                Preview
              </strong>
              <span
                className={`badge ${
                  translationDiag.status === 'Success'
                    ? 'badge-emerald'
                    : translationDiag.status === 'Disabled'
                    ? 'badge-indigo'
                    : 'badge-amber'
                }`}
              >
                {translationDiag.status}
              </span>
            </div>
            <div className="grid-3" style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
              <div>
                <strong>Pair:</strong> {translationDiag.sourceLanguage} →{' '}
                {translationDiag.targetLanguage}
              </div>
              <div>
                <strong>Engine:</strong> {translationDiag.engineUsed}
              </div>
              <div>
                <strong>Stats:</strong> {translationDiag.successCount} ok /{' '}
                {translationDiag.failureCount} failed ({translationDiag.cacheHits} cache hits)
              </div>
            </div>
            {translationDiag.sampleSourceQuestion && (
              <div className="grid-2" style={{ marginTop: 10, fontSize: 13 }}>
                <div className="card" style={{ padding: 12 }}>
                  <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>Source Sample</div>
                  <div style={{ marginTop: 4 }}>{translationDiag.sampleSourceQuestion}</div>
                </div>
                <div className="card" style={{ padding: 12 }}>
                  <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>Bengali Result</div>
                  <div style={{ marginTop: 4 }}>
                    {translationDiag.sampleBengaliResult || 'Pending'}
                  </div>
                </div>
              </div>
            )}
            {translationDiag.lastError && (
              <div style={{ marginTop: 8, fontSize: 12, color: 'var(--amber)' }}>
                {translationDiag.lastError}
              </div>
            )}
          </div>
        )}

        {/* Exam Metadata & Smart Language Mode */}
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <h3 style={{ margin: 0 }}>Exam Details &amp; Smart Subject Language Mode</h3>

          <div className="grid-2">
            <div className="field">
              <label>Subject Name (Auto-detects Language Mode)</label>
              <input
                className="input"
                value={subject}
                onChange={(e) => handleSubjectChange(e.target.value)}
                placeholder="e.g. Computer Science, Bengali, English"
              />
            </div>
            <div className="field">
              <label>Subject Language Mode</label>
              <select
                className="select"
                value={languageMode}
                onChange={(e) => {
                  setManualModeOverride(true);
                  setLanguageMode(e.target.value as SubjectLanguageMode);
                }}
              >
                <option value="general">General Subject (Dual EN + বাংলা)</option>
                <option value="bengali">Bengali Subject (বাংলা Only)</option>
                <option value="english">English Subject (English Only)</option>
              </select>
            </div>
          </div>

          <div className="field">
            <label>Class / Semester *</label>
            <div className="class-chip-row" style={{ marginBottom: 8 }}>
              {CLASS_AND_SEMESTER_PRESETS.map((preset) => (
                <button
                  key={preset}
                  type="button"
                  className={`class-chip ${
                    semester.trim().toLowerCase() === preset.toLowerCase() ? 'active' : ''
                  }`}
                  onClick={() => {
                    blurActiveElement();
                    setSemester(preset);
                  }}
                >
                  {preset}
                </button>
              ))}
            </div>
            <input
              className="input"
              value={semester}
              onChange={(e) => setSemester(e.target.value)}
              placeholder="e.g. Class X, Semester 1"
            />
          </div>

          <div className="grid-2">
            {allowFlags.allowEnglish && (
              <div className="field">
                <label>Exam Title (English)</label>
                <input
                  className="input"
                  value={titleEn}
                  onChange={(e) => setTitleEn(e.target.value)}
                  placeholder="e.g. Data Structures Midterm"
                />
              </div>
            )}
            {allowFlags.allowBengali && (
              <div className="field">
                <label>Exam Title (বাংলা)</label>
                <input
                  className="input"
                  value={titleBn}
                  onChange={(e) => setTitleBn(e.target.value)}
                  placeholder="যেমন: ডেটা স্ট্রাকচার্স মধ্যবর্তী পরীক্ষা"
                />
              </div>
            )}
          </div>

          <div className="grid-3">
            <div className="field">
              <label>Exam Date</label>
              <input
                type="date"
                className="input"
                value={examDate}
                onChange={(e) => setExamDate(e.target.value)}
              />
            </div>
            <div className="field">
              <label>Duration (Minutes)</label>
              <input
                type="number"
                min={1}
                max={600}
                className="input"
                value={durationMinutes}
                onChange={(e) => setDurationMinutes(Number(e.target.value) || 30)}
              />
            </div>
            <div className="field">
              <label>Pass Percentage (%)</label>
              <input
                type="number"
                min={0}
                max={100}
                className="input"
                value={passPercentage}
                onChange={(e) => setPassPercentage(Number(e.target.value) || 40)}
              />
            </div>
          </div>

          <div className="grid-2">
            {allowFlags.allowEnglish && (
              <div className="field">
                <label>Instructions (English)</label>
                <textarea
                  className="textarea"
                  rows={2}
                  value={instructionsEn}
                  onChange={(e) => setInstructionsEn(e.target.value)}
                />
              </div>
            )}
            {allowFlags.allowBengali && (
              <div className="field">
                <label>Instructions (বাংলা)</label>
                <textarea
                  className="textarea"
                  rows={2}
                  value={instructionsBn}
                  onChange={(e) => setInstructionsBn(e.target.value)}
                />
              </div>
            )}
          </div>
        </div>

        {/* Raw OCR Drawer */}
        {rawOcrText && (
          <details className="card">
            <summary style={{ cursor: 'pointer', fontWeight: 700, fontSize: 13 }}>
              View Raw Extracted OCR Text
            </summary>
            <pre
              style={{
                whiteSpace: 'pre-wrap',
                fontSize: 12,
                color: 'var(--text-secondary)',
                marginTop: 10,
              }}
            >
              {rawOcrText}
            </pre>
          </details>
        )}

        {/* Question Drafts */}
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div className="flex-between">
            <div>
              <h3 style={{ margin: 0 }}>Questions ({drafts.length})</h3>
              <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 2 }}>
                Tap any Option pill below to set the answer key without opening the keyboard. Click
                &ldquo;Edit Text&rdquo; only if you want to edit wording.
              </div>
            </div>
            <button
              type="button"
              className="btn btn-sm btn-primary"
              onClick={() => {
                const next = createBlankDraft();
                setDrafts((prev) => [...prev, next]);
                setExpandedDraftIds((prev) => new Set(prev).add(next.id));
              }}
            >
              <Plus size={14} /> Add Question
            </button>
          </div>

          {drafts.map((q, idx) => {
            const hasAnyText = Boolean(q.questionEn.trim() || q.questionBn.trim());
            const isEditingText = expandedDraftIds.has(q.id) || !hasAnyText;

            return (
              <div
                key={q.id}
                className="card-elevated"
                style={{ display: 'flex', flexDirection: 'column', gap: 10 }}
              >
                <div className="flex-between">
                  <div className="flex-row">
                    <span className="badge badge-sky">Q{idx + 1}</span>
                    <span className="badge badge-indigo">{q.origin.toUpperCase()}</span>
                    <span
                      className={`badge ${
                        q.correctOption ? 'badge-emerald' : 'badge-amber'
                      }`}
                    >
                      {q.correctOption ? `Key: ${q.correctOption}` : 'Key: Missing'}
                    </span>
                  </div>
                  <div className="flex-row">
                    <button
                      type="button"
                      className={`btn btn-sm ${isEditingText ? 'btn-primary' : ''}`}
                      onClick={() => {
                        blurActiveElement();
                        toggleDraftExpanded(q.id);
                      }}
                    >
                      <Edit3 size={13} /> {isEditingText ? 'Done Editing' : 'Edit Text'}
                    </button>
                    <input
                      type="number"
                      min={1}
                      max={100}
                      className="input"
                      style={{ width: 68, padding: '6px 8px', fontSize: 12 }}
                      value={q.marks}
                      onChange={(e) =>
                        updateDraft(idx, { marks: Math.max(1, Number(e.target.value) || 1) })
                      }
                      title="Marks"
                    />
                    <button
                      type="button"
                      className="btn btn-sm"
                      onClick={() =>
                        void saveQuestionBankItem(db, {
                          teacherId: uid,
                          subject: subject || 'General Studies',
                          semester: semester || 'Class X',
                          setName: titleEn || titleBn || 'Exam Bank',
                          questionEn: q.questionEn,
                          questionBn: q.questionBn,
                          optionAEn: q.optionAEn,
                          optionABn: q.optionABn,
                          optionBEn: q.optionBEn,
                          optionBBn: q.optionBBn,
                          optionCEn: q.optionCEn,
                          optionCBn: q.optionCBn,
                          optionDEn: q.optionDEn,
                          optionDBn: q.optionDBn,
                          correctOption: q.correctOption,
                          marks: q.marks,
                        }).then(() => onNotify(`Saved Q${idx + 1} to Question Bank.`))
                      }
                    >
                      <Database size={13} /> Bank
                    </button>
                    {drafts.length > 1 && (
                      <button
                        type="button"
                        className="btn btn-sm btn-danger"
                        onClick={() => setDrafts((prev) => prev.filter((_, i) => i !== idx))}
                      >
                        <Trash2 size={13} />
                      </button>
                    )}
                  </div>
                </div>

                {!isEditingText ? (
                  <>
                    <div style={{ fontSize: 15, fontWeight: 600, lineHeight: 1.5 }}>
                      {allowFlags.allowEnglish && q.questionEn.trim() && (
                        <div>{q.questionEn}</div>
                      )}
                      {allowFlags.allowBengali && q.questionBn.trim() && (
                        <div
                          style={{
                            color:
                              allowFlags.allowEnglish && q.questionEn.trim()
                                ? 'var(--text-secondary)'
                                : 'var(--text-primary)',
                            marginTop: allowFlags.allowEnglish && q.questionEn.trim() ? 4 : 0,
                          }}
                        >
                          {q.questionBn}
                        </div>
                      )}
                    </div>

                    <div className="option-pill-grid">
                      {(['A', 'B', 'C', 'D'] as const).map((optKey) => {
                        const enText = String(q[`option${optKey}En` as keyof QuestionDraft] ?? '').trim();
                        const bnText = String(q[`option${optKey}Bn` as keyof QuestionDraft] ?? '').trim();
                        const combinedLabel = allowFlags.allowBengali && !allowFlags.allowEnglish
                          ? bnText || enText
                          : allowFlags.allowEnglish && !allowFlags.allowBengali
                          ? enText || bnText
                          : [enText, bnText].filter(Boolean).join(' / ');
                        const isCorrect = q.correctOption === optKey;
                        return (
                          <button
                            key={optKey}
                            type="button"
                            className={`option-pill ${isCorrect ? 'selected' : ''}`}
                            onClick={() => {
                              blurActiveElement();
                              updateDraft(idx, { correctOption: optKey });
                            }}
                          >
                            <span
                              className={`badge ${isCorrect ? 'badge-sky' : 'badge-indigo'}`}
                              style={{ minWidth: 26, justifyContent: 'center' }}
                            >
                              {optKey}
                            </span>
                            <span style={{ fontSize: 13, lineHeight: 1.35 }}>
                              {combinedLabel || `Option ${optKey}`}
                            </span>
                          </button>
                        );
                      })}
                    </div>
                  </>
                ) : (
                  <>
                    <div className="grid-2">
                      {allowFlags.allowEnglish && (
                        <textarea
                          className="textarea"
                          rows={2}
                          placeholder="Question (English)"
                          value={q.questionEn}
                          onChange={(e) => updateDraft(idx, { questionEn: e.target.value })}
                        />
                      )}
                      {allowFlags.allowBengali && (
                        <textarea
                          className="textarea"
                          rows={2}
                          placeholder="প্রশ্ন (বাংলা)"
                          value={q.questionBn}
                          onChange={(e) => updateDraft(idx, { questionBn: e.target.value })}
                        />
                      )}
                    </div>

                    <div className="option-pill-grid">
                      {(['A', 'B', 'C', 'D'] as const).map((optKey) => {
                        const isCorrect = q.correctOption === optKey;
                        return (
                          <button
                            key={optKey}
                            type="button"
                            className={`btn btn-sm ${isCorrect ? 'btn-primary' : ''}`}
                            onClick={() => {
                              blurActiveElement();
                              updateDraft(idx, { correctOption: optKey });
                            }}
                          >
                            Mark Option {optKey} as Correct
                          </button>
                        );
                      })}
                    </div>

                    <div className="grid-2">
                      {(['A', 'B', 'C', 'D'] as const).map((optKey) => {
                        const enField = `option${optKey}En` as keyof QuestionDraft;
                        const bnField = `option${optKey}Bn` as keyof QuestionDraft;
                        return (
                          <div
                            key={optKey}
                            style={{
                              display: 'grid',
                              gap: 6,
                              padding: 8,
                              borderRadius: 8,
                              background: 'var(--bg-surface)',
                            }}
                          >
                            <span style={{ fontSize: 11, fontWeight: 700, color: 'var(--sky)' }}>
                              Option {optKey}
                            </span>
                            {allowFlags.allowEnglish && (
                              <input
                                className="input"
                                style={{ padding: '7px 10px', fontSize: 13 }}
                                placeholder={`Option ${optKey} (EN)`}
                                value={String(q[enField])}
                                onChange={(e) => updateDraft(idx, { [enField]: e.target.value })}
                              />
                            )}
                            {allowFlags.allowBengali && (
                              <input
                                className="input"
                                style={{ padding: '7px 10px', fontSize: 13 }}
                                placeholder={`বিকল্প ${optKey} (বাংলা)`}
                                value={String(q[bnField])}
                                onChange={(e) => updateDraft(idx, { [bnField]: e.target.value })}
                              />
                            )}
                          </div>
                        );
                      })}
                    </div>
                  </>
                )}
              </div>
            );
          })}

          <div className="flex-between" style={{ paddingTop: 10 }}>
            <button
              type="button"
              className="btn"
              disabled={savingExam}
              onClick={() => void handleSaveOrPublish('draft')}
            >
              Save Draft
            </button>
            <button
              type="button"
              className="btn btn-emerald"
              disabled={savingExam}
              onClick={() => void handleSaveOrPublish('published')}
            >
              <Send size={15} /> {savingExam ? 'Publishing...' : 'Publish Exam to Students'}
            </button>
          </div>
        </div>
      </div>
    );
  }

  // Default: My Exams list
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div className="kpi-grid">
        <div className="kpi-card">
          <span className="kpi-label">My Exams</span>
          <span className="kpi-value">{myExams.length}</span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Published</span>
          <span className="kpi-value">
            {myExams.filter((e) => e.status === 'published').length}
          </span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Question Bank</span>
          <span className="kpi-value">{questionBank.length}</span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Pending Evaluations</span>
          <span className="kpi-value">{pendingSubmissionsCount}</span>
        </div>
      </div>

      <div className="card">
        <div className="flex-between" style={{ marginBottom: 16 }}>
          <div className="flex-row">
            <BookOpen size={20} style={{ color: 'var(--sky)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>Faculty Examinations</h2>
          </div>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => {
              resetBuilder();
              onChangeTab('builder');
            }}
          >
            <Plus size={16} /> Create Exam / OCR Upload
          </button>
        </div>

        {myExams.length === 0 ? (
          <p style={{ color: 'var(--text-secondary)' }}>
            No exams created yet. Click &ldquo;Create Exam / OCR Upload&rdquo; to author manually or
            extract from PDF/Image/Camera.
          </p>
        ) : (
          <div className="grid-2">
            {myExams.map((exam) => (
              <div
                key={exam.id}
                className="card-elevated"
                style={{ display: 'flex', flexDirection: 'column', gap: 10 }}
              >
                <div className="flex-between">
                  <span className="badge badge-sky">{exam.subject}</span>
                  <span
                    className={`badge ${
                      exam.status === 'published'
                        ? 'badge-emerald'
                        : exam.status === 'locked'
                        ? 'badge-rose'
                        : 'badge-amber'
                    }`}
                  >
                    {exam.status}
                  </span>
                </div>
                <div>
                  <h3 style={{ margin: 0, fontSize: 16 }}>{displayExamTitle(exam)}</h3>
                  <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 4 }}>
                    {exam.semester} · {exam.questionCount} Qs · {exam.totalMarks} Marks ·{' '}
                    {exam.durationMinutes} min
                  </div>
                </div>
                <div className="flex-row" style={{ marginTop: 'auto', paddingTop: 6 }}>
                  <button
                    type="button"
                    className="btn btn-sm btn-primary"
                    onClick={() => void handleLoadExamForEdit(exam)}
                  >
                    <Edit3 size={13} /> Edit
                  </button>
                  {exam.status !== 'published' ? (
                    <button
                      type="button"
                      className="btn btn-sm btn-emerald"
                      onClick={() => {
                        if (exam.questionCount <= 0) {
                          onNotify('Cannot publish an exam with zero questions.');
                          return;
                        }
                        if (
                          exam.allowEnglish &&
                          exam.allowBengali &&
                          (!exam.titleEn.trim() || !exam.titleBn.trim())
                        ) {
                          onNotify('Bengali translation incomplete. Edit exam to complete bilingual fields before publishing.');
                          return;
                        }
                        void updateExamStatus(db, exam.id, 'published')
                          .then(() => onNotify('Exam published live to Firestore!'))
                          .catch((err) =>
                            onNotify(err instanceof Error ? err.message : 'Failed to publish exam.')
                          );
                      }}
                    >
                      <CheckCircle2 size={13} /> Publish
                    </button>
                  ) : (
                    <button
                      type="button"
                      className="btn btn-sm btn-amber"
                      onClick={() =>
                        void updateExamStatus(db, exam.id, 'draft')
                          .then(() => onNotify('Moved exam back to Draft.'))
                          .catch((err) =>
                            onNotify(err instanceof Error ? err.message : 'Failed to unpublish exam.')
                          )
                      }
                    >
                      Unpublish
                    </button>
                  )}
                  <button
                    type="button"
                    className="btn btn-sm"
                    onClick={() => void handleEvaluateExam(exam.id)}
                  >
                    Auto-Evaluate
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
