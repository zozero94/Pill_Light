/**
 * Preloads MFDS DUR datasets into Cloudflare D1 (`pill-light-db`):
 *
 *  1) Efficacy Duplicate (`DURPrdlstInfoService03/getEfcyDplctInfoList03`, ~7,096 rows)
 *     -> populates `drug_dur_info` (PK-only, zero secondary-index writes).
 *  2) Ingredient Contraindications (`DURIrdntInfoService03/getUsjntTabooInfoList02`, ~1,500-2,000 rows)
 *     -> populates `dur_rules` and backfills `drug_dur_info.ingr_codes` across `drug_master`.
 *     If the service key is not yet registered for `DURIrdntInfoService03` (HTTP 403),
 *     prints the one-click data.go.kr registration link and exits 0 cleanly.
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
  extractBracketIngredientTokens,
  extractIngredientLookupKeys,
  isExportOnlyDrugName,
  isVerifiedDurIngredientCode,
  sanitizeEfficacyGroup,
} from "../src/verifier.ts";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const WORKERS_DIR = path.resolve(__dirname, "..");
const DB_NAME = "pill-light-db";
const NUM_OF_ROWS = 100;
const CONCURRENCY = 6;
const ROWS_PER_INSERT = 80;
const ROWS_PER_FILE = 1600;

interface DurInfoAggregate {
  itemSeq: string;
  ingrCodes: Set<string>;
  ingrKorNames: Set<string>;
  efficacyGroup: string;
}

interface ContraindicationRule {
  codeA: string;
  codeB: string;
  reason: string;
}

interface MasterIngrRow {
  item_seq: string;
  item_name: string;
  ingr_name: string;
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

function str(v: unknown): string {
  return typeof v === "string" ? v.trim() : "";
}

function sqlVal(v: string | number | null): string {
  if (v === null || v === undefined) return "NULL";
  if (typeof v === "number") return String(v);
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
  retries: number = 2,
): Promise<{ status: number; totalCount: number; items: Array<Record<string, unknown>> }> {
  let lastError: unknown;
  for (let attempt = 0; attempt <= retries; attempt += 1) {
    try {
      const resp = await fetch(url, { signal: AbortSignal.timeout(15_000) });
      if (resp.status === 403 || resp.status === 401) {
        return { status: resp.status, totalCount: 0, items: [] };
      }
      if (!resp.ok) {
        throw new Error(`HTTP ${resp.status}`);
      }
      const data = (await resp.json()) as {
        header?: { resultCode?: string; resultMsg?: string };
        body?: { totalCount?: number; items?: Array<Record<string, unknown>> | null };
      };
      const code = data?.header?.resultCode;
      if (code && code !== "00") {
        throw new Error(`MFDS resultCode=${code} msg=${data?.header?.resultMsg ?? ""}`);
      }
      const rawItems = Array.isArray(data?.body?.items) ? data.body.items : [];
      const unwrappedItems = rawItems.map((entry: Record<string, unknown>) =>
        entry && typeof entry.item === "object" && entry.item !== null
          ? (entry.item as Record<string, unknown>)
          : entry,
      );
      return {
        status: resp.status,
        totalCount: Number(data?.body?.totalCount ?? 0),
        items: unwrappedItems,
      };
    } catch (err) {
      lastError = err;
      if (attempt < retries) {
        await new Promise((r) => setTimeout(r, 400 * (attempt + 1)));
      }
    }
  }
  throw new Error(`${label} failed after retries: ${lastError instanceof Error ? lastError.message : String(lastError)}`);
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
  const tmpDir = os.tmpdir();
  const totalChunks = Math.ceil(statements.length / ROWS_PER_FILE);
  for (let start = 0; start < statements.length; start += ROWS_PER_FILE) {
    const chunkIdx = Math.floor(start / ROWS_PER_FILE) + 1;
    const chunk = statements.slice(start, start + ROWS_PER_FILE);
    const tmpFile = path.join(tmpDir, `pill_light_dur_${Date.now()}_${chunkIdx}.sql`);
    fs.writeFileSync(tmpFile, chunk.join("\n"), { encoding: "utf8", mode: 0o600 });
    try {
      console.log(`  [${label}] uploading batch ${chunkIdx}/${totalChunks} (${chunk.length} statements)...`);
      execD1SqlFile(tmpFile);
    } finally {
      if (fs.existsSync(tmpFile)) fs.unlinkSync(tmpFile);
    }
  }
}

function addDictEntry(map: Map<string, Set<string>>, key: string, code: string): void {
  if (key.length < 2 || !code) return;
  let set = map.get(key);
  if (!set) {
    set = new Set<string>();
    map.set(key, set);
  }
  set.add(code);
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

  // Stage 1: Efficacy duplicate dataset (7,096 rows) -> drug_dur_info
  console.log("[2/3] Fetching DURPrdlstInfoService03/getEfcyDplctInfoList03...");
  const efcyBase = `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&numOfRows=${NUM_OF_ROWS}&type=json`;
  const efcyFirst = await fetchPageWithRetry(`${efcyBase}&pageNo=1`, "efcy page 1");
  if (efcyFirst.status === 403 || efcyFirst.status === 401) {
    throw new Error(`getEfcyDplctInfoList03 returned HTTP ${efcyFirst.status}`);
  }
  const efcyTotalPages = Math.ceil(efcyFirst.totalCount / NUM_OF_ROWS);
  console.log(`  totalCount=${efcyFirst.totalCount}, totalPages=${efcyTotalPages}`);

  const durInfoBySeq = new Map<string, DurInfoAggregate>();
  const recordEfcyItems = (items: Array<Record<string, unknown>>): void => {
    for (const item of items) {
      const itemSeq = str(item.ITEM_SEQ);
      const itemName = str(item.ITEM_NAME);
      if (!itemSeq || isExportOnlyDrugName(itemName)) continue;

      const rawCode = str(item.INGR_CODE);
      const korName = str(item.INGR_NAME);
      const effGroup = sanitizeEfficacyGroup(str(item.SERS_NAME) || str(item.EFFECT_NAME));

      let agg = durInfoBySeq.get(itemSeq);
      if (!agg) {
        agg = {
          itemSeq,
          ingrCodes: new Set<string>(),
          ingrKorNames: new Set<string>(),
          efficacyGroup: effGroup,
        };
        durInfoBySeq.set(itemSeq, agg);
      }
      if (isVerifiedDurIngredientCode(rawCode)) agg.ingrCodes.add(rawCode);
      if (korName) agg.ingrKorNames.add(korName);
      if (!agg.efficacyGroup && effGroup) agg.efficacyGroup = effGroup;
    }
  };
  recordEfcyItems(efcyFirst.items);

  const efcyPages = Array.from({ length: Math.max(0, efcyTotalPages - 1) }, (_, i) => i + 2);
  let efcyDone = 1;
  await runPool(efcyPages, CONCURRENCY, async (pageNo) => {
    const res = await fetchPageWithRetry(`${efcyBase}&pageNo=${pageNo}`, `efcy page ${pageNo}`);
    recordEfcyItems(res.items);
    efcyDone += 1;
    if (efcyDone % 20 === 0 || efcyDone === efcyTotalPages) {
      console.log(`  efcy progress: ${efcyDone}/${efcyTotalPages} (uniqueItems=${durInfoBySeq.size})`);
    }
  });

  const efcyRows = Array.from(durInfoBySeq.values());
  const efcyStatements: string[] = [];
  for (let i = 0; i < efcyRows.length; i += ROWS_PER_INSERT) {
    const batch = efcyRows.slice(i, i + ROWS_PER_INSERT);
    const values = batch
      .map((r) => {
        const codes = Array.from(r.ingrCodes).sort().join("|");
        const kor = Array.from(r.ingrKorNames).slice(0, 6).join("·");
        return `(${sqlVal(r.itemSeq)},${sqlVal(codes)},${sqlVal(kor)},${sqlVal(r.efficacyGroup)},${sqlVal(nowIso)})`;
      })
      .join(",\n");
    efcyStatements.push(
      `INSERT OR REPLACE INTO drug_dur_info (item_seq,ingr_codes,ingr_kor_name,efficacy_group,updated_at) VALUES\n${values};`,
    );
  }
  uploadSqlStatements(efcyStatements, "drug_dur_info:efcy");
  execD1Command(
    [
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('mfds_efcy_cursor', 1, ${efcyFirst.totalCount}, ${sqlVal(nowIso)});`,
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('efcy_master_ready', 1, ${efcyRows.length}, ${sqlVal(nowIso)});`,
    ].join(" "),
  );
  console.log(`  seeded ${efcyRows.length} efficacy duplicate items into drug_dur_info.`);

  // Stage 2: Ingredient contraindications (DURIrdntInfoService03/getUsjntTabooInfoList02)
  console.log("[3/3] Probing DURIrdntInfoService03/getUsjntTabooInfoList02...");
  const ingrBase = `https://apis.data.go.kr/1471000/DURIrdntInfoService03/getUsjntTabooInfoList02?serviceKey=${svcKey}&numOfRows=${NUM_OF_ROWS}&type=json`;
  const ingrFirst = await fetchPageWithRetry(`${ingrBase}&pageNo=1`, "dur_ingr page 1");
  if (ingrFirst.status === 403 || ingrFirst.status === 401) {
    console.log(
      "\n[INFO] DURIrdntInfoService03 returned HTTP " +
        ingrFirst.status +
        " (service key not yet registered).\n" +
        "  Register at: https://www.data.go.kr/data/15056780/openapi.do\n" +
        "  (Free, instant approval; keep the same MFDS_SERVICE_KEY.)\n" +
        "  Then re-run: cd workers && npm run seed:dur\n" +
        "  Note: efcy_master_ready is now LIVE; dur_master_ready remains off for safe fallback.",
    );
    return;
  }

  const ingrTotalPages = Math.ceil(ingrFirst.totalCount / NUM_OF_ROWS);
  console.log(`  totalCount=${ingrFirst.totalCount}, totalPages=${ingrTotalPages}`);

  const ruleMap = new Map<string, ContraindicationRule>();
  const exactDict = new Map<string, Set<string>>();
  const baseDict = new Map<string, Set<string>>();
  const korNameByCode = new Map<string, string>();

  const registerIngredient = (code: string, kor: string, eng: string, ori: string, mix: string): void => {
    if (!isVerifiedDurIngredientCode(code)) return;
    if (kor && !korNameByCode.has(code)) korNameByCode.set(code, kor);
    for (const field of [eng, kor, ori, mix]) {
      if (!field) continue;
      const keys = extractIngredientLookupKeys(field);
      for (const k of keys.exact) addDictEntry(exactDict, k, code);
      for (const k of keys.base) addDictEntry(baseDict, k, code);
    }
  };

  const recordIngrItems = (items: Array<Record<string, unknown>>): void => {
    for (const item of items) {
      if (str(item.DEL_YN) === "삭제") continue;
      const codeA = str(item.INGR_CODE);
      const codeB = str(item.MIXTURE_INGR_CODE);
      const reason = str(item.PROHBT_CONTENT) || "병용금기 조합으로 함께 복용하면 안 돼요";

      registerIngredient(codeA, str(item.INGR_KOR_NAME), str(item.INGR_ENG_NAME), str(item.ORI), str(item.MIX));
      registerIngredient(
        codeB,
        str(item.MIXTURE_INGR_KOR_NAME),
        str(item.MIXTURE_INGR_ENG_NAME),
        str(item.MIXTURE_ORI),
        str(item.MIXTURE_MIX),
      );

      if (isVerifiedDurIngredientCode(codeA) && isVerifiedDurIngredientCode(codeB) && codeA !== codeB) {
        const [minCode, maxCode] = codeA <= codeB ? [codeA, codeB] : [codeB, codeA];
        const key = `${minCode}|${maxCode}`;
        const prev = ruleMap.get(key);
        if (!prev || (reason.length > prev.reason.length && !reason.includes("함께 복용하면 안 돼요"))) {
          ruleMap.set(key, { codeA: minCode, codeB: maxCode, reason });
        }
      }
    }
  };
  recordIngrItems(ingrFirst.items);

  const ingrPages = Array.from({ length: Math.max(0, ingrTotalPages - 1) }, (_, i) => i + 2);
  let ingrDone = 1;
  await runPool(ingrPages, CONCURRENCY, async (pageNo) => {
    const res = await fetchPageWithRetry(`${ingrBase}&pageNo=${pageNo}`, `dur_ingr page ${pageNo}`);
    recordIngrItems(res.items);
    ingrDone += 1;
    if (ingrDone % 10 === 0 || ingrDone === ingrTotalPages) {
      console.log(`  dur_ingr progress: ${ingrDone}/${ingrTotalPages} (uniquePairs=${ruleMap.size})`);
    }
  });

  // Replace dur_rules atomically with fresh authoritative pairs
  const ruleStatements: string[] = [];
  const rules = Array.from(ruleMap.values());
  for (let i = 0; i < rules.length; i += ROWS_PER_INSERT) {
    const batch = rules.slice(i, i + ROWS_PER_INSERT);
    const values = batch
      .map((r) => `(${sqlVal(r.codeA)},${sqlVal(r.codeB)},'CONTRAINDICATION','DANGER',${sqlVal(r.reason)})`)
      .join(",\n");
    ruleStatements.push(
      `INSERT OR REPLACE INTO dur_rules (ingr_code_a,ingr_code_b,rule_type,severity,reason) VALUES\n${values};`,
    );
  }
  execD1Command("DELETE FROM dur_rules WHERE rule_type = 'CONTRAINDICATION';");
  uploadSqlStatements(ruleStatements, "dur_rules");
  console.log(`  seeded ${rules.length} unique contraindication pairs into dur_rules.`);

  // Backfill drug_dur_info.ingr_codes across drug_master (31,835 rows)
  console.log("  mapping contraindication ingredient codes onto drug_master...");
  const masterRows = queryD1Json<MasterIngrRow>(
    "SELECT item_seq, item_name, ingr_name FROM drug_master;",
  );
  const patchStatements: string[] = [];
  let matchedProducts = 0;
  for (const row of masterRows) {
    if (isExportOnlyDrugName(row.item_name)) continue;
    const matchedCodes = new Set<string>();
    const rawTokens = [row.ingr_name, ...extractBracketIngredientTokens(row.item_name)];
    for (const token of rawTokens) {
      const keys = extractIngredientLookupKeys(token);
      for (const k of keys.exact) {
        const hit = exactDict.get(k);
        if (hit && hit.size <= 3) {
          for (const c of hit) matchedCodes.add(c);
        }
      }
      for (const k of keys.base) {
        const hit = baseDict.get(k);
        if (hit && hit.size <= 2) {
          for (const c of hit) matchedCodes.add(c);
        }
      }
    }
    if (matchedCodes.size === 0) continue;

    matchedProducts += 1;
    const existing = durInfoBySeq.get(row.item_seq);
    const mergedCodes = new Set<string>(existing?.ingrCodes ?? []);
    let added = false;
    for (const c of matchedCodes) {
      if (!mergedCodes.has(c)) {
        mergedCodes.add(c);
        added = true;
      }
    }
    if (existing && !added) continue;

    const mergedKor = new Set<string>(existing?.ingrKorNames ?? []);
    for (const c of matchedCodes) {
      const kor = korNameByCode.get(c);
      if (kor) mergedKor.add(kor);
    }
    const codesStr = Array.from(mergedCodes).sort().join("|");
    const korStr = Array.from(mergedKor).slice(0, 6).join("·");
    const effGroup = existing?.efficacyGroup ?? "";
    patchStatements.push(
      `INSERT OR REPLACE INTO drug_dur_info (item_seq,ingr_codes,ingr_kor_name,efficacy_group,updated_at) VALUES (${sqlVal(row.item_seq)},${sqlVal(codesStr)},${sqlVal(korStr)},${sqlVal(effGroup)},${sqlVal(nowIso)});`,
    );
  }
  uploadSqlStatements(patchStatements, "drug_dur_info:taboo");
  execD1Command(
    [
      "DELETE FROM drugs WHERE ingr_code LIKE 'MFDS_%';",
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('dur_master_ready', 1, ${rules.length}, ${sqlVal(nowIso)});`,
    ].join(" "),
  );

  const elapsedSec = ((Date.now() - startedAt) / 1000).toFixed(1);
  console.log(
    `Done! Seeded ${rules.length} contraindication pairs and mapped ${matchedProducts} products (${patchStatements.length} updated) in ${elapsedSec}s.`,
  );
}

main().catch((err) => {
  console.error(err instanceof Error ? err.message : String(err));
  process.exit(1);
});
