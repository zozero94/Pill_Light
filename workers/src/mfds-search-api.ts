import {
  redactMfdsError,
  unwrapMfdsResponse,
} from "./dur-sync";
import type {
  DrugSummaryDto,
  MfdsFetchResult,
  MfdsSearchResult,
} from "./types";
import {
  extractReleaseModifier,
  inferHighRiskEfficacyGroup,
  isExportOnlyDrugName,
  normalizeDrugClassLabel,
  parsePrimaryMaterialName,
  stripDosageSuffix,
  summarizeEasyDrugEfficacy,
} from "./verifier";
import {
  encodeServiceKey,
  str,
} from "./worker-config";

export async function searchMfdsPillsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<MfdsSearchResult> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03` +
    `?serviceKey=${svcKey}&pageNo=1&numOfRows=${limit}&item_name=${encodeURIComponent(query)}&type=json`;
  const { items, failed } = await fetchMfdsItems(url, 5000, "pill_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName || isExportOnlyDrugName(itemName)) continue;
    const formName = str(item.FORM_CODE_NAME);
    const isExtendedRelease = extractReleaseModifier(itemName, formName) === "ER";
    const className = normalizeDrugClassLabel(str(item.CLASS_NAME));
    out.push({
      itemSeq,
      name: itemName,
      ingredientCode: `MFDS_${itemSeq}`,
      ingredientName: stripDosageSuffix(itemName),
      efficacyGroup: "",
      drugClass: className,
      oneLineEfficacy: className || "식약처 등록 의약품",
      cautionTag: isExtendedRelease ? "쪼개 먹기 금지" : null,
      isExtendedRelease,
      pillImageUrl: str(item.ITEM_IMAGE) || null,
      catalogRevision: str(item.CHANGE_DATE) || null,
    });
  }
  return { items: out, failed };
}

export async function searchMfdsEasyDrugsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<MfdsSearchResult> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/DrbEasyDrugInfoService/getDrbEasyDrugList` +
    `?serviceKey=${svcKey}&itemName=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items, failed } = await fetchMfdsItems(url, 5000, "easy_drug_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const itemSeq = str(item.itemSeq) || str(item.ITEM_SEQ);
    const itemName = str(item.itemName) || str(item.ITEM_NAME);
    if (!itemSeq || !itemName || isExportOnlyDrugName(itemName)) continue;
    const isExtendedRelease = extractReleaseModifier(itemName) === "ER";
    const rawEfficacy = str(item.efcyQesitm) || str(item.EFCY_QESITM);
    out.push({
      itemSeq,
      name: itemName,
      ingredientCode: `MFDS_${itemSeq}`,
      ingredientName: stripDosageSuffix(itemName),
      efficacyGroup: "",
      drugClass: "",
      oneLineEfficacy: summarizeEasyDrugEfficacy(rawEfficacy) || "식약처 등록 의약품",
      cautionTag: isExtendedRelease ? "쪼개 먹기 금지" : null,
      isExtendedRelease,
      pillImageUrl: str(item.itemImage) || str(item.ITEM_IMAGE) || null,
      catalogRevision: str(item.updateDe) || str(item.UPDATE_DE) || null,
    });
  }
  return { items: out, failed };
}

export async function searchMfdsDurDrugsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<MfdsSearchResult> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getDurPrdlstInfoList03` +
    `?serviceKey=${svcKey}&itemName=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items, failed } = await fetchMfdsItems(url, 5000, "dur_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName || isExportOnlyDrugName(itemName)) continue;
    const formName = str(item.FORM_CODE_NAME);
    const isExtendedRelease = extractReleaseModifier(itemName, formName) === "ER";
    const primaryIngr = parsePrimaryMaterialName(str(item.MATERIAL_NAME));
    const className = normalizeDrugClassLabel(str(item.CLASS_NAME) || str(item.TYPE_NAME));
    out.push({
      itemSeq,
      name: itemName,
      ingredientCode: `MFDS_${itemSeq}`,
      ingredientName: primaryIngr || stripDosageSuffix(itemName),
      efficacyGroup: "",
      drugClass: className,
      oneLineEfficacy: className || "식약처 등록 의약품",
      cautionTag: isExtendedRelease ? "쪼개 먹기 금지" : null,
      isExtendedRelease,
      pillImageUrl: null,
      catalogRevision: str(item.CHANGE_DATE) || null,
    });
  }
  return { items: out, failed };
}

export async function searchMfdsProductPermitByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<MfdsSearchResult> {
  return searchMfdsProductPermitByParam(serviceKey, "item_name", query, limit, "permit_search");
}

export async function searchMfdsProductPermitByIngredient(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<MfdsSearchResult> {
  return searchMfdsProductPermitByParam(serviceKey, "item_ingr_name", query, limit, "permit_ingr_search");
}

async function searchMfdsProductPermitByParam(
  serviceKey: string,
  paramName: "item_name" | "item_ingr_name",
  query: string,
  limit: number,
  endpointTag: string,
): Promise<MfdsSearchResult> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08` +
    `?serviceKey=${svcKey}&${paramName}=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items, failed } = await fetchMfdsItems(url, 5000, endpointTag);
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const cancelDate = str(item.CANCEL_DATE);
    const cancelName = str(item.CANCEL_NAME);
    if (cancelDate || (cancelName && cancelName !== "정상")) continue;
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName || isExportOnlyDrugName(itemName)) continue;
    const isExtendedRelease = extractReleaseModifier(itemName) === "ER";
    const rawIngr = str(item.ITEM_INGR_NAME)
      .split("/")
      .map((s) => s.trim())
      .filter(Boolean)
      .slice(0, 6)
      .join("·");
    const prductType = normalizeDrugClassLabel(str(item.PRDUCT_TYPE));
    const spclty = str(item.SPCLTY_PBLC);
    const resolvedIngr = rawIngr || stripDosageSuffix(itemName);
    out.push({
      itemSeq,
      name: itemName,
      ingredientCode: `MFDS_${itemSeq}`,
      ingredientName: resolvedIngr,
      efficacyGroup: inferHighRiskEfficacyGroup(resolvedIngr, itemName),
      drugClass: prductType,
      oneLineEfficacy: prductType || spclty || "식약처 등록 의약품",
      cautionTag: isExtendedRelease ? "쪼개 먹기 금지" : null,
      isExtendedRelease,
      pillImageUrl: str(item.BIG_PRDT_IMG_URL) || null,
      catalogRevision: str(item.ITEM_PERMIT_DATE) || null,
    });
  }
  return { items: out, failed };
}

export async function searchMfdsHealthFoodsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<MfdsSearchResult> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/HtfsInfoService03/getHtfsList01` +
    `?serviceKey=${svcKey}&Prduct=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items, failed } = await fetchMfdsItems(url, 5000, "htfs_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const reportNo = str(item.STTEMNT_NO) || str(item.PRDLST_REPORT_NO);
    const name = str(item.PRDUCT) || str(item.PRDLST_NM);
    if (!reportNo || !name) continue;
    const company = str(item.ENTRPS);
    const mainFnctn = str(item.MAIN_FNCTN) || str(item.PRIMARY_FNCLTY);
    const firstLineFnctn = mainFnctn
      .replace(/\s+/g, " ")
      .split(/[.\n]/)
      .map((s) => s.trim())
      .find((s) => s.length > 0)
      ?.slice(0, 48);
    const itemSeq = `HTFS_${reportNo}`;
    out.push({
      itemSeq,
      name,
      ingredientCode: itemSeq,
      ingredientName: company || stripDosageSuffix(name),
      efficacyGroup: "영양제",
      drugClass: "영양제",
      oneLineEfficacy: firstLineFnctn || company || "식약처 등록 건강기능식품",
      cautionTag: null,
      isExtendedRelease: false,
      pillImageUrl: null,
      catalogRevision: str(item.REGIST_DT) || str(item.PRMS_DT) || null,
    });
  }
  return { items: out, failed };
}

export async function fetchMfdsItems(
  url: string,
  timeoutMs: number,
  endpointTag: string,
): Promise<MfdsFetchResult> {
  try {
    const resp = await fetch(url, { signal: AbortSignal.timeout(timeoutMs) });
    if (!resp.ok) {
      console.error(JSON.stringify({ event: "mfds_http_error", endpoint: endpointTag, status: resp.status }));
      return { items: [], failed: true };
    }
    const data = await resp.json();
    const unwrapped = unwrapMfdsResponse(data);
    if (unwrapped.headerFailed) {
      console.error(
        JSON.stringify({ event: "mfds_result_code_error", endpoint: endpointTag, resultCode: unwrapped.resultCode }),
      );
      return { items: [], failed: true };
    }
    return { items: unwrapped.items, failed: false };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "mfds_fetch_error",
        endpoint: endpointTag,
        error: redactMfdsError(err instanceof Error ? err.message : String(err)),
      }),
    );
    return { items: [], failed: true };
  }
}
