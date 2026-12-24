import assert from "node:assert/strict";
import test from "node:test";
import {
  isVerifiedProductNameMatch,
  parsePrimaryMaterialName,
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
