import {
  searchDrugMasterRows,
  upsertDrugsToD1,
} from "../d1-drugs";
import {
  redactMfdsError,
} from "../dur-sync";
import {
  NEGATIVE_SEARCH_CACHE_TTL_SECONDS,
  SEARCH_CACHE_TTL_SECONDS,
  buildEdgeCacheKey,
  matchEdgeCache,
  putEdgeCache,
} from "../edge-cache";
import {
  searchMfdsDurDrugsByName,
  searchMfdsEasyDrugsByName,
  searchMfdsHealthFoodsByName,
  searchMfdsPillsByName,
  searchMfdsProductPermitByIngredient,
  searchMfdsProductPermitByName,
} from "../mfds-search-api";
import {
  runBackgroundD1Write,
  runD1ReadSafe,
  tryConsumeMemoryQuota,
} from "../quota";
import type {
  DrugMasterWithDurRow,
  DrugRow,
  DrugSummaryDto,
  MfdsSearchResult,
  WorkerEnv,
} from "../types";
import {
  escapeFts5Phrase,
  extractBracketIngredientTokens,
  extractChoseong,
  extractProductPrefixBeforeBracket,
  findBestFuzzySubstringMatch,
  isExportOnlyDrugName,
  prefixRangeBounds,
  stripDosageSuffix,
} from "../verifier";
import {
  masterRowWithDurToDrugDto,
  mergeDrugResultsByItemSeq,
  rowToDrugDto,
} from "../drug-dto-mapper";
import {
  DAILY_IP_SEARCH_TOTAL_LIMIT,
  DAILY_IP_SEARCH_UPSTREAM_LIMIT,
  QUOTA_HASH_SALT,
  jsonResponse,
  kstDateString,
  sha256Hex,
} from "../worker-config";

export async function handleDrugSearch(
  request: Request,
  url: URL,
  env: WorkerEnv,
  ctx: ExecutionContext,
  _deviceId: string,
): Promise<Response> {

  const q = (url.searchParams.get("q") ?? "").normalize("NFC").trim().slice(0, 40);
  if (!q) {
    return jsonResponse({ items: [] }, 200);
  }
  const cleanedQ = stripDosageSuffix(q).slice(0, 40);
  const effectiveQ = cleanedQ.length >= 2 ? cleanedQ : q;
  const compactQ = effectiveQ.replace(/\s+/g, "");
  // Require at least 2 chars before spending D1 reads or broad range scans
  if (Array.from(compactQ).length < 2) {
    return jsonResponse({ items: [] }, 200);
  }

  const cacheKey = buildEdgeCacheKey(request.url, "/drugs/search", {
    q: effectiveQ.replace(/\s+/g, " ").toUpperCase(),
  });
  const cachedRes = await matchEdgeCache(cacheKey);
  if (cachedRes) return cachedRes;

  const ipRaw = request.headers.get("CF-Connecting-IP")?.trim() || "unknown-ip";
  const ipHash = await sha256Hex(QUOTA_HASH_SALT + ipRaw);
  const kstDate = kstDateString(Date.now());
  if (!tryConsumeMemoryQuota(`search_d1_ip:${ipHash}`, kstDate, DAILY_IP_SEARCH_TOTAL_LIMIT)) {
    console.log(JSON.stringify({ event: "drug_search_d1_quota_exceeded", store: "memory", kstDate }));
    return jsonResponse({ error: "daily_quota_exceeded", items: [] }, 429);
  }

  let d1SearchOk = true;
  const qBounds = prefixRangeBounds(effectiveQ);
  const isChoseongOnly = /^[ㄱ-ㅎ\s]+$/.test(effectiveQ);
  const rows: DrugRow[] = [];
  if (qBounds) {
    const d1Res = await runD1ReadSafe("drugs_search", async () => {
      const rangeClause = isChoseongOnly
        ? "choseong >= ?1 AND choseong < ?2"
        : "item_name >= ?1 AND item_name < ?2";
      const prefixRes = await env.PILL_LIGHT_DB.prepare(
        `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
                caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
         FROM drugs
         WHERE ${rangeClause}
         ORDER BY
           CASE
             WHEN ingr_code IS NOT NULL AND ingr_code NOT LIKE 'MFDS_%' AND ingr_code NOT LIKE 'OCR_%' THEN 0
             ELSE 1
           END,
           updated_at DESC,
           LENGTH(item_name) ASC
         LIMIT 20`,
      )
        .bind(qBounds.lower, qBounds.upper)
        .all<DrugRow>();

      return prefixRes.results ?? [];
    });
    if (d1Res.ok) {
      rows.push(...d1Res.value);
    } else {
      d1SearchOk = false;
    }
  }

  const items: DrugSummaryDto[] = rows
    .filter((r) => !isExportOnlyDrugName(r.item_name))
    .map(rowToDrugDto);
  const seenSeq = new Set(items.map((item) => item.itemSeq));

  if (items.length < 20) {
    try {
      const masterRows = await searchDrugMasterRows(env.PILL_LIGHT_DB, effectiveQ, compactQ);
      for (const mRow of masterRows) {
        if (isExportOnlyDrugName(mRow.item_name)) continue;
        if (!seenSeq.has(mRow.item_seq)) {
          seenSeq.add(mRow.item_seq);
          items.push(masterRowWithDurToDrugDto(mRow));
          if (items.length >= 20) break;
        }
      }
    } catch (err) {
      d1SearchOk = false;
      console.error(
        JSON.stringify({
          event: "drug_master_search_error",
          error: redactMfdsError(err instanceof Error ? err.message : String(err)),
        }),
      );
    }
  }

  let preFuzzyMedicineCount = items.filter(
    (item) => !item.itemSeq.startsWith("HTFS_") && item.efficacyGroup !== "영양제",
  ).length;

  // FTS5 trigram substring + ingredient search fallback when prefix/stem matches are scarce
  const ftsPhrase = escapeFts5Phrase(compactQ);
  if (d1SearchOk && preFuzzyMedicineCount < 5 && !isChoseongOnly && ftsPhrase) {
    const subRes = await runD1ReadSafe("drug_search_fts_substring", async () => {
      const res = await env.PILL_LIGHT_DB.prepare(
        `SELECT m.item_seq, m.item_name, m.stem, m.stem_len, m.form_cat, m.is_er, m.dosage_key,
                m.ingr_name, m.drug_class, m.pill_image_url, m.permit_date,
                d.ingr_codes AS dur_ingr_codes, d.ingr_kor_name AS dur_ingr_kor_name, d.efficacy_group AS dur_efficacy_group
         FROM drug_master_fts f
         JOIN drug_master m ON m.item_seq = f.item_seq
         LEFT JOIN drug_dur_info d ON d.item_seq = m.item_seq
         WHERE drug_master_fts MATCH ?1
         LIMIT 20`,
      )
        .bind(ftsPhrase)
        .all<DrugMasterWithDurRow>();
      return res.results ?? [];
    });
    if (subRes.ok) {
      for (const mRow of subRes.value) {
        if (isExportOnlyDrugName(mRow.item_name)) continue;
        if (!seenSeq.has(mRow.item_seq)) {
          seenSeq.add(mRow.item_seq);
          items.push(masterRowWithDurToDrugDto(mRow));
          if (items.length >= 20) break;
        }
      }
      preFuzzyMedicineCount = items.filter(
        (item) => !item.itemSeq.startsWith("HTFS_") && item.efficacyGroup !== "영양제",
      ).length;
    } else {
      d1SearchOk = false;
    }
  }

  // 1-char typo / vowel-variant fallback via FTS5 choseong index only when 0 medicines matched
  const hangulCount = (compactQ.match(/[가-힣]/g) ?? []).length;
  if (d1SearchOk && preFuzzyMedicineCount === 0 && !isChoseongOnly && hangulCount >= 3 && hangulCount <= 14) {
    const qChoseong = extractChoseong(compactQ);
    const fuzzyPhrase = escapeFts5Phrase(qChoseong);
    if (fuzzyPhrase) {
      const fuzzyRes = await runD1ReadSafe("drug_search_fts_fuzzy_typo", async () => {
        const res = await env.PILL_LIGHT_DB.prepare(
          `SELECT m.item_seq, m.item_name, m.stem, m.stem_len, m.form_cat, m.is_er, m.dosage_key,
                  m.ingr_name, m.drug_class, m.pill_image_url, m.permit_date,
                  d.ingr_codes AS dur_ingr_codes, d.ingr_kor_name AS dur_ingr_kor_name, d.efficacy_group AS dur_efficacy_group
           FROM drug_master_fts f
           JOIN drug_master m ON m.item_seq = f.item_seq
           LEFT JOIN drug_dur_info d ON d.item_seq = m.item_seq
           WHERE drug_master_fts MATCH ?1
           LIMIT 25`,
        )
          .bind(`choseong : ${fuzzyPhrase}`)
          .all<DrugMasterWithDurRow>();
        return res.results ?? [];
      });
      if (fuzzyRes.ok) {
        const scored: Array<{ row: DrugMasterWithDurRow; cost: number; jamo: number; start: number }> = [];
        for (const mRow of fuzzyRes.value) {
          if (isExportOnlyDrugName(mRow.item_name) || seenSeq.has(mRow.item_seq)) continue;
          const targets = [
            extractProductPrefixBeforeBracket(mRow.item_name),
            ...extractBracketIngredientTokens(mRow.item_name),
          ];
          let bestMatch: { visualCost: number; rawJamoDist: number; startIndex: number } | null = null;
          for (const target of targets) {
            if (!target) continue;
            const match = findBestFuzzySubstringMatch(compactQ, target);
            if (
              match &&
              (!bestMatch ||
                match.visualCost < bestMatch.visualCost ||
                (match.visualCost === bestMatch.visualCost && match.rawJamoDist < bestMatch.rawJamoDist) ||
                (match.visualCost === bestMatch.visualCost &&
                  match.rawJamoDist === bestMatch.rawJamoDist &&
                  match.startIndex < bestMatch.startIndex))
            ) {
              bestMatch = match;
            }
          }
          if (bestMatch) {
            scored.push({
              row: mRow,
              cost: bestMatch.visualCost,
              jamo: bestMatch.rawJamoDist,
              start: bestMatch.startIndex,
            });
          }
        }
        scored.sort((a, b) => a.cost - b.cost || a.jamo - b.jamo || a.start - b.start);
        for (const entry of scored.slice(0, 10)) {
          if (!seenSeq.has(entry.row.item_seq)) {
            seenSeq.add(entry.row.item_seq);
            items.push(masterRowWithDurToDrugDto(entry.row));
            if (items.length >= 20) break;
          }
        }
      } else {
        d1SearchOk = false;
      }
    }
  }

  const medicineCount = items.filter(
    (item) => !item.itemSeq.startsWith("HTFS_") && item.efficacyGroup !== "영양제",
  ).length;
  const supplementCount = items.length - medicineCount;
  const needMfdsMedicines = medicineCount < 5;
  const isSupplementQuery = /(비타민|오메가|유산균|프로바이오|루테인|밀크씨슬|마그네슘|칼슘|아연|철분|콜라겐|홍삼|코엔자임|영양제|엽산|프로폴리스|글루코사민|크릴)/.test(effectiveQ);
  const needMfdsSupplements = supplementCount === 0 && (medicineCount < 5 || isSupplementQuery);

  // On-demand MFDS lookup for full Hangul queries when D1 cache + drug_master have few matches
  let medicineMfdsFailed = false;
  let supplementMfdsFailed = false;
  if ((needMfdsMedicines || needMfdsSupplements) && /[가-힣]{2,}/.test(effectiveQ) && env.MFDS_SERVICE_KEY) {
    const upstreamAllowed = tryConsumeMemoryQuota(
      `search_ip:${ipHash}`,
      kstDate,
      DAILY_IP_SEARCH_UPSTREAM_LIMIT,
    );
    if (!upstreamAllowed) {
      if (needMfdsMedicines) medicineMfdsFailed = true;
      if (needMfdsSupplements) supplementMfdsFailed = true;
      console.log(JSON.stringify({ event: "drug_search_upstream_quota_exceeded", store: "memory", kstDate }));
    } else {
      const emptyResult: MfdsSearchResult = { items: [], failed: false };
      const [pillRes, easyDrugRes, durRes, permitRes, permitIngrRes, healthFoodRes] =
        await Promise.all([
          needMfdsMedicines ? searchMfdsPillsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8) : Promise.resolve(emptyResult),
          needMfdsMedicines ? searchMfdsEasyDrugsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8) : Promise.resolve(emptyResult),
          needMfdsMedicines ? searchMfdsDurDrugsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8) : Promise.resolve(emptyResult),
          needMfdsMedicines ? searchMfdsProductPermitByName(env.MFDS_SERVICE_KEY, effectiveQ, 8) : Promise.resolve(emptyResult),
          needMfdsMedicines ? searchMfdsProductPermitByIngredient(env.MFDS_SERVICE_KEY, effectiveQ, 8) : Promise.resolve(emptyResult),
          needMfdsSupplements ? searchMfdsHealthFoodsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8) : Promise.resolve(emptyResult),
        ]);
      medicineMfdsFailed =
        pillRes.failed || easyDrugRes.failed || durRes.failed || permitRes.failed || permitIngrRes.failed;
      supplementMfdsFailed = healthFoodRes.failed;
      const mfdsHealthFoodItems = healthFoodRes.items;
      const mergedMedicines = mergeDrugResultsByItemSeq([
        ...pillRes.items,
        ...easyDrugRes.items,
        ...durRes.items,
        ...permitRes.items,
        ...permitIngrRes.items,
      ]);
      const combinedRemote: DrugSummaryDto[] = [];
      const maxLen = Math.max(mergedMedicines.length, mfdsHealthFoodItems.length);
      for (let i = 0; i < maxLen; i += 1) {
        if (i < mfdsHealthFoodItems.length) combinedRemote.push(mfdsHealthFoodItems[i]);
        if (i < mergedMedicines.length) combinedRemote.push(mergedMedicines[i]);
      }
      const toCache: DrugSummaryDto[] = [];
      const newSupplements: DrugSummaryDto[] = [];
      const newMedicines: DrugSummaryDto[] = [];
      for (const entry of combinedRemote) {
        if (!seenSeq.has(entry.itemSeq)) {
          seenSeq.add(entry.itemSeq);
          toCache.push(entry);
          if (entry.itemSeq.startsWith("HTFS_") || entry.efficacyGroup === "영양제") {
            newSupplements.push(entry);
          } else {
            newMedicines.push(entry);
          }
        }
      }
      // Keep exact medicine results at the top while reserving trailing slots for newly fetched HTFS_* supplements
      const mergedFinal =
        newSupplements.length > 0 && items.length + newSupplements.length > 20
          ? [...items.slice(0, Math.max(0, 20 - newSupplements.length)), ...newSupplements, ...newMedicines]
          : [...items, ...newSupplements, ...newMedicines];
      items.length = 0;
      items.push(...mergedFinal);
      if (toCache.length > 0) {
        runBackgroundD1Write(ctx, "upsert_search_drugs", () => upsertDrugsToD1(env.PILL_LIGHT_DB, toCache));
      }
    }
  }

  const finalItems = items.slice(0, 20);
  const canCacheSearch =
    d1SearchOk &&
    !medicineMfdsFailed &&
    (!needMfdsSupplements || !supplementMfdsFailed);
  if (canCacheSearch) {
    const cacheTtl = finalItems.length > 0 ? SEARCH_CACHE_TTL_SECONDS : NEGATIVE_SEARCH_CACHE_TTL_SECONDS;
    putEdgeCache(ctx, cacheKey, { items: finalItems }, cacheTtl);
  }
  return jsonResponse({ items: finalItems }, 200);
}
