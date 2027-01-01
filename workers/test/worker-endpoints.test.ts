import assert from "node:assert/strict";
import test from "node:test";
import worker from "../src/index.ts";
import { EDGE_CACHE_SCHEMA_VERSION } from "../src/edge-cache.ts";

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
  failDurRules?: boolean;
  failDrugsSearch?: boolean;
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
  const executedSqls: string[] = [];

  const makeStmt = (sql: string, bound: unknown[] = []) => ({
    sql,
    bind(...args: unknown[]) {
      return makeStmt(sql, args);
    },
    async first<T = Record<string, unknown>>(): Promise<T | null> {
      executedSqls.push(sql);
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
      if (sql.includes("FROM drug_master") && sql.includes("WHERE item_seq = ?1")) {
        const seq = String(bound[0] ?? "");
        return (drugMaster.find((r) => r.item_seq === seq) ?? null) as T | null;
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
      executedSqls.push(sql);
      if (sql.includes("FROM sync_state")) {
        const keys = new Set(bound.map(String));
        return { results: syncState.filter((r) => keys.has(r.sync_key)) as T[] };
      }
      if (sql.includes("FROM drug_master_fts")) {
        const rawMatch = String(bound[0] ?? "").trim();
        const isChoseong = rawMatch.startsWith("choseong :");
        const token = rawMatch.replace(/^choseong\s*:\s*/, "").replace(/^"|"$/g, "");
        const matched = drugMaster
          .filter((m) => {
            const dur = drugDurInfo.find((d) => d.item_seq === m.item_seq);
            if (isChoseong) return (m.choseong ?? "").includes(token);
            return (
              m.item_name.includes(token) ||
              m.ingr_name.includes(token) ||
              (dur?.ingr_kor_name ?? "").includes(token)
            );
          })
          .map((m) => {
            const dur = drugDurInfo.find((d) => d.item_seq === m.item_seq);
            return {
              ...m,
              dur_ingr_codes: dur?.ingr_codes ?? null,
              dur_ingr_kor_name: dur?.ingr_kor_name ?? null,
              dur_efficacy_group: dur?.efficacy_group ?? null,
            };
          });
        return { results: matched as T[] };
      }
      if (sql.includes("FROM drug_master")) {
        if (sql.includes("WHERE stem = ?1") || sql.includes("WHERE m.stem = ?1")) {
          const stem = String(bound[0] ?? "");
          return { results: drugMaster.filter((r) => r.stem === stem) as T[] };
        }
        const start = String(bound[0] ?? "");
        const end = String(bound[1] ?? "\uffff");
        return {
          results: drugMaster
            .filter((r) =>
              sql.includes("stem >= ?1")
                ? r.stem >= start && r.stem < end
                : r.item_name >= start && r.item_name < end,
            )
            .map((m) => {
              const dur = drugDurInfo.find((d) => d.item_seq === m.item_seq);
              return {
                ...m,
                dur_ingr_codes: dur?.ingr_codes ?? null,
                dur_ingr_kor_name: dur?.ingr_kor_name ?? null,
                dur_efficacy_group: dur?.efficacy_group ?? null,
              };
            }) as T[],
        };
      }
      if (sql.includes("FROM drugs")) {
        if (options.failDrugsSearch) {
          throw new Error("D1_ERROR: transient drugs search failure");
        }
        const start = String(bound[0] ?? "");
        const end = String(bound[1] ?? "\uffff");
        const isChoseongOnlyQuery = sql.includes("choseong >= ?1") && !sql.includes("item_name >= ?1");
        const isNameOnlyQuery = sql.includes("item_name >= ?1") && !sql.includes("choseong >= ?1");
        const matched = drugs.filter((d) => {
          const nameHit = d.item_name >= start && d.item_name < end;
          const choHit = (d.choseong ?? "") >= start && (d.choseong ?? "") < end;
          if (isChoseongOnlyQuery) return choHit;
          if (isNameOnlyQuery) return nameHit;
          return nameHit || choHit;
        });
        return { results: matched as T[] };
      }
      if (sql.includes("FROM dur_rules")) {
        if (options.failDurRules) {
          throw new Error("D1_ERROR: transient dur_rules failure");
        }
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
    executedSqls,
  };
}

const TEST_DEVICE_HEADER = { "X-Device-Id": "device_test_1234" };

function createEnv(db: D1Database) {
  return {
    PILL_LIGHT_DB: db,
    GEMINI_API_KEY: "test-gemini-key",
    MFDS_SERVICE_KEY: "test-mfds-key",
    CORRECTION_SIGNING_SECRET: "test-correction-signing-secret-32b",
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
    const emptyRes = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=", { headers: TEST_DEVICE_HEADER }),
      createEnv(db),
      ctx,
    );
    assert.equal(emptyRes.status, 200);
    assert.deepEqual(await emptyRes.json(), { items: [] });

    const oneCharRes = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=타", { headers: TEST_DEVICE_HEADER }),
      createEnv(db),
      ctx,
    );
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
      new Request("https://edge.test/v1/drugs/search?q=%ED%83%80%EC%9D%B4", {
        headers: TEST_DEVICE_HEADER,
      }),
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
      headers: { "content-type": "application/json", ...TEST_DEVICE_HEADER },
      body: JSON.stringify({ itemSeq: "202100001", name: "타" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(shortRes.status, 400);

  const fastRes = await worker.fetch(
    new Request("https://edge.test/v1/drugs/enrich", {
      method: "POST",
      headers: { "content-type": "application/json", ...TEST_DEVICE_HEADER },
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
      headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4", ...TEST_DEVICE_HEADER },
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
      headers: TEST_DEVICE_HEADER,
      body: "{bad",
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(badJson.status, 400);

  const missingImg = await worker.fetch(
    new Request("https://edge.test/v1/bag/parse", {
      method: "POST",
      headers: TEST_DEVICE_HEADER,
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
  const nowIso = new Date().toISOString();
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
        updated_at: nowIso,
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
        updated_at: nowIso,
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
      headers: TEST_DEVICE_HEADER,
      body: JSON.stringify({ rawName: "엘단", matchedItemSeq: "ocr_1", matchedName: "엘탄정" }),
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(badRes.status, 400);

  const ignoredRes = await worker.fetch(
    new Request("https://edge.test/v1/ocr/corrections", {
      method: "POST",
      headers: TEST_DEVICE_HEADER,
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
        headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4", ...TEST_DEVICE_HEADER },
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
        headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4", ...TEST_DEVICE_HEADER },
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
        headers: { "content-type": "application/json", "CF-Connecting-IP": "1.2.3.4", ...TEST_DEVICE_HEADER },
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
  const geminiThinkingLevels: Array<string | undefined> = [];
  globalThis.fetch = async (input, init) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      const parsedBody = JSON.parse(String(init?.body ?? "{}")) as {
        model?: string;
        generation_config?: { thinking_level?: string };
      };
      geminiModels.push(parsedBody.model ?? "");
      geminiThinkingLevels.push(parsedBody.generation_config?.thinking_level);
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
    assert.deepEqual(geminiModels, ["gemini-3.5-flash-lite", "gemini-helium"]);
    assert.deepEqual(geminiThinkingLevels, ["minimal", "minimal"]);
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
        headers: { "CF-Connecting-IP": "10.20.30.40", ...TEST_DEVICE_HEADER },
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
        headers: { "CF-Connecting-IP": "10.20.30.40", ...TEST_DEVICE_HEADER },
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

test("All /v1/* endpoints reject missing or malformed X-Device-Id with 401 while /health stays 200", async () => {
  const { db } = createMockD1();
  const { ctx } = createMockCtx();

  const healthRes = await worker.fetch(new Request("https://edge.test/health"), createEnv(db), ctx);
  assert.equal(healthRes.status, 200);

  const cases: Array<() => Request> = [
    () => new Request("https://edge.test/v1/drugs/search?q=타이"),
    () => new Request("https://edge.test/v1/drugs/search?q=타이", { headers: { "X-Device-Id": "short" } }),
    () =>
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ itemSeq: "202100001", name: "타이레놀정" }),
      }),
    () =>
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ imageBase64: `/9j/${"A".repeat(60)}`, mimeType: "image/jpeg" }),
      }),
    () =>
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "bad id!!" },
        body: JSON.stringify({
          rawName: "오독정",
          matchedItemSeq: "202100001",
          matchedName: "정상정",
          correctionToken: "a.b",
        }),
      }),
  ];

  for (const buildReq of cases) {
    const res = await worker.fetch(buildReq(), createEnv(db), ctx);
    assert.equal(res.status, 401, `expected 401 for ${buildReq().url}`);
  }
});

test("POST /v1/bag/parse skips Pass 2 when is_pharmacy_bag is false, retries when true with 0 drugs", async () => {
  const fakeJpegBase64 = `/9j/${"A".repeat(60)}`;
  const origFetch = globalThis.fetch;

  try {
    // Case 1: is_pharmacy_bag = false -> strictly 1 Gemini call
    const { db: db1 } = createMockD1();
    const { ctx: ctx1, flush: flush1 } = createMockCtx();
    let calls1 = 0;
    globalThis.fetch = async (input) => {
      const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
      if (url.includes("generativelanguage.googleapis.com")) {
        calls1 += 1;
        return new Response(
          JSON.stringify({
            steps: [
              {
                type: "model_output",
                content: [
                  {
                    type: "text",
                    text: JSON.stringify({
                      is_pharmacy_bag: false,
                      visible_text: "",
                      drugs: [],
                      daily_count: 3,
                      total_days: 3,
                      meal_relation: "식후 30분",
                    }),
                  },
                ],
              },
            ],
          }),
          { status: 200, headers: { "content-type": "application/json" } },
        );
      }
      return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
    };

    const res1 = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "11.11.11.11",
          "X-Device-Id": "device_nonbag_1",
        },
        body: JSON.stringify({ imageBase64: fakeJpegBase64, mimeType: "image/jpeg" }),
      }),
      createEnv(db1),
      ctx1,
    );
    await flush1();
    assert.equal(res1.status, 422);
    assert.equal(calls1, 1);

    // Case 2: is_pharmacy_bag = true with 0 drugs -> escalates to Pass 2
    const { db: db2 } = createMockD1();
    const { ctx: ctx2, flush: flush2 } = createMockCtx();
    let calls2 = 0;
    globalThis.fetch = async (input) => {
      const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
      if (url.includes("generativelanguage.googleapis.com")) {
        calls2 += 1;
        return new Response(
          JSON.stringify({
            steps: [
              {
                type: "model_output",
                content: [
                  {
                    type: "text",
                    text: JSON.stringify({
                      is_pharmacy_bag: true,
                      visible_text: "흐린 약봉투 텍스트",
                      drugs: [],
                      daily_count: 3,
                      total_days: 3,
                      meal_relation: "식후 30분",
                    }),
                  },
                ],
              },
            ],
          }),
          { status: 200, headers: { "content-type": "application/json" } },
        );
      }
      return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
    };

    const res2 = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "11.11.11.12",
          "X-Device-Id": "device_blurrybag_2",
        },
        body: JSON.stringify({ imageBase64: fakeJpegBase64, mimeType: "image/jpeg" }),
      }),
      createEnv(db2),
      ctx2,
    );
    await flush2();
    assert.equal(res2.status, 422);
    assert.equal(calls2, 2);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/bag/parse issues device-bound HMAC correctionToken and /v1/ocr/corrections validates DB item_seq", async () => {
  const { db, correctionWrites } = createMockD1({
    drugMaster: [
      {
        item_seq: "202100001",
        item_name: "공식정상테스트정500mg",
        stem: "공식정상테스트",
        stem_len: 7,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "500",
        ingr_name: "아세트아미노펜",
        drug_class: "해열진통",
        pill_image_url: null,
        permit_date: "20260309",
      },
    ],
    syncState: [
      { sync_key: "dur_master_ready", cursor_page: 1 },
      { sync_key: "efcy_master_ready", cursor_page: 1 },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      return new Response(
        JSON.stringify({
          steps: [
            {
              type: "model_output",
              content: [
                {
                  type: "text",
                  text: JSON.stringify({
                    is_pharmacy_bag: true,
                    visible_text: "오독테스트정 1 3 3\n김수정\n홍길동 님",
                    drugs: [
                      {
                        printed_name: "오독테스트정",
                        evidence_line: "오독테스트정 1 3 3",
                        bag_guidance: "",
                        daily_count: 3,
                        total_days: 3,
                        source_section: "PRESCRIBED_LIST",
                        is_uncertain: false,
                      },
                      {
                        printed_name: "김수정",
                        evidence_line: "김수정",
                        bag_guidance: "",
                        daily_count: 1,
                        total_days: 1,
                        source_section: "PRESCRIBED_LIST",
                        is_uncertain: false,
                      },
                    ],
                    daily_count: 3,
                    total_days: 3,
                    meal_relation: "식후 30분",
                  }),
                },
              ],
            },
          ],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  };
  try {
    const parseDeviceHeaders = { "X-Device-Id": "device_corr_token_1" };
    const parseRes = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "22.22.22.22",
          ...parseDeviceHeaders,
        },
        body: JSON.stringify({ imageBase64: `/9j/${"A".repeat(60)}`, mimeType: "image/jpeg" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(parseRes.status, 200);
    const parseBody = (await parseRes.json()) as { correctionToken?: string };
    assert.ok(parseBody.correctionToken && parseBody.correctionToken.includes("."));

    // NDJSON stream result event also propagates correctionToken
    const ndjsonRes = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          accept: "application/x-ndjson",
          "CF-Connecting-IP": "22.22.22.22",
          ...parseDeviceHeaders,
        },
        body: JSON.stringify({ imageBase64: `/9j/${"A".repeat(60)}`, mimeType: "image/jpeg" }),
      }),
      createEnv(db),
      ctx,
    );
    const ndjsonText = await ndjsonRes.text();
    await flush();
    const resultEvent = ndjsonText
      .trim()
      .split("\n")
      .map((l) => JSON.parse(l) as { type: string; data?: { correctionToken?: string } })
      .find((e) => e.type === "result");
    assert.ok(resultEvent?.data?.correctionToken?.includes("."));

    // Cross-device replay -> 401
    const crossDeviceRes = await worker.fetch(
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "device_other_9999" },
        body: JSON.stringify({
          rawName: "오독테스트정",
          matchedItemSeq: "202100001",
          matchedName: "정상테스트정",
          correctionToken: parseBody.correctionToken,
        }),
      }),
      createEnv(db),
      ctx,
    );
    assert.equal(crossDeviceRes.status, 401);

    // Missing token -> 401
    const missingRes = await worker.fetch(
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", ...parseDeviceHeaders },
        body: JSON.stringify({
          rawName: "오독테스트정",
          matchedItemSeq: "202100001",
          matchedName: "정상테스트정",
        }),
      }),
      createEnv(db),
      ctx,
    );
    assert.equal(missingRes.status, 401);

    // Tampered token -> 401
    const tamperedRes = await worker.fetch(
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", ...parseDeviceHeaders },
        body: JSON.stringify({
          rawName: "오독테스트정",
          matchedItemSeq: "202100001",
          matchedName: "정상테스트정",
          correctionToken: `${parseBody.correctionToken}x`,
        }),
      }),
      createEnv(db),
      ctx,
    );
    assert.equal(tamperedRes.status, 401);

    // Wrong rawName not present in token -> 401
    const wrongNameRes = await worker.fetch(
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", ...parseDeviceHeaders },
        body: JSON.stringify({
          rawName: "주입가짜정",
          matchedItemSeq: "202100001",
          matchedName: "정상테스트정",
          correctionToken: parseBody.correctionToken,
        }),
      }),
      createEnv(db),
      ctx,
    );
    assert.equal(wrongNameRes.status, 401);

    // PII rawName (Korean name ending in 정) -> ignored with 200 and 0 writes
    const piiRes = await worker.fetch(
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", ...parseDeviceHeaders },
        body: JSON.stringify({
          rawName: "김수정",
          matchedItemSeq: "202100001",
          matchedName: "공식정상테스트정500mg",
          correctionToken: parseBody.correctionToken,
        }),
      }),
      createEnv(db),
      ctx,
    );
    assert.equal(piiRes.status, 200);
    assert.equal(correctionWrites.length, 0);

    // Unknown matchedItemSeq not in D1 -> 400
    const unknownSeqRes = await worker.fetch(
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", ...parseDeviceHeaders },
        body: JSON.stringify({
          rawName: "오독테스트정",
          matchedItemSeq: "999999999",
          matchedName: "임의가짜약",
          correctionToken: parseBody.correctionToken,
        }),
      }),
      createEnv(db),
      ctx,
    );
    assert.equal(unknownSeqRes.status, 400);
    assert.equal(correctionWrites.length, 0);

    // Valid token + matching device + valid item_seq -> 200 and stores canonical D1 item_name
    const okRes = await worker.fetch(
      new Request("https://edge.test/v1/ocr/corrections", {
        method: "POST",
        headers: { "content-type": "application/json", ...parseDeviceHeaders },
        body: JSON.stringify({
          rawName: "오독테스트정",
          matchedItemSeq: "202100001",
          matchedName: "변조된이름정",
          correctionToken: parseBody.correctionToken,
        }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(okRes.status, 200);
    assert.equal(correctionWrites.length, 1);
    assert.equal(correctionWrites[0]?.[2], "공식정상테스트정500mg");

    // Short secret (< 32 chars) still returns 200 on /v1/bag/parse without correctionToken
    const shortSecretEnv = {
      ...createEnv(db),
      CORRECTION_SIGNING_SECRET: "short-secret-16",
    } as unknown as Parameters<typeof worker.fetch>[1];
    const shortRes = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "22.22.22.23",
          "X-Device-Id": "device_short_sec_1",
        },
        body: JSON.stringify({ imageBase64: `/9j/${"A".repeat(60)}`, mimeType: "image/jpeg" }),
      }),
      shortSecretEnv,
      ctx,
    );
    await flush();
    assert.equal(shortRes.status, 200);
    const shortBody = (await shortRes.json()) as { correctionToken?: string };
    assert.equal(shortBody.correctionToken, undefined);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/bag/parse filters PII and non-drug names from unmatched_drugs", async () => {
  const { db, unmatchedWrites } = createMockD1({
    syncState: [
      { sync_key: "dur_master_ready", cursor_page: 1 },
      { sync_key: "efcy_master_ready", cursor_page: 1 },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      return new Response(
        JSON.stringify({
          steps: [
            {
              type: "model_output",
              content: [
                {
                  type: "text",
                  text: JSON.stringify({
                    is_pharmacy_bag: true,
                    visible_text: "홍길동\n010-1234-5678\n서울내과의원\n미매칭테스트정 1 2 5",
                    drugs: [
                      { printed_name: "홍길동", evidence_line: "홍길동", bag_guidance: "", daily_count: 1, total_days: 1, source_section: "PRESCRIBED_LIST", is_uncertain: false },
                      { printed_name: "010-1234-5678", evidence_line: "010-1234-5678", bag_guidance: "", daily_count: 1, total_days: 1, source_section: "PRESCRIBED_LIST", is_uncertain: false },
                      { printed_name: "서울내과의원", evidence_line: "서울내과의원", bag_guidance: "", daily_count: 1, total_days: 1, source_section: "PRESCRIBED_LIST", is_uncertain: false },
                      { printed_name: "미매칭테스트정", evidence_line: "미매칭테스트정 1 2 5", bag_guidance: "", daily_count: 2, total_days: 5, source_section: "PRESCRIBED_LIST", is_uncertain: false },
                    ],
                    daily_count: 2,
                    total_days: 5,
                    meal_relation: "식후 30분",
                  }),
                },
              ],
            },
          ],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  };
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "33.33.33.33",
          "X-Device-Id": "device_pii_filter_1",
        },
        body: JSON.stringify({ imageBase64: `/9j/${"A".repeat(60)}`, mimeType: "image/jpeg" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    const savedNames = unmatchedWrites.map((args) => args[0]);
    assert.deepEqual(savedNames, ["미매칭테스트정"]);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("GET /v1/drugs/search avoids LIKE full scan and serves /search and /enrich from Edge Cache", async () => {
  const nowIso = new Date().toISOString();
  const { db, executedSqls } = createMockD1({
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
        choseong: "ㅌㅇㄹㄴㅈ",
      },
    ],
  });
  const cacheStore = new Map<string, Response>();
  const origCaches = (globalThis as { caches?: unknown }).caches;
  (globalThis as { caches?: unknown }).caches = {
    default: {
      async match(req: Request) {
        const hit = cacheStore.get(req.url);
        return hit ? hit.clone() : undefined;
      },
      async put(req: Request, res: Response) {
        cacheStore.set(req.url, res.clone());
      },
    },
  };
  const origFetch = globalThis.fetch;
  let fetchCalls = 0;
  globalThis.fetch = async () => {
    fetchCalls += 1;
    return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  };
  const { ctx, flush } = createMockCtx();
  try {
    // Search miss -> queries D1 (no LIKE), populates Edge Cache
    const search1 = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%ED%83%80%EC%9D%B4", {
        headers: { "X-Device-Id": "device_cache_a1", "CF-Connecting-IP": "44.44.44.1" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(search1.status, 200);
    assert.equal(search1.headers.get("Cache-Control"), "private, no-store");
    assert.ok(
      Array.from(cacheStore.keys()).every(
        (k) =>
          k.startsWith(`https://edge.test/__edge_cache/${EDGE_CACHE_SCHEMA_VERSION}/drugs/search`) &&
          !k.includes("cache.pilllight.internal"),
      ),
      `cache key must stay on same origin under /__edge_cache/${EDGE_CACHE_SCHEMA_VERSION}/`,
    );
    assert.ok(
      executedSqls
        .filter((s) => /\bFROM\s+(drugs|drug_master|drug_dur_info)\b/i.test(s))
        .every((s) => {
          const whereClause = s.split(/\bWHERE\b/i)[1]?.split(/\bORDER BY\b|\bLIMIT\b/i)[0] ?? "";
          return !/\bLIKE\b/i.test(whereClause);
        }),
      "search must not run WHERE ... LIKE full-table scan on drugs, drug_master, or drug_dur_info",
    );
    assert.ok(
      executedSqls.some((s) => s.includes("FROM drugs") && s.includes("item_name >= ?1") && !/\bOR\b/i.test(s)),
      "text search must query single item_name range without OR scan",
    );

    const sqlCountAfterSearch1 = executedSqls.length;
    const fetchCountAfterSearch1 = fetchCalls;

    // Search hit from different device -> 0 D1 reads, 0 MFDS calls, private no-store header
    const search2 = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%ED%83%80%EC%9D%B4", {
        headers: { "X-Device-Id": "device_cache_b2", "CF-Connecting-IP": "44.44.44.2" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(search2.status, 200);
    assert.equal(search2.headers.get("Cache-Control"), "private, no-store");
    assert.equal(search2.headers.get("X-Edge-Cache"), "HIT");
    assert.equal(executedSqls.length, sqlCountAfterSearch1);
    assert.equal(fetchCalls, fetchCountAfterSearch1);

    // Choseong-only search (including spaced choseong) queries choseong column without OR
    const choSearch = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%E3%85%8C%E3%85%87%20%E3%84%B9%E3%84%B4", {
        headers: { "X-Device-Id": "device_cache_c3", "CF-Connecting-IP": "44.44.44.3" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(choSearch.status, 200);
    assert.ok(
      executedSqls.some((s) => s.includes("FROM drugs") && s.includes("choseong >= ?1") && !/\bOR\b/i.test(s)),
      "choseong-only search must query single choseong range without OR scan",
    );

    // Enrich miss -> populates Edge Cache
    const enrich1 = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "device_cache_a1" },
        body: JSON.stringify({ itemSeq: "202100001", name: "타이레놀정" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(enrich1.status, 200);
    assert.equal(enrich1.headers.get("Cache-Control"), "private, no-store");
    const sqlCountAfterEnrich1 = executedSqls.length;

    // Enrich hit from different device -> 0 D1 reads
    const enrich2 = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "device_cache_b2" },
        body: JSON.stringify({ itemSeq: "202100001", name: "타이레놀정" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(enrich2.status, 200);
    assert.equal(enrich2.headers.get("X-Edge-Cache"), "HIT");
    assert.equal(enrich2.headers.get("Cache-Control"), "private, no-store");
    assert.equal(executedSqls.length, sqlCountAfterEnrich1);
  } finally {
    globalThis.fetch = origFetch;
    if (origCaches === undefined) {
      delete (globalThis as { caches?: unknown }).caches;
    } else {
      (globalThis as { caches?: unknown }).caches = origCaches;
    }
  }
});

test("Edge Cache never caches D1 failures on /enrich or /search, and caches medicines even if HTFS times out", async () => {
  const nowIso = new Date().toISOString();
  const fiveMedicines: FakeDrugRow[] = [1, 2, 3, 4, 5].map((i) => ({
    item_seq: `20220000${i}`,
    item_name: `캐시검증정${i}00mg`,
    ingr_code: `D00100${i}`,
    ingr_name: "테스트성분",
    efficacy_group: "해열진통",
    one_line_efficacy: "완화",
    caution_tag: null,
    pill_image_url: null,
    is_extended_release: 0,
    catalog_revision: "20260309",
    updated_at: nowIso,
    choseong: "ㅋㅅㄱㅈㅈ",
  }));

  const cacheStore = new Map<string, Response>();
  const origCaches = (globalThis as { caches?: unknown }).caches;
  (globalThis as { caches?: unknown }).caches = {
    default: {
      async match(req: Request) {
        const hit = cacheStore.get(req.url);
        return hit ? hit.clone() : undefined;
      },
      async put(req: Request, res: Response) {
        cacheStore.set(req.url, res.clone());
      },
    },
  };
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("HtfsInfoService03")) {
      return new Response("gateway timeout", { status: 504 });
    }
    return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  };
  const { ctx, flush } = createMockCtx();
  try {
    // 1. /enrich fast-path with dur_rules failure must NOT cache
    const durFailDb = createMockD1({ drugs: fiveMedicines, failDurRules: true });
    const enrichFail = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "device_dur_fail_1" },
        body: JSON.stringify({ itemSeq: "202200001", name: "캐시검증정100mg" }),
      }),
      createEnv(durFailDb.db),
      ctx,
    );
    await flush();
    assert.equal(enrichFail.status, 200);
    assert.equal(cacheStore.size, 0);

    // 2. /enrich fast-path with mismatched name skips fast-path (does not return wrong cached drug)
    const mismatchDb = createMockD1({ drugs: fiveMedicines });
    const mismatchRes = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "device_mismatch_1" },
        body: JSON.stringify({ itemSeq: "202200001", name: "전혀다른약정" }),
      }),
      createEnv(mismatchDb.db),
      ctx,
    );
    await flush();
    assert.equal(mismatchRes.status, 200);
    const mismatchBody = (await mismatchRes.json()) as { drug: { name: string } };
    assert.notEqual(mismatchBody.drug.name, "캐시검증정100mg");
    cacheStore.clear();

    // 3. /search with D1 failure must NOT cache
    const searchFailDb = createMockD1({ failDrugsSearch: true });
    const searchFailRes = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%EC%BA%90%EC%8B%9C%EA%B2%80%EC%A6%9D", {
        headers: { "X-Device-Id": "device_srch_fail_1", "CF-Connecting-IP": "55.55.55.1" },
      }),
      createEnv(searchFailDb.db),
      ctx,
    );
    await flush();
    assert.equal(searchFailRes.status, 200);
    assert.equal(cacheStore.size, 0);

    // 4. /search with 5 healthy medicines and non-supplement query skips HTFS and caches cleanly
    const okDb = createMockD1({ drugs: fiveMedicines });
    const searchMedicineOnlyRes = await worker.fetch(
      new Request("https://edge.test/v1/drugs/search?q=%EC%BA%90%EC%8B%9C%EA%B2%80%EC%A6%9D", {
        headers: { "X-Device-Id": "device_srch_ok_1", "CF-Connecting-IP": "55.55.55.2" },
      }),
      createEnv(okDb.db),
      ctx,
    );
    await flush();
    assert.equal(searchMedicineOnlyRes.status, 200);
    assert.equal(cacheStore.size, 1);
    cacheStore.clear();

    // 5. /search for a supplement query must NOT cache when HTFS times out
    const searchHtfsFailRes = await worker.fetch(
      new Request(`https://edge.test/v1/drugs/search?q=${encodeURIComponent("비타민테스트")}`, {
        headers: { "X-Device-Id": "device_srch_ok_2", "CF-Connecting-IP": "55.55.55.3" },
      }),
      createEnv(okDb.db),
      ctx,
    );
    await flush();
    assert.equal(searchHtfsFailRes.status, 200);
    assert.equal(cacheStore.size, 0);

    // 6. /search with healthy HTFS empty response caches (negative cache 300s)
    globalThis.fetch = async () => new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
    const searchOkRes = await worker.fetch(
      new Request(`https://edge.test/v1/drugs/search?q=${encodeURIComponent("비타민테스트")}`, {
        headers: { "X-Device-Id": "device_srch_ok_3", "CF-Connecting-IP": "55.55.55.4" },
      }),
      createEnv(okDb.db),
      ctx,
    );
    await flush();
    assert.equal(searchOkRes.status, 200);
    assert.equal(cacheStore.size, 1);
  } finally {
    globalThis.fetch = origFetch;
    if (origCaches === undefined) {
      delete (globalThis as { caches?: unknown }).caches;
    } else {
      (globalThis as { caches?: unknown }).caches = origCaches;
    }
  }
});

test("POST /v1/bag/parse rejects invalid X-Device-Id before parsing body and escalates blurry bags only", async () => {
  const { db } = createMockD1();
  const { ctx, flush } = createMockCtx();

  // Invalid X-Device-Id + invalid JSON must return 401 (auth gate runs before body parsing)
  const unauthRes = await worker.fetch(
    new Request("https://edge.test/v1/bag/parse", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: "{bad",
    }),
    createEnv(db),
    ctx,
  );
  assert.equal(unauthRes.status, 401);

  const origFetch = globalThis.fetch;
  let geminiCalls = 0;
  let firstIsBag = true;
  globalThis.fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      geminiCalls += 1;
      const payload =
        geminiCalls === 1
          ? { is_pharmacy_bag: firstIsBag, visible_text: "", drugs: [], daily_count: 3, total_days: 3, meal_relation: "식후 30분" }
          : {
              is_pharmacy_bag: true,
              visible_text: "블러리복구정 1 3 3",
              drugs: [
                {
                  printed_name: "블러리복구정",
                  evidence_line: "블러리복구정 1 3 3",
                  bag_guidance: "",
                  daily_count: 3,
                  total_days: 3,
                  source_section: "PRESCRIBED_LIST",
                  is_uncertain: false,
                },
              ],
              daily_count: 3,
              total_days: 3,
              meal_relation: "식후 30분",
            };
      return new Response(
        JSON.stringify({
          steps: [{ type: "model_output", content: [{ type: "text", text: JSON.stringify(payload) }] }],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    return new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  };
  try {
    // Blurry pharmacy bag (is_pharmacy_bag: true, 0 drugs) -> MUST escalate to Pass 2
    firstIsBag = true;
    geminiCalls = 0;
    const blurryRes = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "66.66.66.1",
          "X-Device-Id": "device_blurry_bag_1",
        },
        body: JSON.stringify({ imageBase64: `/9j/${"A".repeat(60)}`, mimeType: "image/jpeg" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(blurryRes.status, 200);
    assert.equal(geminiCalls, 2);

    // Non-bag image (is_pharmacy_bag: false) -> MUST NOT escalate to Pass 2
    firstIsBag = false;
    geminiCalls = 0;
    const nonBagRes = await worker.fetch(
      new Request("https://edge.test/v1/bag/parse", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "CF-Connecting-IP": "66.66.66.2",
          "X-Device-Id": "device_non_bag_1",
        },
        body: JSON.stringify({ imageBase64: `/9j/${"A".repeat(60)}`, mimeType: "image/jpeg" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(nonBagRes.status, 422);
    assert.equal(geminiCalls, 1);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("isLikelyPiiOrNonDrugName blocks Korean names ending in 정/주/산, masked RRNs, addresses, emails", async () => {
  const { isLikelyPiiOrNonDrugName } = await import("../src/verifier.ts");
  for (const blocked of [
    "김수정",
    "박미정",
    "이현주",
    "김태산",
    "홍길동",
    "홍 길 동",
    "홍길동 님",
    "김철수(여)",
    "900101-1******",
    "900101-*******",
    "900101",
    "홍길동 900101",
    "010-1234-5678",
    "강남대로 123",
    "test@example.com",
    "김약사",
    "조제약사",
  ]) {
    assert.equal(isLikelyPiiOrNonDrugName(blocked), true, `expected PII blocked: ${blocked}`);
  }
  for (const allowed of [
    "미매칭테스트정",
    "타이레놀500mg",
    "엘탄서방정",
    "아목시실린캡슐",
    "뉴히알유니점안액0.15%",
  ]) {
    assert.equal(isLikelyPiiOrNonDrugName(allowed), false, `expected drug allowed: ${allowed}`);
  }
});

test("POST /v1/drugs/enrich resolves exact itemSeq from drug_master without strength hijacking", async () => {
  const { db } = createMockD1({
    syncState: [{ sync_key: "dur_master_ready", cursor_page: 1, total_count: 1000 }],
    drugMaster: [
      {
        item_seq: "201201693",
        item_name: "프리야정100밀리그램(실데나필시트르산염)",
        stem: "프리야",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "100",
        ingr_name: "Sildenafil Citrate",
        drug_class: "기타의 비뇨생식기관 및 항문용약",
        pill_image_url: null,
        permit_date: "20120320",
      },
      {
        item_seq: "201307881",
        item_name: "프리야정50밀리그램(실데나필시트르산염)",
        stem: "프리야",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "50",
        ingr_name: "Sildenafil Citrate",
        drug_class: "기타의 비뇨생식기관 및 항문용약",
        pill_image_url: null,
        permit_date: "20130626",
      },
    ],
    drugDurInfo: [
      { item_seq: "201307881", ingr_codes: "D000246", ingr_kor_name: "실데나필", efficacy_group: "" },
      { item_seq: "201201693", ingr_codes: "D000246", ingr_kor_name: "실데나필", efficacy_group: "" },
    ],
    durRules: [
      { ingr_code_a: "D000246", ingr_code_b: "D000498", reason: "저혈압 위험" },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const res = await worker.fetch(
    new Request("https://edge.test/v1/drugs/enrich", {
      method: "POST",
      headers: { "content-type": "application/json", "X-Device-Id": "device_enrich_seq_1", "CF-Connecting-IP": "77.77.77.1" },
      body: JSON.stringify({ itemSeq: "201307881", name: "프리야정50밀리그램(실데나필시트르산염)" }),
    }),
    createEnv(db),
    ctx,
  );
  await flush();
  assert.equal(res.status, 200);
  const body = (await res.json()) as { drug: { itemSeq: string; name: string; ingredientCode: string }; contraindicationPairs: Array<{ codeA: string; codeB: string }> };
  assert.equal(body.drug.itemSeq, "201307881");
  assert.equal(body.drug.name, "프리야정50밀리그램(실데나필시트르산염)");
  assert.equal(body.drug.ingredientCode, "D000246");
  assert.equal(body.contraindicationPairs.length, 1);
});

test("POST /v1/drugs/enrich preserves known numeric itemSeq instead of downgrading to ocr_*", async () => {
  const { db } = createMockD1({});
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  const { ctx, flush } = createMockCtx();
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "device_enrich_no_ocr_1", "CF-Connecting-IP": "77.77.77.2" },
        body: JSON.stringify({ itemSeq: "198500032", name: "휴텍스이부프로펜정" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    const body = (await res.json()) as { drug: { itemSeq: string; ingredientCode: string; efficacyGroup: string } };
    assert.equal(body.drug.itemSeq, "198500032");
    assert.equal(body.drug.ingredientCode, "MFDS_198500032");
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /v1/drugs/enrich directMaster rejects mismatched product name and avoids Edge-caching MFDS_* fallback", async () => {
  const { db } = createMockD1({
    syncState: [{ sync_key: "dur_master_ready", cursor_page: 1, total_count: 1000 }],
    drugMaster: [
      {
        item_seq: "202100001",
        item_name: "전혀다른약정(다른성분)",
        stem: "전혀다른약",
        stem_len: 5,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "",
        ingr_name: "OtherIngredient",
        drug_class: "기타",
        pill_image_url: null,
        permit_date: "20210101",
      },
    ],
  });
  const cacheStore = new Map<string, Response>();
  const origCaches = (globalThis as { caches?: unknown }).caches;
  (globalThis as { caches?: unknown }).caches = {
    default: {
      async match(req: Request) {
        const hit = cacheStore.get(req.url);
        return hit ? hit.clone() : undefined;
      },
      async put(req: Request, res: Response) {
        cacheStore.set(req.url, res.clone());
      },
    },
  };
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  const { ctx, flush } = createMockCtx();
  try {
    const res = await worker.fetch(
      new Request("https://edge.test/v1/drugs/enrich", {
        method: "POST",
        headers: { "content-type": "application/json", "X-Device-Id": "device_mismatch_1", "CF-Connecting-IP": "88.88.88.1" },
        body: JSON.stringify({ itemSeq: "202100001", name: "타이레놀정 500mg" }),
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    assert.equal(res.status, 200);
    const body = (await res.json()) as { drug: { itemSeq: string; name: string; ingredientCode: string } };
    assert.equal(body.drug.name, "타이레놀정 500mg");
    assert.equal(body.drug.ingredientCode, "MFDS_202100001");
    assert.equal(cacheStore.size, 0, "unresolved MFDS_* fallback must not be pinned in Edge Cache");
  } finally {
    globalThis.fetch = origFetch;
    (globalThis as { caches?: unknown }).caches = origCaches;
  }
});

test("GET /v1/drugs/search uses FTS5 for ingredient/typo queries and short-caches 0-result responses", async () => {
  const { db, executedSqls } = createMockD1({
    drugMaster: [
      {
        item_seq: "199702380",
        item_name: "하나니트로글리세린0.6밀리그람설하정",
        stem: "하나니트로글리세린",
        stem_len: 9,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "0.6",
        ingr_name: "Dilute Nitroglycerin",
        drug_class: "혈관확장제",
        pill_image_url: null,
        permit_date: "19970101",
        choseong: "ㅎㄴㄴㅌㄹㄱㄹㅅㄹ",
      },
      {
        item_seq: "199400001",
        item_name: "마오비정(셀레길린염산염)",
        stem: "마오비",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "",
        ingr_name: "Selegiline Hydrochloride",
        drug_class: "기타",
        pill_image_url: null,
        permit_date: "19940101",
        choseong: "ㅁㅇㅂㅈ(ㅅㄹㄱㄹㅇㅅㅇ)",
      },
    ],
    drugDurInfo: [
      { item_seq: "199702380", ingr_codes: "D000215", ingr_kor_name: "니트로글리세린", efficacy_group: "" },
      { item_seq: "199400001", ingr_codes: "D000139", ingr_kor_name: "셀레길린", efficacy_group: "" },
    ],
  });
  const cacheStore = new Map<string, { res: Response; cc: string }>();
  const origCaches = (globalThis as { caches?: unknown }).caches;
  (globalThis as { caches?: unknown }).caches = {
    default: {
      async match(req: Request) {
        const hit = cacheStore.get(req.url);
        return hit ? hit.res.clone() : undefined;
      },
      async put(req: Request, res: Response) {
        cacheStore.set(req.url, { res: res.clone(), cc: res.headers.get("Cache-Control") ?? "" });
      },
    },
  };
  const origFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({ body: { items: [] } }), { status: 200 });
  const { ctx, flush } = createMockCtx();
  try {
    const ingrRes = await worker.fetch(
      new Request(`https://edge.test/v1/drugs/search?q=${encodeURIComponent("셀레길린")}`, {
        headers: { "X-Device-Id": "device_fts_1", "CF-Connecting-IP": "99.99.99.1" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    const ingrBody = (await ingrRes.json()) as { items: Array<{ itemSeq: string; ingredientCode: string }> };
    assert.equal(ingrBody.items.some((i) => i.itemSeq === "199400001" && i.ingredientCode === "D000139"), true);

    const typoRes = await worker.fetch(
      new Request(`https://edge.test/v1/drugs/search?q=${encodeURIComponent("니트로글레세린")}`, {
        headers: { "X-Device-Id": "device_fts_2", "CF-Connecting-IP": "99.99.99.2" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    const typoBody = (await typoRes.json()) as { items: Array<{ itemSeq: string; ingredientCode: string }> };
    assert.equal(typoBody.items.some((i) => i.itemSeq === "199702380" && i.ingredientCode === "D000215"), true);
    assert.ok(executedSqls.some((s) => s.includes("FROM drug_master_fts")));

    const emptyRes = await worker.fetch(
      new Request(`https://edge.test/v1/drugs/search?q=${encodeURIComponent("뷁뷂뷃")}`, {
        headers: { "X-Device-Id": "device_fts_3", "CF-Connecting-IP": "99.99.99.3" },
      }),
      createEnv(db),
      ctx,
    );
    await flush();
    const emptyBody = (await emptyRes.json()) as { items: unknown[] };
    assert.equal(emptyBody.items.length, 0);
    const negEntry = Array.from(cacheStore.entries()).find(([k]) => k.includes(encodeURIComponent("뷁뷂뷃")))?.[1];
    assert.ok(negEntry, "0-result search must be negatively edge-cached");
    assert.equal(negEntry.cc, "public, max-age=300");
  } finally {
    globalThis.fetch = origFetch;
    (globalThis as { caches?: unknown }).caches = origCaches;
  }
});

test("handleBagParse escalates ambiguous typo match with candidate hints and skips live MFDS when dur_master_ready", async () => {
  const { db } = createMockD1({
    syncState: [{ sync_key: "dur_master_ready", cursor_page: 1 }],
    drugs: [
      {
        item_seq: "201908064",
        item_name: "싱클레어정10밀리그램(몬테루카스트나트륨)",
        choseong: "ㅅㅋㄹㅇㅈ10ㅁㄹㄱㄹ(ㅁㅌㄹㅋㅅㅌㄴㅌㄹ)",
        ingr_code: "D000905",
        ingr_name: "몬테루카스트나트륨",
        efficacy_group: "알레르기성 비염",
        one_line_efficacy: "기타의 알레르기용약",
        caution_tag: null,
        pill_image_url: "https://example.test/sinclair.jpg",
        is_extended_release: 0,
        catalog_revision: "20190806",
        updated_at: new Date().toISOString(),
      },
    ],
    drugMaster: [
      {
        item_seq: "200009063",
        item_name: "싱귤레어정10밀리그램(몬테루카스트나트륨)",
        stem: "싱귤레어",
        stem_len: 4,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "10",
        ingr_name: "Montelukast Sodium",
        drug_class: "기타의 알레르기용약",
        pill_image_url: "https://example.test/singulair.jpg",
        permit_date: "20001129",
      },
      {
        item_seq: "201908064",
        item_name: "싱클레어정10밀리그램(몬테루카스트나트륨)",
        stem: "싱클레어",
        stem_len: 4,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "10",
        ingr_name: "Montelukast Sodium",
        drug_class: "기타의 알레르기용약",
        pill_image_url: "https://example.test/sinclair.jpg",
        permit_date: "20190806",
      },
    ],
  });
  const { ctx, flush } = createMockCtx();
  const geminiPrompts: string[] = [];
  let mfdsCallCount = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input, init) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url.includes("generativelanguage.googleapis.com")) {
      const reqBody = JSON.parse(String(init?.body ?? "{}")) as {
        input?: Array<{ type?: string; text?: string }>;
      };
      const promptText = reqBody.input?.find((p) => p.type === "text")?.text ?? "";
      geminiPrompts.push(promptText);
      const isPass2 = geminiPrompts.length >= 2;
      const drugName = isPass2 ? "싱귤레어정10밀리그램" : "싱글레어정10밀리그램";
      const payload = {
        is_pharmacy_bag: true,
        visible_text: `${drugName} 1 1 30`,
        drugs: [
          {
            printed_name: drugName,
            evidence_line: `${drugName} 1 1 30`,
            bag_guidance: "",
            daily_count: 1,
            total_days: 30,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          },
        ],
        daily_count: 1,
        total_days: 30,
        meal_relation: "취침전",
      };
      return new Response(
        JSON.stringify({
          steps: [{ type: "model_output", content: [{ type: "text", text: JSON.stringify(payload) }] }],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }
    mfdsCallCount += 1;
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
          "X-Device-Id": "device-pass2-ambig",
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
    assert.equal(mfdsCallCount, 0);
    assert.equal(geminiPrompts.length, 2);
    assert.ok(geminiPrompts[1].includes("싱클레어정10밀리그램"));
    assert.ok(geminiPrompts[1].includes("싱귤레어정10밀리그램"));
    assert.ok(geminiPrompts[1].includes("경합 후보"));
    const body = (await res.json()) as { drugs: Array<{ itemSeq: string; name: string }> };
    assert.equal(body.drugs.length, 1);
    assert.equal(body.drugs[0].itemSeq, "200009063");
    assert.equal(body.drugs[0].name, "싱귤레어정10밀리그램(몬테루카스트나트륨)");
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("handleBagParse blocks partial drugs cache hijack on shared-prefix2 ambiguous typo match", async () => {
  const { db } = createMockD1({
    drugs: [
      {
        item_seq: "202000101",
        item_name: "테라펜정10밀리그램(성분가)",
        choseong: "ㅌㄹㅍㅈ10ㅁㄹㄱㄹ(ㅅㅂㄱ)",
        ingr_code: "D001111",
        ingr_name: "성분가",
        efficacy_group: "해열진통",
        one_line_efficacy: "해열진통소염제",
        caution_tag: null,
        pill_image_url: "https://example.test/terapen.jpg",
        is_extended_release: 0,
        catalog_revision: "20200101",
        updated_at: new Date().toISOString(),
      },
    ],
    drugMaster: [
      {
        item_seq: "202000101",
        item_name: "테라펜정10밀리그램(성분가)",
        stem: "테라펜",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "10",
        ingr_name: "성분가",
        drug_class: "해열진통소염제",
        pill_image_url: "https://example.test/terapen.jpg",
        permit_date: "20200101",
      },
      {
        item_seq: "202000102",
        item_name: "테라멘정10밀리그램(성분가)",
        stem: "테라멘",
        stem_len: 3,
        form_cat: "TABLET",
        is_er: 0,
        dosage_key: "10",
        ingr_name: "성분가",
        drug_class: "해열진통소염제",
        pill_image_url: "https://example.test/teramen.jpg",
        permit_date: "20200102",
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
      const isPass2 = geminiPrompts.length >= 2;
      const drugName = isPass2 ? "테라멘정10밀리그램" : "테라벤정10밀리그램";
      const payload = {
        is_pharmacy_bag: true,
        visible_text: `${drugName} 1 1 3`,
        drugs: [
          {
            printed_name: drugName,
            evidence_line: `${drugName} 1 1 3`,
            bag_guidance: "",
            daily_count: 1,
            total_days: 3,
            source_section: "PRESCRIBED_LIST",
            is_uncertain: false,
          },
        ],
        daily_count: 1,
        total_days: 3,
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
          "CF-Connecting-IP": "1.2.3.6",
          "X-Device-Id": "device-pass2-prefix2-hijack",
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
    assert.ok(geminiPrompts[1].includes("테라펜정10밀리그램"));
    assert.ok(geminiPrompts[1].includes("테라멘정10밀리그램"));
    assert.ok(geminiPrompts[1].includes("경합 후보"));
    const body = (await res.json()) as { drugs: Array<{ itemSeq: string; name: string }> };
    assert.equal(body.drugs.length, 1);
    assert.equal(body.drugs[0].itemSeq, "202000102");
    assert.equal(body.drugs[0].name, "테라멘정10밀리그램(성분가)");
  } finally {
    globalThis.fetch = origFetch;
  }
});
