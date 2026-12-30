# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 오래된 완료 항목은 git log에 위임한다. -->

- **기준일:** 2026-12-30
- **최신 커밋:** `a14d6de` (보안·과금 최적화 패키지 반영)
- **현재 단계:** 실제 OS 알람 + 디버그 화면 + 3D 캡슐 브랜딩 + Workers 커스텀 도메인·WAF·엣지 캐시·HMAC 교정 토큰 완료 → **실기기 확인 및 출시 전 점검 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 개인정보처리방침 URL 작성·게시(OCR 미매칭·교정 문자열 90일 D1 처리 명시) 및 앱 설정/스토어 등록 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] Firebase Remote Config 최소 버전 강제 업데이트 추가 (`zozero94.com` 만료 `2027-08-22` 전 전환 대비)
- [ ] `./gradlew :app:assembleRelease` R8 릴리즈 빌드·서명 키스토어 및 ProGuard 규칙 검증 (Room `SQLiteException`, ML Kit 스캐너)
- [ ] AdMob 실 광고 단위 ID 노출 및 카메라·DUR 결과·전면 알람 무광고 최종 확인
- [ ] Google Play Console 데이터 보안(Data Safety) & App Store Connect 앱 개인정보 항목 제출
- [ ] Android `allowBackup=false`, iOS `NSURLIsExcludedFromBackupKey`, 릴리즈 Crashlytics 활성화 최종 확인
- [ ] `SM-S931N` 실기기 최종 검증 — 디버그 화면에서 알람 즉시/5초 뒤 발화·잠금화면 인증 열람·더미 데이터·DUR 프리뷰·재부팅 복구 확인 (iOS 실기기 테스트 포함)

## 최근 완료 (최대 8건)

- (이번 작업) 보안·과금 최적화 및 근본 리팩터링: `workers/` 모듈 분리(`edge-cache.ts`, `correction-token.ts`), `preview_urls: false`, `/v1/*` 본문 파싱 전 단일 인증 게이트, 동일 origin `__edge_cache/v1` + 클라이언트 `private, no-store` + D1/HTFS 실패 미캐시, 흐린 약봉투 Pass 2 복구 프롬프트 분리, `isLikelyPiiOrNonDrugName` 강화(`verifier.ts` SSOT), `correctionToken` `deviceIdHash` 바인딩 + D1 정식 품목 검증 + KMP `:data` 내부 은닉, `InstallDeviceId` CSPRNG·락 검증, WAF 429 vs 일일 쿼터 429 분리, 개인정보 고지(자동·수동 교정 90일, `X-Device-Id`) 최신화, Cloudflare WAF 단일 헤더 규칙 강화
- `222b3ef` 미사용 `ic_launcher_background` 색상 리소스 제거
- `5d3645b` 설정·체크 2D 아이콘 개선, 태그 리플 수정 및 홈 오늘 포커스·복용 문구 통일
- `c88732d` Android 패키지명·iOS 번들 ID를 `zero.friends.pilllight`에서 `zero.pilllight`로 통일 및 Firebase(`pill-light-app`·`gostopcalculator`) 구 앱 정리·설정 파일 교체
- `ffb062b` `.gitignore`에 Kotlin Gradle 캐시(`.kotlin/`) 제외 추가
- `0c03cea` 스플래시 Lottie 리소스 갱신 및 진행 현황 문서 최신화
- `3c8c80a` 홈 오늘 카드 회차 표기 통일(`N/M포`) 및 설정 화면 1뎁스 카테고리 분리(루트 4메뉴, `SettingsSection`, Maestro 플로우 갱신)
- `e8d1c74` 일정 수정 시 기존 복용 횟수 차감 및 회차·분모 통일(`365→366` 방지)

## 보류 · 운영 결정

- **강화 알람 B안 도입 보류 (A안 유지):** Android `SYSTEM_ALERT_WINDOW`(다른 앱 위에 표시)는 내비게이션·결제 등 사용 중 화면을 덮는 UX 방해 및 스토어 심사 부담이 커 도입 보류. 잠금화면·화면 꺼짐 시 자동 전면 표시 + 사용 중 헤드업 알림을 제공하는 현재 A안(`USE_FULL_SCREEN_INTENT`) 유지
- **1.1 업데이트 예정 (다국어 지원 · 앱 진위 검증):** 다국어 확장 및 Play Integrity / App Attest 도입은 성장 시점(1.1)에 진행
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종(임부금기·노인주의·용량주의·투여기간주의, 사용자 프로필 도입 시점) ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
- **실기기 설치 제한:** `SM-S911N` 설치 금지, `SM-S931N` 시리얼 지정 설치만 사용
- **교훈 문서 이관:** Memory MCP `Project-PillLight` 41건을 `docs/lessons/` 4개 파일(`workers.md`, `data-room.md`, `ui-compose.md`, `platform.md`)로 이관 완료
