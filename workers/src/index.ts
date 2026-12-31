/**
 * 약신호등 (PillLight) — Cloudflare Workers Free-Tier Edge Proxy
 *
 * Entry router + GeminiRegionProxy Durable Object.
 * Domain handlers live in ./routes/*, ./gemini-ocr, ./mfds-search-api, ./drug-enrichment-resolver, ./d1-drugs, ./quota, ./cron-sync.
 */

import {
  syncDrugMasterRollingChunk,
  syncDurContraindicationRules,
  syncEfcyMasterRollingChunk,
} from "./cron-sync";
import {
  redactMfdsError,
} from "./dur-sync";
import {
  handleBagParse,
} from "./routes/bag-parse";
import {
  handleDrugEnrich,
} from "./routes/drug-enrich";
import {
  handleDrugSearch,
} from "./routes/drug-search";
import {
  handleOcrCorrectionReport,
} from "./routes/ocr-correction";
import type { WorkerEnv } from "./types";
import { LEGACY_BROAD_EFFICACY_GROUPS } from "./verifier";
import {
  DRUG_PRUNE_TTL_MS,
  QUOTA_ERROR_REGEX,
  UNMATCHED_PRUNE_TTL_MS,
  jsonResponse,
  kstDateString,
  requireValidDeviceId,
} from "./worker-config";

export { isLikelyPiiOrNonDrugName } from "./verifier";

export { GeminiRegionProxy } from "./gemini-region-proxy";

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
