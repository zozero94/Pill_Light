/**
 * 약신호등 (PillLight) — Cloudflare Workers Free-Tier Edge Proxy
 *
 * - Keeps GEMINI_API_KEY and MFDS_SERVICE_KEY strictly in Workers Secrets.
 * - Enforces per-device daily scan quota in Cloudflare D1.
 * - Uses Gemini Interactions REST API (store: false) with model fallback.
 * - Enriches extracted drug names via D1 7-day cache + live MFDS OpenAPI.
 */

import { DurableObject } from "cloudflare:workers";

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
  imageBase64?: string;
  mimeType?: string;
}

interface GeminiGroundedDrugItem {
  printed_name: string;
  evidence_line: string;
  source_section: "PRESCRIBED_LIST" | "CAUTION_NOTE" | "INGREDIENT_DESC" | "OTHER";
  is_uncertain: boolean;
}

interface GeminiExtractedPrescription {
  is_pharmacy_bag: boolean;
  visible_text: string;
  drugs: GeminiGroundedDrugItem[];
  daily_count: number;
  total_days: number;
  meal_relation: string;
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
  latencyMs: number;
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

const DAILY_SCAN_LIMIT = 30;
const MAX_BODY_CHARS = 5_000_000;
const MAX_DRUGS_PER_BAG = 8;
const CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000;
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
        return await handleDrugSearch(url, env, ctx);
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
    // Prune stale daily quota rows older than 7 days to keep D1 compact
    const cutoff = kstDateString(Date.now() - 7 * 24 * 60 * 60 * 1000);
    await env.PILL_LIGHT_DB.prepare("DELETE FROM scan_quotas WHERE kst_date < ?1")
      .bind(cutoff)
      .run();
    console.log(JSON.stringify({ event: "cron_quota_pruned", cutoff }));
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

  let parsedBody: BagParseRequest;
  try {
    parsedBody = JSON.parse(rawBody) as BagParseRequest;
  } catch {
    return jsonResponse({ error: "invalid_json", message: "요청 형식이 올바르지 않아요." }, 400);
  }

  const rawBase64 = (parsedBody.imageBase64 ?? "").trim();
  const cleanBase64 = rawBase64.includes(",") ? rawBase64.slice(rawBase64.indexOf(",") + 1) : rawBase64;
  if (!cleanBase64 || cleanBase64.length < 32) {
    return jsonResponse({ error: "missing_image", message: "촬영된 사진 데이터가 비어 있어요." }, 400);
  }

  const mimeType =
    parsedBody.mimeType === "image/png" || parsedBody.mimeType === "image/webp"
      ? parsedBody.mimeType
      : "image/jpeg";

  const deviceKey =
    request.headers.get("X-Device-Id")?.trim() ||
    request.headers.get("CF-Connecting-IP")?.trim() ||
    "anonymous";
  const deviceHash = await sha256Hex(deviceKey);
  const kstDate = kstDateString(Date.now());

  const allowed = await checkAndIncrementQuota(env.PILL_LIGHT_DB, deviceHash, kstDate);
  if (!allowed) {
    console.log(JSON.stringify({ event: "bag_parse_quota_exceeded", kstDate }));
    return jsonResponse(
      {
        error: "daily_quota_exceeded",
        message: `오늘 무료 약봉투 스캔 한도(${DAILY_SCAN_LIMIT}회)를 모두 사용했어요.`,
      },
      429,
    );
  }

  const extracted = await extractWithGeoRouting(request, env, deviceHash, cleanBase64, mimeType);
  if (!extracted) {
    console.error(JSON.stringify({ event: "bag_parse_gemini_failed", latencyMs: Date.now() - startedAt }));
    return jsonResponse(
      {
        error: "ai_unavailable",
        message: "지금 약봉투 분석 서버가 혼잡해요. 잠시 후 다시 촬영해 주세요.",
      },
      503,
    );
  }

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

  const enrichedResults = await Promise.all(
    uniqueNames.map((name) => resolveAndEnrichDrug(name, env, ctx)),
  );

  const drugs = enrichedResults.map((r) => r.drug);
  const pairMap = new Map<string, ContraindicationPairDto>();
  for (const r of enrichedResults) {
    for (const pair of r.contraindications) {
      const key = `${pair.codeA}|${pair.codeB}`;
      if (!pairMap.has(key)) pairMap.set(key, pair);
    }
  }

  const ingredientCodes = Array.from(
    new Set(drugs.map((d) => d.ingredientCode).filter((c) => c && !c.startsWith("OCR_"))),
  );
  if (ingredientCodes.length > 0) {
    const cachedPairs = await fetchCachedContraindications(env.PILL_LIGHT_DB, ingredientCodes);
    for (const pair of cachedPairs) {
      const key = `${pair.codeA}|${pair.codeB}`;
      if (!pairMap.has(key)) pairMap.set(key, pair);
    }
  }

  const dailyCount = clampInt(extracted.result.daily_count, 1, 4, 3);
  const totalDays = clampInt(extracted.result.total_days, 1, 90, 3);
  const mealRelation = (extracted.result.meal_relation || "식후 30분").trim().slice(0, 30);

  const latencyMs = Date.now() - startedAt;
  const mfdsMatchedCount = drugs.filter((d) => !d.itemSeq.startsWith("ocr_")).length;
  const unmatchedFallbackCount = drugs.length - mfdsMatchedCount;
  const mfdsBrandMismatchBlockedCount = enrichedResults.filter((r) => r.brandMismatchBlocked).length;
  const diagnostics: ParseDiagnosticsDto = {
    modelUsed: extracted.model,
    rawCandidateCount: verification.rawCandidateCount,
    acceptedCount: drugs.length,
    droppedCautionCount: verification.droppedCautionCount,
    droppedUngroundedCount: verification.droppedUngroundedCount,
    mfdsMatchedCount,
    unmatchedFallbackCount,
    mfdsBrandMismatchBlockedCount,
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
  url: URL,
  env: WorkerEnv,
  ctx: ExecutionContext,
): Promise<Response> {
  const q = (url.searchParams.get("q") ?? "").trim();
  if (!q) {
    return jsonResponse({ items: [] }, 200);
  }

  const { results } = await env.PILL_LIGHT_DB.prepare(
    `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
            caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
     FROM drugs
     WHERE item_name LIKE ?1 OR choseong LIKE ?1
     ORDER BY updated_at DESC
     LIMIT 20`,
  )
    .bind(`%${q}%`)
    .all<DrugRow>();

  const items: DrugSummaryDto[] = (results ?? []).map(rowToDrugDto);
  const seenSeq = new Set(items.map((item) => item.itemSeq));

  // On-demand MFDS lookup for full Hangul queries when D1 cache has few matches
  if (items.length < 3 && /[가-힣]{2,}/.test(q) && env.MFDS_SERVICE_KEY) {
    const mfdsItems = await searchMfdsPillsByName(env.MFDS_SERVICE_KEY, q, 6);
    const toCache: DrugSummaryDto[] = [];
    for (const pill of mfdsItems) {
      if (!seenSeq.has(pill.itemSeq)) {
        seenSeq.add(pill.itemSeq);
        items.push(pill);
        toCache.push(pill);
      }
    }
    if (toCache.length > 0) {
      ctx.waitUntil(upsertDrugsToD1(env.PILL_LIGHT_DB, toCache));
    }
  }

  return jsonResponse({ items: items.slice(0, 20) }, 200);
}

async function checkAndIncrementQuota(
  db: D1Database,
  deviceHash: string,
  kstDate: string,
): Promise<boolean> {
  const row = await db
    .prepare("SELECT scan_count FROM scan_quotas WHERE device_hash = ?1 AND kst_date = ?2")
    .bind(deviceHash, kstDate)
    .first<{ scan_count: number }>();

  if (row && row.scan_count >= DAILY_SCAN_LIMIT) {
    return false;
  }

  await db
    .prepare(
      `INSERT INTO scan_quotas (device_hash, kst_date, scan_count)
       VALUES (?1, ?2, 1)
       ON CONFLICT(device_hash, kst_date)
       DO UPDATE SET scan_count = scan_count + 1`,
    )
    .bind(deviceHash, kstDate)
    .run();
  return true;
}

async function extractWithGeoRouting(
  request: Request,
  env: WorkerEnv,
  deviceHash: string,
  cleanBase64: string,
  mimeType: string,
): Promise<{ model: string; result: GeminiExtractedPrescription } | null> {
  const colo = String((request.cf as { colo?: unknown } | undefined)?.colo ?? "").toUpperCase();

  const callUsWestProxy = async (): Promise<{ model: string; result: GeminiExtractedPrescription } | null> => {
    if (!env.GEMINI_PROXY) return null;
    const shard = `wnam-${deviceHash.slice(0, 1) || "0"}`;
    const stub = env.GEMINI_PROXY.getByName(shard, {
      locationHint: "wnam",
      retry: { maxRetries: 1, timeoutMs: 25_000 },
    });
    return await stub.extractBag(cleanBase64, mimeType);
  };

  if (GEO_RESTRICTED_COLOS.has(colo) && env.GEMINI_PROXY) {
    console.log(JSON.stringify({ event: "gemini_geo_proxy_routed", colo }));
    return await callUsWestProxy();
  }

  const direct = await extractPrescriptionWithGemini(env.GEMINI_API_KEY, cleanBase64, mimeType);
  if (direct.extracted) {
    return direct.extracted;
  }
  if (direct.lastHttpStatus === 400 && env.GEMINI_PROXY) {
    console.log(JSON.stringify({ event: "gemini_geo_proxy_fallback", colo }));
    return await callUsWestProxy();
  }
  return null;
}

async function extractPrescriptionWithGemini(
  apiKey: string,
  cleanBase64: string,
  mimeType: string,
): Promise<{ extracted: { model: string; result: GeminiExtractedPrescription } | null; lastHttpStatus: number }> {
  const systemInstruction =
    "당신은 한국 약봉투 OCR 검증기입니다. 사진에 실제로 인쇄된 글자만 읽고 절대 추측하거나 없는 상표명을 지어내지 마세요. " +
    "특히 복약 주의사항 문구(예: '타이레놀 등 타 진통제와 중복 복용 금지', '아스피린 복용 환자 주의')에 예시로 적힌 약이나 성분 설명은 조제 약품이 아니므로 반드시 CAUTION_NOTE 또는 INGREDIENT_DESC로 분류하세요. " +
    "사진에 성분명(예: 아세트아미노펜)만 적혀 있을 때 임의의 유명 상표명(예: 타이레놀)으로 바꾸지 마세요.";

  const prompt =
    "1) 이 사진이 실제로 글자가 읽히는 한국 약국 약봉투·처방전 사진인지 is_pharmacy_bag(boolean)로 판별하세요. 빈 이미지·흐린 사진·약봉투가 아닌 사진이면 반드시 false로 하고 drugs를 빈 배열로 반환하세요.\n" +
    "2) 사진에서 실제로 눈에 보이는 인쇄 글자만 추측 없이 visible_text에 그대로 전사하세요.\n" +
    "3) 조제된 의약품 목록을 drugs 배열에 추출하세요. 각 항목은 printed_name(용량 mg 포함, 수량 '1정/1캡슐' 제외), evidence_line(해당 약 이름이 적힌 visible_text의 원본 한 줄 그대로), source_section(PRESCRIBED_LIST | CAUTION_NOTE | INGREDIENT_DESC | OTHER), is_uncertain(흐리거나 추측이 섞였으면 true)을 채우세요.\n" +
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
              source_section: {
                type: "string",
                enum: ["PRESCRIBED_LIST", "CAUTION_NOTE", "INGREDIENT_DESC", "OTHER"],
              },
              is_uncertain: { type: "boolean" },
            },
            required: ["printed_name", "evidence_line", "source_section", "is_uncertain"],
          },
        },
        daily_count: { type: "integer" },
        total_days: { type: "integer" },
        meal_relation: { type: "string" },
      },
      required: ["is_pharmacy_bag", "visible_text", "drugs", "daily_count", "total_days", "meal_relation"],
    },
  };

  let lastHttpStatus = 0;

  for (const model of GEMINI_MODELS) {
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
        signal: AbortSignal.timeout(18_000),
      });

      if (!resp.ok) {
        lastHttpStatus = resp.status;
        const errorSnippet = (await resp.text().catch(() => "")).slice(0, 160);
        console.error(
          JSON.stringify({
            event: "gemini_http_error",
            model,
            status: resp.status,
            errorSnippet,
          }),
        );
        if (resp.status === 404 || resp.status === 429 || resp.status >= 500) {
          continue;
        }
        return { extracted: null, lastHttpStatus };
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
      const parsed = JSON.parse(rawJson) as GeminiExtractedPrescription;
      return { extracted: { model, result: parsed }, lastHttpStatus: 200 };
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
  return { extracted: null, lastHttpStatus };
}

const CAUTION_LINE_REGEX =
  /(중복\s*복용|병용\s*금지|함께\s*(복용|드시)|복용하지\s*마|드시지\s*마|피하세|주의하세|삼가세|등과\s*함께|등의?\s*(해열|진통|감기)|예\s*[:：]|성분이?\s*포함)/;

function verifyExtractedDrugs(result: GeminiExtractedPrescription): {
  acceptedNames: string[];
  rawCandidateCount: number;
  droppedCautionCount: number;
  droppedUngroundedCount: number;
} {
  const candidates = Array.isArray(result.drugs) ? result.drugs : [];
  const rawCandidateCount = candidates.length;
  const compactVisible = compactHangulAlnum(result.visible_text ?? "");

  // Gate 1: Reject blank, blurry, or non-pharmacy-bag images
  if (!result.is_pharmacy_bag || compactVisible.length < 6) {
    return {
      acceptedNames: [],
      rawCandidateCount,
      droppedCautionCount: 0,
      droppedUngroundedCount: rawCandidateCount,
    };
  }

  let droppedCautionCount = 0;
  let droppedUngroundedCount = 0;
  const accepted: string[] = [];
  const seenStems = new Set<string>();

  for (const item of candidates) {
    if (!item || typeof item.printed_name !== "string") continue;

    // Gate 2: Only accept prescribed drug list entries with high certainty
    if (item.source_section !== "PRESCRIBED_LIST") {
      droppedCautionCount += 1;
      continue;
    }
    if (item.is_uncertain) {
      droppedUngroundedCount += 1;
      continue;
    }

    // Gate 4: Drop items whose evidence line is a warning/boilerplate sentence
    const evidenceLine = (item.evidence_line ?? "").trim();
    if (CAUTION_LINE_REGEX.test(evidenceLine)) {
      droppedCautionCount += 1;
      continue;
    }

    // Gate 3: Deterministic verbatim grounding against visible_text & evidence_line
    const cleanName = sanitizeDrugName(item.printed_name);
    const stem = extractCoreProductStem(cleanName);
    const compactEvidence = compactHangulAlnum(evidenceLine);
    if (
      cleanName.length < 2 ||
      stem.length < 2 ||
      !compactVisible.includes(stem) ||
      !compactEvidence.includes(stem)
    ) {
      droppedUngroundedCount += 1;
      continue;
    }

    if (!seenStems.has(stem)) {
      seenStems.add(stem);
      accepted.push(cleanName);
    }
  }

  return {
    acceptedNames: accepted,
    rawCandidateCount,
    droppedCautionCount,
    droppedUngroundedCount,
  };
}

function compactHangulAlnum(text: string): string {
  return text.replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
}

function extractCoreProductStem(name: string): string {
  const beforeParen = name.split("(")[0] ?? name;
  const withoutDosage = beforeParen
    .replace(/\d+(\.\d+)?\s*(mg|mcg|g|ml|mL|밀리그램|밀리그람|그램|정|캡슐|포|회)/gi, "")
    .trim();
  const withoutForm = withoutDosage.replace(
    /(이알서방정|서방정|장용정|연질캡슐|경질캡슐|캡슐|과립|현탁액|시럽|산|정)$/,
    "",
  );
  const candidate = withoutForm.trim().length >= 2 ? withoutForm : withoutDosage;
  return compactHangulAlnum(candidate);
}

function isVerifiedProductNameMatch(scannedRawName: string, candidateItemName: string): boolean {
  const scannedStem = extractCoreProductStem(scannedRawName);
  const candidateStem = extractCoreProductStem(candidateItemName);
  if (scannedStem.length < 2 || candidateStem.length < 2) return false;
  return candidateStem.startsWith(scannedStem) || scannedStem.startsWith(candidateStem);
}

function findVerifiedMfdsItem(
  res: PromiseSettledResult<Array<Record<string, unknown>>>,
  rawName: string,
): Record<string, unknown> | undefined {
  return allOf(res).find((item) => isVerifiedProductNameMatch(rawName, str(item.ITEM_NAME)));
}

async function resolveAndEnrichDrug(
  rawName: string,
  env: WorkerEnv,
  ctx: ExecutionContext,
): Promise<{
  drug: DrugSummaryDto;
  contraindications: ContraindicationPairDto[];
  brandMismatchBlocked: boolean;
}> {
  const baseQuery = stripDosageSuffix(rawName);
  const cached = await env.PILL_LIGHT_DB.prepare(
    `SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy,
            caution_tag, pill_image_url, is_extended_release, catalog_revision, updated_at
     FROM drugs
     WHERE item_name = ?1 OR item_name LIKE ?2
     ORDER BY CASE WHEN item_name = ?1 THEN 0 ELSE 1 END, updated_at DESC
     LIMIT 1`,
  )
    .bind(rawName, `${baseQuery}%`)
    .first<DrugRow>();

  if (cached && isCacheFresh(cached.updated_at) && isVerifiedProductNameMatch(rawName, cached.item_name)) {
    return { drug: rowToDrugDto(cached), contraindications: [], brandMismatchBlocked: false };
  }

  if (!env.MFDS_SERVICE_KEY) {
    return { drug: buildFallbackDrug(rawName), contraindications: [], brandMismatchBlocked: false };
  }

  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const queryTerm = encodeURIComponent(baseQuery);

  const [pillRes, durPrdRes, tabooRes, efcyRes, splitRes] = await Promise.allSettled([
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&item_name=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getDurPrdlstInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&itemName=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getUsjntTabooInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=20&itemName=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=5&itemName=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getSeobangjeongPartitnAtentInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=3&itemName=${queryTerm}&type=json`,
      4500,
    ),
  ]);

  const pillItem = findVerifiedMfdsItem(pillRes, rawName);
  const durPrdItem = findVerifiedMfdsItem(durPrdRes, rawName);
  const tabooItems = allOf(tabooRes).filter((item) => isVerifiedProductNameMatch(rawName, str(item.ITEM_NAME)));
  const tabooFirst = tabooItems[0];
  const efcyItem = findVerifiedMfdsItem(efcyRes, rawName);
  const splitItem = findVerifiedMfdsItem(splitRes, rawName);

  const itemSeq =
    str(pillItem?.ITEM_SEQ) ||
    str(durPrdItem?.ITEM_SEQ) ||
    str(tabooFirst?.ITEM_SEQ) ||
    str(efcyItem?.ITEM_SEQ);

  if (!itemSeq) {
    const hadUnverifiedCandidates = allOf(pillRes).length > 0 || allOf(durPrdRes).length > 0;
    return {
      drug: buildFallbackDrug(rawName),
      contraindications: [],
      brandMismatchBlocked: hadUnverifiedCandidates,
    };
  }

  const itemName =
    str(pillItem?.ITEM_NAME) ||
    str(durPrdItem?.ITEM_NAME) ||
    str(tabooFirst?.ITEM_NAME) ||
    rawName;

  const ingrCode =
    str(tabooFirst?.INGR_CODE) ||
    str(efcyItem?.INGR_CODE) ||
    `MFDS_${itemSeq}`;

  const ingrName =
    str(tabooFirst?.INGR_KOR_NAME) ||
    str(efcyItem?.INGR_NAME) ||
    parsePrimaryMaterialName(str(durPrdItem?.MATERIAL_NAME)) ||
    baseQuery;

  const efficacyGroup =
    str(efcyItem?.EFFECT_NAME) ||
    str(efcyItem?.SERS_NAME) ||
    str(pillItem?.CLASS_NAME) ||
    str(tabooFirst?.CLASS_NAME) ||
    "";

  const oneLineEfficacy =
    str(pillItem?.CLASS_NAME) ||
    str(efcyItem?.EFFECT_NAME) ||
    "처방약 (약봉투 복약안내 확인)";

  const formName = str(pillItem?.FORM_CODE_NAME) || str(splitItem?.FORM_CODE_NAME);
  const isExtendedRelease =
    Boolean(splitItem) || itemName.includes("서방") || formName.includes("서방");

  const cautionTag = isExtendedRelease ? "쪼개 먹기 금지" : null;
  const pillImageUrl = str(pillItem?.ITEM_IMAGE) || null;
  const catalogRevision =
    str(pillItem?.CHANGE_DATE) || str(durPrdItem?.CHANGE_DATE) || null;

  const drug: DrugSummaryDto = {
    itemSeq,
    name: itemName,
    ingredientCode: ingrCode,
    ingredientName: ingrName,
    efficacyGroup,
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

  ctx.waitUntil(
    Promise.all([
      upsertDrugsToD1(env.PILL_LIGHT_DB, [drug]),
      upsertDurRulesToD1(env.PILL_LIGHT_DB, contraindications),
    ]),
  );

  return { drug, contraindications, brandMismatchBlocked: false };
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
  const items = await fetchMfdsItems(url, 3500);
  const out: DrugSummaryDto[] = [];
  for (const item of items) {
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName) continue;
    const formName = str(item.FORM_CODE_NAME);
    const isExtendedRelease = itemName.includes("서방") || formName.includes("서방");
    const className = str(item.CLASS_NAME);
    out.push({
      itemSeq,
      name: itemName,
      ingredientCode: `MFDS_${itemSeq}`,
      ingredientName: stripDosageSuffix(itemName),
      efficacyGroup: className,
      oneLineEfficacy: className || "식약처 등록 의약품",
      cautionTag: isExtendedRelease ? "쪼개 먹기 금지" : null,
      isExtendedRelease,
      pillImageUrl: str(item.ITEM_IMAGE) || null,
      catalogRevision: str(item.CHANGE_DATE) || null,
    });
  }
  return out;
}

async function fetchMfdsItems(
  url: string,
  timeoutMs: number,
): Promise<Array<Record<string, unknown>>> {
  const resp = await fetch(url, { signal: AbortSignal.timeout(timeoutMs) });
  if (!resp.ok) return [];
  const data = (await resp.json()) as {
    body?: { items?: Array<Record<string, unknown>> | Record<string, unknown> };
  };
  const items = data?.body?.items;
  if (Array.isArray(items)) return items;
  if (items && typeof items === "object") return [items];
  return [];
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
           ingr_code = excluded.ingr_code,
           ingr_name = excluded.ingr_name,
           efficacy_group = excluded.efficacy_group,
           one_line_efficacy = excluded.one_line_efficacy,
           caution_tag = excluded.caution_tag,
           pill_image_url = COALESCE(excluded.pill_image_url, drugs.pill_image_url),
           is_extended_release = excluded.is_extended_release,
           catalog_revision = excluded.catalog_revision,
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
  const statements = pairs.slice(0, 40).map((pair) =>
    db
      .prepare(
        `INSERT INTO dur_rules (ingr_code_a, ingr_code_b, rule_type, severity, reason)
         VALUES (?1, ?2, 'CONTRAINDICATION', 'DANGER', ?3)
         ON CONFLICT(ingr_code_a, ingr_code_b, rule_type) DO UPDATE SET
           reason = excluded.reason`,
      )
      .bind(pair.codeA, pair.codeB, pair.reason),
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
       WHERE ingr_code_a IN (${placeholders}) OR ingr_code_b IN (${placeholders})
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

function buildFallbackDrug(rawName: string): DrugSummaryDto {
  const normalized = rawName.replace(/\s+/g, "").toUpperCase();
  const shortHash = Array.from(normalized).reduce((acc, ch) => (acc * 31 + ch.charCodeAt(0)) >>> 0, 7);
  return {
    itemSeq: `ocr_${shortHash.toString(16)}`,
    name: rawName,
    ingredientCode: `OCR_${shortHash.toString(16)}`,
    ingredientName: stripDosageSuffix(rawName),
    efficacyGroup: "",
    oneLineEfficacy: "처방약 (약봉투 복약안내 확인)",
    cautionTag: rawName.includes("서방") ? "쪼개 먹기 금지" : null,
    isExtendedRelease: rawName.includes("서방"),
    pillImageUrl: null,
    catalogRevision: null,
  };
}

function rowToDrugDto(row: DrugRow): DrugSummaryDto {
  return {
    itemSeq: row.item_seq,
    name: row.item_name,
    ingredientCode: row.ingr_code || `MFDS_${row.item_seq}`,
    ingredientName: row.ingr_name || row.item_name,
    efficacyGroup: row.efficacy_group || "",
    oneLineEfficacy: row.one_line_efficacy || "처방약 (약봉투 복약안내 확인)",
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

function sanitizeDrugName(raw: string): string {
  return raw
    .replace(/\s+/g, " ")
    .replace(/\s*(1정|2정|1캡슐|1포|1일\s*\d+회).*$/g, "")
    .trim();
}

function stripDosageSuffix(name: string): string {
  const cleaned = name
    .replace(/\([^)]*\)/g, "")
    .replace(/\d+(\.\d+)?\s*(mg|mcg|g|ml|mL|밀리그램|그램)/gi, "")
    .trim();
  return cleaned.length >= 2 ? cleaned : name.trim();
}

function parsePrimaryMaterialName(materialName: string): string {
  if (!materialName) return "";
  const segments = materialName.split(/[;/]/).map((s) => s.trim()).filter(Boolean);
  const names: string[] = [];
  for (const seg of segments) {
    const candidate = seg.includes("|")
      ? (seg.split("|").map((t) => t.trim()).filter(Boolean)[1] ?? "")
      : (seg.split(",").map((t) => t.trim()).filter(Boolean)[0] ?? "");
    const cleaned = candidate.replace(/\s+/g, " ").trim();
    if (
      cleaned.length >= 2 &&
      !/^(KP|USP|BP|JP|NF|EP|밀리그램|그램|mg|g|\d+(\.\d+)?)$/i.test(cleaned) &&
      !names.includes(cleaned)
    ) {
      names.push(cleaned);
    }
    if (names.length >= 2) break;
  }
  return names.join("·");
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

function firstOf(
  res: PromiseSettledResult<Array<Record<string, unknown>>>,
): Record<string, unknown> | undefined {
  return res.status === "fulfilled" ? res.value[0] : undefined;
}

function allOf(
  res: PromiseSettledResult<Array<Record<string, unknown>>>,
): Array<Record<string, unknown>> {
  return res.status === "fulfilled" ? res.value : [];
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
