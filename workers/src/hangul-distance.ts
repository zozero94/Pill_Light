const HANGUL_CHOSEONG = [
  "ㄱ", "ㄲ", "ㄴ", "ㄷ", "ㄸ", "ㄹ", "ㅁ", "ㅂ", "ㅃ", "ㅅ",
  "ㅆ", "ㅇ", "ㅈ", "ㅉ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
];

const HANGUL_JUNGSEONG = [
  "ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅘ", "ㅙ",
  "ㅚ", "ㅛ", "ㅜ", "ㅝ", "ㅞ", "ㅟ", "ㅠ", "ㅡ", "ㅢ", "ㅣ",
];

const HANGUL_JONGSEONG = [
  "", "ㄱ", "ㄲ", "ㄳ", "ㄴ", "ㄵ", "ㄶ", "ㄷ", "ㄹ", "ㄺ", "ㄻ", "ㄼ", "ㄽ", "ㄾ",
  "ㄿ", "ㅀ", "ㅁ", "ㅂ", "ㅄ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
];

export function compactHangulAlnum(text: string): string {
  return text.normalize("NFC").replace(/[^가-힣a-zA-Z0-9]/g, "").toUpperCase();
}

export function extractChoseong(text: string): string {
  let out = "";
  for (const ch of text) {
    const code = ch.charCodeAt(0);
    if (code >= 0xac00 && code <= 0xd7a3) {
      const idx = Math.floor((code - 0xac00) / 588);
      out += HANGUL_CHOSEONG[idx] ?? ch;
    } else {
      out += ch;
    }
  }
  return out;
}

export function extractHangulJungseongSkeleton(stem: string): string {
  let out = "";
  for (const ch of stem) {
    const code = ch.charCodeAt(0);
    if (code >= 0xac00 && code <= 0xd7a3) {
      const offset = code - 0xac00;
      const jung = Math.floor((offset % 588) / 28);
      const rawVowel = HANGUL_JUNGSEONG[jung] ?? "";
      out += rawVowel === "ㅐ" ? "ㅔ" : rawVowel === "ㅒ" ? "ㅖ" : rawVowel;
    } else if (/[a-zA-Z0-9]/.test(ch)) {
      out += ch.toUpperCase();
    }
  }
  return out;
}

export function prefixRangeBounds(rawPrefix: string): { lower: string; upper: string } | null {
  const clean = rawPrefix.normalize("NFC").trim();
  if (!clean) return null;
  const chars = Array.from(clean);
  const lastIdx = chars.length - 1;
  const lastCp = chars[lastIdx]?.codePointAt(0);
  if (lastCp === undefined || lastCp >= 0x10ffff || (lastCp >= 0xd7ff && lastCp <= 0xdfff)) {
    return null;
  }
  chars[lastIdx] = String.fromCodePoint(lastCp + 1);
  return { lower: clean, upper: chars.join("") };
}

export function decomposeHangulJamo(text: string): string {
  let out = "";
  for (const ch of text) {
    const code = ch.charCodeAt(0);
    if (code >= 0xac00 && code <= 0xd7a3) {
      const offset = code - 0xac00;
      const cho = Math.floor(offset / 588);
      const jung = Math.floor((offset % 588) / 28);
      const jong = offset % 28;
      out += HANGUL_CHOSEONG[cho] ?? "";
      out += HANGUL_JUNGSEONG[jung] ?? "";
      out += HANGUL_JONGSEONG[jong] ?? "";
    } else {
      out += ch;
    }
  }
  return out;
}

const VISUAL_JAMO_PAIRS_045: ReadonlySet<string> = new Set([
  "ㅍ|ㅋ", "ㅋ|ㅍ",
  "ㄹ|ㅌ", "ㅌ|ㄹ",
  "ㄹ|ㅍ", "ㅍ|ㄹ",
  "ㅁ|ㅂ", "ㅂ|ㅁ",
  "ㅂ|ㅍ", "ㅍ|ㅂ",
  "ㅅ|ㅈ", "ㅈ|ㅅ",
  "ㅈ|ㅊ", "ㅊ|ㅈ",
  "ㄱ|ㅋ", "ㅋ|ㄱ",
  "ㄷ|ㅌ", "ㅌ|ㄷ",
  "ㅇ|ㅎ", "ㅎ|ㅇ",
  "ㄴ|ㄹ", "ㄹ|ㄴ",
]);

const VISUAL_JAMO_PAIRS_055: ReadonlySet<string> = new Set([
  "ㅏ|ㅣ", "ㅣ|ㅏ",
  "ㅓ|ㅣ", "ㅣ|ㅓ",
  "ㅗ|ㅜ", "ㅜ|ㅗ",
  "ㅐ|ㅔ", "ㅔ|ㅐ",
  "ㅒ|ㅖ", "ㅖ|ㅒ",
  "ㅕ|ㅓ", "ㅓ|ㅕ",
  "ㅑ|ㅏ", "ㅏ|ㅑ",
  "ㅡ|ㅜ", "ㅜ|ㅡ",
  "ㅡ|ㅗ", "ㅗ|ㅡ",
  "ㅡ|ㅠ", "ㅠ|ㅡ",
  "ㅡ|ㅛ", "ㅛ|ㅡ",
  "ㅜ|ㅠ", "ㅠ|ㅜ",
  "ㅗ|ㅛ", "ㅛ|ㅗ",
  "ㅁ|ㅇ", "ㅇ|ㅁ",
  "ㄱ|ㄴ", "ㄴ|ㄱ",
]);

function visualJamoSubCost(a: string, b: string): number {
  if (a === b) return 0;
  const key = `${a}|${b}`;
  if (VISUAL_JAMO_PAIRS_045.has(key)) return 0.45;
  if (VISUAL_JAMO_PAIRS_055.has(key)) return 0.55;
  return 1.0;
}

export interface VisualJamoDistance {
  visualCost: number;
  rawJamoDist: number;
  syllableDist: number;
}

export function computeVisualJamoDistance(
  aStem: string,
  bStem: string,
  precomputedAJamo?: string[],
  precomputedSylDist?: number,
): VisualJamoDistance {
  const aJamo = precomputedAJamo ?? Array.from(decomposeHangulJamo(aStem));
  const bJamo = Array.from(decomposeHangulJamo(bStem));
  const m = aJamo.length;
  const n = bJamo.length;

  let prev = Array.from({ length: n + 1 }, (_, j) => j);
  let prevRaw = Array.from({ length: n + 1 }, (_, j) => j);
  for (let i = 1; i <= m; i += 1) {
    const curr = new Array<number>(n + 1);
    const currRaw = new Array<number>(n + 1);
    curr[0] = i;
    currRaw[0] = i;
    const ai = aJamo[i - 1];
    for (let j = 1; j <= n; j += 1) {
      const bj = bJamo[j - 1];
      const subCost = visualJamoSubCost(ai, bj);
      const rawSubCost = ai === bj ? 0 : 1;
      curr[j] = Math.min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + subCost);
      currRaw[j] = Math.min(prevRaw[j] + 1, currRaw[j - 1] + 1, prevRaw[j - 1] + rawSubCost);
    }
    prev = curr;
    prevRaw = currRaw;
  }

  return {
    visualCost: Math.round(prev[n] * 1000) / 1000,
    rawJamoDist: prevRaw[n],
    syllableDist: precomputedSylDist ?? editDistance(aStem, bStem),
  };
}

export function editDistance(a: string, b: string): number {
  const m = a.length;
  const n = b.length;
  if (m === 0) return n;
  if (n === 0) return m;
  let prev = Array.from({ length: n + 1 }, (_, i) => i);
  for (let i = 1; i <= m; i += 1) {
    const curr = new Array<number>(n + 1);
    curr[0] = i;
    for (let j = 1; j <= n; j += 1) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      curr[j] = Math.min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost);
    }
    prev = curr;
  }
  return prev[n];
}
