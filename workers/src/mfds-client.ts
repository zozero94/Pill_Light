import {
  loadDrugDurInfoSafe,
  loadDurReadyFlags,
  resolveCanonicalFromDrugMaster,
} from "./d1-drugs";
import {
  mergePipeIngredientCodes,
  redactMfdsError,
  unwrapMfdsResponse,
} from "./dur-sync";
import type {
  DrugDurInfoRow,
  DrugMasterRow,
  DrugRow,
  DrugSummaryDto,
  DurReadyFlags,
  MfdsFetchResult,
  MfdsSearchResult,
  OcrCorrectionEntry,
  TypoBudget,
  WorkerEnv,
} from "./types";
import {
  extractCoreProductStem,
  extractReleaseModifier,
  inferHighRiskEfficacyGroup,
  isExportOnlyDrugName,
  isLegacyBroadEfficacyGroup,
  isNonPillDosageForm,
  isSingleCharOcrTypoCandidate,
  isVerifiedProductNameMatch,
  normalizeDrugClassLabel,
  parsePrimaryMaterialName,
  prefixRangeBounds,
  sanitizeEfficacyGroup,
  stripDosageSuffix,
  summarizeEasyDrugEfficacy,
} from "./verifier";
import {
  DEFAULT_EFFICACY_FALLBACK,
  EXTENDED_RELEASE_CAUTION,
  areDosagesCompatibleForCache,
  buildFallbackDrug,
  buildMasterDrugWithDur,
  findVerifiedMfdsItem,
  hasVerifiedDurIngredient,
  isMfdsFailed,
  rowToDrugDto,
} from "./drug-dto-mapper";
import {
  allOf,
  consumeSubrequestBudget,
  encodeServiceKey,
  isCacheFresh,
  str,
} from "./worker-config";

export async function resolveAndEnrichDrug(
  rawName: string,
  env: WorkerEnv,
  typoBudget: TypoBudget = { remaining: 1 },
  isRetryAfterRecovery: boolean = false,
  preloadedDurFlags?: DurReadyFlags,
  skipLiveMfdsOnAmbiguous: boolean = false,
): Promise<{
  drug: DrugSummaryDto;
  brandMismatchBlocked: boolean;
  shouldCache: boolean;
  hadMfdsFailure: boolean;
  isNonPill: boolean;
  typoCorrection: OcrCorrectionEntry | null;
  ambiguousCandidates: string[];
  skippedLiveMfds?: boolean;
}> {
  const baseQuery = stripDosageSuffix(rawName);
  const baseBounds = prefixRangeBounds(baseQuery);
  let cached: DrugRow | null = null;
  if (baseBounds) {
    try {
      cached = await env.PILL_LIGHT_DB.prepare(
        `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
                caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
         FROM drugs
         WHERE item_name = ?1 OR (item_name >= ?2 AND item_name < ?3)
         ORDER BY CASE WHEN item_name = ?1 THEN 0 ELSE 1 END, updated_at DESC
         LIMIT 1`,
      )
        .bind(rawName, baseBounds.lower, baseBounds.upper)
        .first<DrugRow>();
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "d1_read_skipped",
          op: "resolve_drugs_cache",
          error: err instanceof Error ? err.message : String(err),
        }),
      );
    }
  }

  // Only treat cached row as a DUR-complete hit if it has a real MFDS ingredient code and clean efficacy group
  if (
    cached &&
    !isExportOnlyDrugName(cached.item_name) &&
    isCacheFresh(cached.updated_at) &&
    hasVerifiedDurIngredient(cached.ingr_code) &&
    !isLegacyBroadEfficacyGroup(cached.efficacy_group) &&
    isVerifiedProductNameMatch(rawName, cached.item_name) &&
    areDosagesCompatibleForCache(rawName, cached.item_name)
  ) {
    return {
      drug: rowToDrugDto(cached),
      brandMismatchBlocked: false,
      shouldCache: false,
      hadMfdsFailure: false,
      isNonPill: isNonPillDosageForm(cached.item_name),
      typoCorrection: null,
      ambiguousCandidates: [],
    };
  }

  let masterRow: DrugMasterRow | null = null;
  let masterRecovered = false;
  let masterVisualCost = 0;
  let effectiveRawName = rawName;
  let ambiguousCandidates: string[] = [];
  if (!isRetryAfterRecovery) {
    try {
      const masterMatch = await resolveCanonicalFromDrugMaster(env.PILL_LIGHT_DB, rawName);
      if (masterMatch.status === "matched") {
        masterRow = masterMatch.row;
        masterRecovered = masterMatch.recovered;
        masterVisualCost = masterMatch.visualCost;
        effectiveRawName = masterMatch.row.item_name;
        if (masterMatch.recovered) {
          console.log(
            JSON.stringify({
              event: "drug_master_typo_recovered",
              rawLen: rawName.length,
              recoveredSeq: masterMatch.row.item_seq,
              visualCost: masterMatch.visualCost,
            }),
          );
        }
      } else if (masterMatch.status === "ambiguous") {
        ambiguousCandidates = masterMatch.ambiguousNames;
      }
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "drug_master_lookup_error",
          error: err instanceof Error ? err.message : String(err),
        }),
      );
    }
  }

  const effectiveBaseQuery = stripDosageSuffix(effectiveRawName);
  const durReadyFlags = masterRow
    ? (preloadedDurFlags ?? (await loadDurReadyFlags(env.PILL_LIGHT_DB)))
    : { efcyMasterReady: false, durMasterReady: false };
  const durInfoRes = masterRow
    ? await loadDrugDurInfoSafe(env.PILL_LIGHT_DB, masterRow.item_seq)
    : { ok: true, row: null as DrugDurInfoRow | null };
  const masterDurInfo = durInfoRes.row;

  // Fast D1-only path: when DUR master rules are preloaded, the product is in drug_master,
  // and D1 dur_info lookup succeeded cleanly (never turn transient read errors into DUR_NONE_*).
  if (masterRow && durInfoRes.ok && (durReadyFlags.durMasterReady || !env.MFDS_SERVICE_KEY)) {
    const isNonPill = isNonPillDosageForm(masterRow.item_name);
    const drug = buildMasterDrugWithDur(masterRow, masterDurInfo, durReadyFlags.durMasterReady);
    return {
      drug,
      brandMismatchBlocked: false,
      shouldCache: durReadyFlags.durMasterReady,
      hadMfdsFailure: false,
      isNonPill,
      typoCorrection: masterRecovered
        ? {
            rawName,
            matchedItemSeq: masterRow.item_seq,
            matchedName: masterRow.item_name,
            visualCost: masterVisualCost,
          }
        : null,
      ambiguousCandidates: [],
    };
  }

  if (
    skipLiveMfdsOnAmbiguous &&
    ambiguousCandidates.length > 0 &&
    (preloadedDurFlags?.durMasterReady ?? false)
  ) {
    return {
      drug: buildFallbackDrug(rawName),
      brandMismatchBlocked: false,
      shouldCache: false,
      hadMfdsFailure: false,
      isNonPill: isNonPillDosageForm(rawName),
      typoCorrection: null,
      ambiguousCandidates,
      skippedLiveMfds: true,
    };
  }

  if (!env.MFDS_SERVICE_KEY) {
    return {
      drug: buildFallbackDrug(rawName),
      brandMismatchBlocked: false,
      shouldCache: false,
      hadMfdsFailure: false,
      isNonPill: isNonPillDosageForm(rawName),
      typoCorrection: null,
      ambiguousCandidates,
    };
  }

  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const queryTerm = encodeURIComponent(effectiveBaseQuery);
  const mfdsTimeoutMs = 3500;
  const needLivePill = !masterRow?.pill_image_url && consumeSubrequestBudget(typoBudget, 1);
  const needLivePermit = !masterRow && consumeSubrequestBudget(typoBudget, 1);
  const needLiveDurPrd = !masterRow && consumeSubrequestBudget(typoBudget, 1);
  const needLiveEfcy =
    !(durReadyFlags.efcyMasterReady && masterRow && durInfoRes.ok) && consumeSubrequestBudget(typoBudget, 1);

  // Contraindications are served exclusively from D1 dur_rules (synced from DURIrdntInfoService03).
  // Bounded to 3 drugs at a time; skips pill/permit/durPrd/efcy endpoints when D1 master already covers them.
  const [pillRes, durPrdRes, efcyRes, permitRes] = await Promise.allSettled([
    needLivePill
      ? fetchMfdsItems(
          `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&item_name=${queryTerm}&type=json`,
          mfdsTimeoutMs,
          "pill_id",
        )
      : Promise.resolve({ items: [], failed: false }),
    needLiveDurPrd
      ? fetchMfdsItems(
          `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getDurPrdlstInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&itemName=${queryTerm}&type=json`,
          mfdsTimeoutMs,
          "dur_prdlst",
        )
      : Promise.resolve({ items: [], failed: false }),
    needLiveEfcy
      ? fetchMfdsItems(
          `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&itemName=${queryTerm}&type=json`,
          mfdsTimeoutMs,
          "dur_efcy",
        )
      : Promise.resolve({ items: [], failed: false }),
    needLivePermit
      ? fetchMfdsItems(
          `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&pageNo=1&numOfRows=5&item_name=${queryTerm}&type=json`,
          mfdsTimeoutMs,
          "permit_id",
        )
      : Promise.resolve({ items: [], failed: false }),
  ]);

  const pillFetchFailed = needLivePill && isMfdsFailed(pillRes);
  const hadMfdsFailure =
    pillFetchFailed ||
    (needLiveDurPrd && isMfdsFailed(durPrdRes)) ||
    (needLiveEfcy && isMfdsFailed(efcyRes)) ||
    (needLivePermit && isMfdsFailed(permitRes));

  const activePermitItems = allOf(permitRes).filter((item) => {
    const cancelDate = str(item.CANCEL_DATE);
    const cancelName = str(item.CANCEL_NAME);
    const itemName = str(item.ITEM_NAME);
    return !cancelDate && (!cancelName || cancelName === "정상") && !isExportOnlyDrugName(itemName);
  });
  const activePermitRes: PromiseSettledResult<MfdsFetchResult> = {
    status: "fulfilled",
    value: { items: activePermitItems, failed: isMfdsFailed(permitRes) },
  };

  const pillItem = findVerifiedMfdsItem(pillRes, effectiveRawName);
  const durPrdItem = findVerifiedMfdsItem(durPrdRes, effectiveRawName);
  const efcyItem = findVerifiedMfdsItem(efcyRes, effectiveRawName);
  const permitItem = findVerifiedMfdsItem(activePermitRes, effectiveRawName);

  const itemSeq =
    str(pillItem?.ITEM_SEQ) ||
    str(durPrdItem?.ITEM_SEQ) ||
    str(efcyItem?.ITEM_SEQ) ||
    str(permitItem?.ITEM_SEQ) ||
    masterRow?.item_seq ||
    "";

  if (!itemSeq) {
    if (
      ambiguousCandidates.length === 0 &&
      !isRetryAfterRecovery &&
      typoBudget.remaining > 0 &&
      !hadMfdsFailure &&
      extractCoreProductStem(rawName).length >= 3
    ) {
      typoBudget.remaining -= 1;
      const recoveredName = await tryRecoverSingleCharOcrTypo(rawName, env, svcKey, typoBudget);
      if (recoveredName) {
        console.log(
          JSON.stringify({
            event: "mfds_typo_recovered",
            rawLen: rawName.length,
            recoveredLen: recoveredName.length,
          }),
        );
        return resolveAndEnrichDrug(recoveredName, env, typoBudget, true, preloadedDurFlags);
      }
    }
    const hadUnverifiedCandidates =
      allOf(pillRes).length > 0 || allOf(durPrdRes).length > 0 || activePermitItems.length > 0;
    return {
      drug: buildFallbackDrug(rawName),
      brandMismatchBlocked: hadUnverifiedCandidates,
      shouldCache: false,
      hadMfdsFailure,
      isNonPill: isNonPillDosageForm(rawName),
      typoCorrection: null,
      ambiguousCandidates,
    };
  }

  const itemName =
    str(pillItem?.ITEM_NAME) ||
    str(durPrdItem?.ITEM_NAME) ||
    str(permitItem?.ITEM_NAME) ||
    masterRow?.item_name ||
    effectiveRawName;

  const mergedIngrCode = mergePipeIngredientCodes(masterDurInfo?.ingr_codes, [str(efcyItem?.INGR_CODE)]);
  const ingrCode = mergedIngrCode || `MFDS_${itemSeq}`;

  const permitIngr = str(permitItem?.ITEM_INGR_NAME)
    .split("/")
    .map((s) => s.trim())
    .filter(Boolean)
    .slice(0, 6)
    .join("·");

  const ingrName =
    str(efcyItem?.INGR_NAME) ||
    masterDurInfo?.ingr_kor_name ||
    parsePrimaryMaterialName(str(durPrdItem?.MATERIAL_NAME)) ||
    permitIngr ||
    masterRow?.ingr_name ||
    effectiveBaseQuery;

  const efficacyGroup =
    sanitizeEfficacyGroup(str(efcyItem?.SERS_NAME) || str(efcyItem?.GROUP_NAME)) ||
    sanitizeEfficacyGroup(masterDurInfo?.efficacy_group) ||
    inferHighRiskEfficacyGroup(ingrName, itemName);

  const permitType = str(permitItem?.PRDUCT_TYPE).replace(/^\[\d+\]\s*/, "");
  const drugClass = normalizeDrugClassLabel(
    str(pillItem?.CLASS_NAME) ||
      permitType ||
      masterRow?.drug_class ||
      str(efcyItem?.SERS_NAME) ||
      str(efcyItem?.EFFECT_NAME),
  );
  const oneLineEfficacy = drugClass || DEFAULT_EFFICACY_FALLBACK;

  const formName = str(pillItem?.FORM_CODE_NAME) || str(durPrdItem?.FORM_CODE_NAME);
  const isExtendedRelease = extractReleaseModifier(itemName, formName) === "ER" || masterRow?.is_er === 1;
  const isNonPill = isNonPillDosageForm(itemName, formName);

  const cautionTag = !isNonPill && isExtendedRelease ? EXTENDED_RELEASE_CAUTION : null;
  const pillImageUrl =
    str(pillItem?.ITEM_IMAGE) ||
    str(permitItem?.BIG_PRDT_IMG_URL) ||
    masterRow?.pill_image_url ||
    null;
  const catalogRevision =
    str(pillItem?.CHANGE_DATE) ||
    str(durPrdItem?.CHANGE_DATE) ||
    str(permitItem?.ITEM_PERMIT_DATE) ||
    masterRow?.permit_date ||
    null;

  const drug: DrugSummaryDto = {
    itemSeq,
    name: itemName,
    ingredientCode: ingrCode,
    ingredientName: ingrName,
    efficacyGroup,
    drugClass,
    oneLineEfficacy,
    cautionTag,
    isExtendedRelease,
    pillImageUrl,
    catalogRevision,
  };

  return {
    drug,
    brandMismatchBlocked: false,
    shouldCache: !pillFetchFailed && !isMfdsFailed(efcyRes),
    hadMfdsFailure,
    isNonPill,
    typoCorrection: masterRecovered
      ? {
          rawName,
          matchedItemSeq: itemSeq,
          matchedName: itemName,
          visualCost: masterVisualCost,
        }
      : null,
    ambiguousCandidates: [],
  };
}

async function tryRecoverSingleCharOcrTypo(
  rawName: string,
  env: WorkerEnv,
  svcKey: string,
  typoBudget: TypoBudget,
): Promise<string | null> {
  const scannedStem = extractCoreProductStem(rawName);
  if (scannedStem.length < 3) return null;
  const prefix2 = scannedStem.slice(0, 2);
  const prefix3 = scannedStem.length >= 4 ? scannedStem.slice(0, 3) : "";
  const parenIngrMatch = /[(\[]([^()[\]]{3,})[)\]]/.exec(rawName);
  const parenIngr = parenIngrMatch ? parenIngrMatch[1].trim() : "";

  const candidatesByStem = new Map<string, string>();
  const registerCandidate = (candName: string): void => {
    if (!candName || isExportOnlyDrugName(candName) || !isSingleCharOcrTypoCandidate(rawName, candName)) return;
    const stem = extractCoreProductStem(candName);
    if (!candidatesByStem.has(stem)) {
      candidatesByStem.set(stem, candName);
    }
  };

  // 1) Fast local D1 lookup by 2-char prefix first — return early if unique match found (0 MFDS subrequests)
  try {
    const prefixBounds = prefixRangeBounds(prefix2);
    if (prefixBounds) {
      const d1Res = await env.PILL_LIGHT_DB.prepare(
        `SELECT item_name FROM drugs WHERE item_name >= ?1 AND item_name < ?2 LIMIT 30`,
      )
        .bind(prefixBounds.lower, prefixBounds.upper)
        .all<{ item_name: string }>();
      for (const row of d1Res.results ?? []) {
        registerCandidate(row.item_name);
      }
      if (candidatesByStem.size === 1) {
        return Array.from(candidatesByStem.values())[0] ?? null;
      }
    }
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "d1_read_skipped",
        op: "typo_prefix_cache",
        error: err instanceof Error ? err.message : String(err),
      }),
    );
  }

  // 2) Parallel MFDS permit lookup with expanded numOfRows=50 (3-char + 2-char + optional ingredient)
  const neededSubrequests = 1 + (prefix3 ? 1 : 0) + (parenIngr.length >= 3 ? 1 : 0);
  if (!consumeSubrequestBudget(typoBudget, neededSubrequests)) {
    return null;
  }
  const requests: Array<Promise<MfdsFetchResult>> = [
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&pageNo=1&numOfRows=50&item_name=${encodeURIComponent(prefix2)}&type=json`,
      4500,
      "permit_typo_prefix2",
    ),
  ];
  if (prefix3) {
    requests.push(
      fetchMfdsItems(
        `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&pageNo=1&numOfRows=50&item_name=${encodeURIComponent(prefix3)}&type=json`,
        4500,
        "permit_typo_prefix3",
      ),
    );
  }
  if (parenIngr.length >= 3) {
    requests.push(
      fetchMfdsItems(
        `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&pageNo=1&numOfRows=30&item_ingr_name=${encodeURIComponent(parenIngr)}&type=json`,
        4500,
        "permit_typo_ingr",
      ),
    );
  }

  const results = await Promise.allSettled(requests);
  for (const res of results) {
    for (const item of allOf(res)) {
      const cancelDate = str(item.CANCEL_DATE);
      const cancelName = str(item.CANCEL_NAME);
      if (cancelDate || (cancelName && cancelName !== "정상")) continue;
      registerCandidate(str(item.ITEM_NAME));
    }
  }

  // Only auto-correct when exactly one unique product stem matches
  if (candidatesByStem.size === 1) {
    return Array.from(candidatesByStem.values())[0] ?? null;
  }
  return null;
}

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

async function fetchMfdsItems(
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
