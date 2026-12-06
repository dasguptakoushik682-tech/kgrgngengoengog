import { useMemo } from 'react';
import {
  BookOpen,
  GraduationCap,
  Lock,
  LogIn,
  ShieldCheck,
  Sparkles,
} from 'lucide-react';
import { STUDENT_MOTIVATION_QUOTES } from '../domain/examHelpers';

interface AuthGateProps {
  loading: boolean;
  error: string | null;
  onSignIn: () => void;
  onRedirectSignIn?: () => void;
}

export function AuthGate({ loading, error, onSignIn, onRedirectSignIn }: AuthGateProps) {
  const dailyQuote = useMemo(() => {
    const idx = new Date().getDate() % STUDENT_MOTIVATION_QUOTES.length;
    return STUDENT_MOTIVATION_QUOTES[idx];
  }, []);

  return (
    <div className="auth-shell">
      <div className="auth-card">
        <div className="auth-hero">
          <div>
            <div className="flex-row" style={{ gap: 14 }}>
              <img
                src="/app-icon.jpg"
                alt="Vidyasagar Institute emblem"
                className="brand-crest-lg"
              />
              <div>
                <span className="brand-pill">
                  <Sparkles size={13} />
                  VIDYASAGAR INSTITUTE
                </span>
                <h1 style={{ marginTop: 10, fontSize: 24 }}>
                  Learn Fearlessly. Rise Every Day.
                </h1>
              </div>
            </div>
            <p>
              Sign in once to unlock your Class examinations, faculty OCR studio, live rankings,
              and profile across Mobile &amp; Desktop.
            </p>
          </div>

          <div
            className="card-elevated"
            style={{
              background: 'rgba(13, 28, 48, 0.78)',
              borderColor: 'rgba(56, 189, 248, 0.3)',
            }}
          >
            <div style={{ fontSize: 11, fontWeight: 700, color: 'var(--sky)', textTransform: 'uppercase' }}>
              Daily Scholar Motivation
            </div>
            <div style={{ fontSize: 14, fontWeight: 600, marginTop: 6, lineHeight: 1.5 }}>
              &ldquo;{dailyQuote.quote}&rdquo;
            </div>
            <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 6 }}>
              — {dailyQuote.author}
            </div>
          </div>

          <div className="feature-list">
            <div className="feature-item">
              <GraduationCap size={17} />
              <span>
                <strong>Student Section:</strong> Choose your Class, upload your profile photo,
                take bilingual exams, and track merit rankings.
              </span>
            </div>
            <div className="feature-item">
              <BookOpen size={17} />
              <span>
                <strong>Teacher Section (Passcode Protected):</strong> Upload PDF/Camera OCR
                question papers, browse students by Class, and auto-evaluate.
              </span>
            </div>
            <div className="feature-item">
              <ShieldCheck size={17} />
              <span>
                <strong>Admin Section (Passcode Protected):</strong> Create exams, add new
                administrators, inspect student profiles, and manage governance.
              </span>
            </div>
          </div>
        </div>

        <div className="auth-action">
          <div>
            <div className="flex-row" style={{ gap: 8, marginBottom: 6 }}>
              <Lock size={15} style={{ color: 'var(--sky)' }} />
              <span style={{ fontSize: 12, color: 'var(--sky)', fontWeight: 700 }}>
                CLOUD ACADEMIC ACCESS
              </span>
            </div>
            <h2 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Sign in to Sections</h2>
            <p style={{ margin: '8px 0 0', fontSize: 13, color: 'var(--text-secondary)' }}>
              Continue with your Google account to access Student, Teacher, and Admin sections.
            </p>
          </div>

          {error && (
            <div className="banner banner-rose" role="alert">
              <span>{error}</span>
            </div>
          )}

          <button
            type="button"
            className="btn btn-primary"
            style={{ width: '100%', minHeight: 50, fontSize: 15 }}
            onClick={onSignIn}
            disabled={loading}
          >
            <LogIn size={18} />
            {loading ? 'Signing in...' : 'Continue with Google Sign-In'}
          </button>

          {onRedirectSignIn && (
            <button
              type="button"
              className="btn"
              style={{ width: '100%', minHeight: 46 }}
              onClick={onRedirectSignIn}
              disabled={loading}
            >
              Sign in via Redirect (iPhone / Mobile Fallback)
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
