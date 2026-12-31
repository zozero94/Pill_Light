import {
  MAX_FUZZY_QUERY_CHARS,
  MAX_FUZZY_TARGET_CHARS,
  SALT_HYDRATE_SUFFIX_REGEX,
  extractCoreProductStem,
  extractDosageFormCategory,
  extractDosageNumbers,
  extractProductPrefixBeforeBracket,
  extractReleaseModifier,
  stripLeadingReimbursementPrefix,
} from "./drug-normalizer";
import {
  computeVisualJamoDistance,
  decomposeHangulJamo,
  editDistance,
  extractChoseong,
  extractHangulJungseongSkeleton,
  type VisualJamoDistance,
} from "./hangul-distance";
import {
  extractBracketIngredientTokens,
  extractIngredientLookupKeys,
} from "./ingredient-keys";

export interface MasterIndexFields {
  stem: string;
  stemLen: number;
  formCat: string;
  isEr: number;
  dosageKey: string;
  vowels: string;
  choseong: string;
  jamo: string;
}

export function buildMasterIndexFields(itemName: string, formName: string = ""): MasterIndexFields {
  const stem = extractCoreProductStem(itemName);
  const formCat = extractDosageFormCategory(itemName, formName) ?? "OTHER";
  const isEr = extractReleaseModifier(itemName, formName) === "ER" ? 1 : 0;
  const dosageKey = extractDosageNumbers(itemName).join("/");
  return {
    stem,
    stemLen: Array.from(stem).length,
    formCat,
    isEr,
    dosageKey,
    vowels: extractHangulJungseongSkeleton(stem),
    choseong: extractChoseong(itemName),
    jamo: decomposeHangulJamo(stem),
  };
}

export interface MasterTypoCandidate {
  itemSeq: string;
  itemName: string;
  stem?: string;
  formCat?: string;
  isEr?: number;
  dosageKey?: string;
  ingrName?: string;
}

const NON_INGREDIENT_BRACKET_TAG_REGEX =
  /^(?:비급여|급여|전액|보험|비보험|전문|일반|원외|원내|조제|대체|대체조제|향정|마약|오리지널|제네릭|일회용|무방부제|취침전|식후|식전)$/;

function collectHangulIngredientKeys(tokens: string[]): string[] {
  const keys = new Set<string>();
  for (const token of tokens) {
    const trimmed = token.trim();
    if (!trimmed || NON_INGREDIENT_BRACKET_TAG_REGEX.test(trimmed)) continue;
    const parsed = extractIngredientLookupKeys(trimmed.slice(0, 30));
    for (const k of [...parsed.exact, ...parsed.base]) {
      if (/[가-힣]/.test(k) && Array.from(k).length >= 2) {
        keys.add(k);
      }
    }
  }
  return Array.from(keys);
}

function extractScannedBracketIngredientKeys(rawName: string): string[] {
  const stripped = stripLeadingReimbursementPrefix(rawName);
  const tokens = extractBracketIngredientTokens(stripped)
    .filter((t) => !NON_INGREDIENT_BRACKET_TAG_REGEX.test(t.trim()))
    .slice(0, 6);
  return collectHangulIngredientKeys(tokens);
}

function hasCompatibleBracketIngredient(
  scannedKeys: string[],
  candName: string,
  candIngrName?: string,
): boolean {
  if (scannedKeys.length === 0) return true;
  const candTokens = extractBracketIngredientTokens(candName).filter(
    (t) => !NON_INGREDIENT_BRACKET_TAG_REGEX.test(t.trim()),
  );
  if (candIngrName && /[가-힣]{2,}/.test(candIngrName)) {
    candTokens.push(candIngrName);
  }
  if (candTokens.length === 0) return true;

  const candKeys = collectHangulIngredientKeys(candTokens);
  if (candKeys.length === 0) return true;

  for (const a of scannedKeys) {
    for (const b of candKeys) {
      if (
        a === b ||
        (a.length >= 4 &&
          b.length >= 4 &&
          (a.includes(b) || b.includes(a) || (Math.abs(a.length - b.length) <= 1 && editDistance(a, b) <= 1)))
      ) {
        return true;
      }
    }
  }
  return false;
}

function isExactDosageMatch(scannedNums: string[], candNums: string[]): boolean {
  return scannedNums.length === candNums.length && scannedNums.every((n, i) => n === candNums[i]);
}

function extractPrimaryDosageUnit(name: string): string | null {
  const beforeParen = extractProductPrefixBeforeBracket(name);
  const match = /\d+(?:\.\d+)?\s*(mcg|mg|ml|밀리리터|밀리그램|밀리그람|밀리그|밀리리|밀리|g|그램|그람|iu|%)/i.exec(beforeParen);
  if (!match) return null;
  const unit = (match[1] ?? "").toLowerCase();
  if (unit === "밀리리터" || unit === "밀리리") return "ml";
  if (unit === "밀리그램" || unit === "밀리그람" || unit === "밀리그" || unit === "밀리") return "mg";
  if (unit === "그램" || unit === "그람") return "g";
  return unit;
}

function isTypoDistanceAccepted(
  scannedStemLen: number,
  candStemLen: number,
  dist: VisualJamoDistance,
  scannedNums: string[],
  dosageExact: boolean,
  scannedIsEr: boolean,
  sameVowels: boolean,
  sameChoseong: boolean,
  unitsCompatible: boolean,
): boolean {
  if (candStemLen === scannedStemLen && dist.rawJamoDist === 0) {
    return unitsCompatible;
  }
  if (scannedStemLen === 2) {
    if (candStemLen !== 2) return false;
    const oneJamoClose =
      dist.syllableDist === 1 &&
      dist.rawJamoDist === 1 &&
      (scannedNums.length > 0 || scannedIsEr || dist.visualCost <= 0.5);
    const twoJamoWithExactDosage =
      scannedNums.length > 0 &&
      dosageExact &&
      unitsCompatible &&
      dist.rawJamoDist === 2 &&
      dist.visualCost <= 1.05;
    return oneJamoClose || twoJamoWithExactDosage;
  }
  if (scannedStemLen === 3) {
    return (
      (dist.syllableDist === 1 && dist.rawJamoDist <= 2) ||
      (sameVowels && dist.syllableDist <= 2 && dist.visualCost <= 1.0)
    );
  }
  if (
    scannedStemLen >= 6 &&
    sameChoseong &&
    dist.syllableDist <= 2 &&
    dist.rawJamoDist <= 2 &&
    dist.visualCost <= 2.0 &&
    unitsCompatible
  ) {
    return true;
  }
  return (
    (dist.syllableDist === 1 && dist.rawJamoDist <= 3 && dist.visualCost <= 2.0) ||
    (candStemLen === scannedStemLen && dist.syllableDist === 2 && dist.visualCost <= 1.1)
  );
}

function isDosageCompatibleForTypo(
  scannedStemLen: number,
  scannedNums: string[],
  candNums: string[],
): boolean {
  if (scannedNums.length === 0) return true;
  if (isExactDosageMatch(scannedNums, candNums)) return true;
  if (scannedStemLen >= 4 && scannedNums.length === 1 && candNums.length > 1 && candNums[0] === scannedNums[0]) {
    return true;
  }
  return false;
}

export interface MasterTypoMatchMeta<T extends MasterTypoCandidate> {
  candidate: T;
  visualCost: number;
  rawJamoDist: number;
}

export type MasterTypoResolution<T extends MasterTypoCandidate> =
  | { status: "matched"; match: MasterTypoMatchMeta<T> }
  | { status: "ambiguous"; candidates: T[] }
  | { status: "none" };

export function pickBestMasterTypoMatch<T extends MasterTypoCandidate>(
  scannedRawName: string,
  candidates: T[],
): T | null {
  return pickBestMasterTypoMatchWithMeta(scannedRawName, candidates)?.candidate ?? null;
}

export function pickBestMasterTypoMatchWithMeta<T extends MasterTypoCandidate>(
  scannedRawName: string,
  candidates: T[],
): MasterTypoMatchMeta<T> | null {
  const res = resolveMasterTypoMatch(scannedRawName, candidates);
  return res.status === "matched" ? res.match : null;
}

export function resolveMasterTypoMatch<T extends MasterTypoCandidate>(
  scannedRawName: string,
  candidates: T[],
): MasterTypoResolution<T> {
  const scannedStem = extractCoreProductStem(scannedRawName);
  const scannedStemLen = Array.from(scannedStem).length;
  if (scannedStemLen < 2) return { status: "none" };

  const scannedForm = extractDosageFormCategory(scannedRawName);
  if (scannedForm === null) return { status: "none" };

  const scannedRelease = extractReleaseModifier(scannedRawName);
  const scannedIsEr = scannedRelease === "ER";
  const scannedNums = extractDosageNumbers(scannedRawName);
  const scannedUnit = extractPrimaryDosageUnit(scannedRawName);
  const scannedVowels = extractHangulJungseongSkeleton(scannedStem);
  const scannedChoseong = extractChoseong(scannedStem);
  const scannedJamo = Array.from(decomposeHangulJamo(scannedStem));
  const scannedIngrKeys = extractScannedBracketIngredientKeys(scannedRawName);

  interface ScoredCandidate {
    candidate: T;
    stem: string;
    visualCost: number;
    rawJamoDist: number;
    dosageBonus: number;
  }

  const bestByStem = new Map<string, ScoredCandidate>();

  for (const cand of candidates) {
    const candName = cand.itemName ?? "";
    if (!candName) continue;
    if (cand.formCat && cand.formCat !== "OTHER" && cand.formCat !== scannedForm) continue;
    if (cand.isEr === 1 && !scannedIsEr) continue;

    const candStem = extractCoreProductStem(candName);
    const candStemLen = Array.from(candStem).length;
    if (candStemLen < 2 || Math.abs(candStemLen - scannedStemLen) > 1) continue;

    const candForm =
      cand.formCat && cand.formCat !== "OTHER"
        ? cand.formCat
        : extractDosageFormCategory(candName);
    if (candForm !== scannedForm) continue;

    const candRelease =
      cand.isEr === 1 ? "ER" : extractReleaseModifier(candName);
    if (candRelease !== scannedRelease) continue;

    const candNums =
      cand.dosageKey !== undefined && cand.dosageKey.length > 0
        ? cand.dosageKey.split("/").filter(Boolean)
        : extractDosageNumbers(candName);
    if (!isDosageCompatibleForTypo(scannedStemLen, scannedNums, candNums)) continue;

    // Fast syllable edit-distance prune skips >90% of candidates before 2D jamo DP
    const prelimSylDist = editDistance(scannedStem, candStem);
    if (prelimSylDist > 2) continue;

    const dosageExact = isExactDosageMatch(scannedNums, candNums);
    const candUnit = extractPrimaryDosageUnit(candName);
    const unitsCompatible = !scannedUnit || !candUnit || scannedUnit === candUnit;
    const sameVowels =
      candStemLen === scannedStemLen && scannedVowels === extractHangulJungseongSkeleton(candStem);
    const sameChoseong =
      candStemLen === scannedStemLen && scannedChoseong === extractChoseong(candStem);
    const dist = computeVisualJamoDistance(scannedStem, candStem, scannedJamo, prelimSylDist);
    const accepted = isTypoDistanceAccepted(
      scannedStemLen,
      candStemLen,
      dist,
      scannedNums,
      dosageExact,
      scannedIsEr,
      sameVowels,
      sameChoseong,
      unitsCompatible,
    );

    if (!accepted) continue;
    if (!hasCompatibleBracketIngredient(scannedIngrKeys, candName, cand.ingrName)) continue;

    const dosageBonus = dosageExact ? 1 : 0;

    const prev = bestByStem.get(candStem);
    if (
      !prev ||
      dist.visualCost < prev.visualCost ||
      (dist.visualCost === prev.visualCost && dist.rawJamoDist < prev.rawJamoDist) ||
      (dist.visualCost === prev.visualCost &&
        dist.rawJamoDist === prev.rawJamoDist &&
        dosageBonus > prev.dosageBonus)
    ) {
      bestByStem.set(candStem, {
        candidate: cand,
        stem: candStem,
        visualCost: dist.visualCost,
        rawJamoDist: dist.rawJamoDist,
        dosageBonus,
      });
    }
  }

  const ranked = Array.from(bestByStem.values()).sort((a, b) => {
    if (a.visualCost !== b.visualCost) return a.visualCost - b.visualCost;
    if (a.rawJamoDist !== b.rawJamoDist) return a.rawJamoDist - b.rawJamoDist;
    return b.dosageBonus - a.dosageBonus;
  });

  if (ranked.length === 0) return { status: "none" };
  if (ranked.length === 1 || ranked[1].visualCost - ranked[0].visualCost >= 0.45) {
    return {
      status: "matched",
      match: {
        candidate: ranked[0].candidate,
        visualCost: ranked[0].visualCost,
        rawJamoDist: ranked[0].rawJamoDist,
      },
    };
  }
  return {
    status: "ambiguous",
    candidates: ranked
      .filter((r) => r.visualCost - ranked[0].visualCost < 0.45)
      .slice(0, 3)
      .map((r) => r.candidate),
  };
}

export function isVerifiedProductNameMatch(scannedRawName: string, candidateItemName: string): boolean {
  const scannedStem = extractCoreProductStem(scannedRawName);
  const candidateStem = extractCoreProductStem(candidateItemName);
  if (scannedStem.length < 2 || candidateStem.length < 2) return false;

  const scannedForm = extractDosageFormCategory(scannedRawName);
  const candidateForm = extractDosageFormCategory(candidateItemName);
  if (scannedForm !== null && candidateForm !== null && scannedForm !== candidateForm) {
    return false;
  }
  if (extractReleaseModifier(scannedRawName) !== extractReleaseModifier(candidateItemName)) {
    return false;
  }

  if (scannedStem === candidateStem) return true;

  if (candidateStem.startsWith(scannedStem)) {
    const extraSuffix = candidateStem.slice(scannedStem.length);
    return SALT_HYDRATE_SUFFIX_REGEX.test(extraSuffix);
  }
  if (scannedStem.startsWith(candidateStem)) {
    const extraSuffix = scannedStem.slice(candidateStem.length);
    return SALT_HYDRATE_SUFFIX_REGEX.test(extraSuffix);
  }
  return false;
}

export function isSingleCharOcrTypoCandidate(scannedRawName: string, candidateItemName: string): boolean {
  const scannedStem = extractCoreProductStem(scannedRawName);
  const candStem = extractCoreProductStem(candidateItemName);
  if (scannedStem.length < 3 || candStem.length < 3) return false;

  const scannedForm = extractDosageFormCategory(scannedRawName);
  const candForm = extractDosageFormCategory(candidateItemName);
  if (scannedForm !== null && candForm !== null && scannedForm !== candForm) return false;
  if (extractReleaseModifier(scannedRawName) !== extractReleaseModifier(candidateItemName)) return false;

  const scannedNums = extractDosageNumbers(scannedRawName);
  if (scannedNums.length > 0) {
    const candNums = extractDosageNumbers(candidateItemName);
    if (
      scannedNums.length !== candNums.length ||
      !scannedNums.every((n, i) => n === candNums[i])
    ) {
      return false;
    }
  }

  if (editDistance(scannedStem, candStem) !== 1) return false;
  const jamoDist = editDistance(decomposeHangulJamo(scannedStem), decomposeHangulJamo(candStem));
  if (jamoDist > 2) return false;
  return hasCompatibleBracketIngredient(
    extractScannedBracketIngredientKeys(scannedRawName),
    candidateItemName,
  );
}

export interface FuzzySubstringMatch {
  visualCost: number;
  rawJamoDist: number;
  syllableDist: number;
  startIndex: number;
}

/**
 * Slides a window over the Hangul/alnum core of `target` to detect 1-char typos
 * or vowel-confusion variants inside longer product names (e.g. "니트로글레세린" in "하나니트로글리세린").
 */
export function findBestFuzzySubstringMatch(
  rawQuery: string,
  rawTarget: string,
): FuzzySubstringMatch | null {
  const query = rawQuery.normalize("NFC").replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
  const target = rawTarget.normalize("NFC").replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
  const qChars = Array.from(query);
  if (qChars.length < 3 || qChars.length > MAX_FUZZY_QUERY_CHARS) return null;
  const fullTChars = Array.from(target);
  const tChars = fullTChars.length > MAX_FUZZY_TARGET_CHARS ? fullTChars.slice(0, MAX_FUZZY_TARGET_CHARS) : fullTChars;
  if (tChars.length < qChars.length - 1) return null;

  const queryJamo = Array.from(decomposeHangulJamo(query));
  const qLen = qChars.length;
  const minWin = Math.max(3, qLen - 1);
  const maxWin = Math.min(tChars.length, qLen + 1);
  let best: FuzzySubstringMatch | null = null;

  for (let winLen = minWin; winLen <= maxWin; winLen += 1) {
    for (let start = 0; start <= tChars.length - winLen; start += 1) {
      const sub = tChars.slice(start, start + winLen).join("");
      const sylDist = editDistance(query, sub);
      if (sylDist > 2) continue;
      const dist = computeVisualJamoDistance(query, sub, queryJamo, sylDist);
      const accepted =
        (dist.syllableDist <= 1 && dist.rawJamoDist <= 2) ||
        dist.visualCost <= 1.2;
      if (!accepted) continue;
      if (
        !best ||
        dist.visualCost < best.visualCost ||
        (dist.visualCost === best.visualCost && dist.rawJamoDist < best.rawJamoDist) ||
        (dist.visualCost === best.visualCost &&
          dist.rawJamoDist === best.rawJamoDist &&
          start < best.startIndex)
      ) {
        best = {
          visualCost: dist.visualCost,
          rawJamoDist: dist.rawJamoDist,
          syllableDist: dist.syllableDist,
          startIndex: start,
        };
      }
    }
  }
  return best;
}
