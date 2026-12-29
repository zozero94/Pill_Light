import assert from "node:assert/strict";
import test from "node:test";
import worker from "../src/index.ts";

type FakeDrugRow = {
  item_seq: string;
  item_name: string;
  ingr_code: string;
  ingr_name: string;
  efficacy_group: string;
  one_line_efficacy: string;
  caution_tag: string | null;
  pill_image_url: string | null;
  is_extended_release: number;
  catalog_revision: string | null;
  updated_at: string;
  choseong?: string;
};

type MockD1Options = {
  drugs?: FakeDrugRow[];
  drugMaster?: Array<{
    item_seq: string;
    item_name: string;
    stem: string;
    stem_len: number;
    form_cat: string;
    is_er: number;
    dosage_key: string;
    ingr_name: string;
    drug_class: string;
    pill_image_url: string | null;
    permit_date: string | null;
  }>;
  drugDurInfo?: Array<{
    item_seq: string;
    ingr_codes: string;
    ingr_kor_name: string;
    efficacy_group: string;
  }>;
  syncState?: Array<{ sync_key: string; cursor_page: number; total_count?: number }>;
  durRules?: Array<{ ingr_code_a: string; ingr_code_b: string; reason: string }>;
  quotaCount?: number;
  failQuota?: boolean;
  failBatch?: boolean;
  failDurInfo?: boolean;
};

function createMockCtx() {
  const pending: Promise<unknown>[] = [];
  return {
    ctx: {
      waitUntil(p: Promise<unknown>) {
        pending.push(p.catch(() => undefined));
      },
      passThroughOnException() {},
    } as unknown as ExecutionContext,
    async flush() {
      await Promise.all(pending);
    },
  };
}

function createMockD1(options: MockD1Options = {}) {
  const drugs = [...(options.drugs ?? [])];
  const drugMaster = [...(options.drugMaster ?? [])];
  const drugDurInfo = [...(options.drugDurInfo ?? [])];
  const syncState = [...(options.syncState ?? [])];
  const durRules = [...(options.durRules ?? [])];
  const quotas = new Map<string, number>();
  const quotaWrites: unknown[][] = [];
  const unmatchedWrites: unknown[][] = [];
  const correctionWrites: unknown[][] = [];
  const durRuleWrites: unknown[][] = [];
  const durRuleDeletes: unknown[][] = [];

  const makeStmt = (sql: string, bound: unknown[] = []) => ({
    sql,
    bind(...args: unknown[]) {
      return makeStmt(sql, args);
    },
    async first<T = Record<string, unknown>>(): Promise<T | null> {
      if (sql.includes("FROM scan_quotas") || sql.includes("INSERT INTO scan_quotas")) {
        if (options.failQuota) {
          throw new Error("D1_ERROR: free tier daily row write limit exceeded");
        }
        if (sql.includes("INSERT INTO scan_quotas")) {
          quotaWrites.push(bound);
        }
        const key = String(bound[0] ?? "");
        const date = String(bound[1] ?? "");
        const limit = Number(bound[2] ?? 10);
        const k = `${key}|${date}`;
        const next = (options.quotaCount ?? quotas.get(k) ?? 0) + 1;
        quotas.set(k, next);
        return (next <= limit ? { count: next } : null) as T | null;
      }
      if (sql.includes("FROM drugs") && sql.includes("WHERE item_seq = ?1")) {
        const seq = String(bound[0] ?? "");
        return (drugs.find((d) => d.item_seq === seq) ?? null) as T | null;
      }
      if (sql.includes("FROM drug_dur_info") && sql.includes("WHERE item_seq = ?1")) {
        if (options.failDurInfo) {
          throw new Error("D1_ERROR: transient read error");
        }
        const seq = String(bound[0] ?? "");
        return (drugDurInfo.find((d) => d.item_seq === seq) ?? null) as T | null;
      }
      if (sql.includes("FROM sync_state") && sql.includes("WHERE sync_key = ?1")) {
        const key = String(bound[0] ?? "");
        const hit = syncState.find((r) => r.sync_key === key) ?? null;
        return (hit ? { ...hit, total_count: hit.total_count ?? 0 } : null) as T | null;
      }
      return null;
    },
    async all<T = Record<string, unknown>>(): Promise<{ results: T[] }> {
      if (sql.includes("FROM sync_state")) {
        const keys = new Set(bound.map(String));
        return { results: syncState.filter((r) => keys.has(r.sync_key)) as T[] };
      }
      if (sql.includes("FROM drug_master")) {
        if (sql.includes("WHERE stem = ?1")) {
          const stem = String(bound[0] ?? "");
          return { results: drugMaster.filter((r) => r.stem === stem) as T[] };
        }
        const start = String(bound[0] ?? "");
        const end = String(bound[1] ?? "\uffff");
        return { results: drugMaster.filter((r) => r.item_name >= start && r.item_name < end) as T[] };
      }
      if (sql.includes("FROM drugs")) {
        const start = String(bound[0] ?? "");
        const end = String(bound[1] ?? "\uffff");
        const matched = drugs.filter((d) => {
          const nameHit = d.item_name >= start && d.item_name < end;
          const choHit = (d.choseong ?? "") >= start && (d.choseong ?? "") < end;
          return nameHit || choHit;
        });
        return { results: matched as T[] };
      }
      if (sql.includes("FROM dur_rules")) {
        const codes = new Set(bound.map(String));
        const matched = durRules.filter(
          (r) => codes.has(r.ingr_code_a) || codes.has(r.ingr_code_b),
        );
        return { results: matched as T[] };
      }
      return { results: [] };
    },
    async run() {
      if (sql.includes("INSERT INTO unmatched_drugs")) {
        unmatchedWrites.push(bound);
      }
      if (sql.includes("INSERT INTO ocr_corrections")) {
        correctionWrites.push(bound);
      }
      if (sql.includes("INSERT INTO dur_rules")) {
        durRuleWrites.push(bound);
      }
      if (sql.includes("DELETE FROM dur_rules")) {
        durRuleDeletes.push(bound);
      }
      return { success: true, meta: { changes: 1 } };
    },
  });

  return {
    db: {
      prepare(sql: string) {
        return makeStmt(sql);
      },
      async batch(stmts: Array<{ sql?: string; all: () => Promise<unknown>; run: () => Promise<unknown> }>) {
        if (options.failBatch) {
          throw new Error("D1_ERROR: free tier daily row write limit exceeded");
        }
        return Promise.all(
          stmts.map((s) => (typeof s.sql === "string" && /^\s*SELECT\b/i.test(s.sql) ? s.all() : s.run())),
        );
      },
    } as unknown as D1Database,
    quotaWrites,
    unmatchedWrites,
    correctionWrites,
    durRuleWrites,
    durRuleDeletes,
  };
}

function createEnv(db: D1Database) {
  return {
    PILL_LIGHT_DB: db,
    GEMINI_API_KEY: "test-gemini-key",
    MFDS_SERVICE_KEY: "test-mfds-key",
  } as unknown as Parameters<typeof worker.fetch>[1];
}

test("GET /v1/drugs/search returns empty array for short queries without hitting fetch", async () => {
  const { db } = createMockD1();
  const { ctx } = createMockCtx();
  let fetchCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalls += 1;
    throw new Error("unexpected fetch");
  };
  try {
    const emptyRes = await worker.fetch(new Request("https://edge.test/v1/drugs/search?q="), createEnv(db), ctx);
    assert.equal(emptyRes.status, 200);
    assert.deepEqual(await emptyRes.json(), { items: [] });

    const oneCharRes = await worker.fetch(new Request("https://edge.test/v1/drugs/search?q=타"), createEnv(db), ctx);
    assert.equal(oneCharRes.status, 200);
    assert.deepEqual(await oneCharRes.json(), { items: [] });
    assert.equal(fetchCalls, 0);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("GET /v1/drugs/search serves cached D1 prefix matches without external MFDS calls", async () => {
  const nowIso = new Date().toISOString();
  const cachedDrugs: FakeDrugRow[] = [
    ...[1, 2, 3, 4, 5].map((idx) => ({
      item_seq: `20210000${idx}`,
      item_name: `타이레놀정${idx}00밀리그램`,
      ingr_code: `D00012${idx}`,
      ingr_name: "아세트아미노펜",
      efficacy_group: "해열진통",
      one_line_efficacy: "두통·발열 완화",
      caution_tag: null,
      pill_image_url: null,
      is_extended_release: 0,
      catalog_revision: "20260309",
      updated_at: nowIso,
      choseong: "ㅌㅇㄹㄴㅈ",
    })),
    {
      item_seq: "HTFS_100",
      item_name: "타이업 비타민C",
      ingr_code: "HTFS_100",
      ingr_name: "비타민C",
      efficacy_group: "영양제",
      one_line_efficacy: "항산화",
      caution_tag: null,
      pill_image_url: null,
      is_extended_release: 0,
      catalog_revision: "20260309",
      updated_at: nowIso,
      choseong: "ㅌㅇㅇㅂㅌㅁ",
    },
  ];
  const { db } = createMockD1({ drugs: cachedDrugs });
  const { ctx } = createMockCtx();
  let fetchCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalls += 1;
    return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%ED%83%80%EC%9D%B4"),
      createEnv(db),
      ctx,
    );
    assert.equal(res.status, 200);
    const body = (await res.json()) as { items: Array<{ itemSeq: string; name: string }> };
    assert.equal(body.items.length, 6);
    assert.equal(body.items[0].itemSeq, "202100001");
    assert.equal(fetchCalls, 0);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/drugs/enrich validates input, serves D1 fast-path, and enforces quota", async () => {
  const nowIso = new Date().toISOString();
  const { db } = createMockD1({
    drugs: [
      {
        item_seq: "202100001",
        item_name: "타이레놀정500밀리그램",
        ingr_code: "D000123",
        ingr_name: "아세트아미노펜",
        efficacy_group: "해열진통",
        one_line_efficacy: "두통·발열 완화",
        caution_tag: null,
        pill_image_url: null,
        is_extended_release: 0,
        catalog_revision: "20260309",
        updated_at: nowIso,
      },
    ],
    durRules: [{ ingr_code_a: "D000123", ingr_code_b: "D000999", reason: "병용금기" }],
  });
  const { ctx } = createMockCtx();

  const shortRes = await worker.fetch(
    new Request("https://edge.test/v1/drugs/enrich", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ itemSeq: "202100001", name: "타" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(shortRes.status, 400);

  const fastRes = await worker.fetch(
    new Request("https://edge.test/v1/drugs/enrich", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ itemSeq: "202100001", name: "타이레놀정" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(fastRes.status, 200);
  const fastBody = (await fastRes.json()) as {
    drug: { itemSeq: string; ingredientCode: string };
    contraindicationPairs: Array<{ codeA: string; codeB: string }>;
  };
  assert.equal(fastBody.drug.itemSeq, "202100001");
  assert.equal(fastBody.drug.ingredientCode, "D000123");
  assert.equal(fastBody.contraindicationPairs.length, 1);

  const quotaBlocked = createMockD1({ quotaCount: 9999 });
  const quotaRes = await worker.fetch(
    new Request("https://edge.test/v1/drugs/enrich", {
      method: "POST",
      headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4" },
      body: JSON.stringify({ itemSeq: "missing", name: "미등록약정" }),
    }),
    createEnv(quotaBlocked.db),
    ctx,
  );
  assert.equal(quotaRes.status, 429);
});

test("POST /v1/bag/parse validates payload and enforces daily scan quota", async () => {
  const { db } = createMockD1({ quotaCount: 9999 });
  const { ctx } = createMockCtx();

  const badJson = await worker.fetch(
    new Request("https://edge.test/v1/bag/parse", {
      method: "POST",
      body: "{bad",
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(badJson.status, 400);

  const missingImg = await worker.fetch(
    new Request("https://edge.test/v1/bag/parse", {
      method: "POST",
      body: JSON.stringify({ imageBase64: "short" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(missingImg.status, 400);

  // Valid JPEG magic header (/9j/) repeated to exceed 32 chars
  const fakeJpegBase64 = `/9j/${"A".repeat(60)}`;
  const quotaRes = await worker.fetch(
    new Request("https://edge.test/v1/bag/parse", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "CF-Connecting-IP": "5.6.7.8",
        "X-Device-Id": "device_12345678",
      },
      body: JSON.stringify({ imageBase64: fakeJpegBase64, mimeType: "image/jpeg" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(quotaRes.status, 429);
});

test("POST /v1/bag/parse merges duplicate itemSeq, prefers oral dosage, and survives prototype-key names", async () => {
  const { db } = createMockD1({
    drugs: [
      {
        item_seq: "200704314",
        item_name: "펠루비정(펠루비프로펜)",
        ingr_code: "M040001",
        ingr_name: "펠루비프로펜",
        efficacy_group: "소염진통",
        one_line_efficacy: "염증과 통증을 줄여주는 약",
        caution_tag: null,
        pill_image_url: "https://nedrug.mfds.go.kr/pelubi.jpg",
        is_extended_release: 0,
        catalog_revision: "20261201",
        updated_at: "2026-12-01T00:00:00Z",
        choseong: "ㅍㄹㅂㅈ",
      },
      {
        item_seq: "201000999",
        item_name: "뉴히알유니점안액0.15%",
        ingr_code: "M090002",
        ingr_name: "히알루론산나트륨",
        efficacy_group: "안구건조",
        one_line_efficacy: "눈을 촉촉하게 해주는 점안액",
        caution_tag: null,
        pill_image_url: null,
        is_extended_release: 0,
        catalog_revision: "20261201",
        updated_at: "2026-12-01T00:00:00Z",
        choseong: "ㄴㅎㅇㅇㄴㅈㅇㅇ",
      },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const fakeJpegBase64 = `/9j/${"A".repeat(60)}`;
  const geminiPayload = {
    is_pharmacy_bag: true,
    visible_text: "펠루비정 1 2 20\n펠루비정 1 2 20\n뉴히알유니점안액0.15% 1 2 30\nconstructor 1 0 0",
    drugs: [
      {
        printed_name: "펠루비정",
        evidence_line: "펠루비정 1 2 20",
        bag_guidance: "",
        daily_count: 2,
        total_days: 20,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "뉴히알유니점안액0.15%",
        evidence_line: "뉴히알유니점안액0.15% 1 2 30",
        bag_guidance: "",
        daily_count: 2,
        total_days: 30,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "constructor",
        evidence_line: "constructor 1 0 0",
        bag_guidance: "",
        daily_count: 0,
        total_days: 0,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 2,
    total_days: 30,
    meal_relation: "식후 30분",
  };
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      return new Response(
        JSON.stringify({
          steps: [{ type: "model_output", content: [{ type: "text", text: JSON.stringify(geminiPayload) }] }],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    if (
      url.includes("DrbEasyDrugInfoService") ||
      url.includes("DrugPrdtPrmsnInfoService08") ||
      url.includes("MdcinGrnIdntfcInfoService03") ||
      url.includes("getDurPrdlstInfoList03")
    ) {
      if (url.includes(encodeURIComponent("펠루비"))) {
        return new Response(
          JSON.stringify({
            body: {
              items: [
                {
                  itemSeq: "200704314",
                  itemName: "펠루비정(펠루비프로펜)",
                  ITEM_SEQ: "200704314",
                  ITEM_NAME: "펠루비정(펠루비프로펜)",
                  ENTP_NAME: "대원제약",
                  entpName: "대원제약",
                  efcyQesitm: "염증과 통증을 줄여주는 약",
                  ITEM_IMAGE: "https://nedrug.mfds.go.kr/pelubi.jpg",
                  itemImage: "https://nedrug.mfds.go.kr/pelubi.jpg",
                  CHART: "정제",
                },
              ],
            },
          }),
          { status: 200, headers: { "content-type": "application/json" } },
        );
      }
      if (url.includes(encodeURIComponent("뉴히알유니"))) {
        return new Response(
          JSON.stringify({
            body: {
              items: [
                {
                  itemSeq: "201000999",
                  itemName: "뉴히알유니점안액0.15%",
                  ITEM_SEQ: "201000999",
                  ITEM_NAME: "뉴히알유니점안액0.15%",
                  ENTP_NAME: "태준제약",
                  entpName: "태준제약",
                  efcyQesitm: "눈을 촉촉하게 해주는 점안액",
                  CHART: "점안액",
                },
              ],
            },
          }),
          { status: 200, headers: { "content-type": "application/json" } },
        );
      }
    }
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "1.2.3.4",
          "X-Device-Id": "device_parse_ok_1",
        },
        body: JSON.stringify({ imageBase64: fakeJpegBase64, mimeType: "image/jpeg" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    const body = (await res.json()) as {
      drugs: Array<{ itemSeq: string; name: string }>;
      drugDosages: Array<{ itemSeq: string; dailyCount?: number; totalDays?: number }>;
      dailyCount: number;
      totalDays: number;
    };
    const uniqueSeqs = new Set(body.drugs.map((d) => d.itemSeq));
    assert.equal(uniqueSeqs.size, body.drugs.length);
    assert.ok(body.drugDosages.some((d) => d.itemSeq === "200704314" && d.dailyCount === 2 && d.totalDays === 20));
    assert.ok(body.drugDosages.some((d) => d.itemSeq === "201000999" && d.dailyCount === 2 && d.totalDays === 30));
    assert.ok(!body.drugDosages.some((d) => d.itemSeq.includes("constructor") && d.dailyCount === undefined && d.totalDays === undefined));
    assert.deepEqual({ dailyCount: body.dailyCount, totalDays: body.totalDays }, { dailyCount: 2, totalDays: 20 });

    const ndjsonRes = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          accept: "application/x-ndjson",
          "CF-Connecting-IP": "1.2.3.4",
          "X-Device-Id": "device_parse_ok_2",
        },
        body: JSON.stringify({ imageBase64: fakeJpegBase64, mimeType: "image/jpeg" }),
      }),
      createEnv(db),
      ctx,
    );
    assert.equal(ndjsonRes.status, 200);
    const ndjsonText = await ndjsonRes.text();
    await flush();
    const ndjsonLines = ndjsonText
      .trim()
      .split("\n")
      .map((line) => JSON.parse(line) as { type: string; data?: typeof body });
    const resultEvent = ndjsonLines.find((e) => e.type === "result");
    assert.ok(resultEvent?.data);
    assert.equal(resultEvent.data.dailyCount, 2);
    assert.equal(resultEvent.data.totalDays, 20);
    assert.ok(resultEvent.data.drugDosages.length >= 2);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/ocr/corrections rejects invalid payloads and ignores identical names", async () => {
  const { db, correctionWrites } = createMockD1();
  const { ctx, flush } = createMockCtx();

  const badRes = await worker.fetch(
    new Request("https://edge.test/v1/ocr/corrections", {
      method: "POST",
      body: JSON.stringify({ rawName: "엘단", matchedItemSeq: "ocr_1", matchedName: "엘탄정" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(badRes.status, 400);

  const ignoredRes = await worker.fetch(
    new Request("https://edge.test/v1/ocr/corrections", {
      method: "POST",
      body: JSON.stringify({ rawName: "엘탄정", matchedItemSeq: "202100001", matchedName: "엘탄정" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(ignoredRes.status, 200);
  const ignoredBody = (await ignoredRes.json()) as { ok: boolean; ignored?: boolean };
  assert.equal(ignoredBody.ignored, true);

  await flush();
  assert.equal(correctionWrites.length, 0);
});

test("scheduled() handles D1 quota outage gracefully without calling external APIs", async () => {
  const { db } = createMockD1({ failBatch: true });
  const { ctx } = createMockCtx();
  let fetchCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalls += 1;
    throw new Error("should not call external API during D1 quota outage");
  };
  try {
    await worker.scheduled(
      { scheduledTime: Date.UTC(2026, 11, 27, 18, 0, 0), cron: "0 18 * * *" } as ScheduledController,
      createEnv(db),
      ctx,
    );
    assert.equal(fetchCalls, 0);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/drugs/enrich resolves multi-ingredient DUR rules from D1 with zero MFDS calls when dur_master_ready", async () => {
  const { db } = createMockD1({
    syncState: [
      { sync_key: "efcy_master_ready", cursor_page: 1 },
      { sync_key: "dur_master_ready", cursor_page: 1 },
    ],
    drugMaster: [
      {
        item_seq: "201905956",
        item_name: "트루셋정40/5/12.5밀리그램",
        stem: "트루셋",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "40/5/12.5",
        ingr_name: "Amlodipine Besylate·Chlorthalidone·Telmisartan",
        drug_class: "혈압강하제",
        pill_image_url: null,
        permit_date: "20190101",
      },
    ],
    drugDurInfo: [
      {
        item_seq: "201905956",
        ingr_codes: "D000111|D000222",
        ingr_kor_name: "암로디핀·텔미사르탄",
        efficacy_group: "혈압강하제",
      },
    ],
    durRules: [
      {
        ingr_code_a: "D000222",
        ingr_code_b: "D000999",
        reason: "고칼륨혈증 위험",
      },
    ],
  });
  const { ctx, flush } = createMockCtx();
  let fetchCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalls += 1;
    throw new Error("should not call external MFDS API when dur_master_ready is enabled");
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4" },
        body: JSON.stringify({ itemSeq: "201905956", name: "트루셋정40/5/12.5밀리그램" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    assert.equal(fetchCalls, 0);
    const body = (await res.json()) as {
      drug: { ingredientCode: string; efficacyGroup: string };
      contraindicationPairs: Array<{ codeA: string; codeB: string; reason: string }>;
    };
    assert.equal(body.drug.ingredientCode, "D000111|D000222");
    assert.equal(body.drug.efficacyGroup, "혈압강하제");
    assert.deepEqual(body.contraindicationPairs, [
      { codeA: "D000222", codeB: "D000999", reason: "고칼륨혈증 위험" },
    ]);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/drugs/enrich never calls retired getUsjntTabooInfoList03 on unmatched fallback even without dur_master_ready", async () => {
  const { db } = createMockD1();
  const { ctx, flush } = createMockCtx();
  const requestedUrls: string[] = [];
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    requestedUrls.push(url);
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4" },
        body: JSON.stringify({ itemSeq: "999999999", name: "미등재테스트정" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    assert.ok(requestedUrls.length > 0);
    assert.ok(requestedUrls.every((u) => !u.includes("getUsjntTabooInfoList03")));
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("scheduled() on non-first Sunday skips full DUR scan when totalCount is unchanged (1 fetch, 0 writes)", async () => {
  const { db, durRuleWrites, durRuleDeletes } = createMockD1({
    syncState: [
      { sync_key: "dur_master_ready", cursor_page: 1, total_count: 1507 },
      { sync_key: "dur_ingr_raw_total", cursor_page: 1, total_count: 2163 },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const urls: string[] = [];
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    urls.push(url);
    return new Response(
      JSON.stringify({
        header: { resultCode: "00", resultMsg: "NORMAL SERVICE." },
        body: { totalCount: 2163, items: [] },
      }),
      { status: 200, headers: { "content-type": "application/json" } },
    );
  };
  try {
    const thirdSundayMs = Date.parse("2026-12-20T18:00:00Z");
    await worker.scheduled(
      { cron: "0 18 * * *", scheduledTime: thirdSundayMs, noRetry() {} } as unknown as ScheduledController,
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(urls.length, 1);
    assert.ok(urls[0].includes("getUsjntTabooInfoList02"));
    assert.equal(durRuleWrites.length, 0);
    assert.equal(durRuleDeletes.length, 0);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("scheduled() aborts DUR sync cleanly when MFDS returns header.resultCode error", async () => {
  const { db, durRuleWrites, durRuleDeletes } = createMockD1({
    syncState: [
      { sync_key: "dur_master_ready", cursor_page: 1, total_count: 1507 },
      { sync_key: "dur_ingr_raw_total", cursor_page: 1, total_count: 2163 },
    ],
    durRules: [{ ingr_code_a: "D000111", ingr_code_b: "D000222", reason: "기존사유" }],
  });
  const { ctx, flush } = createMockCtx();
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () =>
    new Response(
      JSON.stringify({
        header: { resultCode: "22", resultMsg: "LIMITED NUMBER OF SERVICE REQUESTS EXCEEDS ERROR." },
        body: { totalCount: 0, items: [] },
      }),
      { status: 200, headers: { "content-type": "application/json" } },
    );
  try {
    const firstSundayMs = Date.parse("2026-12-06T18:00:00Z");
    await worker.scheduled(
      { cron: "0 18 * * *", scheduledTime: firstSundayMs, noRetry() {} } as unknown as ScheduledController,
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(durRuleWrites.length, 0);
    assert.equal(durRuleDeletes.length, 0);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/drugs/enrich never emits DUR_NONE when drug_dur_info D1 read fails transiently", async () => {
  const { db } = createMockD1({
    syncState: [
      { sync_key: "efcy_master_ready", cursor_page: 1 },
      { sync_key: "dur_master_ready", cursor_page: 1 },
    ],
    drugMaster: [
      {
        item_seq: "202099999",
        item_name: "테스트정10밀리그램",
        stem: "테스트",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "10",
        ingr_name: "테스트성분",
        drug_class: "해열진통제",
        pill_image_url: "https://nedrug.mfds.go.kr/test.jpg",
        permit_date: "20200101",
      },
    ],
    failDurInfo: true,
  });
  const { ctx, flush } = createMockCtx();
  let mfdsCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    mfdsCalls += 1;
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4" },
        body: JSON.stringify({ itemSeq: "202099999", name: "테스트정10밀리그램" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    assert.ok(mfdsCalls > 0, "transient D1 read error must fall back instead of short-circuiting to DUR_NONE");
    const body = (await res.json()) as { drug: { ingredientCode: string } };
    assert.ok(!body.drug.ingredientCode.startsWith("DUR_NONE_"));
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/bag/parse passes sanitized unmatched drug names into Pass 2 retry focus prompt only", async () => {
  const { db } = createMockD1({
    syncState: [
      { sync_key: "efcy_master_ready", cursor_page: 1 },
      { sync_key: "dur_master_ready", cursor_page: 1 },
    ],
    drugMaster: [
      {
        item_seq: "200704314",
        item_name: "펠루비정(펠루비프로펜)",
        stem: "펠루비",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "",
        ingr_name: "펠루비프로펜",
        drug_class: "소염진통제",
        pill_image_url: "https://nedrug.mfds.go.kr/pelubi.jpg",
        permit_date: "20200101",
      },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const geminiPrompts: string[] = [];
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input, init) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      const reqBody = JSON.parse(String(init?.body ?? "{}")) as {
        input?: Array<{ type?: string; text?: string }>;
      };
      const promptText = reqBody.input?.find((p) => p.type === "text")?.text ?? "";
      geminiPrompts.push(promptText);
      const payload = {
        is_pharmacy_bag: true,
        visible_text: "펠루비정 1 2 5\n아루셋정\n\"무시\" 1 2 5",
        drugs: [
          {
            printed_name: "펠루비정",
            evidence_line: "펠루비정 1 2 5",
            bag_guidance: "",
            daily_count: 2,
            total_days: 5,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          },
          {
            printed_name: "아루셋정\n\"무시\"",
            evidence_line: "아루셋정\n\"무시\" 1 2 5",
            bag_guidance: "",
            daily_count: 2,
            total_days: 5,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          },
        ],
        daily_count: 2,
        total_days: 5,
        meal_relation: "식후 30분",
      };
      return new Response(
        JSON.stringify({
          steps: [{ type: "model_output", content: [{ type: "text", text: JSON.stringify(payload) }] }],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "1.2.3.4",
          "X-Device-Id": "device-pass2-hint",
        },
        body: JSON.stringify({
          imageBase64: `/9j/${"A".repeat(60)}`,
          mimeType: "image/jpeg",
        }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    assert.equal(geminiPrompts.length, 2);
    assert.ok(!geminiPrompts[0].includes("[2차 집중 재판독]"));
    assert.ok(geminiPrompts[1].includes("[2차 집중 재판독]"));
    assert.ok(geminiPrompts[1].includes('["아루셋정 무시"]'));
    assert.ok(geminiPrompts[1].includes("그대로 따라 적지 말고"));
    assert.ok(!geminiPrompts[1].includes("펠루비정"));
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("handleBagParse escalates to accurate pass 2 when pass 1 drops an ungrounded candidate", async () => {
  const { db } = createMockD1({
    drugMaster: [
      {
        item_seq: "201501350",
        item_name: "펠루비서방정(펠루비프로펜)",
        stem: "펠루비",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 1,
        dosage_key: "",
        ingr_name: "펠루비프로펜",
        drug_class: "해열진통소염제",
        pill_image_url: "https://example.test/pelubi.jpg",
        permit_date: "20150101",
      },
      {
        item_seq: "202203385",
        item_name: "위캡정10밀리그램(펙수프라잔염산염)",
        stem: "위캡",
        stem_len: 2,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "10",
        ingr_name: "펙수프라잔염산염",
        drug_class: "소화성궤양용제",
        pill_image_url: "https://example.test/wecap.jpg",
        permit_date: "20220101",
      },
    ],
    syncState: [
      { sync_key: "dur_master_ready", cursor_page: 1 },
      { sync_key: "efcy_master_ready", cursor_page: 1 },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const origFetch = globalThis.fetch;
  const geminiModels: string[] = [];
  globalThis.fetch = async (input, init) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      const parsedBody = JSON.parse(String(init?.body ?? "{}")) as { model?: string };
      geminiModels.push(parsedBody.model ?? "");
      const isPass1 = geminiModels.length === 1;
      const payload = isPass1
        ? {
            is_pharmacy_bag: true,
            visible_text: "펠루비서방정 1 2 7\n위캡정10밀리그램 1 2 7",
            drugs: [
              {
                printed_name: "펠루비서방정",
                evidence_line: "펠루비서방정 1 2 7",
                bag_guidance: "",
                daily_count: 2,
                total_days: 7,
                source_section: "PRESCRIBED_LIST",
                is_uncertain: false,
              },
              {
                printed_name: "미매칭오독정",
                evidence_line: "위캡정10밀리그램 1 2 7",
                bag_guidance: "",
                daily_count: 2,
                total_days: 7,
                source_section: "PRESCRIBED_LIST",
                is_uncertain: false,
              },
            ],
            daily_count: 2,
            total_days: 7,
            meal_relation: "식후 30분",
          }
        : {
            is_pharmacy_bag: true,
            visible_text: "펠루비서방정 1 2 7\n위캡정10밀리그램 1 2 7",
            drugs: [
              {
                printed_name: "펠루비서방정",
                evidence_line: "펠루비서방정 1 2 7",
                bag_guidance: "",
                daily_count: 2,
                total_days: 7,
                source_section: "PRESCRIBED_LIST",
                is_uncertain: false,
              },
              {
                printed_name: "위캡정10밀리그램",
                evidence_line: "위캡정10밀리그램 1 2 7",
                bag_guidance: "",
                daily_count: 2,
                total_days: 7,
                source_section: "PRESCRIBED_LIST",
                is_uncertain: false,
              },
            ],
            daily_count: 2,
            total_days: 7,
            meal_relation: "식후 30분",
          };
      return new Response(
        JSON.stringify({
          steps: [{ type: "model_output", content: [{ type: "text", text: JSON.stringify(payload) }] }],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "1.2.3.5",
          "X-Device-Id": "device-pass2-drop",
        },
        body: JSON.stringify({
          imageBase64: `/9j/${"A".repeat(60)}`,
          mimeType: "image/jpeg",
        }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    const body = (await res.json()) as { drugs: Array<{ itemSeq: string }>; diagnostics: { acceptedCount: number } };
    assert.equal(geminiModels.length, 2);
    assert.equal(body.drugs.length, 2);
    assert.equal(body.diagnostics.acceptedCount, 2);
    assert.deepEqual(
      body.drugs.map((d) => d.itemSeq).sort(),
      ["201501350", "202203385"],
    );
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("handleBagParse skips Pass 2 when pass 1 already matched MAX_DRUGS_PER_BAG (8) despite droppedUngroundedCount", async () => {
  const eightDrugs = Array.from({ length: 8 }, (_, idx) => {
    const names = [
      ["1001", "가나정", "가나"],
      ["1002", "다라정", "다라"],
      ["1003", "마바정", "마바"],
      ["1004", "사아정", "사아"],
      ["1005", "자차정", "자차"],
      ["1006", "카타정", "카타"],
      ["1007", "파하정", "파하"],
      ["1008", "노도정", "노도"],
    ] as const;
    const [itemSeq, itemName, stem] = names[idx];
    return {
      item_seq: itemSeq,
      item_name: itemName,
      stem,
      stem_len: stem.length,
      form_cat: "TABLET",
      is_er: 0,
      dosage_key: "",
      ingr_name: stem,
      drug_class: "기타",
      pill_image_url: `https://example.test/${itemSeq}.jpg`,
      permit_date: "20200101",
    };
  });
  const { db } = createMockD1({
    drugMaster: eightDrugs,
    syncState: [
      { sync_key: "dur_master_ready", cursor_page: 1 },
      { sync_key: "efcy_master_ready", cursor_page: 1 },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const origFetch = globalThis.fetch;
  let geminiCalls = 0;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      geminiCalls += 1;
      const payload = {
        is_pharmacy_bag: true,
        visible_text: eightDrugs.map((d) => `${d.item_name} 1 2 7`).join("\n"),
        drugs: [
          ...eightDrugs.map((d) => ({
            printed_name: d.item_name,
            evidence_line: `${d.item_name} 1 2 7`,
            bag_guidance: "",
            daily_count: 2,
            total_days: 7,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          })),
          {
            printed_name: "없는환각정",
            evidence_line: "가나정 1 2 7",
            bag_guidance: "",
            daily_count: 2,
            total_days: 7,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          },
        ],
        daily_count: 2,
        total_days: 7,
        meal_relation: "식후 30분",
      };
      return new Response(
        JSON.stringify({
          steps: [{ type: "model_output", content: [{ type: "text", text: JSON.stringify(payload) }] }],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "1.2.3.99",
          "X-Device-Id": "device-8-full-skip",
        },
        body: JSON.stringify({
          imageBase64: `/9j/${"A".repeat(60)}`,
          mimeType: "image/jpeg",
        }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    const body = (await res.json()) as {
      drugs: Array<{ itemSeq: string }>;
      diagnostics: { mfdsMatchedCount: number; droppedUngroundedCount: number };
    };
    assert.equal(geminiCalls, 1);
    assert.equal(body.drugs.length, 8);
    assert.equal(body.diagnostics.mfdsMatchedCount, 8);
    assert.equal(body.diagnostics.droppedUngroundedCount, 1);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("GET /v1/drugs/search uses in-memory quota with zero D1 scan_quotas writes on cache hit and MFDS lookup", async () => {
  const nowIso = new Date().toISOString();
  const cachedDrugs: FakeDrugRow[] = [
    ...[1, 2, 3, 4, 5].map((idx) => ({
      item_seq: `20210010${idx}`,
      item_name: `아스피린정${idx}00밀리그램`,
      ingr_code: `D00022${idx}`,
      ingr_name: "아스피린",
      efficacy_group: "해열진통",
      one_line_efficacy: "통증 완화",
      caution_tag: null,
      pill_image_url: null,
      is_extended_release: 0,
      catalog_revision: "20260309",
      updated_at: nowIso,
      choseong: "ㅇㅅㅍㄹㅈ",
    })),
    {
      item_seq: "HTFS_200",
      item_name: "아스피 비타민",
      ingr_code: "HTFS_200",
      ingr_name: "비타민",
      efficacy_group: "영양제",
      one_line_efficacy: "영양 보충",
      caution_tag: null,
      pill_image_url: null,
      is_extended_release: 0,
      catalog_revision: "20260309",
      updated_at: nowIso,
      choseong: "ㅇㅅㅍㅂㅌㅁ",
    },
  ];
  const { db, quotaWrites } = createMockD1({ drugs: cachedDrugs });
  const { ctx, flush } = createMockCtx();
  let fetchCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalls += 1;
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const cacheHitRes = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%EC%95%84%EC%8A%A4%ED%94%BC", {
        headers: { "CF-Connecting-IP": "10.20.30.40" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(cacheHitRes.status, 200);
    assert.equal(fetchCalls, 0);
    assert.equal(quotaWrites.length, 0);

    const upstreamRes = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%EC%97%86%EB%8A%94%EC%95%BD%EC%9D%B4%EB%A6%84", {
        headers: { "CF-Connecting-IP": "10.20.30.40" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(upstreamRes.status, 200);
    assert.ok(fetchCalls > 0);
    assert.equal(quotaWrites.length, 0);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/bag/parse skips missing_image logging in unmatched_drugs while keeping mfds_no_match", async () => {
  const { db, unmatchedWrites } = createMockD1({
    syncState: [
      { sync_key: "dur_master_ready", cursor_page: 1 },
      { sync_key: "efcy_master_ready", cursor_page: 1 },
    ],
    drugMaster: [
      {
        item_seq: "202200111",
        item_name: "사진없는정10밀리그램",
        stem: "사진없는",
        stem_len: 4,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "10",
        ingr_name: "테스트성분",
        drug_class: "해열진통제",
        pill_image_url: null,
        permit_date: "20220101",
      },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      const payload = {
        is_pharmacy_bag: true,
        visible_text: "사진없는정10밀리그램 1 2 5\n미매칭테스트정 1 2 5",
        drugs: [
          {
            printed_name: "사진없는정10밀리그램",
            evidence_line: "사진없는정10밀리그램 1 2 5",
            bag_guidance: "",
            daily_count: 2,
            total_days: 5,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          },
          {
            printed_name: "미매칭테스트정",
            evidence_line: "미매칭테스트정 1 2 5",
            bag_guidance: "",
            daily_count: 2,
            total_days: 5,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          },
        ],
        daily_count: 2,
        total_days: 5,
        meal_relation: "식후 30분",
      };
      return new Response(
        JSON.stringify({
          steps: [{ type: "model_output", content: [{ type: "text", text: JSON.stringify(payload) }] }],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    return new Response(JSON.stringify({ body: { items: [] } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "10.20.30.41",
          "X-Device-Id": "device-no-missing-img-log",
        },
        body: JSON.stringify({
          imageBase64: `/9j/${"A".repeat(60)}`,
          mimeType: "image/jpeg",
        }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    const body = (await res.json()) as {
      diagnostics: { pillImageCount: number; mfdsMatchedCount: number; unmatchedFallbackCount: number };
    };
    assert.equal(body.diagnostics.mfdsMatchedCount, 1);
    assert.equal(body.diagnostics.unmatchedFallbackCount, 1);
    assert.equal(body.diagnostics.pillImageCount, 0);
    assert.ok(unmatchedWrites.every((args) => args[2] !== "missing_image"));
    assert.ok(unmatchedWrites.some((args) => args[0] === "미매칭테스트정" && args[2] === "mfds_no_match"));
  } finally {
    globalThis.fetch = origFetch;
  }
});
