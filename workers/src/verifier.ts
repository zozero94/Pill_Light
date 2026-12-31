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

const DOSAGE_UNIT_REGEX =
  /(?:(?<![A-Za-z0-9])\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)*\s*(?:mg|mcg|g|ml|iu|%|밀리리터|밀리그램|밀리그람|밀리그|밀리리|밀리|밀(?=\s*$)|그램|그람|정|캡슐|포|회)(?:\s*\/\s*\d*(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%|밀리리터|밀리그램|밀리그람|밀리그|밀리리|밀리|밀(?=\s*$)|그램|그람|정|캡슐|포)?)?|\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)+)/gi;
const TRAILING_BARE_FORM_DOSAGE_REGEX =
  /(정|트로키제|트로키|캡슐|캅셀|시럽|현탁액|내복액|점비액|점안액|점안제|점이액|비강분무액|비강분무제|분무액|흡입액|가글액|외용액|주사액|주사제|주사|주|엘릭서|과립|세립|산제|카타플라스마|플라스타|프라스타|연고|크림|패취|패치|좌제|좌약|가글|액|겔)\s*\d+(?:\.\d+)?(?:\s*\/\s*\d*(?:\.\d+)?)*\s*$/g;
const FORM_SUFFIX_REGEX =
  /(내복액|현탁액|점안액|점안제|점이액|점비액|비강분무액|비강분무제|분무액|흡입액|가글액|외용액|주사액|주사제|주사|주|엘릭서|건조시럽|시럽|연질캡슐|경질캡슐|연질캅셀|경질캅셀|서방캡슐|장용캡슐|지속성캡슐|지속캡슐|캡슐|캅셀|필름코팅정|구강붕해정|이알서방정|서방성정|서방정|지속방출정|지속성정|지속정|장용정|츄어블정|발포정|설하정|당의정|나정|츄정|트로키제|트로키|세립|과립|산제|카타플라스마|플라스타|프라스타|연고|크림|로션|패취|패치|좌제|좌약|가글|정|액|산|겔)$/;
const SALT_HYDRATE_SUFFIX_REGEX =
  /^(나트륨|칼륨|칼슘|마그네슘|일수화물|이수화물|삼수화물|반수화물|수화물|무수물|염산염|말레산염|베실산염|메실산염|타르타르산염|인산염|황산염|시트르산염|푸마르산염|브롬화수소산염|아세테이트|숙시네이트)+$/;
const NON_PILL_NAME_REGEX =
  /(건조시럽|시럽|현탁액|과립|세립|연고|크림|점안액|점안제|점이액|점비액|비강분무액|비강분무제|분무액|흡입액|가글액|엘릭서|카타플라스마|플라스타|프라스타|패취|패치|주사액?|로션|외용액|산제|좌제|좌약|가글|액|산|겔|엘립타|터부할러|디스커스|레스피맷|브리즈할러|에보할러|흡입제|흡입기)$/;
const NON_PILL_FORM_REGEX =
  /(시럽|현탁|과립|세립|연고|크림|점안|점이|점비|분무|흡입|가글|엘릭서|패취|패치|플라스타|프라스타|카타플라스마|주사|로션|외용|내복액|액제|산제|좌제|좌약|겔)/;

export type DosageFormCategory =
  | "TABLET"
  | "CAPSULE"
  | "LIQUID"
  | "GRANULE_POWDER"
  | "TOPICAL"
  | null;

const HANGUL_CHOSEONG = [
  "ㄱ", "ㄲ", "ㄴ", "ㄷ", "ㄸ", "ㄹ", "ㅁ", "ㅂ", "ㅃ", "ㅅ",
  "ㅆ", "ㅇ", "ㅈ", "ㅉ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
];
const HANGUL_JUNGSEONG = [
  "ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅘ", "ㅙ",
  "ㅚ", "ㅛ", "ㅜ", "ㅝ", "ㅞ", "ㅟ", "ㅠ", "ㅡ", "ㅢ", "ㅣ",
];
const HANGUL_JONGSEONG = [
  "", "ㄱ", "ㄲ", "ㄳ", "ㄴ", "ㄵ", "ㄶ", "ㄷ", "ㄹ", "ㄺ", "ㄻ", "ㄼ", "ㄽ", "ㄾ",
  "ㄿ", "ㅀ", "ㅁ", "ㅂ", "ㅄ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
];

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

export function compactHangulAlnum(text: string): string {
  return text.normalize("NFC").replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
}

function normalizeCompatibilityUnits(text: string): string {
  return text
    .normalize("NFC")
    .replace(/㎎/g, "mg")
    .replace(/㎖/g, "ml")
    .replace(/㎍/g, "mcg")
    .replace(/㎏/g, "kg")
    .replace(/ｇ/g, "g");
}

function stripLeadingReimbursementPrefix(raw: string): string {
  return raw
    .normalize("NFC")
    .replace(
      /^\s*(?:\(?\s*(?:비급여|급여|비|급|대|본|전액|100\/100)\s*\)|\[(?:비급여|급여|비|급|대|본|전액|100\/100)\])\s*/,
      "",
    );
}

const COMPOUND_PRODUCT_MODIFIER_PREFIX_REGEX =
  /^(?:이알|서방|장용|필름|츄어블|구강붕해|연질|경질)/;

const STANDALONE_PRODUCT_MODIFIER_REGEX =
  /^(?:플러스|에이치씨티|프로텍트|포르테|소프트|어린이|우먼스|주니어|키즈|베이비|골드|에스|디|씨|큐|에이|비|복합|듀오|트리오|맥스|울트라|세미|라이트|더블|멀티|어드밴스|프리미엄|이지|퀵|패스트|나이트|데이|콜드|코프|노즈)$/;

const ENGLISH_PRODUCT_MODIFIER_HEAD_REGEX =
  /^(?:plus|forte|max|duo|trio|soft|mini|kids|junior|gold|ultra|extra|rapid|night|day|cold|cough|nose|protect|advance|premium|double|multi|semi|light|easy|quick|fast|er|xr|sr|cr|od|hct)$/i;

function isProtectedProductModifierWord(word: string): boolean {
  if (!word) return false;
  return (
    COMPOUND_PRODUCT_MODIFIER_PREFIX_REGEX.test(word) ||
    STANDALONE_PRODUCT_MODIFIER_REGEX.test(word) ||
    ENGLISH_PRODUCT_MODIFIER_HEAD_REGEX.test(word)
  );
}

function hasNonFormProductStem(token: string): boolean {
  const beforeParen = extractProductPrefixBeforeBracket(token);
  const withoutDosage = removeDosageTokens(beforeParen).replace(/[^가-힣a-zA-Z0-9]+$/g, "");
  const withoutForm = withoutDosage.replace(FORM_SUFFIX_REGEX, "");
  return compactHangulAlnum(withoutForm).length >= 2;
}

const TRAILING_DOSAGE_FORM_NOUN_REGEX =
  /(?:정|캡슐|캅셀|시럽|액|겔|크림|연고|패취|패치|산제|과립|세립|스프레이|흡입제|좌제)$/;

const STANDALONE_DOSAGE_TOKEN_REGEX =
  /^\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)*\s*(?:mg|mcg|g|ml|iu|%|밀리그램|밀리그람|밀리리터|밀리그|밀리리|밀리|그램|그람)$/i;

const SPACED_TRAILING_INGREDIENT_REGEX =
  /([가-힣a-zA-Z0-9](?:이알서방정|서방성정|서방정|지속방출정|지속성정|지속정|장용정|필름코팅정|츄어블정|구강붕해정|연질캡슐|경질캡슐|서방캡슐|지속성캡슐|지속캡슐|캡슐|캅셀|건조시럽|시럽|현탁액|내복액|점안액|점안제|가글액|분무액|흡입액|과립|세립|연고|크림|겔|패취|패치|주사제|주사액|주사|정))((?:\s*\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)*\s*(?:mg|mcg|g|ml|iu|%|밀리그램|밀리그람|밀리리터|밀리그|밀리리|밀리|그램|그람))?)\s+([가-힣]{2,}[^\n]*|[A-Za-z]{3,}[^\n]*)$/i;

const TRAILING_STANDALONE_DOSAGE_REGEX =
  /\s+(\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)*\s*(?:mg|mcg|g|ml|iu|%|밀리그램|밀리그람|밀리리터|밀리그|밀리리|밀리|그램|그람))$/i;

function stripSpacedTrailingIngredient(raw: string): string {
  const nfc = normalizeCompatibilityUnits(raw).replace(/\s+/g, " ").trim();
  return nfc.replace(
    SPACED_TRAILING_INGREDIENT_REGEX,
    (fullMatch, productEnd: string, productDosage: string, trailingRest: string) => {
      const trimmedRest = trailingRest.trim();
      const tailMatch = TRAILING_STANDALONE_DOSAGE_REGEX.exec(trimmedRest);
      const dosageTail = tailMatch ? ` ${tailMatch[1]}` : "";
      const ingredientBody = (tailMatch ? trimmedRest.slice(0, tailMatch.index) : trimmedRest).trim();
      const firstWord = (ingredientBody.split(/\s+/)[0] ?? "").replace(/[·,.\-()[\]%…]/g, "");
      const compactBody = ingredientBody.replace(/[^가-힣a-zA-Z]/g, "");

      if (
        compactBody.length < 3 ||
        isProtectedProductModifierWord(firstWord) ||
        TRAILING_DOSAGE_FORM_NOUN_REGEX.test(ingredientBody) ||
        TRAILING_DOSAGE_FORM_NOUN_REGEX.test(firstWord)
      ) {
        return fullMatch;
      }

      if (productDosage.trim().length > 0) {
        return `${productEnd}${productDosage}`;
      }
      return `${productEnd}${dosageTail}`;
    },
  );
}

export function extractProductPrefixBeforeBracket(name: string): string {
  const withoutPrefix = stripSpacedTrailingIngredient(
    stripLeadingReimbursementPrefix(normalizeCompatibilityUnits(name)),
  );
  const withoutCorp = withoutPrefix.replace(/^\s*\((?:주|유|합)\)\s*/, "");
  return withoutCorp.split(/[(\[]/)[0] ?? withoutCorp;
}

export function isExportOnlyDrugName(name: string): boolean {
  return /수출\s*전?용/.test(name);
}

function removeDosageTokens(beforeParen: string): string {
  return beforeParen
    .replace(DOSAGE_UNIT_REGEX, "")
    .replace(TRAILING_BARE_FORM_DOSAGE_REGEX, "$1")
    .trim();
}

export function extractCoreProductStem(name: string): string {
  const beforeParen = extractProductPrefixBeforeBracket(name);
  const withoutDosage = removeDosageTokens(beforeParen).replace(/[^가-힣a-zA-Z0-9]+$/g, "");
  const withoutForm = withoutDosage.replace(FORM_SUFFIX_REGEX, "");
  const candidate = withoutForm.trim().length >= 2 ? withoutForm : withoutDosage;
  return compactHangulAlnum(candidate);
}

export function extractDosageFormCategory(name: string, formName: string = ""): DosageFormCategory {
  const beforeParen = extractProductPrefixBeforeBracket(name);
  const withoutDosage = removeDosageTokens(beforeParen);
  const compact = compactHangulAlnum(withoutDosage);
  const match = FORM_SUFFIX_REGEX.exec(compact);
  if (match) {
    const suffix = match[1] ?? "";
    if (/(정|트로키제|트로키)$/.test(suffix)) return "TABLET";
    if (/(캡슐|캅셀)$/.test(suffix)) return "CAPSULE";
    if (/(시럽|현탁액|내복액|점안액|점안제|점이액|점비액|비강분무액|비강분무제|분무액|흡입액|가글액|외용액|주사액|주사제|주사|주|엘릭서|가글|액)$/.test(suffix)) return "LIQUID";
    if (/(과립|세립|산제|산)$/.test(suffix)) return "GRANULE_POWDER";
    if (/(연고|크림|로션|패치|패취|카타플라스마|플라스타|프라스타|좌제|좌약|겔)$/.test(suffix)) return "TOPICAL";
  }
  const cleanForm = formName.trim();
  if (cleanForm) {
    if (/(캡슐|캅셀)/.test(cleanForm)) return "CAPSULE";
    if (/(시럽|현탁|내복액|점안|점이|점비|비강분무|분무액|흡입액|가글|엘릭서|외용액|주사|액제)/.test(cleanForm)) return "LIQUID";
    if (/(과립|세립|산제)/.test(cleanForm)) return "GRANULE_POWDER";
    if (/(연고|크림|로션|패치|패취|카타플라스마|플라스타|프라스타|좌제|좌약|겔)/.test(cleanForm)) return "TOPICAL";
    if (/(정|트로키)/.test(cleanForm)) return "TABLET";
  }
  return null;
}

export function extractReleaseModifier(name: string, formName: string = ""): "ER" | "IR" {
  const beforeParen = extractProductPrefixBeforeBracket(name);
  return /이알|서방|지속정|지속성|지속캡슐|지속방출|엑스엘|\b(ER|XR|SR|CR)\b/i.test(beforeParen) || /서방|지속/.test(formName) ? "ER" : "IR";
}

export function extractChoseong(text: string): string {
  let out = "";
  for (const ch of text) {
    const code = ch.charCodeAt(0);
    if (code >= 0xac00 && code <= 0xd7a3) {
      const idx = Math.floor((code - 0xac00) / 588);
      out += HANGUL_CHOSEONG[idx] ?? ch;
    } else {
      out += ch;
    }
  }
  return out;
}

export function extractHangulJungseongSkeleton(stem: string): string {
  let out = "";
  for (const ch of stem) {
    const code = ch.charCodeAt(0);
    if (code >= 0xac00 && code <= 0xd7a3) {
      const offset = code - 0xac00;
      const jung = Math.floor((offset % 588) / 28);
      const rawVowel = HANGUL_JUNGSEONG[jung] ?? "";
      out += rawVowel === "ㅐ" ? "ㅔ" : rawVowel === "ㅒ" ? "ㅖ" : rawVowel;
    } else if (/[a-zA-Z0-9]/.test(ch)) {
      out += ch.toUpperCase();
    }
  }
  return out;
}

export function prefixRangeBounds(rawPrefix: string): { lower: string; upper: string } | null {
  const clean = rawPrefix.normalize("NFC").trim();
  if (!clean) return null;
  const chars = Array.from(clean);
  const lastIdx = chars.length - 1;
  const lastCp = chars[lastIdx]?.codePointAt(0);
  if (lastCp === undefined || lastCp >= 0x10ffff || (lastCp >= 0xd7ff && lastCp <= 0xdfff)) {
    return null;
  }
  chars[lastIdx] = String.fromCodePoint(lastCp + 1);
  return { lower: clean, upper: chars.join("") };
}

export function decomposeHangulJamo(text: string): string {
  let out = "";
  for (const ch of text) {
    const code = ch.charCodeAt(0);
    if (code >= 0xac00 && code <= 0xd7a3) {
      const offset = code - 0xac00;
      const cho = Math.floor(offset / 588);
      const jung = Math.floor((offset % 588) / 28);
      const jong = offset % 28;
      out += HANGUL_CHOSEONG[cho] ?? "";
      out += HANGUL_JUNGSEONG[jung] ?? "";
      out += HANGUL_JONGSEONG[jong] ?? "";
    } else {
      out += ch;
    }
  }
  return out;
}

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

const VISUAL_JAMO_PAIRS_045: ReadonlySet<string> = new Set([
  "ㅍ|ㅋ", "ㅋ|ㅍ",
  "ㄹ|ㅌ", "ㅌ|ㄹ",
  "ㄹ|ㅍ", "ㅍ|ㄹ",
  "ㅁ|ㅂ", "ㅂ|ㅁ",
  "ㅂ|ㅍ", "ㅍ|ㅂ",
  "ㅅ|ㅈ", "ㅈ|ㅅ",
  "ㅈ|ㅊ", "ㅊ|ㅈ",
  "ㄱ|ㅋ", "ㅋ|ㄱ",
  "ㄷ|ㅌ", "ㅌ|ㄷ",
  "ㅇ|ㅎ", "ㅎ|ㅇ",
  "ㄴ|ㄹ", "ㄹ|ㄴ",
]);

const VISUAL_JAMO_PAIRS_055: ReadonlySet<string> = new Set([
  "ㅏ|ㅣ", "ㅣ|ㅏ",
  "ㅓ|ㅣ", "ㅣ|ㅓ",
  "ㅗ|ㅜ", "ㅜ|ㅗ",
  "ㅐ|ㅔ", "ㅔ|ㅐ",
  "ㅒ|ㅖ", "ㅖ|ㅒ",
  "ㅕ|ㅓ", "ㅓ|ㅕ",
  "ㅑ|ㅏ", "ㅏ|ㅑ",
  "ㅡ|ㅜ", "ㅜ|ㅡ",
  "ㅡ|ㅗ", "ㅗ|ㅡ",
  "ㅡ|ㅠ", "ㅠ|ㅡ",
  "ㅡ|ㅛ", "ㅛ|ㅡ",
  "ㅜ|ㅠ", "ㅠ|ㅜ",
  "ㅗ|ㅛ", "ㅛ|ㅗ",
  "ㅁ|ㅇ", "ㅇ|ㅁ",
  "ㄱ|ㄴ", "ㄴ|ㄱ",
]);

function visualJamoSubCost(a: string, b: string): number {
  if (a === b) return 0;
  const key = `${a}|${b}`;
  if (VISUAL_JAMO_PAIRS_045.has(key)) return 0.45;
  if (VISUAL_JAMO_PAIRS_055.has(key)) return 0.55;
  return 1.0;
}

export interface VisualJamoDistance {
  visualCost: number;
  rawJamoDist: number;
  syllableDist: number;
}

export function computeVisualJamoDistance(
  aStem: string,
  bStem: string,
  precomputedAJamo?: string[],
  precomputedSylDist?: number,
): VisualJamoDistance {
  const aJamo = precomputedAJamo ?? Array.from(decomposeHangulJamo(aStem));
  const bJamo = Array.from(decomposeHangulJamo(bStem));
  const m = aJamo.length;
  const n = bJamo.length;

  let prev = Array.from({ length: n + 1 }, (_, j) => j);
  let prevRaw = Array.from({ length: n + 1 }, (_, j) => j);
  for (let i = 1; i <= m; i += 1) {
    const curr = new Array<number>(n + 1);
    const currRaw = new Array<number>(n + 1);
    curr[0] = i;
    currRaw[0] = i;
    const ai = aJamo[i - 1];
    for (let j = 1; j <= n; j += 1) {
      const bj = bJamo[j - 1];
      const subCost = visualJamoSubCost(ai, bj);
      const rawSubCost = ai === bj ? 0 : 1;
      curr[j] = Math.min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + subCost);
      currRaw[j] = Math.min(prevRaw[j] + 1, currRaw[j - 1] + 1, prevRaw[j - 1] + rawSubCost);
    }
    prev = curr;
    prevRaw = currRaw;
  }

  return {
    visualCost: Math.round(prev[n] * 1000) / 1000,
    rawJamoDist: prevRaw[n],
    syllableDist: precomputedSylDist ?? editDistance(aStem, bStem),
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

function editDistance(a: string, b: string): number {
  const m = a.length;
  const n = b.length;
  if (m === 0) return n;
  if (n === 0) return m;
  let prev = Array.from({ length: n + 1 }, (_, i) => i);
  for (let i = 1; i <= m; i += 1) {
    const curr = new Array<number>(n + 1);
    curr[0] = i;
    for (let j = 1; j <= n; j += 1) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      curr[j] = Math.min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost);
    }
    prev = curr;
  }
  return prev[n];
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

export function sanitizeDrugName(raw: string): string {
  const preCleaned = stripLeadingReimbursementPrefix(
    normalizeCompatibilityUnits(raw).replace(/\s+/g, " "),
  )
    .replace(
      /_?\(\s*\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%|밀리그램|밀리그람|그램|밀리리터)\s*\/\s*\d*(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|밀리그램|밀리그람|그램|밀리리터|정|캡슐|캅셀|포|관|병|앰플|바이알|튜브|패취|패치|매|회|개)\s*\)/gi,
      "",
    )
    .replace(/_\(\s*\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%|밀리리터|밀리그램|밀리그람|그램|정|캡슐|캅셀|포|회|번|병|튜브|개)\s*\)/gi, "")
    .replace(/(?:\s+|\(\s*|\/)(?<!\d)(?:1정|2정|1캡슐|1포|1일\s*\d+회)(?=\s|[)\/,]|$).*$/g, "");
  return stripSpacedTrailingIngredient(preCleaned)
    .replace(/_?\([^)]*$/g, "")
    .replace(/[_/(\[\s-]+$/g, "")
    .trim();
}

export function stripDosageSuffix(name: string): string {
  const beforeParen = extractProductPrefixBeforeBracket(name);
  const cleaned = removeDosageTokens(beforeParen)
    .replace(/[^가-힣a-zA-Z0-9\s]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (cleaned.length >= 2) return cleaned;
  const fallback = beforeParen.replace(/[^가-힣a-zA-Z0-9]/g, "").trim();
  return fallback.length >= 2 ? fallback : name.trim();
}

export function extractDosageNumbers(name: string): string[] {
  const beforeParen = extractProductPrefixBeforeBracket(name);
  const matches = beforeParen.match(/\d+(?:\.\d+)?/g);
  return matches ?? [];
}

export function isNonPillDosageForm(name: string, formName: string = ""): boolean {
  const formCat = extractDosageFormCategory(name, formName);
  if (formCat === "TABLET" || formCat === "CAPSULE") return false;
  if (formCat === "LIQUID" || formCat === "GRANULE_POWDER" || formCat === "TOPICAL") return true;
  const cleanedName = stripDosageSuffix(name);
  return NON_PILL_NAME_REGEX.test(cleanedName) || NON_PILL_FORM_REGEX.test(formName);
}

export const LEGACY_BROAD_EFFICACY_GROUPS = new Set([
  "호흡기관용약",
  "기타의 호흡기관용약",
  "기타의 중추신경용약",
  "기타의 순환계용약",
  "기타의 소화기관용약",
]);

export function isLegacyBroadEfficacyGroup(raw: string | null | undefined): boolean {
  if (!raw) return false;
  return LEGACY_BROAD_EFFICACY_GROUPS.has(raw.trim());
}

export function sanitizeEfficacyGroup(raw: string | null | undefined): string {
  const trimmed = (raw ?? "").trim();
  if (!trimmed || LEGACY_BROAD_EFFICACY_GROUPS.has(trimmed)) return "";
  return trimmed;
}

const GENERIC_FALLBACK_CLASS_LABELS = new Set([
  "처방약 (약봉투 복약안내 확인)",
  "식약처 등록 의약품",
  "식약처 등록 건강기능식품",
  "일반의약품",
  "전문의약품",
]);

export function normalizeDrugClassLabel(raw: string): string {
  const cleaned = (raw ?? "")
    .replace(/^\[\d+\]\s*/, "")
    .replace(/\s+/g, " ")
    .trim();
  if (!cleaned || GENERIC_FALLBACK_CLASS_LABELS.has(cleaned)) return "";
  return cleaned;
}

export function stripLeadingDrugClass(guidance: string, drugClass: string): string {
  const trimmedGuidance = (guidance ?? "").replace(/\s+/g, " ").trim();
  const trimmedClass = normalizeDrugClassLabel(drugClass);
  if (!trimmedGuidance || !trimmedClass) return trimmedGuidance;
  if (trimmedGuidance === trimmedClass) return "";
  if (trimmedGuidance.startsWith(trimmedClass)) {
    const rest = trimmedGuidance
      .slice(trimmedClass.length)
      .replace(/^[\s·•:|\-/]+/, "")
      .trim();
    return rest;
  }
  return trimmedGuidance;
}

export function summarizeEasyDrugEfficacy(raw: string, maxLen: number = 48): string {
  if (!raw) return "";
  const stripped = raw
    .replace(/<br\s*\/?>/gi, "\n")
    .replace(/<\/p>/gi, "\n")
    .replace(/<[^>]+>/g, " ")
    .replace(/&nbsp;/gi, " ")
    .replace(/&amp;/gi, "&")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">")
    .replace(/&quot;/gi, "\"")
    .replace(/&#39;/gi, "'");
  const firstSentence = stripped
    .split(/[.\n]/)
    .map((s) => s.replace(/\s+/g, " ").trim())
    .find((s) => s.length > 0);
  return (firstSentence ?? "").slice(0, maxLen).trim();
}

export function parsePrimaryMaterialName(materialName: string): string {
  if (!materialName) return "";
  const segments = materialName.split(/[;/]/).map((s) => s.trim()).filter(Boolean);
  const names: string[] = [];
  for (const seg of segments) {
    const candidate = seg.includes("|")
      ? (seg.split("|").map((t) => t.trim()).filter(Boolean)[1] ?? "")
      : (seg.split(",").map((t) => t.trim()).filter(Boolean)[0] ?? "");
    const cleaned = candidate.replace(/\s+/g, " ").trim();
    if (
      cleaned.length >= 2 &&
      !/^(KP|USP|BP|JP|NF|EP|밀리그램|그램|mg|g|\d+(\.\d+)?)$/i.test(cleaned) &&
      !names.includes(cleaned)
    ) {
      names.push(cleaned);
    }
    if (names.length >= 2) break;
  }
  return names.join("·");
}

const SYNTHETIC_INGR_CODE_PREFIXES = ["MFDS_", "OCR_", "DUR_NONE_", "HTFS_"];

export function isVerifiedDurIngredientCode(code: string | null | undefined): boolean {
  const trimmed = (code ?? "").trim();
  if (!trimmed) return false;
  return !SYNTHETIC_INGR_CODE_PREFIXES.some((prefix) => trimmed.startsWith(prefix));
}

export function splitDurIngredientCodes(rawCode: string | null | undefined): string[] {
  if (!rawCode) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const part of rawCode.split(/[|,;]+/)) {
    const code = part.trim();
    if (!code || !isVerifiedDurIngredientCode(code) || seen.has(code)) continue;
    seen.add(code);
    out.push(code);
  }
  return out;
}

const INORGANIC_SALT_EXACT_NAMES = new Set([
  "sodiumchloride",
  "potassiumchloride",
  "calciumchloride",
  "magnesiumchloride",
  "magnesiumsulfate",
  "sodiumbicarbonate",
  "calciumcarbonate",
  "magnesiumcarbonate",
  "potassiumcitrate",
  "sodiumcitrate",
  "calciumphosphate",
  "zincsulfate",
  "ferroussulfate",
  "염화나트륨",
  "염화칼륨",
  "염화칼슘",
  "염화마그네슘",
  "황산마그네슘",
  "탄산수소나트륨",
  "탄산칼슘",
  "탄산마그네슘",
  "시트르산칼륨",
  "시트르산나트륨",
  "인산칼슘",
  "황산아연",
  "황산철",
]);

const ENGLISH_SALT_SUFFIX_REGEX =
  /(?:dihydrochloride|hydrochloride|hydrobromide|hemifumarate|fumarate|besylate|besilate|mesylate|mesilate|tosylate|maleate|tartrate|citrate|sulfate|sulphate|phosphate|succinate|acetate|benzoate|gluconate|lactate|oxalate|stearate|carbonate|bicarbonate|nitrate|chloride|bromide|iodide|hyclate|tromethamine|trometamol|olamine|meglumine|diethanolamine|ethanolamine|lysine|arginine|pamoate|embonate|furoate|propionate|valerate|dipropionate|butyrate|decanoate|enanthate|cypionate|palmitate|estolate|ethylsuccinate|axetil|proxetil|pivoxil|medoxomil|cilexetil|disoproxil|alafenamide|trihydrate|dihydrate|monohydrate|hemihydrate|sesquihydrate|hydrate|anhydrous|sodium|potassium|calcium|magnesium|hcl)+$/i;

const KOREAN_SALT_SUFFIX_REGEX =
  /(?:브롬화수소산염|말레산염|염산염|황산염|인산염|시트르산염|푸마르산염|베실산염|베실레이트|메실산염|메실레이트|타르타르산염|아세트산염|옥살산염|숙시네이트|하이클레이트|트로메타민|올라민|메글루민|리신|아르기닌|파모산염|푸로에이트|프로피오네이트|발레레이트|팔미테이트|악세틸|프록세틸|피복실|메독소밀|실렉세틸|디소프록실|알라페나미드|삼수화물|일수화물|이수화물|반수화물|수화물|무수물|나트륨|칼륨|칼슘|마그네슘|디씨)+$/;

const GENERIC_CHEMICAL_MODIFIER_STOPS = new Set([
  "dibasic",
  "monobasic",
  "tribasic",
  "ferrous",
  "ferric",
  "silver",
  "cupric",
  "zinc",
]);

export function escapeFts5Phrase(raw: string): string {
  const cleaned = raw
    .normalize("NFC")
    .replace(/[\u0000-\u001f\u007f"]+/g, "")
    .trim();
  if (Array.from(cleaned).length < 3) return "";
  return `"${cleaned}"`;
}

const ENGLISH_PREP_PREFIX_REGEX =
  /^(?:diluted?|concentrated|micronized|coated|buffered|dried|powdered|granulated|sterile|aqueous|oral)+/i;

export function isTopicalExcludedForSystemicDur(itemName: string, ingrCode: string = ""): boolean {
  if (!itemName) return false;
  const beforeParen = extractProductPrefixBeforeBracket(itemName);
  const compact = compactHangulAlnum(removeDosageTokens(beforeParen));
  if (/(?:외용현탁액|외용액|구강세정액|점안액|점안제|점이액|가글액|가글|샴푸|크림|연고|로션|겔|플라스타|프라스타|카타플라스마|파스)$/.test(compact)) {
    return true;
  }
  // Oral ketoconazole is not marketed in Korea; all ketoconazole liquids (니조랄액, 나졸액 등) are topical.
  if (ingrCode === "D000769" && /액$/.test(compact)) {
    return true;
  }
  return false;
}

const ENGLISH_PREP_SUFFIX_REGEX =
  /(?:sustainedrelease|extendedrelease|controlledrelease|delayedrelease|modifiedrelease|prolongedrelease|soliddispersions?|dispersions?|entericcoated|filmcoated|sugarcoated|coated|micronized|microgranules?|microspheres?|pellets?|solution|suspension|granules?|powder|concentrate|triturate|dc)+$/i;

const KOREAN_PREP_PREFIX_REGEX =
  /^(?:희석된|희석한|희석|농축|미분화|코팅|건조|무수)+/;

const KOREAN_PREP_SUFFIX_REGEX =
  /(?:고체분산체|유당배산|현탁액|농축액|지속성|지속|서방성|서방|장용성|장용|제피|코팅|미분화|용액|과립|세립|분말|펠렛|디씨)+$/;

const EXCIPIENT_ONLY_TOKENS = new Set([
  "lactose",
  "mannitol",
  "starch",
  "water",
  "glucose",
  "dextrose",
  "sucrose",
  "sorbitol",
  "glycerol",
  "ethanol",
  "alcohol",
  "유당",
  "전분",
  "정제수",
  "만니톨",
  "포도당",
  "백당",
  "에탄올",
]);

function normalizeSingleIngredientKey(raw: string): string {
  return raw
    .normalize("NFC")
    .toLowerCase()
    .replace(/\([^)]*\)/g, "")
    .replace(/\[[^\]]*\]/g, "")
    .replace(/[\s·•.,;_'"\-]+/g, "")
    .trim();
}

function stripPrepModifiersOnly(cleaned: string): string {
  let curr = cleaned;
  for (let i = 0; i < 4; i += 1) {
    const next = curr
      .replace(ENGLISH_PREP_PREFIX_REGEX, "")
      .replace(KOREAN_PREP_PREFIX_REGEX, "")
      .replace(ENGLISH_PREP_SUFFIX_REGEX, "")
      .replace(KOREAN_PREP_SUFFIX_REGEX, "")
      .trim();
    if (next === curr || next.length < 3) break;
    curr = next;
  }
  return curr;
}

function stripSaltsAndPrepModifiers(cleaned: string): string {
  let curr = cleaned;
  for (let i = 0; i < 4; i += 1) {
    const next = curr
      .replace(ENGLISH_PREP_PREFIX_REGEX, "")
      .replace(KOREAN_PREP_PREFIX_REGEX, "")
      .replace(ENGLISH_PREP_SUFFIX_REGEX, "")
      .replace(KOREAN_PREP_SUFFIX_REGEX, "")
      .replace(ENGLISH_SALT_SUFFIX_REGEX, "")
      .replace(KOREAN_SALT_SUFFIX_REGEX, "")
      .trim();
    if (next === curr || next.length < 3 || GENERIC_CHEMICAL_MODIFIER_STOPS.has(next)) break;
    curr = next;
  }
  return curr;
}

function extractParenActiveIngredientBases(seg: string): string[] {
  const out: string[] = [];
  const regex = /[(\[]([^()[\]]{2,})[)\]]/g;
  let match: RegExpExecArray | null;
  while ((match = regex.exec(seg)) !== null) {
    const inner = (match[1] ?? "").normalize("NFC").trim();
    if (!inner || /^\d/.test(inner)) continue;
    // Take active portion before concentration/excipient markers such as "2% In Lactose" or "50% 수용액"
    const activeHead = inner.split(/\b(?:in|with|on|to)\b|\d+\s*%/i)[0]?.trim() ?? "";
    if (!activeHead) continue;
    const cleaned = activeHead
      .toLowerCase()
      .replace(/[\s·•.,;_'"\-]+/g, "")
      .trim();
    if (cleaned.length < 3 || EXCIPIENT_ONLY_TOKENS.has(cleaned)) continue;
    if (INORGANIC_SALT_EXACT_NAMES.has(cleaned)) {
      out.push(cleaned);
      continue;
    }
    const stripped = stripSaltsAndPrepModifiers(cleaned);
    if (stripped.length >= 3 && !EXCIPIENT_ONLY_TOKENS.has(stripped)) {
      out.push(stripped);
    } else if (!EXCIPIENT_ONLY_TOKENS.has(cleaned)) {
      out.push(cleaned);
    }
  }
  return out;
}

export function extractIngredientLookupKeys(raw: string): { exact: string[]; base: string[] } {
  const exactSet = new Set<string>();
  const baseSet = new Set<string>();
  if (!raw) return { exact: [], base: [] };

  const segments = raw
    .split(/[·/+;,|]+/)
    .map((s) => s.trim())
    .filter((s) => s.length >= 2);

  for (const seg of segments) {
    const cleaned = normalizeSingleIngredientKey(seg);
    if (cleaned.length >= 2) {
      exactSet.add(cleaned);
      const prepStripped = stripPrepModifiersOnly(cleaned);
      if (prepStripped.length >= 3 && prepStripped !== cleaned) {
        exactSet.add(prepStripped);
      }

      if (INORGANIC_SALT_EXACT_NAMES.has(cleaned)) {
        baseSet.add(cleaned);
      } else {
        const stripped = stripSaltsAndPrepModifiers(prepStripped.length >= 3 ? prepStripped : cleaned);
        if (stripped.length >= 3) {
          baseSet.add(stripped);
        } else {
          baseSet.add(cleaned);
        }
      }
    }

    for (const parenBase of extractParenActiveIngredientBases(seg)) {
      baseSet.add(parenBase);
    }
  }

  return {
    exact: Array.from(exactSet),
    base: Array.from(baseSet),
  };
}

const NSAID_INGREDIENT_KEY_SET: ReadonlySet<string> = new Set([
  "이부프로펜", "ibuprofen",
  "덱시부프로펜", "dexibuprofen",
  "록소프로펜", "loxoprofen",
  "펠루비프로펜", "pelubiprofen",
  "세레콕시브", "celecoxib",
  "에토리콕시브", "etoricoxib",
  "폴마콕시브", "polmacoxib",
  "나프록센", "naproxen",
  "아세클로페낙", "aceclofenac",
  "디클로페낙", "diclofenac",
  "멜록시캄", "meloxicam",
  "피록시캄", "piroxicam",
  "케토프로펜", "ketoprofen",
  "케토롤락", "ketorolac",
  "잘토프로펜", "zaltoprofen",
  "탈니플루메이트", "talniflumate",
  "클로닉신", "clonixin",
  "메페남산", "mefenamicacid",
  "나부메톤", "nabumetone",
  "인도메타신", "indomethacin",
  "술린닥", "sulindac",
  "에토돌락", "etodolac",
  "플루르비프로펜", "flurbiprofen",
  "로르녹시캄", "lornoxicam",
  "테녹시캄", "tenoxicam",
  "모니플루메이트", "morniflumate",
  "프란프로펜", "pranoprofen",
]);

const STATIN_INGREDIENT_KEY_SET: ReadonlySet<string> = new Set([
  "아토르바스타틴", "atorvastatin",
  "로수바스타틴", "rosuvastatin",
  "심바스타틴", "simvastatin",
  "피타바스타틴", "pitavastatin",
  "프라바스타틴", "pravastatin",
  "플루바스타틴", "fluvastatin",
  "로바스타틴", "lovastatin",
]);

const ACETAMINOPHEN_INGREDIENT_KEY_SET: ReadonlySet<string> = new Set([
  "아세트아미노펜", "acetaminophen",
  "파라세타몰", "paracetamol",
]);

export function inferHighRiskEfficacyGroup(ingrName: string, itemName: string = ""): string {
  if (itemName && isNonPillDosageForm(itemName)) return "";
  const combinedSource = [ingrName, ...extractBracketIngredientTokens(itemName)].filter(Boolean).join("·");
  if (!combinedSource) return "";
  const keys = extractIngredientLookupKeys(combinedSource);
  const allTokens = new Set([...keys.exact, ...keys.base]);
  for (const token of allTokens) {
    if (NSAID_INGREDIENT_KEY_SET.has(token)) return "비스테로이드성 소염제";
  }
  for (const token of allTokens) {
    if (STATIN_INGREDIENT_KEY_SET.has(token)) return "HMG-CoA 환원효소 저해제";
  }
  for (const token of allTokens) {
    if (ACETAMINOPHEN_INGREDIENT_KEY_SET.has(token)) return "아닐리드계 해열진통제";
  }
  return "";
}

export interface FuzzySubstringMatch {
  visualCost: number;
  rawJamoDist: number;
  syllableDist: number;
  startIndex: number;
}

const MAX_FUZZY_QUERY_CHARS = 14;
const MAX_FUZZY_TARGET_CHARS = 36;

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

export function extractBracketIngredientTokens(itemName: string): string[] {
  if (!itemName) return [];
  const nfc = itemName.normalize("NFC");
  const out: string[] = [];
  const regex = /[(\[]([^()[\]]{2,})[)\]]/g;
  let match: RegExpExecArray | null;
  while ((match = regex.exec(nfc)) !== null) {
    const inner = (match[1] ?? "").trim();
    if (!inner || /^(?:수출|군납)|^(?:주|유|합)$/.test(inner) || /^\d/.test(inner)) continue;
    if (!/[가-힣]{2,}/.test(inner)) continue;
    for (const part of inner.split(/[·/+;,]+/)) {
      const token = part.trim();
      if (token.length >= 2 && /[가-힣]{2,}/.test(token)) {
        out.push(token);
      }
    }
  }
  return out;
}

const PII_PHONE_REGEX = /(?:0\d{1,2}[-.\s)]?\d{3,4}[-.\s]?\d{4}|1[568]\d{2}[-.\s]?\d{4})/;
const PII_RRN_REGEX = /\d{6}[-.\s]?(?:[1-8][\d*xX•●]{5,6}|[\d*xX•●]{7})/;
const PII_BIRTHDATE_6_REGEX = /(?:^|\D)\d{6}(?:\D|$)/;
const PII_LONG_DIGITS_REGEX = /\d{8,}/;
const PII_DATE_REGEX = /\d{2,4}[./-]\d{1,2}[./-]\d{1,2}/;
const PII_EMAIL_REGEX = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+/;
const PII_FACILITY_REGEX =
  /(병원|의원|약국|클리닉|한의원|치과|내과|외과|소아과|이비인후과|피부과|안과|정형외과|산부인과|정신건강의학과|신경과|비뇨의학과|재활의학과|가정의학과|보건소|의료원|메디컬|조제|약사)/;
const PII_HONORIFIC_REGEX = /(님$|귀하$|\d+\s*세|\([남여][^)]*\)|환자\s*명?|성명)/;
const PII_ADDRESS_REGEX =
  /([가-힣]+(?:특별시|광역시|자치시|도)\s+[가-힣]+(?:시|군|구)|[가-힣]+(?:로|길)\s*\d+(?:-\d+)?|\d{1,4}동\s*\d{1,4}호)/;
const SHORT_HANGUL_NAME_REGEX = /^[가-힣]{2,4}$/;
const UNAMBIGUOUS_MULTI_CHAR_FORM_SUFFIX_REGEX =
  /(서방정|장용정|필름코팅정|츄어블정|구강붕해정|당의정|발포정|설하정|캡슐|캅셀|시럽|현탁액|점안액|점비액|내복액|과립|세립|산제|연고|크림|로션|패취|패치|좌제|좌약|가글|겔)$/;

/**
 * Single source of truth for blocking likely PII (names, RRNs, phones, addresses, emails)
 * and non-drug facility/pharmacist text from D1 telemetry & HMAC correction tokens.
 */
export function isLikelyPiiOrNonDrugName(rawName: string): boolean {
  const normalized = rawName.normalize("NFC").trim();
  if (!normalized) return true;
  if (
    PII_PHONE_REGEX.test(normalized) ||
    PII_RRN_REGEX.test(normalized) ||
    PII_BIRTHDATE_6_REGEX.test(normalized) ||
    PII_LONG_DIGITS_REGEX.test(normalized) ||
    PII_DATE_REGEX.test(normalized) ||
    PII_EMAIL_REGEX.test(normalized) ||
    PII_FACILITY_REGEX.test(normalized) ||
    PII_HONORIFIC_REGEX.test(normalized) ||
    PII_ADDRESS_REGEX.test(normalized)
  ) {
    return true;
  }
  const compact = normalized.replace(/\s+/g, "");
  if (
    SHORT_HANGUL_NAME_REGEX.test(compact) &&
    !UNAMBIGUOUS_MULTI_CHAR_FORM_SUFFIX_REGEX.test(compact)
  ) {
    return true;
  }
  return false;
}
