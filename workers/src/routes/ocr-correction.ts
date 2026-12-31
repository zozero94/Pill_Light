import {
  verifyCorrectionToken,
} from "../correction-token";
import {
  recordOcrCorrectionsToD1,
} from "../d1-drugs";
import {
  runBackgroundD1Write,
  runD1ReadSafe,
  tryConsumeQuota,
} from "../quota";
import type {
  WorkerEnv,
} from "../types";
import {
  isLikelyPiiOrNonDrugName,
} from "../verifier";
import {
  DAILY_IP_OCR_CORRECTION_LIMIT,
  ENRICH_ITEM_SEQ_REGEX,
  MAX_SMALL_JSON_CHARS,
  QUOTA_HASH_SALT,
  jsonResponse,
  kstDateString,
  sha256Hex,
} from "../worker-config";

export async function handleOcrCorrectionReport(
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
