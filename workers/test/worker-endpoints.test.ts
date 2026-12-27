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
  durRules?: Array<{ ingr_code_a: string; ingr_code_b: string; reason: string }>;
  quotaCount?: number;
  failQuota?: boolean;
  failBatch?: boolean;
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
  const durRules = [...(options.durRules ?? [])];
  const quotas = new Map<string, number>();
  const correctionWrites: unknown[][] = [];

  const makeStmt = (sql: string, bound: unknown[] = []) => ({
    bind(...args: unknown[]) {
      return makeStmt(sql, args);
    },
    async first<T = Record<string, unknown>>(): Promise<T | null> {
      if (sql.includes("FROM scan_quotas") || sql.includes("INSERT INTO scan_quotas")) {
        if (options.failQuota) {
          throw new Error("D1_ERROR: free tier daily row write limit exceeded");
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
      return null;
    },
    async all<T = Record<string, unknown>>(): Promise<{ results: T[] }> {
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
      if (sql.includes("INSERT INTO ocr_corrections")) {
        correctionWrites.push(bound);
      }
      return { success: true, meta: { changes: 1 } };
    },
  });

  return {
    db: {
      prepare(sql: string) {
        return makeStmt(sql);
      },
      async batch(stmts: Array<{ run: () => Promise<unknown> }>) {
        if (options.failBatch) {
          throw new Error("D1_ERROR: free tier daily row write limit exceeded");
        }
        return Promise.all(stmts.map((s) => s.run()));
      },
    } as unknown as D1Database,
    correctionWrites,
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
