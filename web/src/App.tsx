import { useEffect, useRef, useState } from 'react';
import {
  getRedirectResult,
  onAuthStateChanged,
  signInWithPopup,
  signInWithRedirect,
  signOut,
  type User,
} from 'firebase/auth';
import {
  ArrowLeft,
  Award,
  BarChart3,
  BookOpen,
  Camera,
  ClipboardList,
  Database,
  FileBarChart,
  GraduationCap,
  KeyRound,
  Lock,
  LogOut,
  Menu,
  PlusCircle,
  Settings as SettingsIcon,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Trophy,
  UserCheck,
  Users,
  X,
} from 'lucide-react';
import { getFirebaseBundle, type FirebaseBundle } from './firebase/config';
import {
  resolveAndBootstrapUserRole,
  subscribePortalCollections,
  uploadProfilePicture,
} from './services/firestoreService';
import type {
  AdminInvite,
  AdminProfile,
  Exam,
  ExamQuestion,
  ExamReport,
  ExamResult,
  InstituteSettings,
  QuestionBankItem,
  RankingEntry,
  StudentProfile,
  Submission,
  TeacherProfile,
  UserProfile,
  UserRole,
  ViolationRecord,
} from './types/models';
import { STUDENT_MOTIVATION_QUOTES } from './domain/examHelpers';
import { verifyStaffPasscode } from './utils/staffPasscode';
import { AuthGate } from './components/AuthGate';
import { AdminPortal, type AdminTab } from './components/AdminPortal';
import { TeacherPortal, type TeacherTab } from './components/TeacherPortal';
import { StudentPortal, type StudentTab } from './components/StudentPortal';
import { ExamTakingView } from './components/ExamTakingView';
import { ProfileAvatar } from './components/StudentDirectoryPanel';

type ActivePortalView = 'hub' | 'admin' | 'teacher' | 'student';

const DEFAULT_SETTINGS: InstituteSettings = {
  id: 'institute',
  instituteName: 'Vidyasagar Institute',
  defaultDurationMinutes: 30,
  allowEnglish: true,
  allowBengali: true,
  autoTranslateBilingual: true,
  preferredLanguage: 'en',
  antiCheatStrictMode: true,
  autoLockOnSwitch: true,
  passPercentage: 40,
  updatedAtMillis: Date.now(),
};

export function App() {
  const [fb, setFb] = useState<FirebaseBundle | null>(null);
  const [user, setUser] = useState<User | null>(null);
  const [role, setRole] = useState<UserRole>('student');
  const [portalView, setPortalView] = useState<ActivePortalView>('hub');
  const [authLoading, setAuthLoading] = useState(true);
  const [authError, setAuthError] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  // Passcode Protection State for Teacher & Admin Sections (no auto-bypass)
  const [unlockedSections, setUnlockedSections] = useState<{ teacher: boolean; admin: boolean }>({
    teacher: false,
    admin: false,
  });
  const [passcodePromptTarget, setPasscodePromptTarget] = useState<'teacher' | 'admin' | null>(null);
  const [passcodeInput, setPasscodeInput] = useState('');
  const [passcodeError, setPasscodeError] = useState<string | null>(null);

  // Profile Photo Upload State
  const [uploadingPhoto, setUploadingPhoto] = useState(false);
  const avatarFileInputRef = useRef<HTMLInputElement>(null);

  // Motivation Quote Rotator
  const [quoteIndex, setQuoteIndex] = useState(() => new Date().getDate() % STUDENT_MOTIVATION_QUOTES.length);

  // Navigation Tabs per Portal
  const [adminTab, setAdminTab] = useState<AdminTab>('dashboard');
  const [teacherTab, setTeacherTab] = useState<TeacherTab>('exams');
  const [studentTab, setStudentTab] = useState<StudentTab>('exams');

  // Shared Firestore State
  const [settings, setSettings] = useState<InstituteSettings>(DEFAULT_SETTINGS);
  const [myUserProfile, setMyUserProfile] = useState<UserProfile | null>(null);
  const [myStudentProfile, setMyStudentProfile] = useState<StudentProfile | null>(null);
  const [exams, setExams] = useState<Exam[]>([]);
  const [submissions, setSubmissions] = useState<Submission[]>([]);
  const [results, setResults] = useState<ExamResult[]>([]);
  const [rankings, setRankings] = useState<RankingEntry[]>([]);
  const [violations, setViolations] = useState<ViolationRecord[]>([]);
  const [students, setStudents] = useState<StudentProfile[]>([]);
  const [reports, setReports] = useState<ExamReport[]>([]);
  const [questionBank, setQuestionBank] = useState<QuestionBankItem[]>([]);
  const [users, setUsers] = useState<UserProfile[]>([]);
  const [teachers, setTeachers] = useState<TeacherProfile[]>([]);
  const [, setAdmins] = useState<AdminProfile[]>([]);
  const [adminInvites, setAdminInvites] = useState<AdminInvite[]>([]);

  // Active Exam Runner State
  const [activeExamSession, setActiveExamSession] = useState<{
    exam: Exam;
    questions: ExamQuestion[];
    submissionId: string;
  } | null>(null);

  const notify = (msg: string) => {
    setToast(msg);
  };

  useEffect(() => {
    if (!toast) return;
    const t = window.setTimeout(() => setToast(null), 5000);
    return () => window.clearTimeout(t);
  }, [toast]);

  useEffect(() => {
    let mounted = true;
    let unsubAuth: (() => void) | undefined;
    let unsubDb: (() => void) | undefined;

    const formatAuthError = (err: unknown): string => {
      const code =
        err && typeof err === 'object' && 'code' in err ? String((err as { code?: string }).code) : '';
      if (code === 'auth/unauthorized-domain' && typeof window !== 'undefined') {
        return `Domain "${window.location.hostname}" is not authorized for Google Sign-In. Add it in Firebase Console → Authentication → Settings → Authorized domains.`;
      }
      if (code === 'auth/popup-closed-by-user') {
        return 'Sign-in window was closed before completing login. Please try again or use Redirect Sign-In.';
      }
      return err instanceof Error ? err.message : 'Google Sign-In failed.';
    };

    getFirebaseBundle()
      .then(async (bundle) => {
        if (!mounted) return;
        setFb(bundle);

        try {
          await getRedirectResult(bundle.auth);
        } catch (err) {
          if (mounted) setAuthError(formatAuthError(err));
        }
        if (!mounted) return;

        unsubAuth = onAuthStateChanged(bundle.auth, async (nextUser) => {
          unsubDb?.();
          unsubDb = undefined;

          if (!nextUser) {
            setUser(null);
            setRole('student');
            setPortalView('hub');
            setUnlockedSections({ teacher: false, admin: false });
            setPasscodePromptTarget(null);
            setMyUserProfile(null);
            setMyStudentProfile(null);
            setExams([]);
            setSubmissions([]);
            setResults([]);
            setRankings([]);
            setViolations([]);
            setStudents([]);
            setReports([]);
            setQuestionBank([]);
            setUsers([]);
            setTeachers([]);
            setAdmins([]);
            setAdminInvites([]);
            setActiveExamSession(null);
            setAuthLoading(false);
            return;
          }

          setAuthLoading(true);
          try {
            const resolved = await resolveAndBootstrapUserRole(bundle.db, nextUser);
            if (!mounted) return;
            setUser(nextUser);
            setRole(resolved);
            // Front hub shows Student Section, Teacher Section, Admin Section cleanly without redundant Home page
            setPortalView('hub');

            unsubDb = subscribePortalCollections(bundle.db, nextUser.uid, resolved, {
              onSettings: setSettings,
              onMyUserProfile: setMyUserProfile,
              onMyStudentProfile: setMyStudentProfile,
              onExams: setExams,
              onSubmissions: setSubmissions,
              onResults: setResults,
              onRankings: setRankings,
              onViolations: setViolations,
              onStudents: setStudents,
              onReports: setReports,
              onQuestionBank: setQuestionBank,
              onUsers: setUsers,
              onTeachers: setTeachers,
              onAdmins: setAdmins,
              onAdminInvites: setAdminInvites,
              onError: (msg) => setToast(msg),
            });
          } catch (err) {
            setAuthError(err instanceof Error ? err.message : 'Failed to initialize session.');
          } finally {
            if (mounted) setAuthLoading(false);
          }
        });
      })
      .catch((err) => {
        setAuthError(err instanceof Error ? err.message : 'Firebase initialization error.');
        setAuthLoading(false);
      });

    return () => {
      mounted = false;
      unsubAuth?.();
      unsubDb?.();
    };
  }, []);

  const formatSignInError = (err: unknown): string => {
    const code =
      err && typeof err === 'object' && 'code' in err ? String((err as { code?: string }).code) : '';
    if (code === 'auth/unauthorized-domain' && typeof window !== 'undefined') {
      return `Domain "${window.location.hostname}" is not authorized in Firebase Authentication. Add this domain under Firebase Console → Authentication → Settings → Authorized domains.`;
    }
    if (code === 'auth/popup-closed-by-user') {
      return 'Sign-in popup was closed. Try again or tap "Sign in via Redirect (Mobile Fallback)".';
    }
    return err instanceof Error ? err.message : 'Google Sign-In cancelled or blocked.';
  };

  const handleGoogleSignIn = async () => {
    if (!fb) return;
    setAuthError(null);
    setAuthLoading(true);
    try {
      await signInWithPopup(fb.auth, fb.googleProvider);
    } catch (err) {
      const code =
        err && typeof err === 'object' && 'code' in err ? String((err as { code?: string }).code) : '';
      if (
        code === 'auth/popup-blocked' ||
        code === 'auth/operation-not-supported-in-this-environment'
      ) {
        try {
          await signInWithRedirect(fb.auth, fb.googleProvider);
          return;
        } catch (redirectErr) {
          setAuthError(formatSignInError(redirectErr));
          setAuthLoading(false);
          return;
        }
      }
      setAuthError(formatSignInError(err));
      setAuthLoading(false);
    }
  };

  const handleGoogleRedirectSignIn = async () => {
    if (!fb) return;
    setAuthError(null);
    setAuthLoading(true);
    try {
      await signInWithRedirect(fb.auth, fb.googleProvider);
    } catch (err) {
      setAuthError(formatSignInError(err));
      setAuthLoading(false);
    }
  };

  const handleSignOut = async () => {
    if (!fb) return;
    await signOut(fb.auth);
    setActiveExamSession(null);
    setUnlockedSections({ teacher: false, admin: false });
    setPortalView('hub');
  };

  const handleUploadProfilePhoto = async (file: File) => {
    if (!fb || !user) return;
    setUploadingPhoto(true);
    try {
      await uploadProfilePicture(fb.db, fb.storage, {
        uid: user.uid,
        role,
        file,
      });
      notify('Profile photo updated successfully.');
    } catch (err) {
      notify(err instanceof Error ? err.message : 'Failed to upload profile photo.');
    } finally {
      setUploadingPhoto(false);
    }
  };

  const requestOpenSection = (target: 'student' | 'teacher' | 'admin') => {
    setActiveExamSession(null);
    setMobileMenuOpen(false);
    if (target === 'student') {
      setPortalView('student');
      return;
    }
    if (unlockedSections[target]) {
      if (
        (target === 'admin' && role !== 'admin') ||
        (target === 'teacher' && role === 'student')
      ) {
        notify(
          `Passcode verified, but your Google account (${user?.email}) has Student permissions in Firestore. Ask an Admin to invite or promote your email under Admin -> Users & Admins.`
        );
        return;
      }
      setPortalView(target);
      return;
    }
    setPasscodeInput('');
    setPasscodeError(null);
    setPasscodePromptTarget(target);
  };

  const handlePasscodeSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!passcodePromptTarget) return;
    const isValid = verifyStaffPasscode(passcodeInput, passcodePromptTarget);
    if (!isValid) {
      setPasscodeError('Incorrect section passcode. Please check and try again.');
      return;
    }
    const target = passcodePromptTarget;
    setUnlockedSections((prev) => ({ ...prev, [target]: true }));
    setPasscodePromptTarget(null);
    setPasscodeInput('');
    setPasscodeError(null);

    if (
      (target === 'admin' && role !== 'admin') ||
      (target === 'teacher' && role === 'student')
    ) {
      notify(
        `Passcode verified! However, your email (${user?.email}) currently has Student role in Cloud Firestore. Ask an Admin to add you under Admin -> Users & Admins.`
      );
      return;
    }
    setPortalView(target);
  };

  if (!user || !fb) {
    return (
      <AuthGate
        loading={authLoading}
        error={authError}
        onSignIn={() => void handleGoogleSignIn()}
        onRedirectSignIn={() => void handleGoogleRedirectSignIn()}
      />
    );
  }

  const displayName =
    myStudentProfile?.fullName ||
    myUserProfile?.displayName ||
    user.displayName ||
    user.email?.split('@')[0] ||
    'Scholar';

  const activePhotoUrl =
    myStudentProfile?.photoUrl || myUserProfile?.photoUrl || user.photoURL || '';

  const activeQuote = STUDENT_MOTIVATION_QUOTES[quoteIndex % STUDENT_MOTIVATION_QUOTES.length];

  const activeLiveSubmission = activeExamSession
    ? submissions.find((s) => s.id === activeExamSession.submissionId) ?? null
    : null;

  const adminNav = [
    { id: 'dashboard' as AdminTab, label: 'Admin Dashboard', icon: BarChart3 },
    { id: 'create_exam' as AdminTab, label: 'Create Exam / OCR', icon: PlusCircle },
    { id: 'students' as AdminTab, label: 'Students by Class', icon: GraduationCap },
    { id: 'users' as AdminTab, label: 'Users, Roles & Admins', icon: Users },
    { id: 'exams' as AdminTab, label: 'Exam Monitoring', icon: ClipboardList },
    { id: 'results' as AdminTab, label: 'Results & Overrides', icon: Award },
    { id: 'rankings' as AdminTab, label: 'Merit Rankings', icon: Trophy },
    { id: 'violations' as AdminTab, label: 'Violations', icon: ShieldAlert },
    { id: 'reports' as AdminTab, label: 'Reports', icon: FileBarChart },
    { id: 'settings' as AdminTab, label: 'Settings', icon: SettingsIcon },
  ];

  const teacherNav = [
    { id: 'exams' as TeacherTab, label: 'My Exams', icon: BookOpen },
    { id: 'builder' as TeacherTab, label: 'Create Exam & OCR', icon: PlusCircle },
    { id: 'students' as TeacherTab, label: 'Students by Class', icon: Users },
    { id: 'bank' as TeacherTab, label: 'Question Bank', icon: Database },
    { id: 'results' as TeacherTab, label: 'Results View', icon: Award },
  ];

  const studentNav = [
    { id: 'exams' as StudentTab, label: 'Assigned Exams', icon: BookOpen },
    { id: 'results' as StudentTab, label: 'My Results', icon: Award },
    { id: 'rankings' as StudentTab, label: 'My Rankings', icon: Trophy },
    { id: 'profile' as StudentTab, label: 'Class & Profile', icon: UserCheck },
  ];

  const hiddenAvatarInput = (
    <input
      ref={avatarFileInputRef}
      type="file"
      accept="image/*"
      className="sr-only"
      onChange={(e) => {
        const file = e.target.files?.[0];
        if (file) void handleUploadProfilePhoto(file);
        e.target.value = '';
      }}
    />
  );

  const passcodeModal = passcodePromptTarget ? (
    <div
      className="modal-backdrop"
      onClick={() => {
        setPasscodePromptTarget(null);
        setPasscodeError(null);
      }}
    >
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="flex-between" style={{ marginBottom: 12 }}>
          <div className="flex-row">
            <KeyRound size={20} style={{ color: 'var(--sky)' }} />
            <h3 style={{ margin: 0, fontSize: 18 }}>
              {passcodePromptTarget === 'admin'
                ? 'Admin Section Passcode'
                : 'Teacher Section Passcode'}
            </h3>
          </div>
          <button
            type="button"
            className="btn btn-sm"
            onClick={() => setPasscodePromptTarget(null)}
            aria-label="Close passcode dialog"
          >
            <X size={16} />
          </button>
        </div>

        <p style={{ margin: '0 0 14px', fontSize: 13, color: 'var(--text-secondary)' }}>
          Enter the staff access passcode to unlock the{' '}
          <strong>
            {passcodePromptTarget === 'admin' ? 'Admin Section' : 'Teacher Section'}
          </strong>
          .
        </p>

        {passcodeError && (
          <div className="banner banner-rose" style={{ marginBottom: 12 }} role="alert">
            <span>{passcodeError}</span>
          </div>
        )}

        <form onSubmit={handlePasscodeSubmit} style={{ display: 'grid', gap: 12 }}>
          <div className="field">
            <label>Section Passcode</label>
            <input
              type="password"
              className="input"
              value={passcodeInput}
              onChange={(e) => setPasscodeInput(e.target.value)}
              placeholder="Enter passcode..."
              autoFocus
              required
            />
          </div>
          <div className="flex-row" style={{ justifyContent: 'flex-end' }}>
            <button
              type="button"
              className="btn"
              onClick={() => setPasscodePromptTarget(null)}
            >
              Cancel
            </button>
            <button type="submit" className="btn btn-primary">
              <Lock size={14} /> Unlock Section
            </button>
          </div>
        </form>
      </div>
    </div>
  ) : null;

  // Front Screen directly displays Student Section, Teacher Section, Admin Section + Student Motivation
  if (portalView === 'hub') {
    const publishedExamCount = exams.filter((e) => e.status === 'published').length;
    return (
      <div className="front-hub-shell">
        {hiddenAvatarInput}
        {passcodeModal}
        <div className="front-hub-inner">
          {/* Top Brand + User Avatar Bar */}
          <header
            className="card flex-between"
            style={{ background: 'rgba(19, 24, 35, 0.9)' }}
          >
            <div className="flex-row" style={{ gap: 14 }}>
              <img
                src="/app-icon.jpg"
                alt="Vidyasagar Institute crest"
                className="brand-crest-img"
              />
              <div>
                <div style={{ fontWeight: 800, fontSize: 18 }}>{settings.instituteName}</div>
                <div style={{ fontSize: 12, color: 'var(--sky)' }}>
                  Academic Examination &amp; Assessment Portal
                </div>
              </div>
            </div>

            <div className="flex-row">
              <button
                type="button"
                className="btn btn-sm"
                disabled={uploadingPhoto}
                onClick={() => avatarFileInputRef.current?.click()}
                title="Upload or change profile picture"
              >
                <ProfileAvatar name={displayName} photoUrl={activePhotoUrl} size={30} />
                <span>{uploadingPhoto ? 'Uploading...' : activePhotoUrl ? 'Photo' : 'Add Photo'}</span>
              </button>
              <button
                type="button"
                className="btn btn-sm btn-danger"
                onClick={() => void handleSignOut()}
              >
                <LogOut size={14} /> Sign Out
              </button>
            </div>
          </header>

          {toast && (
            <div className="banner banner-sky" role="status">
              <span>{toast}</span>
              <button type="button" className="btn btn-sm" onClick={() => setToast(null)}>
                Dismiss
              </button>
            </div>
          )}

          {/* Supportive & Cool Motivation Card for Students */}
          <section className="motivation-card">
            <div className="flex-between" style={{ gap: 16 }}>
              <div className="flex-row" style={{ gap: 16 }}>
                <ProfileAvatar name={displayName} photoUrl={activePhotoUrl} size={64} />
                <div>
                  <div className="flex-row" style={{ gap: 8 }}>
                    <span className="badge badge-emerald">
                      <Sparkles size={11} /> Believe &amp; Achieve
                    </span>
                    {myStudentProfile?.semester && (
                      <span className="badge badge-sky">{myStudentProfile.semester}</span>
                    )}
                    <span className="badge badge-indigo">Signed in as {role}</span>
                  </div>
                  <h1 style={{ margin: '6px 0 4px', fontSize: 22, fontWeight: 800 }}>
                    Hello, {displayName}
                  </h1>
                  <p style={{ margin: 0, fontSize: 14, color: 'var(--text-secondary)', lineHeight: 1.5 }}>
                    &ldquo;{activeQuote.quote}&rdquo; — <strong>{activeQuote.author}</strong>
                  </p>
                </div>
              </div>

              <div className="flex-row">
                <button
                  type="button"
                  className="btn btn-sm"
                  disabled={uploadingPhoto}
                  onClick={() => avatarFileInputRef.current?.click()}
                >
                  <Camera size={14} /> {uploadingPhoto ? 'Uploading...' : 'Profile Photo'}
                </button>
                <button
                  type="button"
                  className="btn btn-sm btn-primary"
                  onClick={() => setQuoteIndex((i) => i + 1)}
                >
                  <Sparkles size={14} /> Daily Boost
                </button>
              </div>
            </div>
          </section>

          {/* 3 Main Front Sections: Student, Teacher (Protected), Admin (Protected) */}
          <section className="front-hub-grid" aria-label="Portal Sections">
            <button
              type="button"
              className="section-hub-card"
              onClick={() => requestOpenSection('student')}
            >
              <div>
                <div className="flex-between" style={{ marginBottom: 14 }}>
                  <span className="badge badge-emerald">Open Access</span>
                  <GraduationCap size={24} style={{ color: 'var(--emerald)' }} />
                </div>
                <h2 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Student Section</h2>
                <p style={{ margin: '8px 0 0', fontSize: 13, color: 'var(--text-secondary)', lineHeight: 1.55 }}>
                  Select your Class (Class V – XII or Semester), upload your profile picture, take
                  bilingual exams, and inspect results &amp; merit ranks.
                </p>
              </div>
              <div className="flex-between" style={{ paddingTop: 10 }}>
                <span className="badge badge-sky">{publishedExamCount} Live Exam(s)</span>
                <span style={{ fontWeight: 700, fontSize: 13, color: 'var(--emerald)' }}>
                  Enter Student Section →
                </span>
              </div>
            </button>

            <button
              type="button"
              className="section-hub-card"
              onClick={() => requestOpenSection('teacher')}
            >
              <div>
                <div className="flex-between" style={{ marginBottom: 14 }}>
                  <span className="badge badge-amber">
                    <Lock size={11} /> Passcode Protected
                  </span>
                  <BookOpen size={24} style={{ color: 'var(--sky)' }} />
                </div>
                <h2 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Teacher Section</h2>
                <p style={{ margin: '8px 0 0', fontSize: 13, color: 'var(--text-secondary)', lineHeight: 1.55 }}>
                  Upload question papers via OCR (PDF / Photo / Camera), assign Class exams, browse
                  all Students grouped by Class, and auto-evaluate attempts.
                </p>
              </div>
              <div className="flex-between" style={{ paddingTop: 10 }}>
                <span className="badge badge-indigo">
                  {unlockedSections.teacher ? 'Unlocked' : 'Passcode Required'}
                </span>
                <span style={{ fontWeight: 700, fontSize: 13, color: 'var(--sky)' }}>
                  Open Teacher Section →
                </span>
              </div>
            </button>

            <button
              type="button"
              className="section-hub-card"
              onClick={() => requestOpenSection('admin')}
            >
              <div>
                <div className="flex-between" style={{ marginBottom: 14 }}>
                  <span className="badge badge-rose">
                    <Lock size={11} /> Passcode Protected
                  </span>
                  <ShieldCheck size={24} style={{ color: 'var(--indigo)' }} />
                </div>
                <h2 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Admin Section</h2>
                <p style={{ margin: '8px 0 0', fontSize: 13, color: 'var(--text-secondary)', lineHeight: 1.55 }}>
                  Create &amp; publish exams directly, add new Administrators, view Student profiles by
                  Class, resolve violations, and override marks with audit logs.
                </p>
              </div>
              <div className="flex-between" style={{ paddingTop: 10 }}>
                <span className="badge badge-indigo">
                  {unlockedSections.admin ? 'Unlocked' : 'Passcode Required'}
                </span>
                <span style={{ fontWeight: 700, fontSize: 13, color: 'var(--indigo)' }}>
                  Open Admin Section →
                </span>
              </div>
            </button>
          </section>
        </div>
      </div>
    );
  }

  return (
    <div className="app-shell">
      {hiddenAvatarInput}
      {passcodeModal}
      <div
        className={`mobile-overlay ${mobileMenuOpen ? 'open' : ''}`}
        onClick={() => setMobileMenuOpen(false)}
      />

      <aside className={`sidebar ${mobileMenuOpen ? 'open' : ''}`}>
        <div className="flex-between">
          <div className="sidebar-brand">
            <img
              src="/app-icon.jpg"
              alt="Vidyasagar Institute emblem"
              className="brand-crest-img"
            />
            <div>
              <div style={{ fontWeight: 800, fontSize: 14, lineHeight: 1.2 }}>
                {settings.instituteName}
              </div>
              <div style={{ fontSize: 11, color: 'var(--sky)' }}>
                {portalView === 'admin'
                  ? 'Admin Section'
                  : portalView === 'teacher'
                  ? 'Teacher Section'
                  : 'Student Section'}
              </div>
            </div>
          </div>
          <button
            type="button"
            className="btn btn-sm mobile-nav-toggle"
            onClick={() => setMobileMenuOpen(false)}
          >
            <X size={16} />
          </button>
        </div>

        {/* Back to Sections Front Screen + Protected Section Switcher */}
        <div className="card-elevated" style={{ padding: 10, display: 'grid', gap: 6 }}>
          <button
            type="button"
            className="btn btn-sm"
            style={{ justifyContent: 'flex-start' }}
            onClick={() => {
              setActiveExamSession(null);
              setPortalView('hub');
              setMobileMenuOpen(false);
            }}
          >
            <ArrowLeft size={14} /> All Sections
          </button>
          <button
            type="button"
            className={`btn btn-sm ${portalView === 'student' ? 'btn-primary' : ''}`}
            style={{ justifyContent: 'flex-start' }}
            onClick={() => requestOpenSection('student')}
          >
            <GraduationCap size={14} /> Student Section
          </button>
          <button
            type="button"
            className={`btn btn-sm ${portalView === 'teacher' ? 'btn-primary' : ''}`}
            style={{ justifyContent: 'flex-start' }}
            onClick={() => requestOpenSection('teacher')}
          >
            <Lock size={13} /> Teacher Section
          </button>
          <button
            type="button"
            className={`btn btn-sm ${portalView === 'admin' ? 'btn-primary' : ''}`}
            style={{ justifyContent: 'flex-start' }}
            onClick={() => requestOpenSection('admin')}
          >
            <Lock size={13} /> Admin Section
          </button>
        </div>

        <nav className="nav-list">
          {portalView === 'admin' &&
            adminNav.map((item) => {
              const Icon = item.icon;
              return (
                <button
                  key={item.id}
                  type="button"
                  className={`nav-item ${adminTab === item.id ? 'active' : ''}`}
                  onClick={() => {
                    setActiveExamSession(null);
                    setAdminTab(item.id);
                    setMobileMenuOpen(false);
                  }}
                >
                  <Icon size={17} />
                  {item.label}
                </button>
              );
            })}

          {portalView === 'teacher' &&
            teacherNav.map((item) => {
              const Icon = item.icon;
              return (
                <button
                  key={item.id}
                  type="button"
                  className={`nav-item ${teacherTab === item.id ? 'active' : ''}`}
                  onClick={() => {
                    setActiveExamSession(null);
                    setTeacherTab(item.id);
                    setMobileMenuOpen(false);
                  }}
                >
                  <Icon size={17} />
                  {item.label}
                </button>
              );
            })}

          {portalView === 'student' &&
            studentNav.map((item) => {
              const Icon = item.icon;
              return (
                <button
                  key={item.id}
                  type="button"
                  className={`nav-item ${studentTab === item.id ? 'active' : ''}`}
                  onClick={() => {
                    setActiveExamSession(null);
                    setStudentTab(item.id);
                    setMobileMenuOpen(false);
                  }}
                >
                  <Icon size={17} />
                  {item.label}
                </button>
              );
            })}
        </nav>

        <div className="card-elevated" style={{ padding: 12 }}>
          <div className="flex-row" style={{ gap: 10 }}>
            <ProfileAvatar name={displayName} photoUrl={activePhotoUrl} size={40} />
            <div style={{ minWidth: 0 }}>
              <div style={{ fontWeight: 700, fontSize: 13 }}>{displayName}</div>
              <div style={{ fontSize: 11, color: 'var(--text-secondary)', wordBreak: 'break-all' }}>
                {user.email}
              </div>
            </div>
          </div>
          <div className="flex-between" style={{ marginTop: 10 }}>
            <button
              type="button"
              className="btn btn-sm"
              disabled={uploadingPhoto}
              onClick={() => avatarFileInputRef.current?.click()}
            >
              <Camera size={12} /> {uploadingPhoto ? 'Uploading...' : 'Photo'}
            </button>
            <button type="button" className="btn btn-sm btn-danger" onClick={() => void handleSignOut()}>
              <LogOut size={13} /> Sign Out
            </button>
          </div>
        </div>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <div className="flex-row">
            <button
              type="button"
              className="btn btn-sm mobile-nav-toggle"
              onClick={() => setMobileMenuOpen(true)}
            >
              <Menu size={17} />
            </button>
            <div>
              <div style={{ fontWeight: 800, fontSize: 16 }}>
                {portalView === 'admin'
                  ? 'Administrator Section'
                  : portalView === 'teacher'
                  ? 'Teacher Studio & OCR'
                  : 'Student Section'}
              </div>
              <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                Live Firestore Sync · Shared Across Mobile &amp; Browser
              </div>
            </div>
          </div>

          <div className="flex-row">
            <button
              type="button"
              className="btn btn-sm"
              disabled={uploadingPhoto}
              onClick={() => avatarFileInputRef.current?.click()}
              title="Update profile picture"
            >
              <ProfileAvatar name={displayName} photoUrl={activePhotoUrl} size={28} />
              <span>{uploadingPhoto ? 'Uploading...' : 'My Photo'}</span>
            </button>
            <span className="badge badge-emerald">Cloud Connected</span>
          </div>
        </header>

        <main className="page-content">
          {toast && (
            <div className="banner banner-sky" role="status">
              <span>{toast}</span>
              <button type="button" className="btn btn-sm" onClick={() => setToast(null)}>
                Dismiss
              </button>
            </div>
          )}

          {activeExamSession && activeLiveSubmission ? (
            <ExamTakingView
              db={fb.db}
              exam={activeExamSession.exam}
              questions={activeExamSession.questions}
              submission={activeLiveSubmission}
              settings={settings}
              role={role}
              studentName={displayName}
              semester={myStudentProfile?.semester || 'Class X'}
              onExit={() => setActiveExamSession(null)}
              onNotify={notify}
            />
          ) : portalView === 'admin' && role === 'admin' ? (
            <AdminPortal
              db={fb.db}
              storage={fb.storage}
              uid={user.uid}
              adminName={displayName}
              activeTab={adminTab}
              onChangeTab={setAdminTab}
              users={users}
              teachers={teachers}
              students={students}
              adminInvites={adminInvites}
              exams={exams}
              submissions={submissions}
              results={results}
              rankings={rankings}
              violations={violations}
              reports={reports}
              questionBank={questionBank}
              settings={settings}
              onNotify={notify}
            />
          ) : portalView === 'teacher' && (role === 'teacher' || role === 'admin') ? (
            <TeacherPortal
              db={fb.db}
              storage={fb.storage}
              uid={user.uid}
              teacherName={displayName}
              role={role}
              activeTab={teacherTab}
              onChangeTab={setTeacherTab}
              exams={exams}
              submissions={submissions}
              results={results}
              questionBank={questionBank}
              students={students}
              settings={settings}
              onNotify={notify}
            />
          ) : (
            <StudentPortal
              db={fb.db}
              uid={user.uid}
              email={user.email ?? ''}
              displayName={displayName}
              photoUrl={activePhotoUrl}
              uploadingPhoto={uploadingPhoto}
              role={role}
              activeTab={studentTab}
              onChangeTab={setStudentTab}
              studentProfile={myStudentProfile}
              exams={exams}
              submissions={submissions}
              results={results}
              rankings={rankings}
              settings={settings}
              onUploadPhoto={(file) => void handleUploadProfilePhoto(file)}
              onStartExam={(exam, questions, sub) =>
                setActiveExamSession({ exam, questions, submissionId: sub.id })
              }
              onNotify={notify}
            />
          )}
        </main>
      </div>
    </div>
  );
}

export default App;
