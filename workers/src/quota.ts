import {
  redactMfdsError,
} from "./dur-sync";
import type {
  ConsumedQuota,
  QuotaConsumeResult,
} from "./types";


const MEMORY_QUOTA_MAX_ENTRIES = 4_096;
const memoryQuotaFallback = new Map<string, number>();

export async function runD1ReadSafe<T>(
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

export function tryConsumeMemoryQuota(quotaKey: string, kstDate: string, limit: number): boolean {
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

export function runBackgroundD1Write(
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

export async function tryConsumeQuota(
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

export async function rollbackQuota(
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
