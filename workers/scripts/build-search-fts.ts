/**
 * Builds and populates the D1 FTS5 trigram index (`drug_master_fts`) from `drug_master` + `drug_dur_info`.
 *
 * Usage:
 *   cd workers && npm run seed:fts
 */

import { execFileSync } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const WORKERS_DIR = path.resolve(__dirname, "..");
const DB_NAME = "pill-light-db";

function execD1(sql: string): void {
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
    { cwd: WORKERS_DIR, encoding: "utf8", maxBuffer: 16 * 1024 * 1024 },
  );
  const parsed = JSON.parse(out) as Array<{ success?: boolean; results?: T[] }>;
  const first = parsed[0];
  if (!first || first.success === false) {
    throw new Error(`D1 query failed: ${sql}`);
  }
  return first.results ?? [];
}

function main(): void {
  const startedAt = Date.now();
  console.log("[1/3] Creating drug_master_fts virtual table if missing...");
  execD1(
    "CREATE VIRTUAL TABLE IF NOT EXISTS drug_master_fts USING fts5(item_seq UNINDEXED, item_name, ingr_name, ingr_kor_name, choseong, tokenize='trigram');",
  );

  console.log("[2/3] Rebuilding drug_master_fts from drug_master LEFT JOIN drug_dur_info...");
  execD1(
    "DELETE FROM drug_master_fts; " +
      "INSERT INTO drug_master_fts (item_seq, item_name, ingr_name, ingr_kor_name, choseong) " +
      "SELECT m.item_seq, m.item_name, m.ingr_name, COALESCE(d.ingr_kor_name, ''), m.choseong " +
      "FROM drug_master m LEFT JOIN drug_dur_info d ON d.item_seq = m.item_seq;",
  );

  console.log("[3/3] Verifying row count...");
  const rows = queryD1Json<{ master_cnt: number; fts_cnt: number }>(
    "SELECT (SELECT COUNT(*) FROM drug_master) AS master_cnt, (SELECT COUNT(*) FROM drug_master_fts) AS fts_cnt;",
  );
  const counts = rows[0] ?? { master_cnt: 0, fts_cnt: 0 };
  const elapsedSec = ((Date.now() - startedAt) / 1000).toFixed(1);
  console.log(`Done! drug_master=${counts.master_cnt}, drug_master_fts=${counts.fts_cnt} in ${elapsedSec}s.`);
  if (counts.fts_cnt < counts.master_cnt) {
    throw new Error(`FTS5 rebuild incomplete: ${counts.fts_cnt} < ${counts.master_cnt}`);
  }
}

main();
