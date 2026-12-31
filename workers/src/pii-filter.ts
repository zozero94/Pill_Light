const PII_PHONE_REGEX = /(?:0\d{1,2}[-.\s)]?\d{3,4}[-.\s]?\d{4}|1[568]\d{2}[-.\s]?\d{4})/;

const PII_RRN_REGEX = /\d{6}[-.\s]?(?:[1-8][\d*xX•●]{5,6}|[\d*xX•●]{7})/;

const PII_BIRTHDATE_6_REGEX = /(?:^|\D)\d{6}(?:\D|$)/;

const PII_LONG_DIGITS_REGEX = /\d{8,}/;

const PII_DATE_REGEX = /\d{2,4}[./-]\d{1,2}[./-]\d{1,2}/;

const PII_EMAIL_REGEX = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+/;

const PII_FACILITY_REGEX =
  /(병원|의원|약국|클리닉|한의원|치과|내과|외과|소아과|이비인후과|피부과|안과|정형외과|산부인과|정신건강의학과|신경과|비뇨의학과|재활의학과|가정의학과|보건소|의료원|메디컬|조제|약사)/;

const PII_HONORIFIC_REGEX = /(님$|귀하$|\d+\s*세|\([남여][^)]*\)|환자\s*명?|성명)/;

const PII_ADDRESS_REGEX =
  /([가-힣]+(?:특별시|광역시|자치시|도)\s+[가-힣]+(?:시|군|구)|[가-힣]+(?:로|길)\s*\d+(?:-\d+)?|\d{1,4}동\s*\d{1,4}호)/;

const SHORT_HANGUL_NAME_REGEX = /^[가-힣]{2,4}$/;

const UNAMBIGUOUS_MULTI_CHAR_FORM_SUFFIX_REGEX =
  /(서방정|장용정|필름코팅정|츄어블정|구강붕해정|당의정|발포정|설하정|캡슐|캅셀|시럽|현탁액|점안액|점비액|내복액|과립|세립|산제|연고|크림|로션|패취|패치|좌제|좌약|가글|겔)$/;

/**
 * Single source of truth for blocking likely PII (names, RRNs, phones, addresses, emails)
 * and non-drug facility/pharmacist text from D1 telemetry & HMAC correction tokens.
 */
export function isLikelyPiiOrNonDrugName(rawName: string): boolean {
  const normalized = rawName.normalize("NFC").trim();
  if (!normalized) return true;
  if (
    PII_PHONE_REGEX.test(normalized) ||
    PII_RRN_REGEX.test(normalized) ||
    PII_BIRTHDATE_6_REGEX.test(normalized) ||
    PII_LONG_DIGITS_REGEX.test(normalized) ||
    PII_DATE_REGEX.test(normalized) ||
    PII_EMAIL_REGEX.test(normalized) ||
    PII_FACILITY_REGEX.test(normalized) ||
    PII_HONORIFIC_REGEX.test(normalized) ||
    PII_ADDRESS_REGEX.test(normalized)
  ) {
    return true;
  }
  const compact = normalized.replace(/\s+/g, "");
  if (
    SHORT_HANGUL_NAME_REGEX.test(compact) &&
    !UNAMBIGUOUS_MULTI_CHAR_FORM_SUFFIX_REGEX.test(compact)
  ) {
    return true;
  }
  return false;
}
