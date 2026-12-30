# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 오래된 완료 항목은 git log에 위임한다. -->

- **기준일:** 2026-12-30
- **최신 커밋:** `6f2905c` (개인정보처리방침 GitHub Pages 게시 완료 반영)
- **현재 단계:** 실제 OS 알람 + 디버그 화면 + 3D 캡슐 브랜딩 + Workers 커스텀 도메인·WAF·엣지 캐시·HMAC 교정 토큰 완료 → **실기기 확인 및 출시 전 점검 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 양 스토어(Google Play Console · App Store Connect)에 개인정보처리방침 URL(`https://zozero94.github.io/Pill_Light/privacy`) 및 지원 URL 등록 (GitHub Pages 게시 완료, [STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] Google Play Console 데이터 보안(Data Safety) & App Store Connect 앱 개인정보 항목 제출 (1.0.0 무광고 기준 4개 항목)
- [ ] Android `allowBackup=false`, iOS `NSURLIsExcludedFromBackupKey`, 릴리즈 Crashlytics 활성화(Android/iOS 코드 반영 완료) 실기기 최종 확인
- [ ] `SM-S931N` 실기기 최종 검증 — 디버그 화면에서 알람 즉시/5초 뒤 발화·잠금화면 인증 열람·더미 데이터·DUR 프리뷰·재부팅 복구 확인 (iOS 실기기 테스트 포함)

## 최근 완료 (최대 8건)

- (이번 작업) iOS 서명 팀(`3AD2DKQPF7`), `Info.plist`(`ITSAppUsesNonExemptEncryption=false`, `FirebaseAutomaticScreenReportingEnabled=false`), Firebase iOS SDK `13.3.0`(`FirebaseCore`·`FirebaseAnalytics`·`FirebaseCrashlytics`) SPM, `IosFirebaseAnalyticsTracker` 브리지 및 Release 전용 Crashlytics dSYM 업로드 스크립트 연동
- `2dc5dff` `1.0.0` 첫 출시 Android·iOS 완전 무광고 전환 — Android AdMob 코드·SDK·`AD_ID`(`tools:node="remove"`)·ProGuard 규칙 제거, iOS `GADApplicationIdentifier`·`AdvertisingData` 제거, 디버그/설정 문구·`privacy.md`·스토어 체크리스트 동기화 (1.0.1 재도입 ID는 `ARCHITECTURE.md`, Android 구현은 커밋 `e5828a3` 보관)
- `e5828a3` Android·iOS 상단 스크롤 Edge-to-Edge 대응(`YakCollapsingTopBarContainer` 풀블리드·`showTopBar`·`onSizeChanged`·고스트 클릭 차단·비유한 가드, `yakTopSystemBarInsets()` 통일), iOS `overrideUserInterfaceStyle`·`StatusBarHostViewController` 상태바 연동 분리, 내 약봉투 드래그 상단 인셋 보정 및 단위 테스트 추가
- `6f2905c` 개인정보처리방침 GitHub Pages 파일(`privacy.md` 한/영 전문, `_config.yml`, `README.md` 지원 안내) 작성 및 `PillLightApp.DEFAULT_PRIVACY_POLICY_URL` 연결 완료
- `b13edd4` Android 릴리즈 업로드 키스토어(`pilllight-upload.jks`) 생성·`keystore.properties` 서명 연동·환경변수 폴백 추가, R8 서명 APK/AAB 빌드·서명 검증 및 Google Drive(`보안/PillLight-Keystore`) 백업 완료 (Apple Guideline 5.6 리젝 방지를 위해 1차 출시에서 강제 업데이트 제외 기록)
- `a14d6de` 보안·과금 최적화 및 근본 리팩터링: `workers/` 모듈 분리(`edge-cache.ts`, `correction-token.ts`), `preview_urls: false`, `/v1/*` 본문 파싱 전 단일 인증 게이트, 동일 origin `__edge_cache/v1` + 클라이언트 `private, no-store` + D1/HTFS 실패 미캐시, 흐린 약봉투 Pass 2 복구 프롬프트 분리, `isLikelyPiiOrNonDrugName` 강화(`verifier.ts` SSOT), `correctionToken` `deviceIdHash` 바인딩 + D1 정식 품목 검증 + KMP `:data` 내부 은닉, `InstallDeviceId` CSPRNG·락 검증, WAF 429 vs 일일 쿼터 429 분리, 개인정보 고지(자동·수동 교정 90일, `X-Device-Id`) 최신화, Cloudflare WAF 단일 헤더 규칙 강화
- `222b3ef` 미사용 `ic_launcher_background` 색상 리소스 제거
- `5d3645b` 설정·체크 2D 아이콘 개선, 태그 리플 수정 및 홈 오늘 포커스·복용 문구 통일

## 보류 · 운영 결정

- **1.0.0 무광고 출시 (1.0.1 AdMob 일괄 도입):** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob·`AD_ID` 제거. 스토어 승인 후 1.0.1에서 양 플랫폼 네이티브 배너 일괄 도입 (발급 ID는 [ARCHITECTURE.md](./ARCHITECTURE.md), Android 구현은 커밋 `e5828a3` 보관)
- **1차 출시 강제 업데이트 제외 (Apple Guideline 5.6 리젝 방지):** 첫 출시에 Firebase Remote Config + 전면 차단 팝업 + 외부 URL 조합을 넣으면 심사 중 기능 은폐(Guideline 5.6) 오탐 위험이 크므로 제외. 출시 후 1.1+에서 스토어 공식 API(Play In-App Updates / iTunes Lookup), Workers `426` 응답, 또는 도메인 연장으로 대비
- **강화 알람 B안 도입 보류 (A안 유지):** Android `SYSTEM_ALERT_WINDOW`(다른 앱 위에 표시)는 내비게이션·결제 등 사용 중 화면을 덮는 UX 방해 및 스토어 심사 부담이 커 도입 보류. 잠금화면·화면 꺼짐 시 자동 전면 표시 + 사용 중 헤드업 알림을 제공하는 현재 A안(`USE_FULL_SCREEN_INTENT`) 유지
- **1.1 업데이트 예정 (다국어 지원 · 앱 진위 검증):** 다국어 확장 및 Play Integrity / App Attest 도입은 성장 시점(1.1)에 진행
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종(임부금기·노인주의·용량주의·투여기간주의, 사용자 프로필 도입 시점) ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
- **실기기 설치 제한:** `SM-S911N` 설치 금지, `SM-S931N` 시리얼 지정 설치만 사용
- **교훈 문서 이관:** Memory MCP `Project-PillLight` 41건을 `docs/lessons/` 4개 파일(`workers.md`, `data-room.md`, `ui-compose.md`, `platform.md`)로 이관 완료
