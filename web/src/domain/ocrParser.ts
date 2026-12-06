import type { ExamLanguage, QuestionDraft } from '../types/models';
import { safeUuid } from './cryptoUtils';
import { containsBengaliScript } from './examHelpers';

export interface OcrLineBox {
  text: string;
  left: number;
  top: number;
  right: number;
  bottom: number;
  confidence: number;
}

export interface RawOcrPage {
  fullText: string;
  lines: OcrLineBox[];
  averageConfidence: number;
}

export interface PageExtractionResult {
  pageIndex: number;
  suggestedTitle: string;
  suggestedSubject: string;
  sourceLanguage: ExamLanguage;
  questions: QuestionDraft[];
  rawOcrSummary: string;
  averageConfidence: number;
  engineUsed: string;
}

interface ReconstructedRow {
  text: string;
  confidence: number;
}

interface MutableParsedQuestion {
  questionNumber: number;
  stem: string;
  optA: string;
  optB: string;
  optC: string;
  optD: string;
  activeOption: '' | 'A' | 'B' | 'C' | 'D';
  marks: number;
  confidences: number[];
}

const QUESTION_START_REGEX =
  /^\s*(?:(?:Q\.?|Ques\.?|প্রশ্ন)\s*[(\[]?\s*([0-9০-৯]{1,4})\s*[)\]]?\s*(?:[.:\-)]\s*|\s+)|[(\[]\s*([0-9০-৯]{1,4})\s*[)\]]\s*[.:\-]?\s*|([0-9০-৯]{1,4})\s*(?:[):\-]\s*|\.(?!\d)\s*))(.+)$/;

const OPTION_MARKER_REGEX =
  /(?:^|\s)(?:[(\[]\s*([a-dA-Dকখগঘ])\s*[)\]]\s*|([a-dA-Dকখগঘ])\s*\)\s*|([a-dA-Dকখগঘ])\s*[.:]\s+)/g;

const STANDALONE_OPTION_PREFIX_REGEX =
  /^\s*(?:[(\[]\s*([a-dA-Dকখগঘ])\s*[)\]]\s*|([a-dA-Dকখগঘ])\s*\)\s*|([a-dA-Dকখগঘ])\s*[.:]\s+)(.+)$/;

const INLINE_MARKS_REGEX = /[\[(]\s*(\d{1,2})\s*(?:marks?|pts?|m)\s*[\])]/i;
const PAGE_FOOTER_REGEX = /^(?:page\s*\d+(?:\s*of\s*\d+)?|-?\s*\d+\s*-?)$/i;

function firstNonBlankGroup(match: RegExpMatchArray, indices: number[]): string {
  for (const idx of indices) {
    const val = match[idx];
    if (val && val.trim().length > 0) return val;
  }
  return '';
}

function normalizeIndicDigits(input: string): string {
  return input.replace(/[০-৯]/g, (ch) => String(ch.charCodeAt(0) - '০'.charCodeAt(0)));
}

function normalizeOptionKey(raw: string): 'A' | 'B' | 'C' | 'D' {
  switch (raw.toLowerCase()) {
    case 'a':
    case 'ক':
      return 'A';
    case 'b':
    case 'খ':
      return 'B';
    case 'c':
    case 'গ':
      return 'C';
    case 'd':
    case 'ঘ':
      return 'D';
    default:
      return 'A';
  }
}

export function reconstructSpatialRows(lines: OcrLineBox[]): ReconstructedRow[] {
  if (lines.length === 0) return [];
  const sorted = lines
    .slice()
    .sort((a, b) => a.top - b.top || a.left - b.left);
  const heights = sorted
    .map((l) => Math.max(12, l.bottom - l.top))
    .sort((a, b) => a - b);
  const medianHeight = heights[Math.floor(heights.length / 2)] || 20;
  const rowTolerancePx = Math.max(10, Math.floor(medianHeight * 0.58));

  const rows: OcrLineBox[][] = [];
  for (const line of sorted) {
    const current = rows[rows.length - 1];
    if (!current) {
      rows.push([line]);
      continue;
    }
    const anchorTop = current.reduce((acc, item) => acc + item.top, 0) / current.length;
    if (Math.abs(line.top - anchorTop) <= rowTolerancePx) {
      current.push(line);
    } else {
      rows.push([line]);
    }
  }

  return rows
    .map((rowLines) => {
      const ordered = rowLines.slice().sort((a, b) => a.left - b.left);
      let joined = '';
      ordered.forEach((frag, idx) => {
        if (idx > 0) {
          const gap = frag.left - ordered[idx - 1].right;
          joined += gap > medianHeight * 1.4 ? '   ' : ' ';
        }
        joined += frag.text.trim();
      });
      const avgConf =
        ordered.reduce((acc, l) => acc + l.confidence, 0) / Math.max(1, ordered.length);
      return {
        text: joined.trim(),
        confidence: Math.min(1, Math.max(0.2, avgConf)),
      };
    })
    .filter((r) => r.text.length > 0);
}

function appendContinuation(pq: MutableParsedQuestion, text: string): void {
  const clean = text.trim();
  if (!clean) return;
  switch (pq.activeOption) {
    case '':
      pq.stem = pq.stem ? `${pq.stem} ${clean}` : clean;
      break;
    case 'A':
      pq.optA = pq.optA ? `${pq.optA} ${clean}` : clean;
      break;
    case 'B':
      pq.optB = pq.optB ? `${pq.optB} ${clean}` : clean;
      break;
    case 'C':
      pq.optC = pq.optC ? `${pq.optC} ${clean}` : clean;
      break;
    case 'D':
      pq.optD = pq.optD ? `${pq.optD} ${clean}` : clean;
      break;
  }
}

function assignOption(pq: MutableParsedQuestion, key: 'A' | 'B' | 'C' | 'D', value: string): void {
  if (key === 'A') pq.optA = value;
  if (key === 'B') pq.optB = value;
  if (key === 'C') pq.optC = value;
  if (key === 'D') pq.optD = value;
}

function findOptionMarkers(line: string): RegExpExecArray[] {
  const re = new RegExp(OPTION_MARKER_REGEX.source, 'g');
  const results: RegExpExecArray[] = [];
  let m: RegExpExecArray | null = re.exec(line);
  while (m !== null) {
    results.push(m);
    if (m.index === re.lastIndex) re.lastIndex += 1;
    m = re.exec(line);
  }
  return results;
}

function applyOptionMarkers(
  pq: MutableParsedQuestion,
  line: string,
  markers: RegExpExecArray[]
): void {
  if (markers.length === 0) return;
  const firstIdx = markers[0].index;
  if (firstIdx > 0) {
    appendContinuation(pq, line.slice(0, firstIdx));
  }
  markers.forEach((match, idx) => {
    const rawKey = firstNonBlankGroup(match, [1, 2, 3]);
    const normKey = normalizeOptionKey(rawKey);
    const valueStart = match.index + match[0].length;
    const valueEnd = idx + 1 < markers.length ? markers[idx + 1].index : line.length;
    const val = line.slice(valueStart, valueEnd).trim();
    assignOption(pq, normKey, val);
    pq.activeOption = normKey;
  });
}

export function mergeAndDeduplicateQuestions(drafts: QuestionDraft[]): QuestionDraft[] {
  const seen = new Set<string>();
  const out: QuestionDraft[] = [];
  for (const d of drafts) {
    const sig = (d.questionEn || d.questionBn)
      .toLowerCase()
      .replace(/\s+/g, ' ')
      .trim();
    if (!sig || seen.has(sig)) continue;
    seen.add(sig);
    out.push(d);
  }
  return out;
}

export function parseLocalOcrTextToQuestions(
  rawPage: RawOcrPage,
  pageIndex: number = 0,
  engineUsed: string = 'Tesseract.js (Browser OCR)'
): PageExtractionResult {
  const rows: ReconstructedRow[] =
    rawPage.lines.length > 0
      ? reconstructSpatialRows(rawPage.lines)
      : rawPage.fullText
          .split(/\r?\n/)
          .map((t) => t.trim())
          .filter((t) => t.length > 0)
          .map((t) => ({
            text: t,
            confidence: rawPage.averageConfidence > 0 ? rawPage.averageConfidence : 0.8,
          }));

  let detectedTitle = '';
  let detectedSubject = '';
  const headerLines: string[] = [];
  const parsedList: MutableParsedQuestion[] = [];
  let current: MutableParsedQuestion | null = null;

  for (const row of rows) {
    const line = row.text.trim();
    if (!line || PAGE_FOOTER_REGEX.test(line)) continue;

    const optMatches = findOptionMarkers(line);
    const startsWithOption = STANDALONE_OPTION_PREFIX_REGEX.test(line);
    const qMatch = line.match(QUESTION_START_REGEX);
    const isNewQuestion = qMatch !== null && !startsWithOption;

    if (isNewQuestion && qMatch) {
      if (current) parsedList.push(current);
      const rawNumStr = firstNonBlankGroup(qMatch, [1, 2, 3]);
      const parsedNum = Number.parseInt(normalizeIndicDigits(rawNumStr), 10);
      const qNum = Number.isFinite(parsedNum) && parsedNum >= 1 && parsedNum <= 2000 ? parsedNum : 0;

      let stemAndRest = (qMatch[4] ?? '').trim();
      let marks = 1;
      const marksMatch = stemAndRest.match(INLINE_MARKS_REGEX);
      if (marksMatch) {
        const mVal = Number.parseInt(marksMatch[1], 10);
        if (Number.isFinite(mVal)) marks = Math.min(100, Math.max(1, mVal));
        stemAndRest = stemAndRest.replace(INLINE_MARKS_REGEX, '').trim();
      }

      const nextQ: MutableParsedQuestion = {
        questionNumber: qNum,
        stem: '',
        optA: '',
        optB: '',
        optC: '',
        optD: '',
        activeOption: '',
        marks,
        confidences: [row.confidence],
      };

      const inlineOptMatches = findOptionMarkers(stemAndRest);
      if (inlineOptMatches.length > 0 && inlineOptMatches[0].index > 0) {
        nextQ.stem = stemAndRest.slice(0, inlineOptMatches[0].index).trim();
        applyOptionMarkers(nextQ, stemAndRest, inlineOptMatches);
      } else {
        nextQ.stem = stemAndRest;
      }
      current = nextQ;
      continue;
    }

    if (!current) {
      headerLines.push(line);
      if (!detectedTitle && line.length >= 3 && line.length <= 80) {
        const cleanHeader = line.replace(/^[\[\]*\s]+|[\[\]*\s]+$/g, '');
        if (cleanHeader) detectedTitle = cleanHeader;
      }
      if (!detectedSubject && /subject/i.test(line)) {
        const colonIdx = line.indexOf(':');
        if (colonIdx >= 0) detectedSubject = line.slice(colonIdx + 1).trim();
      }
      continue;
    }

    current.confidences.push(row.confidence);
    if (startsWithOption || optMatches.length > 0) {
      let markers = optMatches;
      if (markers.length === 0) {
        const single = STANDALONE_OPTION_PREFIX_REGEX.exec(line);
        if (single) markers = [single];
      }
      applyOptionMarkers(current, line, markers);
    } else {
      appendContinuation(current, line);
    }
  }
  if (current) parsedList.push(current);

  if (parsedList.length === 0 && rows.length > 0) {
    const hasAnyOptions = rows.some(
      (r) => STANDALONE_OPTION_PREFIX_REGEX.test(r.text) || findOptionMarkers(r.text).length > 0
    );
    if (hasAnyOptions) {
      let fallbackQ: MutableParsedQuestion | null = null;
      rows.forEach((row, idx) => {
        const line = row.text.trim();
        if (!line || PAGE_FOOTER_REGEX.test(line)) return;
        const startsOpt = STANDALONE_OPTION_PREFIX_REGEX.test(line);
        const inlineOpts = findOptionMarkers(line);

        if (!startsOpt) {
          const prevCompleted =
            fallbackQ !== null &&
            [fallbackQ.optA, fallbackQ.optB, fallbackQ.optC, fallbackQ.optD].filter(
              (o) => o.trim().length > 0
            ).length >= 2;
          const nextRow = rows[idx + 1]?.text.trim() ?? '';
          const nextRowStartsOpt =
            STANDALONE_OPTION_PREFIX_REGEX.test(nextRow) || findOptionMarkers(nextRow).length > 0;
          const looksLikeNewStem =
            line.endsWith('?') || line.endsWith('।') || inlineOpts.length > 0 || nextRowStartsOpt;

          if (!fallbackQ || (prevCompleted && looksLikeNewStem)) {
            if (fallbackQ && fallbackQ.stem.trim()) parsedList.push(fallbackQ);
            const nextQ: MutableParsedQuestion = {
              questionNumber: 0,
              stem: '',
              optA: '',
              optB: '',
              optC: '',
              optD: '',
              activeOption: '',
              marks: 1,
              confidences: [row.confidence],
            };
            if (inlineOpts.length > 0 && inlineOpts[0].index > 0) {
              nextQ.stem = line.slice(0, inlineOpts[0].index).trim();
              applyOptionMarkers(nextQ, line, inlineOpts);
            } else {
              nextQ.stem = line;
            }
            fallbackQ = nextQ;
          } else {
            fallbackQ.confidences.push(row.confidence);
            appendContinuation(fallbackQ, line);
          }
        } else {
          if (!fallbackQ) {
            fallbackQ = {
              questionNumber: 0,
              stem: '',
              optA: '',
              optB: '',
              optC: '',
              optD: '',
              activeOption: '',
              marks: 1,
              confidences: [row.confidence],
            };
          } else {
            fallbackQ.confidences.push(row.confidence);
          }
          let markers = inlineOpts;
          if (markers.length === 0) {
            const single = STANDALONE_OPTION_PREFIX_REGEX.exec(line);
            if (single) markers = [single];
          }
          applyOptionMarkers(fallbackQ, line, markers);
        }
      });
      if (fallbackQ && (fallbackQ as MutableParsedQuestion).stem.trim()) {
        parsedList.push(fallbackQ);
      }
    }
  }

  const isBengaliDoc = parsedList.some(
    (pq) => containsBengaliScript(pq.stem) || containsBengaliScript(pq.optA)
  );

  const drafts: QuestionDraft[] = [];
  for (const pq of parsedList) {
    const stem = pq.stem.trim();
    if (!stem) continue;
    const nonBlankOpts = [pq.optA, pq.optB, pq.optC, pq.optD].filter((o) => o.trim()).length;
    const avgConf =
      pq.confidences.length > 0
        ? pq.confidences.reduce((a, b) => a + b, 0) / pq.confidences.length
        : 0.8;
    const structuralFactor = nonBlankOpts === 4 ? 1.0 : nonBlankOpts >= 2 ? 0.72 : 0.45;
    const finalConf = Math.min(1, Math.max(0.15, avgConf * structuralFactor));
    const isBn = isBengaliDoc || containsBengaliScript(stem);
    const id = `q_${safeUuid().slice(0, 8)}`;

    if (isBn) {
      drafts.push({
        id,
        questionEn: '',
        questionBn: stem,
        optionAEn: '',
        optionABn: pq.optA.trim() || 'বিকল্প ক',
        optionBEn: '',
        optionBBn: pq.optB.trim() || 'বিকল্প খ',
        optionCEn: '',
        optionCBn: pq.optC.trim() || 'বিকল্প গ',
        optionDEn: '',
        optionDBn: pq.optD.trim() || 'বিকল্প ঘ',
        correctOption: '',
        marks: pq.marks,
        questionNumber: pq.questionNumber,
        sourcePage: pageIndex + 1,
        ocrConfidence: finalConf,
        origin: 'ocr',
      });
    } else {
      drafts.push({
        id,
        questionEn: stem,
        questionBn: '',
        optionAEn: pq.optA.trim() || 'Option A',
        optionABn: '',
        optionBEn: pq.optB.trim() || 'Option B',
        optionBBn: '',
        optionCEn: pq.optC.trim() || 'Option C',
        optionCBn: '',
        optionDEn: pq.optD.trim() || 'Option D',
        optionDBn: '',
        correctOption: '',
        marks: pq.marks,
        questionNumber: pq.questionNumber,
        sourcePage: pageIndex + 1,
        ocrConfidence: finalConf,
        origin: 'ocr',
      });
    }
  }

  const deduped = mergeAndDeduplicateQuestions(drafts);
  const pageConf =
    deduped.length > 0
      ? deduped.reduce((a, d) => a + d.ocrConfidence, 0) / deduped.length
      : rawPage.averageConfidence;

  const fallbackSubject =
    headerLines
      .find((l) => l.length >= 3 && l.length <= 45)
      ?.replace(/^[\[\]*\s]+|[\[\]*\s]+$/g, '') ?? '';

  return {
    pageIndex,
    suggestedTitle: detectedTitle,
    suggestedSubject: detectedSubject || fallbackSubject,
    sourceLanguage: isBengaliDoc ? 'bn' : 'en',
    questions: deduped,
    rawOcrSummary: rawPage.fullText,
    averageConfidence: pageConf,
    engineUsed,
  };
}
