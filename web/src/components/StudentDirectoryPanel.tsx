import { useMemo, useState } from 'react';
import { Award, Mail, Search, UserCheck, Users, X } from 'lucide-react';
import type { ExamResult, StudentProfile, Submission } from '../types/models';
import { CLASS_AND_SEMESTER_PRESETS } from '../domain/examHelpers';

export function ProfileAvatar({
  name,
  photoUrl,
  size = 42,
}: {
  name: string;
  photoUrl?: string;
  size?: number;
}) {
  const initials = (name.trim() || 'S')
    .split(/\s+/)
    .slice(0, 2)
    .map((p) => p[0]?.toUpperCase() ?? '')
    .join('');

  if (photoUrl) {
    return (
      <img
        src={photoUrl}
        alt={`${name || 'User'} profile photo`}
        className="user-avatar"
        style={{ width: size, height: size }}
      />
    );
  }

  return (
    <div
      className="user-avatar-fallback"
      aria-label={`${name || 'User'} avatar`}
      style={{ width: size, height: size, fontSize: Math.max(12, Math.round(size * 0.36)) }}
    >
      {initials || 'S'}
    </div>
  );
}

interface StudentDirectoryPanelProps {
  students: StudentProfile[];
  submissions: Submission[];
  results: ExamResult[];
  title?: string;
}

export function StudentDirectoryPanel({
  students,
  submissions,
  results,
  title = 'Students by Class & Academic Profiles',
}: StudentDirectoryPanelProps) {
  const [selectedClassFilter, setSelectedClassFilter] = useState<string>('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedStudent, setSelectedStudent] = useState<StudentProfile | null>(null);

  const availableClasses = useMemo(() => {
    const existing = Array.from(
      new Set(students.map((s) => s.semester.trim()).filter(Boolean))
    );
    const orderedPresets = CLASS_AND_SEMESTER_PRESETS.filter((preset) =>
      existing.some((c) => c.toLowerCase() === preset.toLowerCase())
    );
    const extras = existing.filter(
      (c) => !CLASS_AND_SEMESTER_PRESETS.some((p) => p.toLowerCase() === c.toLowerCase())
    );
    return Array.from(new Set([...orderedPresets, ...extras]));
  }, [students]);

  const filteredStudents = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return students.filter((st) => {
      if (
        selectedClassFilter !== 'ALL' &&
        st.semester.trim().toLowerCase() !== selectedClassFilter.toLowerCase()
      ) {
        return false;
      }
      if (!q) return true;
      return (
        st.fullName.toLowerCase().includes(q) ||
        st.semester.toLowerCase().includes(q) ||
        st.rollNumber.toLowerCase().includes(q) ||
        st.email.toLowerCase().includes(q)
      );
    });
  }, [students, selectedClassFilter, searchQuery]);

  const groupedByClass = useMemo(() => {
    const groups = new Map<string, StudentProfile[]>();
    filteredStudents.forEach((st) => {
      const cls = st.semester.trim() || 'Unassigned Class';
      const arr = groups.get(cls) ?? [];
      arr.push(st);
      groups.set(cls, arr);
    });
    return Array.from(groups.entries()).sort(([a], [b]) => a.localeCompare(b));
  }, [filteredStudents]);

  const selectedStudentStats = useMemo(() => {
    if (!selectedStudent) return null;
    const studentSubs = submissions.filter((s) => s.studentId === selectedStudent.userId);
    const studentResults = results.filter((r) => r.studentId === selectedStudent.userId);
    const evaluated = studentResults.filter((r) => r.status === 'passed' || r.status === 'failed');
    const avgPct =
      evaluated.length > 0
        ? evaluated.reduce((sum, r) => sum + r.percentage, 0) / evaluated.length
        : 0;
    const passedCount = evaluated.filter((r) => r.status === 'passed').length;
    return {
      attemptsCount: studentSubs.length,
      resultsList: studentResults,
      avgPct,
      passedCount,
    };
  }, [selectedStudent, submissions, results]);

  return (
    <>
      <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        <div className="flex-between">
          <div className="flex-row">
            <Users size={20} style={{ color: 'var(--sky)' }} />
            <h2 style={{ margin: 0, fontSize: 18 }}>
              {title} ({filteredStudents.length})
            </h2>
          </div>

          <div className="flex-row" style={{ minWidth: 220, flex: '0 1 300px' }}>
            <div style={{ position: 'relative', width: '100%' }}>
              <Search
                size={15}
                style={{
                  position: 'absolute',
                  left: 11,
                  top: '50%',
                  transform: 'translateY(-50%)',
                  color: 'var(--text-muted)',
                }}
              />
              <input
                className="input"
                style={{ paddingLeft: 34 }}
                placeholder="Search student, roll, or email..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
              />
            </div>
          </div>
        </div>

        {/* Class Filter Chips */}
        <div className="class-chip-row">
          <button
            type="button"
            className={`class-chip ${selectedClassFilter === 'ALL' ? 'active' : ''}`}
            onClick={() => setSelectedClassFilter('ALL')}
          >
            All Classes ({students.length})
          </button>
          {availableClasses.map((cls) => {
            const count = students.filter(
              (s) => s.semester.trim().toLowerCase() === cls.toLowerCase()
            ).length;
            return (
              <button
                key={cls}
                type="button"
                className={`class-chip ${selectedClassFilter === cls ? 'active' : ''}`}
                onClick={() => setSelectedClassFilter(cls)}
              >
                {cls} ({count})
              </button>
            );
          })}
        </div>

        {groupedByClass.length === 0 ? (
          <p style={{ color: 'var(--text-secondary)', margin: 0 }}>
            No registered students match this class or filter yet.
          </p>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
            {groupedByClass.map(([className, classStudents]) => (
              <div key={className} style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                <div className="flex-between">
                  <span className="badge badge-sky">
                    {className} · {classStudents.length}{' '}
                    {classStudents.length === 1 ? 'Student' : 'Students'}
                  </span>
                </div>
                <div className="grid-2">
                  {classStudents.map((st) => {
                    const attemptCount = submissions.filter(
                      (s) => s.studentId === st.userId
                    ).length;
                    return (
                      <button
                        key={st.userId}
                        type="button"
                        className="card-elevated student-directory-card"
                        onClick={() => setSelectedStudent(st)}
                      >
                        <ProfileAvatar name={st.fullName} photoUrl={st.photoUrl} size={46} />
                        <div style={{ flex: 1, minWidth: 0, textAlign: 'left' }}>
                          <div
                            style={{
                              fontWeight: 700,
                              fontSize: 15,
                              color: 'var(--text-primary)',
                              overflow: 'hidden',
                              textOverflow: 'ellipsis',
                              whiteSpace: 'nowrap',
                            }}
                          >
                            {st.fullName || 'Student'}
                          </div>
                          <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 2 }}>
                            {st.rollNumber ? `Roll: ${st.rollNumber} · ` : ''}
                            {st.semester}
                          </div>
                          <div
                            style={{
                              fontSize: 11,
                              color: 'var(--text-muted)',
                              overflow: 'hidden',
                              textOverflow: 'ellipsis',
                              whiteSpace: 'nowrap',
                            }}
                          >
                            {st.email}
                          </div>
                        </div>
                        <span className="badge badge-indigo mono">{attemptCount} attempts</span>
                      </button>
                    );
                  })}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Full Student Profile Detail Modal */}
      {selectedStudent && selectedStudentStats && (
        <div
          className="modal-backdrop"
          onClick={() => setSelectedStudent(null)}
        >
          <div
            className="modal-card"
            style={{ maxWidth: 640 }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex-between" style={{ marginBottom: 16 }}>
              <div className="flex-row">
                <UserCheck size={20} style={{ color: 'var(--sky)' }} />
                <h3 style={{ margin: 0, fontSize: 18 }}>Student Profile</h3>
              </div>
              <button
                type="button"
                className="btn btn-sm"
                onClick={() => setSelectedStudent(null)}
                aria-label="Close student profile"
              >
                <X size={16} />
              </button>
            </div>

            <div className="card-elevated flex-row" style={{ gap: 16, marginBottom: 16 }}>
              <ProfileAvatar
                name={selectedStudent.fullName}
                photoUrl={selectedStudent.photoUrl}
                size={76}
              />
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontSize: 20, fontWeight: 800 }}>
                  {selectedStudent.fullName || 'Student'}
                </div>
                <div className="flex-row" style={{ marginTop: 6 }}>
                  <span className="badge badge-sky">{selectedStudent.semester || 'Unassigned'}</span>
                  {selectedStudent.rollNumber && (
                    <span className="badge badge-indigo">Roll: {selectedStudent.rollNumber}</span>
                  )}
                </div>
                <div
                  className="flex-row"
                  style={{ marginTop: 8, fontSize: 12, color: 'var(--text-secondary)', gap: 6 }}
                >
                  <Mail size={13} /> {selectedStudent.email || 'No email recorded'}
                </div>
              </div>
            </div>

            <div className="kpi-grid" style={{ marginBottom: 16 }}>
              <div className="kpi-card">
                <span className="kpi-label">Exam Attempts</span>
                <span className="kpi-value">{selectedStudentStats.attemptsCount}</span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">Passed Exams</span>
                <span className="kpi-value" style={{ color: 'var(--emerald)' }}>
                  {selectedStudentStats.passedCount}
                </span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">Average Score</span>
                <span className="kpi-value" style={{ color: 'var(--sky)' }}>
                  {selectedStudentStats.avgPct.toFixed(1)}%
                </span>
              </div>
            </div>

            <div className="flex-row" style={{ marginBottom: 10 }}>
              <Award size={17} style={{ color: 'var(--emerald)' }} />
              <strong style={{ fontSize: 14 }}>
                Examination History ({selectedStudentStats.resultsList.length})
              </strong>
            </div>

            {selectedStudentStats.resultsList.length === 0 ? (
              <p style={{ fontSize: 13, color: 'var(--text-secondary)', margin: 0 }}>
                This student has not completed any evaluated exams yet.
              </p>
            ) : (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>Exam</th>
                      <th>Status</th>
                      <th>Marks</th>
                      <th>%</th>
                    </tr>
                  </thead>
                  <tbody>
                    {selectedStudentStats.resultsList.map((r) => (
                      <tr key={r.id}>
                        <td>
                          <div style={{ fontWeight: 700 }}>{r.examTitle}</div>
                          <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                            {r.subject}
                          </div>
                        </td>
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
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </div>
      )}
    </>
  );
}
