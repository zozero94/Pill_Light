import {
  extractCoreProductStem,
  extractDosageFormCategory,
  hasNonFormProductStem,
  isProtectedProductModifierWord,
  sanitizeDrugName,
  STANDALONE_DOSAGE_TOKEN_REGEX,
  TRAILING_DOSAGE_FORM_NOUN_REGEX,
} from "./drug-normalizer";
import { compactHangulAlnum } from "./hangul-distance";

export interface GeminiGroundedDrugItem {
  printed_name: string;
  evidence_line: string;
  bag_guidance?: string;
  daily_count?: number;
  total_days?: number;
  source_section: "PRESCRIBED_LIST" | "CAUTION_NOTE" | "INGREDIENT_DESC" | "OTHER";
  is_uncertain: boolean;
}

export interface ExtractedDrugDosage {
  dailyCount?: number;
  totalDays?: number;
}

export interface GeminiExtractedPrescription {
  is_pharmacy_bag: boolean;
  visible_text: string;
  drugs: GeminiGroundedDrugItem[];
  daily_count: number;
  total_days: number;
  meal_relation: string;
}

export interface DrugVerificationResult {
  acceptedNames: string[];
  acceptedGuidanceByName: Record<string, string>;
  acceptedDosageByName: Record<string, ExtractedDrugDosage>;
  rawCandidateCount: number;
  droppedCautionCount: number;
  droppedUncertainCount?: number;
  droppedUngroundedCount: number;
}

/**
 * Matches cross-drug warning prose (e.g. "타이레놀 등 타 진통제와 중복 복용 금지")
 * while allowing inline single-drug dosage notes ("음주를 피하세요", "졸음 주의하세요").
 */

export const CAUTION_LINE_REGEX =
  /(중복\s*복용|병용\s*금지|함께\s*(복용하지|드시지)|복용하지\s*마|드시지\s*마|타\s*(진통제|해열제|감기약)|다른\s*(진통제|해열제|감기약)|등과\s*함께|등의?\s*(해열|진통|감기)|예\s*[:：]|성분이?\s*포함되어)/;

export const MIN_DAILY_COUNT = 1;

export const MAX_DAILY_COUNT = 6;

export const DEFAULT_DAILY_COUNT = 3;

export const MIN_TOTAL_DAYS = 1;

export const MAX_TOTAL_DAYS = 365;

export const DEFAULT_TOTAL_DAYS = 3;

export function verifyExtractedDrugs(result: GeminiExtractedPrescription): DrugVerificationResult {
  const candidates = Array.isArray(result.drugs) ? result.drugs : [];
  const rawCandidateCount = candidates.length;
  const visibleText = typeof result.visible_text === "string" ? result.visible_text : "";
  const compactVisible = compactHangulAlnum(visibleText);

  // Gate 1: Reject blank, blurry, or non-pharmacy-bag images
  if (!result.is_pharmacy_bag || compactVisible.length < 6) {
    return {
      acceptedNames: [],
      acceptedGuidanceByName: Object.create(null) as Record<string, string>,
      acceptedDosageByName: Object.create(null) as Record<string, ExtractedDrugDosage>,
      rawCandidateCount,
      droppedCautionCount: 0,
      droppedUncertainCount: 0,
      droppedUngroundedCount: rawCandidateCount,
    };
  }

  let droppedCautionCount = 0;
  let droppedUncertainCount = 0;
  let droppedUngroundedCount = 0;
  const accepted: string[] = [];
  const acceptedGuidanceByName = Object.create(null) as Record<string, string>;
  const acceptedDosageByName = Object.create(null) as Record<string, ExtractedDrugDosage>;
  const seenStems = new Set<string>();

  for (const item of candidates) {
    if (!item || typeof item.printed_name !== "string") continue;

    // Gate 2: Only accept prescribed drug list entries with high certainty
    if (item.source_section !== "PRESCRIBED_LIST") {
      droppedCautionCount += 1;
      continue;
    }
    if (item.is_uncertain) {
      droppedUncertainCount += 1;
      continue;
    }

    // Gate 3: Drop items whose evidence line is cross-drug warning prose
    const evidenceLine = (typeof item.evidence_line === "string" ? item.evidence_line : "").trim();
    if (CAUTION_LINE_REGEX.test(evidenceLine)) {
      droppedCautionCount += 1;
      continue;
    }

    // Gate 4: Deterministic verbatim grounding against visible_text & evidence_line
    const cleanName = sanitizeDrugName(item.printed_name.slice(0, 160));
    const stem = extractCoreProductStem(cleanName);
    const compactEvidence = compactHangulAlnum(evidenceLine);
    let resolvedName = cleanName;
    let resolvedStem = stem;
    if (
      cleanName.length < 2 ||
      stem.length < 2 ||
      !compactVisible.includes(stem) ||
      !compactEvidence.includes(stem)
    ) {
      const tokens = cleanName.split(/\s+/).filter(Boolean);
      const firstToken = tokens[0] ?? "";
      const secondToken = tokens[1] ?? "";
      const secondClean = secondToken.replace(/[·,.\-()[\]%…]/g, "");
      const secondIsProtected =
        secondToken.length > 0 &&
        (isProtectedProductModifierWord(secondClean) ||
          TRAILING_DOSAGE_FORM_NOUN_REGEX.test(secondToken));
      const candidateName =
        !secondIsProtected && STANDALONE_DOSAGE_TOKEN_REGEX.test(secondToken)
          ? `${firstToken} ${secondToken}`
          : firstToken;
      const firstStem =
        cleanName.includes(" ") &&
        !secondIsProtected &&
        firstToken.length >= 2 &&
        extractDosageFormCategory(firstToken) !== null &&
        hasNonFormProductStem(firstToken)
          ? extractCoreProductStem(candidateName)
          : "";
      if (
        firstStem.length >= 2 &&
        compactVisible.includes(firstStem) &&
        compactEvidence.includes(firstStem)
      ) {
        resolvedName = candidateName;
        resolvedStem = firstStem;
      } else {
        droppedUngroundedCount += 1;
        continue;
      }
    }

    if (!seenStems.has(resolvedStem)) {
      seenStems.add(resolvedStem);
      accepted.push(resolvedName);
      const groundedGuidance = sanitizeGroundedGuidance(item.bag_guidance, compactVisible);
      if (groundedGuidance) {
        acceptedGuidanceByName[resolvedName] = groundedGuidance;
      }
      const dosage = sanitizeDrugDosage(item.daily_count, item.total_days);
      if (dosage) {
        acceptedDosageByName[resolvedName] = dosage;
      }
    }
  }

  return {
    acceptedNames: accepted,
    acceptedGuidanceByName,
    acceptedDosageByName,
    rawCandidateCount,
    droppedCautionCount,
    droppedUncertainCount,
    droppedUngroundedCount,
  };
}

function sanitizePositiveBoundedInt(value: unknown, min: number, max: number): number | undefined {
  if (typeof value !== "number" || !Number.isFinite(value)) return undefined;
  const rounded = Math.round(value);
  if (rounded < min || rounded > max) return undefined;
  return rounded;
}

export function sanitizeDrugDosage(
  rawDailyCount: unknown,
  rawTotalDays: unknown,
): ExtractedDrugDosage | null {
  const dailyCount = sanitizePositiveBoundedInt(rawDailyCount, MIN_DAILY_COUNT, MAX_DAILY_COUNT);
  const totalDays = sanitizePositiveBoundedInt(rawTotalDays, MIN_TOTAL_DAYS, MAX_TOTAL_DAYS);
  if (dailyCount === undefined && totalDays === undefined) return null;
  const result: ExtractedDrugDosage = {};
  if (dailyCount !== undefined) result.dailyCount = dailyCount;
  if (totalDays !== undefined) result.totalDays = totalDays;
  return result;
}

export function clampBoundedInt(value: number, min: number, max: number, fallback: number): number {
  if (!Number.isFinite(value)) return fallback;
  return Math.max(min, Math.min(max, Math.round(value)));
}

function pickBestDosageCandidate<K>(
  items: Array<{ key: K; value: { dailyCount?: number; totalDays?: number } | number; isOral: boolean }>,
  isFallbackMatch: (v: { dailyCount?: number; totalDays?: number } | number) => boolean,
  tieBreakDesc: (
    a: { dailyCount?: number; totalDays?: number } | number,
    b: { dailyCount?: number; totalDays?: number } | number,
  ) => number,
): { dailyCount?: number; totalDays?: number } | number {
  const groups = new Map<
    K,
    { value: { dailyCount?: number; totalDays?: number } | number; count: number; hasOral: boolean }
  >();
  for (const item of items) {
    const existing = groups.get(item.key);
    if (existing) {
      existing.count += 1;
      if (item.isOral) existing.hasOral = true;
    } else {
      groups.set(item.key, { value: item.value, count: 1, hasOral: item.isOral });
    }
  }
  return Array.from(groups.values()).sort((a, b) => {
    if (a.hasOral !== b.hasOral) return a.hasOral ? -1 : 1;
    const descOrder = tieBreakDesc(a.value, b.value);
    if (descOrder !== 0) return descOrder;
    if (b.count !== a.count) return b.count - a.count;
    const aMatches = isFallbackMatch(a.value);
    const bMatches = isFallbackMatch(b.value);
    if (aMatches !== bMatches) return aMatches ? -1 : 1;
    return 0;
  })[0].value;
}

export function resolveRepresentativeBagDosage(
  entries: Array<{ dailyCount?: number; totalDays?: number; isNonPill?: boolean }>,
  fallbackDailyCount: number,
  fallbackTotalDays: number,
): { dailyCount: number; totalDays: number } {
  const safeFallbackDaily = clampBoundedInt(
    fallbackDailyCount,
    MIN_DAILY_COUNT,
    MAX_DAILY_COUNT,
    DEFAULT_DAILY_COUNT,
  );
  const safeFallbackDays = clampBoundedInt(
    fallbackTotalDays,
    MIN_TOTAL_DAYS,
    MAX_TOTAL_DAYS,
    DEFAULT_TOTAL_DAYS,
  );

  let unlabelledOralCount = 0;
  const normalized: Array<{ dailyCount?: number; totalDays?: number; isNonPill: boolean }> = [];
  for (const e of entries) {
    const dailyCount = sanitizePositiveBoundedInt(e.dailyCount, MIN_DAILY_COUNT, MAX_DAILY_COUNT);
    const totalDays = sanitizePositiveBoundedInt(e.totalDays, MIN_TOTAL_DAYS, MAX_TOTAL_DAYS);
    const isNonPill = Boolean(e.isNonPill);
    if (dailyCount === undefined && totalDays === undefined) {
      if (!isNonPill) unlabelledOralCount += 1;
    } else {
      normalized.push({ dailyCount, totalDays, isNonPill });
    }
  }

  if (normalized.length === 0) {
    return { dailyCount: safeFallbackDaily, totalDays: safeFallbackDays };
  }

  // If oral drugs lack per-row dosage labels and either only non-pill rows were labeled
  // or unlabelled oral rows outnumber labeled rows, keep the bag-level fallback schedule.
  const explicitOralCount = normalized.filter((e) => !e.isNonPill).length;
  if (unlabelledOralCount > 0 && (explicitOralCount === 0 || unlabelledOralCount > normalized.length)) {
    return { dailyCount: safeFallbackDaily, totalDays: safeFallbackDays };
  }

  const completePairs = normalized.filter(
    (e): e is { dailyCount: number; totalDays: number; isNonPill: boolean } =>
      e.dailyCount !== undefined && e.totalDays !== undefined,
  );

  if (completePairs.length > 0 && (explicitOralCount === 0 || completePairs.some((p) => !p.isNonPill))) {
    const best = pickBestDosageCandidate(
      completePairs.map((pair) => ({
        key: `${pair.dailyCount}|${pair.totalDays}`,
        value: { dailyCount: pair.dailyCount, totalDays: pair.totalDays },
        isOral: !pair.isNonPill,
      })),
      (v) => {
        const pair = v as { dailyCount: number; totalDays: number };
        return pair.dailyCount === safeFallbackDaily && pair.totalDays === safeFallbackDays;
      },
      (a, b) => {
        const pa = a as { dailyCount: number; totalDays: number };
        const pb = b as { dailyCount: number; totalDays: number };
        if (pb.totalDays !== pa.totalDays) return pb.totalDays - pa.totalDays;
        return pb.dailyCount - pa.dailyCount;
      },
    ) as { dailyCount: number; totalDays: number };
    return { dailyCount: best.dailyCount, totalDays: best.totalDays };
  }

  const dailyValues = normalized.flatMap((e) =>
    e.dailyCount !== undefined ? [{ key: e.dailyCount, value: e.dailyCount, isOral: !e.isNonPill }] : [],
  );
  const dayValues = normalized.flatMap((e) =>
    e.totalDays !== undefined ? [{ key: e.totalDays, value: e.totalDays, isOral: !e.isNonPill }] : [],
  );

  return {
    dailyCount:
      dailyValues.length > 0
        ? (pickBestDosageCandidate(
            dailyValues,
            (v) => v === safeFallbackDaily,
            (a, b) => (b as number) - (a as number),
          ) as number)
        : safeFallbackDaily,
    totalDays:
      dayValues.length > 0
        ? (pickBestDosageCandidate(
            dayValues,
            (v) => v === safeFallbackDays,
            (a, b) => (b as number) - (a as number),
          ) as number)
        : safeFallbackDays,
  };
}

/**
 * Accepts printed pharmacy-bag guidance only when its normalized tokens appear in visible_text
 * so Gemini cannot hallucinate efficacy text that is not actually printed on the bag.
 */
export function sanitizeGroundedGuidance(rawGuidance: unknown, compactVisibleText: string): string {
  if (typeof rawGuidance !== "string") return "";
  const cleaned = rawGuidance.replace(/\s+/g, " ").trim().slice(0, 80);
  if (cleaned.length < 2) return "";
  const tokens = cleaned
    .split(/[\s,·/|()[\]:;]+/)
    .map((t) => compactHangulAlnum(t))
    .filter((t) => t.length >= 2);
  if (tokens.length === 0) return "";
  const matched = tokens.filter((t) => compactVisibleText.includes(t));
  return matched.length >= Math.ceil(tokens.length * 0.5) ? cleaned : "";
}
