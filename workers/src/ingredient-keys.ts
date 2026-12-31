import {
  extractProductPrefixBeforeBracket,
  isNonPillDosageForm,
  removeDosageTokens,
} from "./drug-normalizer";
import {
  compactHangulAlnum,
} from "./hangul-distance";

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
