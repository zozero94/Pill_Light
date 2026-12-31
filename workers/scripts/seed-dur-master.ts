/**
 * Preloads MFDS DUR datasets into Cloudflare D1 (`pill-light-db`):
 *
 *  1) Efficacy Duplicate (`DURPrdlstInfoService03/getEfcyDplctInfoList03`, ~7,096 rows)
 *     -> aggregated in memory first so Stage 1 never overwrites existing Stage 2 codes on partial failure.
 *  2) Ingredient Contraindications (`DURIrdntInfoService03/getUsjntTabooInfoList02`, ~1,500-2,000 rows)
 *     -> diff-syncs `dur_rules` (zero downtime, no upfront DELETE), merges into `drug_dur_info`,
 *        uploads in 80-row multi-row INSERT batches, and records `dur_ingr_raw_total`.
 *
 * Usage:
 *   cd workers && npm run seed:dur
 */

import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import {
  aggregateEfcyItems,
  buildDurContraindicationSnapshot,
  buildStaleCleanupStatements,
  type EfcyAggregate,
  matchMasterRowDurIngredients,
  mergePipeIngredientCodes,
  redactMfdsError,
  unwrapMfdsResponse,
} from "../src/dur-sync.ts";
import { inferHighRiskEfficacyGroup, isExportOnlyDrugName } from "../src/verifier.ts";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const WORKERS_DIR = path.resolve(__dirname, "..");
const DB_NAME = "pill-light-db";
const NUM_OF_ROWS = 100;
const CONCURRENCY = 3;
const ROWS_PER_INSERT = 80;
const ROWS_PER_FILE = 1600;

interface MasterIngrRow {
  item_seq: string;
  item_name: string;
  ingr_name: string;
}

interface ExistingDurRuleRow {
  ingr_code_a: string;
  ingr_code_b: string;
  reason: string;
}

function readMfdsServiceKey(): string {
  const envPath = path.join(WORKERS_DIR, ".dev.vars");
  const content = fs.readFileSync(envPath, "utf8");
  for (const rawLine of content.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith("#")) continue;
    const eqIdx = line.indexOf("=");
    if (eqIdx < 0) continue;
    const key = line.slice(0, eqIdx).trim();
    if (key !== "MFDS_SERVICE_KEY") continue;
    const rawVal = line.slice(eqIdx + 1).trim().replace(/^["']|["']$/g, "");
    if (!rawVal) break;
    return rawVal.includes("%") ? rawVal : encodeURIComponent(rawVal);
  }
  throw new Error("MFDS_SERVICE_KEY not found in workers/.dev.vars");
}

function sqlVal(v: string | number | null): string {
  if (v === null || v === undefined) return "NULL";
  if (typeof v === "number") {
    if (!Number.isFinite(v)) throw new Error(`Non-finite SQL number: ${v}`);
    return String(v);
  }
  return `'${v.replace(/\0/g, "").replace(/'/g, "''")}'`;
}

function execD1Command(sql: string): void {
  execFileSync(
    "npx",
    ["wrangler", "d1", "execute", DB_NAME, "--remote", "--yes", `--command=${sql}`],
    { cwd: WORKERS_DIR, stdio: "inherit" },
  );
}

function execD1SqlFile(filePath: string): void {
  execFileSync(
    "npx",
    ["wrangler", "d1", "execute", DB_NAME, "--remote", "--yes", `--file=${filePath}`],
    { cwd: WORKERS_DIR, stdio: "inherit" },
  );
}

function queryD1Json<T>(sql: string): T[] {
  const out = execFileSync(
    "npx",
    ["wrangler", "d1", "execute", DB_NAME, "--remote", "--json", `--command=${sql}`],
    { cwd: WORKERS_DIR, encoding: "utf8", maxBuffer: 64 * 1024 * 1024 },
  );
  const parsed = JSON.parse(out) as Array<{ success?: boolean; results?: T[] }>;
  const first = parsed[0];
  if (!first || first.success === false) {
    throw new Error(`D1 query failed: ${sql}`);
  }
  return first.results ?? [];
}

async function fetchPageWithRetry(
  url: string,
  label: string,
  retries: number = 4,
): Promise<{ status: number; totalCount: number; items: Array<Record<string, unknown>> }> {
  let lastError: unknown;
  for (let attempt = 0; attempt <= retries; attempt += 1) {
    try {
      const resp = await fetch(url, { signal: AbortSignal.timeout(25_000) });
      if (resp.status === 403 || resp.status === 401) {
        return { status: resp.status, totalCount: 0, items: [] };
      }
      if (!resp.ok) {
        throw new Error(`HTTP ${resp.status}`);
      }
      const unwrapped = unwrapMfdsResponse(await resp.json());
      if (unwrapped.headerFailed) {
        throw new Error(`MFDS resultCode=${unwrapped.resultCode}`);
      }
      return {
        status: resp.status,
        totalCount: unwrapped.totalCount,
        items: unwrapped.items,
      };
    } catch (err) {
      lastError = err;
      if (attempt < retries) {
        await new Promise((r) => setTimeout(r, 400 * (attempt + 1)));
      }
    }
  }
  const msg = redactMfdsError(lastError instanceof Error ? lastError.message : String(lastError));
  throw new Error(`${label} failed after retries: ${msg}`);
}

async function runPool<T>(items: T[], limit: number, fn: (item: T) => Promise<void>): Promise<void> {
  let nextIdx = 0;
  const workers = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (nextIdx < items.length) {
      const current = nextIdx++;
      await fn(items[current]);
    }
  });
  await Promise.all(workers);
}

function uploadSqlStatements(statements: string[], label: string): void {
  if (statements.length === 0) return;
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "pill_light_dur_"));
  try {
    const totalChunks = Math.ceil(statements.length / ROWS_PER_FILE);
    for (let start = 0; start < statements.length; start += ROWS_PER_FILE) {
      const chunkIdx = Math.floor(start / ROWS_PER_FILE) + 1;
      const chunk = statements.slice(start, start + ROWS_PER_FILE);
      const tmpFile = path.join(tmpDir, `batch_${chunkIdx}.sql`);
      fs.writeFileSync(tmpFile, chunk.join("\n"), { encoding: "utf8", mode: 0o600 });
      console.log(`  [${label}] uploading batch ${chunkIdx}/${totalChunks} (${chunk.length} statements)...`);
      execD1SqlFile(tmpFile);
    }
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
}

async function main(): Promise<void> {
  const startedAt = Date.now();
  const svcKey = readMfdsServiceKey();
  const nowIso = new Date().toISOString();

  console.log("[1/3] Ensuring drug_dur_info table exists...");
  execD1Command(
    [
      "CREATE TABLE IF NOT EXISTS drug_dur_info (",
      "item_seq TEXT PRIMARY KEY,",
      "ingr_codes TEXT NOT NULL DEFAULT '',",
      "ingr_kor_name TEXT NOT NULL DEFAULT '',",
      "efficacy_group TEXT NOT NULL DEFAULT '',",
      "updated_at TEXT NOT NULL);",
    ].join(" "),
  );

  // Stage 1: Collect Efficacy Duplicate dataset in memory (never overwrite Stage 2 codes if Stage 2 fails).
  console.log("[2/3] Fetching DURPrdlstInfoService03/getEfcyDplctInfoList03...");
  const efcyBase = `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&numOfRows=${NUM_OF_ROWS}&type=json`;
  const efcyFirst = await fetchPageWithRetry(`${efcyBase}&pageNo=1`, "efcy page 1");
  if (efcyFirst.status === 403 || efcyFirst.status === 401) {
    throw new Error(`getEfcyDplctInfoList03 returned HTTP ${efcyFirst.status}`);
  }
  const efcyTotalPages = Math.ceil(efcyFirst.totalCount / NUM_OF_ROWS);
  console.log(`  totalCount=${efcyFirst.totalCount}, totalPages=${efcyTotalPages}`);

  const durInfoBySeq = new Map<string, EfcyAggregate>();
  aggregateEfcyItems(efcyFirst.items, durInfoBySeq);

  const efcyPages = Array.from({ length: Math.max(0, efcyTotalPages - 1) }, (_, i) => i + 2);
  let efcyCollected = efcyFirst.items.length;
  let efcyDone = 1;
  await runPool(efcyPages, CONCURRENCY, async (pageNo) => {
    const res = await fetchPageWithRetry(`${efcyBase}&pageNo=${pageNo}`, `efcy page ${pageNo}`);
    if (res.status === 403 || res.status === 401) {
      throw new Error(`efcy page ${pageNo} returned HTTP ${res.status}; aborting seed to prevent partial deletion`);
    }
    efcyCollected += res.items.length;
    aggregateEfcyItems(res.items, durInfoBySeq);
    efcyDone += 1;
    if (efcyDone % 20 === 0 || efcyDone === efcyTotalPages) {
      console.log(`  efcy progress: ${efcyDone}/${efcyTotalPages} (uniqueItems=${durInfoBySeq.size})`);
    }
  });
  const efcyFloor = Math.floor(efcyFirst.totalCount * 0.95);
  if (efcyFirst.totalCount <= 0 || efcyCollected < efcyFloor) {
    throw new Error(`Aborting seed: incomplete efcy collection (${efcyCollected}/${efcyFirst.totalCount})`);
  }

  // Stage 2: Collect Ingredient Contraindications
  console.log("[3/3] Fetching DURIrdntInfoService03/getUsjntTabooInfoList02...");
  const ingrBase = `https://apis.data.go.kr/1471000/DURIrdntInfoService03/getUsjntTabooInfoList02?serviceKey=${svcKey}&numOfRows=${NUM_OF_ROWS}&type=json`;
  const ingrFirst = await fetchPageWithRetry(`${ingrBase}&pageNo=1`, "dur_ingr page 1");
  if (ingrFirst.status === 403 || ingrFirst.status === 401) {
    throw new Error(`DURIrdntInfoService03 returned HTTP ${ingrFirst.status} (service key not registered)`);
  }

  const ingrTotalPages = Math.ceil(ingrFirst.totalCount / NUM_OF_ROWS);
  console.log(`  totalCount=${ingrFirst.totalCount}, totalPages=${ingrTotalPages}`);
  const allIngrItems: Array<Record<string, unknown>> = [...ingrFirst.items];
  const ingrPages = Array.from({ length: Math.max(0, ingrTotalPages - 1) }, (_, i) => i + 2);
  let ingrDone = 1;
  await runPool(ingrPages, CONCURRENCY, async (pageNo) => {
    const res = await fetchPageWithRetry(`${ingrBase}&pageNo=${pageNo}`, `dur_ingr page ${pageNo}`);
    if (res.status === 403 || res.status === 401) {
      throw new Error(`dur_ingr page ${pageNo} returned HTTP ${res.status}; aborting seed to prevent partial deletion`);
    }
    allIngrItems.push(...res.items);
    ingrDone += 1;
    if (ingrDone % 10 === 0 || ingrDone === ingrTotalPages) {
      console.log(`  dur_ingr progress: ${ingrDone}/${ingrTotalPages} (items=${allIngrItems.length})`);
    }
  });
  const ingrFloor = Math.floor(ingrFirst.totalCount * 0.95);
  if (ingrFirst.totalCount <= 0 || allIngrItems.length < ingrFloor) {
    throw new Error(`Aborting seed: incomplete dur_ingr collection (${allIngrItems.length}/${ingrFirst.totalCount})`);
  }

  const snapshot = buildDurContraindicationSnapshot(allIngrItems, true);
  const rules = Array.from(snapshot.rules.values());
  if (rules.length < 500) {
    throw new Error(`Aborting seed: suspiciously low contraindication pair count (${rules.length})`);
  }

  const existingRuleRows = queryD1Json<ExistingDurRuleRow>(
    "SELECT ingr_code_a, ingr_code_b, reason FROM dur_rules WHERE rule_type = 'CONTRAINDICATION';",
  );
  const existingRuleMap = new Map<string, string>();
  for (const r of existingRuleRows) {
    existingRuleMap.set(`${r.ingr_code_a}|${r.ingr_code_b}`, r.reason);
  }
  if (existingRuleMap.size > 0 && rules.length < Math.floor(existingRuleMap.size * 0.7)) {
    throw new Error(
      `Aborting seed: dur_rules shrink guard triggered (new=${rules.length}, existing=${existingRuleMap.size})`,
    );
  }

  // Merge Stage 1 (efcy) + Stage 2 (taboo ingredient codes) in memory and validate ALL floors BEFORE any D1 write.
  console.log("  merging contraindication ingredient codes with efficacy duplicate data...");
  const masterRows = queryD1Json<MasterIngrRow>(
    "SELECT item_seq, item_name, ingr_name FROM drug_master;",
  );
  let matchedProducts = 0;
  for (const row of masterRows) {
    if (isExportOnlyDrugName(row.item_name)) continue;
    const matched = matchMasterRowDurIngredients(
      row.item_name,
      row.ingr_name,
      snapshot.exactDict,
      snapshot.baseDict,
      snapshot.korNameByCode,
    );
    const inferredEffGroup = inferHighRiskEfficacyGroup(row.ingr_name, row.item_name);
    if (matched.codes.length === 0 && !inferredEffGroup) continue;

    let agg = durInfoBySeq.get(row.item_seq);
    if (!agg) {
      agg = {
        itemSeq: row.item_seq,
        codes: new Set<string>(),
        kor: new Set<string>(),
        effGroup: inferredEffGroup,
      };
      durInfoBySeq.set(row.item_seq, agg);
    } else if (!agg.effGroup && inferredEffGroup) {
      agg.effGroup = inferredEffGroup;
    }
    if (matched.codes.length > 0) {
      matchedProducts += 1;
      for (const c of matched.codes) agg.codes.add(c);
      for (const k of matched.korNames) agg.kor.add(k);
    }
  }

  const mergedRows = Array.from(durInfoBySeq.values());
  const cleanupStatements = buildStaleCleanupStatements(nowIso, mergedRows.length);

  // Diff-sync dur_rules (upsert changed/new first, then delete retired keys; zero empty-table window).
  const rulesToUpsert = rules.filter((r) => existingRuleMap.get(`${r.codeA}|${r.codeB}`) !== r.reason);
  const keysToDelete = Array.from(existingRuleMap.keys()).filter((k) => !snapshot.rules.has(k));

  const ruleStatements: string[] = [];
  for (let i = 0; i < rulesToUpsert.length; i += ROWS_PER_INSERT) {
    const batch = rulesToUpsert.slice(i, i + ROWS_PER_INSERT);
    const values = batch
      .map((r) => `(${sqlVal(r.codeA)},${sqlVal(r.codeB)},'CONTRAINDICATION','DANGER',${sqlVal(r.reason)})`)
      .join(",\n");
    ruleStatements.push(
      `INSERT INTO dur_rules (ingr_code_a,ingr_code_b,rule_type,severity,reason) VALUES\n${values}\n` +
        `ON CONFLICT(ingr_code_a,ingr_code_b,rule_type) DO UPDATE SET reason=excluded.reason;`,
    );
  }
  for (const key of keysToDelete) {
    const [codeA, codeB] = key.split("|");
    ruleStatements.push(
      `DELETE FROM dur_rules WHERE ingr_code_a=${sqlVal(codeA)} AND ingr_code_b=${sqlVal(codeB)} AND rule_type='CONTRAINDICATION';`,
    );
  }
  uploadSqlStatements(ruleStatements, "dur_rules:diff");
  console.log(
    `  dur_rules diff synced: total=${rules.length}, upserted=${rulesToUpsert.length}, deleted=${keysToDelete.length}.`,
  );

  const durInfoStatements: string[] = [];
  for (let i = 0; i < mergedRows.length; i += ROWS_PER_INSERT) {
    const batch = mergedRows.slice(i, i + ROWS_PER_INSERT);
    const values = batch
      .map((r) => {
        const codes = mergePipeIngredientCodes("", r.codes);
        const kor = Array.from(r.kor).slice(0, 6).join("·");
        return `(${sqlVal(r.itemSeq)},${sqlVal(codes)},${sqlVal(kor)},${sqlVal(r.effGroup)},${sqlVal(nowIso)})`;
      })
      .join(",\n");
    durInfoStatements.push(
      `INSERT INTO drug_dur_info (item_seq,ingr_codes,ingr_kor_name,efficacy_group,updated_at) VALUES\n${values}\n` +
        `ON CONFLICT(item_seq) DO UPDATE SET\n` +
        `  ingr_codes=excluded.ingr_codes,\n` +
        `  ingr_kor_name=excluded.ingr_kor_name,\n` +
        `  efficacy_group=excluded.efficacy_group,\n` +
        `  updated_at=excluded.updated_at;`,
    );
  }
  uploadSqlStatements(durInfoStatements, "drug_dur_info:merged");

  console.log("  cleaning stale drug_dur_info rows and outdated drugs cache entries...");
  execD1Command(
    [
      ...cleanupStatements,
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('mfds_efcy_cursor', 1, ${efcyFirst.totalCount}, ${sqlVal(nowIso)});`,
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('efcy_master_ready', 1, ${mergedRows.length}, ${sqlVal(nowIso)});`,
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('dur_ingr_raw_total', 1, ${ingrFirst.totalCount}, ${sqlVal(nowIso)});`,
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('dur_master_ready', 1, ${rules.length}, ${sqlVal(nowIso)});`,
    ].join(" "),
  );

  const elapsedSec = ((Date.now() - startedAt) / 1000).toFixed(1);
  console.log(
    `Done! Seeded ${rules.length} contraindication pairs, mapped ${matchedProducts} taboo products, and upserted ${mergedRows.length} drug_dur_info rows in ${elapsedSec}s.`,
  );
}

main().catch((err) => {
  console.error(redactMfdsError(err instanceof Error ? err.message : String(err)));
  process.exit(1);
});
