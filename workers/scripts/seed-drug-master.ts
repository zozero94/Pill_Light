/**
 * One-time / manual remote D1 seeder for `drug_master` & `sync_state`.
 *
 * - Reads MFDS_SERVICE_KEY from workers/.dev.vars (never logs key value).
 * - Fetches MdcinGrnIdntfcInfoService03 (~25.5k rows) and DrugPrdtPrmsnInfoService08 (~42.6k rows).
 * - Keeps active permits only, merges pill image / class / form metadata, builds fuzzy index fields.
 * - Uploads in 2,500-row chunks (100 rows per INSERT, no BEGIN/COMMIT) via `wrangler d1 execute --remote --file`.
 * - Creates secondary indexes after bulk insert to keep D1 writes fast and lean.
 */

import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { buildMasterIndexFields, isExportOnlyDrugName, normalizeDrugClassLabel } from "../src/verifier.ts";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const WORKERS_DIR = path.resolve(__dirname, "..");
const DB_NAME = "pill-light-db";
const NUM_OF_ROWS = 100;
const CONCURRENCY = 8;
const ROWS_PER_INSERT = 100;
const ROWS_PER_FILE = 2500;

interface PillMeta {
  imageUrl: string | null;
  className: string;
  formName: string;
}

interface MasterRecord {
  itemSeq: string;
  itemName: string;
  stem: string;
  stemLen: number;
  formCat: string;
  isEr: number;
  dosageKey: string;
  vowels: string;
  choseong: string;
  jamo: string;
  ingrName: string;
  drugClass: string;
  pillImageUrl: string | null;
  permitDate: string | null;
  updatedAt: string;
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
  return `'${v.replace(/'/g, "''")}'`;
}

async function fetchPageWithRetry(
  url: string,
  label: string,
  retries: number = 2,
): Promise<{ totalCount: number; items: Array<Record<string, unknown>> }> {
  let lastError: unknown;
  for (let attempt = 0; attempt <= retries; attempt += 1) {
    try {
      const resp = await fetch(url, { signal: AbortSignal.timeout(15_000) });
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
      return {
        totalCount: Number(data?.body?.totalCount ?? 0),
        items: Array.isArray(data?.body?.items) ? data.body.items : [],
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

function execD1SqlFile(filePath: string): void {
  execFileSync(
    "npx",
    ["wrangler", "d1", "execute", DB_NAME, "--remote", "--yes", `--file=${filePath}`],
    { cwd: WORKERS_DIR, stdio: "inherit" },
  );
}

function execD1Command(sql: string): void {
  execFileSync(
    "npx",
    ["wrangler", "d1", "execute", DB_NAME, "--remote", "--yes", `--command=${sql}`],
    { cwd: WORKERS_DIR, stdio: "inherit" },
  );
}

async function main(): Promise<void> {
  const startedAt = Date.now();
  const svcKey = readMfdsServiceKey();
  const nowIso = new Date().toISOString();

  console.log("[1/5] Creating drug_master and sync_state tables (without secondary indexes)...");
  execD1Command(
    [
      "CREATE TABLE IF NOT EXISTS drug_master (",
      "item_seq TEXT PRIMARY KEY,",
      "item_name TEXT NOT NULL,",
      "stem TEXT NOT NULL,",
      "stem_len INTEGER NOT NULL,",
      "form_cat TEXT NOT NULL,",
      "is_er INTEGER NOT NULL DEFAULT 0,",
      "dosage_key TEXT NOT NULL DEFAULT '',",
      "vowels TEXT NOT NULL DEFAULT '',",
      "choseong TEXT NOT NULL,",
      "jamo TEXT NOT NULL,",
      "ingr_name TEXT NOT NULL DEFAULT '',",
      "drug_class TEXT NOT NULL DEFAULT '',",
      "pill_image_url TEXT,",
      "permit_date TEXT,",
      "updated_at TEXT NOT NULL);",
      "CREATE TABLE IF NOT EXISTS sync_state (",
      "sync_key TEXT PRIMARY KEY,",
      "cursor_page INTEGER NOT NULL DEFAULT 1,",
      "total_count INTEGER NOT NULL DEFAULT 0,",
      "updated_at TEXT NOT NULL);",
    ].join(" "),
  );

  console.log("[2/5] Fetching MdcinGrnIdntfcInfoService03 (pill metadata)...");
  const pillBase = `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03?serviceKey=${svcKey}&numOfRows=${NUM_OF_ROWS}&type=json`;
  const pillFirst = await fetchPageWithRetry(`${pillBase}&pageNo=1`, "pill page 1");
  const pillTotalPages = Math.ceil(pillFirst.totalCount / NUM_OF_ROWS);
  console.log(`  totalCount=${pillFirst.totalCount}, totalPages=${pillTotalPages}`);

  const pillMap = new Map<string, PillMeta>();
  const recordPillItems = (items: Array<Record<string, unknown>>): void => {
    for (const item of items) {
      const seq = str(item.ITEM_SEQ);
      if (!seq) continue;
      pillMap.set(seq, {
        imageUrl: str(item.ITEM_IMAGE) || null,
        className: normalizeDrugClassLabel(str(item.CLASS_NAME)),
        formName: str(item.FORM_CODE_NAME),
      });
    }
  };
  recordPillItems(pillFirst.items);

  const pillPages = Array.from({ length: Math.max(0, pillTotalPages - 1) }, (_, i) => i + 2);
  let pillDone = 1;
  await runPool(pillPages, CONCURRENCY, async (pageNo) => {
    const res = await fetchPageWithRetry(`${pillBase}&pageNo=${pageNo}`, `pill page ${pageNo}`);
    recordPillItems(res.items);
    pillDone += 1;
    if (pillDone % 50 === 0 || pillDone === pillTotalPages) {
      console.log(`  pill progress: ${pillDone}/${pillTotalPages} (map=${pillMap.size})`);
    }
  });

  console.log("[3/5] Fetching DrugPrdtPrmsnInfoService08 (active permits)...");
  const permitBase = `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&numOfRows=${NUM_OF_ROWS}&type=json`;
  const permitFirst = await fetchPageWithRetry(`${permitBase}&pageNo=1`, "permit page 1");
  const permitTotalPages = Math.ceil(permitFirst.totalCount / NUM_OF_ROWS);
  console.log(`  totalCount=${permitFirst.totalCount}, totalPages=${permitTotalPages}`);

  const recordsBySeq = new Map<string, MasterRecord>();
  let skippedCancelled = 0;
  const recordPermitItems = (items: Array<Record<string, unknown>>): void => {
    for (const item of items) {
      const seq = str(item.ITEM_SEQ);
      const itemName = str(item.ITEM_NAME);
      if (!seq || !itemName) continue;
      const cancelDate = str(item.CANCEL_DATE);
      const cancelName = str(item.CANCEL_NAME);
      if (cancelDate || (cancelName && cancelName !== "정상") || isExportOnlyDrugName(itemName)) {
        skippedCancelled += 1;
        continue;
      }
      const pill = pillMap.get(seq);
      const idx = buildMasterIndexFields(itemName, pill?.formName ?? "");
      const ingrName = str(item.ITEM_INGR_NAME)
        .split("/")
        .map((s) => s.trim())
        .filter(Boolean)
        .slice(0, 6)
        .join("·");
      const drugClass = pill?.className || normalizeDrugClassLabel(str(item.PRDUCT_TYPE));
      const pillImageUrl = pill?.imageUrl || str(item.BIG_PRDT_IMG_URL) || null;
      const permitDate = str(item.ITEM_PERMIT_DATE) || null;
      recordsBySeq.set(seq, {
        itemSeq: seq,
        itemName,
        stem: idx.stem,
        stemLen: idx.stemLen,
        formCat: idx.formCat,
        isEr: idx.isEr,
        dosageKey: idx.dosageKey,
        vowels: idx.vowels,
        choseong: idx.choseong,
        jamo: idx.jamo,
        ingrName,
        drugClass,
        pillImageUrl,
        permitDate,
        updatedAt: nowIso,
      });
    }
  };
  recordPermitItems(permitFirst.items);

  const permitPages = Array.from({ length: Math.max(0, permitTotalPages - 1) }, (_, i) => i + 2);
  let permitDone = 1;
  await runPool(permitPages, CONCURRENCY, async (pageNo) => {
    const res = await fetchPageWithRetry(`${permitBase}&pageNo=${pageNo}`, `permit page ${pageNo}`);
    recordPermitItems(res.items);
    permitDone += 1;
    if (permitDone % 50 === 0 || permitDone === permitTotalPages) {
      console.log(`  permit progress: ${permitDone}/${permitTotalPages} (active=${recordsBySeq.size})`);
    }
  });

  const allRecords = Array.from(recordsBySeq.values());
  console.log(`[4/5] Uploading ${allRecords.length} rows to D1 (skippedCancelled=${skippedCancelled})...`);

  const tmpDir = os.tmpdir();
  const totalChunks = Math.ceil(allRecords.length / ROWS_PER_FILE);
  for (let start = 0; start < allRecords.length; start += ROWS_PER_FILE) {
    const chunkIdx = Math.floor(start / ROWS_PER_FILE) + 1;
    const chunk = allRecords.slice(start, start + ROWS_PER_FILE);
    const sqlLines: string[] = [];
    for (let i = 0; i < chunk.length; i += ROWS_PER_INSERT) {
      const batch = chunk.slice(i, i + ROWS_PER_INSERT);
      const values = batch
        .map(
          (r) =>
            `(${sqlVal(r.itemSeq)},${sqlVal(r.itemName)},${sqlVal(r.stem)},${sqlVal(r.stemLen)},` +
            `${sqlVal(r.formCat)},${sqlVal(r.isEr)},${sqlVal(r.dosageKey)},${sqlVal(r.vowels)},` +
            `${sqlVal(r.choseong)},${sqlVal(r.jamo)},${sqlVal(r.ingrName)},${sqlVal(r.drugClass)},` +
            `${sqlVal(r.pillImageUrl)},${sqlVal(r.permitDate)},${sqlVal(r.updatedAt)})`,
        )
        .join(",\n");
      sqlLines.push(
        `INSERT OR REPLACE INTO drug_master (item_seq,item_name,stem,stem_len,form_cat,is_er,dosage_key,vowels,choseong,jamo,ingr_name,drug_class,pill_image_url,permit_date,updated_at) VALUES\n${values};`,
      );
    }

    const tmpFile = path.join(tmpDir, `pill_light_master_${Date.now()}_${chunkIdx}.sql`);
    fs.writeFileSync(tmpFile, sqlLines.join("\n"), "utf8");
    try {
      console.log(`  uploading chunk ${chunkIdx}/${totalChunks} (${chunk.length} rows)...`);
      execD1SqlFile(tmpFile);
    } finally {
      if (fs.existsSync(tmpFile)) {
        fs.unlinkSync(tmpFile);
      }
    }
  }

  console.log("[5/5] Creating secondary indexes and initializing sync_state cursors...");
  execD1Command(
    [
      "CREATE INDEX IF NOT EXISTS idx_drug_master_stem ON drug_master(stem);",
      "CREATE INDEX IF NOT EXISTS idx_drug_master_fuzzy_bucket ON drug_master(form_cat, is_er, stem_len, vowels);",
      "CREATE INDEX IF NOT EXISTS idx_drug_master_dosage ON drug_master(form_cat, is_er, dosage_key);",
      "CREATE INDEX IF NOT EXISTS idx_drug_master_choseong ON drug_master(choseong);",
      "CREATE INDEX IF NOT EXISTS idx_drug_master_name ON drug_master(item_name);",
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('mfds_pill_cursor', 1, ${pillFirst.totalCount}, ${sqlVal(nowIso)});`,
      `INSERT OR REPLACE INTO sync_state (sync_key, cursor_page, total_count, updated_at) VALUES ('mfds_permit_cursor', 1, ${permitFirst.totalCount}, ${sqlVal(nowIso)});`,
    ].join(" "),
  );

  const elapsedSec = ((Date.now() - startedAt) / 1000).toFixed(1);
  console.log(`Done! Seeded ${allRecords.length} active drugs into ${DB_NAME}.drug_master in ${elapsedSec}s.`);
}

main().catch((err) => {
  console.error(err instanceof Error ? err.message : String(err));
  process.exit(1);
});
