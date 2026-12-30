# 약신호등 (PillLight) 출시 전 스토어 · 개인정보 고지 체크리스트

비식별 크래시·통계 로그만 수집하고 **약 이름·성분·사진을 로그 서버로 보내지 않는 구조**이므로, 앱 실행 시 별도의 **"로그 수집 동의 팝업"은 Android·iOS 모두 불필요**하다.
(iOS 역시 맞춤형 광고 추적용 IDFA를 쓰지 않으면 ATT "추적 허용" 팝업 불필요)

대신 정식 출시 심사 전 아래 4개 항목을 반드시 완료한다.

---

## 1. 개인정보처리방침 (Privacy Policy) URL 작성 및 게시

- **게시 예정 URL (GitHub Pages):**
  - 개인정보처리방침: `https://zozero94.github.io/Pill_Light/privacy` (원본: [privacy.md](../privacy.md), 설정: [_config.yml](../_config.yml))
  - 지원 URL (App Store Connect): `https://zozero94.github.io/Pill_Light/` (원본: [README.md](../README.md))
- **반영 상태:** `privacy.md` · `_config.yml` 작성 및 앱 기본값(`DEFAULT_PRIVACY_POLICY_URL`) 연결 완료 → GitHub push 후 `Settings > Pages` 활성화(`main / root`) 및 스토어 콘솔 URL 등록만 남음
- **게시 위치:** Google Play Console 스토어 등록정보, App Store Connect 앱 정보, 앱 내 설정 화면 링크
- **필수 기재 항목:**
  1. **수집하는 비식별 정보**
     - 앱 비정상 종료 로그 및 오류 진단 정보 (`Firebase Crashlytics`)
     - 화면 이용·체류 시간 및 약봉투 분석 분류 건수·성공률 통계 (`Firebase Analytics`)
     - 비식별 설치/기기 식별자 및 광고 식별자 (`Google AdMob` 하단 배너)
  2. **민감 건강정보·약봉투 사진 비보관 원칙**
     - 촬영한 약봉투 원본 사진은 텍스트 추출을 위해 `Google LLC (Gemini API)`로 일시 전송되나, `store: false`로 처리되어 서버에 저장되지 않고 추출 직후 즉시 폐기된다.
     - 촬영 안내 화면에서 환자 이름·주민번호 등 개인정보가 보이지 않게 약품 목록만 촬영하도록 안내하고, 국외 전송·AI 처리 사실을 개인정보처리방침에 명시한다.
     - 사용자의 복약 목록·성분·알람 내역은 **기기 내부 로컬 DB(Room)에만 저장**되며, `AnalyticsSanitizer`에 의해 외부 분석·크래시 서버로 전송되지 않는다.
  3. **외부 처리 위탁 / 제3자 SDK**
     - `Google LLC` (Gemini API — 약봉투 텍스트 일시 추출 및 국외 이전, Firebase Analytics, Firebase Crashlytics, Google AdMob)
     - `Cloudflare, Inc.` (Cloudflare Workers, D1 — 식약처 공공데이터 캐시, `/v1/*` 부정 호출 방지·일일 무료 스캔 횟수 제한용 `X-Device-Id` 및 IP 해시 처리, 개인정보 필터링을 거친 미매칭·자동·수동 교정 약 이름 문자열 최대 90일 보관)

---

## 2. Google Play Console — 데이터 보안 (Data Safety) 제출

| 카테고리 | 데이터 유형 | 체크 항목 | 비고 |
|---|---|---|---|
| **앱 정보 및 성능** | 비정상 종료 로그, 진단 | 수집함 · 전송 중 암호화 · 계정 미연결 | `Firebase Crashlytics` (`scan_stage`, `last_scan_error`, `recordNonFatal`) |
| **앱 활동** | 앱 상호작용 | 수집함 · 전송 중 암호화 · 계정 미연결 | `Firebase Analytics` (`screen_view`, `bag_scan_classified`, `dur_wrong_drug_removed` 등) |
| **기기 또는 기타 ID** | 기기 또는 기타 ID | 수집함 · **공유함(AdMob 광고 목적)** · 전송 중 암호화 | `Google AdMob (AD_ID)`, `Firebase Installation ID`, `X-Device-Id` (앱 기능 / 사기 방지 및 보안) |
| **건강 및 피트니스** | 건강 정보 | **수집 안 함** | 약 이름·성분·처방 내역을 로그에 절대 넣지 않는 원칙(`AnalyticsSanitizer`) 유지 필수 |
| **사진 및 동영상** | 사진 | **수집 안 함** | 약봉투 사진은 `store: false`로 서버 미보관·즉시 폐기 유지 필수 |

---

## 3. Apple App Store Connect — 앱 개인정보 보호 & `PrivacyInfo.xcprivacy`

- **코드 반영 상태:** `iosApp/iosApp/PrivacyInfo.xcprivacy` 선언 완료 (`NSPrivacyTracking = false`)
- **App Store Connect 웹 콘솔에서 동일하게 체크할 5개 항목** (모두 `사용자와 연결되지 않음`, `추적에 사용되지 않음`):
  1. `CrashData` (비정상 종료 데이터) — 목적: 앱 기능
  2. `OtherDiagnosticData` (기타 진단 데이터) — 목적: 앱 기능
  3. `ProductInteraction` (제품 상호작용) — 목적: 분석
  4. `DeviceID` (기기 ID) — 목적: 분석 · 앱 기능 · 타사 광고
  5. `AdvertisingData` (광고 데이터) — 목적: 타사 광고
- **ATT(`AppTrackingTransparency`) 전환 조건:**
  - 현재처럼 IDFA 추적 없이 문맥/비맞춤형 광고만 쓸 때는 ATT 팝업 불필요.
  - 추후 iOS 맞춤형 광고(IDFA)를 켤 때만 `iosApp/iosApp/Info.plist`에 `NSUserTrackingUsageDescription` 추가 + ATT 권한 요청 + `PrivacyInfo.xcprivacy`의 `NSPrivacyTracking = true` 전환 필요.

---

## 4. 스토어 제출 직전 기술 점검 (Pre-Release Gate)

- [x] `./gradlew :app:assembleRelease` R8 난독화 빌드 실행 및 Room KMP `SQLiteException` ProGuard keep 규칙 확인 (서명 APK/AAB 생성 및 검증 완료)
- [x] Android `android:allowBackup="false"` (`AndroidManifest.xml`) 및 iOS `pill_light.db` `NSURLIsExcludedFromBackupKey = true` 코드 유지 확인
- [x] `AndroidAnalyticsTracker`에서 릴리즈 빌드 Crashlytics 수집 활성화(`!BuildConfig.DEBUG`) 코드 확인
- [ ] AdMob 앱 ID 및 `홈 하단 네이티브` 실 광고 단위 ID 노출 및 카메라·DUR 결과·전면 알람 화면 무광고 실기기 확인
