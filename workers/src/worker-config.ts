import type {
  MfdsFetchResult,
  TypoBudget,
} from "./types";

export function consumeSubrequestBudget(budget: TypoBudget, count: number = 1): boolean {
  if (budget.subrequestRemaining === undefined) return true;
  if (budget.subrequestRemaining < count) return false;
  budget.subrequestRemaining -= count;
  return true;
}

export const DAILY_SCAN_LIMIT = 30;

export const DAILY_IP_SCAN_LIMIT = 45;

export const DAILY_IP_SEARCH_UPSTREAM_LIMIT = 200;

export const DAILY_IP_SEARCH_TOTAL_LIMIT = 1_000;

export const DAILY_IP_ENRICH_LIMIT = 60;

export const DAILY_IP_OCR_CORRECTION_LIMIT = 40;

const DEVICE_ID_REGEX = /^[a-zA-Z0-9_-]{8,64}$/;

export const MAX_SMALL_JSON_CHARS = 4_096;

export const QUOTA_HASH_SALT = "pill-light-quota-v1:";

export const MAX_BODY_CHARS = 5_000_000;

export const MAX_DRUGS_PER_BAG = 8;

const CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000;

export const DRUG_PRUNE_TTL_MS = 30 * 24 * 60 * 60 * 1000;

export const UNMATCHED_PRUNE_TTL_MS = 90 * 24 * 60 * 60 * 1000;

export const GEMINI_TOTAL_BUDGET_MS = 20_000;

export const GEMINI_PER_MODEL_TIMEOUT_MS = 15_000;

export const QUOTA_ERROR_REGEX = /free tier daily row (write|read) limit/i;

export const GEMINI_FAST_MODELS = [
  "gemini-3.5-flash-lite",
  "gemini-3.1-flash-lite",
  "gemini-helium",
  "gemini-flash-lite-latest",
] as const;

export const GEMINI_ACCURATE_MODELS = [
  "gemini-helium",
  "gemini-3.8-flash",
  "gemini-3.6-flash",
] as const;

export const GEO_RESTRICTED_COLOS = new Set(["HKG", "MFM", "SZX", "CAN", "PVG", "PEK"]);

export const ROLLING_PILL_PAGES_PER_TICK = 12;

export const ROLLING_PERMIT_PAGES_PER_TICK = 20;

export const ROLLING_EFCY_PAGES_PER_TICK = 10;

export const SYNC_KEY_PILL_CURSOR = "mfds_pill_cursor";

export const SYNC_KEY_PERMIT_CURSOR = "mfds_permit_cursor";

export const SYNC_KEY_EFCY_CURSOR = "mfds_efcy_cursor";

export const SYNC_KEY_EFCY_READY = "efcy_master_ready";

export const SYNC_KEY_DUR_READY = "dur_master_ready";

export const SYNC_KEY_DUR_RAW_TOTAL = "dur_ingr_raw_total";

export const DUR_READY_CACHE_TTL_MS = 5 * 60 * 1000;

export const DUR_MIN_AUTHORITATIVE_PAIRS = 500;

export const DUR_MAX_SHRINK_RATIO = 0.7;

export const ENRICH_ITEM_SEQ_REGEX = /^[A-Za-z0-9_-]{2,40}$/;

export function isTestMockD1(db: D1Database): boolean {
  return Object.prototype.hasOwnProperty.call(db, "prepare");
}

export async function mapWithConcurrency<T, R>(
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

export function hasSupportedImageMagicPrefix(base64: string): boolean {
  return base64.startsWith("/9j/") || base64.startsWith("iVBOR") || base64.startsWith("UklGR");
}

export function requireValidDeviceId(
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

export function encodeServiceKey(raw: string): string {
  return raw.includes("%") ? raw : encodeURIComponent(raw);
}

export function isCacheFresh(updatedAt: string): boolean {
  const ts = Date.parse(updatedAt);
  if (Number.isNaN(ts)) return false;
  return Date.now() - ts < CACHE_TTL_MS;
}

export function kstDateString(epochMs: number): string {
  const kst = new Date(epochMs + 9 * 60 * 60 * 1000);
  return kst.toISOString().slice(0, 10);
}

export async function sha256Hex(input: string): Promise<string> {
  const data = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

export function clampInt(value: unknown, min: number, max: number, fallback: number): number {
  const n = typeof value === "number" && Number.isFinite(value) ? Math.round(value) : fallback;
  return Math.max(min, Math.min(max, n));
}

export function allOf(
  res: PromiseSettledResult<MfdsFetchResult>,
): Array<Record<string, unknown>> {
  return res.status === "fulfilled" ? res.value.items : [];
}

export function str(v: unknown): string {
  return typeof v === "string" ? v.trim() : "";
}

export function jsonResponse(body: unknown, status: number): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "private, no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}
