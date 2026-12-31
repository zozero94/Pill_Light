import {
  invalidateDurReadyFlagsCache,
  loadDurReadyFlags,
} from "./d1-drugs";
import {
  aggregateEfcyItems,
  buildDurContraindicationSnapshot,
  mergePipeIngredientCodes,
  redactMfdsError,
  unwrapMfdsResponse,
} from "./dur-sync";
import type {
  DrugDurInfoRow,
  DurRuleRow,
  ExistingMasterSnap,
  MfdsPagedFetchResult,
  WorkerEnv,
} from "./types";
import {
  buildMasterIndexFields,
  isExportOnlyDrugName,
  normalizeDrugClassLabel,
} from "./verifier";
import {
  DUR_MAX_SHRINK_RATIO,
  DUR_MIN_AUTHORITATIVE_PAIRS,
  ROLLING_EFCY_PAGES_PER_TICK,
  ROLLING_PERMIT_PAGES_PER_TICK,
  ROLLING_PILL_PAGES_PER_TICK,
  SYNC_KEY_DUR_RAW_TOTAL,
  SYNC_KEY_DUR_READY,
  SYNC_KEY_EFCY_CURSOR,
  SYNC_KEY_PERMIT_CURSOR,
  SYNC_KEY_PILL_CURSOR,
  encodeServiceKey,
  str,
} from "./worker-config";

async function fetchSyncCursor(db: D1Database, syncKey: string): Promise<number> {
  const row = await db
    .prepare("SELECT cursor_page FROM sync_state WHERE sync_key = ?1 LIMIT 1")
    .bind(syncKey)
    .first<{ cursor_page: number }>();
  return Math.max(1, row?.cursor_page ?? 1);
}

async function saveSyncCursor(
  db: D1Database,
  syncKey: string,
  cursorPage: number,
  totalCount: number,
): Promise<void> {
  await db
    .prepare(
      `INSERT INTO sync_state (sync_key, cursor_page, total_count, updated_at)
       VALUES (?1, ?2, ?3, ?4)
       ON CONFLICT(sync_key) DO UPDATE SET
         cursor_page = excluded.cursor_page,
         total_count = excluded.total_count,
         updated_at = excluded.updated_at`,
    )
    .bind(syncKey, cursorPage, totalCount, new Date().toISOString())
    .run();
}

async function fetchMfdsPageWithTotal(
  url: string,
  timeoutMs: number,
  endpointTag: string,
): Promise<MfdsPagedFetchResult> {
  try {
    const resp = await fetch(url, { signal: AbortSignal.timeout(timeoutMs) });
    if (!resp.ok) {
      console.error(JSON.stringify({ event: "mfds_sync_http_error", endpoint: endpointTag, status: resp.status }));
      return { items: [], totalCount: 0, failed: true };
    }
    const data = await resp.json();
    const unwrapped = unwrapMfdsResponse(data);
    if (unwrapped.headerFailed) {
      console.error(
        JSON.stringify({ event: "mfds_sync_result_code_error", endpoint: endpointTag, resultCode: unwrapped.resultCode }),
      );
      return { items: [], totalCount: 0, failed: true };
    }
    return {
      items: unwrapped.items,
      totalCount: unwrapped.totalCount,
      failed: false,
    };
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "mfds_sync_fetch_error",
        endpoint: endpointTag,
        error: redactMfdsError(err instanceof Error ? err.message : String(err)),
      }),
    );
    return { items: [], totalCount: 0, failed: true };
  }
}

async function loadExistingMasterRowsBySeq(
  db: D1Database,
  itemSeqs: string[],
): Promise<Map<string, ExistingMasterSnap>> {
  const map = new Map<string, ExistingMasterSnap>();
  if (itemSeqs.length === 0) return map;
  const chunkSize = 80;
  const statements: D1PreparedStatement[] = [];
  for (let i = 0; i < itemSeqs.length; i += chunkSize) {
    const chunk = itemSeqs.slice(i, i + chunkSize);
    const placeholders = chunk.map((_, idx) => `?${idx + 1}`).join(", ");
    statements.push(
      db
        .prepare(
          `SELECT item_seq, item_name, stem, form_cat, dosage_key,
                  ingr_name, drug_class, pill_image_url, permit_date
           FROM drug_master
           WHERE item_seq IN (${placeholders})`,
        )
        .bind(...chunk),
    );
  }
  const batchResults =
    statements.length === 1
      ? [await statements[0].all<ExistingMasterSnap & { item_seq: string }>()]
      : await db.batch<ExistingMasterSnap & { item_seq: string }>(statements);
  for (const res of batchResults) {
    for (const row of res.results ?? []) {
      map.set(row.item_seq, row);
    }
  }
  return map;
}

export async function syncDrugMasterRollingChunk(env: WorkerEnv): Promise<void> {
  const db = env.PILL_LIGHT_DB;
  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const nowIso = new Date().toISOString();

  // 1) Pill metadata chunk (12 pages = 1,200 rows/day)
  const pillCursor = await fetchSyncCursor(db, SYNC_KEY_PILL_CURSOR);
  const pillPageNums = Array.from({ length: ROLLING_PILL_PAGES_PER_TICK }, (_, i) => pillCursor + i);
  const pillResults = await Promise.all(
    pillPageNums.map((pageNo) =>
      fetchMfdsPageWithTotal(
        `https://apis.data.go.kr/1471000/MdcinGrnIdntfcInfoService03/getMdcinGrnIdntfcInfoList03?serviceKey=${svcKey}&pageNo=${pageNo}&numOfRows=100&type=json`,
        8000,
        "sync_pill",
      ),
    ),
  );
  const pillTotal = pillResults.find((r) => r.totalCount > 0)?.totalCount ?? 0;
  const pillItems = pillResults.flatMap((r) => r.items);
  const pillSeqs = Array.from(new Set(pillItems.map((it) => str(it.ITEM_SEQ)).filter(Boolean)));
  const existingForPill = await loadExistingMasterRowsBySeq(db, pillSeqs);
  const pillUpdates: D1PreparedStatement[] = [];
  for (const item of pillItems) {
    const itemSeq = str(item.ITEM_SEQ);
    if (!itemSeq) continue;
    const prev = existingForPill.get(itemSeq);
    if (!prev) continue;
    const imageUrl = str(item.ITEM_IMAGE) || null;
    const className = normalizeDrugClassLabel(str(item.CLASS_NAME));
    const nextImage = imageUrl ?? prev.pill_image_url;
    const nextClass = className || prev.drug_class;
    if (nextImage !== prev.pill_image_url || nextClass !== prev.drug_class) {
      pillUpdates.push(
        db
          .prepare(
            `UPDATE drug_master
             SET pill_image_url = ?1, drug_class = ?2, updated_at = ?3
             WHERE item_seq = ?4`,
          )
          .bind(nextImage, nextClass, nowIso, itemSeq),
      );
    }
  }
  for (let i = 0; i < pillUpdates.length; i += 100) {
    await db.batch(pillUpdates.slice(i, i + 100));
  }
  const pillMaxPage = pillTotal > 0 ? Math.ceil(pillTotal / 100) : 0;
  const pillAnyFailed = pillResults.some((r) => r.failed);
  if (!pillAnyFailed && pillMaxPage > 0) {
    const nextPillCursor = pillCursor + ROLLING_PILL_PAGES_PER_TICK > pillMaxPage
      ? 1
      : pillCursor + ROLLING_PILL_PAGES_PER_TICK;
    await saveSyncCursor(db, SYNC_KEY_PILL_CURSOR, nextPillCursor, pillTotal);
  }

  // 2) Product permit chunk (20 pages = 2,000 rows/day)
  const permitCursor = await fetchSyncCursor(db, SYNC_KEY_PERMIT_CURSOR);
  const permitPageNums = Array.from({ length: ROLLING_PERMIT_PAGES_PER_TICK }, (_, i) => permitCursor + i);
  const permitResults = await Promise.all(
    permitPageNums.map((pageNo) =>
      fetchMfdsPageWithTotal(
        `https://apis.data.go.kr/1471000/DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08?serviceKey=${svcKey}&pageNo=${pageNo}&numOfRows=100&type=json`,
        8000,
        "sync_permit",
      ),
    ),
  );
  const permitTotal = permitResults.find((r) => r.totalCount > 0)?.totalCount ?? 0;
  const permitItems = permitResults.flatMap((r) => r.items);
  const permitSeqs = Array.from(new Set(permitItems.map((it) => str(it.ITEM_SEQ)).filter(Boolean)));
  const existingForPermit = await loadExistingMasterRowsBySeq(db, permitSeqs);
  const permitWrites: D1PreparedStatement[] = [];
  let deletedCount = 0;
  let upsertedCount = 0;

  for (const item of permitItems) {
    const itemSeq = str(item.ITEM_SEQ);
    const itemName = str(item.ITEM_NAME);
    if (!itemSeq || !itemName) continue;
    const cancelDate = str(item.CANCEL_DATE);
    const cancelName = str(item.CANCEL_NAME);
    const isCancelled = Boolean(cancelDate || (cancelName && cancelName !== "정상") || isExportOnlyDrugName(itemName));
    const prev = existingForPermit.get(itemSeq);

    if (isCancelled) {
      if (prev) {
        permitWrites.push(db.prepare("DELETE FROM drug_master WHERE item_seq = ?1").bind(itemSeq));
        permitWrites.push(db.prepare("DELETE FROM drug_dur_info WHERE item_seq = ?1").bind(itemSeq));
        permitWrites.push(db.prepare("DELETE FROM drugs WHERE item_seq = ?1").bind(itemSeq));
        deletedCount += 1;
      }
      continue;
    }

    const ingrName = str(item.ITEM_INGR_NAME)
      .split("/")
      .map((s) => s.trim())
      .filter(Boolean)
      .slice(0, 6)
      .join("·");
    const drugClass = normalizeDrugClassLabel(str(item.PRDUCT_TYPE));
    const imgUrl = str(item.BIG_PRDT_IMG_URL) || null;
    const permitDate = str(item.ITEM_PERMIT_DATE) || null;

    const effectiveIngr = ingrName || prev?.ingr_name || "";
    const effectiveClass = prev?.drug_class || drugClass;
    const effectiveImg = prev?.pill_image_url || imgUrl;
    const effectivePermitDate = permitDate || prev?.permit_date || null;

    const idx = buildMasterIndexFields(itemName);
    if (
      prev &&
      prev.item_name === itemName &&
      prev.stem === idx.stem &&
      prev.form_cat === idx.formCat &&
      prev.dosage_key === idx.dosageKey &&
      prev.ingr_name === effectiveIngr &&
      prev.drug_class === effectiveClass &&
      prev.pill_image_url === effectiveImg &&
      prev.permit_date === effectivePermitDate
    ) {
      continue;
    }
    permitWrites.push(
      db
        .prepare(
          `INSERT INTO drug_master (
             item_seq, item_name, stem, stem_len, form_cat, is_er, dosage_key,
             vowels, choseong, jamo, ingr_name, drug_class, pill_image_url, permit_date, updated_at
           ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15)
           ON CONFLICT(item_seq) DO UPDATE SET
             item_name = excluded.item_name,
             stem = excluded.stem,
             stem_len = excluded.stem_len,
             form_cat = excluded.form_cat,
             is_er = excluded.is_er,
             dosage_key = excluded.dosage_key,
             vowels = excluded.vowels,
             choseong = excluded.choseong,
             jamo = excluded.jamo,
             ingr_name = CASE WHEN excluded.ingr_name != '' THEN excluded.ingr_name ELSE drug_master.ingr_name END,
             drug_class = CASE WHEN drug_master.drug_class != '' THEN drug_master.drug_class ELSE excluded.drug_class END,
             pill_image_url = COALESCE(drug_master.pill_image_url, excluded.pill_image_url),
             permit_date = COALESCE(excluded.permit_date, drug_master.permit_date),
             updated_at = excluded.updated_at`,
        )
        .bind(
          itemSeq,
          itemName,
          idx.stem,
          idx.stemLen,
          idx.formCat,
          idx.isEr,
          idx.dosageKey,
          idx.vowels,
          idx.choseong,
          idx.jamo,
          effectiveIngr,
          effectiveClass,
          effectiveImg,
          effectivePermitDate,
          nowIso,
        ),
    );
    upsertedCount += 1;
  }

  for (let i = 0; i < permitWrites.length; i += 100) {
    await db.batch(permitWrites.slice(i, i + 100));
  }

  const permitMaxPage = permitTotal > 0 ? Math.ceil(permitTotal / 100) : 0;
  const permitAnyFailed = permitResults.some((r) => r.failed);
  if (!permitAnyFailed && permitMaxPage > 0) {
    const nextPermitCursor = permitCursor + ROLLING_PERMIT_PAGES_PER_TICK > permitMaxPage
      ? 1
      : permitCursor + ROLLING_PERMIT_PAGES_PER_TICK;
    await saveSyncCursor(db, SYNC_KEY_PERMIT_CURSOR, nextPermitCursor, permitTotal);
  }

  console.log(
    JSON.stringify({
      event: "cron_drug_master_synced",
      pillCursor,
      pillUpdates: pillUpdates.length,
      permitCursor,
      upsertedCount,
      deletedCount,
      pillTotal,
      permitTotal,
    }),
  );
}

export async function syncEfcyMasterRollingChunk(env: WorkerEnv): Promise<void> {
  const db = env.PILL_LIGHT_DB;
  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const nowIso = new Date().toISOString();
  const cursor = await fetchSyncCursor(db, SYNC_KEY_EFCY_CURSOR);
  const pageNums = Array.from({ length: ROLLING_EFCY_PAGES_PER_TICK }, (_, i) => cursor + i);
  const results = await Promise.all(
    pageNums.map((pageNo) =>
      fetchMfdsPageWithTotal(
        `https://apis.data.go.kr/1471000/DURPrdlstInfoService03/getEfcyDplctInfoList03?serviceKey=${svcKey}&pageNo=${pageNo}&numOfRows=100&type=json`,
        8000,
        "sync_efcy",
      ),
    ),
  );
  const totalCount = results.find((r) => r.totalCount > 0)?.totalCount ?? 0;
  const aggBySeq = aggregateEfcyItems(results.flatMap((r) => r.items));

  const seqs = Array.from(aggBySeq.keys());
  const existingMap = new Map<string, DrugDurInfoRow>();
  if (seqs.length > 0) {
    const readStmts: D1PreparedStatement[] = [];
    for (let i = 0; i < seqs.length; i += 80) {
      const chunk = seqs.slice(i, i + 80);
      const placeholders = chunk.map((_, idx) => `?${idx + 1}`).join(", ");
      readStmts.push(
        db
          .prepare(
            `SELECT item_seq, ingr_codes, ingr_kor_name, efficacy_group FROM drug_dur_info WHERE item_seq IN (${placeholders})`,
          )
          .bind(...chunk),
      );
    }
    const readResults =
      readStmts.length === 1
        ? [await readStmts[0].all<DrugDurInfoRow>()]
        : await db.batch<DrugDurInfoRow>(readStmts);
    for (const res of readResults) {
      for (const row of res.results ?? []) {
        existingMap.set(row.item_seq, row);
      }
    }
  }

  const writes: D1PreparedStatement[] = [];
  for (const [itemSeq, agg] of aggBySeq.entries()) {
    const prev = existingMap.get(itemSeq);
    const nextCodes = mergePipeIngredientCodes(prev?.ingr_codes, agg.codes);
    const nextKor = prev?.ingr_kor_name || Array.from(agg.kor).slice(0, 6).join("·");
    const nextEff = agg.effGroup || prev?.efficacy_group || "";
    if (
      prev &&
      prev.ingr_codes === nextCodes &&
      prev.ingr_kor_name === nextKor &&
      prev.efficacy_group === nextEff
    ) {
      continue;
    }
    writes.push(
      db
        .prepare(
          `INSERT INTO drug_dur_info (item_seq, ingr_codes, ingr_kor_name, efficacy_group, updated_at)
           VALUES (?1, ?2, ?3, ?4, ?5)
           ON CONFLICT(item_seq) DO UPDATE SET
             ingr_codes = excluded.ingr_codes,
             ingr_kor_name = excluded.ingr_kor_name,
             efficacy_group = excluded.efficacy_group,
             updated_at = excluded.updated_at`,
        )
        .bind(itemSeq, nextCodes, nextKor, nextEff, nowIso),
    );
  }
  for (let i = 0; i < writes.length; i += 100) {
    await db.batch(writes.slice(i, i + 100));
  }

  const maxPage = totalCount > 0 ? Math.ceil(totalCount / 100) : 0;
  const anyFailed = results.some((r) => r.failed);
  if (!anyFailed && maxPage > 0) {
    const nextCursor = cursor + ROLLING_EFCY_PAGES_PER_TICK > maxPage ? 1 : cursor + ROLLING_EFCY_PAGES_PER_TICK;
    await saveSyncCursor(db, SYNC_KEY_EFCY_CURSOR, nextCursor, totalCount);
  }
  console.log(
    JSON.stringify({
      event: "cron_efcy_synced",
      cursor,
      updatedCount: writes.length,
      totalCount,
    }),
  );
}

export async function syncDurContraindicationRules(env: WorkerEnv, scheduledTimeMs: number): Promise<void> {
  const db = env.PILL_LIGHT_DB;
  const svcKey = encodeServiceKey(env.MFDS_SERVICE_KEY);
  const nowIso = new Date(scheduledTimeMs).toISOString();
  const baseUrl = `https://apis.data.go.kr/1471000/DURIrdntInfoService03/getUsjntTabooInfoList02?serviceKey=${svcKey}&numOfRows=100&type=json`;

  const probe = await fetch(`${baseUrl}&pageNo=1`, { signal: AbortSignal.timeout(8000) });
  if (probe.status === 403 || probe.status === 401) {
    console.log(JSON.stringify({ event: "cron_dur_rules_skipped_unregistered", status: probe.status }));
    return;
  }
  if (!probe.ok) {
    console.error(JSON.stringify({ event: "cron_dur_rules_http_error", status: probe.status }));
    return;
  }
  const firstUnwrapped = unwrapMfdsResponse(await probe.json());
  if (firstUnwrapped.headerFailed) {
    console.error(
      JSON.stringify({ event: "cron_dur_rules_header_error", resultCode: firstUnwrapped.resultCode }),
    );
    return;
  }
  const totalCount = firstUnwrapped.totalCount;
  const totalPages = Math.ceil(totalCount / 100);
  if (totalPages <= 0) return;

  // 1-page change-detection fast skip: on non-first Sundays of the month, skip fetching remaining pages
  // when totalCount matches the last synced snapshot (1 fetch, 0 D1 writes).
  const isFirstSundayOfMonth = new Date(scheduledTimeMs).getUTCDate() <= 7;
  const flags = await loadDurReadyFlags(db);
  const prevRawTotalRow = await db
    .prepare("SELECT total_count FROM sync_state WHERE sync_key = ?1")
    .bind(SYNC_KEY_DUR_RAW_TOTAL)
    .first<{ total_count: number }>();
  const prevRawTotal = Number(prevRawTotalRow?.total_count ?? 0);
  if (!isFirstSundayOfMonth && flags.durMasterReady && prevRawTotal > 0 && totalCount === prevRawTotal) {
    console.log(JSON.stringify({ event: "cron_dur_rules_unchanged_skipped", totalCount }));
    return;
  }

  const allItems: Array<Record<string, unknown>> = [...firstUnwrapped.items];
  for (let start = 2; start <= totalPages; start += 6) {
    const batchPages = Array.from({ length: Math.min(6, totalPages - start + 1) }, (_, idx) => start + idx);
    const batchRes = await Promise.all(
      batchPages.map((pageNo) => fetchMfdsPageWithTotal(`${baseUrl}&pageNo=${pageNo}`, 8000, "sync_dur_ingr")),
    );
    if (batchRes.some((r) => r.failed)) {
      console.error(JSON.stringify({ event: "cron_dur_rules_aborted_partial_failure", start }));
      return;
    }
    for (const r of batchRes) allItems.push(...r.items);
  }

  const snapshot = buildDurContraindicationSnapshot(allItems, false);
  const nextRules = snapshot.rules;
  if (nextRules.size < DUR_MIN_AUTHORITATIVE_PAIRS) {
    console.error(
      JSON.stringify({ event: "cron_dur_rules_aborted_floor_guard", parsedPairs: nextRules.size }),
    );
    return;
  }

  const existingRes = await db
    .prepare("SELECT ingr_code_a, ingr_code_b, reason FROM dur_rules WHERE rule_type = 'CONTRAINDICATION'")
    .all<DurRuleRow>();
  const existingMap = new Map<string, string>();
  for (const r of existingRes.results ?? []) {
    existingMap.set(`${r.ingr_code_a}|${r.ingr_code_b}`, r.reason);
  }

  if (existingMap.size > 0 && nextRules.size < Math.floor(existingMap.size * DUR_MAX_SHRINK_RATIO)) {
    console.error(
      JSON.stringify({
        event: "cron_dur_rules_aborted_shrink_guard",
        existingPairs: existingMap.size,
        parsedPairs: nextRules.size,
      }),
    );
    return;
  }

  const diffWrites: D1PreparedStatement[] = [];
  let addedNewPair = false;
  for (const [key, pair] of nextRules.entries()) {
    const prevReason = existingMap.get(key);
    if (prevReason === undefined) addedNewPair = true;
    if (prevReason !== pair.reason) {
      diffWrites.push(
        db
          .prepare(
            `INSERT INTO dur_rules (ingr_code_a, ingr_code_b, rule_type, severity, reason)
             VALUES (?1, ?2, 'CONTRAINDICATION', 'DANGER', ?3)
             ON CONFLICT(ingr_code_a, ingr_code_b, rule_type) DO UPDATE SET reason = excluded.reason`,
          )
          .bind(pair.codeA, pair.codeB, pair.reason),
      );
    }
  }
  for (const key of existingMap.keys()) {
    if (!nextRules.has(key)) {
      const [codeA, codeB] = key.split("|");
      diffWrites.push(
        db
          .prepare(
            "DELETE FROM dur_rules WHERE ingr_code_a = ?1 AND ingr_code_b = ?2 AND rule_type = 'CONTRAINDICATION'",
          )
          .bind(codeA, codeB),
      );
    }
  }
  for (let i = 0; i < diffWrites.length; i += 100) {
    await db.batch(diffWrites.slice(i, i + 100));
  }

  if (addedNewPair) {
    // Invalidate cached DUR_NONE_* rows via range scan so drugs affected by newly added rules re-resolve.
    await db
      .prepare("DELETE FROM drugs WHERE ingr_code >= 'DUR_NONE_' AND ingr_code < 'DUR_NONE`'")
      .run();
  }

  await saveSyncCursor(db, SYNC_KEY_DUR_RAW_TOTAL, 1, totalCount);
  if (!flags.durMasterReady) {
    await saveSyncCursor(db, SYNC_KEY_DUR_READY, 1, nextRules.size);
    invalidateDurReadyFlagsCache(db);
  }

  console.log(
    JSON.stringify({
      event: "cron_dur_rules_synced",
      totalCount,
      totalPairs: nextRules.size,
      diffCount: diffWrites.length,
      addedNewPair,
      isFirstSundayOfMonth,
    }),
  );
}
