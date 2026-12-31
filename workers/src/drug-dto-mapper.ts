import type {
  ContraindicationPairDto,
  DrugDurInfoRow,
  DrugMasterRow,
  DrugMasterWithDurRow,
  DrugRow,
  DrugSummaryDto,
  MfdsFetchResult,
} from "./types";
import {
  extractDosageNumbers,
  extractReleaseModifier,
  inferHighRiskEfficacyGroup,
  isExportOnlyDrugName,
  isNonPillDosageForm,
  isVerifiedProductNameMatch,
  normalizeDrugClassLabel,
  sanitizeEfficacyGroup,
  splitDurIngredientCodes,
  stripDosageSuffix,
} from "./verifier";
import {
  allOf,
  str,
} from "./worker-config";

export const DEFAULT_EFFICACY_FALLBACK = "처방약 (약봉투 복약안내 확인)";

export const EXTENDED_RELEASE_CAUTION = "쪼개 먹기 금지";

export function findVerifiedMfdsItem(
  res: PromiseSettledResult<MfdsFetchResult>,
  rawName: string,
): Record<string, unknown> | undefined {
  const candidates = allOf(res).filter((item) => {
    const itemName = str(item.ITEM_NAME);
    return !isExportOnlyDrugName(itemName) && isVerifiedProductNameMatch(rawName, itemName);
  });
  if (candidates.length <= 1) return candidates[0];

  const targetNums = extractDosageNumbers(rawName);
  const score = (item: Record<string, unknown>): number => {
    let s = 0;
    const itemName = str(item.ITEM_NAME);
    const candNums = extractDosageNumbers(itemName);
    if (
      targetNums.length > 0 &&
      targetNums.length === candNums.length &&
      targetNums.every((n, i) => n === candNums[i])
    ) {
      s += 100;
    } else if (targetNums.length > 0) {
      const overlap = targetNums.filter((n) => candNums.includes(n)).length;
      s += overlap * 20;
    }
    if (str(item.ITEM_IMAGE)) s += 5;
    return s;
  };

  return candidates.sort((a, b) => score(b) - score(a))[0];
}

export function isMfdsFailed(res: PromiseSettledResult<MfdsFetchResult>): boolean {
  return res.status === "rejected" || res.value.failed;
}

export function hasVerifiedDurIngredient(ingrCode: string | null | undefined): boolean {
  if (!ingrCode) return false;
  return ingrCode.startsWith("DUR_NONE_") || splitDurIngredientCodes(ingrCode).length > 0;
}

export function mergeDrugResultsByItemSeq(candidates: DrugSummaryDto[]): DrugSummaryDto[] {
  const bySeq = new Map<string, DrugSummaryDto>();
  for (const next of candidates) {
    const prev = bySeq.get(next.itemSeq);
    if (!prev) {
      bySeq.set(next.itemSeq, next);
      continue;
    }
    const prevDefaultIngr = stripDosageSuffix(prev.name);
    const nextDefaultIngr = stripDosageSuffix(next.name);
    const mergedIngrName =
      prev.ingredientName && prev.ingredientName !== prevDefaultIngr
        ? prev.ingredientName
        : next.ingredientName && next.ingredientName !== nextDefaultIngr
          ? next.ingredientName
          : prev.ingredientName || next.ingredientName;
    const mergedEfficacy =
      prev.oneLineEfficacy && prev.oneLineEfficacy !== "식약처 등록 의약품"
        ? prev.oneLineEfficacy
        : next.oneLineEfficacy || prev.oneLineEfficacy;
    bySeq.set(next.itemSeq, {
      ...prev,
      ingredientName: mergedIngrName,
      drugClass: prev.drugClass || next.drugClass,
      oneLineEfficacy: mergedEfficacy,
      cautionTag: prev.cautionTag || next.cautionTag,
      isExtendedRelease: prev.isExtendedRelease || next.isExtendedRelease,
      pillImageUrl: prev.pillImageUrl || next.pillImageUrl,
      catalogRevision: prev.catalogRevision || next.catalogRevision,
    });
  }
  return Array.from(bySeq.values());
}

export function normalizePair(pair: ContraindicationPairDto): ContraindicationPairDto {
  return pair.codeA <= pair.codeB
    ? pair
    : { codeA: pair.codeB, codeB: pair.codeA, reason: pair.reason };
}

export function buildFallbackDrug(rawName: string): DrugSummaryDto {
  const normalized = rawName.replace(/\s+/g, "").toUpperCase();
  const shortHash = Array.from(normalized).reduce((acc, ch) => (acc * 31 + ch.charCodeAt(0)) >>> 0, 7);
  const isEr = extractReleaseModifier(rawName) === "ER";
  const isNonPill = isNonPillDosageForm(rawName);
  return {
    itemSeq: `ocr_${shortHash.toString(16)}`,
    name: rawName,
    ingredientCode: `OCR_${shortHash.toString(16)}`,
    ingredientName: stripDosageSuffix(rawName),
    efficacyGroup: "",
    drugClass: "",
    oneLineEfficacy: DEFAULT_EFFICACY_FALLBACK,
    cautionTag: !isNonPill && isEr ? EXTENDED_RELEASE_CAUTION : null,
    isExtendedRelease: isEr,
    pillImageUrl: null,
    catalogRevision: null,
  };
}

export function areDosagesCompatibleForCache(requestedName: string, cachedName: string): boolean {
  const reqNums = extractDosageNumbers(requestedName);
  const cachedNums = extractDosageNumbers(cachedName);
  if (reqNums.length === 0 || cachedNums.length === 0) return true;
  return reqNums.length === cachedNums.length && reqNums.every((n, i) => n === cachedNums[i]);
}

export function buildMasterDrugWithDur(
  masterRow: DrugMasterRow,
  durInfo: DrugDurInfoRow | null,
  durMasterReady: boolean,
): DrugSummaryDto {
  const preloadedCodes = splitDurIngredientCodes(durInfo?.ingr_codes);
  const resolvedIngrCode =
    preloadedCodes.length > 0
      ? preloadedCodes.join("|")
      : durMasterReady
        ? `DUR_NONE_${masterRow.item_seq}`
        : `MFDS_${masterRow.item_seq}`;
  const baseDto = masterRowToDrugDto(masterRow);
  const resolvedIngrName = durInfo?.ingr_kor_name || baseDto.ingredientName;
  const effGroup =
    sanitizeEfficacyGroup(durInfo?.efficacy_group) ||
    inferHighRiskEfficacyGroup(resolvedIngrName, masterRow.item_name);
  const isNonPill = isNonPillDosageForm(masterRow.item_name);
  return {
    ...baseDto,
    ingredientCode: resolvedIngrCode,
    ingredientName: resolvedIngrName,
    efficacyGroup: effGroup,
    cautionTag: !isNonPill && baseDto.isExtendedRelease ? EXTENDED_RELEASE_CAUTION : null,
  };
}

export function masterRowWithDurToDrugDto(row: DrugMasterWithDurRow): DrugSummaryDto {
  const base = masterRowToDrugDto(row);
  const preloadedCodes = splitDurIngredientCodes(row.dur_ingr_codes);
  const ingrName = row.dur_ingr_kor_name || base.ingredientName;
  const effGroup =
    sanitizeEfficacyGroup(row.dur_efficacy_group) ||
    inferHighRiskEfficacyGroup(ingrName, row.item_name);
  return {
    ...base,
    ingredientCode: preloadedCodes.length > 0 ? preloadedCodes.join("|") : base.ingredientCode,
    ingredientName: ingrName,
    efficacyGroup: effGroup,
  };
}

export function rowToDrugDto(row: DrugRow): DrugSummaryDto {
  const ingrName = row.ingr_name || row.item_name;
  const effGroup =
    sanitizeEfficacyGroup(row.efficacy_group) ||
    (row.item_seq.startsWith("HTFS_") ? "" : inferHighRiskEfficacyGroup(ingrName, row.item_name));
  const derivedClass =
    effGroup === "영양제"
      ? "영양제"
      : normalizeDrugClassLabel(row.one_line_efficacy || "");
  return {
    itemSeq: row.item_seq,
    name: row.item_name,
    ingredientCode: row.ingr_code || `MFDS_${row.item_seq}`,
    ingredientName: ingrName,
    efficacyGroup: effGroup,
    drugClass: derivedClass,
    oneLineEfficacy: row.one_line_efficacy || DEFAULT_EFFICACY_FALLBACK,
    cautionTag: row.caution_tag,
    isExtendedRelease: row.is_extended_release === 1,
    pillImageUrl: row.pill_image_url,
    catalogRevision: row.catalog_revision,
  };
}

function masterRowToDrugDto(row: DrugMasterRow): DrugSummaryDto {
  const className = normalizeDrugClassLabel(row.drug_class);
  const isEr = row.is_er === 1;
  const ingrName = row.ingr_name || stripDosageSuffix(row.item_name);
  return {
    itemSeq: row.item_seq,
    name: row.item_name,
    ingredientCode: `MFDS_${row.item_seq}`,
    ingredientName: ingrName,
    efficacyGroup: inferHighRiskEfficacyGroup(ingrName, row.item_name),
    drugClass: className,
    oneLineEfficacy: className || "식약처 등록 의약품",
    cautionTag: isEr ? "쪼개 먹기 금지" : null,
    isExtendedRelease: isEr,
    pillImageUrl: row.pill_image_url,
    catalogRevision: row.permit_date,
  };
}
