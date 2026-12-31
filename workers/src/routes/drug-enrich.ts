import {
  fetchCachedContraindications,
  loadDrugDurInfoSafe,
  loadDurReadyFlags,
  recordOcrCorrectionsToD1,
  upsertDrugsToD1,
} from "../d1-drugs";
import {
  ENRICH_CACHE_TTL_SECONDS,
  buildEdgeCacheKey,
  matchEdgeCache,
  putEdgeCache,
} from "../edge-cache";
import {
  resolveAndEnrichDrug,
} from "../drug-enrichment-resolver";
import {
  runBackgroundD1Write,
  runD1ReadSafe,
  tryConsumeMemoryQuota,
  tryConsumeQuota,
} from "../quota";
import type {
  ContraindicationPairDto,
  DrugMasterRow,
  DrugRow,
  WorkerEnv,
} from "../types";
import {
  inferHighRiskEfficacyGroup,
  isExportOnlyDrugName,
  isLegacyBroadEfficacyGroup,
  isLikelyPiiOrNonDrugName,
  isVerifiedProductNameMatch,
  sanitizeEfficacyGroup,
  splitDurIngredientCodes,
} from "../verifier";
import {
  areDosagesCompatibleForCache,
  buildMasterDrugWithDur,
  hasVerifiedDurIngredient,
  rowToDrugDto,
} from "../drug-dto-mapper";
import {
  DAILY_IP_ENRICH_LIMIT,
  ENRICH_ITEM_SEQ_REGEX,
  MAX_SMALL_JSON_CHARS,
  QUOTA_HASH_SALT,
  isCacheFresh,
  jsonResponse,
  kstDateString,
  sha256Hex,
} from "../worker-config";

export async function handleDrugEnrich(
  request: Request,
  env: WorkerEnv,
  ctx: ExecutionContext,
  _deviceId: string,
): Promise<Response> {

  const contentLength = Number(request.headers.get("content-length") ?? "0");
  if (contentLength > MAX_SMALL_JSON_CHARS) {
    return jsonResponse({ error: "payload_too_large" }, 413);
  }
  const rawBody = await request.text();
  if (rawBody.length > MAX_SMALL_JSON_CHARS) {
    return jsonResponse({ error: "payload_too_large" }, 413);
  }
  let parsedRaw: unknown;
  try {
    parsedRaw = JSON.parse(rawBody);
  } catch {
    return jsonResponse({ error: "invalid_json" }, 400);
  }
  if (!parsedRaw || typeof parsedRaw !== "object" || Array.isArray(parsedRaw)) {
    return jsonResponse({ error: "invalid_json" }, 400);
  }
  const body = parsedRaw as { itemSeq?: unknown; name?: unknown } | null;
  const rawItemSeq = typeof body?.itemSeq === "string" ? body.itemSeq.trim().slice(0, 40) : "";
  const itemSeq = ENRICH_ITEM_SEQ_REGEX.test(rawItemSeq) ? rawItemSeq : "";
  const name = typeof body?.name === "string" ? body.name.normalize("NFC").trim().slice(0, 80) : "";
  if (!name || name.length < 2) {
    return jsonResponse({ error: "missing_name" }, 400);
  }

  const cacheKey = buildEdgeCacheKey(request.url, "/drugs/enrich", {
    seq: itemSeq,
    name: name.replace(/\s+/g, " ").toUpperCase(),
  });
  const cachedRes = await matchEdgeCache(cacheKey);
  if (cachedRes) return cachedRes;

  const ipRaw = request.headers.get("CF-Connecting-IP")?.trim() || "unknown-ip";
  const ipHash = await sha256Hex(QUOTA_HASH_SALT + ipRaw);
  const kstDate = kstDateString(Date.now());

  // Cheap in-memory rate guard protects D1 read quota before fast-path lookups.
  if (!tryConsumeMemoryQuota(`enrich_fast_ip:${ipHash}`, kstDate, DAILY_IP_ENRICH_LIMIT * 3)) {
    console.log(JSON.stringify({ event: "drug_enrich_fast_quota_exceeded", kstDate }));
    return jsonResponse({ error: "daily_quota_exceeded" }, 429);
  }

  // Fast path: verified fresh row in D1 -> 0 MFDS calls, 0 D1 writes
  if (itemSeq) {
    const cachedRead = await runD1ReadSafe("enrich_fast_path", () =>
      env.PILL_LIGHT_DB.prepare(
        `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
                caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
         FROM drugs
         WHERE item_seq = ?1
         LIMIT 1`,
      )
        .bind(itemSeq)
        .first<DrugRow>(),
    );
    const cached = cachedRead.ok ? cachedRead.value : null;

    if (
      cached &&
      !isExportOnlyDrugName(cached.item_name) &&
      isVerifiedProductNameMatch(name, cached.item_name) &&
      areDosagesCompatibleForCache(name, cached.item_name) &&
      isCacheFresh(cached.updated_at) &&
      hasVerifiedDurIngredient(cached.ingr_code) &&
      !isLegacyBroadEfficacyGroup(cached.efficacy_group)
    ) {
      const dto = rowToDrugDto(cached);
      const durRes = await runD1ReadSafe("enrich_fast_path_dur_rules", () =>
        fetchCachedContraindications(env.PILL_LIGHT_DB, [dto.ingredientCode]),
      );
      const payload = {
        drug: dto,
        contraindicationPairs: durRes.ok ? durRes.value : [],
      };
      // Never cache an empty DUR result caused by a transient D1 failure.
      if (durRes.ok) {
        putEdgeCache(ctx, cacheKey, payload, ENRICH_CACHE_TTL_SECONDS);
      }
      return jsonResponse(payload, 200);
    }

    // Direct itemSeq lookup against drug_master + drug_dur_info prevents strength/form hijacking
    // (e.g. 500mg -> 250mg, 50mg -> 100mg) and avoids ocr_* downgrades.
    const durReadyFlagsDirect = await loadDurReadyFlags(env.PILL_LIGHT_DB);
    const directMasterRes = await runD1ReadSafe("enrich_direct_master", () =>
      env.PILL_LIGHT_DB.prepare(
        `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                ingr_name, drug_class, pill_image_url, permit_date
         FROM drug_master
         WHERE item_seq = ?1
         LIMIT 1`,
      )
        .bind(itemSeq)
        .first<DrugMasterRow>(),
    );
    const directMaster = directMasterRes.ok ? directMasterRes.value : null;
    if (
      directMaster &&
      !isExportOnlyDrugName(directMaster.item_name) &&
      isVerifiedProductNameMatch(name, directMaster.item_name) &&
      areDosagesCompatibleForCache(name, directMaster.item_name)
    ) {
      const durInfoRes = await loadDrugDurInfoSafe(env.PILL_LIGHT_DB, directMaster.item_seq);
      if (durInfoRes.ok && (durReadyFlagsDirect.durMasterReady || !env.MFDS_SERVICE_KEY)) {
        const drug = buildMasterDrugWithDur(directMaster, durInfoRes.row, durReadyFlagsDirect.durMasterReady);
        const alreadySyncedInDrugs =
          cached != null &&
          cached.ingr_code === drug.ingredientCode &&
          (cached.efficacy_group ?? "") === drug.efficacyGroup;
        if (durReadyFlagsDirect.durMasterReady && !alreadySyncedInDrugs) {
          runBackgroundD1Write(ctx, "upsert_enriched_drug", () =>
            upsertDrugsToD1(env.PILL_LIGHT_DB, [drug]),
          );
        }
        const codes = splitDurIngredientCodes(drug.ingredientCode);
        let durRulesReadOk = true;
        let contraindicationPairs: ContraindicationPairDto[] = [];
        if (codes.length > 0) {
          const durRes = await runD1ReadSafe("enrich_direct_dur_rules", () =>
            fetchCachedContraindications(env.PILL_LIGHT_DB, codes),
          );
          if (durRes.ok) {
            contraindicationPairs = durRes.value;
          } else {
            durRulesReadOk = false;
          }
        }
        const payload = {
          drug,
          contraindicationPairs,
        };
        if (durRulesReadOk) {
          putEdgeCache(ctx, cacheKey, payload, ENRICH_CACHE_TTL_SECONDS);
        }
        return jsonResponse(payload, 200);
      }
    }
  }

  const enrichQuotaKey = `enrich_ip:${ipHash}`;
  const enrichQuota = await tryConsumeQuota(
    env.PILL_LIGHT_DB,
    enrichQuotaKey,
    kstDate,
    DAILY_IP_ENRICH_LIMIT,
  );
  if (!enrichQuota.allowed) {
    console.log(JSON.stringify({ event: "drug_enrich_quota_exceeded", store: enrichQuota.store, kstDate }));
    return jsonResponse({ error: "daily_quota_exceeded" }, 429);
  }

  const durReadyFlags = await loadDurReadyFlags(env.PILL_LIGHT_DB);
  const enriched = await resolveAndEnrichDrug(name, env, { remaining: 1 }, false, durReadyFlags);
  let resolvedDrug = enriched.drug;
  let resolvedShouldCache = enriched.shouldCache;
  const wasUnresolvedFallback = resolvedDrug.itemSeq.startsWith("ocr_");
  // Never downgrade a known numeric itemSeq from search into an ocr_* fallback when D1/MFDS lookup misses.
  if (
    itemSeq &&
    /^\d{5,}$/.test(itemSeq) &&
    wasUnresolvedFallback
  ) {
    const fallbackDurInfoRes = await loadDrugDurInfoSafe(env.PILL_LIGHT_DB, itemSeq);
    const fallbackDurInfo = fallbackDurInfoRes.ok ? fallbackDurInfoRes.row : null;
    const preloadedCodes = splitDurIngredientCodes(fallbackDurInfo?.ingr_codes);
    const fallbackIngrName = fallbackDurInfo?.ingr_kor_name || resolvedDrug.ingredientName;
    const fallbackEffGroup =
      sanitizeEfficacyGroup(fallbackDurInfo?.efficacy_group) ||
      inferHighRiskEfficacyGroup(fallbackIngrName, name);
    resolvedDrug = {
      ...resolvedDrug,
      itemSeq,
      name,
      ingredientCode: preloadedCodes.length > 0 ? preloadedCodes.join("|") : `MFDS_${itemSeq}`,
      ingredientName: fallbackIngrName,
      efficacyGroup: fallbackEffGroup,
    };
    resolvedShouldCache = false;
  }
  if (resolvedShouldCache) {
    runBackgroundD1Write(ctx, "upsert_enriched_drug", () =>
      upsertDrugsToD1(env.PILL_LIGHT_DB, [resolvedDrug]),
    );
  }
  if (enriched.typoCorrection && !isLikelyPiiOrNonDrugName(enriched.typoCorrection.rawName)) {
    const correction = enriched.typoCorrection;
    runBackgroundD1Write(ctx, "record_ocr_corrections", () =>
      recordOcrCorrectionsToD1(env.PILL_LIGHT_DB, [correction]),
    );
  }

  let durRulesReadOk = true;
  let contraindicationPairs: ContraindicationPairDto[] = [];
  const enrichedCodes = splitDurIngredientCodes(resolvedDrug.ingredientCode);
  if (enrichedCodes.length > 0) {
    const durRes = await runD1ReadSafe("enrich_dur_rules", () =>
      fetchCachedContraindications(env.PILL_LIGHT_DB, enrichedCodes),
    );
    if (durRes.ok) {
      contraindicationPairs = durRes.value;
    } else {
      durRulesReadOk = false;
    }
  }

  const payload = {
    drug: resolvedDrug,
    contraindicationPairs,
  };
  if (durRulesReadOk && !wasUnresolvedFallback && !resolvedDrug.itemSeq.startsWith("ocr_") && !enriched.hadMfdsFailure) {
    putEdgeCache(ctx, cacheKey, payload, ENRICH_CACHE_TTL_SECONDS);
  }
  return jsonResponse(payload, 200);
}
