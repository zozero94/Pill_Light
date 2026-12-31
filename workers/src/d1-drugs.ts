import type {
  ContraindicationPairDto,
  DrugDurInfoRow,
  DrugMasterRow,
  DrugMasterWithDurRow,
  DrugSummaryDto,
  DurReadyFlags,
  DurRuleRow,
  OcrCorrectionEntry,
  UnmatchedDrugEntry,
} from "./types";
import {
  extractChoseong,
  extractCoreProductStem,
  extractDosageFormCategory,
  extractDosageNumbers,
  extractHangulJungseongSkeleton,
  extractProductPrefixBeforeBracket,
  extractReleaseModifier,
  isExportOnlyDrugName,
  isVerifiedProductNameMatch,
  prefixRangeBounds,
  resolveMasterTypoMatch,
  splitDurIngredientCodes,
} from "./verifier";
import {
  normalizePair,
} from "./drug-dto-mapper";
import {
  DUR_READY_CACHE_TTL_MS,
  SYNC_KEY_DUR_READY,
  SYNC_KEY_EFCY_READY,
  isTestMockD1,
} from "./worker-config";

const durReadyFlagsWeakCache = new WeakMap<object, { value: DurReadyFlags; expiresAt: number }>();

let durReadyFlagsModuleCache: { value: DurReadyFlags; expiresAt: number } | null = null;

export async function upsertDrugsToD1(db: D1Database, drugs: DrugSummaryDto[]): Promise<void> {
  if (drugs.length === 0) return;
  const nowIso = new Date().toISOString();
  const statements = drugs.map((drug) =>
    db
      .prepare(
        `INSERT INTO drugs (
           item_seq, item_name, choseong, ingr_code, ingr_name, efficacy_group,
           one_line_efficacy, caution_tag, pill_image_url, is_extended_release,
           catalog_revision, updated_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
         ON CONFLICT(item_seq) DO UPDATE SET
           item_name = excluded.item_name,
           choseong = excluded.choseong,
           ingr_code = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
                  AND (
                    excluded.ingr_code NOT LIKE 'DUR_NONE_%'
                    OR drugs.ingr_code IS NULL
                    OR drugs.ingr_code = ''
                    OR drugs.ingr_code LIKE 'MFDS_%'
                    OR drugs.ingr_code LIKE 'OCR_%'
                    OR drugs.ingr_code LIKE 'DUR_NONE_%'
                  )
             THEN excluded.ingr_code
             ELSE COALESCE(drugs.ingr_code, excluded.ingr_code)
           END,
           ingr_name = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
                  AND (
                    excluded.ingr_code NOT LIKE 'DUR_NONE_%'
                    OR drugs.ingr_code IS NULL
                    OR drugs.ingr_code = ''
                    OR drugs.ingr_code LIKE 'MFDS_%'
                    OR drugs.ingr_code LIKE 'OCR_%'
                    OR drugs.ingr_code LIKE 'DUR_NONE_%'
                  )
             THEN excluded.ingr_name
             ELSE COALESCE(drugs.ingr_name, excluded.ingr_name)
           END,
           efficacy_group = CASE
             WHEN NULLIF(excluded.ingr_code, '') IS NOT NULL
                  AND excluded.ingr_code NOT LIKE 'MFDS_%'
                  AND excluded.ingr_code NOT LIKE 'OCR_%'
                  AND excluded.ingr_code NOT LIKE 'DUR_NONE_%'
             THEN excluded.efficacy_group
             ELSE COALESCE(NULLIF(drugs.efficacy_group, ''), excluded.efficacy_group)
           END,
           one_line_efficacy = CASE
             WHEN excluded.one_line_efficacy IS NOT NULL
                  AND excluded.one_line_efficacy != ''
                  AND excluded.one_line_efficacy NOT IN ('식약처 등록 의약품', '처방약 (약봉투 복약안내 확인)')
             THEN excluded.one_line_efficacy
             ELSE COALESCE(NULLIF(drugs.one_line_efficacy, ''), excluded.one_line_efficacy)
           END,
           caution_tag = COALESCE(excluded.caution_tag, drugs.caution_tag),
           pill_image_url = COALESCE(excluded.pill_image_url, drugs.pill_image_url),
           is_extended_release = MAX(drugs.is_extended_release, excluded.is_extended_release),
           catalog_revision = COALESCE(excluded.catalog_revision, drugs.catalog_revision),
           updated_at = excluded.updated_at`,
      )
      .bind(
        drug.itemSeq,
        drug.name,
        extractChoseong(drug.name),
        drug.ingredientCode,
        drug.ingredientName,
        drug.efficacyGroup,
        drug.oneLineEfficacy,
        drug.cautionTag,
        drug.pillImageUrl,
        drug.isExtendedRelease ? 1 : 0,
        drug.catalogRevision,
        nowIso,
      ),
  );
  await db.batch(statements);
}

export async function recordUnmatchedDrugsToD1(
  db: D1Database,
  entries: UnmatchedDrugEntry[],
): Promise<void> {
  if (entries.length === 0) return;
  const nowIso = new Date().toISOString();
  const statements = entries.slice(0, 16).map((entry) =>
    db
      .prepare(
        `INSERT INTO unmatched_drugs (raw_name, stripped_query, reason, miss_count, last_seen_at)
         VALUES (?1, ?2, ?3, 1, ?4)
         ON CONFLICT(raw_name, reason) DO UPDATE SET
           stripped_query = excluded.stripped_query,
           miss_count = unmatched_drugs.miss_count + 1,
           last_seen_at = excluded.last_seen_at`,
      )
      .bind(entry.rawName.slice(0, 80), entry.strippedQuery.slice(0, 80), entry.reason, nowIso),
  );
  await db.batch(statements);
}

export async function recordOcrCorrectionsToD1(
  db: D1Database,
  entries: OcrCorrectionEntry[],
): Promise<void> {
  if (entries.length === 0) return;
  const nowIso = new Date().toISOString();
  const statements = entries.slice(0, 16).map((entry) =>
    db
      .prepare(
        `INSERT INTO ocr_corrections (raw_name, matched_item_seq, matched_name, visual_cost, source, hit_count, last_seen_at)
         VALUES (?1, ?2, ?3, ?4, ?5, 1, ?6)
         ON CONFLICT(raw_name, matched_item_seq, source) DO UPDATE SET
           matched_name = excluded.matched_name,
           visual_cost = excluded.visual_cost,
           hit_count = ocr_corrections.hit_count + 1,
           last_seen_at = excluded.last_seen_at`,
      )
      .bind(
        entry.rawName.slice(0, 80),
        entry.matchedItemSeq.slice(0, 40),
        entry.matchedName.slice(0, 120),
        entry.visualCost,
        entry.source ?? "auto",
        nowIso,
      ),
  );
  await db.batch(statements);
}

export async function fetchCachedContraindications(
  db: D1Database,
  ingredientCodes: string[],
): Promise<ContraindicationPairDto[]> {
  const uniqueCodes = Array.from(new Set(ingredientCodes.flatMap((c) => splitDurIngredientCodes(c))));
  if (uniqueCodes.length === 0) return [];
  const pairMap = new Map<string, ContraindicationPairDto>();
  const chunkSize = 15;
  const statements: D1PreparedStatement[] = [];
  for (let i = 0; i < uniqueCodes.length; i += chunkSize) {
    const chunk = uniqueCodes.slice(i, i + chunkSize);
    const placeholders = chunk.map((_, idx) => `?${idx + 1}`).join(", ");
    statements.push(
      db
        .prepare(
          `SELECT ingr_code_a, ingr_code_b, reason
           FROM dur_rules
           WHERE rule_type = 'CONTRAINDICATION'
             AND (ingr_code_a IN (${placeholders}) OR ingr_code_b IN (${placeholders}))
           ORDER BY ingr_code_a, ingr_code_b
           LIMIT 500`,
        )
        .bind(...chunk),
    );
  }
  const batchResults =
    statements.length === 1
      ? [await statements[0].all<DurRuleRow>()]
      : await db.batch<DurRuleRow>(statements);
  for (const res of batchResults) {
    const rows = res.results ?? [];
    if (rows.length >= 500) {
      console.warn(JSON.stringify({ event: "dur_rules_fetch_truncated", limit: 500 }));
    }
    for (const r of rows) {
      const normalized = normalizePair({
        codeA: r.ingr_code_a,
        codeB: r.ingr_code_b,
        reason: r.reason,
      });
      pairMap.set(`${normalized.codeA}|${normalized.codeB}`, normalized);
    }
  }
  return Array.from(pairMap.values());
}

export async function loadDurReadyFlags(db: D1Database): Promise<DurReadyFlags> {
  const now = Date.now();
  const useWeakCache = isTestMockD1(db);
  const cached = useWeakCache ? durReadyFlagsWeakCache.get(db) : durReadyFlagsModuleCache;
  if (cached && cached.expiresAt > now) {
    return cached.value;
  }
  const fallback: DurReadyFlags = { efcyMasterReady: false, durMasterReady: false };
  try {
    const res = await db
      .prepare(
        "SELECT sync_key, cursor_page FROM sync_state WHERE sync_key IN (?1, ?2)",
      )
      .bind(SYNC_KEY_EFCY_READY, SYNC_KEY_DUR_READY)
      .all<{ sync_key: string; cursor_page: number }>();
    let efcyMasterReady = false;
    let durMasterReady = false;
    for (const row of res.results ?? []) {
      if (row.sync_key === SYNC_KEY_EFCY_READY && row.cursor_page >= 1) efcyMasterReady = true;
      if (row.sync_key === SYNC_KEY_DUR_READY && row.cursor_page >= 1) durMasterReady = true;
    }
    const value: DurReadyFlags = { efcyMasterReady, durMasterReady };
    const entry = { value, expiresAt: now + DUR_READY_CACHE_TTL_MS };
    if (useWeakCache) {
      durReadyFlagsWeakCache.set(db, entry);
    } else {
      durReadyFlagsModuleCache = entry;
    }
    return value;
  } catch {
    return fallback;
  }
}

export async function loadDrugDurInfoSafe(
  db: D1Database,
  itemSeq: string,
): Promise<{ ok: boolean; row: DrugDurInfoRow | null }> {
  if (!itemSeq) return { ok: true, row: null };
  try {
    const row = await db
      .prepare(
        "SELECT item_seq, ingr_codes, ingr_kor_name, efficacy_group FROM drug_dur_info WHERE item_seq = ?1 LIMIT 1",
      )
      .bind(itemSeq)
      .first<DrugDurInfoRow>();
    return { ok: true, row: row ?? null };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "d1_read_skipped",
        op: "load_drug_dur_info",
        error: err instanceof Error ? err.message : String(err),
      }),
    );
    return { ok: false, row: null };
  }
}

export async function resolveCanonicalFromDrugMaster(
  db: D1Database,
  rawName: string,
): Promise<
  | { status: "matched"; row: DrugMasterRow; recovered: boolean; visualCost: number }
  | { status: "ambiguous"; ambiguousNames: string[] }
  | { status: "none" }
> {
  const stem = extractCoreProductStem(rawName);
  const stemLen = Array.from(stem).length;
  if (stemLen < 2) return { status: "none" };

  const stemBounds = prefixRangeBounds(stem);
  const exactStatements: D1PreparedStatement[] = [
    db
      .prepare(
        `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                ingr_name, drug_class, pill_image_url, permit_date
         FROM drug_master
         WHERE stem = ?1
         LIMIT 30`,
      )
      .bind(stem),
  ];
  if (stemBounds) {
    exactStatements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE item_name >= ?1 AND item_name < ?2
           LIMIT 30`,
        )
        .bind(stemBounds.lower, stemBounds.upper),
    );
  }
  const exactBatches = await db.batch<DrugMasterRow>(exactStatements);
  const exactBySeq = new Map<string, DrugMasterRow>();
  for (const batch of exactBatches) {
    for (const row of batch.results ?? []) {
      if (isExportOnlyDrugName(row.item_name)) continue;
      if (!exactBySeq.has(row.item_seq)) exactBySeq.set(row.item_seq, row);
    }
  }

  const exactCandidates = Array.from(exactBySeq.values()).filter((row) =>
    isVerifiedProductNameMatch(rawName, row.item_name),
  );
  if (exactCandidates.length > 0) {
    const targetNums = extractDosageNumbers(rawName);
    const score = (row: DrugMasterRow): number => {
      let s = 0;
      const candNums = row.dosage_key ? row.dosage_key.split("/").filter(Boolean) : [];
      if (
        targetNums.length > 0 &&
        targetNums.length === candNums.length &&
        targetNums.every((n, i) => n === candNums[i])
      ) {
        s += 100;
      } else if (targetNums.length > 0) {
        s += targetNums.filter((n) => candNums.includes(n)).length * 20;
      }
      if (row.pill_image_url) s += 5;
      return s;
    };
    const best = exactCandidates.sort((a, b) => score(b) - score(a))[0];
    return { status: "matched", row: best, recovered: false, visualCost: 0 };
  }

  const formCat = extractDosageFormCategory(rawName);
  if (!formCat) return { status: "none" };
  const isEr = extractReleaseModifier(rawName) === "ER" ? 1 : 0;
  const vowels = extractHangulJungseongSkeleton(stem);
  const dosageKey = extractDosageNumbers(rawName).join("/");
  const minLen = Math.max(2, stemLen - 1);
  const maxLen = stemLen + 1;
  const firstCharBounds = prefixRangeBounds(Array.from(stem)[0] ?? "");

  const altFormCat = formCat === "LIQUID" ? "OTHER" : formCat;
  const statements: D1PreparedStatement[] = [
    db
      .prepare(
        `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                ingr_name, drug_class, pill_image_url, permit_date
         FROM drug_master
         WHERE form_cat IN (?1, ?2) AND is_er = ?3 AND stem_len = ?4 AND vowels = ?5
         LIMIT 60`,
      )
      .bind(formCat, altFormCat, isEr, stemLen, vowels),
  ];

  if (firstCharBounds) {
    statements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE stem >= ?1 AND stem < ?2 AND form_cat IN (?3, ?4) AND is_er = ?5 AND stem_len BETWEEN ?6 AND ?7
           LIMIT 120`,
        )
        .bind(firstCharBounds.lower, firstCharBounds.upper, formCat, altFormCat, isEr, minLen, maxLen),
    );
  }

  if (dosageKey) {
    statements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE form_cat IN (?1, ?2) AND is_er = ?3 AND dosage_key = ?4 AND stem_len BETWEEN ?5 AND ?6
           LIMIT 80`,
        )
        .bind(formCat, altFormCat, isEr, dosageKey, minLen, maxLen),
    );
  }

  if (stemLen >= 4) {
    const stemChoseongBounds = prefixRangeBounds(extractChoseong(stem));
    if (stemChoseongBounds) {
      statements.push(
        db
          .prepare(
            `SELECT item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
                    ingr_name, drug_class, pill_image_url, permit_date
             FROM drug_master
             WHERE choseong >= ?1 AND choseong < ?2
             LIMIT 40`,
          )
          .bind(stemChoseongBounds.lower, stemChoseongBounds.upper),
      );
    }
  }

  const batchResults = await db.batch<DrugMasterRow>(statements);
  const bySeq = new Map<string, DrugMasterRow>();
  for (const res of batchResults) {
    for (const row of res.results ?? []) {
      if (isExportOnlyDrugName(row.item_name)) continue;
      if (!bySeq.has(row.item_seq)) bySeq.set(row.item_seq, row);
    }
  }

  const typoCandidates = Array.from(bySeq.values()).map((row) => ({
    row,
    itemSeq: row.item_seq,
    itemName: row.item_name,
    stem: row.stem,
    formCat: row.form_cat,
    isEr: row.is_er,
    dosageKey: row.dosage_key,
    ingrName: row.ingr_name,
  }));

  const resolution = resolveMasterTypoMatch(rawName, typoCandidates);
  if (resolution.status === "matched") {
    return {
      status: "matched",
      row: resolution.match.candidate.row,
      recovered: resolution.match.rawJamoDist > 0,
      visualCost: resolution.match.visualCost,
    };
  }
  if (resolution.status === "ambiguous") {
    const seen = new Set<string>();
    const ambiguousNames: string[] = [];
    for (const c of resolution.candidates) {
      const displayName = extractProductPrefixBeforeBracket(c.itemName).trim();
      if (!displayName || seen.has(displayName)) continue;
      seen.add(displayName);
      ambiguousNames.push(displayName);
      if (ambiguousNames.length >= 3) break;
    }
    return ambiguousNames.length > 0 ? { status: "ambiguous", ambiguousNames } : { status: "none" };
  }
  return { status: "none" };
}

export async function searchDrugMasterRows(
  db: D1Database,
  effectiveQ: string,
  compactQ: string,
): Promise<DrugMasterWithDurRow[]> {
  const qBounds = prefixRangeBounds(effectiveQ);
  const stemKey = compactQ.replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
  const stemBounds = prefixRangeBounds(stemKey);
  if (!qBounds) return [];

  const isChoseongOnly = /^[ㄱ-ㅎ]+$/.test(effectiveQ);
  if (isChoseongOnly) {
    const choRes = await db
      .prepare(
        `SELECT m.item_seq, m.item_name, m.stem, m.stem_len, m.form_cat, m.is_er, m.dosage_key,
                m.ingr_name, m.drug_class, m.pill_image_url, m.permit_date,
                d.ingr_codes AS dur_ingr_codes, d.ingr_kor_name AS dur_ingr_kor_name, d.efficacy_group AS dur_efficacy_group
         FROM drug_master m
         LEFT JOIN drug_dur_info d ON d.item_seq = m.item_seq
         WHERE m.choseong >= ?1 AND m.choseong < ?2
         LIMIT 20`,
      )
      .bind(qBounds.lower, qBounds.upper)
      .all<DrugMasterWithDurRow>();
    return choRes.results ?? [];
  }

  const selectCols = `SELECT m.item_seq, m.item_name, m.stem, m.stem_len, m.form_cat, m.is_er, m.dosage_key,
                m.ingr_name, m.drug_class, m.pill_image_url, m.permit_date,
                d.ingr_codes AS dur_ingr_codes, d.ingr_kor_name AS dur_ingr_kor_name, d.efficacy_group AS dur_efficacy_group
         FROM drug_master m
         LEFT JOIN drug_dur_info d ON d.item_seq = m.item_seq`;

  const statements: D1PreparedStatement[] = [
    db.prepare(`${selectCols} WHERE m.item_name >= ?1 AND m.item_name < ?2 LIMIT 20`).bind(qBounds.lower, qBounds.upper),
  ];
  if (stemBounds) {
    statements.push(
      db.prepare(`${selectCols} WHERE m.stem >= ?1 AND m.stem < ?2 LIMIT 20`).bind(stemBounds.lower, stemBounds.upper),
    );
  }
  const coreStem = extractCoreProductStem(effectiveQ);
  const coreStemBounds = coreStem.length >= 2 && coreStem !== stemKey ? prefixRangeBounds(coreStem) : null;
  if (coreStemBounds) {
    statements.push(
      db.prepare(`${selectCols} WHERE m.stem >= ?1 AND m.stem < ?2 LIMIT 20`).bind(coreStemBounds.lower, coreStemBounds.upper),
    );
  }

  const batchResults = await db.batch<DrugMasterWithDurRow>(statements);
  const rows: DrugMasterWithDurRow[] = [];
  const seen = new Set<string>();
  for (const res of batchResults) {
    for (const r of res.results ?? []) {
      if (!seen.has(r.item_seq)) {
        seen.add(r.item_seq);
        rows.push(r);
        if (rows.length >= 20) return rows;
      }
    }
  }
  return rows;
}

export function invalidateDurReadyFlagsCache(db: D1Database): void {
  if (isTestMockD1(db)) {
    durReadyFlagsWeakCache.delete(db);
  } else {
    durReadyFlagsModuleCache = null;
  }
}
