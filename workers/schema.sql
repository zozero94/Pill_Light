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

CREATE TABLE IF NOT EXISTS drug_master (
  item_seq TEXT PRIMARY KEY,
  item_name TEXT NOT NULL,
  stem TEXT NOT NULL,
  stem_len INTEGER NOT NULL,
  form_cat TEXT NOT NULL,
  is_er INTEGER NOT NULL DEFAULT 0,
  dosage_key TEXT NOT NULL DEFAULT '',
  vowels TEXT NOT NULL DEFAULT '',
  choseong TEXT NOT NULL,
  jamo TEXT NOT NULL,
  ingr_name TEXT NOT NULL DEFAULT '',
  drug_class TEXT NOT NULL DEFAULT '',
  pill_image_url TEXT,
  permit_date TEXT,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_drug_master_stem ON drug_master(stem);
CREATE INDEX IF NOT EXISTS idx_drug_master_fuzzy_bucket ON drug_master(form_cat, is_er, stem_len, vowels);
CREATE INDEX IF NOT EXISTS idx_drug_master_dosage ON drug_master(form_cat, is_er, dosage_key);
CREATE INDEX IF NOT EXISTS idx_drug_master_choseong ON drug_master(choseong);
CREATE INDEX IF NOT EXISTS idx_drug_master_name ON drug_master(item_name);

CREATE TABLE IF NOT EXISTS sync_state (
  sync_key TEXT PRIMARY KEY,
  cursor_page INTEGER NOT NULL DEFAULT 1,
  total_count INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS ocr_corrections (
  raw_name TEXT NOT NULL,
  matched_item_seq TEXT NOT NULL,
  matched_name TEXT NOT NULL,
  visual_cost REAL NOT NULL,
  source TEXT NOT NULL DEFAULT 'auto',
  hit_count INTEGER NOT NULL DEFAULT 1,
  last_seen_at TEXT NOT NULL,
  PRIMARY KEY (raw_name, matched_item_seq, source)
);

CREATE INDEX IF NOT EXISTS idx_ocr_corrections_last_seen ON ocr_corrections(last_seen_at);

CREATE TABLE IF NOT EXISTS drug_dur_info (
  item_seq TEXT PRIMARY KEY,
  ingr_codes TEXT NOT NULL DEFAULT '',
  ingr_kor_name TEXT NOT NULL DEFAULT '',
  efficacy_group TEXT NOT NULL DEFAULT '',
  updated_at TEXT NOT NULL
);

CREATE VIRTUAL TABLE IF NOT EXISTS drug_master_fts USING fts5(
  item_seq UNINDEXED,
  item_name,
  ingr_name,
  ingr_kor_name,
  choseong,
  tokenize='trigram'
);
