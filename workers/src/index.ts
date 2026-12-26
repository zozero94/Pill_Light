/**
 * 약신호등 (PillLight) — Cloudflare Workers Free-Tier Edge Proxy
 *
 * - Keeps GEMINI_API_KEY and MFDS_SERVICE_KEY strictly in Workers Secrets.
 * - Enforces atomic dual daily scan quotas (IP + Device ID, salted SHA-256) in D1.
 * - Routes geo-restricted colos (e.g. HKG) through sharded US-West Durable Object.
 * - Uses Gemini Interactions REST API (store: false, temperature: 0) with 4-gate grounding.
 * - Enriches extracted drug names via DUR-verified D1 7-day cache + live MFDS OpenAPI.
 */

import { DurableObject } from "cloudflare:workers";
import {
  extractCoreProductStem,
  extractDosageNumbers,
  type GeminiExtractedPrescription,
  isLegacyBroadEfficacyGroup,
  isNonPillDosageForm,
  isSingleCharOcrTypoCandidate,
  isVerifiedProductNameMatch,
  LEGACY_BROAD_EFFICACY_GROUPS,
  normalizeDrugClassLabel,
  parsePrimaryMaterialName,
  sanitizeEfficacyGroup,
  stripDosageSuffix,
  stripLeadingDrugClass,
  summarizeEasyDrugEfficacy,
  verifyExtractedDrugs,
} from "./verifier";

type WorkerEnv = Env & {
  GEMINI_API_KEY: string;
  MFDS_SERVICE_KEY: string;
  GEMINI_PROXY?: DurableObjectNamespace<GeminiRegionProxy>;
};

export class GeminiRegionProxy extends DurableObject<WorkerEnv> {
  async extractBag(
    cleanBase64: string,
    mimeType: string,
  ): Promise<{ model: string; result: GeminiExtractedPrescription } | null> {
    const outcome = await extractPrescriptionWithGemini(this.env.GEMINI_API_KEY, cleanBase64, mimeType);
    return outcome.extracted;
  }
}

interface DrugSummaryDto {
  itemSeq: string;
  name: string;
  ingredientCode: string;
  ingredientName: string;
  efficacyGroup: string;
  drugClass: string;
  oneLineEfficacy: string;
  cautionTag: string | null;
  isExtendedRelease: boolean;
  pillImageUrl: string | null;
  catalogRevision: string | null;
}

interface ContraindicationPairDto {
  codeA: string;
  codeB: string;
  reason: string;
}

interface BagParseRequest {
  imageBase64?: unknown;
  mimeType?: unknown;
}

interface ParseDiagnosticsDto {
  modelUsed: string;
  rawCandidateCount: number;
  acceptedCount: number;
  droppedCautionCount: number;
  droppedUngroundedCount: number;
  mfdsMatchedCount: number;
  unmatchedFallbackCount: number;
  mfdsBrandMismatchBlockedCount: number;
  pillImageCount: number;
  nonPillFormCount: number;
  mfdsTimeoutCount: number;
  latencyMs: number;
}

interface MfdsFetchResult {
  items: Array<Record<string, unknown>>;
  failed: boolean;
}

interface DrugRow {
  item_seq: string;
  item_name: string;
  ingr_code: string | null;
  ingr_name: string | null;
  efficacy_group: string | null;
  one_line_efficacy: string | null;
  caution_tag: string | null;
  pill_image_url: string | null;
  is_extended_release: number;
  catalog_revision: string | null;
  updated_at: string;
}

interface DurRuleRow {
  ingr_code_a: string;
  ingr_code_b: string;
  reason: string;
}

interface UnmatchedDrugEntry {
  rawName: string;
  strippedQuery: string;
  reason: "mfds_no_match" | "brand_mismatch" | "missing_image";
}

const DAILY_SCAN_LIMIT = 30;
const DAILY_IP_SCAN_LIMIT = 45;
const DAILY_IP_SEARCH_UPSTREAM_LIMIT = 200;
const DAILY_IP_SEARCH_TOTAL_LIMIT = 1_000;
const DAILY_IP_ENRICH_LIMIT = 60;
const MAX_SMALL_JSON_CHARS = 4_096;
const QUOTA_HASH_SALT = "pill-light-quota-v1:";
const MAX_BODY_CHARS = 5_000_000;
const MAX_DRUGS_PER_BAG = 8;
const CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const DRUG_PRUNE_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const UNMATCHED_PRUNE_TTL_MS = 90 * 24 * 60 * 60 * 1000;
const GEMINI_TOTAL_BUDGET_MS = 20_000;
const GEMINI_PER_MODEL_TIMEOUT_MS = 9_500;
const DEFAULT_EFFICACY_FALLBACK = "처방약 (약봉투 복약안내 확인)";
const GEMINI_MODELS = [
  "gemini-3.5-flash-lite",
  "gemini-3.1-flash-lite",
  "gemini-helium",
  "gemini-flash-lite-latest",
] as const;
const GEO_RESTRICTED_COLOS = new Set(["HKG", "MFM", "SZX", "CAN", "PVG", "PEK"]);
const CHOSEONG_TABLE = [
  "ㄱ", "ㄲ", "ㄴ", "ㄷ", "ㄸ", "ㄹ", "ㅁ", "ㅂ", "ㅃ", "ㅅ",
  "ㅆ", "ㅇ", "ㅈ", "ㅉ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
];

export default {
  async fetch(request: Request, env: WorkerEnv, ctx: ExecutionContext): Promise<Response> {
    const startedAt = Date.now();
    const url = new URL(request.url);

    try {
      if (url.pathname === "/health" && request.method === "GET") {
        return jsonResponse({ ok: true, service: "pill-light-edge" }, 200);
      }

      if (url.pathname === "/v1/drugs/search" && request.method === "GET") {
        return await handleDrugSearch(request, url, env, ctx);
      }

      if (url.pathname === "/v1/drugs/enrich" && request.method === "POST") {
        return await handleDrugEnrich(request, env, ctx);
      }

      if (url.pathname === "/v1/bag/parse" && request.method === "POST") {
        return await handleBagParse(request, env, ctx, startedAt);
      }

      return jsonResponse({ error: "not_found" }, 404);
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "unhandled_error",
          path: url.pathname,
          method: request.method,
          error: err instanceof Error ? err.message : String(err),
          latencyMs: Date.now() - startedAt,
        }),
      );
      return jsonResponse(
        {
          error: "internal_error",
          message: "서버에서 요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.",
        },
        500,
      );
    }
  },

  async scheduled(_controller: ScheduledController, env: WorkerEnv, _ctx: ExecutionContext): Promise<void> {
    const quotaCutoff = kstDateString(Date.now() - 7 * 24 * 60 * 60 * 1000);
    const drugCutoff = new Date(Date.now() - DRUG_PRUNE_TTL_MS).toISOString();
    const unmatchedCutoff = new Date(Date.now() - UNMATCHED_PRUNE_TTL_MS).toISOString();
    const legacyValues = Array.from(LEGACY_BROAD_EFFICACY_GROUPS);
    const placeholders = legacyValues.map((_, i) => `?${i + 1}`).join(", ");

    const [, legacyCleanseRes, staleDrugsRes, staleUnmatchedRes] = await env.PILL_LIGHT_DB.batch([
      env.PILL_LIGHT_DB.prepare("DELETE FROM scan_quotas WHERE kst_date < ?1").bind(quotaCutoff),
      env.PILL_LIGHT_DB.prepare(
        `UPDATE drugs SET efficacy_group = '' WHERE efficacy_group IN (${placeholders})`,
      ).bind(...legacyValues),
      env.PILL_LIGHT_DB.prepare("DELETE FROM drugs WHERE updated_at < ?1").bind(drugCutoff),
      env.PILL_LIGHT_DB.prepare("DELETE FROM unmatched_drugs WHERE last_seen_at < ?1").bind(unmatchedCutoff),
    ]);

    console.log(
      JSON.stringify({
        event: "cron_db_cleansed",
        quotaCutoff,
        drugCutoff,
        unmatchedCutoff,
        legacyCleared: legacyCleanseRes.meta?.changes ?? 0,
        staleDrugsDeleted: staleDrugsRes.meta?.changes ?? 0,
        staleUnmatchedDeleted: staleUnmatchedRes.meta?.changes ?? 0,
      }),
    );
  },
} satisfies ExportedHandler<WorkerEnv>;

async function handleBagParse(
  request: Request,
  env: WorkerEnv,
  ctx: ExecutionContext,
  startedAt: number,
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
  const devRaw = request.headers.get("X-Device-Id")?.trim() || "";
  const hasValidDeviceId = /^[a-zA-Z0-9_-]{8,64}$/.test(devRaw);
  const ipQuotaKey = `ip:${await sha256Hex(QUOTA_HASH_SALT + ipRaw)}`;
  const devQuotaKey = hasValidDeviceId ? `dev:${await sha256Hex(QUOTA_HASH_SALT + devRaw)}` : null;
  const kstDate = kstDateString(Date.now());

  const consumedKeys: string[] = [];
  const ipAllowed = await tryConsumeQuota(env.PILL_LIGHT_DB, ipQuotaKey, kstDate, DAILY_IP_SCAN_LIMIT);
  if (!ipAllowed) {
    console.log(JSON.stringify({ event: "bag_parse_quota_exceeded", scope: "ip", kstDate }));
    return jsonResponse(
      {
        error: "daily_quota_exceeded",
        message: `오늘 무료 약봉투 스캔 한도(${DAILY_SCAN_LIMIT}회)를 모두 사용했어요.`,
      },
      429,
    );
  }
  consumedKeys.push(ipQuotaKey);

  if (devQuotaKey) {
    const devAllowed = await tryConsumeQuota(env.PILL_LIGHT_DB, devQuotaKey, kstDate, DAILY_SCAN_LIMIT);
    if (!devAllowed) {
      ctx.waitUntil(rollbackQuota(env.PILL_LIGHT_DB, [ipQuotaKey], kstDate));
      console.log(JSON.stringify({ event: "bag_parse_quota_exceeded", scope: "device", kstDate }));
      return jsonResponse(
        {
          error: "daily_quota_exceeded",
          message: `오늘 무료 약봉투 스캔 한도(${DAILY_SCAN_LIMIT}회)를 모두 사용했어요.`,
        },
        429,
      );
    }
    consumedKeys.push(devQuotaKey);
  }

  const shardSeed = devQuotaKey ?? ipQuotaKey;
  const routeOutcome = await extractWithGeoRouting(request, env, shardSeed, cleanBase64, mimeType);
  if (!routeOutcome.extracted) {
    ctx.waitUntil(rollbackQuota(env.PILL_LIGHT_DB, consumedKeys, kstDate));
    console.error(
      JSON.stringify({
        event: "bag_parse_gemini_failed",
        colo: routeOutcome.colo,
        usedProxy: routeOutcome.usedProxy,
        lastHttpStatus: routeOutcome.lastHttpStatus,
        latencyMs: Date.now() - startedAt,
      }),
    );
    return jsonResponse(
      {
        error: "ai_unavailable",
        message: "지금 약봉투 분석 서버가 혼잡해요. 잠시 후 다시 촬영해 주세요.",
      },
      503,
    );
  }

  const extracted = routeOutcome.extracted;
  const verification = verifyExtractedDrugs(extracted.result);
  const uniqueNames = verification.acceptedNames.slice(0, MAX_DRUGS_PER_BAG);

  if (uniqueNames.length === 0) {
    console.log(
      JSON.stringify({
        event: "bag_parse_no_drugs",
        model: extracted.model,
        rawCandidateCount: verification.rawCandidateCount,
        droppedCautionCount: verification.droppedCautionCount,
        droppedUngroundedCount: verification.droppedUngroundedCount,
        latencyMs: Date.now() - startedAt,
      }),
    );
    return jsonResponse(
      {
        error: "no_drugs_detected",
        message: "약봉투에서 약 이름을 찾지 못했어요. 약 이름이 잘 보이게 다시 찍어주세요.",
      },
      422,
    );
  }

  const typoState = { remaining: 2 };
  const enrichedResults = await mapWithConcurrency(
    uniqueNames,
    3,
    (name) => {
      const canRecoverTypo = typoState.remaining > 0;
      if (canRecoverTypo) typoState.remaining -= 1;
      return resolveAndEnrichDrug(name, env, canRecoverTypo);
    },
  );

  const drugsToCache = enrichedResults.filter((r) => r.shouldCache).map((r) => r.drug);
  // Apply per-bag printed guidance only to the response (never overwrite shared D1 drug catalog)
  // Keep drugClass separate so pharmacy tips never erase MFDS drug classification (e.g. 정장제, 진경제)
  const drugs = enrichedResults.map((r, idx) => {
    const rawName = uniqueNames[idx];
    const bagGuidance = rawName ? verification.acceptedGuidanceByName[rawName] : "";
    if (bagGuidance) {
      const cleanGuidance = stripLeadingDrugClass(bagGuidance, r.drug.drugClass);
      return {
        ...r.drug,
        oneLineEfficacy: cleanGuidance || bagGuidance,
      };
    }
    return r.drug;
  });
  const pairMap = new Map<string, ContraindicationPairDto>();
  const newPairsToCache: ContraindicationPairDto[] = [];

  for (const r of enrichedResults) {
    for (const pair of r.contraindications) {
      const normalized = normalizePair(pair);
      const key = `${normalized.codeA}|${normalized.codeB}`;
      if (!pairMap.has(key)) {
        pairMap.set(key, normalized);
        newPairsToCache.push(normalized);
      }
    }
  }

  const unmatchedEntries: UnmatchedDrugEntry[] = [];
  for (let idx = 0; idx < enrichedResults.length; idx += 1) {
    const r = enrichedResults[idx];
    const rawName = (uniqueNames[idx] ?? r.drug.name).trim();
    if (!rawName) continue;
    const strippedQuery = stripDosageSuffix(rawName);
    if (r.drug.itemSeq.startsWith("ocr_")) {
      unmatchedEntries.push({
        rawName,
        strippedQuery,
        reason: r.brandMismatchBlocked ? "brand_mismatch" : "mfds_no_match",
      });
    } else if (!r.isNonPill && !r.drug.pillImageUrl) {
      unmatchedEntries.push({
        rawName,
        strippedQuery,
        reason: "missing_image",
      });
    }
  }

  if (drugsToCache.length > 0 || newPairsToCache.length > 0 || unmatchedEntries.length > 0) {
    ctx.waitUntil(
      Promise.all([
        upsertDrugsToD1(env.PILL_LIGHT_DB, drugsToCache),
        upsertDurRulesToD1(env.PILL_LIGHT_DB, newPairsToCache),
        recordUnmatchedDrugsToD1(env.PILL_LIGHT_DB, unmatchedEntries),
      ]),
    );
  }

  const ingredientCodes = Array.from(
    new Set(drugs.map((d) => d.ingredientCode).filter((c) => hasVerifiedDurIngredient(c))),
  );
  if (ingredientCodes.length > 0) {
    const cachedPairs = await fetchCachedContraindications(env.PILL_LIGHT_DB, ingredientCodes);
    for (const pair of cachedPairs) {
      const normalized = normalizePair(pair);
      const key = `${normalized.codeA}|${normalized.codeB}`;
      if (!pairMap.has(key)) pairMap.set(key, normalized);
    }
  }

  const dailyCount = clampInt(extracted.result.daily_count, 1, 4, 3);
  const totalDays = clampInt(extracted.result.total_days, 1, 90, 3);
  const mealRelation = (extracted.result.meal_relation || "식후 30분").trim().slice(0, 30);

  const latencyMs = Date.now() - startedAt;
  const mfdsMatchedCount = drugs.filter((d) => !d.itemSeq.startsWith("ocr_")).length;
  const unmatchedFallbackCount = drugs.length - mfdsMatchedCount;
  const mfdsBrandMismatchBlockedCount = enrichedResults.filter((r) => r.brandMismatchBlocked).length;
  const pillImageCount = drugs.filter((d) => Boolean(d.pillImageUrl)).length;
  const nonPillFormCount = enrichedResults.filter((r) => r.isNonPill).length;
  const mfdsTimeoutCount = enrichedResults.filter((r) => r.hadMfdsFailure).length;
  const diagnostics: ParseDiagnosticsDto = {
    modelUsed: extracted.model,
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
      contraindicationCount: pairMap.size,
    }),
  );

  return jsonResponse(
    {
      drugs,
      dailyCount,
      totalDays,
      mealRelation,
      contraindicationPairs: Array.from(pairMap.values()),
      diagnostics,
    },
    200,
  );
}

async function handleDrugSearch(
  request: Request,
  url: URL,
  env: WorkerEnv,
  ctx: ExecutionContext,
): Promise<Response> {
  const q = (url.searchParams.get("q") ?? "").trim().slice(0, 40);
  if (!q) {
    return jsonResponse({ items: [] }, 200);
  }
  const ipRawForD1 = request.headers.get("CF-Connecting-IP")?.trim() || "unknown-ip";
  const kstDateForD1 = kstDateString(Date.now());
  const searchD1QuotaKey = `search_d1_ip:${await sha256Hex(QUOTA_HASH_SALT + ipRawForD1)}`;
  const d1Allowed = await tryConsumeQuota(
    env.PILL_LIGHT_DB,
    searchD1QuotaKey,
    kstDateForD1,
    DAILY_IP_SEARCH_TOTAL_LIMIT,
  );
  if (!d1Allowed) {
    console.log(JSON.stringify({ event: "drug_search_d1_quota_exceeded", kstDate: kstDateForD1 }));
    return jsonResponse({ error: "daily_quota_exceeded", items: [] }, 429);
  }

  const cleanedQ = stripDosageSuffix(q).slice(0, 40);
  const effectiveQ = cleanedQ.length >= 2 ? cleanedQ : q;
  const compactQ = effectiveQ.replace(/\s+/g, "");

  const escaped = escapeLikePattern(effectiveQ);
  const escapedCompact = escapeLikePattern(compactQ);
  const prefixRes = await env.PILL_LIGHT_DB.prepare(
    `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
            caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
     FROM drugs
     WHERE item_name LIKE ?1 ESCAPE '\\'
        OR choseong LIKE ?1 ESCAPE '\\'
        OR REPLACE(item_name, ' ', '') LIKE ?2 ESCAPE '\\'
        OR ingr_name LIKE ?1 ESCAPE '\\'
     ORDER BY
       CASE
         WHEN item_name LIKE ?1 ESCAPE '\\' OR REPLACE(item_name, ' ', '') LIKE ?2 ESCAPE '\\' THEN 0
         WHEN choseong LIKE ?1 ESCAPE '\\' THEN 1
         ELSE 2
       END,
       CASE
         WHEN ingr_code IS NOT NULL AND ingr_code NOT LIKE 'MFDS_%' AND ingr_code NOT LIKE 'OCR_%' THEN 0
         ELSE 1
       END,
       updated_at DESC,
       LENGTH(item_name) ASC
     LIMIT 20`,
  )
    .bind(`${escaped}%`, `${escapedCompact}%`)
    .all<DrugRow>();

  const rows: DrugRow[] = [...(prefixRes.results ?? [])];
  if (rows.length < 5 && effectiveQ.length >= 2) {
    const containsRes = await env.PILL_LIGHT_DB.prepare(
      `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
              caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
       FROM drugs
       WHERE item_name LIKE ?1 ESCAPE '\\'
          OR choseong LIKE ?1 ESCAPE '\\'
          OR REPLACE(item_name, ' ', '') LIKE ?2 ESCAPE '\\'
          OR ingr_name LIKE ?1 ESCAPE '\\'
       ORDER BY
         CASE
           WHEN ingr_code IS NOT NULL AND ingr_code NOT LIKE 'MFDS_%' AND ingr_code NOT LIKE 'OCR_%' THEN 0
           ELSE 1
         END,
         updated_at DESC,
         LENGTH(item_name) ASC
       LIMIT 20`,
    )
      .bind(`%${escaped}%`, `%${escapedCompact}%`)
      .all<DrugRow>();
    const seenRowSeq = new Set(rows.map((r) => r.item_seq));
    for (const r of containsRes.results ?? []) {
      if (!seenRowSeq.has(r.item_seq)) {
        seenRowSeq.add(r.item_seq);
        rows.push(r);
      }
    }
  }

  const items: DrugSummaryDto[] = rows.map(rowToDrugDto);
  const seenSeq = new Set(items.map((item) => item.itemSeq));

  // On-demand MFDS lookup (medicine + health functional foods) for full Hangul queries when D1 cache has few matches
  if (items.length < 10 && /[가-힣]{2,}/.test(effectiveQ) && env.MFDS_SERVICE_KEY) {
    const ipRaw = request.headers.get("CF-Connecting-IP")?.trim() || "unknown-ip";
    const searchQuotaKey = `search_ip:${await sha256Hex(QUOTA_HASH_SALT + ipRaw)}`;
    const kstDate = kstDateString(Date.now());
    const upstreamAllowed = await tryConsumeQuota(
      env.PILL_LIGHT_DB,
      searchQuotaKey,
      kstDate,
      DAILY_IP_SEARCH_UPSTREAM_LIMIT,
    );
    if (!upstreamAllowed) {
      console.log(JSON.stringify({ event: "drug_search_upstream_quota_exceeded", kstDate }));
    } else {
      const [mfdsPillItems, mfdsEasyDrugItems, mfdsDurItems, mfdsPermitItems, mfdsHealthFoodItems] =
        await Promise.all([
          searchMfdsPillsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8),
          searchMfdsEasyDrugsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8),
          searchMfdsDurDrugsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8),
          searchMfdsProductPermitByName(env.MFDS_SERVICE_KEY, effectiveQ, 8),
          searchMfdsHealthFoodsByName(env.MFDS_SERVICE_KEY, effectiveQ, 8),
        ]);
      const mergedMedicines = mergeDrugResultsByItemSeq([
        ...mfdsPillItems,
        ...mfdsEasyDrugItems,
        ...mfdsDurItems,
        ...mfdsPermitItems,
      ]);
      const combinedRemote: DrugSummaryDto[] = [];
      const maxLen = Math.max(mergedMedicines.length, mfdsHealthFoodItems.length);
      for (let i = 0; i < maxLen; i += 1) {
        if (i < mfdsHealthFoodItems.length) combinedRemote.push(mfdsHealthFoodItems[i]);
        if (i < mergedMedicines.length) combinedRemote.push(mergedMedicines[i]);
      }
      const toCache: DrugSummaryDto[] = [];
      for (const entry of combinedRemote) {
        if (!seenSeq.has(entry.itemSeq)) {
          seenSeq.add(entry.itemSeq);
          items.push(entry);
          toCache.push(entry);
        }
      }
      if (toCache.length > 0) {
        ctx.waitUntil(upsertDrugsToD1(env.PILL_LIGHT_DB, toCache));
      }
    }
  }

  return jsonResponse({ items: items.slice(0, 20) }, 200);
}

async function handleDrugEnrich(
  request: Request,
  env: WorkerEnv,
  ctx: ExecutionContext,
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
  const itemSeq = typeof body?.itemSeq === "string" ? body.itemSeq.trim().slice(0, 40) : "";
  const name = typeof body?.name === "string" ? body.name.trim().slice(0, 80) : "";
  if (!name || name.length < 2) {
    return jsonResponse({ error: "missing_name" }, 400);
  }

  // Fast path: verified fresh row in D1 -> 0 MFDS calls, 0 D1 writes
  if (itemSeq) {
    const cached = await env.PILL_LIGHT_DB.prepare(
      `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
              caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
       FROM drugs
       WHERE item_seq = ?1
       LIMIT 1`,
    )
      .bind(itemSeq)
      .first<DrugRow>();

    if (
      cached &&
      isCacheFresh(cached.updated_at) &&
      hasVerifiedDurIngredient(cached.ingr_code) &&
      !isLegacyBroadEfficacyGroup(cached.efficacy_group)
    ) {
      const dto = rowToDrugDto(cached);
      const cachedPairs = await fetchCachedContraindications(env.PILL_LIGHT_DB, [dto.ingredientCode]);
      return jsonResponse({ drug: dto, contraindicationPairs: cachedPairs }, 200);
    }
  }

  const ipRaw = request.headers.get("CF-Connecting-IP")?.trim() || "unknown-ip";
  const enrichQuotaKey = `enrich_ip:${await sha256Hex(QUOTA_HASH_SALT + ipRaw)}`;
  const kstDate = kstDateString(Date.now());
  const allowed = await tryConsumeQuota(
    env.PILL_LIGHT_DB,
    enrichQuotaKey,
    kstDate,
    DAILY_IP_ENRICH_LIMIT,
  );
  if (!allowed) {
    console.log(JSON.stringify({ event: "drug_enrich_quota_exceeded", kstDate }));
    return jsonResponse({ error: "daily_quota_exceeded" }, 429);
  }

  const enriched = await resolveAndEnrichDrug(name, env);
  if (enriched.shouldCache || enriched.contraindications.length > 0) {
    ctx.waitUntil(
      Promise.all([
        enriched.shouldCache ? upsertDrugsToD1(env.PILL_LIGHT_DB, [enriched.drug]) : Promise.resolve(),
        upsertDurRulesToD1(env.PILL_LIGHT_DB, enriched.contraindications),
      ]),
    );
  }

  const pairMap = new Map<string, ContraindicationPairDto>();
  for (const pair of enriched.contraindications) {
    const normalized = normalizePair(pair);
    pairMap.set(`${normalized.codeA}|${normalized.codeB}`, normalized);
  }
  if (hasVerifiedDurIngredient(enriched.drug.ingredientCode)) {
    const cachedPairs = await fetchCachedContraindications(env.PILL_LIGHT_DB, [
      enriched.drug.ingredientCode,
    ]);
    for (const pair of cachedPairs) {
      const normalized = normalizePair(pair);
      pairMap.set(`${normalized.codeA}|${normalized.codeB}`, normalized);
    }
  }

  return jsonResponse(
    {
      drug: enriched.drug,
      contraindicationPairs: Array.from(pairMap.values()),
    },
    200,
  );
}

async function tryConsumeQuota(
  db: D1Database,
  quotaKey: string,
  kstDate: string,
  limit: number,
): Promise<boolean> {
  const row = await db
    .prepare(
      `INSERT INTO scan_quotas (device_hash, kst_date, scan_count)
       VALUES (?1, ?2, 1)
       ON CONFLICT(device_hash, kst_date)
       DO UPDATE SET scan_count = scan_count + 1
       WHERE scan_quotas.scan_count < ?3
       RETURNING scan_count`,
    )
    .bind(quotaKey, kstDate, limit)
    .first<{ scan_count: number }>();

  return row != null;
}

async function rollbackQuota(
  db: D1Database,
  quotaKeys: string[],
  kstDate: string,
): Promise<void> {
  if (quotaKeys.length === 0) return;
  const statements = quotaKeys.map((key) =>
    db
      .prepare(
        `UPDATE scan_quotas
         SET scan_count = MAX(0, scan_count - 1)
         WHERE device_hash = ?1 AND kst_date = ?2`,
      )
      .bind(key, kstDate),
  );
  await db.batch(statements);
}

async function extractWithGeoRouting(
  request: Request,
  env: WorkerEnv,
  shardSeed: string,
  cleanBase64: string,
  mimeType: string,
): Promise<{
  extracted: { model: string; result: GeminiExtractedPrescription } | null;
  colo: string;
  usedProxy: boolean;
  lastHttpStatus: number;
}> {
  const colo = String((request.cf as { colo?: unknown } | undefined)?.colo ?? "").toUpperCase();

  const callUsWestProxy = async (): Promise<{ model: string; result: GeminiExtractedPrescription } | null> => {
    if (!env.GEMINI_PROXY) return null;
    try {
      const shardHex = shardSeed.slice(-1) || "0";
      const stub = env.GEMINI_PROXY.getByName(`wnam-${shardHex}`, {
        locationHint: "wnam",
        retry: { maxRetries: 0, timeoutMs: 24_000 },
      });
      return await stub.extractBag(cleanBase64, mimeType);
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "gemini_geo_proxy_error",
          colo,
          error: err instanceof Error ? err.message : String(err),
        }),
      );
      return null;
    }
  };

  if (GEO_RESTRICTED_COLOS.has(colo) && env.GEMINI_PROXY) {
    console.log(JSON.stringify({ event: "gemini_geo_proxy_routed", colo }));
    const proxied = await callUsWestProxy();
    return { extracted: proxied, colo, usedProxy: true, lastHttpStatus: proxied ? 200 : 503 };
  }

  const direct = await extractPrescriptionWithGemini(env.GEMINI_API_KEY, cleanBase64, mimeType);
  if (direct.extracted) {
    return { extracted: direct.extracted, colo, usedProxy: false, lastHttpStatus: 200 };
  }
  if (direct.isGeoBlocked && env.GEMINI_PROXY) {
    console.log(JSON.stringify({ event: "gemini_geo_proxy_fallback", colo }));
    const proxied = await callUsWestProxy();
    return { extracted: proxied, colo, usedProxy: true, lastHttpStatus: proxied ? 200 : 503 };
  }
  return { extracted: null, colo, usedProxy: false, lastHttpStatus: direct.lastHttpStatus };
}

async function extractPrescriptionWithGemini(
  apiKey: string,
  cleanBase64: string,
  mimeType: string,
): Promise<{
  extracted: { model: string; result: GeminiExtractedPrescription } | null;
  lastHttpStatus: number;
  isGeoBlocked: boolean;
}> {
  const systemInstruction =
    "당신은 한국 약봉투 OCR 검증기입니다. 사진에 실제로 인쇄된 글자만 읽고 절대 추측하거나 없는 상표명을 지어내지 마세요. " +
    "비슷하게 생긴 한글 초성(예: ㅍ/ㅋ, ㄹ/ㅌ, ㅁ/ㅂ, ㅅ/ㅈ)은 약품명 문맥과 글자 획을 자세히 확인해 정확히 전사하세요. " +
    "특히 복약 주의사항 문구(예: '타이레놀 등 타 진통제와 중복 복용 금지', '아스피린 복용 환자 주의')에 예시로 적힌 약이나 성분 설명은 조제 약품이 아니므로 반드시 CAUTION_NOTE 또는 INGREDIENT_DESC로 분류하세요. " +
    "사진에 성분명(예: 아세트아미노펜)만 적혀 있을 때 임의의 유명 상표명(예: 타이레놀)으로 바꾸지 마세요.";

  const prompt =
    "1) 이 사진이 실제로 글자가 읽히는 한국 약국 약봉투·처방전 사진인지 is_pharmacy_bag(boolean)로 판별하세요. 빈 이미지·흐린 사진·약봉투가 아닌 사진이면 반드시 false로 하고 drugs를 빈 배열로 반환하세요.\n" +
    "2) 사진에서 실제로 눈에 보이는 인쇄 글자만 추측 없이 visible_text에 그대로 전사하세요.\n" +
    "3) 조제된 의약품 목록을 drugs 배열에 추출하세요. 각 항목은 printed_name(용량 mg 포함, 수량 '1정/1캡슐' 제외), evidence_line(해당 약 이름이 적힌 visible_text의 원본 한 줄 그대로), bag_guidance(해당 약 옆이나 아래에 인쇄된 효능·복약안내 문구 그대로, 없으면 빈 문자열 \"\"), source_section(PRESCRIBED_LIST | CAUTION_NOTE | INGREDIENT_DESC | OTHER), is_uncertain(흐리거나 추측이 섞였으면 true)을 채우세요.\n" +
    "4) 1일 복용 횟수(daily_count, 1~4, 안 보이면 3), 총 투약 일수(total_days, 1~90, 안 보이면 3), 복용 시점(meal_relation, 안 보이면 '식후 30분')을 추출하세요.";

  const responseFormat = {
    type: "text",
    mime_type: "application/json",
    schema: {
      type: "object",
      properties: {
        is_pharmacy_bag: { type: "boolean" },
        visible_text: { type: "string" },
        drugs: {
          type: "array",
          items: {
            type: "object",
            properties: {
              printed_name: { type: "string" },
              evidence_line: { type: "string" },
              bag_guidance: { type: "string" },
              source_section: {
                type: "string",
                enum: ["PRESCRIBED_LIST", "CAUTION_NOTE", "INGREDIENT_DESC", "OTHER"],
              },
              is_uncertain: { type: "boolean" },
            },
            required: ["printed_name", "evidence_line", "bag_guidance", "source_section", "is_uncertain"],
          },
        },
        daily_count: { type: "integer" },
        total_days: { type: "integer" },
        meal_relation: { type: "string" },
      },
      required: ["is_pharmacy_bag", "visible_text", "drugs", "daily_count", "total_days", "meal_relation"],
    },
  };

  const deadlineAt = Date.now() + GEMINI_TOTAL_BUDGET_MS;
  let lastHttpStatus = 0;
  let isGeoBlocked = false;

  for (const model of GEMINI_MODELS) {
    const remainingMs = deadlineAt - Date.now();
    if (remainingMs < 3_000) break;
    const timeoutMs = Math.min(GEMINI_PER_MODEL_TIMEOUT_MS, remainingMs);

    try {
      const body = JSON.stringify({
        model,
        store: false,
        system_instruction: systemInstruction,
        generation_config: {
          temperature: 0,
        },
        input: [
          { type: "text", text: prompt },
          { type: "image", data: cleanBase64, mime_type: mimeType },
        ],
        response_format: responseFormat,
      });

      const resp = await fetch("https://generativelanguage.googleapis.com/v1/interactions", {
        method: "POST",
        headers: {
          "x-goog-api-key": apiKey,
          "Content-Type": "application/json",
          "Api-Revision": "2026-05-20",
        },
        body,
        signal: AbortSignal.timeout(timeoutMs),
      });

      if (!resp.ok) {
        lastHttpStatus = resp.status;
        const errBody = await resp.text().catch(() => "");
        isGeoBlocked =
          resp.status === 400 && /location is not supported|FAILED_PRECONDITION/i.test(errBody);
        console.error(
          JSON.stringify({
            event: "gemini_http_error",
            model,
            status: resp.status,
            isGeoBlocked,
          }),
        );
        if (resp.status === 429 || resp.status >= 500) {
          continue;
        }
        return { extracted: null, lastHttpStatus, isGeoBlocked };
      }

      const payload = (await resp.json()) as {
        steps?: Array<{ type?: string; content?: Array<{ type?: string; text?: string }> }>;
      };
      const textParts: string[] = [];
      for (const step of payload.steps ?? []) {
        if (step.type === "model_output") {
          for (const part of step.content ?? []) {
            if (part.type === "text" && part.text) {
              textParts.push(part.text);
            }
          }
        }
      }
      const rawJson = textParts.join("").trim();
      if (!rawJson) continue;
      const parsedRaw: unknown = JSON.parse(rawJson);
      if (!parsedRaw || typeof parsedRaw !== "object" || Array.isArray(parsedRaw)) continue;
      return {
        extracted: { model, result: parsedRaw as GeminiExtractedPrescription },
        lastHttpStatus: 200,
        isGeoBlocked: false,
      };
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "gemini_fetch_error",
          model,
          error: err instanceof Error ? err.message : String(err),
        }),
      );
    }
  }
  return { extracted: null, lastHttpStatus, isGeoBlocked };
}

function findVerifiedMfdsItem(
  res: PromiseSettledResult<MfdsFetchResult>,
  rawName: string,
): Record<string, unknown> | undefined {
  const candidates = allOf(res).filter((item) =>
    isVerifiedProductNameMatch(rawName, str(item.ITEM_NAME)),
  );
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

function isMfdsFailed(res: PromiseSettledResult<MfdsFetchResult>): boolean {
  return res.status === "rejected" || res.value.failed;
}

function hasVerifiedDurIngredient(ingrCode: string | null | undefined): boolean {
  return Boolean(ingrCode && !ingrCode.startsWith("MFDS_") && !ingrCode.startsWith("OCR_"));
}

async function mapWithConcurrency<T, R>(
  items: T[],
  limit: number,
  fn: (item: T) => Promise<R>,
): Promise<R[]> {
  const results = new Array<R>(items.length);
  let nextIndex = 0;
  const workerCount = Math.min(Math.max(1, limit), items.length);
  await Promise.all(
    Array.from({ length: workerCount }, async () => {
      while (nextIndex < items.length) {
        const current = nextIndex++;
        results[current] = await fn(items[current]);
      }
    }),
  );
  return results;
}

async function resolveAndEnrichDrug(
  rawName: string,
  env: WorkerEnv,
  allowTypoRecovery: boolean = true,
): Promise<{
  drug: DrugSummaryDto;
  contraindications: ContraindicationPairDto[];
  brandMismatchBlocked: boolean;
  shouldCache: boolean;
  hadMfdsFailure: boolean;
  isNonPill: boolean;
}> {
  const baseQuery = stripDosageSuffix(rawName);
  const escapedBase = escapeLikePattern(baseQuery);
  const cached = await env.PILL_LIGHT_DB.prepare(
    `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
            caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
     FROM drugs
     WHERE item_name = ?1 OR item_name LIKE ?2 ESCAPE '\\'
     ORDER BY CASE WHEN item_name = ?1 THEN 0 ELSE 1 END, updated_at DESC
     LIMIT 1`,
  )
    .bind(rawName, `${escapedBase}%`)
    .first<DrugRow>();

  // Only treat cached row as a DUR-complete hit if it has a real MFDS ingredient code and clean efficacy group
  if (
    cached &&
    isCacheFresh(cached.updated_at) &&
    hasVerifiedDurIngredient(cached.ingr_code) &&
    !isLegacyBroadEfficacyGroup(cached.efficacy_group) &&
    isVerifiedProductNameMatch(rawName, cached.item_name)
  ) {
    return {
      drug: rowToDrugDto(cached),
      contraindications: [],
      brandMismatchBlocked: false,
      shouldCache: false,
      hadMfdsFailure: false,
      isNonPill: isNonPillDosageForm(cached.item_name),
    };
  }

  if (!env.MFDS_SERVICE_KEY) {
    return {
      drug: buildFallbackDrug(rawName),
      contraindications: [],
      brandMismatchBlocked: false,
      shouldCache: false,
      hadMfdsFailure: false,
      isNonPill: isNonPillDosageForm(rawName),
    };
  }

  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const queryTerm = encodeURIComponent(baseQuery);

  // 5 endpoints per drug (bounded to 3 drugs at a time = max 15 concurrent MFDS calls)
  const [pillRes, durPrdRes, tabooRes, efcyRes, permitRes] = await Promise.allSettled([
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&item_name=${queryTerm}&type=json`,
      6500,
      "pill_id",
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getDurPrdlstInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&itemName=${queryTerm}&type=json`,
      6500,
      "dur_prdlst",
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getUsjntTabooInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=20&itemName=${queryTerm}&type=json`,
      6500,
      "dur_taboo",
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&itemName=${queryTerm}&type=json`,
      6500,
      "dur_efcy",
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&pageNo=1&numOfRows=5&item_name=${queryTerm}&type=json`,
      6500,
      "permit_id",
    ),
  ]);

  const pillFetchFailed = isMfdsFailed(pillRes);
  const hadMfdsFailure =
    pillFetchFailed ||
    isMfdsFailed(durPrdRes) ||
    isMfdsFailed(tabooRes) ||
    isMfdsFailed(efcyRes) ||
    isMfdsFailed(permitRes);

  const activePermitItems = allOf(permitRes).filter((item) => {
    const cancelDate = str(item.CANCEL_DATE);
    const cancelName = str(item.CANCEL_NAME);
    return !cancelDate && (!cancelName || cancelName === "정상");
  });
  const activePermitRes: PromiseSettledResult<MfdsFetchResult> = {
    status: "fulfilled",
    value: { items: activePermitItems, failed: isMfdsFailed(permitRes) },
  };

  const pillItem = findVerifiedMfdsItem(pillRes, rawName);
  const durPrdItem = findVerifiedMfdsItem(durPrdRes, rawName);
  const tabooItems = allOf(tabooRes).filter((item) => isVerifiedProductNameMatch(rawName, str(item.ITEM_NAME)));
  const tabooFirst = tabooItems[0];
  const efcyItem = findVerifiedMfdsItem(efcyRes, rawName);
  const permitItem = findVerifiedMfdsItem(activePermitRes, rawName);

  const itemSeq =
    str(pillItem?.ITEM_SEQ) ||
    str(durPrdItem?.ITEM_SEQ) ||
    str(tabooFirst?.ITEM_SEQ) ||
    str(efcyItem?.ITEM_SEQ) ||
    str(permitItem?.ITEM_SEQ);

  if (!itemSeq) {
    if (allowTypoRecovery && !hadMfdsFailure && extractCoreProductStem(rawName).length >= 3) {
      const recoveredName = await tryRecoverSingleCharOcrTypo(rawName, env, svcKey);
      if (recoveredName) {
        console.log(
          JSON.stringify({
            event: "mfds_typo_recovered",
            rawLen: rawName.length,
            recoveredLen: recoveredName.length,
          }),
        );
        return resolveAndEnrichDrug(recoveredName, env, false);
      }
    }
    const hadUnverifiedCandidates =
      allOf(pillRes).length > 0 || allOf(durPrdRes).length > 0 || activePermitItems.length > 0;
    return {
      drug: buildFallbackDrug(rawName),
      contraindications: [],
      brandMismatchBlocked: hadUnverifiedCandidates,
      shouldCache: false,
      hadMfdsFailure,
      isNonPill: isNonPillDosageForm(rawName),
    };
  }

  const itemName =
    str(pillItem?.ITEM_NAME) ||
    str(durPrdItem?.ITEM_NAME) ||
    str(tabooFirst?.ITEM_NAME) ||
    str(permitItem?.ITEM_NAME) ||
    rawName;

  const ingrCode =
    str(tabooFirst?.INGR_CODE) ||
    str(efcyItem?.INGR_CODE) ||
    `MFDS_${itemSeq}`;

  const permitIngr = str(permitItem?.ITEM_INGR_NAME)
    .split("/")
    .map((s) => s.trim())
    .filter(Boolean)
    .slice(0, 2)
    .join("·");

  const ingrName =
    str(tabooFirst?.INGR_KOR_NAME) ||
    str(efcyItem?.INGR_NAME) ||
    parsePrimaryMaterialName(str(durPrdItem?.MATERIAL_NAME)) ||
    permitIngr ||
    baseQuery;

  const efficacyGroup =
    str(efcyItem?.SERS_NAME) ||
    str(efcyItem?.GROUP_NAME) ||
    "";

  const permitType = str(permitItem?.PRDUCT_TYPE).replace(/^\[\d+\]\s*/, "");
  const drugClass = normalizeDrugClassLabel(
    str(pillItem?.CLASS_NAME) ||
      permitType ||
      str(efcyItem?.SERS_NAME) ||
      str(efcyItem?.EFFECT_NAME),
  );
  const oneLineEfficacy = drugClass || DEFAULT_EFFICACY_FALLBACK;

  const formName = str(pillItem?.FORM_CODE_NAME) || str(durPrdItem?.FORM_CODE_NAME);
  const isExtendedRelease = itemName.includes("서방") || formName.includes("서방");
  const isNonPill = isNonPillDosageForm(itemName, formName);

  const cautionTag = isExtendedRelease ? "쪼개 먹기 금지" : null;
  const pillImageUrl = str(pillItem?.ITEM_IMAGE) || str(permitItem?.BIG_PRDT_IMG_URL) || null;
  const catalogRevision =
    str(pillItem?.CHANGE_DATE) ||
    str(durPrdItem?.CHANGE_DATE) ||
    str(permitItem?.ITEM_PERMIT_DATE) ||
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

  const contraindications: ContraindicationPairDto[] = [];
  for (const row of tabooItems) {
    const codeA = str(row.INGR_CODE);
    const codeB = str(row.MIXTURE_INGR_CODE);
    const reason = str(row.PROHBT_CONTENT) || "병용금기 조합으로 함께 복용하면 안 돼요";
    if (codeA && codeB && codeA !== codeB) {
      contraindications.push({ codeA, codeB, reason });
    }
  }

  return {
    drug,
    contraindications,
    brandMismatchBlocked: false,
    shouldCache: !pillFetchFailed && !isMfdsFailed(efcyRes),
    hadMfdsFailure,
    isNonPill,
  };
}

async function tryRecoverSingleCharOcrTypo(
  rawName: string,
  env: WorkerEnv,
  svcKey: string,
): Promise<string | null> {
  const scannedStem = extractCoreProductStem(rawName);
  if (scannedStem.length < 3) return null;
  const prefix2 = scannedStem.slice(0, 2);
  const prefix3 = scannedStem.length >= 4 ? scannedStem.slice(0, 3) : "";
  const parenIngrMatch = /\(([^()]{3,})\)/.exec(rawName);
  const parenIngr = parenIngrMatch ? parenIngrMatch[1].trim() : "";

  const candidatesByStem = new Map<string, string>();
  const registerCandidate = (candName: string): void => {
    if (!candName || !isSingleCharOcrTypoCandidate(rawName, candName)) return;
    const stem = extractCoreProductStem(candName);
    if (!candidatesByStem.has(stem)) {
      candidatesByStem.set(stem, candName);
    }
  };

  // 1) Fast local D1 lookup by 2-char prefix first — return early if unique match found (0 MFDS subrequests)
  try {
    const escapedPrefix = escapeLikePattern(prefix2);
    const d1Res = await env.PILL_LIGHT_DB.prepare(
      `SELECT item_name FROM drugs WHERE item_name LIKE ?1 ESCAPE '\\' LIMIT 30`,
    )
      .bind(`${escapedPrefix}%`)
      .all<{ item_name: string }>();
    for (const row of d1Res.results ?? []) {
      registerCandidate(row.item_name);
    }
    if (candidatesByStem.size === 1) {
      return Array.from(candidatesByStem.values())[0] ?? null;
    }
  } catch {
    // Best-effort D1 pre-check
  }

  // 2) Parallel MFDS permit lookup with expanded numOfRows=50 (3-char + 2-char + optional ingredient)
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

async function searchMfdsPillsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<DrugSummaryDto[]> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03` +
    `?serviceKey=${svcKey}&pageNo=1&numOfRows=${limit}&item_name=${encodeURIComponent(query)}&type=json`;
  const { items } = await fetchMfdsItems(url, 5000, "pill_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName) continue;
    const formName = str(item.FORM_CODE_NAME);
    const isExtendedRelease = itemName.includes("서방") || formName.includes("서방");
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
  return out;
}

async function searchMfdsEasyDrugsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<DrugSummaryDto[]> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/DrbEasyDrugInfoService/getDrbEasyDrugList` +
    `?serviceKey=${svcKey}&itemName=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items } = await fetchMfdsItems(url, 5000, "easy_drug_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const itemSeq = str(item.itemSeq) || str(item.ITEM_SEQ);
    const itemName = str(item.itemName) || str(item.ITEM_NAME);
    if (!itemSeq || !itemName) continue;
    const isExtendedRelease = itemName.includes("서방");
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
  return out;
}

async function searchMfdsDurDrugsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<DrugSummaryDto[]> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getDurPrdlstInfoList03` +
    `?serviceKey=${svcKey}&itemName=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items } = await fetchMfdsItems(url, 5000, "dur_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName) continue;
    const formName = str(item.FORM_CODE_NAME);
    const isExtendedRelease = itemName.includes("서방") || formName.includes("서방");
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
  return out;
}

async function searchMfdsProductPermitByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<DrugSummaryDto[]> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08` +
    `?serviceKey=${svcKey}&item_name=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items } = await fetchMfdsItems(url, 5000, "permit_search");
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const cancelDate = str(item.CANCEL_DATE);
    const cancelName = str(item.CANCEL_NAME);
    if (cancelDate || (cancelName && cancelName !== "정상")) continue;
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName) continue;
    const isExtendedRelease = itemName.includes("서방");
    const rawIngr = str(item.ITEM_INGR_NAME)
      .split("/")
      .map((s) => s.trim())
      .filter(Boolean)
      .slice(0, 2)
      .join("·");
    const prductType = normalizeDrugClassLabel(str(item.PRDUCT_TYPE));
    const spclty = str(item.SPCLTY_PBLC);
    out.push({
      itemSeq,
      name: itemName,
      ingredientCode: `MFDS_${itemSeq}`,
      ingredientName: rawIngr || stripDosageSuffix(itemName),
      efficacyGroup: "",
      drugClass: prductType,
      oneLineEfficacy: prductType || spclty || "식약처 등록 의약품",
      cautionTag: isExtendedRelease ? "쪼개 먹기 금지" : null,
      isExtendedRelease,
      pillImageUrl: str(item.BIG_PRDT_IMG_URL) || null,
      catalogRevision: str(item.ITEM_PERMIT_DATE) || null,
    });
  }
  return out;
}

function mergeDrugResultsByItemSeq(candidates: DrugSummaryDto[]): DrugSummaryDto[] {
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

async function searchMfdsHealthFoodsByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<DrugSummaryDto[]> {
  const svcKey = encodeServiceKey(serviceKey);
  const url =
    `https://apis.data.go.kr/1471000/HtfsInfoService03/getHtfsList01` +
    `?serviceKey=${svcKey}&Prduct=${encodeURIComponent(query)}&pageNo=1&numOfRows=${limit}&type=json`;
  const { items } = await fetchMfdsItems(url, 5000, "htfs_search");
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
  return out;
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
    const data = (await resp.json()) as {
      body?: {
        items?:
          | Array<Record<string, unknown>>
          | { item?: Array<Record<string, unknown>> | Record<string, unknown> | null }
          | Record<string, unknown>
          | null;
      };
    };
    const rawItems = data?.body?.items;
    const normalizeItem = (entry: Record<string, unknown>): Record<string, unknown> => {
      const nested = entry.item;
      if (nested && typeof nested === "object" && !Array.isArray(nested)) {
        return nested as Record<string, unknown>;
      }
      return entry;
    };
    if (Array.isArray(rawItems)) {
      return { items: rawItems.map(normalizeItem), failed: false };
    }
    if (rawItems && typeof rawItems === "object") {
      const nested = (rawItems as { item?: unknown }).item;
      if (Array.isArray(nested)) {
        return { items: (nested as Array<Record<string, unknown>>).map(normalizeItem), failed: false };
      }
      if (nested && typeof nested === "object") {
        return { items: [nested as Record<string, unknown>], failed: false };
      }
      return { items: [rawItems as Record<string, unknown>], failed: false };
    }
    return { items: [], failed: false };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "mfds_fetch_error",
        endpoint: endpointTag,
        error: err instanceof Error ? err.message : String(err),
      }),
    );
    return { items: [], failed: true };
  }
}

async function upsertDrugsToD1(db: D1Database, drugs: DrugSummaryDto[]): Promise<void> {
  if (drugs.length === 0) return;
  const nowIso = new Date().toISOString();
  const statements = drugs.map((drug) =>
    db
      .prepare(
        `INSERT INTO drugs (
           item_seq, item_name, choseong, ingr_code, ingr_name, efficacy_group,
           one_line_efficacy, caution_tag, pill_image_url, is_extended_release,
           catalog_revision, updated_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
         ON CONFLICT(item_seq) DO UPDATE SET
           item_name = excluded.item_name,
           choseong = excluded.choseong,
           ingr_code = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
             THEN excluded.ingr_code
             ELSE COALESCE(drugs.ingr_code, excluded.ingr_code)
           END,
           ingr_name = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
             THEN excluded.ingr_name
             ELSE COALESCE(drugs.ingr_name, excluded.ingr_name)
           END,
           efficacy_group = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
             THEN excluded.efficacy_group
             ELSE COALESCE(NULLIF(drugs.efficacy_group, ''), excluded.efficacy_group)
           END,
           one_line_efficacy = CASE
             WHEN excluded.one_line_efficacy IS NOT NULL
                  AND excluded.one_line_efficacy != ''
                  AND excluded.one_line_efficacy NOT IN ('식약처 등록 의약품', '처방약 (약봉투 복약안내 확인)')
             THEN excluded.one_line_efficacy
             ELSE COALESCE(NULLIF(drugs.one_line_efficacy, ''), excluded.one_line_efficacy)
           END,
           caution_tag = COALESCE(excluded.caution_tag, drugs.caution_tag),
           pill_image_url = COALESCE(excluded.pill_image_url, drugs.pill_image_url),
           is_extended_release = MAX(drugs.is_extended_release, excluded.is_extended_release),
           catalog_revision = COALESCE(excluded.catalog_revision, drugs.catalog_revision),
           updated_at = excluded.updated_at`,
      )
      .bind(
        drug.itemSeq,
        drug.name,
        extractChoseong(drug.name),
        drug.ingredientCode,
        drug.ingredientName,
        drug.efficacyGroup,
        drug.oneLineEfficacy,
        drug.cautionTag,
        drug.pillImageUrl,
        drug.isExtendedRelease ? 1 : 0,
        drug.catalogRevision,
        nowIso,
      ),
  );
  await db.batch(statements);
}

async function upsertDurRulesToD1(
  db: D1Database,
  pairs: ContraindicationPairDto[],
): Promise<void> {
  if (pairs.length === 0) return;
  const statements = pairs.slice(0, 40).map((rawPair) => {
    const pair = normalizePair(rawPair);
    return db
      .prepare(
        `INSERT INTO dur_rules (ingr_code_a, ingr_code_b, rule_type, severity, reason)
         VALUES (?1, ?2, 'CONTRAINDICATION', 'DANGER', ?3)
         ON CONFLICT(ingr_code_a, ingr_code_b, rule_type) DO UPDATE SET
           reason = excluded.reason`,
      )
      .bind(pair.codeA, pair.codeB, pair.reason);
  });
  await db.batch(statements);
}

async function recordUnmatchedDrugsToD1(
  db: D1Database,
  entries: UnmatchedDrugEntry[],
): Promise<void> {
  if (entries.length === 0) return;
  const nowIso = new Date().toISOString();
  const statements = entries.slice(0, 16).map((entry) =>
    db
      .prepare(
        `INSERT INTO unmatched_drugs (raw_name, stripped_query, reason, miss_count, last_seen_at)
         VALUES (?1, ?2, ?3, 1, ?4)
         ON CONFLICT(raw_name, reason) DO UPDATE SET
           stripped_query = excluded.stripped_query,
           miss_count = unmatched_drugs.miss_count + 1,
           last_seen_at = excluded.last_seen_at`,
      )
      .bind(entry.rawName.slice(0, 80), entry.strippedQuery.slice(0, 80), entry.reason, nowIso),
  );
  await db.batch(statements);
}

async function fetchCachedContraindications(
  db: D1Database,
  ingredientCodes: string[],
): Promise<ContraindicationPairDto[]> {
  if (ingredientCodes.length === 0) return [];
  const placeholders = ingredientCodes.map((_, idx) => `?${idx + 1}`).join(", ");
  const { results } = await db
    .prepare(
      `SELECT ingr_code_a, ingr_code_b, reason
       FROM dur_rules
       WHERE rule_type = 'CONTRAINDICATION'
         AND (ingr_code_a IN (${placeholders}) OR ingr_code_b IN (${placeholders}))
       LIMIT 100`,
    )
    .bind(...ingredientCodes)
    .all<DurRuleRow>();
  return (results ?? []).map((r) => ({
    codeA: r.ingr_code_a,
    codeB: r.ingr_code_b,
    reason: r.reason,
  }));
}

function normalizePair(pair: ContraindicationPairDto): ContraindicationPairDto {
  return pair.codeA <= pair.codeB
    ? pair
    : { codeA: pair.codeB, codeB: pair.codeA, reason: pair.reason };
}

function hasSupportedImageMagicPrefix(base64: string): boolean {
  return base64.startsWith("/9j/") || base64.startsWith("iVBOR") || base64.startsWith("UklGR");
}

function escapeLikePattern(raw: string): string {
  return raw.replace(/[\\%_]/g, "\\$&");
}

function buildFallbackDrug(rawName: string): DrugSummaryDto {
  const normalized = rawName.replace(/\s+/g, "").toUpperCase();
  const shortHash = Array.from(normalized).reduce((acc, ch) => (acc * 31 + ch.charCodeAt(0)) >>> 0, 7);
  return {
    itemSeq: `ocr_${shortHash.toString(16)}`,
    name: rawName,
    ingredientCode: `OCR_${shortHash.toString(16)}`,
    ingredientName: stripDosageSuffix(rawName),
    efficacyGroup: "",
    drugClass: "",
    oneLineEfficacy: DEFAULT_EFFICACY_FALLBACK,
    cautionTag: rawName.includes("서방") ? "쪼개 먹기 금지" : null,
    isExtendedRelease: rawName.includes("서방"),
    pillImageUrl: null,
    catalogRevision: null,
  };
}

function rowToDrugDto(row: DrugRow): DrugSummaryDto {
  const effGroup = sanitizeEfficacyGroup(row.efficacy_group);
  const derivedClass =
    effGroup === "영양제"
      ? "영양제"
      : normalizeDrugClassLabel(row.one_line_efficacy || "");
  return {
    itemSeq: row.item_seq,
    name: row.item_name,
    ingredientCode: row.ingr_code || `MFDS_${row.item_seq}`,
    ingredientName: row.ingr_name || row.item_name,
    efficacyGroup: effGroup,
    drugClass: derivedClass,
    oneLineEfficacy: row.one_line_efficacy || DEFAULT_EFFICACY_FALLBACK,
    cautionTag: row.caution_tag,
    isExtendedRelease: row.is_extended_release === 1,
    pillImageUrl: row.pill_image_url,
    catalogRevision: row.catalog_revision,
  };
}

function extractChoseong(text: string): string {
  let out = "";
  for (const ch of text) {
    const code = ch.charCodeAt(0);
    if (code >= 0xac00 && code <= 0xd7a3) {
      const idx = Math.floor((code - 0xac00) / 588);
      out += CHOSEONG_TABLE[idx] ?? ch;
    } else {
      out += ch;
    }
  }
  return out;
}

function encodeServiceKey(raw: string): string {
  return raw.includes("%") ? raw : encodeURIComponent(raw);
}

function isCacheFresh(updatedAt: string): boolean {
  const ts = Date.parse(updatedAt);
  if (Number.isNaN(ts)) return false;
  return Date.now() - ts < CACHE_TTL_MS;
}

function kstDateString(epochMs: number): string {
  const kst = new Date(epochMs + 9 * 60 * 60 * 1000);
  return kst.toISOString().slice(0, 10);
}

async function sha256Hex(input: string): Promise<string> {
  const data = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function clampInt(value: unknown, min: number, max: number, fallback: number): number {
  const n = typeof value === "number" && Number.isFinite(value) ? Math.round(value) : fallback;
  return Math.max(min, Math.min(max, n));
}

function allOf(
  res: PromiseSettledResult<MfdsFetchResult>,
): Array<Record<string, unknown>> {
  return res.status === "fulfilled" ? res.value.items : [];
}

function str(v: unknown): string {
  return typeof v === "string" ? v.trim() : "";
}

function jsonResponse(body: unknown, status: number): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}
