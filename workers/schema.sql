-- Cloudflare D1 (Free Plan: 5GB storage, 5M row reads/day)
-- Synchronized nightly from MFDS (식약처) OpenAPI via Workers Cron.

CREATE TABLE IF NOT EXISTS drugs (
  item_seq TEXT PRIMARY KEY,
  item_name TEXT NOT NULL,
  choseong TEXT NOT NULL,
  ingr_code TEXT,
  ingr_name TEXT,
  efficacy_group TEXT,
  one_line_efficacy TEXT,
  caution_tag TEXT,
  pill_image_url TEXT,
  is_extended_release INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_drugs_choseong ON drugs(choseong);
CREATE INDEX IF NOT EXISTS idx_drugs_ingr_code ON drugs(ingr_code);

CREATE TABLE IF NOT EXISTS dur_rules (
  ingr_code_a TEXT NOT NULL,
  ingr_code_b TEXT NOT NULL,
  rule_type TEXT NOT NULL,
  severity TEXT NOT NULL,
  reason TEXT NOT NULL,
  PRIMARY KEY (ingr_code_a, ingr_code_b, rule_type)
);

CREATE TABLE IF NOT EXISTS drug_recalls (
  item_seq TEXT PRIMARY KEY,
  recall_reason TEXT NOT NULL,
  announced_at TEXT NOT NULL
);
