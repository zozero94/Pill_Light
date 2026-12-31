import {
  extractBracketIngredientTokens,
  extractIngredientLookupKeys,
  isExportOnlyDrugName,
  isTopicalExcludedForSystemicDur,
  isVerifiedDurIngredientCode,
  sanitizeEfficacyGroup,
  splitDurIngredientCodes,
} from "./verifier";

export interface DurContraindicationRule {
  codeA: string;
  codeB: string;
  reason: string;
}

export interface EfcyAggregate {
  itemSeq: string;
  codes: Set<string>;
  kor: Set<string>;
  effGroup: string;
}

export interface MfdsUnwrappedResponse {
  items: Array<Record<string, unknown>>;
  totalCount: number;
  resultCode: string;
  headerFailed: boolean;
}

export interface DurContraindicationSnapshot {
  rules: Map<string, DurContraindicationRule>;
  exactDict: Map<string, Set<string>>;
  baseDict: Map<string, Set<string>>;
  korNameByCode: Map<string, string>;
}

const LEGACY_FALLBACK_REASON = "병용금기 조합으로 함께 복용하면 안 돼요";

// Clinical contraindications kept even when upstream MFDS marks a row DEL_YN="삭제"
// or omits a clinically established pair (e.g. isotretinoin + doxycycline, escitalopram + selegiline).
const SUPPLEMENTAL_CLINICAL_RULES: ReadonlyArray<DurContraindicationRule> = [
  {
    codeA: "D000503",
    codeB: "D000758",
    reason: "두개내 고혈압(가성뇌종양) 위험",
  },
  {
    codeA: "D000035",
    codeB: "D000139",
    reason: "세로토닌 증후군(중추 흥분, 고열, 빈맥, 경련 등) 발생 위험",
  },
];

// Ingredients that have no single-ingredient contraindications in MFDS and only appear
// inside MIX_TYPE="복합" rows as innocent co-formulated bystanders (e.g. tramadol/acetaminophen).
const NON_TABOO_COMPOSITE_BYSTANDER_CODES = new Set<string>(["D000147"]);

export const STALE_CLEANUP_MIN_ROWS = 10_000;
const UTC_ISO_8601_REGEX = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,3})?Z$/;

export function buildStaleCleanupStatements(nowIso: string, mergedRowCount: number): string[] {
  if (!Number.isFinite(mergedRowCount) || mergedRowCount < STALE_CLEANUP_MIN_ROWS) {
    throw new Error(
      `Refusing stale drug_dur_info cleanup: mergedRowCount=${mergedRowCount} < ${STALE_CLEANUP_MIN_ROWS}`,
    );
  }
  if (!UTC_ISO_8601_REGEX.test(nowIso)) {
    throw new Error(`Refusing stale drug_dur_info cleanup: invalid UTC ISO-8601 nowIso=${nowIso}`);
  }
  return [
    `DELETE FROM drug_dur_info WHERE updated_at < '${nowIso}';`,
    "DELETE FROM drugs WHERE (ingr_code >= 'MFDS_' AND ingr_code < 'MFDS`') OR (ingr_code >= 'DUR_NONE_' AND ingr_code < 'DUR_NONE`') OR ingr_code LIKE '%|%' OR efficacy_group IS NULL OR efficacy_group = '' OR (ingr_code LIKE 'D%' AND NOT EXISTS (SELECT 1 FROM drug_dur_info d WHERE d.item_seq = drugs.item_seq AND d.ingr_codes = drugs.ingr_code AND (d.efficacy_group = '' OR d.efficacy_group = COALESCE(drugs.efficacy_group, ''))));",
  ];
}

function trimStr(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

export function redactMfdsError(raw: string): string {
  return raw.replace(/serviceKey=[^&\s"']+/gi, "serviceKey=[REDACTED]");
}

function unwrapSingleMfdsEntry(entry: Record<string, unknown>): Record<string, unknown> {
  const nested = entry.item;
  if (nested && typeof nested === "object" && !Array.isArray(nested)) {
    return nested as Record<string, unknown>;
  }
  return entry;
}

export function unwrapMfdsResponse(data: unknown): MfdsUnwrappedResponse {
  const parsed = data as {
    header?: { resultCode?: unknown; resultMsg?: unknown };
    body?: {
      totalCount?: unknown;
      items?:
        | Array<Record<string, unknown>>
        | { item?: Array<Record<string, unknown>> | Record<string, unknown> | null }
        | Record<string, unknown>
        | null;
    };
  };

  const resultCode = trimStr(parsed?.header?.resultCode);
  const headerFailed = Boolean(resultCode && resultCode !== "00" && resultCode !== "0");
  const rawTotal = Number(parsed?.body?.totalCount ?? 0);
  const totalCount = Number.isFinite(rawTotal) && rawTotal >= 0 ? Math.floor(rawTotal) : 0;

  if (headerFailed) {
    return { items: [], totalCount, resultCode, headerFailed: true };
  }

  const rawItems = parsed?.body?.items;
  if (Array.isArray(rawItems)) {
    return {
      items: rawItems.map((entry) =>
        entry && typeof entry === "object" ? unwrapSingleMfdsEntry(entry) : {},
      ),
      totalCount,
      resultCode,
      headerFailed: false,
    };
  }
  if (rawItems && typeof rawItems === "object") {
    const nested = (rawItems as { item?: unknown }).item;
    if (Array.isArray(nested)) {
      return {
        items: (nested as Array<Record<string, unknown>>).map((entry) =>
          entry && typeof entry === "object" ? unwrapSingleMfdsEntry(entry) : {},
        ),
        totalCount,
        resultCode,
        headerFailed: false,
      };
    }
    if (nested && typeof nested === "object") {
      return {
        items: [nested as Record<string, unknown>],
        totalCount,
        resultCode,
        headerFailed: false,
      };
    }
    return {
      items: [rawItems as Record<string, unknown>],
      totalCount,
      resultCode,
      headerFailed: false,
    };
  }
  return { items: [], totalCount, resultCode, headerFailed: false };
}

export function aggregateEfcyItems(
  items: Array<Record<string, unknown>>,
  target: Map<string, EfcyAggregate> = new Map(),
): Map<string, EfcyAggregate> {
  for (const item of items) {
    const itemSeq = trimStr(item.ITEM_SEQ);
    const itemName = trimStr(item.ITEM_NAME);
    if (!itemSeq || isExportOnlyDrugName(itemName)) continue;

    const rawCode = trimStr(item.INGR_CODE);
    if (isTopicalExcludedForSystemicDur(itemName, rawCode)) continue;
    const korName = trimStr(item.INGR_NAME);
    const effGroup = sanitizeEfficacyGroup(
      trimStr(item.SERS_NAME) || trimStr(item.EFFECT_NAME) || trimStr(item.GROUP_NAME),
    );

    let agg = target.get(itemSeq);
    if (!agg) {
      agg = {
        itemSeq,
        codes: new Set<string>(),
        kor: new Set<string>(),
        effGroup,
      };
      target.set(itemSeq, agg);
    }
    if (isVerifiedDurIngredientCode(rawCode)) agg.codes.add(rawCode);
    if (korName) agg.kor.add(korName);
    if (!agg.effGroup && effGroup) agg.effGroup = effGroup;
  }
  return target;
}

function addDictEntry(map: Map<string, Set<string>>, key: string, code: string): void {
  if (key.length < 2 || !code) return;
  let set = map.get(key);
  if (!set) {
    set = new Set<string>();
    map.set(key, set);
  }
  set.add(code);
}

export function normalizeContraindicationReason(raw: string): string {
  const trimmed = raw
    .trim()
    .replace(/^["'“”‘’]+|["'“”‘’]+$/g, "")
    .trim();
  if (!trimmed || trimmed === LEGACY_FALLBACK_REASON || trimmed.includes("함께 복용하면 안 돼요")) {
    return "";
  }
  return trimmed;
}

function extractMixCodes(raw: string): string[] {
  if (!raw) return [];
  const matches = raw.match(/D\d{6}/g);
  return matches ?? [];
}

function canonicalPairKey(codeA: string, codeB: string): [string, string, string] {
  const [minCode, maxCode] = codeA <= codeB ? [codeA, codeB] : [codeB, codeA];
  return [minCode, maxCode, `${minCode}|${maxCode}`];
}

export function buildDurContraindicationSnapshot(
  items: Array<Record<string, unknown>>,
  buildDicts: boolean,
): DurContraindicationSnapshot {
  const rules = new Map<string, DurContraindicationRule>();
  const singleSingleKeys = new Set<string>();
  const exactDict = new Map<string, Set<string>>();
  const baseDict = new Map<string, Set<string>>();
  const korNameByCode = new Map<string, string>();

  const isSingleComponentField = (field: string): boolean => {
    const parts = field
      .split(/[·/+;|]+/)
      .map((s) => s.trim())
      .filter((s) => s.length >= 2);
    return parts.length === 1;
  };

  const registerIngredient = (code: string, kor: string, eng: string): void => {
    if (!buildDicts || !isVerifiedDurIngredientCode(code)) return;
    if (kor && isSingleComponentField(kor)) {
      const prevKor = korNameByCode.get(code);
      if (!prevKor || kor.length < prevKor.length) {
        korNameByCode.set(code, kor);
      }
    } else if (kor && !korNameByCode.has(code)) {
      korNameByCode.set(code, kor);
    }
    // Never index composite ORI/MIX fields or multi-ingredient strings into single-code lookup dicts;
    // otherwise co-formulated ingredients pollute unrelated single-ingredient drugs.
    for (const field of [eng, kor]) {
      if (!field || !isSingleComponentField(field)) continue;
      const keys = extractIngredientLookupKeys(field);
      for (const k of keys.exact) addDictEntry(exactDict, k, code);
      for (const k of keys.base) addDictEntry(baseDict, k, code);
    }
  };

  interface CompositeCandidate {
    codeA: string;
    codeB: string;
    minCode: string;
    maxCode: string;
    pairKey: string;
    mixTypeA: string;
    mixTypeB: string;
    mixA: string;
    mixB: string;
    reason: string;
  }

  const compositeRows: CompositeCandidate[] = [];

  // Pass 1: Register dictionaries and single-single contraindication rules first.
  for (const item of items) {
    if (trimStr(item.DEL_YN) === "삭제") continue;
    const codeA = trimStr(item.INGR_CODE);
    const codeB = trimStr(item.MIXTURE_INGR_CODE);
    const reason = normalizeContraindicationReason(trimStr(item.PROHBT_CONTENT));

    registerIngredient(codeA, trimStr(item.INGR_KOR_NAME), trimStr(item.INGR_ENG_NAME));
    registerIngredient(codeB, trimStr(item.MIXTURE_INGR_KOR_NAME), trimStr(item.MIXTURE_INGR_ENG_NAME));

    if (!isVerifiedDurIngredientCode(codeA) || !isVerifiedDurIngredientCode(codeB) || codeA === codeB) {
      continue;
    }

    const mixTypeA = trimStr(item.MIX_TYPE);
    const mixTypeB = trimStr(item.MIXTURE_MIX_TYPE);
    const [minCode, maxCode, pairKey] = canonicalPairKey(codeA, codeB);

    if (mixTypeA !== "복합" && mixTypeB !== "복합") {
      singleSingleKeys.add(pairKey);
      const prev = rules.get(pairKey);
      if (!prev || reason.length > prev.reason.length) {
        rules.set(pairKey, { codeA: minCode, codeB: maxCode, reason });
      }
    } else {
      compositeRows.push({
        codeA,
        codeB,
        minCode,
        maxCode,
        pairKey,
        mixTypeA,
        mixTypeB,
        mixA: trimStr(item.MIX),
        mixB: trimStr(item.MIXTURE_MIX),
        reason,
      });
    }
  }

  // Pass 2: Filter out composite rows already covered by a partner ingredient's single-single rule
  // or innocent bystander codes (e.g. D000147 acetaminophen), while preserving genuine composite-only rules.
  const partnerCoveredKeys = new Set<string>();
  for (const row of compositeRows) {
    const codesA = [row.codeA, ...extractMixCodes(row.mixA)];
    const codesB = [row.codeB, ...extractMixCodes(row.mixB)];
    let coveredByPartner = false;
    for (const ca of codesA) {
      for (const cb of codesB) {
        if (ca === cb) continue;
        const [, , candidateKey] = canonicalPairKey(ca, cb);
        if (candidateKey !== row.pairKey && singleSingleKeys.has(candidateKey)) {
          coveredByPartner = true;
          break;
        }
      }
      if (coveredByPartner) break;
    }
    if (coveredByPartner) {
      partnerCoveredKeys.add(row.pairKey);
    }
  }

  for (const row of compositeRows) {
    if (singleSingleKeys.has(row.pairKey)) continue;
    if (partnerCoveredKeys.has(row.pairKey)) continue;
    if (
      (row.mixTypeA === "복합" && NON_TABOO_COMPOSITE_BYSTANDER_CODES.has(row.codeA)) ||
      (row.mixTypeB === "복합" && NON_TABOO_COMPOSITE_BYSTANDER_CODES.has(row.codeB))
    ) {
      continue;
    }
    const prev = rules.get(row.pairKey);
    if (!prev || row.reason.length > prev.reason.length) {
      rules.set(row.pairKey, { codeA: row.minCode, codeB: row.maxCode, reason: row.reason });
    }
  }

  for (const supp of SUPPLEMENTAL_CLINICAL_RULES) {
    const [minCode, maxCode, key] = canonicalPairKey(supp.codeA, supp.codeB);
    if (!rules.has(key)) {
      rules.set(key, { codeA: minCode, codeB: maxCode, reason: supp.reason });
    }
  }

  return { rules, exactDict, baseDict, korNameByCode };
}

export function mergePipeIngredientCodes(
  existing: string | null | undefined,
  incoming: Iterable<string>,
): string {
  const merged = new Set<string>(splitDurIngredientCodes(existing));
  for (const raw of incoming) {
    for (const code of splitDurIngredientCodes(raw)) {
      merged.add(code);
    }
  }
  return Array.from(merged).sort().join("|");
}

export function matchMasterRowDurIngredients(
  itemName: string,
  ingrName: string,
  exactDict: Map<string, Set<string>>,
  baseDict: Map<string, Set<string>>,
  korNameByCode: Map<string, string>,
): { codes: string[]; korNames: string[] } {
  const matchedCodes = new Set<string>();
  const tokens = [ingrName, ...extractBracketIngredientTokens(itemName)];
  for (const token of tokens) {
    if (!token) continue;
    const keys = extractIngredientLookupKeys(token);
    for (const k of keys.exact) {
      const hit = exactDict.get(k);
      if (hit && hit.size <= 3) {
        for (const c of hit) matchedCodes.add(c);
      }
    }
    for (const k of keys.base) {
      const hit = baseDict.get(k);
      if (hit && hit.size <= 2) {
        for (const c of hit) matchedCodes.add(c);
      }
    }
  }
  const sortedCodes = Array.from(matchedCodes)
    .filter((code) => !isTopicalExcludedForSystemicDur(itemName, code))
    .sort();
  const korNames = sortedCodes
    .map((c) => korNameByCode.get(c) ?? "")
    .filter(Boolean)
    .slice(0, 6);
  return { codes: sortedCodes, korNames };
}
