import * as pdfjsLib from 'pdfjs-dist';
import Tesseract from 'tesseract.js';
import type { ExamLanguage, QuestionDraft, StorageCategoryFolder } from '../types/models';
import {
  DEFAULT_INSTRUCTIONS_BN,
  DEFAULT_INSTRUCTIONS_EN,
  containsBengaliScript,
} from '../domain/examHelpers';
import {
  mergeAndDeduplicateQuestions,
  parseLocalOcrTextToQuestions,
  type OcrLineBox,
} from '../domain/ocrParser';

// Bundle-safe PDF.js worker URL via Vite module worker resolution
pdfjsLib.GlobalWorkerOptions.workerSrc = new URL(
  'pdfjs-dist/build/pdf.worker.min.mjs',
  import.meta.url
).toString();

export interface OcrProgressUpdate {
  stageLabel: string;
  completedPages: number;
  totalPages: number;
  extractedCount: number;
}

export interface BrowserOcrOutcome {
  rawText: string;
  suggestedTitle: string;
  suggestedSubject: string;
  suggestedInstructionsEn: string;
  suggestedInstructionsBn: string;
  sourceLanguage: ExamLanguage;
  questions: QuestionDraft[];
  pagesProcessed: number;
  averageConfidence: number;
  engineUsed: string;
  category: StorageCategoryFolder;
}

function tesseractResultToBoxes(data: Tesseract.Page): OcrLineBox[] {
  const boxes: OcrLineBox[] = [];
  const blocks = data.blocks ?? [];
  for (const block of blocks) {
    for (const para of block.paragraphs) {
      for (const line of para.lines) {
        const text = line.text.trim();
        if (!text) continue;
        boxes.push({
          text,
          left: line.bbox.x0,
          top: line.bbox.y0,
          right: line.bbox.x1,
          bottom: line.bbox.y1,
          confidence: Math.min(1, Math.max(0.2, (line.confidence || 80) / 100)),
        });
      }
    }
  }
  return boxes;
}

async function recognizeCanvas(
  canvas: HTMLCanvasElement,
  langPack: string,
  pageIndex: number
) {
  const result = await Tesseract.recognize(canvas, langPack);
  const fullText = result.data.text ?? '';
  const boxes = tesseractResultToBoxes(result.data);
  const avgConf = Math.min(1, Math.max(0.25, (result.data.confidence || 78) / 100));
  return parseLocalOcrTextToQuestions(
    { fullText, lines: boxes, averageConfidence: avgConf },
    pageIndex,
    `Tesseract.js (${langPack})`
  );
}

async function imageFileToCanvas(file: File): Promise<HTMLCanvasElement> {
  const maxDim = 2200;
  const canvas = document.createElement('canvas');
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Could not acquire 2D canvas context for OCR.');

  if (typeof createImageBitmap === 'function') {
    try {
      const bitmap = await createImageBitmap(file);
      try {
        const scale = Math.min(1, maxDim / Math.max(bitmap.width, bitmap.height));
        canvas.width = Math.max(1, Math.round(bitmap.width * scale));
        canvas.height = Math.max(1, Math.round(bitmap.height * scale));
        ctx.fillStyle = '#FFFFFF';
        ctx.fillRect(0, 0, canvas.width, canvas.height);
        ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
        return canvas;
      } finally {
        bitmap.close();
      }
    } catch {
      // Fall back to HTMLImageElement decoding for mobile Safari / unsupported blob formats
    }
  }

  const objectUrl = URL.createObjectURL(file);
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () => reject(new Error('Could not decode selected image for OCR.'));
      el.src = objectUrl;
    });
    const width = img.naturalWidth || img.width || 1;
    const height = img.naturalHeight || img.height || 1;
    const scale = Math.min(1, maxDim / Math.max(width, height));
    canvas.width = Math.max(1, Math.round(width * scale));
    canvas.height = Math.max(1, Math.round(height * scale));
    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
    return canvas;
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
}

export async function runBrowserImageOcr(params: {
  file: File;
  category: 'ocr_images' | 'camera_captures';
  includeBengaliOcr?: boolean;
  onProgress?: (u: OcrProgressUpdate) => void;
}): Promise<BrowserOcrOutcome> {
  const { file, category, includeBengaliOcr = true, onProgress } = params;
  onProgress?.({
    stageLabel: 'Preparing image for browser OCR...',
    completedPages: 0,
    totalPages: 1,
    extractedCount: 0,
  });

  const canvas = await imageFileToCanvas(file);
  const langPack = includeBengaliOcr ? 'eng+ben' : 'eng';
  onProgress?.({
    stageLabel: `Running OCR (${langPack})...`,
    completedPages: 0,
    totalPages: 1,
    extractedCount: 0,
  });

  const parsed = await recognizeCanvas(canvas, langPack, 0);
  onProgress?.({
    stageLabel: `Extracted ${parsed.questions.length} question(s)`,
    completedPages: 1,
    totalPages: 1,
    extractedCount: parsed.questions.length,
  });

  return {
    rawText: parsed.rawOcrSummary,
    suggestedTitle: parsed.suggestedTitle,
    suggestedSubject: parsed.suggestedSubject,
    suggestedInstructionsEn: DEFAULT_INSTRUCTIONS_EN,
    suggestedInstructionsBn: DEFAULT_INSTRUCTIONS_BN,
    sourceLanguage: parsed.sourceLanguage,
    questions: parsed.questions,
    pagesProcessed: 1,
    averageConfidence: parsed.averageConfidence,
    engineUsed: parsed.engineUsed,
    category,
  };
}

export async function runBrowserPdfOcr(params: {
  file: File;
  includeBengaliOcr?: boolean;
  maxPages?: number;
  onProgress?: (u: OcrProgressUpdate) => void;
}): Promise<BrowserOcrOutcome> {
  const { file, includeBengaliOcr = true, maxPages = 15, onProgress } = params;
  const buf = await file.arrayBuffer();
  const pdf = await pdfjsLib.getDocument({ data: new Uint8Array(buf) }).promise;
  const totalPages = Math.min(pdf.numPages, maxPages);

  const allDrafts: QuestionDraft[] = [];
  const rawChunks: string[] = [];
  let title = '';
  let subject = '';
  let confSum = 0;
  let engineUsed = 'PDF.js Text Layer';
  const langPack = includeBengaliOcr ? 'eng+ben' : 'eng';

  for (let p = 1; p <= totalPages; p += 1) {
    onProgress?.({
      stageLabel: `Processing PDF page ${p} of ${totalPages}...`,
      completedPages: p - 1,
      totalPages,
      extractedCount: allDrafts.length,
    });

    const page = await pdf.getPage(p);
    // Try direct PDF embedded text first (instant + 100% accurate for digital PDFs)
    const textContent = await page.getTextContent();
    const linesMap = new Map<number, OcrLineBox[]>();
    for (const item of textContent.items) {
      if (!('str' in item) || !item.str.trim()) continue;
      const x = item.transform[4] ?? 0;
      const y = Math.round((item.transform[5] ?? 0) / 4) * 4;
      const w = item.width ?? 40;
      const h = item.height ?? 12;
      const arr = linesMap.get(y) ?? [];
      arr.push({
        text: item.str,
        left: Math.round(x),
        top: Math.round(10000 - y),
        right: Math.round(x + w),
        bottom: Math.round(10000 - y + h),
        confidence: 0.96,
      });
      linesMap.set(y, arr);
    }

    const textBoxes = Array.from(linesMap.values()).flat();
    const embeddedText = textBoxes.map((b) => b.text).join(' ').trim();

    let pageResult;
    if (embeddedText.length >= 40) {
      pageResult = parseLocalOcrTextToQuestions(
        {
          fullText: embeddedText,
          lines: textBoxes,
          averageConfidence: 0.95,
        },
        p - 1,
        'PDF.js Text Layer'
      );
    } else {
      // Scanned image PDF: render at 2.0x scale and run Tesseract.js OCR
      const viewport = page.getViewport({ scale: 2.0 });
      const canvas = document.createElement('canvas');
      canvas.width = Math.ceil(viewport.width);
      canvas.height = Math.ceil(viewport.height);
      const ctx = canvas.getContext('2d');
      if (!ctx) throw new Error('Could not initialize canvas for PDF rendering.');
      ctx.fillStyle = '#FFFFFF';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      await page.render({ canvasContext: ctx, viewport }).promise;
      pageResult = await recognizeCanvas(canvas, langPack, p - 1);
      engineUsed = pageResult.engineUsed;
    }

    if (!title && pageResult.suggestedTitle) title = pageResult.suggestedTitle;
    if (!subject && pageResult.suggestedSubject) subject = pageResult.suggestedSubject;
    if (pageResult.rawOcrSummary) rawChunks.push(`--- Page ${p} ---\n${pageResult.rawOcrSummary}`);
    confSum += pageResult.averageConfidence;
    allDrafts.push(...pageResult.questions);

    onProgress?.({
      stageLabel: `Processed page ${p}/${totalPages} (${allDrafts.length} questions found)`,
      completedPages: p,
      totalPages,
      extractedCount: allDrafts.length,
    });
  }

  const deduped = mergeAndDeduplicateQuestions(allDrafts);
  const rawCombined = rawChunks.join('\n\n');
  const isBn =
    deduped.some((d) => containsBengaliScript(d.questionBn)) ||
    containsBengaliScript(rawCombined);

  return {
    rawText: rawCombined,
    suggestedTitle: title,
    suggestedSubject: subject,
    suggestedInstructionsEn: DEFAULT_INSTRUCTIONS_EN,
    suggestedInstructionsBn: DEFAULT_INSTRUCTIONS_BN,
    sourceLanguage: isBn ? 'bn' : 'en',
    questions: deduped,
    pagesProcessed: totalPages,
    averageConfidence: totalPages > 0 ? confSum / totalPages : 0.8,
    engineUsed,
    category: 'question_papers_pdf',
  };
}
