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
  buildMasterIndexFields,
  extractBracketIngredientTokens,
  extractChoseong,
  DEFAULT_DAILY_COUNT,
  DEFAULT_TOTAL_DAYS,
  extractCoreProductStem,
  extractDosageFormCategory,
  extractDosageNumbers,
  extractHangulJungseongSkeleton,
  extractIngredientLookupKeys,
  extractProductPrefixBeforeBracket,
  extractReleaseModifier,
  escapeFts5Phrase,
  findBestFuzzySubstringMatch,
  type GeminiExtractedPrescription,
  inferHighRiskEfficacyGroup,
  isExportOnlyDrugName,
  isLegacyBroadEfficacyGroup,
  isLikelyPiiOrNonDrugName,
  isNonPillDosageForm,
  isSingleCharOcrTypoCandidate,
  isVerifiedDurIngredientCode,
  isVerifiedProductNameMatch,
  LEGACY_BROAD_EFFICACY_GROUPS,
  MAX_DAILY_COUNT,
  MAX_TOTAL_DAYS,
  MIN_DAILY_COUNT,
  MIN_TOTAL_DAYS,
  normalizeDrugClassLabel,
  parsePrimaryMaterialName,
  prefixRangeBounds,
  resolveMasterTypoMatch,
  resolveRepresentativeBagDosage,
  sanitizeEfficacyGroup,
  splitDurIngredientCodes,
  stripDosageSuffix,
  stripLeadingDrugClass,
  summarizeEasyDrugEfficacy,
  verifyExtractedDrugs,
} from "./verifier";
import {
  aggregateEfcyItems,
  buildDurContraindicationSnapshot,
  matchMasterRowDurIngredients,
  mergePipeIngredientCodes,
  redactMfdsError,
  unwrapMfdsResponse,
} from "./dur-sync";
import {
  buildEdgeCacheKey,
  ENRICH_CACHE_TTL_SECONDS,
  matchEdgeCache,
  NEGATIVE_SEARCH_CACHE_TTL_SECONDS,
  putEdgeCache,
  SEARCH_CACHE_TTL_SECONDS,
} from "./edge-cache";
import { issueCorrectionToken, verifyCorrectionToken } from "./correction-token";

export { isLikelyPiiOrNonDrugName };

type WorkerEnv = Env & {
  GEMINI_API_KEY: string;
  MFDS_SERVICE_KEY: string;
  CORRECTION_SIGNING_SECRET?: string;
  GEMINI_PROXY?: DurableObjectNamespace<GeminiRegionProxy>;
};

type GeminiOcrTier = "fast" | "accurate";

export class GeminiRegionProxy extends DurableObject<WorkerEnv> {
  async extractBag(
    cleanBase64: string,
    mimeType: string,
    tier: GeminiOcrTier = "fast",
    budgetMs: number = GEMINI_TOTAL_BUDGET_MS,
    retryFocusNames?: string[],
    retryCandidateHints?: RetryCandidateHint[],
  ): Promise<{ model: string; result: GeminiExtractedPrescription } | null> {
    const outcome = await extractPrescriptionWithGemini(
      this.env.GEMINI_API_KEY,
      cleanBase64,
      mimeType,
      tier,
      budgetMs,
      retryFocusNames,
      retryCandidateHints,
    );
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

interface ScannedDrugDosageDto {
  itemSeq: string;
  dailyCount?: number;
  totalDays?: number;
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
  reason: "mfds_no_match" | "brand_mismatch";
}

interface OcrCorrectionEntry {
  rawName: string;
  matchedItemSeq: string;
  matchedName: string;
  visualCost: number;
  source?: "auto" | "user_manual";
}

interface DrugMasterRow {
  item_seq: string;
  item_name: string;
  stem: string;
  stem_len: number;
  form_cat: string;
  is_er: number;
  dosage_key: string;
  ingr_name: string;
  drug_class: string;
  pill_image_url: string | null;
  permit_date: string | null;
}

interface TypoBudget {
  remaining: number;
  subrequestRemaining?: number;
}

function consumeSubrequestBudget(budget: TypoBudget, count: number = 1): boolean {
  if (budget.subrequestRemaining === undefined) return true;
  if (budget.subrequestRemaining < count) return false;
  budget.subrequestRemaining -= count;
  return true;
}

const DAILY_SCAN_LIMIT = 30;
const DAILY_IP_SCAN_LIMIT = 45;
const DAILY_IP_SEARCH_UPSTREAM_LIMIT = 200;
const DAILY_IP_SEARCH_TOTAL_LIMIT = 1_000;
const DAILY_IP_ENRICH_LIMIT = 60;
const DAILY_IP_OCR_CORRECTION_LIMIT = 40;
const DEVICE_ID_REGEX = /^[a-zA-Z0-9_-]{8,64}$/;
const MEMORY_QUOTA_MAX_ENTRIES = 4_096;
const memoryQuotaFallback = new Map<string, number>();
const MAX_SMALL_JSON_CHARS = 4_096;
const QUOTA_HASH_SALT = "pill-light-quota-v1:";
const MAX_BODY_CHARS = 5_000_000;
const MAX_DRUGS_PER_BAG = 8;
const CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const DRUG_PRUNE_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const UNMATCHED_PRUNE_TTL_MS = 90 * 24 * 60 * 60 * 1000;
const GEMINI_TOTAL_BUDGET_MS = 20_000;
const GEMINI_PER_MODEL_TIMEOUT_MS = 15_000;
const DEFAULT_EFFICACY_FALLBACK = "처방약 (약봉투 복약안내 확인)";
const EXTENDED_RELEASE_CAUTION = "쪼개 먹기 금지";
const QUOTA_ERROR_REGEX = /free tier daily row (write|read) limit/i;
const GEMINI_FAST_MODELS = [
  "gemini-3.5-flash-lite",
  "gemini-3.1-flash-lite",
  "gemini-helium",
  "gemini-flash-lite-latest",
] as const;
const GEMINI_ACCURATE_MODELS = [
  "gemini-3.8-flash",
  "gemini-3.6-flash",
] as const;
const GEO_RESTRICTED_COLOS = new Set(["HKG", "MFM", "SZX", "CAN", "PVG", "PEK"]);
const ROLLING_PILL_PAGES_PER_TICK = 12;
const ROLLING_PERMIT_PAGES_PER_TICK = 20;
const ROLLING_EFCY_PAGES_PER_TICK = 10;
const SYNC_KEY_PILL_CURSOR = "mfds_pill_cursor";
const SYNC_KEY_PERMIT_CURSOR = "mfds_permit_cursor";
const SYNC_KEY_EFCY_CURSOR = "mfds_efcy_cursor";
const SYNC_KEY_EFCY_READY = "efcy_master_ready";
const SYNC_KEY_DUR_READY = "dur_master_ready";
const SYNC_KEY_DUR_RAW_TOTAL = "dur_ingr_raw_total";
const DUR_READY_CACHE_TTL_MS = 5 * 60 * 1000;
const DUR_MIN_AUTHORITATIVE_PAIRS = 500;
const DUR_MAX_SHRINK_RATIO = 0.7;
const ENRICH_ITEM_SEQ_REGEX = /^[A-Za-z0-9_-]{2,40}$/;

interface DurReadyFlags {
  efcyMasterReady: boolean;
  durMasterReady: boolean;
}

interface DrugDurInfoRow {
  item_seq: string;
  ingr_codes: string;
  ingr_kor_name: string;
  efficacy_group: string;
}

const durReadyFlagsWeakCache = new WeakMap<object, { value: DurReadyFlags; expiresAt: number }>();
let durReadyFlagsModuleCache: { value: DurReadyFlags; expiresAt: number } | null = null;

function isTestMockD1(db: D1Database): boolean {
  return Object.prototype.hasOwnProperty.call(db, "prepare");
}

export default {
  async fetch(request: Request, env: WorkerEnv, ctx: ExecutionContext): Promise<Response> {
    const startedAt = Date.now();
    const url = new URL(request.url);

    try {
      if (url.pathname === "/health" && request.method === "GET") {
        return jsonResponse({ ok: true, service: "pill-light-edge" }, 200);
      }

      if (url.pathname.startsWith("/v1/")) {
        const deviceCheck = requireValidDeviceId(request);
        if (!deviceCheck.ok) {
          return deviceCheck.response;
        }
        const { deviceId } = deviceCheck;

        if (url.pathname === "/v1/drugs/search" && request.method === "GET") {
          return await handleDrugSearch(request, url, env, ctx, deviceId);
        }

        if (url.pathname === "/v1/drugs/enrich" && request.method === "POST") {
          return await handleDrugEnrich(request, env, ctx, deviceId);
        }

        if (url.pathname === "/v1/bag/parse" && request.method === "POST") {
          return await handleBagParse(request, env, ctx, startedAt, deviceId);
        }

        if (url.pathname === "/v1/ocr/corrections" && request.method === "POST") {
          return await handleOcrCorrectionReport(request, env, ctx, deviceId);
        }

        return jsonResponse({ error: "not_found" }, 404);
      }

      return jsonResponse({ error: "not_found" }, 404);
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "unhandled_error",
          path: url.pathname,
          method: request.method,
          error: redactMfdsError(err instanceof Error ? err.message : String(err)),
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

  async scheduled(controller: ScheduledController, env: WorkerEnv, _ctx: ExecutionContext): Promise<void> {
    const scheduledTimeMs = controller.scheduledTime || Date.now();
    const utcHour = new Date(scheduledTimeMs).getUTCHours();

    if (utcHour === 18) {
      const quotaCutoff = kstDateString(scheduledTimeMs - 7 * 24 * 60 * 60 * 1000);
      const drugCutoff = new Date(scheduledTimeMs - DRUG_PRUNE_TTL_MS).toISOString();
      const retentionCutoff = new Date(scheduledTimeMs - UNMATCHED_PRUNE_TTL_MS).toISOString();
      const legacyValues = Array.from(LEGACY_BROAD_EFFICACY_GROUPS);
      const placeholders = legacyValues.map((_, i) => `?${i + 1}`).join(", ");
      let d1QuotaBlocked = false;

      try {
        const [, legacyCleanseRes, staleDrugsRes, staleUnmatchedRes] = await env.PILL_LIGHT_DB.batch([
          env.PILL_LIGHT_DB.prepare("DELETE FROM scan_quotas WHERE kst_date < ?1").bind(quotaCutoff),
          env.PILL_LIGHT_DB.prepare(
            `UPDATE drugs SET efficacy_group = '' WHERE efficacy_group IN (${placeholders})`,
          ).bind(...legacyValues),
          env.PILL_LIGHT_DB.prepare("DELETE FROM drugs WHERE updated_at < ?1").bind(drugCutoff),
          env.PILL_LIGHT_DB.prepare("DELETE FROM unmatched_drugs WHERE last_seen_at < ?1").bind(retentionCutoff),
        ]);

        console.log(
          JSON.stringify({
            event: "cron_db_cleansed",
            quotaCutoff,
            drugCutoff,
            retentionCutoff,
            legacyCleared: legacyCleanseRes.meta?.changes ?? 0,
            staleDrugsDeleted: staleDrugsRes.meta?.changes ?? 0,
            staleUnmatchedDeleted: staleUnmatchedRes.meta?.changes ?? 0,
          }),
        );
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        if (QUOTA_ERROR_REGEX.test(msg)) d1QuotaBlocked = true;
        console.error(
          JSON.stringify({
            event: "cron_db_cleanse_error",
            d1QuotaBlocked,
            error: msg,
          }),
        );
      }

      if (!d1QuotaBlocked) {
        try {
          const staleCorrRes = await env.PILL_LIGHT_DB.prepare(
            "DELETE FROM ocr_corrections WHERE last_seen_at < ?1",
          )
            .bind(retentionCutoff)
            .run();
          console.log(
            JSON.stringify({
              event: "cron_ocr_corrections_cleansed",
              retentionCutoff,
              deleted: staleCorrRes.meta?.changes ?? 0,
            }),
          );
        } catch (err) {
          const msg = err instanceof Error ? err.message : String(err);
          if (QUOTA_ERROR_REGEX.test(msg)) d1QuotaBlocked = true;
          console.error(
            JSON.stringify({
              event: "cron_ocr_corrections_cleanse_skipped",
              error: msg,
            }),
          );
        }
      }

      if (d1QuotaBlocked) {
        console.log(JSON.stringify({ event: "cron_drug_master_sync_skipped", reason: "d1_quota_exceeded" }));
        return;
      }
    }

    if (env.MFDS_SERVICE_KEY) {
      const isSundayUtc = new Date(scheduledTimeMs).getUTCDay() === 0;
      if (isSundayUtc) {
        // Run DUR contraindication sync exclusively on Sundays so total subrequests stay well under the 50 free-tier cap.
        try {
          await syncDurContraindicationRules(env, scheduledTimeMs);
        } catch (err) {
          console.error(
            JSON.stringify({
              event: "cron_dur_rules_sync_error",
              error: redactMfdsError(err instanceof Error ? err.message : String(err)),
            }),
          );
        }
      } else {
        try {
          await syncDrugMasterRollingChunk(env);
        } catch (err) {
          console.error(
            JSON.stringify({
              event: "cron_drug_master_sync_error",
              error: redactMfdsError(err instanceof Error ? err.message : String(err)),
            }),
          );
        }
        try {
          await syncEfcyMasterRollingChunk(env);
        } catch (err) {
          console.error(
            JSON.stringify({
              event: "cron_efcy_sync_error",
              error: redactMfdsError(err instanceof Error ? err.message : String(err)),
            }),
          );
        }
      }
    }
  },
} satisfies ExportedHandler<WorkerEnv>;

async function handleBagParse(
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

type BagParsePipelineOutcome =
  | {
      ok: true;
      payload: {
        drugs: DrugSummaryDto[];
        dailyCount: number;
        totalDays: number;
        mealRelation: string;
        drugDosages: ScannedDrugDosageDto[];
        contraindicationPairs: ContraindicationPairDto[];
        diagnostics: ParseDiagnosticsDto;
        correctionToken?: string;
      };
    }
  | {
      ok: false;
      status: number;
      error: string;
      message: string;
    };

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

async function handleDrugSearch(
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

async function handleDrugEnrich(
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

interface ConsumedQuota {
  key: string;
  store: "d1" | "memory";
}

interface QuotaConsumeResult {
  allowed: boolean;
  store: "d1" | "memory";
}

async function runD1ReadSafe<T>(
  op: string,
  fn: () => Promise<T>,
): Promise<{ ok: true; value: T } | { ok: false }> {
  try {
    return { ok: true, value: await fn() };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "d1_read_skipped",
        op,
        error: redactMfdsError(err instanceof Error ? err.message : String(err)),
      }),
    );
    return { ok: false };
  }
}

function tryConsumeMemoryQuota(quotaKey: string, kstDate: string, limit: number): boolean {
  const memKey = `${kstDate}:${quotaKey}`;
  const current = memoryQuotaFallback.get(memKey) ?? 0;
  if (current >= limit) return false;
  if (!memoryQuotaFallback.has(memKey) && memoryQuotaFallback.size >= MEMORY_QUOTA_MAX_ENTRIES) {
    for (const k of memoryQuotaFallback.keys()) {
      if (!k.startsWith(`${kstDate}:`)) {
        memoryQuotaFallback.delete(k);
        if (memoryQuotaFallback.size < MEMORY_QUOTA_MAX_ENTRIES) break;
      }
    }
    if (memoryQuotaFallback.size >= MEMORY_QUOTA_MAX_ENTRIES) {
      const oldest = memoryQuotaFallback.keys().next().value;
      if (oldest !== undefined) memoryQuotaFallback.delete(oldest);
    }
  }
  memoryQuotaFallback.set(memKey, current + 1);
  return true;
}

function runBackgroundD1Write(
  ctx: ExecutionContext,
  op: string,
  fn: () => Promise<void>,
): void {
  ctx.waitUntil(
    fn().catch((err) => {
      console.error(
        JSON.stringify({
          event: "d1_bg_write_skipped",
          op,
          error: err instanceof Error ? err.message : String(err),
        }),
      );
    }),
  );
}

async function tryConsumeQuota(
  db: D1Database,
  quotaKey: string,
  kstDate: string,
  limit: number,
): Promise<QuotaConsumeResult> {
  try {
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

    return { allowed: row != null, store: "d1" };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "d1_quota_fallback_memory",
        error: err instanceof Error ? err.message : String(err),
      }),
    );
    return { allowed: tryConsumeMemoryQuota(quotaKey, kstDate, limit), store: "memory" };
  }
}

async function rollbackQuota(
  db: D1Database,
  consumed: ConsumedQuota[],
  kstDate: string,
): Promise<void> {
  if (consumed.length === 0) return;
  const d1Keys: string[] = [];
  for (const entry of consumed) {
    if (entry.store === "memory") {
      const memKey = `${kstDate}:${entry.key}`;
      const current = memoryQuotaFallback.get(memKey);
      if (current !== undefined) {
        if (current <= 1) memoryQuotaFallback.delete(memKey);
        else memoryQuotaFallback.set(memKey, current - 1);
      }
    } else {
      d1Keys.push(entry.key);
    }
  }
  if (d1Keys.length === 0) return;
  try {
    const statements = d1Keys.map((key) =>
      db
        .prepare(
          `UPDATE scan_quotas
           SET scan_count = MAX(0, scan_count - 1)
           WHERE device_hash = ?1 AND kst_date = ?2`,
        )
        .bind(key, kstDate),
    );
    await db.batch(statements);
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "d1_bg_write_skipped",
        op: "rollback_quota",
        error: err instanceof Error ? err.message : String(err),
      }),
    );
  }
}

interface RetryCandidateHint {
  rawName: string;
  candidates: string[];
}

function sanitizeRetryFocusText(raw: string): string {
  return raw
    .normalize("NFC")
    .replace(/[\r\n\t"'`\\<>]/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 40);
}

function sanitizeRetryFocusNames(names: string[] | undefined): string[] {
  if (!names || names.length === 0) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const raw of names) {
    const cleaned = sanitizeRetryFocusText(raw);
    if (cleaned.length < 2 || seen.has(cleaned)) continue;
    seen.add(cleaned);
    out.push(cleaned);
    if (out.length >= 4) break;
  }
  return out;
}

function sanitizeRetryCandidateHints(hints: RetryCandidateHint[] | undefined): RetryCandidateHint[] {
  if (!hints || hints.length === 0) return [];
  const seenRaw = new Set<string>();
  const out: RetryCandidateHint[] = [];
  for (const hint of hints) {
    const rawName = sanitizeRetryFocusText(hint.rawName);
    if (rawName.length < 2 || seenRaw.has(rawName)) continue;
    const seenCand = new Set<string>();
    const candidates: string[] = [];
    for (const rawCand of hint.candidates) {
      const cand = sanitizeRetryFocusText(rawCand);
      if (cand.length < 2 || seenCand.has(cand)) continue;
      seenCand.add(cand);
      candidates.push(cand);
      if (candidates.length >= 3) break;
    }
    if (candidates.length === 0) continue;
    seenRaw.add(rawName);
    out.push({ rawName, candidates });
    if (out.length >= 4) break;
  }
  return out;
}

async function extractWithGeoRouting(
  request: Request,
  env: WorkerEnv,
  shardSeed: string,
  cleanBase64: string,
  mimeType: string,
  tier: GeminiOcrTier = "fast",
  budgetMs: number = GEMINI_TOTAL_BUDGET_MS,
  retryFocusNames?: string[],
  retryCandidateHints?: RetryCandidateHint[],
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
        retry: { maxRetries: 0, timeoutMs: Math.min(24_000, budgetMs + 4_000) },
      });
      return await stub.extractBag(cleanBase64, mimeType, tier, budgetMs, retryFocusNames, retryCandidateHints);
    } catch (err) {
      console.error(
        JSON.stringify({
          event: "gemini_geo_proxy_error",
          colo,
          tier,
          error: err instanceof Error ? err.message : String(err),
        }),
      );
      return null;
    }
  };

  if (GEO_RESTRICTED_COLOS.has(colo) && env.GEMINI_PROXY) {
    console.log(JSON.stringify({ event: "gemini_geo_proxy_routed", colo, tier }));
    const proxied = await callUsWestProxy();
    return { extracted: proxied, colo, usedProxy: true, lastHttpStatus: proxied ? 200 : 503 };
  }

  const direct = await extractPrescriptionWithGemini(
    env.GEMINI_API_KEY,
    cleanBase64,
    mimeType,
    tier,
    budgetMs,
    retryFocusNames,
    retryCandidateHints,
  );
  if (direct.extracted) {
    return { extracted: direct.extracted, colo, usedProxy: false, lastHttpStatus: 200 };
  }
  if (direct.isGeoBlocked && env.GEMINI_PROXY) {
    console.log(JSON.stringify({ event: "gemini_geo_proxy_fallback", colo, tier }));
    const proxied = await callUsWestProxy();
    return { extracted: proxied, colo, usedProxy: true, lastHttpStatus: proxied ? 200 : 503 };
  }
  return { extracted: null, colo, usedProxy: false, lastHttpStatus: direct.lastHttpStatus };
}

const GEMINI_MAX_OUTPUT_TOKENS = 8_192;

function buildGeminiGenerationConfig(
  model: string,
): { thinking_level?: string; max_output_tokens: number } {
  if (model === "gemini-3.8-flash" || model === "gemini-3.6-flash") {
    return { thinking_level: "low", max_output_tokens: GEMINI_MAX_OUTPUT_TOKENS };
  }
  if (model.includes("flash-lite")) {
    return { thinking_level: "minimal", max_output_tokens: GEMINI_MAX_OUTPUT_TOKENS };
  }
  return { max_output_tokens: GEMINI_MAX_OUTPUT_TOKENS };
}

async function extractPrescriptionWithGemini(
  apiKey: string,
  cleanBase64: string,
  mimeType: string,
  tier: GeminiOcrTier = "fast",
  totalBudgetMs: number = GEMINI_TOTAL_BUDGET_MS,
  retryFocusNames?: string[],
  retryCandidateHints?: RetryCandidateHint[],
): Promise<{
  extracted: { model: string; result: GeminiExtractedPrescription } | null;
  lastHttpStatus: number;
  isGeoBlocked: boolean;
}> {
  const systemInstruction =
    "당신은 한국 약봉투 OCR 검증기입니다. 사진에 실제로 인쇄된 글자만 읽고 절대 추측하거나 없는 상표명을 지어내지 마세요. " +
    "비슷하게 생긴 한글 자모(예: 정/전, 엘/앨/렐, 글/귤/클, 탄/단/란/만, 렌/론/란, ㅡ/ㅜ/ㅠ/ㅗ, ㅍ/ㅋ, ㄹ/ㅌ, ㅁ/ㅂ, ㅅ/ㅈ)는 약품명 문맥과 글자 획을 자세히 확대해 확인하고 정확히 전사하세요. " +
    "특히 복약 주의사항 문구(예: '타이레놀 등 타 진통제와 중복 복용 금지', '아스피린 복용 환자 주의')에 예시로 적힌 약이나 성분 설명은 조제 약품이 아니므로 반드시 CAUTION_NOTE 또는 INGREDIENT_DESC로 분류하세요. " +
    "사진에 성분명(예: 아세트아미노펜)만 적혀 있을 때 임의의 유명 상표명(예: 타이레놀)으로 바꾸지 마세요.";

  const sanitizedFocusNames = sanitizeRetryFocusNames(retryFocusNames);
  const sanitizedCandidateHints = sanitizeRetryCandidateHints(retryCandidateHints);
  const candidateHintInstruction =
    sanitizedCandidateHints.length > 0
      ? ` 특히 다음 경합 후보가 있을 때는 사진 속 실제 글자 획과 대조해 일치하는 이름을 정확히 전사하세요(사진에 후보 중 어느 것도 없으면 억지로 고르지 마세요): ${JSON.stringify(sanitizedCandidateHints)}.`
      : "";
  const retryFocusInstruction =
    sanitizedFocusNames.length > 0
      ? `\n5) [2차 집중 재판독] 아래 JSON 목록의 문자열은 1차 OCR에서 식약처 목록과 일치하지 않은 오독 의심 항목입니다: ${JSON.stringify(sanitizedFocusNames)}. 그대로 따라 적지 말고 사진에서 해당 줄의 실제 초성·중성·받침과 용량 숫자를 다시 확대해 판독하세요. 실제로 그 이름 그대로 인쇄돼 있다면 억지로 추측해 다른 약으로 바꾸지 마세요.${candidateHintInstruction}`
      : "";

  const prompt =
    "1) 이 사진이 한국 약국 약봉투·처방전(흐리거나 일부만 보여도 약봉투·처방전으로 판단되면 포함)인지 is_pharmacy_bag(boolean)로 판별하세요. 빈 화면·풍경·음식·인물·일반 영수증 등 명백히 약봉투가 아닌 사진일 때만 false로 하고 drugs를 빈 배열로 반환하세요. 약봉투이지만 흐려서 글자가 안 읽히면 is_pharmacy_bag는 true로 두고 drugs만 빈 배열로 반환하세요.\n" +
    "2) 사진에서 실제로 눈에 보이는 인쇄 글자만 추측 없이 visible_text에 그대로 전사하세요.\n" +
    `3) 조제된 의약품 목록을 drugs 배열에 추출하세요. 각 항목은 printed_name(약품명 줄에 인쇄된 제품명과 용량만 적고 아랫줄의 성분명·성분함량이나 수량 '1정/1캡슐'은 이어 붙이지 마세요), evidence_line(해당 약 이름이 적힌 visible_text의 원본 한 줄 그대로), bag_guidance(해당 약 옆이나 아래에 인쇄된 효능·복약안내 문구 그대로, 없으면 빈 문자열 ""), daily_count(해당 약 행에 적힌 1일 복용 횟수 ${MIN_DAILY_COUNT}~${MAX_DAILY_COUNT}, 안 보이면 0), total_days(해당 약 행에 적힌 총 투약 일수 ${MIN_TOTAL_DAYS}~${MAX_TOTAL_DAYS}, '4주분'이면 28 환산, 안 보이면 0), source_section(PRESCRIBED_LIST | CAUTION_NOTE | INGREDIENT_DESC | OTHER), is_uncertain(흐리거나 추측이 섞였으면 true)을 채우세요.\n` +
    `4) 1일 복용 횟수(daily_count, ${MIN_DAILY_COUNT}~${MAX_DAILY_COUNT}, 안 보이면 ${DEFAULT_DAILY_COUNT}), 총 투약 일수(total_days, ${MIN_TOTAL_DAYS}~${MAX_TOTAL_DAYS}, '4주분'이면 28처럼 일수로 환산, 안 보이면 ${DEFAULT_TOTAL_DAYS}), 복용 시점(meal_relation, 안 보이면 '식후 30분')을 추출하세요.` +
    retryFocusInstruction;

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
              daily_count: { type: "integer" },
              total_days: { type: "integer" },
              source_section: {
                type: "string",
                enum: ["PRESCRIBED_LIST", "CAUTION_NOTE", "INGREDIENT_DESC", "OTHER"],
              },
              is_uncertain: { type: "boolean" },
            },
            required: [
              "printed_name",
              "evidence_line",
              "bag_guidance",
              "daily_count",
              "total_days",
              "source_section",
              "is_uncertain",
            ],
          },
        },
        daily_count: { type: "integer" },
        total_days: { type: "integer" },
        meal_relation: { type: "string" },
      },
      required: ["is_pharmacy_bag", "visible_text", "drugs", "daily_count", "total_days", "meal_relation"],
    },
  };

  const models = tier === "accurate" ? GEMINI_ACCURATE_MODELS : GEMINI_FAST_MODELS;
  const resolution = tier === "accurate" ? "ultra_high" : "high";
  const deadlineAt = Date.now() + totalBudgetMs;
  let lastHttpStatus = 0;
  let isGeoBlocked = false;

  for (const model of models) {
    const remainingMs = deadlineAt - Date.now();
    if (remainingMs < 3_000) break;
    const timeoutMs = Math.min(GEMINI_PER_MODEL_TIMEOUT_MS, remainingMs);
    const generationConfig = buildGeminiGenerationConfig(model);

    try {
      const requestPayload: Record<string, unknown> = {
        model,
        store: false,
        system_instruction: systemInstruction,
        input: [
          { type: "text", text: prompt },
          { type: "image", data: cleanBase64, mime_type: mimeType, resolution },
        ],
        response_format: responseFormat,
      };
      if (generationConfig) {
        requestPayload.generation_config = generationConfig;
      }
      const body = JSON.stringify(requestPayload);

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
            tier,
            resolution,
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
          tier,
          resolution,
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

function isMfdsFailed(res: PromiseSettledResult<MfdsFetchResult>): boolean {
  return res.status === "rejected" || res.value.failed;
}

function hasVerifiedDurIngredient(ingrCode: string | null | undefined): boolean {
  if (!ingrCode) return false;
  return ingrCode.startsWith("DUR_NONE_") || splitDurIngredientCodes(ingrCode).length > 0;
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

interface MfdsSearchResult {
  items: DrugSummaryDto[];
  failed: boolean;
}

async function searchMfdsPillsByName(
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

async function searchMfdsEasyDrugsByName(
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

async function searchMfdsDurDrugsByName(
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

async function searchMfdsProductPermitByName(
  serviceKey: string,
  query: string,
  limit: number,
): Promise<MfdsSearchResult> {
  return searchMfdsProductPermitByParam(serviceKey, "item_name", query, limit, "permit_search");
}

async function searchMfdsProductPermitByIngredient(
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
                  AND (
                    excluded.ingr_code NOT LIKE 'DUR_NONE_%'
                    OR drugs.ingr_code IS NULL
                    OR drugs.ingr_code = ''
                    OR drugs.ingr_code LIKE 'MFDS_%'
                    OR drugs.ingr_code LIKE 'OCR_%'
                    OR drugs.ingr_code LIKE 'DUR_NONE_%'
                  )
             THEN excluded.ingr_code
             ELSE COALESCE(drugs.ingr_code, excluded.ingr_code)
           END,
           ingr_name = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
                  AND (
                    excluded.ingr_code NOT LIKE 'DUR_NONE_%'
                    OR drugs.ingr_code IS NULL
                    OR drugs.ingr_code = ''
                    OR drugs.ingr_code LIKE 'MFDS_%'
                    OR drugs.ingr_code LIKE 'OCR_%'
                    OR drugs.ingr_code LIKE 'DUR_NONE_%'
                  )
             THEN excluded.ingr_name
             ELSE COALESCE(drugs.ingr_name, excluded.ingr_name)
           END,
           efficacy_group = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
                  AND excluded.ingr_code NOT LIKE 'DUR_NONE_%'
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

async function handleOcrCorrectionReport(
  request: Request,
  env: WorkerEnv,
  ctx: ExecutionContext,
  deviceId: string,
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
  const body = parsedRaw as {
    rawName?: unknown;
    matchedItemSeq?: unknown;
    matchedName?: unknown;
    correctionToken?: unknown;
  };
  const rawName = typeof body.rawName === "string" ? body.rawName.normalize("NFC").trim().slice(0, 80) : "";
  const matchedItemSeq =
    typeof body.matchedItemSeq === "string" ? body.matchedItemSeq.trim().slice(0, 40) : "";
  const matchedName =
    typeof body.matchedName === "string" ? body.matchedName.normalize("NFC").trim().slice(0, 80) : "";
  const correctionToken =
    typeof body.correctionToken === "string" ? body.correctionToken.trim() : "";

  if (
    rawName.length < 2 ||
    matchedItemSeq.length < 2 ||
    matchedItemSeq.startsWith("ocr_") ||
    !ENRICH_ITEM_SEQ_REGEX.test(matchedItemSeq) ||
    matchedName.length < 2
  ) {
    return jsonResponse({ error: "invalid_correction" }, 400);
  }
  if (rawName === matchedName || isLikelyPiiOrNonDrugName(rawName)) {
    return jsonResponse({ ok: true, ignored: true }, 200);
  }

  const deviceIdHash = await sha256Hex(QUOTA_HASH_SALT + deviceId);
  const tokenOk = await verifyCorrectionToken(
    env.CORRECTION_SIGNING_SECRET,
    deviceIdHash,
    correctionToken,
    rawName,
  );
  if (!tokenOk) {
    return jsonResponse({ error: "invalid_correction_token" }, 401);
  }

  const ipRaw = request.headers.get("CF-Connecting-IP")?.trim() || "unknown-ip";
  const quotaKey = `ocr_corr_ip:${await sha256Hex(QUOTA_HASH_SALT + ipRaw)}`;
  const kstDate = kstDateString(Date.now());
  const quota = await tryConsumeQuota(
    env.PILL_LIGHT_DB,
    quotaKey,
    kstDate,
    DAILY_IP_OCR_CORRECTION_LIMIT,
  );
  if (!quota.allowed) {
    console.log(
      JSON.stringify({ event: "ocr_correction_quota_exceeded", store: quota.store, kstDate }),
    );
    return jsonResponse({ error: "daily_quota_exceeded" }, 429);
  }

  // Verify matchedItemSeq against authoritative D1 tables and store canonical official item_name
  const verifiedRes = await runD1ReadSafe("verify_correction_item_seq", async () => {
    const masterRow = await env.PILL_LIGHT_DB.prepare(
      "SELECT item_name FROM drug_master WHERE item_seq = ?1 LIMIT 1",
    )
      .bind(matchedItemSeq)
      .first<{ item_name: string }>();
    if (masterRow?.item_name) return masterRow.item_name;
    const drugRow = await env.PILL_LIGHT_DB.prepare(
      "SELECT item_name FROM drugs WHERE item_seq = ?1 LIMIT 1",
    )
      .bind(matchedItemSeq)
      .first<{ item_name: string }>();
    return drugRow?.item_name ?? null;
  });
  if (!verifiedRes.ok) {
    return jsonResponse({ error: "service_unavailable" }, 503);
  }
  const canonicalMatchedName = verifiedRes.value?.normalize("NFC").trim().slice(0, 120) ?? "";
  if (!canonicalMatchedName) {
    return jsonResponse({ error: "invalid_correction" }, 400);
  }
  if (rawName === canonicalMatchedName) {
    return jsonResponse({ ok: true, ignored: true }, 200);
  }

  console.log(
    JSON.stringify({
      event: "ocr_user_correction",
      rawLen: rawName.length,
      matchedItemSeq,
    }),
  );

  runBackgroundD1Write(ctx, "record_user_ocr_correction", () =>
    recordOcrCorrectionsToD1(env.PILL_LIGHT_DB, [
      {
        rawName,
        matchedItemSeq,
        matchedName: canonicalMatchedName,
        visualCost: 0,
        source: "user_manual",
      },
    ]),
  );

  return jsonResponse({ ok: true }, 200);
}

async function recordOcrCorrectionsToD1(
  db: D1Database,
  entries: OcrCorrectionEntry[],
): Promise<void> {
  if (entries.length === 0) return;
  const nowIso = new Date().toISOString();
  const statements = entries.slice(0, 16).map((entry) =>
    db
      .prepare(
        `INSERT INTO ocr_corrections (raw_name, matched_item_seq, matched_name, visual_cost, source, hit_count, last_seen_at)
         VALUES (?1, ?2, ?3, ?4, ?5, 1, ?6)
         ON CONFLICT(raw_name, matched_item_seq, source) DO UPDATE SET
           matched_name = excluded.matched_name,
           visual_cost = excluded.visual_cost,
           hit_count = ocr_corrections.hit_count + 1,
           last_seen_at = excluded.last_seen_at`,
      )
      .bind(
        entry.rawName.slice(0, 80),
        entry.matchedItemSeq.slice(0, 40),
        entry.matchedName.slice(0, 120),
        entry.visualCost,
        entry.source ?? "auto",
        nowIso,
      ),
  );
  await db.batch(statements);
}

async function fetchCachedContraindications(
  db: D1Database,
  ingredientCodes: string[],
): Promise<ContraindicationPairDto[]> {
  const uniqueCodes = Array.from(new Set(ingredientCodes.flatMap((c) => splitDurIngredientCodes(c))));
  if (uniqueCodes.length === 0) return [];
  const pairMap = new Map<string, ContraindicationPairDto>();
  const chunkSize = 15;
  const statements: D1PreparedStatement[] = [];
  for (let i = 0; i < uniqueCodes.length; i += chunkSize) {
    const chunk = uniqueCodes.slice(i, i + chunkSize);
    const placeholders = chunk.map((_, idx) => `?${idx + 1}`).join(", ");
    statements.push(
      db
        .prepare(
          `SELECT ingr_code_a, ingr_code_b, reason
           FROM dur_rules
           WHERE rule_type = 'CONTRAINDICATION'
             AND (ingr_code_a IN (${placeholders}) OR ingr_code_b IN (${placeholders}))
           ORDER BY ingr_code_a, ingr_code_b
           LIMIT 500`,
        )
        .bind(...chunk),
    );
  }
  const batchResults =
    statements.length === 1
      ? [await statements[0].all<DurRuleRow>()]
      : await db.batch<DurRuleRow>(statements);
  for (const res of batchResults) {
    const rows = res.results ?? [];
    if (rows.length >= 500) {
      console.warn(JSON.stringify({ event: "dur_rules_fetch_truncated", limit: 500 }));
    }
    for (const r of rows) {
      const normalized = normalizePair({
        codeA: r.ingr_code_a,
        codeB: r.ingr_code_b,
        reason: r.reason,
      });
      pairMap.set(`${normalized.codeA}|${normalized.codeB}`, normalized);
    }
  }
  return Array.from(pairMap.values());
}

async function loadDurReadyFlags(db: D1Database): Promise<DurReadyFlags> {
  const now = Date.now();
  const useWeakCache = isTestMockD1(db);
  const cached = useWeakCache ? durReadyFlagsWeakCache.get(db) : durReadyFlagsModuleCache;
  if (cached && cached.expiresAt > now) {
    return cached.value;
  }
  const fallback: DurReadyFlags = { efcyMasterReady: false, durMasterReady: false };
  try {
    const res = await db
      .prepare(
        "SELECT sync_key, cursor_page FROM sync_state WHERE sync_key IN (?1, ?2)",
      )
      .bind(SYNC_KEY_EFCY_READY, SYNC_KEY_DUR_READY)
      .all<{ sync_key: string; cursor_page: number }>();
    let efcyMasterReady = false;
    let durMasterReady = false;
    for (const row of res.results ?? []) {
      if (row.sync_key === SYNC_KEY_EFCY_READY && row.cursor_page >= 1) efcyMasterReady = true;
      if (row.sync_key === SYNC_KEY_DUR_READY && row.cursor_page >= 1) durMasterReady = true;
    }
    const value: DurReadyFlags = { efcyMasterReady, durMasterReady };
    const entry = { value, expiresAt: now + DUR_READY_CACHE_TTL_MS };
    if (useWeakCache) {
      durReadyFlagsWeakCache.set(db, entry);
    } else {
      durReadyFlagsModuleCache = entry;
    }
    return value;
  } catch {
    return fallback;
  }
}

async function loadDrugDurInfoSafe(
  db: D1Database,
  itemSeq: string,
): Promise<{ ok: boolean; row: DrugDurInfoRow | null }> {
  if (!itemSeq) return { ok: true, row: null };
  try {
    const row = await db
      .prepare(
        "SELECT item_seq, ingr_codes, ingr_kor_name, efficacy_group FROM drug_dur_info WHERE item_seq = ?1 LIMIT 1",
      )
      .bind(itemSeq)
      .first<DrugDurInfoRow>();
    return { ok: true, row: row ?? null };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "d1_read_skipped",
        op: "load_drug_dur_info",
        error: err instanceof Error ? err.message : String(err),
      }),
    );
    return { ok: false, row: null };
  }
}

function normalizePair(pair: ContraindicationPairDto): ContraindicationPairDto {
  return pair.codeA <= pair.codeB
    ? pair
    : { codeA: pair.codeB, codeB: pair.codeA, reason: pair.reason };
}

function hasSupportedImageMagicPrefix(base64: string): boolean {
  return base64.startsWith("/9j/") || base64.startsWith("iVBOR") || base64.startsWith("UklGR");
}

function requireValidDeviceId(
  request: Request,
): { ok: true; deviceId: string } | { ok: false; response: Response } {
  const devRaw = request.headers.get("X-Device-Id")?.trim() || "";
  if (!DEVICE_ID_REGEX.test(devRaw)) {
    return {
      ok: false,
      response: jsonResponse(
        {
          error: "missing_device_id",
          message: "앱 인증 정보가 올바르지 않아요. 앱을 다시 실행해 주세요.",
        },
        401,
      ),
    };
  }
  return { ok: true, deviceId: devRaw };
}

function buildFallbackDrug(rawName: string): DrugSummaryDto {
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

interface DrugMasterWithDurRow extends DrugMasterRow {
  dur_ingr_codes?: string | null;
  dur_ingr_kor_name?: string | null;
  dur_efficacy_group?: string | null;
}

function escapeLikePattern(raw: string): string {
  return raw.replace(/[\\%_]/g, "\\$&");
}

function areDosagesCompatibleForCache(requestedName: string, cachedName: string): boolean {
  const reqNums = extractDosageNumbers(requestedName);
  const cachedNums = extractDosageNumbers(cachedName);
  if (reqNums.length === 0 || cachedNums.length === 0) return true;
  return reqNums.length === cachedNums.length && reqNums.every((n, i) => n === cachedNums[i]);
}

function buildMasterDrugWithDur(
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

function masterRowWithDurToDrugDto(row: DrugMasterWithDurRow): DrugSummaryDto {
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

function rowToDrugDto(row: DrugRow): DrugSummaryDto {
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

async function resolveCanonicalFromDrugMaster(
  db: D1Database,
  rawName: string,
): Promise<
  | { status: "matched"; row: DrugMasterRow; recovered: boolean; visualCost: number }
  | { status: "ambiguous"; ambiguousNames: string[] }
  | { status: "none" }
> {
  const stem = extractCoreProductStem(rawName);
  const stemLen = Array.from(stem).length;
  if (stemLen < 2) return { status: "none" };

  const stemBounds = prefixRangeBounds(stem);
  const exactStatements: D1PreparedStatement[] = [
    db
      .prepare(
        `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                ingr_name, drug_class, pill_image_url, permit_date
         FROM drug_master
         WHERE stem = ?1
         LIMIT 30`,
      )
      .bind(stem),
  ];
  if (stemBounds) {
    exactStatements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE item_name >= ?1 AND item_name < ?2
           LIMIT 30`,
        )
        .bind(stemBounds.lower, stemBounds.upper),
    );
  }
  const exactBatches = await db.batch<DrugMasterRow>(exactStatements);
  const exactBySeq = new Map<string, DrugMasterRow>();
  for (const batch of exactBatches) {
    for (const row of batch.results ?? []) {
      if (isExportOnlyDrugName(row.item_name)) continue;
      if (!exactBySeq.has(row.item_seq)) exactBySeq.set(row.item_seq, row);
    }
  }

  const exactCandidates = Array.from(exactBySeq.values()).filter((row) =>
    isVerifiedProductNameMatch(rawName, row.item_name),
  );
  if (exactCandidates.length > 0) {
    const targetNums = extractDosageNumbers(rawName);
    const score = (row: DrugMasterRow): number => {
      let s = 0;
      const candNums = row.dosage_key ? row.dosage_key.split("/").filter(Boolean) : [];
      if (
        targetNums.length > 0 &&
        targetNums.length === candNums.length &&
        targetNums.every((n, i) => n === candNums[i])
      ) {
        s += 100;
      } else if (targetNums.length > 0) {
        s += targetNums.filter((n) => candNums.includes(n)).length * 20;
      }
      if (row.pill_image_url) s += 5;
      return s;
    };
    const best = exactCandidates.sort((a, b) => score(b) - score(a))[0];
    return { status: "matched", row: best, recovered: false, visualCost: 0 };
  }

  const formCat = extractDosageFormCategory(rawName);
  if (!formCat) return { status: "none" };
  const isEr = extractReleaseModifier(rawName) === "ER" ? 1 : 0;
  const vowels = extractHangulJungseongSkeleton(stem);
  const dosageKey = extractDosageNumbers(rawName).join("/");
  const minLen = Math.max(2, stemLen - 1);
  const maxLen = stemLen + 1;
  const firstCharBounds = prefixRangeBounds(Array.from(stem)[0] ?? "");

  const altFormCat = formCat === "LIQUID" ? "OTHER" : formCat;
  const statements: D1PreparedStatement[] = [
    db
      .prepare(
        `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                ingr_name, drug_class, pill_image_url, permit_date
         FROM drug_master
         WHERE form_cat IN (?1, ?2) AND is_er = ?3 AND stem_len = ?4 AND vowels = ?5
         LIMIT 60`,
      )
      .bind(formCat, altFormCat, isEr, stemLen, vowels),
  ];

  if (firstCharBounds) {
    statements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE stem >= ?1 AND stem < ?2 AND form_cat IN (?3, ?4) AND is_er = ?5 AND stem_len BETWEEN ?6 AND ?7
           LIMIT 120`,
        )
        .bind(firstCharBounds.lower, firstCharBounds.upper, formCat, altFormCat, isEr, minLen, maxLen),
    );
  }

  if (dosageKey) {
    statements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE form_cat IN (?1, ?2) AND is_er = ?3 AND dosage_key = ?4 AND stem_len BETWEEN ?5 AND ?6
           LIMIT 80`,
        )
        .bind(formCat, altFormCat, isEr, dosageKey, minLen, maxLen),
    );
  }

  if (stemLen >= 4) {
    const stemChoseongBounds = prefixRangeBounds(extractChoseong(stem));
    if (stemChoseongBounds) {
      statements.push(
        db
          .prepare(
            `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                    ingr_name, drug_class, pill_image_url, permit_date
             FROM drug_master
             WHERE choseong >= ?1 AND choseong < ?2
             LIMIT 40`,
          )
          .bind(stemChoseongBounds.lower, stemChoseongBounds.upper),
      );
    }
  }

  const batchResults = await db.batch<DrugMasterRow>(statements);
  const bySeq = new Map<string, DrugMasterRow>();
  for (const res of batchResults) {
    for (const row of res.results ?? []) {
      if (isExportOnlyDrugName(row.item_name)) continue;
      if (!bySeq.has(row.item_seq)) bySeq.set(row.item_seq, row);
    }
  }

  const typoCandidates = Array.from(bySeq.values()).map((row) => ({
    row,
    itemSeq: row.item_seq,
    itemName: row.item_name,
    stem: row.stem,
    formCat: row.form_cat,
    isEr: row.is_er,
    dosageKey: row.dosage_key,
    ingrName: row.ingr_name,
  }));

  const resolution = resolveMasterTypoMatch(rawName, typoCandidates);
  if (resolution.status === "matched") {
    return {
      status: "matched",
      row: resolution.match.candidate.row,
      recovered: resolution.match.rawJamoDist > 0,
      visualCost: resolution.match.visualCost,
    };
  }
  if (resolution.status === "ambiguous") {
    const seen = new Set<string>();
    const ambiguousNames: string[] = [];
    for (const c of resolution.candidates) {
      const displayName = extractProductPrefixBeforeBracket(c.itemName).trim();
      if (!displayName || seen.has(displayName)) continue;
      seen.add(displayName);
      ambiguousNames.push(displayName);
      if (ambiguousNames.length >= 3) break;
    }
    return ambiguousNames.length > 0 ? { status: "ambiguous", ambiguousNames } : { status: "none" };
  }
  return { status: "none" };
}

async function searchDrugMasterRows(
  db: D1Database,
  effectiveQ: string,
  compactQ: string,
): Promise<DrugMasterWithDurRow[]> {
  const qBounds = prefixRangeBounds(effectiveQ);
  const stemKey = compactQ.replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
  const stemBounds = prefixRangeBounds(stemKey);
  if (!qBounds) return [];

  const isChoseongOnly = /^[ㄱ-ㅎ]+$/.test(effectiveQ);
  if (isChoseongOnly) {
    const choRes = await db
      .prepare(
        `SELECT m.item_seq, m.item_name, m.stem, m.stem_len, m.form_cat, m.is_er, m.dosage_key,
                m.ingr_name, m.drug_class, m.pill_image_url, m.permit_date,
                d.ingr_codes AS dur_ingr_codes, d.ingr_kor_name AS dur_ingr_kor_name, d.efficacy_group AS dur_efficacy_group
         FROM drug_master m
         LEFT JOIN drug_dur_info d ON d.item_seq = m.item_seq
         WHERE m.choseong >= ?1 AND m.choseong < ?2
         LIMIT 20`,
      )
      .bind(qBounds.lower, qBounds.upper)
      .all<DrugMasterWithDurRow>();
    return choRes.results ?? [];
  }

  const selectCols = `SELECT m.item_seq, m.item_name, m.stem, m.stem_len, m.form_cat, m.is_er, m.dosage_key,
                m.ingr_name, m.drug_class, m.pill_image_url, m.permit_date,
                d.ingr_codes AS dur_ingr_codes, d.ingr_kor_name AS dur_ingr_kor_name, d.efficacy_group AS dur_efficacy_group
         FROM drug_master m
         LEFT JOIN drug_dur_info d ON d.item_seq = m.item_seq`;

  const statements: D1PreparedStatement[] = [
    db.prepare(`${selectCols} WHERE m.item_name >= ?1 AND m.item_name < ?2 LIMIT 20`).bind(qBounds.lower, qBounds.upper),
  ];
  if (stemBounds) {
    statements.push(
      db.prepare(`${selectCols} WHERE m.stem >= ?1 AND m.stem < ?2 LIMIT 20`).bind(stemBounds.lower, stemBounds.upper),
    );
  }
  const coreStem = extractCoreProductStem(effectiveQ);
  const coreStemBounds = coreStem.length >= 2 && coreStem !== stemKey ? prefixRangeBounds(coreStem) : null;
  if (coreStemBounds) {
    statements.push(
      db.prepare(`${selectCols} WHERE m.stem >= ?1 AND m.stem < ?2 LIMIT 20`).bind(coreStemBounds.lower, coreStemBounds.upper),
    );
  }

  const batchResults = await db.batch<DrugMasterWithDurRow>(statements);
  const rows: DrugMasterWithDurRow[] = [];
  const seen = new Set<string>();
  for (const res of batchResults) {
    for (const r of res.results ?? []) {
      if (!seen.has(r.item_seq)) {
        seen.add(r.item_seq);
        rows.push(r);
        if (rows.length >= 20) return rows;
      }
    }
  }
  return rows;
}

async function fetchSyncCursor(db: D1Database, syncKey: string): Promise<number> {
  const row = await db
    .prepare("SELECT cursor_page FROM sync_state WHERE sync_key = ?1 LIMIT 1")
    .bind(syncKey)
    .first<{ cursor_page: number }>();
  return Math.max(1, row?.cursor_page ?? 1);
}

async function saveSyncCursor(
  db: D1Database,
  syncKey: string,
  cursorPage: number,
  totalCount: number,
): Promise<void> {
  await db
    .prepare(
      `INSERT INTO sync_state (sync_key, cursor_page, total_count, updated_at)
       VALUES (?1, ?2, ?3, ?4)
       ON CONFLICT(sync_key) DO UPDATE SET
         cursor_page = excluded.cursor_page,
         total_count = excluded.total_count,
         updated_at = excluded.updated_at`,
    )
    .bind(syncKey, cursorPage, totalCount, new Date().toISOString())
    .run();
}

interface MfdsPagedFetchResult {
  items: Array<Record<string, unknown>>;
  totalCount: number;
  failed: boolean;
}

async function fetchMfdsPageWithTotal(
  url: string,
  timeoutMs: number,
  endpointTag: string,
): Promise<MfdsPagedFetchResult> {
  try {
    const resp = await fetch(url, { signal: AbortSignal.timeout(timeoutMs) });
    if (!resp.ok) {
      console.error(JSON.stringify({ event: "mfds_sync_http_error", endpoint: endpointTag, status: resp.status }));
      return { items: [], totalCount: 0, failed: true };
    }
    const data = await resp.json();
    const unwrapped = unwrapMfdsResponse(data);
    if (unwrapped.headerFailed) {
      console.error(
        JSON.stringify({ event: "mfds_sync_result_code_error", endpoint: endpointTag, resultCode: unwrapped.resultCode }),
      );
      return { items: [], totalCount: 0, failed: true };
    }
    return {
      items: unwrapped.items,
      totalCount: unwrapped.totalCount,
      failed: false,
    };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "mfds_sync_fetch_error",
        endpoint: endpointTag,
        error: redactMfdsError(err instanceof Error ? err.message : String(err)),
      }),
    );
    return { items: [], totalCount: 0, failed: true };
  }
}

interface ExistingMasterSnap {
  item_name: string;
  stem: string;
  form_cat: string;
  dosage_key: string;
  ingr_name: string;
  drug_class: string;
  pill_image_url: string | null;
  permit_date: string | null;
}

async function loadExistingMasterRowsBySeq(
  db: D1Database,
  itemSeqs: string[],
): Promise<Map<string, ExistingMasterSnap>> {
  const map = new Map<string, ExistingMasterSnap>();
  if (itemSeqs.length === 0) return map;
  const chunkSize = 80;
  const statements: D1PreparedStatement[] = [];
  for (let i = 0; i < itemSeqs.length; i += chunkSize) {
    const chunk = itemSeqs.slice(i, i + chunkSize);
    const placeholders = chunk.map((_, idx) => `?${idx + 1}`).join(", ");
    statements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, form_cat, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE item_seq IN (${placeholders})`,
        )
        .bind(...chunk),
    );
  }
  const batchResults =
    statements.length === 1
      ? [await statements[0].all<ExistingMasterSnap & { item_seq: string }>()]
      : await db.batch<ExistingMasterSnap & { item_seq: string }>(statements);
  for (const res of batchResults) {
    for (const row of res.results ?? []) {
      map.set(row.item_seq, row);
    }
  }
  return map;
}

async function syncDrugMasterRollingChunk(env: WorkerEnv): Promise<void> {
  const db = env.PILL_LIGHT_DB;
  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const nowIso = new Date().toISOString();

  // 1) Pill metadata chunk (12 pages = 1,200 rows/day)
  const pillCursor = await fetchSyncCursor(db, SYNC_KEY_PILL_CURSOR);
  const pillPageNums = Array.from({ length: ROLLING_PILL_PAGES_PER_TICK }, (_, i) => pillCursor + i);
  const pillResults = await Promise.all(
    pillPageNums.map((pageNo) =>
      fetchMfdsPageWithTotal(
        `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03?serviceKey=${svcKey}&pageNo=${pageNo}&numOfRows=100&type=json`,
        8000,
        "sync_pill",
      ),
    ),
  );
  const pillTotal = pillResults.find((r) => r.totalCount > 0)?.totalCount ?? 0;
  const pillItems = pillResults.flatMap((r) => r.items);
  const pillSeqs = Array.from(new Set(pillItems.map((it) => str(it.ITEM_SEQ)).filter(Boolean)));
  const existingForPill = await loadExistingMasterRowsBySeq(db, pillSeqs);
  const pillUpdates: D1PreparedStatement[] = [];
  for (const item of pillItems) {
    const itemSeq = str(item.ITEM_SEQ);
    if (!itemSeq) continue;
    const prev = existingForPill.get(itemSeq);
    if (!prev) continue;
    const imageUrl = str(item.ITEM_IMAGE) || null;
    const className = normalizeDrugClassLabel(str(item.CLASS_NAME));
    const nextImage = imageUrl ?? prev.pill_image_url;
    const nextClass = className || prev.drug_class;
    if (nextImage !== prev.pill_image_url || nextClass !== prev.drug_class) {
      pillUpdates.push(
        db
          .prepare(
            `UPDATE drug_master
             SET pill_image_url = ?1, drug_class = ?2, updated_at = ?3
             WHERE item_seq = ?4`,
          )
          .bind(nextImage, nextClass, nowIso, itemSeq),
      );
    }
  }
  for (let i = 0; i < pillUpdates.length; i += 100) {
    await db.batch(pillUpdates.slice(i, i + 100));
  }
  const pillMaxPage = pillTotal > 0 ? Math.ceil(pillTotal / 100) : 0;
  const pillAnyFailed = pillResults.some((r) => r.failed);
  if (!pillAnyFailed && pillMaxPage > 0) {
    const nextPillCursor = pillCursor + ROLLING_PILL_PAGES_PER_TICK > pillMaxPage
      ? 1
      : pillCursor + ROLLING_PILL_PAGES_PER_TICK;
    await saveSyncCursor(db, SYNC_KEY_PILL_CURSOR, nextPillCursor, pillTotal);
  }

  // 2) Product permit chunk (20 pages = 2,000 rows/day)
  const permitCursor = await fetchSyncCursor(db, SYNC_KEY_PERMIT_CURSOR);
  const permitPageNums = Array.from({ length: ROLLING_PERMIT_PAGES_PER_TICK }, (_, i) => permitCursor + i);
  const permitResults = await Promise.all(
    permitPageNums.map((pageNo) =>
      fetchMfdsPageWithTotal(
        `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&pageNo=${pageNo}&numOfRows=100&type=json`,
        8000,
        "sync_permit",
      ),
    ),
  );
  const permitTotal = permitResults.find((r) => r.totalCount > 0)?.totalCount ?? 0;
  const permitItems = permitResults.flatMap((r) => r.items);
  const permitSeqs = Array.from(new Set(permitItems.map((it) => str(it.ITEM_SEQ)).filter(Boolean)));
  const existingForPermit = await loadExistingMasterRowsBySeq(db, permitSeqs);
  const permitWrites: D1PreparedStatement[] = [];
  let deletedCount = 0;
  let upsertedCount = 0;

  for (const item of permitItems) {
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName) continue;
    const cancelDate = str(item.CANCEL_DATE);
    const cancelName = str(item.CANCEL_NAME);
    const isCancelled = Boolean(cancelDate || (cancelName && cancelName !== "정상") || isExportOnlyDrugName(itemName));
    const prev = existingForPermit.get(itemSeq);

    if (isCancelled) {
      if (prev) {
        permitWrites.push(db.prepare("DELETE FROM drug_master WHERE item_seq = ?1").bind(itemSeq));
        permitWrites.push(db.prepare("DELETE FROM drug_dur_info WHERE item_seq = ?1").bind(itemSeq));
        permitWrites.push(db.prepare("DELETE FROM drugs WHERE item_seq = ?1").bind(itemSeq));
        deletedCount += 1;
      }
      continue;
    }

    const ingrName = str(item.ITEM_INGR_NAME)
      .split("/")
      .map((s) => s.trim())
      .filter(Boolean)
      .slice(0, 6)
      .join("·");
    const drugClass = normalizeDrugClassLabel(str(item.PRDUCT_TYPE));
    const imgUrl = str(item.BIG_PRDT_IMG_URL) || null;
    const permitDate = str(item.ITEM_PERMIT_DATE) || null;

    const effectiveIngr = ingrName || prev?.ingr_name || "";
    const effectiveClass = prev?.drug_class || drugClass;
    const effectiveImg = prev?.pill_image_url || imgUrl;
    const effectivePermitDate = permitDate || prev?.permit_date || null;

    const idx = buildMasterIndexFields(itemName);
    if (
      prev &&
      prev.item_name === itemName &&
      prev.stem === idx.stem &&
      prev.form_cat === idx.formCat &&
      prev.dosage_key === idx.dosageKey &&
      prev.ingr_name === effectiveIngr &&
      prev.drug_class === effectiveClass &&
      prev.pill_image_url === effectiveImg &&
      prev.permit_date === effectivePermitDate
    ) {
      continue;
    }
    permitWrites.push(
      db
        .prepare(
          `INSERT INTO drug_master (
             item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
             vowels, choseong, jamo, ingr_name, drug_class, pill_image_url, permit_date, updated_at
           ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15)
           ON CONFLICT(item_seq) DO UPDATE SET
             item_name = excluded.item_name,
             stem = excluded.stem,
             stem_len = excluded.stem_len,
             form_cat = excluded.form_cat,
             is_er = excluded.is_er,
             dosage_key = excluded.dosage_key,
             vowels = excluded.vowels,
             choseong = excluded.choseong,
             jamo = excluded.jamo,
             ingr_name = CASE WHEN excluded.ingr_name != '' THEN excluded.ingr_name ELSE drug_master.ingr_name END,
             drug_class = CASE WHEN drug_master.drug_class != '' THEN drug_master.drug_class ELSE excluded.drug_class END,
             pill_image_url = COALESCE(drug_master.pill_image_url, excluded.pill_image_url),
             permit_date = COALESCE(excluded.permit_date, drug_master.permit_date),
             updated_at = excluded.updated_at`,
        )
        .bind(
          itemSeq,
          itemName,
          idx.stem,
          idx.stemLen,
          idx.formCat,
          idx.isEr,
          idx.dosageKey,
          idx.vowels,
          idx.choseong,
          idx.jamo,
          effectiveIngr,
          effectiveClass,
          effectiveImg,
          effectivePermitDate,
          nowIso,
        ),
    );
    upsertedCount += 1;
  }

  for (let i = 0; i < permitWrites.length; i += 100) {
    await db.batch(permitWrites.slice(i, i + 100));
  }

  const permitMaxPage = permitTotal > 0 ? Math.ceil(permitTotal / 100) : 0;
  const permitAnyFailed = permitResults.some((r) => r.failed);
  if (!permitAnyFailed && permitMaxPage > 0) {
    const nextPermitCursor = permitCursor + ROLLING_PERMIT_PAGES_PER_TICK > permitMaxPage
      ? 1
      : permitCursor + ROLLING_PERMIT_PAGES_PER_TICK;
    await saveSyncCursor(db, SYNC_KEY_PERMIT_CURSOR, nextPermitCursor, permitTotal);
  }

  console.log(
    JSON.stringify({
      event: "cron_drug_master_synced",
      pillCursor,
      pillUpdates: pillUpdates.length,
      permitCursor,
      upsertedCount,
      deletedCount,
      pillTotal,
      permitTotal,
    }),
  );
}

async function syncEfcyMasterRollingChunk(env: WorkerEnv): Promise<void> {
  const db = env.PILL_LIGHT_DB;
  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const nowIso = new Date().toISOString();
  const cursor = await fetchSyncCursor(db, SYNC_KEY_EFCY_CURSOR);
  const pageNums = Array.from({ length: ROLLING_EFCY_PAGES_PER_TICK }, (_, i) => cursor + i);
  const results = await Promise.all(
    pageNums.map((pageNo) =>
      fetchMfdsPageWithTotal(
        `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&pageNo=${pageNo}&numOfRows=100&type=json`,
        8000,
        "sync_efcy",
      ),
    ),
  );
  const totalCount = results.find((r) => r.totalCount > 0)?.totalCount ?? 0;
  const aggBySeq = aggregateEfcyItems(results.flatMap((r) => r.items));

  const seqs = Array.from(aggBySeq.keys());
  const existingMap = new Map<string, DrugDurInfoRow>();
  if (seqs.length > 0) {
    const readStmts: D1PreparedStatement[] = [];
    for (let i = 0; i < seqs.length; i += 80) {
      const chunk = seqs.slice(i, i + 80);
      const placeholders = chunk.map((_, idx) => `?${idx + 1}`).join(", ");
      readStmts.push(
        db
          .prepare(
            `SELECT item_seq, ingr_codes, ingr_kor_name, efficacy_group FROM drug_dur_info WHERE item_seq IN (${placeholders})`,
          )
          .bind(...chunk),
      );
    }
    const readResults =
      readStmts.length === 1
        ? [await readStmts[0].all<DrugDurInfoRow>()]
        : await db.batch<DrugDurInfoRow>(readStmts);
    for (const res of readResults) {
      for (const row of res.results ?? []) {
        existingMap.set(row.item_seq, row);
      }
    }
  }

  const writes: D1PreparedStatement[] = [];
  for (const [itemSeq, agg] of aggBySeq.entries()) {
    const prev = existingMap.get(itemSeq);
    const nextCodes = mergePipeIngredientCodes(prev?.ingr_codes, agg.codes);
    const nextKor = prev?.ingr_kor_name || Array.from(agg.kor).slice(0, 6).join("·");
    const nextEff = agg.effGroup || prev?.efficacy_group || "";
    if (
      prev &&
      prev.ingr_codes === nextCodes &&
      prev.ingr_kor_name === nextKor &&
      prev.efficacy_group === nextEff
    ) {
      continue;
    }
    writes.push(
      db
        .prepare(
          `INSERT INTO drug_dur_info (item_seq, ingr_codes, ingr_kor_name, efficacy_group, updated_at)
           VALUES (?1, ?2, ?3, ?4, ?5)
           ON CONFLICT(item_seq) DO UPDATE SET
             ingr_codes = excluded.ingr_codes,
             ingr_kor_name = excluded.ingr_kor_name,
             efficacy_group = excluded.efficacy_group,
             updated_at = excluded.updated_at`,
        )
        .bind(itemSeq, nextCodes, nextKor, nextEff, nowIso),
    );
  }
  for (let i = 0; i < writes.length; i += 100) {
    await db.batch(writes.slice(i, i + 100));
  }

  const maxPage = totalCount > 0 ? Math.ceil(totalCount / 100) : 0;
  const anyFailed = results.some((r) => r.failed);
  if (!anyFailed && maxPage > 0) {
    const nextCursor = cursor + ROLLING_EFCY_PAGES_PER_TICK > maxPage ? 1 : cursor + ROLLING_EFCY_PAGES_PER_TICK;
    await saveSyncCursor(db, SYNC_KEY_EFCY_CURSOR, nextCursor, totalCount);
  }
  console.log(
    JSON.stringify({
      event: "cron_efcy_synced",
      cursor,
      updatedCount: writes.length,
      totalCount,
    }),
  );
}

async function syncDurContraindicationRules(env: WorkerEnv, scheduledTimeMs: number): Promise<void> {
  const db = env.PILL_LIGHT_DB;
  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const nowIso = new Date(scheduledTimeMs).toISOString();
  const baseUrl = `https://apis.data.go.kr/1471000/DURIrdntInfoService03/getUsjntTabooInfoList02?serviceKey=${svcKey}&numOfRows=100&type=json`;

  const probe = await fetch(`${baseUrl}&pageNo=1`, { signal: AbortSignal.timeout(8000) });
  if (probe.status === 403 || probe.status === 401) {
    console.log(JSON.stringify({ event: "cron_dur_rules_skipped_unregistered", status: probe.status }));
    return;
  }
  if (!probe.ok) {
    console.error(JSON.stringify({ event: "cron_dur_rules_http_error", status: probe.status }));
    return;
  }
  const firstUnwrapped = unwrapMfdsResponse(await probe.json());
  if (firstUnwrapped.headerFailed) {
    console.error(
      JSON.stringify({ event: "cron_dur_rules_header_error", resultCode: firstUnwrapped.resultCode }),
    );
    return;
  }
  const totalCount = firstUnwrapped.totalCount;
  const totalPages = Math.ceil(totalCount / 100);
  if (totalPages <= 0) return;

  // 1-page change-detection fast skip: on non-first Sundays of the month, skip fetching remaining pages
  // when totalCount matches the last synced snapshot (1 fetch, 0 D1 writes).
  const isFirstSundayOfMonth = new Date(scheduledTimeMs).getUTCDate() <= 7;
  const flags = await loadDurReadyFlags(db);
  const prevRawTotalRow = await db
    .prepare("SELECT total_count FROM sync_state WHERE sync_key = ?1")
    .bind(SYNC_KEY_DUR_RAW_TOTAL)
    .first<{ total_count: number }>();
  const prevRawTotal = Number(prevRawTotalRow?.total_count ?? 0);
  if (!isFirstSundayOfMonth && flags.durMasterReady && prevRawTotal > 0 && totalCount === prevRawTotal) {
    console.log(JSON.stringify({ event: "cron_dur_rules_unchanged_skipped", totalCount }));
    return;
  }

  const allItems: Array<Record<string, unknown>> = [...firstUnwrapped.items];
  for (let start = 2; start <= totalPages; start += 6) {
    const batchPages = Array.from({ length: Math.min(6, totalPages - start + 1) }, (_, idx) => start + idx);
    const batchRes = await Promise.all(
      batchPages.map((pageNo) => fetchMfdsPageWithTotal(`${baseUrl}&pageNo=${pageNo}`, 8000, "sync_dur_ingr")),
    );
    if (batchRes.some((r) => r.failed)) {
      console.error(JSON.stringify({ event: "cron_dur_rules_aborted_partial_failure", start }));
      return;
    }
    for (const r of batchRes) allItems.push(...r.items);
  }

  const snapshot = buildDurContraindicationSnapshot(allItems, false);
  const nextRules = snapshot.rules;
  if (nextRules.size < DUR_MIN_AUTHORITATIVE_PAIRS) {
    console.error(
      JSON.stringify({ event: "cron_dur_rules_aborted_floor_guard", parsedPairs: nextRules.size }),
    );
    return;
  }

  const existingRes = await db
    .prepare("SELECT ingr_code_a, ingr_code_b, reason FROM dur_rules WHERE rule_type = 'CONTRAINDICATION'")
    .all<DurRuleRow>();
  const existingMap = new Map<string, string>();
  for (const r of existingRes.results ?? []) {
    existingMap.set(`${r.ingr_code_a}|${r.ingr_code_b}`, r.reason);
  }

  if (existingMap.size > 0 && nextRules.size < Math.floor(existingMap.size * DUR_MAX_SHRINK_RATIO)) {
    console.error(
      JSON.stringify({
        event: "cron_dur_rules_aborted_shrink_guard",
        existingPairs: existingMap.size,
        parsedPairs: nextRules.size,
      }),
    );
    return;
  }

  const diffWrites: D1PreparedStatement[] = [];
  let addedNewPair = false;
  for (const [key, pair] of nextRules.entries()) {
    const prevReason = existingMap.get(key);
    if (prevReason === undefined) addedNewPair = true;
    if (prevReason !== pair.reason) {
      diffWrites.push(
        db
          .prepare(
            `INSERT INTO dur_rules (ingr_code_a, ingr_code_b, rule_type, severity, reason)
             VALUES (?1, ?2, 'CONTRAINDICATION', 'DANGER', ?3)
             ON CONFLICT(ingr_code_a, ingr_code_b, rule_type) DO UPDATE SET reason = excluded.reason`,
          )
          .bind(pair.codeA, pair.codeB, pair.reason),
      );
    }
  }
  for (const key of existingMap.keys()) {
    if (!nextRules.has(key)) {
      const [codeA, codeB] = key.split("|");
      diffWrites.push(
        db
          .prepare(
            "DELETE FROM dur_rules WHERE ingr_code_a = ?1 AND ingr_code_b = ?2 AND rule_type = 'CONTRAINDICATION'",
          )
          .bind(codeA, codeB),
      );
    }
  }
  for (let i = 0; i < diffWrites.length; i += 100) {
    await db.batch(diffWrites.slice(i, i + 100));
  }

  if (addedNewPair) {
    // Invalidate cached DUR_NONE_* rows via range scan so drugs affected by newly added rules re-resolve.
    await db
      .prepare("DELETE FROM drugs WHERE ingr_code >= 'DUR_NONE_' AND ingr_code < 'DUR_NONE`'")
      .run();
  }

  await saveSyncCursor(db, SYNC_KEY_DUR_RAW_TOTAL, 1, totalCount);
  if (!flags.durMasterReady) {
    await saveSyncCursor(db, SYNC_KEY_DUR_READY, 1, nextRules.size);
    if (isTestMockD1(db)) {
      durReadyFlagsWeakCache.delete(db);
    } else {
      durReadyFlagsModuleCache = null;
    }
  }

  console.log(
    JSON.stringify({
      event: "cron_dur_rules_synced",
      totalCount,
      totalPairs: nextRules.size,
      diffCount: diffWrites.length,
      addedNewPair,
      isFirstSundayOfMonth,
    }),
  );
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
      "Cache-Control": "private, no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}
