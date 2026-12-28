/**
 * Idempotent post-reset patch script for D1 `pill-light-db`.
 *
 * Run AFTER the D1 free-tier daily quota resets (00:00 UTC / 09:00 KST):
 *   cd workers && npm run patch:master
 *
 * - Creates `ocr_corrections` table + indexes.
 * - Normalizes `ㅐ -> ㅔ`, `ㅒ -> ㅖ` in `drug_master.vowels` (~3.1k rows).
 * - Recomputes index fields ONLY for `OTHER` or `지속` rows (~194 changed rows).
 */

import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { buildMasterIndexFields, isExportOnlyDrugName } from "../src/verifier.ts";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const WORKERS_DIR = path.resolve(__dirname, "..");
const DB_NAME = "pill-light-db";

interface ExistingRow {
  item_seq: string;
  item_name: string;
  stem: string;
  stem_len: number;
  form_cat: string;
  is_er: number;
  dosage_key: string;
  vowels: string;
  choseong: string;
  jamo: string;
}

function sqlVal(v: string | number | null): string {
  if (v === null || v === undefined) return "NULL";
  if (typeof v === "number") {
    if (!Number.isFinite(v)) throw new Error(`Invalid numeric SQL value: ${v}`);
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

function queryD1Json<T>(sql: string): T[] {
  const out = execFileSync(
    "npx",
    ["wrangler", "d1", "execute", DB_NAME, "--remote", "--json", `--command=${sql}`],
    { cwd: WORKERS_DIR, encoding: "utf8", maxBuffer: 32 * 1024 * 1024 },
  );
  const parsed = JSON.parse(out) as Array<{ success?: boolean; results?: T[] }>;
  const first = parsed[0];
  if (!first || first.success === false) {
    throw new Error(`D1 query failed or returned unexpected JSON: ${sql}`);
  }
  return first.results ?? [];
}

function main(): void {
  const dryRun = process.argv.includes("--dry-run");
  const nowIso = new Date().toISOString();

  console.log(`[1/3] Ensuring ocr_corrections table and index exist... (dryRun=${dryRun})`);
  if (!dryRun) {
    execD1Command(
      [
        "CREATE TABLE IF NOT EXISTS ocr_corrections (",
        "raw_name TEXT NOT NULL,",
        "matched_item_seq TEXT NOT NULL,",
        "matched_name TEXT NOT NULL,",
        "visual_cost REAL NOT NULL,",
        "source TEXT NOT NULL DEFAULT 'auto',",
        "hit_count INTEGER NOT NULL DEFAULT 1,",
        "last_seen_at TEXT NOT NULL,",
        "PRIMARY KEY (raw_name, matched_item_seq, source));",
        "CREATE INDEX IF NOT EXISTS idx_ocr_corrections_last_seen ON ocr_corrections(last_seen_at);",
      ].join(" "),
    );
  }

  console.log(`[2/3] Folding ㅐ->ㅔ and ㅒ->ㅖ in drug_master.vowels... (dryRun=${dryRun})`);
  if (!dryRun) {
    execD1Command(
      "UPDATE drug_master SET vowels = REPLACE(REPLACE(vowels, 'ㅐ', 'ㅔ'), 'ㅒ', 'ㅖ') WHERE vowels LIKE '%ㅐ%' OR vowels LIKE '%ㅒ%';",
    );
  }

  console.log("[3/3] Recomputing index fields for OTHER, 지속, and newly-supported suffix/% rows...");
  const suffixFilters = [
    "form_cat = 'OTHER'",
    "item_name LIKE '%지속%'",
    "item_name LIKE '%서방성정%'",
    "item_name LIKE '%패취%'",
    "item_name LIKE '%트로키%'",
    "item_name LIKE '%점비액%'",
    "item_name LIKE '%점안제%'",
    "item_name LIKE '%분무%'",
    "item_name LIKE '%흡입액%'",
    "item_name LIKE '%가글%'",
    "item_name LIKE '%엘릭서%'",
    "item_name LIKE '%카타플라스마%'",
    "item_name LIKE '%플라스타%'",
    "item_name LIKE '%프라스타%'",
    "item_name LIKE '%좌제%'",
    "item_name LIKE '%좌약%'",
    "item_name LIKE '%\\%%' ESCAPE '\\'",
    "item_name LIKE '%[%'",
    "item_name LIKE '%㎎%'",
    "item_name LIKE '%㎖%'",
    "item_name LIKE '%㎍%'",
    "item_name LIKE '%㎏%'",
    "item_name LIKE '%ｇ%'",
    "item_name LIKE '%수출%용%'",
  ].join(" OR ");
  const rows = queryD1Json<ExistingRow>(
    `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key, vowels, choseong, jamo FROM drug_master WHERE ${suffixFilters};`,
  );
  const updates: string[] = [];
  for (const row of rows) {
    if (isExportOnlyDrugName(row.item_name)) {
      updates.push(`DELETE FROM drug_master WHERE item_seq=${sqlVal(row.item_seq)};`);
      updates.push(`DELETE FROM drugs WHERE item_seq=${sqlVal(row.item_seq)};`);
      continue;
    }
    const idx = buildMasterIndexFields(row.item_name);
    // Preserve prior non-OTHER form_cat / is_er=1 derived from MFDS pill.formName during initial seeding
    const nextFormCat = idx.formCat !== "OTHER" ? idx.formCat : row.form_cat;
    const nextIsEr = Math.max(row.is_er, idx.isEr);
    if (
      row.stem === idx.stem &&
      row.stem_len === idx.stemLen &&
      row.form_cat === nextFormCat &&
      row.is_er === nextIsEr &&
      row.dosage_key === idx.dosageKey &&
      row.vowels === idx.vowels &&
      row.choseong === idx.choseong &&
      row.jamo === idx.jamo
    ) {
      continue;
    }
    updates.push(
      `UPDATE drug_master SET ` +
        `stem=${sqlVal(idx.stem)},stem_len=${idx.stemLen},form_cat=${sqlVal(nextFormCat)},` +
        `is_er=${nextIsEr},dosage_key=${sqlVal(idx.dosageKey)},vowels=${sqlVal(idx.vowels)},` +
        `choseong=${sqlVal(idx.choseong)},jamo=${sqlVal(idx.jamo)},updated_at=${sqlVal(nowIso)} ` +
        `WHERE item_seq=${sqlVal(row.item_seq)};`,
    );
  }

  console.log(`  inspected=${rows.length}, changed=${updates.length}`);
  if (dryRun || updates.length === 0) {
    console.log(dryRun ? "Dry-run complete. No writes executed." : "Done! No drug_master rows needed updates.");
    return;
  }

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "pill_light_patch_"));
  const tmpFile = path.join(tmpDir, "patch.sql");
  fs.writeFileSync(tmpFile, updates.join("\n"), { encoding: "utf8", mode: 0o600 });
  try {
    execFileSync(
      "npx",
      ["wrangler", "d1", "execute", DB_NAME, "--remote", "--yes", `--file=${tmpFile}`],
      { cwd: WORKERS_DIR, stdio: "inherit" },
    );
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
  console.log(`Done! Updated ${updates.length} rows in ${DB_NAME}.drug_master.`);
}

main();
