import type {
  GeminiOcrTier,
  RetryCandidateHint,
  WorkerEnv,
} from "./types";
import {
  DEFAULT_DAILY_COUNT,
  DEFAULT_TOTAL_DAYS,
  MAX_DAILY_COUNT,
  MAX_TOTAL_DAYS,
  MIN_DAILY_COUNT,
  MIN_TOTAL_DAYS,
  type GeminiExtractedPrescription,
} from "./verifier";
import {
  GEMINI_ACCURATE_MODELS,
  GEMINI_FAST_MODELS,
  GEMINI_PER_MODEL_TIMEOUT_MS,
  GEMINI_TOTAL_BUDGET_MS,
  GEO_RESTRICTED_COLOS,
} from "./worker-config";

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

export async function extractWithGeoRouting(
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
  if (model.includes("flash-lite") || model === "gemini-helium") {
    return { thinking_level: "minimal", max_output_tokens: GEMINI_MAX_OUTPUT_TOKENS };
  }
  return { max_output_tokens: GEMINI_MAX_OUTPUT_TOKENS };
}

export async function extractPrescriptionWithGemini(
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
