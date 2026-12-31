import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import {
  aggregateEfcyItems,
  buildDurContraindicationSnapshot,
  buildStaleCleanupStatements,
  matchMasterRowDurIngredients,
  STALE_CLEANUP_MIN_ROWS,
} from "../src/dur-sync.ts";
import {
  extractIngredientLookupKeys,
  findBestFuzzySubstringMatch,
  inferHighRiskEfficacyGroup,
  isTopicalExcludedForSystemicDur,
  verifyExtractedDrugs,
  type GeminiExtractedPrescription,
} from "../src/verifier.ts";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const fixturePath = path.join(__dirname, "fixtures", "dur-regressions.json");

interface IngredientMappingCase {
  label: string;
  itemName: string;
  ingrName: string;
  expectedCodes: string[];
  forbiddenCodes: string[];
  expectedEfficacyGroup: string;
}

interface ContraindicationRuleCase {
  label: string;
  codeA: string;
  codeB: string;
  shouldExist: boolean;
  noWrappingQuotes?: boolean;
}

interface SearchRecoveryCase {
  query: string;
  target: string;
  shouldMatch: boolean;
}

interface BagOcrCase {
  label: string;
  input: GeminiExtractedPrescription;
  expectedAcceptedNames: string[];
  expectedDroppedCautionCount: number;
}

interface DurRegressionFixture {
  ingredientMappingCases: IngredientMappingCase[];
  contraindicationRuleCases: ContraindicationRuleCase[];
  searchRecoveryCases: SearchRecoveryCase[];
  bagOcrCases: BagOcrCase[];
}

const fixture = JSON.parse(fs.readFileSync(fixturePath, "utf8")) as DurRegressionFixture;

// Representative MFDS taboo rows mirroring real single-single, composite-bystander,
// composite-only, deleted, and malformed-quote patterns.
const SAMPLE_MFDS_TABOO_ROWS: Array<Record<string, unknown>> = [
  // Single-single pairs
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000297",
    INGR_KOR_NAME: "돔페리돈",
    INGR_ENG_NAME: "Domperidone",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000373",
    MIXTURE_INGR_KOR_NAME: "클래리트로마이신",
    MIXTURE_INGR_ENG_NAME: "Clarithromycin",
    PROHBT_CONTENT: "QTc 연장 위험",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000215",
    INGR_KOR_NAME: "니트로글리세린",
    INGR_ENG_NAME: "Nitroglycerin",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000246",
    MIXTURE_INGR_KOR_NAME: "실데나필",
    MIXTURE_INGR_ENG_NAME: "Sildenafil",
    PROHBT_CONTENT: "심각한 저혈압 위험",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D001723",
    INGR_KOR_NAME: "이소소르비드이질산염",
    INGR_ENG_NAME: "Isosorbide Dinitrate",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000246",
    MIXTURE_INGR_KOR_NAME: "실데나필",
    MIXTURE_INGR_ENG_NAME: "Sildenafil",
    PROHBT_CONTENT: "심각한 저혈압 위험",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000084",
    INGR_KOR_NAME: "다폭세틴",
    INGR_ENG_NAME: "Dapoxetine",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000139",
    MIXTURE_INGR_KOR_NAME: "셀레길린",
    MIXTURE_INGR_ENG_NAME: "Selegiline",
    PROHBT_CONTENT: "세로토닌 증후군",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000139",
    INGR_KOR_NAME: "셀레길린",
    INGR_ENG_NAME: "Selegiline",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000773",
    MIXTURE_INGR_KOR_NAME: "트라마돌",
    MIXTURE_INGR_ENG_NAME: "Tramadol",
    PROHBT_CONTENT: "세로토닌 증후군",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000363",
    INGR_KOR_NAME: "이부프로펜",
    INGR_ENG_NAME: "Ibuprofen",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000716",
    MIXTURE_INGR_KOR_NAME: "메토트렉세이트",
    MIXTURE_INGR_ENG_NAME: "Methotrexate",
    PROHBT_CONTENT: "메토트렉세이트 독성 증가",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000086",
    INGR_KOR_NAME: "덱시부프로펜",
    INGR_ENG_NAME: "Dexibuprofen",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000716",
    MIXTURE_INGR_KOR_NAME: "메토트렉세이트",
    MIXTURE_INGR_ENG_NAME: "Methotrexate",
    PROHBT_CONTENT: "메토트렉세이트 독성 증가",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000455",
    INGR_KOR_NAME: "아토르바스타틴",
    INGR_ENG_NAME: "Atorvastatin",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000762",
    MIXTURE_INGR_KOR_NAME: "이트라코나졸",
    MIXTURE_INGR_ENG_NAME: "Itraconazole",
    PROHBT_CONTENT: "근육병증/횡문근융해증 위험",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000350",
    INGR_KOR_NAME: "에제티미브",
    INGR_ENG_NAME: "Ezetimibe",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000762",
    MIXTURE_INGR_KOR_NAME: "이트라코나졸",
    MIXTURE_INGR_ENG_NAME: "Itraconazole",
    PROHBT_CONTENT: "상호작용",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000281",
    INGR_KOR_NAME: "테노포비르",
    INGR_ENG_NAME: "Tenofovir",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D001419",
    MIXTURE_INGR_KOR_NAME: "아데포비르",
    MIXTURE_INGR_ENG_NAME: "Adefovir",
    PROHBT_CONTENT: "신독성 위험",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000712",
    INGR_KOR_NAME: "리토나비르",
    INGR_ENG_NAME: "Ritonavir",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000527",
    MIXTURE_INGR_KOR_NAME: "리바록사반",
    MIXTURE_INGR_ENG_NAME: "Rivaroxaban",
    PROHBT_CONTENT: "출혈 위험 증가",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D001650",
    INGR_KOR_NAME: "니르마트렐비르",
    INGR_ENG_NAME: "Nirmatrelvir",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000527",
    MIXTURE_INGR_KOR_NAME: "리바록사반",
    MIXTURE_INGR_ENG_NAME: "Rivaroxaban",
    PROHBT_CONTENT: "출혈 위험 증가",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000503",
    INGR_KOR_NAME: "독시사이클린",
    INGR_ENG_NAME: "Doxycycline",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000758",
    MIXTURE_INGR_KOR_NAME: "이소트레티노인",
    MIXTURE_INGR_ENG_NAME: "Isotretinoin",
    PROHBT_CONTENT: "두개내 고혈압",
    DEL_YN: "삭제",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000503",
    INGR_KOR_NAME: "독시사이클린",
    INGR_ENG_NAME: "Doxycycline",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000999",
    MIXTURE_INGR_KOR_NAME: "아시트레틴",
    MIXTURE_INGR_ENG_NAME: "Acitretin",
    PROHBT_CONTENT: "두개내 고혈압",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000758",
    INGR_KOR_NAME: "이소트레티노인",
    INGR_ENG_NAME: "Isotretinoin",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000998",
    MIXTURE_INGR_KOR_NAME: "미노사이클린",
    MIXTURE_INGR_ENG_NAME: "Minocycline",
    PROHBT_CONTENT: "두개내 고혈압",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000277",
    INGR_KOR_NAME: "클로미프라민",
    INGR_ENG_NAME: "Clomipramine",
    ORI: "실데나필·클로미프라민",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000139",
    MIXTURE_INGR_KOR_NAME: "셀레길린",
    MIXTURE_INGR_ENG_NAME: "Selegiline",
    PROHBT_CONTENT: "세로토닌 증후군",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000718",
    INGR_KOR_NAME: "메트포르민",
    INGR_ENG_NAME: "Metformin",
    ORI: "아토르바스타틴·메트포르민",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000888",
    MIXTURE_INGR_KOR_NAME: "요오드조영제",
    MIXTURE_INGR_ENG_NAME: "Iodinated Contrast",
    PROHBT_CONTENT: "유산산증",
    DEL_YN: "정상",
  },
  // Quoted reasons from MFDS upstream
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000297",
    INGR_KOR_NAME: "돔페리돈",
    INGR_ENG_NAME: "Domperidone",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000769",
    MIXTURE_INGR_KOR_NAME: "케토코나졸",
    MIXTURE_INGR_ENG_NAME: "Ketoconazole",
    PROHBT_CONTENT: "\"QTc 연장 효과 증대로 심각한 위험 가능성",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000259",
    INGR_KOR_NAME: "성분A",
    INGR_ENG_NAME: "CompA",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000515",
    MIXTURE_INGR_KOR_NAME: "성분B",
    MIXTURE_INGR_ENG_NAME: "CompB",
    PROHBT_CONTENT: "\"- 전도와 재분극에 영향, 전부정맥작용을 일으킬 수 있는 이상 초래가능\"",
    DEL_YN: "정상",
  },
  // Composite rows with D000147 (acetaminophen) as innocent bystander
  {
    MIX_TYPE: "복합",
    INGR_CODE: "D000147",
    INGR_KOR_NAME: "아세트아미노펜",
    INGR_ENG_NAME: "Acetaminophen",
    MIX: "[D000773]Tramadol(트라마돌)",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000139",
    MIXTURE_INGR_KOR_NAME: "셀레길린",
    MIXTURE_INGR_ENG_NAME: "Selegiline",
    PROHBT_CONTENT: "세로토닌 증후군 보고",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "복합",
    INGR_CODE: "D000147",
    INGR_KOR_NAME: "아세트아미노펜",
    INGR_ENG_NAME: "Acetaminophen",
    MIX: "[D000773]Tramadol(트라마돌)",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000698",
    MIXTURE_INGR_KOR_NAME: "라사길린",
    MIXTURE_INGR_ENG_NAME: "Rasagiline",
    PROHBT_CONTENT: "세로토닌 증후군 야기",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "복합",
    INGR_CODE: "D000147",
    INGR_KOR_NAME: "아세트아미노펜",
    INGR_ENG_NAME: "Acetaminophen",
    MIX: "[D000177]Codeine(코데인)/[D000363]Ibuprofen(이부프로펜)",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000716",
    MIXTURE_INGR_KOR_NAME: "메토트렉세이트",
    MIXTURE_INGR_ENG_NAME: "Methotrexate",
    PROHBT_CONTENT: "신세뇨관에서 Methotrexate 배설 지연",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "복합",
    INGR_CODE: "D000147",
    INGR_KOR_NAME: "아세트아미노펜",
    INGR_ENG_NAME: "Acetaminophen",
    MIX: "[D000878]Hydrocodone(히드로코돈)",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000331",
    MIXTURE_INGR_KOR_NAME: "부토르파놀",
    MIXTURE_INGR_ENG_NAME: "Butorphanol",
    PROHBT_CONTENT: "진통효과 감소, 금단증상 촉진 가능위험",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000017",
    INGR_KOR_NAME: "부프레노르핀",
    INGR_ENG_NAME: "Buprenorphine",
    MIXTURE_MIX_TYPE: "복합",
    MIXTURE_INGR_CODE: "D000147",
    MIXTURE_INGR_KOR_NAME: "아세트아미노펜",
    MIXTURE_INGR_ENG_NAME: "Acetaminophen",
    MIXTURE_MIX: "[D000878]Hydrocodone(히드로코돈)",
    PROHBT_CONTENT: "진통효과 감소, 금단증상 촉진 가능위험",
    DEL_YN: "정상",
  },
  // Genuine composite-only contraindications that MUST be retained
  {
    MIX_TYPE: "복합",
    INGR_CODE: "D000747",
    INGR_KOR_NAME: "에르고타민",
    INGR_ENG_NAME: "Ergotamine",
    MIX: "[D001266]Anhydrous Caffeine(카페인무수물)",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000373",
    MIXTURE_INGR_KOR_NAME: "클래리트로마이신",
    MIXTURE_INGR_ENG_NAME: "Clarithromycin",
    PROHBT_CONTENT: "맥각독성",
    DEL_YN: "정상",
  },
  // Escitalopram single entry for mapping + non-D000147 partner-covered composite test
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000035",
    INGR_KOR_NAME: "에스시탈로프람",
    INGR_ENG_NAME: "Escitalopram",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D001035",
    MIXTURE_INGR_KOR_NAME: "리네졸리드",
    MIXTURE_INGR_ENG_NAME: "Linezolid",
    PROHBT_CONTENT: "세로토닌 증후군",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "복합",
    INGR_CODE: "D001266",
    INGR_KOR_NAME: "카페인무수물",
    INGR_ENG_NAME: "Anhydrous Caffeine",
    MIX: "[D000373]Clarithromycin(클래리트로마이신)",
    MIXTURE_MIX_TYPE: "단일",
    MIXTURE_INGR_CODE: "D000297",
    MIXTURE_INGR_KOR_NAME: "돔페리돈",
    MIXTURE_INGR_ENG_NAME: "Domperidone",
    PROHBT_CONTENT: "QTc 연장 (파트너 D000373|D000297으로 커버됨)",
    DEL_YN: "정상",
  },
  {
    MIX_TYPE: "단일",
    INGR_CODE: "D000527",
    INGR_KOR_NAME: "리바록사반",
    INGR_ENG_NAME: "Rivaroxaban",
    MIXTURE_MIX_TYPE: "복합",
    MIXTURE_INGR_CODE: "D000673",
    MIXTURE_INGR_KOR_NAME: "코비시스타트",
    MIXTURE_INGR_ENG_NAME: "Cobicistat",
    MIXTURE_MIX: "[D000561]Elvitegravir/[D000665]Emtricitabine/[D000281]Tenofovir",
    PROHBT_CONTENT: "출혈위험 증가",
    DEL_YN: "정상",
  },
];

const snapshot = buildDurContraindicationSnapshot(SAMPLE_MFDS_TABOO_ROWS, true);

test("DUR regression fixture: ingredient mapping, modifiers, topical exclusion, and efficacy groups", async (t) => {
  for (const tc of fixture.ingredientMappingCases) {
    await t.test(tc.label, () => {
      const matched = matchMasterRowDurIngredients(
        tc.itemName,
        tc.ingrName,
        snapshot.exactDict,
        snapshot.baseDict,
        snapshot.korNameByCode,
      );
      assert.deepEqual(matched.codes, [...tc.expectedCodes].sort(), `codes mismatch for ${tc.label}`);
      for (const forbidden of tc.forbiddenCodes) {
        assert.ok(!matched.codes.includes(forbidden), `forbidden code ${forbidden} leaked into ${tc.label}`);
      }
      const efficacy = inferHighRiskEfficacyGroup(tc.ingrName, tc.itemName);
      assert.equal(efficacy, tc.expectedEfficacyGroup, `efficacyGroup mismatch for ${tc.label}`);
    });
  }
});

test("DUR regression fixture: partnerCoveredKeys filters non-D000147 composite bystanders independently", () => {
  assert.equal(snapshot.rules.get("D000297|D001266"), undefined);
  assert.ok(snapshot.rules.get("D000297|D000373"));
});

test("extractIngredientLookupKeys prevents dibasic inorganic salt collisions and topical plaster exclusion works", () => {
  const dibasicNa = extractIngredientLookupKeys("Dibasic Sodium Phosphate");
  const dibasicCa = extractIngredientLookupKeys("Dibasic Calcium Phosphate");
  assert.ok(!dibasicNa.base.includes("dibasic"));
  assert.ok(!dibasicCa.base.includes("dibasic"));
  assert.equal(isTopicalExcludedForSystemicDur("케토톱플라스타", ""), true);
  assert.equal(isTopicalExcludedForSystemicDur("니트로덤패취5", "D000215"), false);
  const efcyMap = aggregateEfcyItems([
    { ITEM_SEQ: "201802157", ITEM_NAME: "니조랄2%액(케토코나졸)", INGR_CODE: "D000769", INGR_NAME: "케토코나졸", SERS_NAME: "항진균제" },
    { ITEM_SEQ: "201206325", ITEM_NAME: "광동클래리트로마이신건조시럽125mg/5mL", INGR_CODE: "D000373", INGR_NAME: "클래리트로마이신", SERS_NAME: "항생제" },
  ]);
  assert.equal(efcyMap.has("201802157"), false);
  assert.equal(efcyMap.has("201206325"), true);
});

test("DUR regression fixture: contraindication rules, composite filtering, clinical supplements, and quote cleanup", () => {
  for (const tc of fixture.contraindicationRuleCases) {
    const [minCode, maxCode] = tc.codeA <= tc.codeB ? [tc.codeA, tc.codeB] : [tc.codeB, tc.codeA];
    const key = `${minCode}|${maxCode}`;
    const rule = snapshot.rules.get(key);
    if (tc.shouldExist) {
      assert.ok(rule, `expected rule ${key} to exist for ${tc.label}`);
      if (tc.noWrappingQuotes) {
        assert.ok(
          !/^["'“”‘’]|["'“”‘’]$/.test(rule.reason),
          `unexpected wrapping quote in ${key}: ${JSON.stringify(rule.reason)}`,
        );
      }
    } else {
      assert.equal(rule, undefined, `expected rule ${key} to be filtered out for ${tc.label}`);
    }
  }
});

test("DUR regression fixture: search fuzzy recovery", () => {
  for (const tc of fixture.searchRecoveryCases) {
    const hit = findBestFuzzySubstringMatch(tc.query, tc.target);
    assert.equal(Boolean(hit), tc.shouldMatch, `search recovery mismatch: ${tc.query} -> ${tc.target}`);
  }
});

test("DUR regression fixture: bag OCR verification", () => {
  for (const tc of fixture.bagOcrCases) {
    const res = verifyExtractedDrugs(tc.input);
    assert.deepEqual(res.acceptedNames, tc.expectedAcceptedNames, `acceptedNames mismatch for ${tc.label}`);
    assert.equal(
      res.droppedCautionCount,
      tc.expectedDroppedCautionCount,
      `droppedCautionCount mismatch for ${tc.label}`,
    );
  }
});

test("buildStaleCleanupStatements enforces minimum row guard, strict ISO-8601, and single-D* cache mismatch purge", () => {
  assert.throws(() => buildStaleCleanupStatements("2026-12-31T02:00:00.000Z", STALE_CLEANUP_MIN_ROWS - 1));
  assert.throws(() => buildStaleCleanupStatements("not-a-timestamp", 15_944));
  assert.throws(() => buildStaleCleanupStatements("z", 15_944));
  const stmts = buildStaleCleanupStatements("2026-12-31T02:00:00.000Z", 15_944);
  assert.equal(stmts.length, 2);
  assert.equal(stmts[0], "DELETE FROM drug_dur_info WHERE updated_at < '2026-12-31T02:00:00.000Z';");
  assert.ok(stmts[1].includes("DELETE FROM drugs WHERE"));
  assert.ok(stmts[1].includes("NOT EXISTS (SELECT 1 FROM drug_dur_info d"));
  assert.ok(stmts[1].includes("d.ingr_codes = drugs.ingr_code"));
});
