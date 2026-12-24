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

interface GeminiExtractedPrescription {
  drug_names: string[];
  daily_count: number;
  total_days: number;
  meal_relation: string;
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
const GEMINI_MODELS = ["gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-helium"] as const;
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

  const uniqueNames = Array.from(
    new Set(
      (extracted.result.drug_names ?? [])
        .map((n) => sanitizeDrugName(n))
        .filter((n) => n.length >= 2),
    ),
  ).slice(0, MAX_DRUGS_PER_BAG);

  if (uniqueNames.length === 0) {
    console.log(
      JSON.stringify({
        event: "bag_parse_no_drugs",
        model: extracted.model,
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

  console.log(
    JSON.stringify({
      event: "bag_parse_ok",
      model: extracted.model,
      drugCount: drugs.length,
      contraindicationCount: pairMap.size,
      latencyMs: Date.now() - startedAt,
    }),
  );

  return jsonResponse(
    {
      drugs,
      dailyCount,
      totalDays,
      mealRelation,
      contraindicationPairs: Array.from(pairMap.values()),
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
  const prompt =
    "한국 약국 약봉투 또는 처방약 사진입니다. 사진에 적힌 의약품 제품명 목록(용량 mg 포함, 수량 '1정/1캡슐' 제외), " +
    "1일 복용 횟수(daily_count, 1~4, 안 보이면 3), 총 투약 일수(total_days, 1~90, 안 보이면 3), " +
    "복용 시점(meal_relation, 예: '식후 30분', 안 보이면 '식후 30분')을 정확히 추출하세요. " +
    "읽을 수 있는 약 이름이 전혀 없으면 drug_names를 빈 배열로 반환하세요.";

  const responseFormat = {
    type: "text",
    mime_type: "application/json",
    schema: {
      type: "object",
      properties: {
        drug_names: {
          type: "array",
          items: { type: "string" },
        },
        daily_count: { type: "integer" },
        total_days: { type: "integer" },
        meal_relation: { type: "string" },
      },
      required: ["drug_names", "daily_count", "total_days", "meal_relation"],
    },
  };

  let lastHttpStatus = 0;

  for (const model of GEMINI_MODELS) {
    try {
      const body = JSON.stringify({
        model,
        store: false,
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
        if (resp.status === 429 || resp.status >= 500) {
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

async function resolveAndEnrichDrug(
  rawName: string,
  env: WorkerEnv,
  ctx: ExecutionContext,
): Promise<{ drug: DrugSummaryDto; contraindications: ContraindicationPairDto[] }> {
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

  if (cached && isCacheFresh(cached.updated_at)) {
    return { drug: rowToDrugDto(cached), contraindications: [] };
  }

  if (!env.MFDS_SERVICE_KEY) {
    return { drug: buildFallbackDrug(rawName), contraindications: [] };
  }

  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const queryTerm = encodeURIComponent(baseQuery);

  const [pillRes, durPrdRes, tabooRes, efcyRes, splitRes] = await Promise.allSettled([
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=3&item_name=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getDurPrdlstInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=3&itemName=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getUsjntTabooInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=20&itemName=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=3&itemName=${queryTerm}&type=json`,
      4500,
    ),
    fetchMfdsItems(
      `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getSeobangjeongPartitnAtentInfoList03?serviceKey=${svcKey}&pageNo=1&numOfRows=1&itemName=${queryTerm}&type=json`,
      4500,
    ),
  ]);

  const pillItem = firstOf(pillRes);
  const durPrdItem = firstOf(durPrdRes);
  const tabooItems = allOf(tabooRes);
  const tabooFirst = tabooItems[0];
  const efcyItem = firstOf(efcyRes);
  const splitItem = firstOf(splitRes);

  const itemSeq =
    str(pillItem?.ITEM_SEQ) ||
    str(durPrdItem?.ITEM_SEQ) ||
    str(tabooFirst?.ITEM_SEQ) ||
    str(efcyItem?.ITEM_SEQ);

  if (!itemSeq) {
    return { drug: buildFallbackDrug(rawName), contraindications: [] };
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

  return { drug, contraindications };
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
  const firstPart = materialName.split(";")[0] ?? "";
  const tokens = firstPart.split("|").map((t) => t.trim()).filter(Boolean);
  return tokens[1] || tokens[0] || "";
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
