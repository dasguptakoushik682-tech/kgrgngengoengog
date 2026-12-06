import { doc, getDoc, serverTimestamp, setDoc, type Firestore } from 'firebase/firestore';
import type {
  ExamLanguage,
  QuestionDraft,
  TranslationDiagnosticsState,
} from '../types/models';
import {
  DEFAULT_INSTRUCTIONS_BN,
  DEFAULT_INSTRUCTIONS_EN,
  TRANSLATION_UNAVAILABLE_MSG,
  containsBengaliScript,
  containsLatinLetters,
} from '../domain/examHelpers';
import { sha256Hex } from '../domain/cryptoUtils';

export const COLLECTIONS_TRANSLATION_CACHE = 'translation_cache';
const LOCAL_STORAGE_CACHE_KEY = 'vidyasagar_translation_cache_v1';

export function normalizeTranslationSource(text: string): string {
  return text.trim().replace(/\s+/g, ' ');
}

export async function buildTranslationCacheKey(
  sourceLang: ExamLanguage,
  targetLang: ExamLanguage,
  sourceText: string
): Promise<string> {
  const norm = normalizeTranslationSource(sourceText);
  const raw = `${sourceLang.toLowerCase()}|${targetLang.toLowerCase()}|${norm}`;
  return sha256Hex(raw);
}

const memoryCache = new Map<string, string>();
let localCacheHydrated = false;

function hydrateLocalStorageCache(): void {
  if (localCacheHydrated || typeof window === 'undefined') return;
  localCacheHydrated = true;
  try {
    const raw = window.localStorage.getItem(LOCAL_STORAGE_CACHE_KEY);
    if (!raw) return;
    const parsed = JSON.parse(raw) as Record<string, string>;
    Object.entries(parsed).forEach(([k, v]) => {
      if (typeof v === 'string' && v.trim()) memoryCache.set(k, v);
    });
  } catch {
    // Ignore storage quota or parse issues
  }
}

function persistLocalStorageCache(): void {
  if (typeof window === 'undefined') return;
  try {
    const entries = Array.from(memoryCache.entries()).slice(-500);
    window.localStorage.setItem(LOCAL_STORAGE_CACHE_KEY, JSON.stringify(Object.fromEntries(entries)));
  } catch {
    // Ignore private mode / quota limits
  }
}

export class SharedTranslationCache {
  private db: Firestore | null;
  private uid: string | null;
  private canWriteCloud: boolean;

  constructor(db: Firestore | null, uid: string | null, canWriteCloud: boolean) {
    this.db = db;
    this.uid = uid;
    this.canWriteCloud = canWriteCloud;
    hydrateLocalStorageCache();
  }

  async get(
    sourceLang: ExamLanguage,
    targetLang: ExamLanguage,
    sourceText: string
  ): Promise<{ text: string; hitSource: string } | null> {
    if (!sourceText.trim()) return null;
    const key = await buildTranslationCacheKey(sourceLang, targetLang, sourceText);
    const localHit = memoryCache.get(key);
    if (localHit) {
      return { text: localHit, hitSource: 'Browser Cache' };
    }
    if (!this.db) return null;
    try {
      const snap = await getDoc(doc(this.db, COLLECTIONS_TRANSLATION_CACHE, key));
      if (snap.exists()) {
        const translatedText = String(snap.data().translatedText ?? '').trim();
        if (translatedText) {
          memoryCache.set(key, translatedText);
          persistLocalStorageCache();
          return { text: translatedText, hitSource: 'Firestore Cache' };
        }
      }
    } catch {
      // Non-fatal offline cache miss
    }
    return null;
  }

  async put(
    sourceLang: ExamLanguage,
    targetLang: ExamLanguage,
    sourceText: string,
    translatedText: string,
    engineUsed: string
  ): Promise<void> {
    const norm = normalizeTranslationSource(sourceText);
    const cleanTarget = translatedText.trim();
    if (!norm || !cleanTarget) return;
    const key = await buildTranslationCacheKey(sourceLang, targetLang, norm);
    memoryCache.set(key, cleanTarget);
    persistLocalStorageCache();

    if (!this.db || !this.uid || !this.canWriteCloud) return;
    try {
      await setDoc(
        doc(this.db, COLLECTIONS_TRANSLATION_CACHE, key),
        {
          cacheKey: key,
          sourceLang,
          targetLang,
          sourceText: norm.slice(0, 2000),
          translatedText: cleanTarget.slice(0, 3000),
          engineUsed: engineUsed.slice(0, 80) || 'Web Translation Cache',
          createdBy: this.uid.slice(0, 128),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        },
        { merge: false }
      );
    } catch {
      // If entry already exists or user is non-staff, ignore safely (update rule check)
    }
  }
}

export interface TextTranslationResult {
  translatedText: string;
  engineUsed: string;
  cacheHit: boolean;
}

export async function translateTextViaBrowser(
  text: string,
  sourceLang: ExamLanguage,
  targetLang: ExamLanguage,
  cache: SharedTranslationCache
): Promise<TextTranslationResult | null> {
  const clean = text.trim();
  if (!clean) return { translatedText: '', engineUsed: 'Empty', cacheHit: false };
  if (sourceLang === targetLang) {
    return { translatedText: clean, engineUsed: 'Same Language', cacheHit: false };
  }
  if (!/[a-zA-Z\u0980-\u09FF]/.test(clean)) {
    return { translatedText: clean, engineUsed: 'Pass-through', cacheHit: false };
  }

  // 1. Check Shared Cache (Browser + Firestore translation_cache)
  const cached = await cache.get(sourceLang, targetLang, clean);
  if (cached) {
    return {
      translatedText: cached.text,
      engineUsed: cached.hitSource,
      cacheHit: true,
    };
  }

  // 2. Chrome Built-in On-Device Translator API (Chrome 138+ Translator API if available)
  try {
    const win = window as unknown as {
      Translator?: {
        availability?: (opts: { sourceLanguage: string; targetLanguage: string }) => Promise<string>;
        create: (opts: { sourceLanguage: string; targetLanguage: string }) => Promise<{
          translate: (s: string) => Promise<string>;
          destroy?: () => void;
        }>;
      };
    };
    if (win.Translator?.create) {
      const avail = win.Translator.availability
        ? await win.Translator.availability({ sourceLanguage: sourceLang, targetLanguage: targetLang })
        : 'available';
      if (avail !== 'unavailable') {
        const translator = await win.Translator.create({
          sourceLanguage: sourceLang,
          targetLanguage: targetLang,
        });
        const result = (await translator.translate(clean)).trim();
        translator.destroy?.();
        if (result) {
          await cache.put(sourceLang, targetLang, clean, result, 'Chrome On-Device Translator');
          return {
            translatedText: result,
            engineUsed: 'Chrome On-Device Translator',
            cacheHit: false,
          };
        }
      }
    }
  } catch {
    // Fall through to free web translation endpoint
  }

  // 3. Free public Google Translate web endpoint (gtx, no API key required)
  try {
    const url = `https://translate.googleapis.com/translate_a/single?client=gtx&sl=${sourceLang}&tl=${targetLang}&dt=t&q=${encodeURIComponent(
      clean
    )}`;
    const resp = await fetch(url);
    if (resp.ok) {
      const data = (await resp.json()) as unknown[];
      if (Array.isArray(data[0])) {
        const translated = (data[0] as unknown[][])
          .map((seg) => (typeof seg[0] === 'string' ? seg[0] : ''))
          .join('')
          .trim();
        if (translated) {
          await cache.put(sourceLang, targetLang, clean, translated, 'Web Translation Engine');
          return {
            translatedText: translated,
            engineUsed: 'Web Translation Engine',
            cacheHit: false,
          };
        }
      }
    }
  } catch {
    // Fall through to MyMemory fallback
  }

  // 4. MyMemory free fallback endpoint (limited to <= 500 chars)
  if (clean.length <= 450) {
    try {
      const url = `https://api.mymemory.translated.net/get?q=${encodeURIComponent(
        clean
      )}&langpair=${sourceLang}|${targetLang}`;
      const resp = await fetch(url);
      if (resp.ok) {
        const json = (await resp.json()) as {
          responseStatus?: number;
          responseData?: { translatedText?: string };
        };
        const out = json.responseData?.translatedText?.trim() ?? '';
        if (json.responseStatus === 200 && out) {
          await cache.put(sourceLang, targetLang, clean, out, 'MyMemory Fallback');
          return {
            translatedText: out,
            engineUsed: 'MyMemory Fallback',
            cacheHit: false,
          };
        }
      }
    } catch {
      // Non-blocking failure
    }
  }

  return null;
}

export interface BilingualTranslateOutcome {
  titleEn: string;
  titleBn: string;
  instructionsEn: string;
  instructionsBn: string;
  drafts: QuestionDraft[];
  diagnostics: TranslationDiagnosticsState;
}

export async function translateExamDraftsBilingual(params: {
  titleEn: string;
  titleBn: string;
  instructionsEn: string;
  instructionsBn: string;
  drafts: QuestionDraft[];
  cache: SharedTranslationCache;
}): Promise<BilingualTranslateOutcome> {
  const { cache } = params;
  let titleEn = params.titleEn.trim();
  let titleBn = params.titleBn.trim();
  let instructionsEn = params.instructionsEn.trim();
  let instructionsBn = params.instructionsBn.trim();

  let successCount = 0;
  let failureCount = 0;
  let cacheHits = 0;
  const engines = new Set<string>();
  let lastError: string | null = null;

  const sampleSource =
    params.drafts[0]?.questionEn.trim() ||
    params.drafts[0]?.questionBn.trim() ||
    titleEn ||
    titleBn ||
    null;

  const isSourceBn =
    (!titleEn && containsBengaliScript(titleBn)) ||
    params.drafts.some((d) => !d.questionEn.trim() && containsBengaliScript(d.questionBn));

  const translatePair = async (
    enVal: string,
    bnVal: string
  ): Promise<{ en: string; bn: string }> => {
    const cleanEn = enVal.trim();
    const cleanBn = bnVal.trim();
    if (cleanEn && !cleanBn) {
      const res = await translateTextViaBrowser(cleanEn, 'en', 'bn', cache);
      if (res?.translatedText) {
        successCount += 1;
        if (res.cacheHit) cacheHits += 1;
        engines.add(res.engineUsed);
        return { en: cleanEn, bn: res.translatedText };
      }
      failureCount += 1;
      lastError = TRANSLATION_UNAVAILABLE_MSG;
      return { en: cleanEn, bn: '' };
    }
    if (cleanBn && !cleanEn) {
      const res = await translateTextViaBrowser(cleanBn, 'bn', 'en', cache);
      if (res?.translatedText) {
        successCount += 1;
        if (res.cacheHit) cacheHits += 1;
        engines.add(res.engineUsed);
        return { en: res.translatedText, bn: cleanBn };
      }
      failureCount += 1;
      lastError = TRANSLATION_UNAVAILABLE_MSG;
      return { en: '', bn: cleanBn };
    }
    if (cleanEn && cleanBn && !containsBengaliScript(cleanBn) && containsLatinLetters(cleanEn)) {
      const res = await translateTextViaBrowser(cleanEn, 'en', 'bn', cache);
      if (res?.translatedText) {
        successCount += 1;
        if (res.cacheHit) cacheHits += 1;
        engines.add(res.engineUsed);
        return { en: cleanEn, bn: res.translatedText };
      }
    }
    return { en: cleanEn, bn: cleanBn };
  };

  if (titleEn || titleBn) {
    const tPair = await translatePair(titleEn, titleBn);
    titleEn = tPair.en;
    titleBn = tPair.bn;
  }

  if (!instructionsEn && !instructionsBn) {
    instructionsEn = DEFAULT_INSTRUCTIONS_EN;
    instructionsBn = DEFAULT_INSTRUCTIONS_BN;
  } else {
    const iPair = await translatePair(instructionsEn, instructionsBn);
    instructionsEn = iPair.en || DEFAULT_INSTRUCTIONS_EN;
    instructionsBn = iPair.bn || DEFAULT_INSTRUCTIONS_BN;
  }

  const outDrafts: QuestionDraft[] = [];
  for (const d of params.drafts) {
    const qPair = await translatePair(d.questionEn, d.questionBn);
    const aPair = await translatePair(d.optionAEn, d.optionABn);
    const bPair = await translatePair(d.optionBEn, d.optionBBn);
    const cPair = await translatePair(d.optionCEn, d.optionCBn);
    const dPair = await translatePair(d.optionDEn, d.optionDBn);

    outDrafts.push({
      ...d,
      questionEn: qPair.en,
      questionBn: qPair.bn,
      optionAEn: aPair.en,
      optionABn: aPair.bn,
      optionBEn: bPair.en,
      optionBBn: bPair.bn,
      optionCEn: cPair.en,
      optionCBn: cPair.bn,
      optionDEn: dPair.en,
      optionDBn: dPair.bn,
    });
  }

  const totalOps = successCount + failureCount;
  const status =
    failureCount > 0 && successCount === 0
      ? 'Unavailable'
      : failureCount > 0
      ? 'Failed'
      : 'Success';

  return {
    titleEn,
    titleBn,
    instructionsEn,
    instructionsBn,
    drafts: outDrafts,
    diagnostics: {
      status,
      sourceLanguage: isSourceBn ? 'Bengali (বাংলা)' : 'English',
      targetLanguage: isSourceBn ? 'English' : 'Bengali (বাংলা)',
      successCount,
      failureCount,
      totalCount: totalOps,
      lastError,
      sampleExamTitle: titleBn || titleEn || null,
      sampleSourceQuestion: sampleSource,
      sampleBengaliResult: outDrafts[0]?.questionBn || null,
      engineUsed: Array.from(engines).join(', ') || (cacheHits > 0 ? 'Shared Cache' : 'Web Translation'),
      cacheHits,
    },
  };
}
