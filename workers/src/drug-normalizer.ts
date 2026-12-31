import {
  compactHangulAlnum,
} from "./hangul-distance";

const DOSAGE_UNIT_REGEX =
  /(?:(?<![A-Za-z0-9])\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)*\s*(?:mg|mcg|g|ml|iu|%|밀리리터|밀리그램|밀리그람|밀리그|밀리리|밀리|밀(?=\s*$)|그램|그람|정|캡슐|포|회)(?:\s*\/\s*\d*(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%|밀리리터|밀리그램|밀리그람|밀리그|밀리리|밀리|밀(?=\s*$)|그램|그람|정|캡슐|포)?)?|\d+(?:\.\d+)?(?:\s*\/\s*\d+(?:\.\d+)?)+)/gi;

const TRAILING_BARE_FORM_DOSAGE_REGEX =
  /(정|트로키제|트로키|캡슐|캅셀|시럽|현탁액|내복액|점비액|점안액|점안제|점이액|비강분무액|비강분무제|분무액|흡입액|가글액|외용액|주사액|주사제|주사|주|엘릭서|과립|세립|산제|카타플라스마|플라스타|프라스타|연고|크림|패취|패치|좌제|좌약|가글|액|겔)\s*\d+(?:\.\d+)?(?:\s*\/\s*\d*(?:\.\d+)?)*\s*$/g;

const FORM_SUFFIX_REGEX =
  /(내복액|현탁액|점안액|점안제|점이액|점비액|비강분무액|비강분무제|분무액|흡입액|가글액|외용액|주사액|주사제|주사|주|엘릭서|건조시럽|시럽|연질캡슐|경질캡슐|연질캅셀|경질캅셀|서방캡슐|장용캡슐|지속성캡슐|지속캡슐|캡슐|캅셀|필름코팅정|구강붕해정|이알서방정|서방성정|서방정|지속방출정|지속성정|지속정|장용정|츄어블정|발포정|설하정|당의정|나정|츄정|트로키제|트로키|세립|과립|산제|카타플라스마|플라스타|프라스타|연고|크림|로션|패취|패치|좌제|좌약|가글|정|액|산|겔)$/;

export const SALT_HYDRATE_SUFFIX_REGEX =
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

function normalizeCompatibilityUnits(text: string): string {
  return text
    .normalize("NFC")
    .replace(/㎎/g, "mg")
    .replace(/㎖/g, "ml")
    .replace(/㎍/g, "mcg")
    .replace(/㎏/g, "kg")
    .replace(/ｇ/g, "g");
}

export function stripLeadingReimbursementPrefix(raw: string): string {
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

export function isProtectedProductModifierWord(word: string): boolean {
  if (!word) return false;
  return (
    COMPOUND_PRODUCT_MODIFIER_PREFIX_REGEX.test(word) ||
    STANDALONE_PRODUCT_MODIFIER_REGEX.test(word) ||
    ENGLISH_PRODUCT_MODIFIER_HEAD_REGEX.test(word)
  );
}

export function hasNonFormProductStem(token: string): boolean {
  const beforeParen = extractProductPrefixBeforeBracket(token);
  const withoutDosage = removeDosageTokens(beforeParen).replace(/[^가-힣a-zA-Z0-9]+$/g, "");
  const withoutForm = withoutDosage.replace(FORM_SUFFIX_REGEX, "");
  return compactHangulAlnum(withoutForm).length >= 2;
}

export const TRAILING_DOSAGE_FORM_NOUN_REGEX =
  /(?:정|캡슐|캅셀|시럽|액|겔|크림|연고|패취|패치|산제|과립|세립|스프레이|흡입제|좌제)$/;

export const STANDALONE_DOSAGE_TOKEN_REGEX =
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

export function removeDosageTokens(beforeParen: string): string {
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

export function escapeFts5Phrase(raw: string): string {
  const cleaned = raw
    .normalize("NFC")
    .replace(/[\u0000-\u001f\u007f"]+/g, "")
    .trim();
  if (Array.from(cleaned).length < 3) return "";
  return `"${cleaned}"`;
}

export const MAX_FUZZY_QUERY_CHARS = 14;

export const MAX_FUZZY_TARGET_CHARS = 36;
