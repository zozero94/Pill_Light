import {
  issueCorrectionToken,
} from "../correction-token";
import {
  fetchCachedContraindications,
  loadDurReadyFlags,
  recordOcrCorrectionsToD1,
  recordUnmatchedDrugsToD1,
  upsertDrugsToD1,
} from "../d1-drugs";
import {
  redactMfdsError,
} from "../dur-sync";
import {
  extractWithGeoRouting,
} from "../gemini-ocr";
import {
  resolveAndEnrichDrug,
} from "../drug-enrichment-resolver";
import {
  rollbackQuota,
  runBackgroundD1Write,
  tryConsumeQuota,
} from "../quota";
import type {
  BagParsePipelineOutcome,
  BagParseRequest,
  ConsumedQuota,
  ContraindicationPairDto,
  DrugSummaryDto,
  OcrCorrectionEntry,
  ParseDiagnosticsDto,
  RetryCandidateHint,
  ScannedDrugDosageDto,
  TypoBudget,
  UnmatchedDrugEntry,
  WorkerEnv,
} from "../types";
import {
  DEFAULT_DAILY_COUNT,
  DEFAULT_TOTAL_DAYS,
  MAX_DAILY_COUNT,
  MAX_TOTAL_DAYS,
  MIN_DAILY_COUNT,
  MIN_TOTAL_DAYS,
  extractCoreProductStem,
  isLikelyPiiOrNonDrugName,
  resolveRepresentativeBagDosage,
  splitDurIngredientCodes,
  stripDosageSuffix,
  stripLeadingDrugClass,
  verifyExtractedDrugs,
} from "../verifier";
import {
  normalizePair,
} from "../drug-dto-mapper";
import {
  DAILY_IP_SCAN_LIMIT,
  DAILY_SCAN_LIMIT,
  MAX_BODY_CHARS,
  MAX_DRUGS_PER_BAG,
  QUOTA_HASH_SALT,
  clampInt,
  consumeSubrequestBudget,
  hasSupportedImageMagicPrefix,
  jsonResponse,
  kstDateString,
  mapWithConcurrency,
  sha256Hex,
} from "../worker-config";

export async function handleBagParse(
  request: Request,
  env: WorkerEnv,
  ctx: ExecutionContext,
  startedAt: number,
  deviceId: string,
): Promise<Response> {
  const contentLength = Number(request.headers.get("content-length") ?? "0");
  if (contentLength > MAX_BODY_CHARS) {
    return jsonResponse(
      { error: "payload_too_large", message: "사진 용량이 너무 커요. 다시 촬영해 주세요." },
      413,
    );
  }

  const rawBody = await request.text();
  if (rawBody.length > MAX_BODY_CHARS) {
    return jsonResponse(
      { error: "payload_too_large", message: "사진 용량이 너무 커요. 다시 촬영해 주세요." },
      413,
    );
  }

  let parsedRaw: unknown;
  try {
    parsedRaw = JSON.parse(rawBody);
  } catch {
    return jsonResponse({ error: "invalid_json", message: "요청 형식이 올바르지 않아요." }, 400);
  }
  if (!parsedRaw || typeof parsedRaw !== "object" || Array.isArray(parsedRaw)) {
    return jsonResponse({ error: "invalid_json", message: "요청 형식이 올바르지 않아요." }, 400);
  }

  const parsedBody = parsedRaw as BagParseRequest;
  const rawBase64 = typeof parsedBody.imageBase64 === "string" ? parsedBody.imageBase64.trim() : "";
  const cleanBase64 = rawBase64.includes(",") ? rawBase64.slice(rawBase64.indexOf(",") + 1) : rawBase64;
  if (!cleanBase64 || cleanBase64.length < 32) {
    return jsonResponse({ error: "missing_image", message: "촬영된 사진 데이터가 비어 있어요." }, 400);
  }
  if (!hasSupportedImageMagicPrefix(cleanBase64)) {
    return jsonResponse({ error: "invalid_image", message: "지원하지 않는 사진 형식이에요. 다시 촬영해 주세요." }, 400);
  }

  const mimeType =
    parsedBody.mimeType === "image/png" || parsedBody.mimeType === "image/webp"
      ? parsedBody.mimeType
      : "image/jpeg";

  const ipRaw = request.headers.get("CF-Connecting-IP")?.trim() || "unknown-ip";
  const devHash = await sha256Hex(QUOTA_HASH_SALT + deviceId);
  const ipQuotaKey = `ip:${await sha256Hex(QUOTA_HASH_SALT + ipRaw)}`;
  const devQuotaKey = `dev:${devHash}`;
  const kstDate = kstDateString(Date.now());

  const consumed: ConsumedQuota[] = [];
  const ipQuota = await tryConsumeQuota(env.PILL_LIGHT_DB, ipQuotaKey, kstDate, DAILY_IP_SCAN_LIMIT);
  if (!ipQuota.allowed) {
    console.log(JSON.stringify({ event: "bag_parse_quota_exceeded", scope: "ip", store: ipQuota.store, kstDate }));
    return jsonResponse(
      {
        error: "daily_quota_exceeded",
        message: `오늘 무료 약봉투 스캔 한도(${DAILY_SCAN_LIMIT}회)를 모두 사용했어요.`,
      },
      429,
    );
  }
  consumed.push({ key: ipQuotaKey, store: ipQuota.store });

  const devQuota = await tryConsumeQuota(env.PILL_LIGHT_DB, devQuotaKey, kstDate, DAILY_SCAN_LIMIT);
  if (!devQuota.allowed) {
    ctx.waitUntil(rollbackQuota(env.PILL_LIGHT_DB, consumed, kstDate));
    console.log(JSON.stringify({ event: "bag_parse_quota_exceeded", scope: "device", store: devQuota.store, kstDate }));
    return jsonResponse(
      {
        error: "daily_quota_exceeded",
        message: `오늘 무료 약봉투 스캔 한도(${DAILY_SCAN_LIMIT}회)를 모두 사용했어요.`,
      },
      429,
    );
  }
  consumed.push({ key: devQuotaKey, store: devQuota.store });

  const shardSeed = devQuotaKey;
  const wantsStream = (request.headers.get("accept") ?? "").includes("application/x-ndjson");

  if (!wantsStream) {
    const outcome = await executeBagParsePipeline({
      request,
      env,
      ctx,
      startedAt,
      shardSeed,
      deviceIdHash: devHash,
      cleanBase64,
      mimeType,
      consumed,
      kstDate,
    });
    if (!outcome.ok) {
      return jsonResponse({ error: outcome.error, message: outcome.message }, outcome.status);
    }
    return jsonResponse(outcome.payload, 200);
  }

  const encoder = new TextEncoder();
  const { readable, writable } = new TransformStream<Uint8Array, Uint8Array>();
  const writer = writable.getWriter();
  const sendEvent = async (event: Record<string, unknown>): Promise<void> => {
    try {
      await writer.write(encoder.encode(`${JSON.stringify(event)}\n`));
    } catch {
      // Client disconnected mid-stream; ignore write failures
    }
  };

  ctx.waitUntil(
    (async () => {
      try {
        await sendEvent({ type: "status", stage: "initial" });
        const outcome = await executeBagParsePipeline({
          request,
          env,
          ctx,
          startedAt,
          shardSeed,
          deviceIdHash: devHash,
          cleanBase64,
          mimeType,
          consumed,
          kstDate,
          onStatus: async (stage) => {
            await sendEvent({ type: "status", stage });
          },
        });
        if (!outcome.ok) {
          await sendEvent({
            type: "error",
            status: outcome.status,
            error: outcome.error,
            message: outcome.message,
          });
          return;
        }
        await sendEvent({ type: "result", data: outcome.payload });
      } catch (err) {
        console.error(
          JSON.stringify({
            event: "bag_parse_stream_error",
            error: redactMfdsError(err instanceof Error ? err.message : String(err)),
          }),
        );
        await sendEvent({
          type: "error",
          status: 500,
          error: "internal_error",
          message: "약봉투를 분석하지 못했어요. 잠시 후 다시 촬영해 주세요.",
        });
      } finally {
        await writer.close().catch(() => {});
      }
    })(),
  );

  return new Response(readable, {
    status: 200,
    headers: {
      "Content-Type": "application/x-ndjson; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

async function executeBagParsePipeline(params: {
  request: Request;
  env: WorkerEnv;
  ctx: ExecutionContext;
  startedAt: number;
  shardSeed: string;
  deviceIdHash: string;
  cleanBase64: string;
  mimeType: string;
  consumed: ConsumedQuota[];
  kstDate: string;
  onStatus?: (stage: "deep_scan") => Promise<void>;
}): Promise<BagParsePipelineOutcome> {
  const {
    request,
    env,
    ctx,
    startedAt,
    shardSeed,
    deviceIdHash,
    cleanBase64,
    mimeType,
    consumed,
    kstDate,
    onStatus,
  } = params;
  const pass1StartedAt = Date.now();
  const routeOutcome = await extractWithGeoRouting(
    request,
    env,
    shardSeed,
    cleanBase64,
    mimeType,
    "fast",
    18_000,
  );
  const geminiPass1Ms = Date.now() - pass1StartedAt;
  let geminiPass2Ms = 0;
  let enrichMs = 0;
  if (!routeOutcome.extracted) {
    ctx.waitUntil(rollbackQuota(env.PILL_LIGHT_DB, consumed, kstDate));
    console.error(
      JSON.stringify({
        event: "bag_parse_gemini_failed",
        colo: routeOutcome.colo,
        usedProxy: routeOutcome.usedProxy,
        lastHttpStatus: routeOutcome.lastHttpStatus,
        geminiPass1Ms,
        latencyMs: Date.now() - startedAt,
      }),
    );
    return {
      ok: false,
      status: 503,
      error: "ai_unavailable",
      message: "지금 약봉투 분석 서버가 혼잡해요. 잠시 후 다시 촬영해 주세요.",
    };
  }

  let extracted = routeOutcome.extracted;
  let verification = verifyExtractedDrugs(extracted.result);
  let uniqueNames = verification.acceptedNames.slice(0, MAX_DRUGS_PER_BAG);
  let alreadyEscalated = false;
  let modelUsedLabel = extracted.model;

  // Escalation Trigger 1: 0 drugs detected on a valid pharmacy bag in fast pass -> retry once with accurate tier
  if (
    uniqueNames.length === 0 &&
    extracted.result.is_pharmacy_bag === true &&
    Date.now() - startedAt < 18_000
  ) {
    alreadyEscalated = true;
    await onStatus?.("deep_scan");
    const pass2Budget = Math.min(15_000, 30_000 - (Date.now() - startedAt));
    const pass2StartedAt = Date.now();
    const pass2Route = await extractWithGeoRouting(
      request,
      env,
      shardSeed,
      cleanBase64,
      mimeType,
      "accurate",
      pass2Budget,
    );
    geminiPass2Ms += Date.now() - pass2StartedAt;
    if (pass2Route.extracted) {
      const pass2Verification = verifyExtractedDrugs(pass2Route.extracted.result);
      const pass2Names = pass2Verification.acceptedNames.slice(0, MAX_DRUGS_PER_BAG);
      if (pass2Names.length > 0) {
        modelUsedLabel = `${extracted.model}->${pass2Route.extracted.model}`;
        extracted = pass2Route.extracted;
        verification = pass2Verification;
        uniqueNames = pass2Names;
        console.log(
          JSON.stringify({
            event: "bag_parse_escalated",
            trigger: "zero_drugs",
            modelUsed: modelUsedLabel,
            acceptedCount: uniqueNames.length,
          }),
        );
      }
    }
  }

  if (uniqueNames.length === 0) {
    console.log(
      JSON.stringify({
        event: "bag_parse_no_drugs",
        model: modelUsedLabel,
        isPharmacyBag: extracted.result.is_pharmacy_bag,
        visibleTextLen: (extracted.result.visible_text ?? "").length,
        geminiPass1Ms,
        geminiPass2Ms,
        rawCandidateCount: verification.rawCandidateCount,
        droppedCautionCount: verification.droppedCautionCount,
        droppedUngroundedCount: verification.droppedUngroundedCount,
        latencyMs: Date.now() - startedAt,
      }),
    );
    return {
      ok: false,
      status: 422,
      error: "no_drugs_detected",
      message: "약봉투에서 약 이름을 찾지 못했어요. 약 이름이 잘 보이게 다시 찍어주세요.",
    };
  }

  const typoBudget: TypoBudget = { remaining: 2, subrequestRemaining: 38 };
  const durReadyFlags = await loadDurReadyFlags(env.PILL_LIGHT_DB);
  const enrichPass1StartedAt = Date.now();
  let enrichedResults = await mapWithConcurrency(
    uniqueNames,
    3,
    (name) => resolveAndEnrichDrug(name, env, typoBudget, false, durReadyFlags, true),
  );
  enrichMs += Date.now() - enrichPass1StartedAt;

  // Escalation Trigger 2: >=1 unmatched ocr_* drug or dropped ungrounded candidate -> retry once with accurate tier, reusing matched Pass 1 results
  const pass1MatchedCount = enrichedResults.filter((r) => !r.drug.itemSeq.startsWith("ocr_")).length;
  const pass1UnmatchedCount = enrichedResults.length - pass1MatchedCount;
  if (
    (pass1UnmatchedCount > 0 ||
      (verification.droppedUngroundedCount > 0 && pass1MatchedCount < MAX_DRUGS_PER_BAG)) &&
    !alreadyEscalated &&
    Date.now() - startedAt < 18_000
  ) {
    alreadyEscalated = true;
    await onStatus?.("deep_scan");
    const unmatchedFocusNames = enrichedResults
      .map((r, idx) => (r.drug.itemSeq.startsWith("ocr_") ? (uniqueNames[idx] ?? "") : ""))
      .filter((name) => name.length > 0);
    const unmatchedCandidateHints: RetryCandidateHint[] = [];
    for (let idx = 0; idx < enrichedResults.length; idx += 1) {
      const r = enrichedResults[idx];
      const rawName = uniqueNames[idx] ?? "";
      if (r.drug.itemSeq.startsWith("ocr_") && rawName && r.ambiguousCandidates.length > 0) {
        unmatchedCandidateHints.push({ rawName, candidates: r.ambiguousCandidates });
      }
    }
    const escalationTrigger = pass1UnmatchedCount > 0 ? "unmatched_drug" : "dropped_ungrounded";
    const pass2Budget = Math.min(15_000, 30_000 - (Date.now() - startedAt));
    if (!consumeSubrequestBudget(typoBudget, 2)) {
      console.log(JSON.stringify({ event: "bag_parse_escalation_skipped", reason: "subrequest_budget" }));
    } else {
      const pass2StartedAt = Date.now();
      const pass2Route = await extractWithGeoRouting(
        request,
        env,
        shardSeed,
        cleanBase64,
        mimeType,
        "accurate",
        pass2Budget,
        unmatchedFocusNames,
        unmatchedCandidateHints,
      );
      geminiPass2Ms += Date.now() - pass2StartedAt;
      if (pass2Route.extracted) {
        const pass2Verification = verifyExtractedDrugs(pass2Route.extracted.result);
        const pass2Names = pass2Verification.acceptedNames.slice(0, MAX_DRUGS_PER_BAG);
        if (pass2Names.length > 0) {
          const matchedByStem = new Map<string, (typeof enrichedResults)[number]>();
          const failedByRawName = new Map<string, (typeof enrichedResults)[number]>();
          for (let i = 0; i < enrichedResults.length; i += 1) {
            const r = enrichedResults[i];
            const rawKey = (uniqueNames[i] ?? "").replace(/\s+/g, "").toUpperCase();
            if (r.drug.itemSeq.startsWith("ocr_")) {
              // Only cache permanent unmatched misses; transient MFDS failures or Pass 1 skipped lookups must retry in Pass 2.
              if (!r.hadMfdsFailure && !r.skippedLiveMfds && rawKey && !failedByRawName.has(rawKey)) failedByRawName.set(rawKey, r);
              continue;
            }
            const rawStem = extractCoreProductStem(uniqueNames[i] ?? "");
            const drugStem = extractCoreProductStem(r.drug.name);
            if (rawStem.length >= 2 && !matchedByStem.has(rawStem)) matchedByStem.set(rawStem, r);
            if (drugStem.length >= 2 && !matchedByStem.has(drugStem)) matchedByStem.set(drugStem, r);
          }

          const enrichPass2StartedAt = Date.now();
          const pass2Results = await mapWithConcurrency(
            pass2Names,
            3,
            async (name) => {
              const stem = extractCoreProductStem(name);
              const reused = stem.length >= 2 ? matchedByStem.get(stem) : undefined;
              if (reused) return reused;
              const rawKey = name.replace(/\s+/g, "").toUpperCase();
              const failedReused = rawKey ? failedByRawName.get(rawKey) : undefined;
              if (failedReused) return failedReused;
              return resolveAndEnrichDrug(name, env, typoBudget, false, durReadyFlags);
            },
          );
          enrichMs += Date.now() - enrichPass2StartedAt;

          const pass2MatchedCount = pass2Results.filter((r) => !r.drug.itemSeq.startsWith("ocr_")).length;
          const pass2UnmatchedCount = pass2Results.length - pass2MatchedCount;
          const improved =
            pass2MatchedCount > pass1MatchedCount ||
            (pass2MatchedCount === pass1MatchedCount && pass2UnmatchedCount < pass1UnmatchedCount);

          console.log(
            JSON.stringify({
              event: "bag_parse_escalated",
              trigger: escalationTrigger,
              adopted: improved,
              modelUsed: `${extracted.model}->${pass2Route.extracted.model}`,
              pass1MatchedCount,
              pass1UnmatchedCount,
              pass2MatchedCount,
              pass2UnmatchedCount,
            }),
          );

          if (improved) {
            modelUsedLabel = `${extracted.model}->${pass2Route.extracted.model}`;
            extracted = pass2Route.extracted;
            verification = pass2Verification;
            uniqueNames = pass2Names;
            enrichedResults = pass2Results;
          }
        }
      }
    }
  }

  const drugsToCache = enrichedResults.filter((r) => r.shouldCache).map((r) => r.drug);
  // Apply per-bag printed guidance only to the response (never overwrite shared D1 drug catalog)
  // Keep drugClass separate so pharmacy tips never erase MFDS drug classification (e.g. 정장제, 진경제)
  // Also deduplicate items that converged to the same itemSeq after typo recovery while merging guidance/dosage.
  const mergedBySeq = new Map<
    string,
    {
      drug: DrugSummaryDto;
      bagGuidance: string;
      dosage: { dailyCount?: number; totalDays?: number } | null;
      isNonPill: boolean;
    }
  >();
  for (let idx = 0; idx < enrichedResults.length; idx += 1) {
    const r = enrichedResults[idx];
    const rawName = uniqueNames[idx];
    const bagGuidance =
      rawName && Object.hasOwn(verification.acceptedGuidanceByName, rawName)
        ? verification.acceptedGuidanceByName[rawName]
        : "";
    const dosage =
      rawName && Object.hasOwn(verification.acceptedDosageByName, rawName)
        ? verification.acceptedDosageByName[rawName]
        : undefined;
    const seq = r.drug.itemSeq;
    const existing = mergedBySeq.get(seq);
    if (!existing) {
      mergedBySeq.set(seq, {
        drug: r.drug,
        bagGuidance,
        dosage: dosage ? { ...dosage } : null,
        isNonPill: Boolean(r.isNonPill),
      });
    } else {
      if (!existing.bagGuidance && bagGuidance) {
        existing.bagGuidance = bagGuidance;
      }
      if (dosage) {
        if (!existing.dosage) {
          existing.dosage = { ...dosage };
        } else {
          if (existing.dosage.dailyCount === undefined && dosage.dailyCount !== undefined) {
            existing.dosage.dailyCount = dosage.dailyCount;
          }
          if (existing.dosage.totalDays === undefined && dosage.totalDays !== undefined) {
            existing.dosage.totalDays = dosage.totalDays;
          }
        }
      }
      if (!r.isNonPill) {
        existing.isNonPill = false;
      }
    }
  }
  const mergedEntries = Array.from(mergedBySeq.values());
  const drugs = mergedEntries.map((entry) => {
    if (entry.bagGuidance) {
      const cleanGuidance = stripLeadingDrugClass(entry.bagGuidance, entry.drug.drugClass);
      return {
        ...entry.drug,
        oneLineEfficacy: cleanGuidance || entry.bagGuidance,
      };
    }
    return entry.drug;
  });
  const pairMap = new Map<string, ContraindicationPairDto>();

  const unmatchedEntries: UnmatchedDrugEntry[] = [];
  const ocrCorrections: OcrCorrectionEntry[] = [];
  for (let idx = 0; idx < enrichedResults.length; idx += 1) {
    const r = enrichedResults[idx];
    const rawName = (uniqueNames[idx] ?? r.drug.name).trim();
    if (!rawName) continue;
    if (r.typoCorrection && !isLikelyPiiOrNonDrugName(r.typoCorrection.rawName)) {
      ocrCorrections.push(r.typoCorrection);
    }
    const strippedQuery = stripDosageSuffix(rawName);
    if (r.drug.itemSeq.startsWith("ocr_") && !isLikelyPiiOrNonDrugName(rawName)) {
      unmatchedEntries.push({
        rawName,
        strippedQuery,
        reason: r.brandMismatchBlocked ? "brand_mismatch" : "mfds_no_match",
      });
    }
  }

  if (drugsToCache.length > 0) {
    runBackgroundD1Write(ctx, "upsert_drugs", () => upsertDrugsToD1(env.PILL_LIGHT_DB, drugsToCache));
  }
  if (unmatchedEntries.length > 0) {
    runBackgroundD1Write(ctx, "record_unmatched_drugs", () =>
      recordUnmatchedDrugsToD1(env.PILL_LIGHT_DB, unmatchedEntries),
    );
  }
  if (ocrCorrections.length > 0) {
    runBackgroundD1Write(ctx, "record_ocr_corrections", () =>
      recordOcrCorrectionsToD1(env.PILL_LIGHT_DB, ocrCorrections),
    );
  }

  const ingredientCodes = Array.from(
    new Set(drugs.flatMap((d) => splitDurIngredientCodes(d.ingredientCode))),
  );
  if (ingredientCodes.length > 0) {
    try {
      const cachedPairs = await fetchCachedContraindications(env.PILL_LIGHT_DB, ingredientCodes);
      for (const pair of cachedPairs) {
        const normalized = normalizePair(pair);
        const key = `${normalized.codeA}|${normalized.codeB}`;
        if (!pairMap.has(key)) pairMap.set(key, normalized);
      }
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "d1_read_skipped",
          op: "bag_parse_dur_rules",
          error: err instanceof Error ? err.message : String(err),
        }),
      );
    }
  }

  const fallbackDailyCount = clampInt(
    extracted.result.daily_count,
    MIN_DAILY_COUNT,
    MAX_DAILY_COUNT,
    DEFAULT_DAILY_COUNT,
  );
  const fallbackTotalDays = clampInt(
    extracted.result.total_days,
    MIN_TOTAL_DAYS,
    MAX_TOTAL_DAYS,
    DEFAULT_TOTAL_DAYS,
  );
  const drugDosages: ScannedDrugDosageDto[] = [];
  const dosageEntriesForRep: Array<{ dailyCount?: number; totalDays?: number; isNonPill: boolean }> = [];
  for (const entry of mergedEntries) {
    dosageEntriesForRep.push({
      dailyCount: entry.dosage?.dailyCount,
      totalDays: entry.dosage?.totalDays,
      isNonPill: entry.isNonPill,
    });
    if (entry.dosage && (entry.dosage.dailyCount !== undefined || entry.dosage.totalDays !== undefined)) {
      const dto: ScannedDrugDosageDto = { itemSeq: entry.drug.itemSeq };
      if (entry.dosage.dailyCount !== undefined) dto.dailyCount = entry.dosage.dailyCount;
      if (entry.dosage.totalDays !== undefined) dto.totalDays = entry.dosage.totalDays;
      drugDosages.push(dto);
    }
  }
  const { dailyCount, totalDays } = resolveRepresentativeBagDosage(
    dosageEntriesForRep,
    fallbackDailyCount,
    fallbackTotalDays,
  );
  const rawMealRelation = typeof extracted.result.meal_relation === "string"
    ? extracted.result.meal_relation
    : "";
  const mealRelation = (rawMealRelation || "식후 30분").trim().slice(0, 30);

  const latencyMs = Date.now() - startedAt;
  const mfdsMatchedCount = drugs.filter((d) => !d.itemSeq.startsWith("ocr_")).length;
  const unmatchedFallbackCount = drugs.length - mfdsMatchedCount;
  const mfdsBrandMismatchBlockedCount = enrichedResults.filter((r) => r.brandMismatchBlocked).length;
  const pillImageCount = drugs.filter((d) => Boolean(d.pillImageUrl)).length;
  const nonPillFormCount = mergedEntries.filter((entry) => entry.isNonPill).length;
  const mfdsTimeoutCount = enrichedResults.filter((r) => r.hadMfdsFailure).length;
  const diagnostics: ParseDiagnosticsDto = {
    modelUsed: modelUsedLabel,
    rawCandidateCount: verification.rawCandidateCount,
    acceptedCount: drugs.length,
    droppedCautionCount: verification.droppedCautionCount,
    droppedUngroundedCount: verification.droppedUngroundedCount,
    mfdsMatchedCount,
    unmatchedFallbackCount,
    mfdsBrandMismatchBlockedCount,
    pillImageCount,
    nonPillFormCount,
    mfdsTimeoutCount,
    latencyMs,
  };

  console.log(
    JSON.stringify({
      event: "bag_parse_classification",
      ...diagnostics,
      colo: routeOutcome.colo,
      usedProxy: routeOutcome.usedProxy,
      geminiPass1Ms,
      geminiPass2Ms,
      enrichMs,
      contraindicationCount: pairMap.size,
    }),
  );

  const correctionToken = await issueCorrectionToken(env.CORRECTION_SIGNING_SECRET, deviceIdHash, [
    ...drugs.map((d) => d.name),
    ...uniqueNames,
  ]);

  return {
    ok: true,
    payload: {
      drugs,
      dailyCount,
      totalDays,
      mealRelation,
      drugDosages,
      contraindicationPairs: Array.from(pairMap.values()),
      diagnostics,
      ...(correctionToken ? { correctionToken } : {}),
    },
  };
}
