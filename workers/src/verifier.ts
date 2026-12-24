export interface GeminiGroundedDrugItem {
  printed_name: string;
  evidence_line: string;
  bag_guidance?: string;
  source_section: "PRESCRIBED_LIST" | "CAUTION_NOTE" | "INGREDIENT_DESC" | "OTHER";
  is_uncertain: boolean;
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
  rawCandidateCount: number;
  droppedCautionCount: number;
  droppedUngroundedCount: number;
}

/**
 * Matches cross-drug warning prose (e.g. "타이레놀 등 타 진통제와 중복 복용 금지")
 * while allowing inline single-drug dosage notes ("음주를 피하세요", "졸음 주의하세요").
 */
export const CAUTION_LINE_REGEX =
  /(중복\s*복용|병용\s*금지|함께\s*(복용하지|드시지)|복용하지\s*마|드시지\s*마|타\s*(진통제|해열제|감기약)|다른\s*(진통제|해열제|감기약)|등과\s*함께|등의?\s*(해열|진통|감기)|예\s*[:：]|성분이?\s*포함되어)/;

const DOSAGE_UNIT_REGEX =
  /(?:\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)?\s*(?:mg|mcg|g|ml|iu|밀리그램|밀리그람|밀리그|밀리|그램|그람|밀리리터|정|캡슐|포|회)(?:\s*\/\s*\d*(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|밀리그램|밀리그람|밀리그|밀리|그램|그람|밀리리터|정|캡슐|포)?)?|\d+(?:\.\d+)?\s*\/\s*\d+(?:\.\d+)?)/gi;
const FORM_SUFFIX_REGEX = /(이알서방정|서방정|장용정|연질캡슐|경질캡슐|캡슐|과립|현탁액|시럽|산|정)$/;
const NON_PILL_NAME_REGEX =
  /(건조시럽|시럽|현탁액|과립|연고|크림|점안액|점이액|비강분무액|패치|주사액?|로션|외용액|산제|액$|산$|겔$)/;
const NON_PILL_FORM_REGEX =
  /(시럽|현탁|과립|연고|크림|점안|점이|패치|주사|로션|외용|액제|산제|겔)/;

export function verifyExtractedDrugs(result: GeminiExtractedPrescription): DrugVerificationResult {
  const candidates = Array.isArray(result.drugs) ? result.drugs : [];
  const rawCandidateCount = candidates.length;
  const compactVisible = compactHangulAlnum(result.visible_text ?? "");

  // Gate 1: Reject blank, blurry, or non-pharmacy-bag images
  if (!result.is_pharmacy_bag || compactVisible.length < 6) {
    return {
      acceptedNames: [],
      acceptedGuidanceByName: {},
      rawCandidateCount,
      droppedCautionCount: 0,
      droppedUngroundedCount: rawCandidateCount,
    };
  }

  let droppedCautionCount = 0;
  let droppedUngroundedCount = 0;
  const accepted: string[] = [];
  const acceptedGuidanceByName: Record<string, string> = {};
  const seenStems = new Set<string>();

  for (const item of candidates) {
    if (!item || typeof item.printed_name !== "string") continue;

    // Gate 2: Only accept prescribed drug list entries with high certainty
    if (item.source_section !== "PRESCRIBED_LIST") {
      droppedCautionCount += 1;
      continue;
    }
    if (item.is_uncertain) {
      droppedUngroundedCount += 1;
      continue;
    }

    // Gate 3: Drop items whose evidence line is cross-drug warning prose
    const evidenceLine = (item.evidence_line ?? "").trim();
    if (CAUTION_LINE_REGEX.test(evidenceLine)) {
      droppedCautionCount += 1;
      continue;
    }

    // Gate 4: Deterministic verbatim grounding against visible_text & evidence_line
    const cleanName = sanitizeDrugName(item.printed_name);
    const stem = extractCoreProductStem(cleanName);
    const compactEvidence = compactHangulAlnum(evidenceLine);
    if (
      cleanName.length < 2 ||
      stem.length < 2 ||
      !compactVisible.includes(stem) ||
      !compactEvidence.includes(stem)
    ) {
      droppedUngroundedCount += 1;
      continue;
    }

    if (!seenStems.has(stem)) {
      seenStems.add(stem);
      accepted.push(cleanName);
      const groundedGuidance = sanitizeGroundedGuidance(item.bag_guidance, compactVisible);
      if (groundedGuidance) {
        acceptedGuidanceByName[cleanName] = groundedGuidance;
      }
    }
  }

  return {
    acceptedNames: accepted,
    acceptedGuidanceByName,
    rawCandidateCount,
    droppedCautionCount,
    droppedUngroundedCount,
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
  return text.replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
}

export function extractCoreProductStem(name: string): string {
  const beforeParen = name.split("(")[0] ?? name;
  const withoutDosage = beforeParen.replace(DOSAGE_UNIT_REGEX, "").trim();
  const withoutForm = withoutDosage.replace(FORM_SUFFIX_REGEX, "");
  const candidate = withoutForm.trim().length >= 2 ? withoutForm : withoutDosage;
  return compactHangulAlnum(candidate);
}

export function isVerifiedProductNameMatch(scannedRawName: string, candidateItemName: string): boolean {
  const scannedStem = extractCoreProductStem(scannedRawName);
  const candidateStem = extractCoreProductStem(candidateItemName);
  if (scannedStem.length < 2 || candidateStem.length < 2) return false;
  return candidateStem.startsWith(scannedStem) || scannedStem.startsWith(candidateStem);
}

export function sanitizeDrugName(raw: string): string {
  return raw
    .replace(/\s+/g, " ")
    .replace(/_?\(\s*\d+(\.\d+)?\s*(mg|mcg|g|ml|iu|밀리그램|밀리그람|그램)\s*\/\s*\d*\s*(정|캡슐|포|ml|mL)\s*\)/gi, "")
    .replace(/\s*(1정|2정|1캡슐|1포|1일\s*\d+회).*$/g, "")
    .replace(/_?\([^)]*$/g, "")
    .replace(/[_/(\[\s-]+$/g, "")
    .trim();
}

export function stripDosageSuffix(name: string): string {
  const beforeParen = name.split(/[(\[]/)[0] ?? name;
  const cleaned = beforeParen
    .replace(DOSAGE_UNIT_REGEX, "")
    .replace(/[^가-힣a-zA-Z0-9\s]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (cleaned.length >= 2) return cleaned;
  const fallback = beforeParen.replace(/[^가-힣a-zA-Z0-9]/g, "").trim();
  return fallback.length >= 2 ? fallback : name.trim();
}

export function extractDosageNumbers(name: string): string[] {
  const beforeParen = name.split(/[(\[]/)[0] ?? name;
  const matches = beforeParen.match(/\d+(?:\.\d+)?/g);
  return matches ?? [];
}

export function isNonPillDosageForm(name: string, formName: string = ""): boolean {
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
