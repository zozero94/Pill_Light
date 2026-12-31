import assert from "node:assert/strict";
import test from "node:test";
import {
  buildMasterIndexFields,
  computeVisualJamoDistance,
  extractBracketIngredientTokens,
  extractCoreProductStem,
  extractDosageFormCategory,
  extractDosageNumbers,
  extractHangulJungseongSkeleton,
  extractIngredientLookupKeys,
  extractReleaseModifier,
  isExportOnlyDrugName,
  isLegacyBroadEfficacyGroup,
  isNonPillDosageForm,
  isSingleCharOcrTypoCandidate,
  isVerifiedDurIngredientCode,
  isVerifiedProductNameMatch,
  normalizeDrugClassLabel,
  parsePrimaryMaterialName,
  pickBestMasterTypoMatch,
  pickBestMasterTypoMatchWithMeta,
  prefixRangeBounds,
  resolveMasterTypoMatch,
  resolveRepresentativeBagDosage,
  sanitizeDrugName,
  sanitizeEfficacyGroup,
  splitDurIngredientCodes,
  stripDosageSuffix,
  stripLeadingDrugClass,
  summarizeEasyDrugEfficacy,
  verifyExtractedDrugs,
} from "../src/verifier.ts";

test("Gate 1 rejects blank or non-pharmacy-bag images", () => {
  const res = verifyExtractedDrugs({
    is_pharmacy_bag: false,
    visible_text: "",
    drugs: [
      {
        printed_name: "타이레놀정 500mg",
        evidence_line: "타이레놀정 500mg",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 3,
    total_days: 3,
    meal_relation: "식후 30분",
  });

  assert.deepEqual(res.acceptedNames, []);
  assert.equal(res.droppedUngroundedCount, 1);
});

test("Gate 2 & 3 drop caution-note mentions while allowing inline single-drug guidance", () => {
  const res = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text:
      "조제내역\n록소프로펜정 60mg 1정 1일3회 - 음주를 피하세요\n셉트린정 1정 1일2회 - 졸음 주의하세요\n주의: 타이레놀 등 타 진통제와 중복 복용 금지",
    drugs: [
      {
        printed_name: "록소프로펜정 60mg",
        evidence_line: "록소프로펜정 60mg 1정 1일3회 - 음주를 피하세요",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "셉트린정",
        evidence_line: "셉트린정 1정 1일2회 - 졸음 주의하세요",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "타이레놀",
        evidence_line: "주의: 타이레놀 등 타 진통제와 중복 복용 금지",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 3,
    total_days: 3,
    meal_relation: "식후 30분",
  });

  assert.deepEqual(res.acceptedNames, ["록소프로펜정 60mg", "셉트린정"]);
  assert.equal(res.droppedCautionCount, 1);
});

test("Gate 4 drops hallucinated brand name absent from visible_text", () => {
  const res = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: "조제내역\n셉트린정 1정\n뮤테란과립 200mg 1포",
    drugs: [
      {
        printed_name: "셉트린정",
        evidence_line: "셉트린정 1정",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "타이레놀정 500mg",
        evidence_line: "아세트아미노펜",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 3,
    total_days: 3,
    meal_relation: "식후 30분",
  });

  assert.deepEqual(res.acceptedNames, ["셉트린정"]);
  assert.equal(res.droppedUngroundedCount, 1);
});

test("MFDS parenthetical ingredient match does not overwrite generic drug with Tylenol", () => {
  assert.equal(
    isVerifiedProductNameMatch("아세트아미노펜 500mg", "타이레놀8시간이알서방정(아세트아미노펜)"),
    false,
  );
  assert.equal(
    isVerifiedProductNameMatch("타이레놀정 500mg", "타이레놀정500밀리그람(아세트아미노펜)"),
    true,
  );
  assert.equal(
    isVerifiedProductNameMatch("뮤테란과립 200mg", "뮤테란과립200밀리그램(아세틸시스테인)"),
    true,
  );
});

test("parsePrimaryMaterialName formats comma-delimited MFDS MATERIAL_NAME cleanly", () => {
  assert.equal(
    parsePrimaryMaterialName("트리메토프림,,80,밀리그램,BP,/설파메톡사졸,,400,밀리그램,KP,"),
    "트리메토프림·설파메톡사졸",
  );
  assert.equal(
    parsePrimaryMaterialName("M040443|아세트아미노펜|500|mg"),
    "아세트아미노펜",
  );
});

test("sanitizeDrugName and stripDosageSuffix clean unclosed parenthesis and ratio dosage suffixes", () => {
  assert.equal(sanitizeDrugName("트라시논정(트리암시놀론)_(4mg/1정)"), "트라시논정(트리암시놀론)");
  assert.equal(sanitizeDrugName("트라시논정(트리암시놀론)_(4mg/"), "트라시논정(트리암시놀론)");
  assert.equal(stripDosageSuffix("트라시논정(트리암시놀론)_(4mg/"), "트라시논정");
  assert.equal(stripDosageSuffix("페니라민정(클로르페니라민말레산염)_(2mg/"), "페니라민정");
  assert.equal(stripDosageSuffix("클래리시드건조시럽250mg/5mL(클래리트로마이신)"), "클래리시드건조시럽");
  assert.equal(stripDosageSuffix("뮤테란과립200밀리그램(아세틸시스테인)"), "뮤테란과립");
});

test("isNonPillDosageForm distinguishes syrups and granules from pills", () => {
  assert.equal(isNonPillDosageForm("클래리시드건조시럽250mg/5mL(클래리트로마이신)"), true);
  assert.equal(isNonPillDosageForm("움카민시럽(펠라고니움시도이데스)"), true);
  assert.equal(isNonPillDosageForm("뮤테란과립200밀리그램(아세틸시스테인)"), true);
  assert.equal(isNonPillDosageForm("트라시논정(트리암시놀론)"), false);
  assert.equal(isNonPillDosageForm("몬테리진츄정"), false);
  assert.equal(isNonPillDosageForm("셉트린정"), false);
  assert.equal(isNonPillDosageForm("아스피린프로텍트정 100mg"), false);
});

test("verifyExtractedDrugs preserves grounded bag_guidance and drops hallucinated guidance", () => {
  const result = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: [
      "조제약품 안내",
      "페니라민정 2mg - 알레르기 비염, 졸음 주의",
      "트라시논정 4mg - 염증 완화(식후 복용)",
    ].join("\n"),
    drugs: [
      {
        printed_name: "페니라민정 2mg",
        evidence_line: "페니라민정 2mg - 알레르기 비염, 졸음 주의",
        bag_guidance: "알레르기 비염, 졸음 주의",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "트라시논정 4mg",
        evidence_line: "트라시논정 4mg - 염증 완화(식후 복용)",
        bag_guidance: "혈압 강하제 (아침 공복)",
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 3,
    total_days: 3,
    meal_relation: "식후 30분",
  });

  assert.deepEqual(result.acceptedNames, ["페니라민정 2mg", "트라시논정 4mg"]);
  assert.equal(result.acceptedGuidanceByName["페니라민정 2mg"], "알레르기 비염, 졸음 주의");
  assert.equal(result.acceptedGuidanceByName["트라시논정 4mg"], undefined);
});

test("legacy broad efficacy group detection and sanitization strip broad MFDS classes only", () => {
  assert.equal(isLegacyBroadEfficacyGroup("호흡기관용약"), true);
  assert.equal(isLegacyBroadEfficacyGroup("기타의 소화기관용약"), true);
  assert.equal(isLegacyBroadEfficacyGroup("항히스타민제"), false);
  assert.equal(sanitizeEfficacyGroup("호흡기관용약"), "");
  assert.equal(sanitizeEfficacyGroup(" 기타의 호흡기관용약 "), "");
  assert.equal(sanitizeEfficacyGroup("항히스타민제"), "항히스타민제");
  assert.equal(sanitizeEfficacyGroup("영양제"), "영양제");
  assert.equal(sanitizeEfficacyGroup(null), "");
});

test("stripDosageSuffix and extractDosageNumbers handle combination and truncated dosages", () => {
  assert.equal(stripDosageSuffix("립스타플러스정10/5밀리"), "립스타플러스정");
  assert.equal(stripDosageSuffix("립스타플러스정10/5밀리그램"), "립스타플러스정");
  assert.equal(stripDosageSuffix("코자플러스정50/12.5밀리그램"), "코자플러스정");
  assert.equal(stripDosageSuffix("오메가3"), "오메가3");
  assert.equal(stripDosageSuffix("비타민C 1000"), "비타민C 1000");
  assert.deepEqual(extractDosageNumbers("립스타플러스정10/5밀리"), ["10", "5"]);
  assert.deepEqual(extractDosageNumbers("립스타플러스정10/5밀리그램"), ["10", "5"]);
  assert.deepEqual(extractDosageNumbers("코자플러스정50/12.5밀리그램"), ["50", "12.5"]);
});

test("summarizeEasyDrugEfficacy strips HTML tags and returns concise first sentence", () => {
  assert.equal(
    summarizeEasyDrugEfficacy("<p>이 약은 두통, 발열, 근육통&nbsp;완화에 사용합니다.<br/>식후에 복용하세요.</p>"),
    "이 약은 두통, 발열, 근육통 완화에 사용합니다",
  );
  assert.equal(summarizeEasyDrugEfficacy(""), "");
});

test("isVerifiedProductNameMatch enforces dosage form, release modifier, and modifier suffix", () => {
  // Salt/hydrate suffix allowed
  assert.equal(
    isVerifiedProductNameMatch("록소프로펜정 60mg", "록소프로펜나트륨정60밀리그램"),
    true,
  );
  assert.equal(
    isVerifiedProductNameMatch("립스타플러스정10/5밀리", "립스타플러스정10/5밀리그램"),
    true,
  );
  // Different dosage form blocked
  assert.equal(isVerifiedProductNameMatch("코푸정", "코푸시럽"), false);
  assert.equal(isVerifiedProductNameMatch("뮤테란캡슐 200mg", "뮤테란과립200밀리그램"), false);
  // Different brand modifier or release modifier blocked
  assert.equal(isVerifiedProductNameMatch("립스타플러스정", "립스타정"), false);
  assert.equal(isVerifiedProductNameMatch("코푸정", "코푸민정"), false);
  assert.equal(
    isVerifiedProductNameMatch("타이레놀정 500mg", "타이레놀8시간이알서방정(아세트아미노펜)"),
    false,
  );
  assert.equal(extractDosageFormCategory("로이코비에스액"), "LIQUID");
  assert.equal(extractDosageFormCategory("코푸정"), "TABLET");
  assert.equal(extractDosageFormCategory("엘도신캡슐"), "CAPSULE");
  assert.equal(extractDosageFormCategory("후시딘연고"), "TOPICAL");
  assert.equal(extractDosageFormCategory("뮤테란과립"), "GRANULE_POWDER");
});

test("isSingleCharOcrTypoCandidate accepts visually close 1-char typos and rejects ambiguous matches", () => {
  assert.equal(isSingleCharOcrTypoCandidate("페니리민정 2mg", "페니라민정 2mg"), true);
  assert.equal(isSingleCharOcrTypoCandidate("레보코나진정", "레보코니진정"), true);
  assert.equal(
    isSingleCharOcrTypoCandidate("피타스타틴정2밀리그램", "피타스틴정2밀리그램(피타바스타틴칼슘)"),
    true,
  );
  // Short names or unrelated modifications rejected
  assert.equal(isSingleCharOcrTypoCandidate("코푸정", "코민정"), false);
  assert.equal(isSingleCharOcrTypoCandidate("페니리민정 2mg", "페니라민정 4mg"), false);
  assert.equal(isSingleCharOcrTypoCandidate("페니리민정 2mg", "페니라민시럽 2mg"), false);
});

test("triple-combination and trailing bare dosage numbers match cleanly", () => {
  assert.equal(stripDosageSuffix("아몰비카에이치씨티정10"), "아몰비카에이치씨티정");
  assert.equal(stripDosageSuffix("아몰비카에이치씨티정10/40/12.5mg"), "아몰비카에이치씨티정");
  assert.equal(extractDosageFormCategory("아몰비카에이치씨티정10"), "TABLET");
  assert.equal(
    isVerifiedProductNameMatch("아몰비카에이치씨티정10", "아몰비카에이치씨티정10/40/12.5mg"),
    true,
  );
  assert.equal(stripDosageSuffix("오메가3"), "오메가3");
  assert.equal(stripDosageSuffix("비타민C 1000"), "비타민C 1000");
  assert.equal(stripDosageSuffix("비타민B12정"), "비타민B12정");
});

test("film-coated tablets, trihydrate salts, and ER/XR modifiers match properly", () => {
  assert.equal(isVerifiedProductNameMatch("록소닌정", "록소닌필름코팅정"), true);
  assert.equal(isVerifiedProductNameMatch("아목시실린정", "아목시실린삼수화물정"), true);
  assert.equal(isVerifiedProductNameMatch("클래리시드정", "클래리시드엑스엘서방정"), false);
  assert.equal(isVerifiedProductNameMatch("아세틸시스테인", "아세틸시스테인서방정"), false);
});

test("normalizeDrugClassLabel and stripLeadingDrugClass separate class chip from guidance", () => {
  assert.equal(normalizeDrugClassLabel("[02370] 정장제"), "정장제");
  assert.equal(normalizeDrugClassLabel("처방약 (약봉투 복약안내 확인)"), "");
  assert.equal(normalizeDrugClassLabel("식약처 등록 의약품"), "");
  assert.equal(
    stripLeadingDrugClass("진해거담제 평상시 충분한 수분을 섭취하세요.", "진해거담제"),
    "평상시 충분한 수분을 섭취하세요.",
  );
  assert.equal(
    stripLeadingDrugClass("정장제 · 식후에 복용하세요", "정장제"),
    "식후에 복용하세요",
  );
  assert.equal(
    stripLeadingDrugClass("충분한 물과 함께 복용하세요", "진경제"),
    "충분한 물과 함께 복용하세요",
  );
});

test("extractHangulJungseongSkeleton and buildMasterIndexFields normalize master rows", () => {
  assert.equal(extractHangulJungseongSkeleton("엘탄"), "ㅔㅏ");
  assert.equal(extractHangulJungseongSkeleton("엘란"), "ㅔㅏ");
  assert.equal(extractHangulJungseongSkeleton("클로피린"), "ㅡㅗㅣㅣ");
  assert.equal(extractHangulJungseongSkeleton("펠루비"), "ㅔㅜㅣ");
  assert.equal(extractHangulJungseongSkeleton("켈투비"), "ㅔㅜㅣ");

  const idx = buildMasterIndexFields("엘탄서방정30밀리그램(묽은이소소르비드일질산염)");
  assert.equal(idx.stem, "엘탄");
  assert.equal(idx.stemLen, 2);
  assert.equal(idx.formCat, "TABLET");
  assert.equal(idx.isEr, 1);
  assert.equal(idx.dosageKey, "30");
  assert.equal(idx.vowels, "ㅔㅏ");
});

test("pickBestMasterTypoMatch recovers real OCR misreads and blocks unsafe false positives", () => {
  const eltan = {
    itemSeq: "202301234",
    itemName: "엘탄서방정30밀리그램(묽은이소소르비드일질산염)",
    ...buildMasterIndexFields("엘탄서방정30밀리그램(묽은이소소르비드일질산염)"),
  };
  const eltan60 = {
    itemSeq: "202301235",
    itemName: "엘탄서방정60밀리그램(묽은이소소르비드일질산염)",
    ...buildMasterIndexFields("엘탄서방정60밀리그램(묽은이소소르비드일질산염)"),
  };
  const clopirin = {
    itemSeq: "201005555",
    itemName: "클로피린캡슐",
    ...buildMasterIndexFields("클로피린캡슐"),
  };
  const pelubi = {
    itemSeq: "200704314",
    itemName: "펠루비정(펠루비프로펜)",
    ...buildMasterIndexFields("펠루비정(펠루비프로펜)"),
  };
  const pitastin = {
    itemSeq: "201500999",
    itemName: "피타스틴정2밀리그램(피타바스타틴칼슘)",
    ...buildMasterIndexFields("피타스틴정2밀리그램(피타바스타틴칼슘)"),
  };
  const comin = {
    itemSeq: "200100001",
    itemName: "코민정",
    ...buildMasterIndexFields("코민정"),
  };

  assert.ok(computeVisualJamoDistance("엘란", "엘탄").visualCost < 0.5);
  assert.equal(pickBestMasterTypoMatch("엘란서방정30밀리그램", [eltan, eltan60])?.itemSeq, eltan.itemSeq);
  assert.equal(pickBestMasterTypoMatch("클로피핀캡슐", [clopirin])?.itemSeq, clopirin.itemSeq);
  assert.equal(pickBestMasterTypoMatch("켈투비정", [pelubi])?.itemSeq, pelubi.itemSeq);
  assert.equal(pickBestMasterTypoMatch("피타스타틴정2밀리그램", [pitastin])?.itemSeq, pitastin.itemSeq);

  // Safety blocks
  assert.equal(pickBestMasterTypoMatch("코푸정", [comin]), null);
  assert.equal(pickBestMasterTypoMatch("엘란서방정30밀리그램", [eltan60]), null);
  assert.equal(pickBestMasterTypoMatch("클로피핀정", [clopirin]), null);
  assert.equal(pickBestMasterTypoMatch("엘란정30밀리그램", [eltan]), null);

  // Ambiguous tie -> null (never guess between two equally close drugs)
  const tieA = { itemSeq: "1", itemName: "가나다사정", ...buildMasterIndexFields("가나다사정") };
  const tieB = { itemSeq: "2", itemName: "가나다카정", ...buildMasterIndexFields("가나다카정") };
  assert.equal(pickBestMasterTypoMatch("가나다라정", [tieA, tieB]), null);
});

test("2-char stem allows 2 visual jamo typos only when exact non-empty dosage matches", () => {
  const eltan30 = {
    itemSeq: "202301694",
    itemName: "엘탄서방정30밀리그램(묽은이소소르비드일질산염)",
    ...buildMasterIndexFields("엘탄서방정30밀리그램(묽은이소소르비드일질산염)"),
  };
  const eltan60 = {
    itemSeq: "202301088",
    itemName: "엘탄서방정60밀리그램(묽은이소소르비드일질산염)",
    ...buildMasterIndexFields("엘탄서방정60밀리그램(묽은이소소르비드일질산염)"),
  };

  const matched = pickBestMasterTypoMatchWithMeta("앨단서방정30밀리그램", [eltan30, eltan60]);
  assert.equal(matched?.candidate.itemSeq, "202301694");
  assert.equal(matched?.rawJamoDist, 2);
  assert.ok((matched?.visualCost ?? 99) <= 1.1);

  // Without dosage, with mismatched dosage, or with mismatched unit, 2-jamo drift on 2-char stem must be blocked
  assert.equal(pickBestMasterTypoMatch("앨단서방정", [eltan30, eltan60]), null);
  assert.equal(pickBestMasterTypoMatch("앨단서방정30밀리그램", [eltan60]), null);
  assert.equal(pickBestMasterTypoMatch("앨단서방정30mcg", [eltan30]), null);
});

test("non-pill regex avoids tablet substring false positives and handles % and 세립", () => {
  assert.equal(isNonPillDosageForm("베타딘가글정"), false);
  assert.equal(isNonPillDosageForm("타이레놀세립"), true);
  assert.equal(extractDosageFormCategory("프루센겔1%"), "TOPICAL");
  assert.equal(isNonPillDosageForm("프루센겔1%"), true);
  assert.equal(extractDosageFormCategory("헥사메딘가글액0.12%"), "LIQUID");
  assert.equal(extractDosageFormCategory("스트렙실트로키제"), "TABLET");
  assert.equal(extractReleaseModifier("이소트릴지속캡슐30밀리그람"), "ER");
});

test("vowel folding treats ㅐ/ㅔ and ㅒ/ㅖ equivalently", () => {
  assert.equal(extractHangulJungseongSkeleton("앨단"), extractHangulJungseongSkeleton("엘탄"));
  assert.equal(extractHangulJungseongSkeleton("앨단"), "ㅔㅏ");
  assert.equal(extractHangulJungseongSkeleton("패니라민"), extractHangulJungseongSkeleton("페니라민"));
  assert.equal(extractHangulJungseongSkeleton("패니라민"), "ㅔㅣㅏㅣ");
  assert.equal(extractHangulJungseongSkeleton("걔"), extractHangulJungseongSkeleton("계"));
});

test("expanded MFDS dosage form and 지속정 ER classification work accurately", () => {
  assert.equal(extractDosageFormCategory("키미테패취(스코폴라민)"), "TOPICAL");
  assert.equal(extractDosageFormCategory("세가톤트로키(염화세칠피리디늄)"), "TABLET");
  assert.equal(extractDosageFormCategory("오트리빈점비액"), "LIQUID");
  assert.equal(isNonPillDosageForm("키미테패취(스코폴라민)"), true);
  assert.equal(isNonPillDosageForm("오트리빈점비액"), true);
  assert.equal(isNonPillDosageForm("세가톤트로키(염화세칠피리디늄)"), false);

  const isotril = buildMasterIndexFields("이소트릴지속정30밀리그람(이소소르비드-5-모노니트레이트)");
  assert.equal(isotril.stem, "이소트릴");
  assert.equal(isotril.formCat, "TABLET");
  assert.equal(isotril.isEr, 1);
  assert.equal(isotril.dosageKey, "30");
  assert.equal(extractReleaseModifier("이소트릴지속정30밀리그람"), "ER");
  assert.equal(isNonPillDosageForm("이소트릴지속정30밀리그람"), false);
});

test("prefixRangeBounds produces tight B-tree upper bounds and handles edge cases", () => {
  assert.equal(prefixRangeBounds(""), null);
  assert.equal(prefixRangeBounds("   "), null);
  assert.deepEqual(prefixRangeBounds("타이"), { lower: "타이", upper: "타익" });
  assert.deepEqual(prefixRangeBounds("  타이  "), { lower: "타이", upper: "타익" });
  assert.deepEqual(prefixRangeBounds("ㅋㄹ"), {
    lower: "ㅋㄹ",
    upper: `ㅋ${String.fromCodePoint("ㄹ".codePointAt(0)! + 1)}`,
  });
  assert.deepEqual(prefixRangeBounds("TYL"), { lower: "TYL", upper: "TYM" });
  assert.equal(prefixRangeBounds("\uD7FF"), null);
  assert.equal(prefixRangeBounds(String.fromCodePoint(0x10ffff)), null);
});

test("exact-choseong vowel OCR recovery matches 마운자르프로필드펜주5밀 even with stale D1 index fields", () => {
  const fullName = "마운자로프리필드펜주5밀리그램/0.5밀리리터(터제파타이드)";
  assert.equal(extractCoreProductStem(fullName), "마운자로프리필드펜");
  assert.equal(extractDosageFormCategory(fullName), "LIQUID");
  assert.equal(isNonPillDosageForm(fullName), true);

  assert.equal(extractCoreProductStem("마운자르프로필드펜주5밀"), "마운자르프로필드펜");
  assert.equal(extractDosageFormCategory("마운자르프로필드펜주5밀"), "LIQUID");

  const staleTarget = {
    itemSeq: "202301984",
    itemName: fullName,
    stem: "마운자로프리필드펜주리터",
    formCat: "OTHER",
    isEr: 0,
    dosageKey: "5/0.5",
  };
  const distractors = [
    {
      itemSeq: "202301983",
      itemName: "마운자로프리필드펜주2.5밀리그램/0.5밀리리터(터제파타이드)",
      stem: "마운자로프리필드펜주리터",
      formCat: "OTHER",
      isEr: 0,
      dosageKey: "2.5/0.5",
    },
    {
      itemSeq: "202301985",
      itemName: "마운자로프리필드펜주7.5밀리그램/0.5밀리리터(터제파타이드)",
      stem: "마운자로프리필드펜주리터",
      formCat: "OTHER",
      isEr: 0,
      dosageKey: "7.5/0.5",
    },
    {
      itemSeq: "202400101",
      itemName: "마운자로퀵펜주5밀리그램/0.6밀리리터(터제파타이드)",
      ...buildMasterIndexFields("마운자로퀵펜주5밀리그램/0.6밀리리터(터제파타이드)"),
    },
  ];

  const matched = pickBestMasterTypoMatch("마운자르프로필드펜주5밀", [staleTarget, ...distractors]);
  assert.equal(matched?.itemSeq, "202301984");

  // Negative: mismatched dosage must be blocked
  assert.equal(pickBestMasterTypoMatch("마운자르프로필드펜주10밀", [staleTarget]), null);

  // Negative: mismatched form category must be blocked
  assert.equal(pickBestMasterTypoMatch("마운자르프로필드펜정5밀", [staleTarget]), null);

  // Negative: ambiguous 6+ char same-choseong pair must be blocked
  const ambigA = {
    itemSeq: "1001",
    itemName: "대한이부프로펜정",
    ...buildMasterIndexFields("대한이부프로펜정"),
  };
  const ambigB = {
    itemSeq: "1002",
    itemName: "대혼이부프로펜정",
    ...buildMasterIndexFields("대혼이부프로펜정"),
  };
  assert.equal(pickBestMasterTypoMatch("대훈이부프로펜정", [ambigA, ambigB]), null);

  // Unit compatibility: 밀리리터 must map to ml (not mg), and truncated secondary ratio units must strip cleanly
  assert.equal(
    extractCoreProductStem("마운자로프리필드펜주5밀리그램/0.5밀"),
    "마운자로프리필드펜",
  );
  assert.equal(
    extractCoreProductStem("마운자로프리필드펜주5밀리그램/0.5밀리리"),
    "마운자로프리필드펜",
  );
  assert.equal(pickBestMasterTypoMatch("마운자르프로필드펜주5mcg", [staleTarget]), null);

  const saline20 = {
    itemSeq: "200109999",
    itemName: "대한멸균생리식염수20밀리리터",
    ...buildMasterIndexFields("대한멸균생리식염수20밀리리터", "주사제"),
  };
  assert.equal(
    pickBestMasterTypoMatch("대한멸균생리식염주20ml", [{ ...saline20, itemName: "대한멸균생리식염주20밀리리터", formCat: "LIQUID" }])?.itemSeq,
    "200109999",
  );
  // Zero-typo stale D1 row recovered via choseong must report rawJamoDist === 0
  const zeroTypo = pickBestMasterTypoMatchWithMeta("마운자로프리필드펜주5밀", [staleTarget]);
  assert.equal(zeroTypo?.candidate.itemSeq, "202301984");
  assert.equal(zeroTypo?.rawJamoDist, 0);
});

test("verifyExtractedDrugs extracts per-drug daily_count/total_days and picks representative schedule", () => {
  const res = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: [
      "푸루나졸캡슐50밀리그램 3 1 12",
      "플라빅스정75밀리그램 1 1 90",
      "펠루비서방정 1 2 20",
      "뉴히알유니점안액0.15% 1 2 30",
    ].join("\n"),
    drugs: [
      {
        printed_name: "푸루나졸캡슐50밀리그램",
        evidence_line: "푸루나졸캡슐50밀리그램 3 1 12",
        daily_count: 1,
        total_days: 12,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "플라빅스정75밀리그램",
        evidence_line: "플라빅스정75밀리그램 1 1 90",
        daily_count: 1,
        total_days: 90,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "펠루비서방정",
        evidence_line: "펠루비서방정 1 2 20",
        daily_count: 2,
        total_days: 20,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "뉴히알유니점안액0.15%",
        evidence_line: "뉴히알유니점안액0.15% 1 2 30",
        daily_count: 2,
        total_days: 30,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 2,
    total_days: 30,
    meal_relation: "식후 30분",
  });

  assert.equal(res.acceptedNames.length, 4);
  assert.deepEqual(res.acceptedDosageByName["푸루나졸캡슐50밀리그램"], { dailyCount: 1, totalDays: 12 });
  assert.deepEqual(res.acceptedDosageByName["플라빅스정75밀리그램"], { dailyCount: 1, totalDays: 90 });
  assert.deepEqual(res.acceptedDosageByName["펠루비서방정"], { dailyCount: 2, totalDays: 20 });
  assert.deepEqual(res.acceptedDosageByName["뉴히알유니점안액0.15%"], { dailyCount: 2, totalDays: 30 });

  // Oral drugs beat non-pill eye drops on ties; fallback match wins among oral ties
  const rep = resolveRepresentativeBagDosage(
    [
      { dailyCount: 1, totalDays: 12, isNonPill: false },
      { dailyCount: 1, totalDays: 90, isNonPill: false },
      { dailyCount: 2, totalDays: 20, isNonPill: false },
      { dailyCount: 2, totalDays: 30, isNonPill: true },
    ],
    2,
    30,
  );
  assert.deepEqual(rep, { dailyCount: 1, totalDays: 90 });

  // Longest duration (then highest daily count) wins among oral drugs, beating frequency mode
  const longestOralRep = resolveRepresentativeBagDosage(
    [
      { dailyCount: 3, totalDays: 3, isNonPill: false },
      { dailyCount: 3, totalDays: 3, isNonPill: false },
      { dailyCount: 1, totalDays: 30, isNonPill: false },
    ],
    3,
    3,
  );
  assert.deepEqual(longestOralRep, { dailyCount: 1, totalDays: 30 });

  // When oral drugs tie on longest days, higher daily count wins
  const tieDaysRep = resolveRepresentativeBagDosage(
    [
      { dailyCount: 1, totalDays: 14, isNonPill: false },
      { dailyCount: 3, totalDays: 14, isNonPill: false },
    ],
    1,
    14,
  );
  assert.deepEqual(tieDaysRep, { dailyCount: 3, totalDays: 14 });

  // Oral cold medicine (3d) beats longer non-pill eye drop (30d)
  const oralOverEyeDropRep = resolveRepresentativeBagDosage(
    [
      { dailyCount: 3, totalDays: 3, isNonPill: false },
      { dailyCount: 3, totalDays: 3, isNonPill: false },
      { dailyCount: 2, totalDays: 30, isNonPill: true },
    ],
    2,
    30,
  );
  assert.deepEqual(oralOverEyeDropRep, { dailyCount: 3, totalDays: 3 });

  // When only non-pill drugs exist, longest duration wins among them
  const nonPillOnlyRep = resolveRepresentativeBagDosage(
    [
      { dailyCount: 1, totalDays: 7, isNonPill: true },
      { dailyCount: 2, totalDays: 30, isNonPill: true },
    ],
    1,
    7,
  );
  assert.deepEqual(nonPillOnlyRep, { dailyCount: 2, totalDays: 30 });

  // Partial oral entry prevents non-pill complete pair from overriding oral days
  const partialOralWithEyeDrop = resolveRepresentativeBagDosage(
    [
      { totalDays: 5, isNonPill: false },
      { dailyCount: 2, totalDays: 30, isNonPill: true },
    ],
    3,
    5,
  );
  assert.deepEqual(partialOralWithEyeDrop, { dailyCount: 2, totalDays: 5 });

  // Out-of-range/zero values are ignored cleanly
  const outOfRange = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: "타이레놀정500밀리그램 1정 3회 3일",
    drugs: [
      {
        printed_name: "타이레놀정500밀리그램",
        evidence_line: "타이레놀정500밀리그램 1정 3회 3일",
        daily_count: 0,
        total_days: 999,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 3,
    total_days: 3,
    meal_relation: "식후 30분",
  });
  assert.equal(outOfRange.acceptedDosageByName["타이레놀정500밀리그램"], undefined);

  // Partial single-axis entries without complete pairs use per-axis selection
  const partialAxisRep = resolveRepresentativeBagDosage(
    [
      { dailyCount: 2, isNonPill: false },
      { totalDays: 14, isNonPill: false },
    ],
    3,
    5,
  );
  assert.deepEqual(partialAxisRep, { dailyCount: 2, totalDays: 14 });

  // Unlabelled oral drugs outnumbering a single labeled eye-drop keep the bag-level fallback
  const fallbackKept = resolveRepresentativeBagDosage(
    [
      { isNonPill: false },
      { isNonPill: false },
      { isNonPill: false },
      { dailyCount: 2, totalDays: 30, isNonPill: true },
    ],
    3,
    5,
  );
  assert.deepEqual(fallbackKept, { dailyCount: 3, totalDays: 5 });

  // Prototype-key names never return Object.prototype properties
  const protoResult = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: "constructor 1정 toString 1정",
    drugs: [
      {
        printed_name: "constructor",
        evidence_line: "constructor 1정",
        bag_guidance: "",
        daily_count: 0,
        total_days: 0,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "toString",
        evidence_line: "toString 1정",
        bag_guidance: "",
        daily_count: 0,
        total_days: 0,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 3,
    total_days: 3,
    meal_relation: "식후 30분",
  });
  assert.equal(protoResult.acceptedGuidanceByName["constructor"], undefined);
  assert.equal(protoResult.acceptedDosageByName["toString"], undefined);
  assert.equal(Object.getPrototypeOf(protoResult.acceptedGuidanceByName), null);
  assert.equal(Object.getPrototypeOf(protoResult.acceptedDosageByName), null);
});

test("square-bracket ingredients, underscore unit suffixes, inhalers, and export-only filter work without regressions", () => {
  // 1) 오티렌정 vs 오티렌F정 vs 수출용 오티론정
  assert.equal(extractCoreProductStem("오티렌정[애엽이소프로판올연조엑스(20→1)]"), "오티렌");
  assert.equal(extractCoreProductStem("오티렌F정[애엽이소프로판올연조엑스(20→1)]"), "오티렌F");
  assert.equal(
    isVerifiedProductNameMatch("오티렌정", "오티렌정[애엽이소프로판올연조엑스(20→1)]"),
    true,
  );
  assert.equal(
    isVerifiedProductNameMatch("오티렌정", "오티렌F정[애엽이소프로판올연조엑스(20→1)]"),
    false,
  );
  // OCR 오독(오티론정)도 수출용 제외 후 오티렌정으로 정확히 복구
  const recovered = pickBestMasterTypoMatch("오티론정", [
    {
      itemSeq: "201206163",
      itemName: "오티렌정[애엽이소프로판올연조엑스(20→1)]",
      formCat: "TABLET",
      isEr: 0,
      dosageKey: "",
    },
    {
      itemSeq: "201504314",
      itemName: "오티렌F정[애엽이소프로판올연조엑스(20→1)]",
      formCat: "TABLET",
      isEr: 0,
      dosageKey: "",
    },
  ]);
  assert.equal(recovered?.itemSeq, "201206163");

  // 2) 시네츄라시럽_(15mL) 밑줄 단일 포장단위 제거 & 어간 일치
  assert.equal(sanitizeDrugName("시네츄라시럽_(15mL)"), "시네츄라시럽");
  assert.equal(sanitizeDrugName("렐바100엘립타_(30회)"), "렐바100엘립타");
  // 밑줄 없는 일반 괄호 용량은 그대로 유지
  assert.equal(sanitizeDrugName("삼아세트아미노펜정(0.3g)"), "삼아세트아미노펜정(0.3g)");
  assert.equal(extractCoreProductStem("시네츄라시럽_(15mL)"), "시네츄라");
  assert.equal(isVerifiedProductNameMatch("시네츄라시럽_(15mL)", "시네츄라시럽"), true);

  // 3) 대괄호 복합 항생제, 유니코드 단위, 말줄임표, 법인 접두사, 흡입기
  const augIdx = buildMasterIndexFields("아모클라건조시럽[아목시실린-클라불란산칼륨(7:1)]");
  assert.equal(augIdx.stem, "아모클라");
  const croIdx = buildMasterIndexFields("크로아난정625㎎[아목시실린수화물.클라불란산칼륨(4:1)]");
  assert.equal(croIdx.stem, "크로아난");
  assert.equal(croIdx.dosageKey, "625");
  assert.equal(extractCoreProductStem("트루셋정20/2.5/6.2.."), "트루셋");
  assert.equal(extractCoreProductStem("(주)창신의료용산소"), "창신의료용산소");
  assert.equal(isNonPillDosageForm("렐바100엘립타_(30회)"), true);
  assert.equal(isNonPillDosageForm("오티렌정[애엽이소프로판올연조엑스(20→1)]"), false);

  // 4) 수출 전용 vs 국내 시판 수출명 엄격 구분
  assert.equal(isExportOnlyDrugName("오티론정(브롬화옥틸로늄)(수출용)"), true);
  assert.equal(isExportOnlyDrugName("뮤토스정[수출명: DAEHANMUTOSE Tab.][수출용]"), true);
  assert.equal(isExportOnlyDrugName("원비디(동남아수출용)"), true);
  assert.equal(isExportOnlyDrugName("니트로주사1퍼센트-수출용"), true);
  assert.equal(isExportOnlyDrugName("하이퀸정(히드록시클로로퀸황산염)(수출\r\n용)"), true);
  assert.equal(isExportOnlyDrugName("신신티눈고(살리실산반창고)(수출명:SINSINCORNPLASTER)"), false);
  assert.equal(isExportOnlyDrugName("제놀골드플라스타(케토프로펜)(수출, 군납명:케넨서플라스타)"), false);
  assert.equal(isExportOnlyDrugName("오티렌정[애엽이소프로판올연조엑스(20→1)]"), false);

  // 5) 분모 소수점·호환 단위 비율 포장단위 제거 & 단일 괄호 용량 보존
  assert.equal(
    sanitizeDrugName("뉴히알유니점안액0.15%(히알루론산나트륨)_(0.675mg/0.45mL)"),
    "뉴히알유니점안액0.15%(히알루론산나트륨)",
  );
  assert.equal(sanitizeDrugName("벤토린네뷸2.5mg_(2.5mg/2.5mL)"), "벤토린네뷸2.5mg");
  assert.equal(sanitizeDrugName("시네츄라시럽_(15㎖)"), "시네츄라시럽");
  assert.equal(sanitizeDrugName("삼아세트아미노펜정(0.3g)"), "삼아세트아미노펜정(0.3g)");

  // 6) 복합제 DUR 성분코드 분리 및 영문·한글 염 정규화(무기염 보존)
  assert.deepEqual(splitDurIngredientCodes("D000111|D000222|MFDS_123|DUR_NONE_456|D000111"), ["D000111", "D000222"]);
  assert.equal(isVerifiedDurIngredientCode("DUR_NONE_201206163"), false);
  assert.equal(isVerifiedDurIngredientCode("D000762"), true);
  assert.deepEqual(extractIngredientLookupKeys("Amlodipine Besylate/Chlorthalidone"), {
    exact: ["amlodipinebesylate", "chlorthalidone"],
    base: ["amlodipine", "chlorthalidone"],
  });
  assert.deepEqual(extractIngredientLookupKeys("Sodium Chloride"), {
    exact: ["sodiumchloride"],
    base: ["sodiumchloride"],
  });
  assert.deepEqual(extractIngredientLookupKeys("에르도스테인·아세트아미노펜염산염"), {
    exact: ["에르도스테인", "아세트아미노펜염산염"],
    base: ["에르도스테인", "아세트아미노펜"],
  });

  // 7) 비급여/급여 접두사 및 제형 뒤 공백 성분명 정리(기존 품목 보존)
  assert.equal(sanitizeDrugName("비)판크레아정"), "판크레아정");
  assert.equal(extractCoreProductStem("비)판크레아정"), "판크레아");
  assert.equal(sanitizeDrugName("급)오티렌정"), "오티렌정");
  assert.equal(sanitizeDrugName("프레졸(비)액(탄산수소나트륨)"), "프레졸(비)액(탄산수소나트륨)");
  assert.equal(sanitizeDrugName("펠루비서방정 펠루비프로펜 45mg"), "펠루비서방정 45mg");
  assert.equal(extractCoreProductStem("펠루비서방정 펠루비프로펜 45mg"), "펠루비");
  assert.deepEqual(extractDosageNumbers("펠루비서방정 펠루비프로펜 45mg"), ["45"]);
  assert.equal(sanitizeDrugName("이모튼캡슐 아보카도소야불검화정량추출물 300mg"), "이모튼캡슐 300mg");
  assert.equal(extractCoreProductStem("이모튼캡슐 아보카도소야불검화정량추출물 300mg"), "이모튼");
  assert.equal(sanitizeDrugName("타이레놀정 이알서방정 650mg"), "타이레놀정 이알서방정 650mg");
  assert.equal(sanitizeDrugName("코자정 플러스 50/12.5mg"), "코자정 플러스 50/12.5mg");
  assert.equal(sanitizeDrugName("구강청정 가글액"), "구강청정 가글액");
  assert.equal(sanitizeDrugName("안구세정 점안액"), "안구세정 점안액");
  assert.equal(sanitizeDrugName("[100/100]판크레아정"), "판크레아정");
  assert.equal(sanitizeDrugName("글리원정 4밀리그램(글리메피리드)"), "글리원정 4밀리그램(글리메피리드)");

  // 8) (주)/(유)/(합) 법인명만 제외하고 주석산졸피뎀·유비데카레논 등 성분명 보존
  assert.deepEqual(extractBracketIngredientTokens("스틸녹스정10밀리그램(주석산졸피뎀)"), ["주석산졸피뎀"]);
  assert.deepEqual(extractBracketIngredientTokens("유비큐캡슐(유비데카레논)"), ["유비데카레논"]);
  assert.deepEqual(extractBracketIngredientTokens("타이레놀정(주)"), []);

  // 9) 염 접미사 정규식 선형 시간(ReDoS 방어) 검증
  const startMs = Date.now();
  extractIngredientLookupKeys("가".repeat(140) + "칼슘삼수화물".repeat(4));
  assert.ok(Date.now() - startMs < 50, "extractIngredientLookupKeys took too long (ReDoS regression)");
});

test("stripSpacedTrailingIngredient handles dosage after form, herbal/english ingredients, and avoids duplicate dosage", () => {
  // 제형 + 용량 뒤에 붙은 성분명 제거 및 중복 용량 방지
  assert.equal(sanitizeDrugName("위캡정10밀리그램 펙수프라잔염산염 10mg"), "위캡정10밀리그램");
  assert.equal(extractCoreProductStem("위캡정10밀리그램 펙수프라잔염산염 10mg"), "위캡");
  assert.deepEqual(extractDosageNumbers("위캡정10밀리그램 펙수프라잔염산염 10mg"), ["10"]);

  assert.equal(
    sanitizeDrugName("조인스정200밀리그램 위령선, 괄루근, 하고초30%에탄올엑스 20..."),
    "조인스정200밀리그램",
  );
  assert.equal(
    extractCoreProductStem("조인스정200밀리그램 위령선, 괄루근, 하고초30%에탄올엑스 20..."),
    "조인스",
  );
  assert.deepEqual(
    extractDosageNumbers("조인스정200밀리그램 위령선, 괄루근, 하고초30%에탄올엑스 20..."),
    ["200"],
  );

  assert.equal(
    sanitizeDrugName("조인스정200밀리그램 위염선,괄루근,하고초30%에탄올엑스 20…"),
    "조인스정200밀리그램",
  );

  // 영문 성분명 & 괄호 생약 성분명
  assert.equal(sanitizeDrugName("리피토정10밀리그램 Atorvastatin 10mg"), "리피토정10밀리그램");
  assert.equal(extractCoreProductStem("리피토정10밀리그램 Atorvastatin 10mg"), "리피토");
  assert.equal(sanitizeDrugName("오티렌정 애엽이소프로판올연조엑스(20→1) 60mg"), "오티렌정 60mg");
  assert.equal(extractCoreProductStem("오티렌정 애엽이소프로판올연조엑스(20→1) 60mg"), "오티렌");

  // 영문 제품 수식어 보호
  assert.equal(sanitizeDrugName("타이레놀정 Plus 500mg"), "타이레놀정 Plus 500mg");
  assert.equal(sanitizeDrugName("코자정 Forte 100mg"), "코자정 Forte 100mg");

  // ReDoS 방어 (선형 시간)
  const startMs = Date.now();
  sanitizeDrugName("위캡정10밀리그램 " + "가나다 ".repeat(80) + "10mg");
  assert.ok(Date.now() - startMs < 50, "stripSpacedTrailingIngredient took too long (ReDoS regression)");
});

test("verifyExtractedDrugs accepts all 4 real bag drugs even when ingredient lines are appended", () => {
  const res = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: [
      "펠루비서방정 펠루비프로펜 45mg [소염진통제] 1 2 7",
      "위캡정10밀리그램 펙수프라잔염산염 10mg [위산과다증 치료제] 1 2 7",
      "조인스정200밀리그램 위령선,괄루근,하고초30%에탄올엑스 20… [관절염 치료제] 1 2 7",
      "이모튼캡슐 아보카도소야불검화정량추출물 300mg [골관절염 치료제] 1 1 7",
    ].join("\n"),
    drugs: [
      {
        printed_name: "펠루비서방정 펠루비프로펜 45mg",
        evidence_line: "펠루비서방정 펠루비프로펜 45mg [소염진통제] 1 2 7",
        bag_guidance: "소염진통제",
        daily_count: 2,
        total_days: 7,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "위캡정10밀리그램 펙수프라잔염산염 10mg",
        evidence_line: "위캡정10밀리그램 펙수프라잔염산염 10mg [위산과다증 치료제] 1 2 7",
        bag_guidance: "위산과다증 치료제",
        daily_count: 2,
        total_days: 7,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "조인스정200밀리그램 위령선, 괄루근, 하고초30%에탄올엑스 20...",
        evidence_line: "조인스정200밀리그램 위령선,괄루근,하고초30%에탄올엑스 20… [관절염 치료제] 1 2 7",
        bag_guidance: "관절염 치료제",
        daily_count: 2,
        total_days: 7,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "이모튼캡슐 아보카도소야불검화정량추출물 300mg",
        evidence_line: "이모튼캡슐 아보카도소야불검화정량추출물 300mg [골관절염 치료제] 1 1 7",
        bag_guidance: "골관절염 치료제",
        daily_count: 1,
        total_days: 7,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 2,
    total_days: 7,
    meal_relation: "식후 30분",
  });

  assert.deepEqual(res.acceptedNames, [
    "펠루비서방정 45mg",
    "위캡정10밀리그램",
    "조인스정200밀리그램",
    "이모튼캡슐 300mg",
  ]);
  assert.equal(res.droppedUngroundedCount, 0);
  assert.equal(res.droppedCautionCount, 0);
});

test("Gate 4 falls back to leading product token when trailing noise breaks stem, without allowing hallucinations", () => {
  const res = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: "조제내역\n조인스정200밀리그램 1 2 7\n아세트아미노펜 500mg 1 3 3",
    drugs: [
      {
        printed_name: "조인스정200밀리그램 30%엑스",
        evidence_line: "조인스정200밀리그램 1 2 7",
        bag_guidance: "",
        daily_count: 2,
        total_days: 7,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "타이레놀정 500mg",
        evidence_line: "아세트아미노펜 500mg 1 3 3",
        bag_guidance: "",
        daily_count: 3,
        total_days: 3,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
    ],
    daily_count: 2,
    total_days: 7,
    meal_relation: "식후 30분",
  });

  assert.deepEqual(res.acceptedNames, ["조인스정200밀리그램"]);
  assert.equal(res.droppedUngroundedCount, 1);
  assert.deepEqual(res.acceptedDosageByName["조인스정200밀리그램"], { dailyCount: 2, totalDays: 7 });
});

test("stripSpacedTrailingIngredient separates common acid/prefix ingredients, short units, non-pill forms, and strips quantity first", () => {
  assert.equal(sanitizeDrugName("넥시움정 에스오메프라졸 20mg"), "넥시움정 20mg");
  assert.equal(sanitizeDrugName("볼타렌정 디클로페낙나트륨 25mg"), "볼타렌정 25mg");
  assert.equal(sanitizeDrugName("콩코르정 비소프롤롤푸마르산염 5mg"), "콩코르정 5mg");
  assert.equal(sanitizeDrugName("우루사정 우르소데옥시콜산 100mg"), "우루사정 100mg");
  assert.equal(sanitizeDrugName("아스피린프로텍트정 아세틸살리실산 100mg"), "아스피린프로텍트정 100mg");
  assert.equal(sanitizeDrugName("오그멘틴정625밀리그램 아목시실린 클라불란산 625mg"), "오그멘틴정625밀리그램");
  assert.equal(sanitizeDrugName("뮤테란과립 아세틸시스테인 200mg"), "뮤테란과립 200mg");
  assert.equal(sanitizeDrugName("위캡정10밀리그램 펙수프라잔염산염 10mg 1정"), "위캡정10밀리그램");
  assert.equal(sanitizeDrugName("타이레놀정500밀리그램 12정"), "타이레놀정500밀리그램 12정");
  assert.equal(sanitizeDrugName("펠루비서방정 펠루비프로펜 45밀리"), "펠루비서방정 45밀리");

  // 개행 포함 비매칭 입력에서도 선형 시간 유지
  const startMs = Date.now();
  sanitizeDrugName("가정 ".repeat(60) + "\n나정 ".repeat(60));
  assert.ok(Date.now() - startMs < 100, "sanitizeDrugName took too long on multiline input");
});

test("Gate 4 fallback rejects protected modifiers, pure form names, and preserves standalone dosage token", () => {
  const res = verifyExtractedDrugs({
    is_pharmacy_bag: true,
    visible_text: [
      "코자정 플러스 50/12.5mg",
      "타이레놀정 이알서방정 650mg",
      "구강청정 가글액",
      "서방정 안내 문구",
      "위캡정 10mg 1 2 7",
    ].join("\n"),
    drugs: [
      {
        printed_name: "코자정 플러스 50/12.5mg 로사르탄칼륨",
        evidence_line: "코자정 플러스 50/12.5mg",
        bag_guidance: "",
        daily_count: 1,
        total_days: 30,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "타이레놀정 이알서방정 650mg 아세트아미노펜",
        evidence_line: "타이레놀정 이알서방정 650mg",
        bag_guidance: "",
        daily_count: 3,
        total_days: 3,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "구강청정 가글액 벤지다민",
        evidence_line: "구강청정 가글액",
        bag_guidance: "",
        daily_count: 3,
        total_days: 5,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "서방정 주의",
        evidence_line: "서방정 안내 문구",
        bag_guidance: "",
        daily_count: 0,
        total_days: 0,
        source_section: "PRESCRIBED_LIST",
        is_uncertain: false,
      },
      {
        printed_name: "위캡정 10mg 30%엑스",
        evidence_line: "위캡정 10mg 1 2 7",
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
  });

  assert.deepEqual(res.acceptedNames, ["위캡정 10mg"]);
  assert.equal(res.droppedUngroundedCount, 4);
});

test("buildDurContraindicationSnapshot ignores ORI/MIX and multi-ingredient fields to prevent pollution", async () => {
  const { buildDurContraindicationSnapshot, matchMasterRowDurIngredients } = await import("../src/dur-sync.ts");
  const snapshot = buildDurContraindicationSnapshot(
    [
      {
        INGR_CODE: "D000147",
        INGR_KOR_NAME: "아세트아미노펜",
        INGR_ENG_NAME: "Acetaminophen",
        ORI: "이부프로펜·아세트아미노펜",
        MIX: "Ibuprofen / Acetaminophen",
        MIXTURE_INGR_CODE: "D000124",
        MIXTURE_INGR_KOR_NAME: "트라마돌",
        MIXTURE_INGR_ENG_NAME: "Tramadol",
        PROHBT_CONTENT: "세로토닌 증후군",
      },
      {
        INGR_CODE: "D000277",
        INGR_KOR_NAME: "클로미프라민",
        INGR_ENG_NAME: "Clomipramine",
        ORI: "실데나필·클로미프라민",
        MIXTURE_INGR_CODE: "D000246",
        MIXTURE_INGR_KOR_NAME: "실데나필",
        MIXTURE_INGR_ENG_NAME: "Sildenafil",
        PROHBT_CONTENT: "병용금기",
      },
      {
        INGR_CODE: "D000363",
        INGR_KOR_NAME: "이부프로펜",
        INGR_ENG_NAME: "Ibuprofen",
        MIXTURE_INGR_CODE: "D000274",
        MIXTURE_INGR_KOR_NAME: "케토롤락",
        MIXTURE_INGR_ENG_NAME: "Ketorolac",
        PROHBT_CONTENT: "위장관 출혈",
      },
    ],
    true,
  );

  const ibufen = matchMasterRowDurIngredients(
    "이부펜정400mg(이부프로펜)",
    "Ibuprofen",
    snapshot.exactDict,
    snapshot.baseDict,
    snapshot.korNameByCode,
  );
  assert.deepEqual(ibufen.codes, ["D000363"]);
  assert.deepEqual(ibufen.korNames, ["이부프로펜"]);

  const palpal = matchMasterRowDurIngredients(
    "팔팔정50밀리그램(실데나필시트르산염)",
    "Sildenafil Citrate",
    snapshot.exactDict,
    snapshot.baseDict,
    snapshot.korNameByCode,
  );
  assert.deepEqual(palpal.codes, ["D000246"]);
  assert.deepEqual(palpal.korNames, ["실데나필"]);
});

test("extractIngredientLookupKeys strips prep modifiers, hyclate salts, and reads parenthetical active ingredients", async () => {
  const { extractIngredientLookupKeys } = await import("../src/verifier.ts");
  const nitro = extractIngredientLookupKeys("Dilute Nitroglycerin (Nitroglycerin 2% In Lactose)");
  assert.ok(nitro.base.includes("nitroglycerin"));
  assert.ok(!nitro.base.includes("lactose"));

  const doxy = extractIngredientLookupKeys("Doxycycline Hyclate Hydrate");
  assert.ok(doxy.base.includes("doxycycline"));

  const ator = extractIngredientLookupKeys("Atorvastatin Calcium Trihydrate·Ezetimibe");
  assert.ok(ator.base.includes("atorvastatin"));
  assert.ok(ator.base.includes("ezetimibe"));
});

test("inferHighRiskEfficacyGroup fills NSAIDs/Statins/Acetaminophen and excludes non-pill forms", async () => {
  const { inferHighRiskEfficacyGroup } = await import("../src/verifier.ts");
  assert.equal(inferHighRiskEfficacyGroup("덱시부프로펜", "디부루펜정400밀리그램"), "비스테로이드성 소염제");
  assert.equal(inferHighRiskEfficacyGroup("Atorvastatin Calcium Trihydrate·Ezetimibe", "아토젯정10/10밀리그램"), "HMG-CoA 환원효소 저해제");
  assert.equal(inferHighRiskEfficacyGroup("아세트아미노펜", "삼남아세트아미노펜정500밀리그람"), "아닐리드계 해열진통제");
  assert.equal(inferHighRiskEfficacyGroup("케토프로펜", "케토톱플라스타"), "");
  assert.equal(inferHighRiskEfficacyGroup("이부프로펜", "어린이부루펜시럽"), "");
});

test("findBestFuzzySubstringMatch recovers 1-char typo and vowel variant inside longer drug names", async () => {
  const { findBestFuzzySubstringMatch } = await import("../src/verifier.ts");
  assert.ok(findBestFuzzySubstringMatch("니트로글레세린", "하나니트로글리세린0.6밀리그람설하정"));
  assert.ok(findBestFuzzySubstringMatch("세레길린", "마오비정(셀레길린염산염)"));
  assert.ok(findBestFuzzySubstringMatch("프리아정", "프리야정50밀리그램(실데나필시트르산염)"));
  assert.equal(findBestFuzzySubstringMatch("아세트아미노펜", "하나니트로글리세린0.6밀리그람설하정"), null);
});

test("buildDurContraindicationSnapshot retains supplemental doxycycline + isotretinoin rule even when DEL_YN is 삭제", async () => {
  const { buildDurContraindicationSnapshot } = await import("../src/dur-sync.ts");
  const snapshot = buildDurContraindicationSnapshot(
    [
      {
        INGR_CODE: "D000503",
        INGR_KOR_NAME: "독시사이클린",
        MIXTURE_INGR_CODE: "D000758",
        MIXTURE_INGR_KOR_NAME: "이소트레티노인",
        DEL_YN: "삭제",
        PROHBT_CONTENT: "두개내 고혈압",
      },
    ],
    false,
  );
  const rule = snapshot.rules.get("D000503|D000758");
  assert.ok(rule, "expected supplemental rule D000503|D000758 to be retained");
  assert.equal(rule.codeA, "D000503");
  assert.equal(rule.codeB, "D000758");
  assert.ok(rule.reason.includes("두개내 고혈압"));
});

test("horizontal vowel symmetry treats 싱글레어정 as ambiguous between 싱클레어정 and 싱귤레어정", () => {
  const singulair = {
    itemSeq: "200009063",
    itemName: "싱귤레어정10밀리그램(몬테루카스트나트륨)",
    ...buildMasterIndexFields("싱귤레어정10밀리그램(몬테루카스트나트륨)"),
    ingrName: "Montelukast Sodium",
  };
  const sinclair = {
    itemSeq: "201908064",
    itemName: "싱클레어정10밀리그램(몬테루카스트나트륨)",
    ...buildMasterIndexFields("싱클레어정10밀리그램(몬테루카스트나트륨)"),
    ingrName: "Montelukast Sodium",
  };

  assert.equal(pickBestMasterTypoMatch("싱글레어정10밀리그램", [sinclair, singulair]), null);

  const ambiguous = resolveMasterTypoMatch("싱글레어정10밀리그램", [sinclair, singulair]);
  assert.equal(ambiguous.status, "ambiguous");
  if (ambiguous.status === "ambiguous") {
    const seqs = ambiguous.candidates.map((c) => c.itemSeq).sort();
    assert.deepEqual(seqs, ["200009063", "201908064"]);
  }

  const single = resolveMasterTypoMatch("싱글레어정10밀리그램", [singulair]);
  assert.equal(single.status, "matched");
  if (single.status === "matched") {
    assert.equal(single.match.candidate.itemSeq, "200009063");
  }
});

test("bracket ingredient guard filters mismatched Hangul ingredients while allowing admin tags", () => {
  const acyclovir = {
    itemSeq: "201800308",
    itemName: "아클레어정10밀리그램(아시클로버)",
    ...buildMasterIndexFields("아클레어정10밀리그램(아시클로버)"),
    ingrName: "아시클로버",
  };
  const montelukast = {
    itemSeq: "200009063",
    itemName: "아귤레어정10밀리그램(몬테루카스트나트륨)",
    ...buildMasterIndexFields("아귤레어정10밀리그램(몬테루카스트나트륨)"),
    ingrName: "몬테루카스트나트륨",
  };

  const filtered = resolveMasterTypoMatch("아글레어정10밀리그램(몬테루카스트)", [acyclovir, montelukast]);
  assert.equal(filtered.status, "matched");
  if (filtered.status === "matched") {
    assert.equal(filtered.match.candidate.itemSeq, "200009063");
  }

  // Administrative bracket tag (비급여) and leading reimbursement prefix (전액) must not reject valid candidates
  const withAdminTag = resolveMasterTypoMatch("아글레어정10밀리그램(비급여)", [acyclovir]);
  assert.equal(withAdminTag.status, "matched");
  if (withAdminTag.status === "matched") {
    assert.equal(withAdminTag.match.candidate.itemSeq, "201800308");
  }

  const withLeadingReimbursement = resolveMasterTypoMatch("(전액)아글레어정10밀리그램", [acyclovir]);
  assert.equal(withLeadingReimbursement.status, "matched");
  if (withLeadingReimbursement.status === "matched") {
    assert.equal(withLeadingReimbursement.match.candidate.itemSeq, "201800308");
  }

  // Candidate with non-ingredient bracket (일회용) and English-only ingrName must not be falsely rejected
  const disposableCand = {
    itemSeq: "202000001",
    itemName: "아클레어정10밀리그램(일회용)",
    ...buildMasterIndexFields("아클레어정10밀리그램(일회용)"),
    ingrName: "Acyclovir",
  };
  const withDisposableCand = resolveMasterTypoMatch("아글레어정10밀리그램(아시클로버)", [disposableCand]);
  assert.equal(withDisposableCand.status, "matched");
  if (withDisposableCand.status === "matched") {
    assert.equal(withDisposableCand.match.candidate.itemSeq, "202000001");
  }

  // isSingleCharOcrTypoCandidate enforces the same bracket ingredient compatibility check
  assert.equal(
    isSingleCharOcrTypoCandidate("아글레어정10밀리그램(몬테루카스트)", "아클레어정10밀리그램(아시클로버)"),
    false,
  );
  assert.equal(
    isSingleCharOcrTypoCandidate("아글레어정10밀리그램(아시클로버)", "아클레어정10밀리그램(아시클로버)"),
    true,
  );
});
