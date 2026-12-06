import { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  Award,
  BarChart3,
  CheckCircle2,
  Download,
  FileBarChart,
  HardDrive,
  PlusCircle,
  Printer,
  RefreshCw,
  Settings as SettingsIcon,
  ShieldAlert,
  Trash2,
  Trophy,
  Unlock,
  UserPlus,
  Users,
} from 'lucide-react';
import type { Firestore } from 'firebase/firestore';
import type { FirebaseStorage } from 'firebase/storage';
import type {
  AdminInvite,
  Exam,
  ExamReport,
  ExamResult,
  InstituteSettings,
  QuestionBankItem,
  RankingEntry,
  StorageDiagnosticReport,
  StudentProfile,
  Submission,
  TeacherProfile,
  UserProfile,
  UserRole,
  ViolationRecord,
} from '../types/models';
import { buildRankingsCsv, displayExamTitle } from '../domain/examHelpers';
import {
  assignUserRole,
  cascadeDeleteExam,
  clearAllViolations,
  createExamReport,
  deleteViolationRecord,
  evaluateSubmissionsForExam,
  inviteAdminByEmail,
  overrideResultMarks,
  removeAdminInvite,
  resolveViolation,
  runStorageDiagnosticTest,
  saveInstituteSettings,
  updateExamStatus,
} from '../services/firestoreService';
import { ProfileAvatar, StudentDirectoryPanel } from './StudentDirectoryPanel';
import { TeacherPortal } from './TeacherPortal';

export type AdminTab =
  | 'dashboard'
  | 'create_exam'
  | 'students'
  | 'users'
  | 'exams'
  | 'results'
  | 'rankings'
  | 'violations'
  | 'reports'
  | 'settings';

interface AdminPortalProps {
  db: Firestore;
  storage: FirebaseStorage;
  uid: string;
  adminName: string;
  activeTab: AdminTab;
  onChangeTab: (tab: AdminTab) => void;
  users: UserProfile[];
  teachers: TeacherProfile[];
  students: StudentProfile[];
  adminInvites: AdminInvite[];
  exams: Exam[];
  submissions: Submission[];
  results: ExamResult[];
  rankings: RankingEntry[];
  violations: ViolationRecord[];
  reports: ExamReport[];
  questionBank: QuestionBankItem[];
  settings: InstituteSettings;
  onNotify: (msg: string) => void;
}

export function AdminPortal({
  db,
  storage,
  uid,
  adminName,
  activeTab,
  onChangeTab,
  users,
  teachers,
  students,
  adminInvites,
  exams,
  submissions,
  results,
  rankings,
  violations,
  reports,
  questionBank,
  settings,
  onNotify,
}: AdminPortalProps) {
  // Override Marks Modal State
  const [overrideTarget, setOverrideTarget] = useState<ExamResult | null>(null);
  const [overrideMode, setOverrideMode] = useState<'Increase Marks' | 'Decrease Marks'>(
    'Increase Marks'
  );
  const [overrideAmount, setOverrideAmount] = useState('1');
  const [overrideReason, setOverrideReason] = useState('');
  const [savingOverride, setSavingOverride] = useState(false);

  // Filters
  const [rankingExamFilter, setRankingExamFilter] = useState('');
  const [rankingSubjectFilter, setRankingSubjectFilter] = useState('');
  const [resultExamFilter, setResultExamFilter] = useState('');
  const [departmentInput, setDepartmentInput] = useState<Record<string, string>>({});

  // Reports Generator
  const [reportType, setReportType] = useState<ExamReport['reportType']>('exam');
  const [reportTitle, setReportTitle] = useState('');
  const [reportExamId, setReportExamId] = useState('');

  // Settings form state
  const [settingsDraft, setSettingsDraft] = useState<InstituteSettings>(settings);

  useEffect(() => {
    setSettingsDraft(settings);
  }, [settings]);
  const [savingSettings, setSavingSettings] = useState(false);

  // Storage Diagnostic State
  const [storageDiag, setStorageDiag] = useState<StorageDiagnosticReport | null>(null);
  const [diagRunning, setDiagRunning] = useState(false);

  // Admin Invite State
  const [inviteAdminEmail, setInviteAdminEmail] = useState('');
  const [inviteAdminName, setInviteAdminName] = useState('');
  const [invitingAdmin, setInvitingAdmin] = useState(false);

  const pendingSubmissions = useMemo(
    () => submissions.filter((s) => s.status === 'submitted'),
    [submissions]
  );
  const lockedViolations = useMemo(
    () => violations.filter((v) => v.status === 'locked'),
    [violations]
  );

  const examById = useMemo(() => new Map(exams.map((e) => [e.id, e])), [exams]);

  const filteredRankings = useMemo(() => {
    return rankings.filter((r) => {
      if (rankingExamFilter && r.examId !== rankingExamFilter) return false;
      if (rankingSubjectFilter && r.subject !== rankingSubjectFilter) return false;
      return true;
    });
  }, [rankings, rankingExamFilter, rankingSubjectFilter]);

  const distinctSubjects = useMemo(
    () => Array.from(new Set(rankings.map((r) => r.subject).filter(Boolean))),
    [rankings]
  );

  const handleExportCsv = () => {
    const csv = buildRankingsCsv(filteredRankings);
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `vidyasagar_rankings_${new Date().toISOString().slice(0, 10)}.csv`;
    a.rel = 'noopener';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  const handleOverrideSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!overrideTarget) return;
    const amt = Number.parseFloat(overrideAmount);
    if (!Number.isFinite(amt) || amt < 0) {
      onNotify('Enter a valid non-negative marks delta.');
      return;
    }
    setSavingOverride(true);
    try {
      const targetExam = examById.get(overrideTarget.examId);
      await overrideResultMarks(db, {
        result: overrideTarget,
        mode: overrideMode,
        amount: amt,
        reason: overrideReason,
        adminName,
        adminId: uid,
        passPercentage: targetExam?.passPercentage ?? settings.passPercentage,
      });
      setOverrideTarget(null);
      setOverrideReason('');
      onNotify('Marks overridden & rankings recalculated.');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to override marks.');
    } finally {
      setSavingOverride(false);
    }
  };

  const handleGenerateReport = async (e: React.FormEvent) => {
    e.preventDefault();
    const targetResults = reportExamId
      ? results.filter((r) => r.examId === reportExamId)
      : results;
    const participants = targetResults.length;
    const avgPct =
      participants > 0
        ? targetResults.reduce((acc, r) => acc + r.percentage, 0) / participants
        : 0;
    const highest =
      participants > 0 ? Math.max(...targetResults.map((r) => r.finalMarks)) : 0;
    const selectedExam = examById.get(reportExamId);

    try {
      await createExamReport(db, {
        reportType,
        title:
          reportTitle.trim() ||
          `${reportType.toUpperCase()} Academic Summary (${new Date().toLocaleDateString()})`,
        examId: reportExamId,
        semester: selectedExam?.semester ?? '',
        summaryText: `Participants: ${participants} | Average: ${avgPct.toFixed(
          1
        )}% | Highest Marks: ${highest.toFixed(1)} | Pending Violations: ${
          lockedViolations.length
        }`,
        totalParticipants: participants,
        averagePercentage: avgPct,
        highestMarks: highest,
        createdBy: uid,
      });
      setReportTitle('');
      onNotify('Academic report saved to Firestore.');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to generate report.');
    }
  };

  if (activeTab === 'create_exam') {
    return (
      <TeacherPortal
        db={db}
        storage={storage}
        uid={uid}
        teacherName={adminName}
        role="admin"
        activeTab="builder"
        onChangeTab={(nextTab) => {
          if (nextTab === 'exams') onChangeTab('exams');
          else if (nextTab === 'students') onChangeTab('students');
          else onChangeTab('create_exam');
        }}
        exams={exams}
        submissions={submissions}
        results={results}
        questionBank={questionBank}
        students={students}
        settings={settings}
        onNotify={onNotify}
      />
    );
  }

  if (activeTab === 'students') {
    return (
      <StudentDirectoryPanel
        students={students}
        submissions={submissions}
        results={results}
        title="Students by Class (Admin Directory)"
      />
    );
  }

  if (activeTab === 'users') {
    const teacherMap = new Map(teachers.map((t) => [t.userId, t]));
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        {/* Add Administrator Invite Card */}
        <div className="card">
          <div className="flex-between" style={{ marginBottom: 12 }}>
            <div className="flex-row">
              <UserPlus size={20} style={{ color: 'var(--emerald)' }} />
              <h2 style={{ margin: 0, fontSize: 18 }}>Add Administrator</h2>
            </div>
            <span className="badge badge-emerald">{adminInvites.length} Pending Invite(s)</span>
          </div>
          <p style={{ margin: '0 0 14px', fontSize: 13, color: 'var(--text-secondary)' }}>
            Enter a Google email to grant Administrator access. Existing accounts are promoted
            immediately; new accounts become Admin automatically on first Google Sign-In.
          </p>

          <form
            onSubmit={async (e) => {
              e.preventDefault();
              setInvitingAdmin(true);
              try {
                const outcome = await inviteAdminByEmail(db, {
                  email: inviteAdminEmail,
                  fullName: inviteAdminName,
                  invitedByUid: uid,
                  allUsers: users,
                });
                onNotify(
                  outcome === 'promoted_existing'
                    ? `${inviteAdminEmail.trim()} promoted to Administrator immediately.`
                    : `Admin invite saved for ${inviteAdminEmail.trim().toLowerCase()}.`
                );
                setInviteAdminEmail('');
                setInviteAdminName('');
              } catch (err) {
                onNotify(err instanceof Error ? err.message : 'Failed to invite admin.');
              } finally {
                setInvitingAdmin(false);
              }
            }}
            className="grid-3"
          >
            <div className="field">
              <label>Administrator Name</label>
              <input
                className="input"
                value={inviteAdminName}
                onChange={(e) => setInviteAdminName(e.target.value)}
                placeholder="e.g. Subhajit Sen"
              />
            </div>
            <div className="field">
              <label>Google Email *</label>
              <input
                type="email"
                className="input"
                value={inviteAdminEmail}
                onChange={(e) => setInviteAdminEmail(e.target.value)}
                placeholder="admin.partner@gmail.com"
                required
              />
            </div>
            <div className="field" style={{ justifyContent: 'flex-end' }}>
              <button type="submit" className="btn btn-emerald" disabled={invitingAdmin}>
                <UserPlus size={15} />
                {invitingAdmin ? 'Adding Admin...' : 'Add Admin'}
              </button>
            </div>
          </form>

          {adminInvites.length > 0 && (
            <div style={{ marginTop: 14, display: 'grid', gap: 8 }}>
              <div style={{ fontSize: 12, fontWeight: 700, color: 'var(--text-secondary)' }}>
                Invited Administrators ({adminInvites.length})
              </div>
              {adminInvites.map((inv) => (
                <div key={inv.email} className="card-elevated flex-between" style={{ padding: '10px 14px' }}>
                  <div>
                    <div style={{ fontWeight: 700, fontSize: 13 }}>{inv.fullName || inv.email}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>{inv.email}</div>
                  </div>
                  <button
                    type="button"
                    className="btn btn-sm btn-danger"
                    onClick={() =>
                      void removeAdminInvite(db, inv.email)
                        .then(() => onNotify(`Removed invite for ${inv.email}.`))
                        .catch((err) => onNotify(String(err)))
                    }
                    title="Revoke Invite"
                  >
                    <Trash2 size={13} /> Revoke
                  </button>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="card">
          <div className="flex-between" style={{ marginBottom: 16 }}>
            <div className="flex-row">
              <Users size={20} style={{ color: 'var(--sky)' }} />
              <h2 style={{ margin: 0, fontSize: 18 }}>
                User Directory &amp; Role Governance ({users.length})
              </h2>
            </div>
            <span className="badge badge-indigo">
              {teachers.length} Faculty · {students.length} Students
            </span>
          </div>

          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>User</th>
                  <th>Current Role</th>
                  <th>Department</th>
                  <th>Assign Role</th>
                </tr>
              </thead>
              <tbody>
                {users.map((u) => {
                  const t = teacherMap.get(u.userId);
                  const dept = departmentInput[u.userId] ?? t?.department ?? 'Academic Faculty';
                  return (
                    <tr key={u.userId}>
                      <td>
                        <div className="flex-row" style={{ gap: 10 }}>
                          <ProfileAvatar name={u.displayName} photoUrl={u.photoUrl} size={36} />
                          <div>
                            <div style={{ fontWeight: 700 }}>{u.displayName}</div>
                            <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                              {u.email}
                            </div>
                          </div>
                        </div>
                      </td>
                      <td>
                        <span
                          className={`badge ${
                            u.role === 'admin'
                              ? 'badge-rose'
                              : u.role === 'teacher'
                              ? 'badge-sky'
                              : 'badge-emerald'
                          }`}
                        >
                          {u.role}
                        </span>
                      </td>
                      <td>
                        <input
                          className="input"
                          style={{ padding: '6px 8px', fontSize: 12, maxWidth: 180 }}
                          value={dept}
                          onChange={(e) =>
                            setDepartmentInput((prev) => ({ ...prev, [u.userId]: e.target.value }))
                          }
                        />
                      </td>
                      <td>
                        <div className="flex-row">
                          {(['student', 'teacher', 'admin'] as UserRole[]).map((r) => (
                            <button
                              key={r}
                              type="button"
                              className={`btn btn-sm ${u.role === r ? 'btn-primary' : ''}`}
                              disabled={u.role === r}
                              onClick={() =>
                                void assignUserRole(db, u, r, dept)
                                  .then(() => onNotify(`Updated ${u.displayName} to ${r}.`))
                                  .catch((err) => onNotify(String(err)))
                              }
                            >
                              {r}
                            </button>
                          ))}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    );
  }

  if (activeTab === 'exams') {
    return (
      <div className="card">
        <div className="flex-between" style={{ marginBottom: 16 }}>
          <h2 style={{ margin: 0, fontSize: 18 }}>All Examinations Monitor ({exams.length})</h2>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => onChangeTab('create_exam')}
          >
            <PlusCircle size={16} /> Create Exam / OCR
          </button>
        </div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Exam Title</th>
                <th>Faculty</th>
                <th>Semester</th>
                <th>Size</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {exams.map((exam) => (
                <tr key={exam.id}>
                  <td>
                    <div style={{ fontWeight: 700 }}>{displayExamTitle(exam)}</div>
                    <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>{exam.subject}</div>
                  </td>
                  <td>{exam.teacherName}</td>
                  <td>{exam.semester}</td>
                  <td className="mono">
                    {exam.questionCount} Qs · {exam.totalMarks}M
                  </td>
                  <td>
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
                  </td>
                  <td>
                    <div className="flex-row">
                      {exam.status !== 'published' && (
                        <button
                          type="button"
                          className="btn btn-sm btn-emerald"
                          onClick={() =>
                            void updateExamStatus(db, exam.id, 'published').then(() =>
                              onNotify('Exam published.')
                            )
                          }
                        >
                          Publish
                        </button>
                      )}
                      {exam.status === 'published' && (
                        <button
                          type="button"
                          className="btn btn-sm btn-amber"
                          onClick={() =>
                            void updateExamStatus(db, exam.id, 'locked').then(() =>
                              onNotify('Exam locked.')
                            )
                          }
                        >
                          Lock
                        </button>
                      )}
                      <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() =>
                          void evaluateSubmissionsForExam(db, exam.id).then((c) =>
                            onNotify(`Evaluated ${c} pending submission(s).`)
                          )
                        }
                      >
                        Evaluate
                      </button>
                      <button
                        type="button"
                        className="btn btn-sm btn-danger"
                        onClick={() => {
                          if (
                            window.confirm(
                              `Delete "${displayExamTitle(
                                exam
                              )}" and cascade delete all questions, submissions, results, rankings, and violations?`
                            )
                          ) {
                            void cascadeDeleteExam(db, exam.id).then(() =>
                              onNotify('Exam and related records deleted from Firestore.')
                            );
                          }
                        }}
                      >
                        <Trash2 size={14} />
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    );
  }

  if (activeTab === 'results') {
    const filtered = resultExamFilter
      ? results.filter((r) => r.examId === resultExamFilter)
      : results;

    return (
      <>
        <div className="card">
          <div className="flex-between" style={{ marginBottom: 16 }}>
            <div className="flex-row">
              <Award size={20} style={{ color: 'var(--emerald)' }} />
              <h2 style={{ margin: 0, fontSize: 18 }}>
                Result Monitoring &amp; Marks Override ({filtered.length})
              </h2>
            </div>
            <select
              className="select"
              style={{ maxWidth: 260 }}
              value={resultExamFilter}
              onChange={(e) => setResultExamFilter(e.target.value)}
            >
              <option value="">All Examinations</option>
              {exams.map((ex) => (
                <option key={ex.id} value={ex.id}>
                  {displayExamTitle(ex)}
                </option>
              ))}
            </select>
          </div>

          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Student</th>
                  <th>Exam</th>
                  <th>Status</th>
                  <th>Score</th>
                  <th>%</th>
                  <th>Rank</th>
                  <th>Overrides</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((r) => (
                  <tr key={r.id}>
                    <td>
                      <div style={{ fontWeight: 700 }}>{r.studentName}</div>
                      <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                        {r.semester}
                      </div>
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
                    <td className="mono">{r.overrideLogs.length}</td>
                    <td>
                      <button
                        type="button"
                        className="btn btn-sm btn-primary"
                        onClick={() => {
                          setOverrideTarget(r);
                          setOverrideAmount('1');
                          setOverrideReason('');
                        }}
                      >
                        Override Marks
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>

        {overrideTarget && (
          <div className="modal-backdrop">
            <div className="modal-card">
              <h3 style={{ margin: '0 0 6px' }}>Override Marks — {overrideTarget.studentName}</h3>
              <p style={{ margin: '0 0 14px', fontSize: 13, color: 'var(--text-secondary)' }}>
                Current score: {overrideTarget.finalMarks.toFixed(1)} /{' '}
                {overrideTarget.totalMarks.toFixed(1)} ({overrideTarget.examTitle})
              </p>

              <form onSubmit={handleOverrideSubmit} style={{ display: 'grid', gap: 12 }}>
                <div className="grid-2">
                  <div className="field">
                    <label>Mode</label>
                    <select
                      className="select"
                      value={overrideMode}
                      onChange={(e) =>
                        setOverrideMode(e.target.value as 'Increase Marks' | 'Decrease Marks')
                      }
                    >
                      <option value="Increase Marks">Increase Marks</option>
                      <option value="Decrease Marks">Decrease Marks</option>
                    </select>
                  </div>
                  <div className="field">
                    <label>Delta Amount</label>
                    <input
                      type="number"
                      step="0.5"
                      min="0"
                      className="input"
                      value={overrideAmount}
                      onChange={(e) => setOverrideAmount(e.target.value)}
                      required
                    />
                  </div>
                </div>
                <div className="field">
                  <label>Audit Reason (Mandatory)</label>
                  <input
                    className="input"
                    value={overrideReason}
                    onChange={(e) => setOverrideReason(e.target.value)}
                    placeholder="e.g. Grace mark for ambiguous printing in Q4"
                    required
                  />
                </div>

                {overrideTarget.overrideLogs.length > 0 && (
                  <div className="card-elevated" style={{ fontSize: 12 }}>
                    <strong>Audit History ({overrideTarget.overrideLogs.length})</strong>
                    {overrideTarget.overrideLogs.slice(-3).map((log, i) => (
                      <div key={i} style={{ marginTop: 4, color: 'var(--text-secondary)' }}>
                        {log.mode} ({log.delta >= 0 ? `+${log.delta}` : log.delta}): &ldquo;
                        {log.reason}&rdquo; by {log.adminName}
                      </div>
                    ))}
                  </div>
                )}

                <div className="flex-row" style={{ justifyContent: 'flex-end', marginTop: 6 }}>
                  <button
                    type="button"
                    className="btn"
                    onClick={() => setOverrideTarget(null)}
                  >
                    Cancel
                  </button>
                  <button type="submit" className="btn btn-primary" disabled={savingOverride}>
                    {savingOverride ? 'Saving...' : 'Apply & Recalculate Ranks'}
                  </button>
                </div>
              </form>
            </div>
          </div>
        )}
      </>
    );
  }

  if (activeTab === 'rankings') {
    return (
      <div className="card">
        <div className="flex-between" style={{ marginBottom: 16 }}>
          <div className="flex-row">
            <Trophy size={20} style={{ color: 'var(--amber)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>
              Merit Rankings Leaderboard ({filteredRankings.length})
            </h2>
          </div>
          <div className="flex-row no-print">
            <select
              className="select"
              style={{ maxWidth: 200 }}
              value={rankingExamFilter}
              onChange={(e) => setRankingExamFilter(e.target.value)}
            >
              <option value="">All Exams</option>
              {exams.map((e) => (
                <option key={e.id} value={e.id}>
                  {displayExamTitle(e)}
                </option>
              ))}
            </select>
            <select
              className="select"
              style={{ maxWidth: 180 }}
              value={rankingSubjectFilter}
              onChange={(e) => setRankingSubjectFilter(e.target.value)}
            >
              <option value="">All Subjects</option>
              {distinctSubjects.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>
            <button type="button" className="btn btn-sm btn-primary" onClick={handleExportCsv}>
              <Download size={14} /> CSV
            </button>
            <button type="button" className="btn btn-sm" onClick={() => window.print()}>
              <Printer size={14} /> Print
            </button>
          </div>
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Exam Rank</th>
                <th>Subject Rank</th>
                <th>Student</th>
                <th>Exam</th>
                <th>Subject</th>
                <th>Marks</th>
                <th>Percentage</th>
              </tr>
            </thead>
            <tbody>
              {filteredRankings.map((r) => (
                <tr key={r.id}>
                  <td>
                    <span className="badge badge-amber mono">#{r.examRank}</span>
                  </td>
                  <td>
                    <span className="badge badge-sky mono">#{r.subjectRank}</span>
                  </td>
                  <td style={{ fontWeight: 700 }}>{r.studentName}</td>
                  <td>{r.examTitle}</td>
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
      </div>
    );
  }

  if (activeTab === 'violations') {
    return (
      <div className="card">
        <div className="flex-between" style={{ marginBottom: 16 }}>
          <div className="flex-row">
            <ShieldAlert size={20} style={{ color: 'var(--rose)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>
              Anti-Cheat Violation Management ({violations.length})
            </h2>
          </div>
          {violations.length > 0 && (
            <button
              type="button"
              className="btn btn-sm btn-danger"
              onClick={() => {
                if (window.confirm('Clear all violation records and unlock affected attempts?')) {
                  void clearAllViolations(db).then((n) =>
                    onNotify(`Cleared ${n} violation record(s).`)
                  );
                }
              }}
            >
              Clear All Violations
            </button>
          )}
        </div>

        {violations.length === 0 ? (
          <p style={{ color: 'var(--text-secondary)' }}>No anti-cheat violations recorded.</p>
        ) : (
          <div style={{ display: 'grid', gap: 12 }}>
            {violations.map((v) => {
              const exam = examById.get(v.examId);
              return (
                <div key={v.id} className="card-elevated flex-between">
                  <div>
                    <div className="flex-row" style={{ marginBottom: 4 }}>
                      <span
                        className={`badge ${
                          v.status === 'locked'
                            ? 'badge-rose'
                            : v.status === 'unlocked'
                            ? 'badge-emerald'
                            : 'badge-amber'
                        }`}
                      >
                        {v.status}
                      </span>
                      <span className="badge badge-indigo">{v.violationType}</span>
                    </div>
                    <div style={{ fontWeight: 700 }}>
                      {v.studentName} — {v.examTitle}
                    </div>
                    <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                      {v.semester} · Submission: <span className="mono">{v.submissionId}</span>
                    </div>
                  </div>
                  <div className="flex-row">
                    <button
                      type="button"
                      className="btn btn-sm btn-emerald"
                      onClick={() =>
                        void resolveViolation(db, { violation: v, action: 'unlock', exam }).then(
                          () => onNotify(`Unlocked ${v.studentName} to continue exam.`)
                        )
                      }
                    >
                      <Unlock size={13} /> Unlock / Continue
                    </button>
                    <button
                      type="button"
                      className="btn btn-sm btn-primary"
                      onClick={() =>
                        void resolveViolation(db, { violation: v, action: 'submit', exam }).then(
                          () => onNotify(`Submitted ${v.studentName}'s attempt.`)
                        )
                      }
                    >
                      Force Submit
                    </button>
                    <button
                      type="button"
                      className="btn btn-sm btn-amber"
                      onClick={() =>
                        void resolveViolation(db, { violation: v, action: 'fail', exam }).then(() =>
                          onNotify(`Marked ${v.studentName} failed due to malpractice.`)
                        )
                      }
                    >
                      Mark Failed
                    </button>
                    <button
                      type="button"
                      className="btn btn-sm btn-danger"
                      onClick={() =>
                        void deleteViolationRecord(db, v).then(() =>
                          onNotify('Violation entry deleted.')
                        )
                      }
                    >
                      <Trash2 size={13} />
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    );
  }

  if (activeTab === 'reports') {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        <div className="card">
          <div className="flex-row" style={{ marginBottom: 14 }}>
            <FileBarChart size={20} style={{ color: 'var(--sky)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>Generate Academic Report</h2>
          </div>
          <form onSubmit={handleGenerateReport} className="grid-3">
            <div className="field">
              <label>Report Type</label>
              <select
                className="select"
                value={reportType}
                onChange={(e) => setReportType(e.target.value as ExamReport['reportType'])}
              >
                <option value="exam">Exam Performance</option>
                <option value="subject">Subject Analytics</option>
                <option value="ranking">Merit Ranking Digest</option>
                <option value="student">Student Cohort</option>
              </select>
            </div>
            <div className="field">
              <label>Filter by Exam (Optional)</label>
              <select
                className="select"
                value={reportExamId}
                onChange={(e) => setReportExamId(e.target.value)}
              >
                <option value="">All Exams</option>
                {exams.map((ex) => (
                  <option key={ex.id} value={ex.id}>
                    {displayExamTitle(ex)}
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label>Report Title</label>
              <input
                className="input"
                value={reportTitle}
                onChange={(e) => setReportTitle(e.target.value)}
                placeholder="e.g. Semester 1 Final Summary"
              />
            </div>
            <div>
              <button type="submit" className="btn btn-primary">
                Save Report to Firestore
              </button>
            </div>
          </form>
        </div>

        <div className="card">
          <h3 style={{ margin: '0 0 12px' }}>Saved Academic Reports ({reports.length})</h3>
          <div style={{ display: 'grid', gap: 10 }}>
            {reports.map((rep) => (
              <div key={rep.id} className="card-elevated flex-between">
                <div>
                  <div className="flex-row" style={{ marginBottom: 4 }}>
                    <span className="badge badge-sky">{rep.reportType}</span>
                    {rep.semester && <span className="badge badge-indigo">{rep.semester}</span>}
                  </div>
                  <div style={{ fontWeight: 700 }}>{rep.title}</div>
                  <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 4 }}>
                    {rep.summaryText}
                  </div>
                </div>
                <div className="mono" style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                  {rep.totalParticipants} students · {rep.averagePercentage.toFixed(1)}% avg
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>
    );
  }

  if (activeTab === 'settings') {
    return (
      <div className="card" style={{ maxWidth: 680 }}>
        <div className="flex-row" style={{ marginBottom: 16 }}>
          <SettingsIcon size={20} style={{ color: 'var(--sky)' }} />
          <h2 style={{ margin: 0, fontSize: 18 }}>Institute Configuration (Shared Live)</h2>
        </div>

        <div style={{ display: 'grid', gap: 14 }}>
          <div className="field">
            <label>Institute Name</label>
            <input
              className="input"
              value={settingsDraft.instituteName}
              onChange={(e) =>
                setSettingsDraft((s) => ({ ...s, instituteName: e.target.value }))
              }
            />
          </div>
          <div className="grid-2">
            <div className="field">
              <label>Default Exam Duration (Minutes)</label>
              <input
                type="number"
                className="input"
                value={settingsDraft.defaultDurationMinutes}
                onChange={(e) =>
                  setSettingsDraft((s) => ({
                    ...s,
                    defaultDurationMinutes: Number(e.target.value) || 30,
                  }))
                }
              />
            </div>
            <div className="field">
              <label>Default Pass Percentage (%)</label>
              <input
                type="number"
                className="input"
                value={settingsDraft.passPercentage}
                onChange={(e) =>
                  setSettingsDraft((s) => ({
                    ...s,
                    passPercentage: Number(e.target.value) || 40,
                  }))
                }
              />
            </div>
          </div>

          <label className="flex-row" style={{ cursor: 'pointer' }}>
            <input
              type="checkbox"
              checked={settingsDraft.antiCheatStrictMode}
              onChange={(e) =>
                setSettingsDraft((s) => ({ ...s, antiCheatStrictMode: e.target.checked }))
              }
            />
            Enable Anti-Cheat Strict Monitoring
          </label>

          <label className="flex-row" style={{ cursor: 'pointer' }}>
            <input
              type="checkbox"
              checked={settingsDraft.autoLockOnSwitch}
              onChange={(e) =>
                setSettingsDraft((s) => ({ ...s, autoLockOnSwitch: e.target.checked }))
              }
            />
            Auto-Lock Exam on App/Tab Switch
          </label>

          <label className="flex-row" style={{ cursor: 'pointer' }}>
            <input
              type="checkbox"
              checked={settingsDraft.autoTranslateBilingual}
              onChange={(e) =>
                setSettingsDraft((s) => ({ ...s, autoTranslateBilingual: e.target.checked }))
              }
            />
            Auto-Translate General Exams (English ↔ বাংলা)
          </label>

          <div>
            <button
              type="button"
              className="btn btn-primary"
              disabled={savingSettings}
              onClick={() => {
                setSavingSettings(true);
                void saveInstituteSettings(db, settingsDraft)
                  .then(() => onNotify('Institute settings saved to Firestore.'))
                  .catch((err) => onNotify(String(err)))
                  .finally(() => setSavingSettings(false));
              }}
            >
              {savingSettings ? 'Saving...' : 'Save Institute Settings'}
            </button>
          </div>
        </div>
      </div>
    );
  }

  // Executive Dashboard
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div className="kpi-grid">
        <div className="kpi-card">
          <span className="kpi-label">Registered Students</span>
          <span className="kpi-value">{students.length}</span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Active Faculty</span>
          <span className="kpi-value">{teachers.length}</span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Total Exams</span>
          <span className="kpi-value">{exams.length}</span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Pending Evaluations</span>
          <span className="kpi-value" style={{ color: 'var(--amber)' }}>
            {pendingSubmissions.length}
          </span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Locked Violations</span>
          <span className="kpi-value" style={{ color: 'var(--rose)' }}>
            {lockedViolations.length}
          </span>
        </div>
        <div className="kpi-card">
          <span className="kpi-label">Published Results</span>
          <span className="kpi-value" style={{ color: 'var(--emerald)' }}>
            {results.filter((r) => r.published).length}
          </span>
        </div>
      </div>

      <div className="grid-2">
        <div className="card">
          <div className="flex-between" style={{ marginBottom: 12 }}>
            <h3 style={{ margin: 0, display: 'flex', alignItems: 'center', gap: 8 }}>
              <BarChart3 size={18} style={{ color: 'var(--sky)' }} /> Quick Governance
            </h3>
          </div>
          <div className="flex-row">
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => onChangeTab('create_exam')}
            >
              <PlusCircle size={14} /> Create Exam / OCR
            </button>
            <button type="button" className="btn" onClick={() => onChangeTab('students')}>
              <Users size={14} /> Students by Class ({students.length})
            </button>
            <button type="button" className="btn" onClick={() => onChangeTab('users')}>
              <UserPlus size={14} /> Add Admin &amp; Roles
            </button>
            <button type="button" className="btn" onClick={() => onChangeTab('violations')}>
              <AlertTriangle size={14} /> Review Violations ({lockedViolations.length})
            </button>
            <button type="button" className="btn" onClick={() => onChangeTab('rankings')}>
              <Trophy size={14} /> Rankings &amp; CSV
            </button>
            <button
              type="button"
              className="btn btn-emerald"
              onClick={() => {
                Promise.all(
                  Array.from(new Set(pendingSubmissions.map((s) => s.examId))).map((examId) =>
                    evaluateSubmissionsForExam(db, examId)
                  )
                )
                  .then((counts) =>
                    onNotify(
                      `Auto-evaluated ${counts.reduce((a, b) => a + b, 0)} pending submission(s).`
                    )
                  )
                  .catch((err) => onNotify(String(err)));
              }}
            >
              <RefreshCw size={14} /> Evaluate All Pending
            </button>
          </div>
        </div>

        <div className="card">
          <div className="flex-between" style={{ marginBottom: 10 }}>
            <h3 style={{ margin: 0, display: 'flex', alignItems: 'center', gap: 8 }}>
              <HardDrive size={18} style={{ color: 'var(--emerald)' }} /> Firebase Storage Check
            </h3>
            <button
              type="button"
              className="btn btn-sm btn-emerald"
              disabled={diagRunning}
              onClick={() => {
                setDiagRunning(true);
                void runStorageDiagnosticTest(storage, uid)
                  .then((res) => setStorageDiag(res))
                  .finally(() => setDiagRunning(false));
              }}
            >
              {diagRunning ? 'Testing...' : 'Test Cloud Storage'}
            </button>
          </div>
          {storageDiag ? (
            <div style={{ fontSize: 12, color: 'var(--text-secondary)', display: 'grid', gap: 4 }}>
              <div>
                <strong>Bucket:</strong> <span className="mono">{storageDiag.storageBucketName}</span>
              </div>
              <div>
                <strong>Upload Result:</strong> {storageDiag.uploadResult}
              </div>
              <div>
                <strong>Download URL:</strong> {storageDiag.downloadUrlResult}
              </div>
            </div>
          ) : (
            <div style={{ fontSize: 13, color: 'var(--text-secondary)' }}>
              Verify live Storage upload &amp; download URL permissions directly from this browser.
            </div>
          )}
        </div>
      </div>

      {lockedViolations.length > 0 && (
        <div className="banner banner-rose">
          <span className="flex-row">
            <AlertTriangle size={16} />
            <strong>{lockedViolations.length}</strong> active locked exam violation(s) awaiting
            Admin decision.
          </span>
          <button
            type="button"
            className="btn btn-sm btn-danger"
            onClick={() => onChangeTab('violations')}
          >
            Resolve Now
          </button>
        </div>
      )}

      {lockedViolations.length === 0 && (
        <div className="banner banner-emerald">
          <span className="flex-row">
            <CheckCircle2 size={16} /> Live synced with Firestore named database &amp; Android clients.
          </span>
        </div>
      )}
    </div>
  );
}
