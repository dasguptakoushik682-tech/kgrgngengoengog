import { useEffect, useMemo, useRef, useState } from 'react';
import {
  Award,
  BookOpen,
  Camera,
  CheckCircle2,
  Clock,
  Lock,
  Play,
  Sparkles,
  Trophy,
  UserCheck,
} from 'lucide-react';
import type { Firestore } from 'firebase/firestore';
import type {
  Exam,
  ExamQuestion,
  ExamResult,
  InstituteSettings,
  RankingEntry,
  StudentProfile,
  Submission,
  UserRole,
} from '../types/models';
import {
  CLASS_AND_SEMESTER_PRESETS,
  STUDENT_MOTIVATION_QUOTES,
  displayExamTitle,
  filterExamsBySemester,
} from '../domain/examHelpers';
import {
  fetchQuestionsForExam,
  saveStudentProfile,
  startOrResumeSubmission,
} from '../services/firestoreService';
import { ProfileAvatar } from './StudentDirectoryPanel';

export type StudentTab = 'exams' | 'results' | 'rankings' | 'profile';

interface StudentPortalProps {
  db: Firestore;
  uid: string;
  email: string;
  displayName: string;
  photoUrl?: string;
  uploadingPhoto?: boolean;
  role: UserRole;
  activeTab: StudentTab;
  onChangeTab?: (tab: StudentTab) => void;
  studentProfile: StudentProfile | null;
  exams: Exam[];
  submissions: Submission[];
  results: ExamResult[];
  rankings: RankingEntry[];
  settings: InstituteSettings;
  onUploadPhoto?: (file: File) => void;
  onStartExam: (exam: Exam, questions: ExamQuestion[], sub: Submission) => void;
  onNotify: (msg: string) => void;
}

export function StudentPortal({
  db,
  uid,
  email,
  displayName,
  photoUrl,
  uploadingPhoto = false,
  role,
  activeTab,
  onChangeTab,
  studentProfile,
  exams,
  submissions,
  results,
  rankings,
  onUploadPhoto,
  onStartExam,
  onNotify,
}: StudentPortalProps) {
  const [fullName, setFullName] = useState(studentProfile?.fullName || displayName || '');
  const [semester, setSemester] = useState(studentProfile?.semester || 'Class X');
  const [rollNumber, setRollNumber] = useState(studentProfile?.rollNumber || '');
  const [quoteIdx, setQuoteIdx] = useState(() => new Date().getDate() % STUDENT_MOTIVATION_QUOTES.length);

  const photoInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (studentProfile) {
      setFullName(studentProfile.fullName || displayName || '');
      setSemester(studentProfile.semester || 'Class X');
      setRollNumber(studentProfile.rollNumber || '');
    }
  }, [studentProfile, displayName]);

  const [savingProfile, setSavingProfile] = useState(false);
  const [showAllSemesters, setShowAllSemesters] = useState(role !== 'student');
  const [launchingId, setLaunchingId] = useState<string | null>(null);

  const effectiveSemester = studentProfile?.semester || semester;
  const effectiveName = studentProfile?.fullName || displayName || 'Student';
  const effectivePhotoUrl = studentProfile?.photoUrl || photoUrl || '';
  const activeQuote = STUDENT_MOTIVATION_QUOTES[quoteIdx % STUDENT_MOTIVATION_QUOTES.length];

  const visibleExams = useMemo(() => {
    const base = exams.filter((e) => e.status === 'published' || e.status === 'locked');
    return showAllSemesters ? base : filterExamsBySemester(base, effectiveSemester);
  }, [exams, showAllSemesters, effectiveSemester]);

  const submissionByExamId = useMemo(
    () => new Map(submissions.map((s) => [s.examId, s])),
    [submissions]
  );

  const publishedRankings = useMemo(
    () => rankings.filter((r) => r.published || role !== 'student'),
    [rankings, role]
  );

  const blurActive = () => {
    if (document.activeElement instanceof HTMLElement) {
      document.activeElement.blur();
    }
  };

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!fullName.trim() || !semester.trim()) {
      onNotify('Full Name and Class / Semester are required.');
      return;
    }
    setSavingProfile(true);
    try {
      await saveStudentProfile(db, {
        userId: uid,
        fullName,
        semester,
        rollNumber,
        email,
        photoUrl: effectivePhotoUrl,
      });
      onNotify(`Saved! Your Class is set to ${semester.trim()}.`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to save student profile.');
    } finally {
      setSavingProfile(false);
    }
  };

  const handleBeginExam = async (exam: Exam) => {
    blurActive();
    setLaunchingId(exam.id);
    try {
      if (!studentProfile && role === 'student') {
        await saveStudentProfile(db, {
          userId: uid,
          fullName: effectiveName,
          semester: effectiveSemester,
          rollNumber,
          email,
          photoUrl: effectivePhotoUrl,
        });
      }
      const questions = await fetchQuestionsForExam(db, exam.id, role);
      if (questions.length === 0) {
        onNotify('No published questions available for this examination yet.');
        return;
      }
      const sub = await startOrResumeSubmission(db, {
        exam,
        studentId: uid,
        studentName: effectiveName,
        semester: effectiveSemester,
        language: exam.allowEnglish ? 'en' : 'bn',
      });
      onStartExam(exam, questions, sub);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Could not open examination.');
    } finally {
      setLaunchingId(null);
    }
  };

  const hiddenPhotoInput = onUploadPhoto ? (
    <input
      ref={photoInputRef}
      type="file"
      accept="image/*"
      className="sr-only"
      onChange={(e) => {
        const file = e.target.files?.[0];
        if (file) onUploadPhoto(file);
        e.target.value = '';
      }}
    />
  ) : null;

  if (activeTab === 'profile') {
    return (
      <div className="card" style={{ maxWidth: 720 }}>
        {hiddenPhotoInput}
        <div className="flex-row" style={{ marginBottom: 16 }}>
          <UserCheck size={20} style={{ color: 'var(--sky)' }} />
          <h2 style={{ margin: 0, fontSize: 18 }}>Student Profile &amp; Class Selection</h2>
        </div>

        {/* Profile Photo Upload Card */}
        <div className="card-elevated flex-between" style={{ marginBottom: 18 }}>
          <div className="flex-row" style={{ gap: 14 }}>
            <ProfileAvatar name={effectiveName} photoUrl={effectivePhotoUrl} size={64} />
            <div>
              <div style={{ fontWeight: 700, fontSize: 15 }}>{effectiveName}</div>
              <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                Teachers &amp; Admins can see your profile photo and selected Class.
              </div>
            </div>
          </div>
          {onUploadPhoto && (
            <button
              type="button"
              className="btn btn-sm btn-primary"
              disabled={uploadingPhoto}
              onClick={() => photoInputRef.current?.click()}
            >
              <Camera size={14} />
              {uploadingPhoto ? 'Uploading...' : effectivePhotoUrl ? 'Change Photo' : 'Add Photo'}
            </button>
          )}
        </div>

        <form onSubmit={handleSaveProfile} style={{ display: 'grid', gap: 16 }}>
          <div className="field">
            <label>Full Name</label>
            <input
              className="input"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              placeholder="e.g. Aritra Chatterjee"
              required
            />
          </div>

          <div className="field">
            <label>Select Your Class / Semester *</label>
            <div className="class-chip-row" style={{ marginBottom: 8 }}>
              {CLASS_AND_SEMESTER_PRESETS.map((preset) => (
                <button
                  key={preset}
                  type="button"
                  className={`class-chip ${
                    semester.trim().toLowerCase() === preset.toLowerCase() ? 'active' : ''
                  }`}
                  onClick={() => {
                    blurActive();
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
              placeholder="Or type custom Class / Batch (e.g. Class X Science)"
              required
            />
          </div>

          <div className="grid-2">
            <div className="field">
              <label>Roll Number (Optional)</label>
              <input
                className="input"
                value={rollNumber}
                onChange={(e) => setRollNumber(e.target.value)}
                placeholder="e.g. VSI-2026-042"
              />
            </div>
            <div className="field">
              <label>Email</label>
              <input className="input" value={email} disabled />
            </div>
          </div>

          <div>
            <button type="submit" className="btn btn-primary" disabled={savingProfile}>
              {savingProfile ? 'Saving...' : 'Save Class & Student Profile'}
            </button>
          </div>
        </form>
      </div>
    );
  }

  if (activeTab === 'results') {
    return (
      <div className="card">
        <div className="flex-between" style={{ marginBottom: 16 }}>
          <div className="flex-row">
            <Award size={20} style={{ color: 'var(--emerald)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>My Examination Results</h2>
          </div>
          <span className="badge badge-sky">{results.length} records</span>
        </div>

        {results.length === 0 ? (
          <p style={{ color: 'var(--text-secondary)' }}>
            No examination results yet. Complete an assigned examination to see your scorecard.
          </p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Exam</th>
                  <th>Subject</th>
                  <th>Status</th>
                  <th>Score</th>
                  <th>Percentage</th>
                  <th>Rank</th>
                </tr>
              </thead>
              <tbody>
                {results.map((r) => {
                  const awaiting = !r.published || r.status === 'submitted';
                  return (
                    <tr key={r.id}>
                      <td>
                        <div style={{ fontWeight: 700 }}>{r.examTitle}</div>
                        <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                          {r.semester}
                        </div>
                      </td>
                      <td>{r.subject}</td>
                      <td>
                        {awaiting ? (
                          <span className="badge badge-amber">
                            Submitted - Awaiting Evaluation
                          </span>
                        ) : r.status === 'passed' ? (
                          <span className="badge badge-emerald">Passed</span>
                        ) : (
                          <span className="badge badge-rose">Failed</span>
                        )}
                      </td>
                      <td className="mono">
                        {awaiting ? 'Pending' : `${r.finalMarks.toFixed(1)} / ${r.totalMarks.toFixed(1)}`}
                      </td>
                      <td className="mono">{awaiting ? '—' : `${r.percentage.toFixed(1)}%`}</td>
                      <td className="mono">{awaiting || r.rank <= 0 ? '—' : `#${r.rank}`}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    );
  }

  if (activeTab === 'rankings') {
    return (
      <div className="card">
        <div className="flex-between" style={{ marginBottom: 16 }}>
          <div className="flex-row">
            <Trophy size={20} style={{ color: 'var(--amber)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>My Merit Rankings</h2>
          </div>
          <span className="badge badge-amber">{publishedRankings.length} published</span>
        </div>

        {publishedRankings.length === 0 ? (
          <p style={{ color: 'var(--text-secondary)' }}>
            No published rankings yet. Rankings appear once your submitted exams are evaluated.
          </p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Exam Rank</th>
                  <th>Subject Rank</th>
                  <th>Exam</th>
                  <th>Subject</th>
                  <th>Marks</th>
                  <th>Percentage</th>
                </tr>
              </thead>
              <tbody>
                {publishedRankings.map((r) => (
                  <tr key={r.id}>
                    <td>
                      <span className="badge badge-amber mono">#{r.examRank}</span>
                    </td>
                    <td>
                      <span className="badge badge-sky mono">#{r.subjectRank}</span>
                    </td>
                    <td>
                      <div style={{ fontWeight: 700 }}>{r.examTitle}</div>
                      <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                        {r.studentName}
                        {r.semester ? ` · ${r.semester}` : ''}
                      </div>
                    </td>
                    <td>{r.subject}</td>
                    <td className="mono">
                      {r.finalMarks.toFixed(1)} / {r.totalMarks.toFixed(1)}
                    </td>
                    <td className="mono">{r.percentage.toFixed(1)}%</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    );
  }

  // Assigned Exams View
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      {hiddenPhotoInput}

      {/* Supportive Student Profile & Motivation Hero Card */}
      <div className="motivation-card">
        <div className="flex-between" style={{ gap: 16 }}>
          <div className="flex-row" style={{ gap: 14 }}>
            <ProfileAvatar name={effectiveName} photoUrl={effectivePhotoUrl} size={58} />
            <div>
              <div className="flex-row" style={{ gap: 8 }}>
                <span className="badge badge-emerald">
                  <Sparkles size={11} /> Keep Shining
                </span>
                <span className="badge badge-sky">{effectiveSemester}</span>
              </div>
              <div style={{ fontSize: 18, fontWeight: 800, marginTop: 4 }}>
                Welcome back, {effectiveName}
              </div>
              <div style={{ fontSize: 13, color: 'var(--text-secondary)', marginTop: 4, fontStyle: 'italic' }}>
                &ldquo;{activeQuote.quote}&rdquo;
              </div>
            </div>
          </div>

          <div className="flex-row">
            {onUploadPhoto && (
              <button
                type="button"
                className="btn btn-sm"
                disabled={uploadingPhoto}
                onClick={() => photoInputRef.current?.click()}
              >
                <Camera size={14} />
                {uploadingPhoto ? 'Uploading...' : effectivePhotoUrl ? 'Update Photo' : 'Add Photo'}
              </button>
            )}
            {onChangeTab && (
              <button
                type="button"
                className="btn btn-sm btn-primary"
                onClick={() => onChangeTab('profile')}
              >
                Change Class ({effectiveSemester})
              </button>
            )}
            <button
              type="button"
              className="btn btn-sm"
              onClick={() => setQuoteIdx((i) => i + 1)}
              title="Next inspirational quote"
            >
              Inspire Me
            </button>
          </div>
        </div>
      </div>

      {!studentProfile && role === 'student' && (
        <div className="banner banner-sky">
          <span>
            Complete your student profile and select your Class (<strong>{effectiveSemester}</strong>)
            so your teachers see your profile and class cohort.
          </span>
          {onChangeTab && (
            <button
              type="button"
              className="btn btn-sm btn-primary"
              onClick={() => onChangeTab('profile')}
            >
              Select Class Now
            </button>
          )}
        </div>
      )}

      <div className="kpi-grid">
        <div className="kpi-card">
          <span className="kpi-label">Assigned Exams</span>
          <span className="kpi-value">{visibleExams.length}</span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Completed Attempts</span>
          <span className="kpi-value">
            {submissions.filter((s) => s.status === 'submitted' || s.status === 'evaluated').length}
          </span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">My Class</span>
          <span className="kpi-value" style={{ fontSize: 20 }}>
            {effectiveSemester}
          </span>
        </div>
      </div>

      <div className="card">
        <div className="flex-between" style={{ marginBottom: 16 }}>
          <div className="flex-row">
            <BookOpen size={20} style={{ color: 'var(--sky)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>Assigned Examinations</h2>
          </div>
          <label className="flex-row" style={{ fontSize: 13, cursor: 'pointer' }}>
            <input
              type="checkbox"
              checked={showAllSemesters}
              onChange={(e) => setShowAllSemesters(e.target.checked)}
            />
            Show all classes / semesters
          </label>
        </div>

        {visibleExams.length === 0 ? (
          <p style={{ color: 'var(--text-secondary)' }}>
            {exams.some((e) => e.status === 'published' || e.status === 'locked')
              ? `${exams.filter((e) => e.status === 'published' || e.status === 'locked').length} published exam(s) exist in other classes. Check "Show all classes / semesters" above to view them.`
              : `No published exams found for ${effectiveSemester} yet.`}
          </p>
        ) : (
          <div className="grid-2">
            {visibleExams.map((exam) => {
              const sub = submissionByExamId.get(exam.id);
              const isLockedByExam = exam.status === 'locked';
              const isLockedSub = sub?.status === 'locked';
              const isDone = sub?.status === 'submitted' || sub?.status === 'evaluated';
              return (
                <div
                  key={exam.id}
                  className="card-elevated"
                  style={{ display: 'flex', flexDirection: 'column', gap: 12 }}
                >
                  <div className="flex-between">
                    <span className="badge badge-sky">{exam.subject}</span>
                    <span className="badge badge-indigo">{exam.semester}</span>
                  </div>
                  <div>
                    <h3 style={{ margin: 0, fontSize: 16 }}>{displayExamTitle(exam)}</h3>
                    {exam.titleBn && exam.allowBengali && exam.allowEnglish && (
                      <div style={{ fontSize: 13, color: 'var(--text-secondary)', marginTop: 4 }}>
                        {exam.titleBn}
                      </div>
                    )}
                  </div>

                  <div className="flex-row" style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                    <span className="flex-row" style={{ gap: 4 }}>
                      <Clock size={14} /> {exam.durationMinutes} min
                    </span>
                    <span>· {exam.questionCount} Questions</span>
                    <span>· {exam.totalMarks} Marks</span>
                  </div>

                  <div className="flex-between" style={{ marginTop: 'auto', paddingTop: 6 }}>
                    {isLockedSub ? (
                      <span className="badge badge-rose">
                        <Lock size={12} /> Locked (Violation)
                      </span>
                    ) : isDone ? (
                      <span className="badge badge-emerald">
                        <CheckCircle2 size={12} /> {sub?.status === 'evaluated' ? 'Evaluated' : 'Submitted'}
                      </span>
                    ) : isLockedByExam ? (
                      <span className="badge badge-amber">Exam Closed</span>
                    ) : (
                      <span className="badge badge-sky">
                        {exam.allowEnglish && exam.allowBengali
                          ? 'EN + বাংলা'
                          : exam.allowBengali
                          ? 'বাংলা Only'
                          : 'English Only'}
                      </span>
                    )}

                    <button
                      type="button"
                      className={`btn btn-sm ${isDone || isLockedSub ? '' : 'btn-primary'}`}
                      disabled={launchingId === exam.id || (isLockedByExam && !sub)}
                      onClick={() => void handleBeginExam(exam)}
                    >
                      <Play size={14} />
                      {launchingId === exam.id
                        ? 'Opening...'
                        : isDone || isLockedSub
                        ? 'View Status'
                        : sub?.status === 'in_progress'
                        ? 'Resume Exam'
                        : 'Start Exam'}
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
}
