import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  Clock,
  Languages,
  Lock,
  Send,
} from 'lucide-react';
import type { Firestore } from 'firebase/firestore';
import type {
  Exam,
  ExamLanguage,
  ExamQuestion,
  InstituteSettings,
  Submission,
  UserRole,
} from '../types/models';
import {
  computeRemainingSeconds,
  displayExamInstructions,
  displayExamTitle,
  formatCountdown,
  resolveAllowedExamLanguage,
} from '../domain/examHelpers';
import {
  recordAntiCheatViolation,
  saveSubmissionProgress,
  submitStudentExam,
} from '../services/firestoreService';

interface ExamTakingViewProps {
  db: Firestore;
  exam: Exam;
  questions: ExamQuestion[];
  submission: Submission;
  settings: InstituteSettings;
  role: UserRole;
  studentName: string;
  semester: string;
  onExit: () => void;
  onNotify: (msg: string) => void;
}

export function ExamTakingView({
  db,
  exam,
  questions,
  submission,
  settings,
  role,
  studentName,
  semester,
  onExit,
  onNotify,
}: ExamTakingViewProps) {
  const [language, setLanguage] = useState<ExamLanguage>(() =>
    resolveAllowedExamLanguage(submission.language, exam)
  );
  const [answers, setAnswers] = useState<Record<string, string>>(submission.answers);
  const [currentIdx, setCurrentIdx] = useState(0);
  const [remainingSec, setRemainingSec] = useState(() =>
    computeRemainingSeconds(submission.startedAtMillis, exam.durationMinutes)
  );
  const [submitting, setSubmitting] = useState(false);

  const answersRef = useRef(answers);
  answersRef.current = answers;
  const languageRef = useRef(language);
  languageRef.current = language;
  const submissionRef = useRef(submission);
  submissionRef.current = submission;
  const submittingRef = useRef(false);
  const violationLockInFlightRef = useRef(false);

  const canSwitchLang = exam.allowEnglish && exam.allowBengali;
  const activeQuestion = questions[currentIdx];

  const blurActiveElement = () => {
    const active = document.activeElement;
    if (active instanceof HTMLElement) {
      active.blur();
    }
  };

  // Ensure soft keyboard is dismissed immediately on entering exam mode
  useEffect(() => {
    blurActiveElement();
  }, [submission.id]);

  // Sync external answer updates only on initial submission change
  useEffect(() => {
    setAnswers(submission.answers);
  }, [submission.id]);

  // Reset anti-cheat in-flight lock whenever an attempt becomes active again
  useEffect(() => {
    if (submission.status === 'in_progress') {
      violationLockInFlightRef.current = false;
    }
  }, [submission.id, submission.status]);

  const handleSubmit = useCallback(
    async (isAuto = false) => {
      const currentSub = submissionRef.current;
      if (submittingRef.current || currentSub.status !== 'in_progress') return;
      submittingRef.current = true;
      setSubmitting(true);
      try {
        const outcome = await submitStudentExam(db, {
          exam,
          submission: currentSub,
          answers: answersRef.current,
          language: languageRef.current,
          studentName,
          semester,
          role,
        });
        onNotify(
          isAuto
            ? 'Time expired — Exam auto-submitted.'
            : outcome.evaluated
            ? 'Exam submitted and evaluated.'
            : 'Submitted — Awaiting Evaluation.'
        );
        onExit();
      } catch (err) {
        onNotify(err instanceof Error ? err.message : 'Failed to submit exam.');
        submittingRef.current = false;
        setSubmitting(false);
      }
    },
    [db, exam, studentName, semester, role, onNotify, onExit]
  );

  // Live countdown timer & auto-submit at 00:00 (reads latest answers via refs)
  useEffect(() => {
    if (submission.status !== 'in_progress') return;
    const tick = () => {
      const rem = computeRemainingSeconds(submission.startedAtMillis, exam.durationMinutes);
      setRemainingSec(rem);
      if (rem <= 0) {
        void handleSubmit(true);
      }
    };
    tick();
    const id = window.setInterval(tick, 1000);
    return () => window.clearInterval(id);
  }, [submission.id, submission.status, submission.startedAtMillis, exam.durationMinutes, handleSubmit]);

  // Browser anti-cheat monitoring (tab switch / background)
  useEffect(() => {
    if (
      role !== 'student' ||
      submission.status !== 'in_progress' ||
      !settings.antiCheatStrictMode ||
      !settings.autoLockOnSwitch
    ) {
      return;
    }

    const onVisibilityChange = () => {
      if (
        document.visibilityState === 'hidden' &&
        !violationLockInFlightRef.current &&
        !submittingRef.current
      ) {
        violationLockInFlightRef.current = true;
        void recordAntiCheatViolation(db, {
          exam,
          submission: submissionRef.current,
          violationType: 'APP_SWITCH',
        })
          .then(() => {
            onNotify('Anti-Cheat triggered: Tab switch detected. Exam locked pending admin review.');
          })
          .catch(() => {
            violationLockInFlightRef.current = false;
          });
      }
    };

    document.addEventListener('visibilitychange', onVisibilityChange);
    return () => {
      document.removeEventListener('visibilitychange', onVisibilityChange);
    };
  }, [
    db,
    exam,
    submission.id,
    submission.status,
    role,
    settings.antiCheatStrictMode,
    settings.autoLockOnSwitch,
    onNotify,
  ]);

  const answeredCount = useMemo(
    () => Object.keys(answers).filter((k) => Boolean(answers[k])).length,
    [answers]
  );

  const handleSelectOption = async (questionId: string, key: 'A' | 'B' | 'C' | 'D') => {
    blurActiveElement();
    if (submission.status !== 'in_progress') return;
    const nextAnswers = { ...answers, [questionId]: key };
    setAnswers(nextAnswers);
    try {
      await saveSubmissionProgress(db, submission.id, nextAnswers, language);
    } catch {
      // Non-fatal: final submit persists answers
    }
  };

  const handleLanguageToggle = async (nextLang: ExamLanguage) => {
    if (!canSwitchLang) return;
    setLanguage(nextLang);
    if (submission.status === 'in_progress') {
      await saveSubmissionProgress(db, submission.id, answers, nextLang).catch(() => undefined);
    }
  };

  if (submission.status === 'locked') {
    return (
      <div className="card" style={{ maxWidth: 680, margin: '24px auto', textAlign: 'center' }}>
        <div
          style={{
            width: 56,
            height: 56,
            borderRadius: 999,
            background: 'var(--rose-soft)',
            color: 'var(--rose)',
            display: 'inline-flex',
            alignItems: 'center',
            justifyContent: 'center',
            marginBottom: 14,
          }}
        >
          <Lock size={26} />
        </div>
        <h2 style={{ margin: 0 }}>Exam Attempt Locked by Anti-Cheat</h2>
        <p style={{ color: 'var(--text-secondary)', lineHeight: 1.6 }}>
          A tab switch or window departure was recorded for{' '}
          <strong>{displayExamTitle(exam, language)}</strong>. An Administrator can unlock your
          attempt to resume, force-submit it, or mark it failed from the Admin Violation Monitor.
        </p>
        <div className="flex-row" style={{ justifyContent: 'center', marginTop: 18 }}>
          <button type="button" className="btn" onClick={onExit}>
            <ArrowLeft size={16} /> Return to Portal
          </button>
        </div>
      </div>
    );
  }

  if (submission.status === 'submitted' || submission.status === 'evaluated') {
    return (
      <div className="card" style={{ maxWidth: 680, margin: '24px auto', textAlign: 'center' }}>
        <CheckCircle2 size={40} style={{ color: 'var(--emerald)', marginBottom: 12 }} />
        <h2 style={{ margin: 0 }}>Examination Submitted</h2>
        <p style={{ color: 'var(--text-secondary)' }}>
          Status: <strong>{submission.status === 'evaluated' ? 'Evaluated' : 'Submitted - Awaiting Evaluation'}</strong>
        </p>
        <button type="button" className="btn btn-primary" onClick={onExit}>
          <ArrowLeft size={16} /> Back to Dashboard
        </button>
      </div>
    );
  }

  const instructions = displayExamInstructions(exam, language);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      {/* Header Strip */}
      <div className="card flex-between">
        <div className="flex-row">
          <button type="button" className="btn btn-sm" onClick={onExit}>
            <ArrowLeft size={15} /> Exit
          </button>
          <div>
            <div style={{ fontWeight: 700, fontSize: 16 }}>
              {displayExamTitle(exam, language)}
            </div>
            <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
              {exam.subject} · {exam.semester} · {answeredCount}/{questions.length} answered
            </div>
          </div>
        </div>

        <div className="flex-row">
          {canSwitchLang && (
            <div className="flex-row" style={{ gap: 4 }}>
              <Languages size={15} style={{ color: 'var(--sky)' }} />
              <button
                type="button"
                className={`btn btn-sm ${language === 'en' ? 'btn-primary' : ''}`}
                onClick={() => void handleLanguageToggle('en')}
              >
                English
              </button>
              <button
                type="button"
                className={`btn btn-sm ${language === 'bn' ? 'btn-primary' : ''}`}
                onClick={() => void handleLanguageToggle('bn')}
              >
                বাংলা
              </button>
            </div>
          )}

          <div
            className={`badge mono ${remainingSec < 120 ? 'badge-rose' : 'badge-sky'}`}
            style={{ fontSize: 14, padding: '8px 14px' }}
          >
            <Clock size={15} />
            {formatCountdown(remainingSec)}
          </div>
        </div>
      </div>

      {role === 'student' && settings.antiCheatStrictMode && (
        <div className="banner banner-amber">
          <span className="flex-row">
            <AlertTriangle size={16} />
            Anti-Cheat Active: Leaving or switching browser tabs locks your exam automatically.
          </span>
          <span className="badge badge-amber">Strict Mode</span>
        </div>
      )}

      {instructions && (
        <div className="card-elevated" style={{ fontSize: 13, color: 'var(--text-secondary)' }}>
          <strong style={{ color: 'var(--text-primary)' }}>Instructions:</strong> {instructions}
        </div>
      )}

      {/* Main Question Card */}
      {activeQuestion ? (
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="flex-between">
            <span className="badge badge-sky">
              Question {currentIdx + 1} of {questions.length}
            </span>
            <span className="badge badge-indigo">
              {activeQuestion.marks} {activeQuestion.marks === 1 ? 'Mark' : 'Marks'}
            </span>
          </div>

          <div style={{ fontSize: 18, fontWeight: 600, lineHeight: 1.55 }}>
            {language === 'bn'
              ? activeQuestion.questionBn || activeQuestion.questionEn
              : activeQuestion.questionEn || activeQuestion.questionBn}
          </div>

          <div style={{ display: 'grid', gap: 10 }}>
            {activeQuestion.options.map((opt) => {
              const labelText =
                language === 'bn'
                  ? opt.textBn || opt.textEn
                  : opt.textEn || opt.textBn;
              const isSelected = answers[activeQuestion.id] === opt.key;
              return (
                <button
                  key={opt.key}
                  type="button"
                  className={`exam-option ${isSelected ? 'selected' : ''}`}
                  onClick={() => void handleSelectOption(activeQuestion.id, opt.key)}
                >
                  <span
                    className={`badge ${isSelected ? 'badge-sky' : 'badge-indigo'}`}
                    style={{ minWidth: 28, justifyContent: 'center' }}
                  >
                    {opt.key}
                  </span>
                  <span style={{ fontSize: 15, lineHeight: 1.45 }}>{labelText || `Option ${opt.key}`}</span>
                </button>
              );
            })}
          </div>

          <div className="flex-between" style={{ paddingTop: 8 }}>
            <button
              type="button"
              className="btn"
              disabled={currentIdx === 0}
              onClick={() => {
                blurActiveElement();
                setCurrentIdx((i) => Math.max(0, i - 1));
              }}
            >
              Previous
            </button>

            <div className="flex-row">
              {currentIdx < questions.length - 1 ? (
                <button
                  type="button"
                  className="btn btn-primary"
                  onClick={() => {
                    blurActiveElement();
                    setCurrentIdx((i) => Math.min(questions.length - 1, i + 1));
                  }}
                >
                  Next Question
                </button>
              ) : (
                <button
                  type="button"
                  className="btn btn-emerald"
                  disabled={submitting}
                  onClick={() => {
                    blurActiveElement();
                    void handleSubmit(false);
                  }}
                >
                  <Send size={15} />
                  {submitting ? 'Submitting...' : 'Submit Exam'}
                </button>
              )}
            </div>
          </div>
        </div>
      ) : (
        <div className="card">No published questions found for this exam.</div>
      )}

      {/* Question Palette */}
      <div className="card">
        <div className="flex-between" style={{ marginBottom: 12 }}>
          <strong style={{ fontSize: 13 }}>Question Palette</strong>
          <button
            type="button"
            className="btn btn-emerald btn-sm"
            disabled={submitting}
            onClick={() => {
              blurActiveElement();
              void handleSubmit(false);
            }}
          >
            <Send size={14} /> Finish &amp; Submit ({answeredCount}/{questions.length})
          </button>
        </div>
        <div className="flex-row" style={{ gap: 8 }}>
          {questions.map((q, idx) => {
            const isAnswered = Boolean(answers[q.id]);
            const isCurrent = idx === currentIdx;
            return (
              <button
                key={q.id}
                type="button"
                className={`btn btn-sm ${
                  isCurrent ? 'btn-primary' : isAnswered ? 'btn-emerald' : ''
                }`}
                style={{ minWidth: 44, minHeight: 44 }}
                onClick={() => {
                  blurActiveElement();
                  setCurrentIdx(idx);
                }}
              >
                {idx + 1}
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}
