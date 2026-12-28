import {
  extractBracketIngredientTokens,
  extractIngredientLookupKeys,
  isExportOnlyDrugName,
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
  const trimmed = raw.trim();
  if (!trimmed || trimmed === LEGACY_FALLBACK_REASON || trimmed.includes("함께 복용하면 안 돼요")) {
    return "";
  }
  return trimmed;
}

export function buildDurContraindicationSnapshot(
  items: Array<Record<string, unknown>>,
  buildDicts: boolean,
): DurContraindicationSnapshot {
  const rules = new Map<string, DurContraindicationRule>();
  const exactDict = new Map<string, Set<string>>();
  const baseDict = new Map<string, Set<string>>();
  const korNameByCode = new Map<string, string>();

  const registerIngredient = (code: string, kor: string, eng: string, ori: string, mix: string): void => {
    if (!buildDicts || !isVerifiedDurIngredientCode(code)) return;
    if (kor && !korNameByCode.has(code)) korNameByCode.set(code, kor);
    for (const field of [eng, kor, ori, mix]) {
      if (!field) continue;
      const keys = extractIngredientLookupKeys(field);
      for (const k of keys.exact) addDictEntry(exactDict, k, code);
      for (const k of keys.base) addDictEntry(baseDict, k, code);
    }
  };

  for (const item of items) {
    if (trimStr(item.DEL_YN) === "삭제") continue;
    const codeA = trimStr(item.INGR_CODE);
    const codeB = trimStr(item.MIXTURE_INGR_CODE);
    const reason = normalizeContraindicationReason(trimStr(item.PROHBT_CONTENT));

    registerIngredient(codeA, trimStr(item.INGR_KOR_NAME), trimStr(item.INGR_ENG_NAME), trimStr(item.ORI), trimStr(item.MIX));
    registerIngredient(
      codeB,
      trimStr(item.MIXTURE_INGR_KOR_NAME),
      trimStr(item.MIXTURE_INGR_ENG_NAME),
      trimStr(item.MIXTURE_ORI),
      trimStr(item.MIXTURE_MIX),
    );

    if (isVerifiedDurIngredientCode(codeA) && isVerifiedDurIngredientCode(codeB) && codeA !== codeB) {
      const [minCode, maxCode] = codeA <= codeB ? [codeA, codeB] : [codeB, codeA];
      const key = `${minCode}|${maxCode}`;
      const prev = rules.get(key);
      if (!prev || reason.length > prev.reason.length) {
        rules.set(key, { codeA: minCode, codeB: maxCode, reason });
      }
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
  const sortedCodes = Array.from(matchedCodes).sort();
  const korNames = sortedCodes
    .map((c) => korNameByCode.get(c) ?? "")
    .filter(Boolean)
    .slice(0, 6);
  return { codes: sortedCodes, korNames };
}
