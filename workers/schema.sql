-- Cloudflare D1 (Free Plan: 5GB storage, 5M row reads/day)
-- Synchronized on-demand & nightly from MFDS (식약처) OpenAPI via Workers.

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
  catalog_revision TEXT,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_drugs_choseong ON drugs(choseong);
CREATE INDEX IF NOT EXISTS idx_drugs_ingr_code ON drugs(ingr_code);
CREATE INDEX IF NOT EXISTS idx_drugs_name ON drugs(item_name);
CREATE INDEX IF NOT EXISTS idx_drugs_updated_at ON drugs(updated_at);

CREATE TABLE IF NOT EXISTS dur_rules (
  ingr_code_a TEXT NOT NULL,
  ingr_code_b TEXT NOT NULL,
  rule_type TEXT NOT NULL,
  severity TEXT NOT NULL,
  reason TEXT NOT NULL,
  PRIMARY KEY (ingr_code_a, ingr_code_b, rule_type)
);

CREATE INDEX IF NOT EXISTS idx_dur_rules_ingr_b ON dur_rules(ingr_code_b);

CREATE TABLE IF NOT EXISTS drug_recalls (
  item_seq TEXT PRIMARY KEY,
  recall_reason TEXT NOT NULL,
  announced_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS scan_quotas (
  device_hash TEXT NOT NULL,
  kst_date TEXT NOT NULL,
  scan_count INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (device_hash, kst_date)
);

CREATE TABLE IF NOT EXISTS unmatched_drugs (
  raw_name TEXT NOT NULL,
  stripped_query TEXT NOT NULL,
  reason TEXT NOT NULL,
  miss_count INTEGER NOT NULL DEFAULT 1,
  last_seen_at TEXT NOT NULL,
  PRIMARY KEY (raw_name, reason)
);

CREATE INDEX IF NOT EXISTS idx_unmatched_drugs_count ON unmatched_drugs(miss_count DESC);
CREATE INDEX IF NOT EXISTS idx_unmatched_drugs_last_seen ON unmatched_drugs(last_seen_at);
