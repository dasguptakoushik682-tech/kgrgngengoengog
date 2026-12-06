import { describe, expect, it } from 'vitest';
import {
  CLASS_AND_SEMESTER_PRESETS,
  computeExamRanks,
  computeRemainingSeconds,
  computeSubjectRankings,
  filterExamsBySemester,
  inferSubjectLanguageMode,
  normalizeSemesterKey,
  sanitizeDraftForMode,
  validateExamForPublish,
  validateGeneralSubjectTranslations,
} from './examHelpers';
import { parseLocalOcrTextToQuestions } from './ocrParser';
import { buildTranslationCacheKey } from '../services/translationService';
import { safeUuid, sha256HexSync } from './cryptoUtils';
import { verifyStaffPasscode } from '../utils/staffPasscode';
import type { Exam, ExamResult, QuestionDraft } from '../types/models';

const sampleDraft = (overrides: Partial<QuestionDraft> = {}): QuestionDraft => ({
  id: 'q_1',
  questionEn: 'What is Java?',
  questionBn: 'জাভা কী?',
  optionAEn: 'Language',
  optionABn: 'ভাষা',
  optionBEn: 'Coffee',
  optionBBn: 'কফি',
  optionCEn: 'OS',
  optionCBn: 'ওএস',
  optionDEn: 'Browser',
  optionDBn: 'ব্রাউজার',
  correctOption: 'A',
  marks: 2,
  questionNumber: 1,
  sourcePage: 1,
  ocrConfidence: 0.95,
  origin: 'manual',
  ...overrides,
});

describe('Smart Language Mode & Validation', () => {
  it('infers Bengali, English, and General subject modes accurately', () => {
    expect(inferSubjectLanguageMode('Bengali')).toBe('bengali');
    expect(inferSubjectLanguageMode('Bangla Literature')).toBe('bengali');
    expect(inferSubjectLanguageMode('বাংলা প্রথম পত্র')).toBe('bengali');
    expect(inferSubjectLanguageMode('English Grammar')).toBe('english');
    expect(inferSubjectLanguageMode('Computer Science')).toBe('general');
  });

  it('sanitizes drafts cleanly for Bengali Subject and English Subject', () => {
    const d = sampleDraft({ questionBn: '', optionABn: '' });
    const bnSanitized = sanitizeDraftForMode(d, 'bengali');
    expect(bnSanitized.questionEn).toBe('');
    expect(bnSanitized.questionBn).toBe('What is Java?');
    expect(bnSanitized.optionABn).toBe('Language');

    const enSanitized = sanitizeDraftForMode(sampleDraft(), 'english');
    expect(enSanitized.questionBn).toBe('');
    expect(enSanitized.optionABn).toBe('');
    expect(enSanitized.questionEn).toBe('What is Java?');
  });

  it('blocks General Subject publishing when Bengali translation is missing', () => {
    const err = validateGeneralSubjectTranslations({
      titleEn: 'Java Midterm',
      titleBn: '',
      instructionsEn: 'Read carefully',
      instructionsBn: 'মনোযোগ দিয়ে পড়ুন',
      allowEnglish: true,
      allowBengali: true,
      drafts: [sampleDraft()],
    });
    expect(err).toBe('Bengali translation incomplete.');

    const ok = validateExamForPublish({
      titleEn: 'Java Midterm',
      titleBn: 'জাভা মিডটার্ম',
      subject: 'Computer Science',
      semester: 'Semester 1',
      instructionsEn: 'Read carefully',
      instructionsBn: 'মনোযোগ দিয়ে পড়ুন',
      allowEnglish: true,
      allowBengali: true,
      drafts: [sampleDraft()],
    });
    expect(ok).toBeNull();
  });
});

describe('OCR Question Parser (English & Bengali)', () => {
  it('parses numbered English MCQs with 2-column inline options and marks', () => {
    const raw = [
      'Midterm Computer Science',
      'Subject: Computer Science',
      '1. What is Java? [2 marks]',
      'a) Programming Language   b) Operating System',
      'c) Hardware   d) Browser',
      'Q2. Which protocol is stateless?',
      '(A) FTP (B) HTTP (C) SSH (D) SMTP',
    ].join('\n');

    const res = parseLocalOcrTextToQuestions({
      fullText: raw,
      lines: [],
      averageConfidence: 0.9,
    });

    expect(res.sourceLanguage).toBe('en');
    expect(res.suggestedTitle).toBe('Midterm Computer Science');
    expect(res.suggestedSubject).toBe('Computer Science');
    expect(res.questions).toHaveLength(2);
    expect(res.questions[0].questionEn).toBe('What is Java?');
    expect(res.questions[0].marks).toBe(2);
    expect(res.questions[0].optionAEn).toBe('Programming Language');
    expect(res.questions[0].optionBEn).toBe('Operating System');
    expect(res.questions[1].optionBEn).toBe('HTTP');
  });

  it('parses Bengali question numbers and ক খ গ ঘ options', () => {
    const raw = [
      'প্রশ্ন ১. ভারতের রাজধানী কী?',
      'ক) কলকাতা খ) নয়াদিল্লি',
      'গ) মুম্বাই ঘ) চেন্নাই',
    ].join('\n');

    const res = parseLocalOcrTextToQuestions({
      fullText: raw,
      lines: [],
      averageConfidence: 0.88,
    });

    expect(res.sourceLanguage).toBe('bn');
    expect(res.questions).toHaveLength(1);
    expect(res.questions[0].questionBn).toBe('ভারতের রাজধানী কী?');
    expect(res.questions[0].optionABn).toBe('কলকাতা');
    expect(res.questions[0].optionBBn).toBe('নয়াদিল্লি');
  });
});

describe('Tie-Aware Rankings, Timer & Cache Key Parity', () => {
  it('computes tie-aware examRank and subjectRank', () => {
    const mk = (id: string, student: string, marks: number): ExamResult => ({
      id,
      examId: 'exam_1',
      examTitle: 'Test',
      subject: 'Physics',
      studentId: student,
      studentName: student,
      semester: 'Sem 1',
      totalQuestions: 10,
      correctCount: marks,
      incorrectCount: 10 - marks,
      originalMarks: marks,
      finalMarks: marks,
      totalMarks: 10,
      percentage: marks * 10,
      rank: 0,
      status: marks >= 4 ? 'passed' : 'failed',
      published: true,
      overrideLogs: [],
      createdAtMillis: 0,
      updatedAtMillis: 0,
    });

    const ranked = computeExamRanks([
      mk('r1', 'A', 9),
      mk('r2', 'B', 9),
      mk('r3', 'C', 7),
    ]);
    expect(ranked.map((r) => r.rank)).toEqual([1, 1, 3]);

    const subjectRankings = computeSubjectRankings(ranked);
    expect(subjectRankings.map((r) => r.subjectRank)).toEqual([1, 1, 3]);
  });

  it('computes wall-clock remaining seconds accurately', () => {
    const start = 1_700_000_000_000;
    const rem = computeRemainingSeconds(start, 30, start + 125_000);
    expect(rem).toBe(30 * 60 - 125);
  });

  it('matches Android SHA-256 normalized translation_cache keys across subtle and fallback implementations', async () => {
    const k1 = await buildTranslationCacheKey('en', 'bn', '  What   is   Java? ');
    const k2 = await buildTranslationCacheKey('en', 'bn', 'What is Java?');
    const kSync = sha256HexSync('en|bn|What is Java?');
    expect(k1).toBe(k2);
    expect(kSync).toBe(k1);
    expect(k1).toMatch(/^[a-f0-9]{64}$/);
    expect(safeUuid()).toMatch(/^[a-f0-9-]{36}$/i);
  });

  it('normalizes semester variants and All Semesters exams consistently with Android', () => {
    expect(normalizeSemesterKey('Sem 1')).toBe('semester 1');
    expect(normalizeSemesterKey('1st Semester')).toBe('semester 1');
    expect(normalizeSemesterKey('1')).toBe('semester 1');
    expect(normalizeSemesterKey('Class XI')).toBe('class 11');
    expect(normalizeSemesterKey('All Semesters')).toBe('all');

    const mkExam = (id: string, semester: string): Exam => ({
      id,
      titleEn: `Exam ${id}`,
      titleBn: '',
      subject: 'Physics',
      semester,
      examDate: '2026-10-01',
      durationMinutes: 30,
      passPercentage: 40,
      status: 'published',
      teacherId: 't1',
      teacherName: 'Prof',
      questionCount: 1,
      totalMarks: 2,
      allowEnglish: true,
      allowBengali: false,
      instructionsEn: '',
      instructionsBn: '',
      createdAtMillis: 0,
      updatedAtMillis: 0,
    });

    const exams = [
      mkExam('e_sem1_short', 'Sem 1'),
      mkExam('e_sem3', 'Semester 3'),
      mkExam('e_all', 'All Semesters'),
    ];
    const matched = filterExamsBySemester(exams, 'Semester 1').map((e) => e.id);
    expect(matched).toEqual(['e_sem1_short', 'e_all']);
  });
});

describe('Staff Passcode & Class Presets', () => {
  it('verifies configured staff passcode for teacher and admin sections and rejects invalid inputs', () => {
    expect(verifyStaffPasscode('8918767145aA@$', 'teacher')).toBe(true);
    expect(verifyStaffPasscode('8918767145aA@$', 'admin')).toBe(true);
    expect(verifyStaffPasscode('8918767145aa@$', 'admin')).toBe(false);
    expect(verifyStaffPasscode('', 'teacher')).toBe(false);
  });

  it('includes Class V through XII and Semester presets and filters Class X exams properly', () => {
    expect(CLASS_AND_SEMESTER_PRESETS).toContain('Class V');
    expect(CLASS_AND_SEMESTER_PRESETS).toContain('Class X');
    expect(CLASS_AND_SEMESTER_PRESETS).toContain('Class XII');
    expect(CLASS_AND_SEMESTER_PRESETS).toContain('Semester 1');

    const mkClassExam = (id: string, semester: string): Exam => ({
      id,
      titleEn: `Exam ${id}`,
      titleBn: '',
      subject: 'Mathematics',
      semester,
      examDate: '2026-10-01',
      durationMinutes: 45,
      passPercentage: 40,
      status: 'published',
      teacherId: 't1',
      teacherName: 'Faculty',
      questionCount: 5,
      totalMarks: 10,
      allowEnglish: true,
      allowBengali: false,
      instructionsEn: '',
      instructionsBn: '',
      createdAtMillis: 0,
      updatedAtMillis: 0,
    });

    const filtered = filterExamsBySemester(
      [mkClassExam('c10', 'Class X'), mkClassExam('c9', 'Class IX'), mkClassExam('call', 'All Semesters')],
      'Class X'
    ).map((e) => e.id);
    expect(filtered).toEqual(['c10', 'call']);
  });
});
