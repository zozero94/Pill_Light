# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 최신 커밋 해시는 세션 시작 훅의 git log에 위임한다. -->

- **기준일:** 2026-12-30
- **현재 단계:** Android 서명 AAB · iOS 서명 팀/Firebase SPM/dSYM · 양 플랫폼 1.0.0 무광고 · 개인정보처리방침 GitHub Pages 게시 완료 → **실기기 검증 및 스토어 등록·제출 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 실기기 최종 검증 (`SM-S931N` Android + iPhone) — 디버그 화면 알람 즉시/5초 발화, 잠금화면 인증 열람, 더미 데이터, DUR 프리뷰, 재부팅 복구, `allowBackup=false` · iOS 백업 제외 · 릴리즈 Crashlytics 확인
- [ ] 스토어 등록 문구·이미지 에셋 준비 (UI 최종 확정 후: 설명·출시 노트·키워드·심사 메모, 512×512 아이콘, 1024×500 그래픽 이미지, 실기기 스크린샷)
- [ ] Google Play Console 등록 및 `app-release.aab` 업로드 — 개인정보처리방침 URL(`https://zozero94.github.io/Pill_Light/privacy`), 데이터 보안(`1.0.0` 무광고·광고 ID 미사용), 콘텐츠 등급 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] App Store Connect 등록 및 Xcode `Archive` 업로드 — 개인정보처리방침·지원 URL(`https://zozero94.github.io/Pill_Light/`), 앱 개인정보 보호 4개 항목(`CrashData`, `OtherDiagnosticData`, `ProductInteraction`, `DeviceID`) 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))

## 최근 완료 (최대 8건)

- `7a803ca` iOS 서명 팀(`3AD2DKQPF7`), `Info.plist`(`ITSAppUsesNonExemptEncryption=false`, `FirebaseAutomaticScreenReportingEnabled=false`), Firebase iOS SDK `13.3.0`(`Analytics`·`Crashlytics`) SPM, `IosFirebaseAnalyticsTracker` 브리지 및 Release 전용 Crashlytics dSYM 업로드 스크립트 연동
- `e6d2141` 복용 일정 회차 라벨의 시간대 괄호 제거 및 병합 카드 하루 1번 표기 통일
- `2dc5dff` `1.0.0` 첫 출시 Android·iOS 완전 무광고 전환 — AdMob SDK·코드·`AD_ID`/`ACCESS_ADSERVICES_*`·`GADApplicationIdentifier`·`AdvertisingData` 제거, `google_analytics_adid_collection_enabled=false`, `privacy.md`·체크리스트 동기화
- `e5828a3` iOS 테마(`overrideUserInterfaceStyle`)·상태바(`StatusBarHostViewController`) 호스트 연동 정리 및 교훈 문서 갱신
- `accfa77` Android·iOS 상단 스크롤 Edge-to-Edge 대응 및 공용 상단 컷아웃 인셋 통일
- `6f2905c` 개인정보처리방침·문서 운영자명을 `zozero94`로 변경, 키스토어(`O=zozero94`) 재생성·Drive 백업 갱신 및 GitHub Pages 게시 완료 반영
- `9fa499d` 개인정보처리방침 GitHub Pages 파일(`privacy.md` 한/영 전문, `_config.yml`, `README.md` 지원 안내) 작성 및 `PillLightApp.DEFAULT_PRIVACY_POLICY_URL` 연결
- `b13edd4` Android 릴리즈 업로드 키스토어(`pilllight-upload.jks`) 생성·`keystore.properties` 서명 연동·환경변수 폴백 추가, R8 서명 APK/AAB 빌드·서명 검증 및 App Store 5.6 교훈 기록

## 보류 · 운영 결정

- **1.0.0 무광고 출시 (1.0.1 AdMob 일괄 도입):** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob·`AD_ID` 제거. 스토어 승인 후 1.0.1에서 양 플랫폼 네이티브 배너 일괄 도입 (발급 ID는 [ARCHITECTURE.md](./ARCHITECTURE.md), Android 구현은 커밋 `e5828a3` 보관)
- **1차 출시 강제 업데이트 제외 (Apple Guideline 5.6 리젝 방지):** 첫 출시에 Firebase Remote Config + 전면 차단 팝업 + 외부 URL 조합을 넣으면 심사 중 기능 은폐(Guideline 5.6) 오탐 위험이 크므로 제외. 출시 후 1.1+에서 스토어 공식 API(Play In-App Updates / iTunes Lookup), Workers `426` 응답, 또는 도메인 연장으로 대비
- **강화 알람 B안 도입 보류 (A안 유지):** Android `SYSTEM_ALERT_WINDOW`(다른 앱 위에 표시)는 내비게이션·결제 등 사용 중 화면을 덮는 UX 방해 및 스토어 심사 부담이 커 도입 보류. 잠금화면·화면 꺼짐 시 자동 전면 표시 + 사용 중 헤드업 알림을 제공하는 현재 A안(`USE_FULL_SCREEN_INTENT`) 유지
- **1.1 업데이트 예정 (다국어 지원 · 앱 진위 검증):** 다국어 확장 및 Play Integrity / App Attest 도입은 성장 시점(1.1)에 진행
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종(임부금기·노인주의·용량주의·투여기간주의, 사용자 프로필 도입 시점) ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
- **실기기 설치 제한:** `SM-S911N` 설치 금지, `SM-S931N` 시리얼 지정 설치만 사용
- **교훈 문서 이관:** Memory MCP `Project-PillLight` 41건을 `docs/lessons/` 4개 파일(`workers.md`, `data-room.md`, `ui-compose.md`, `platform.md`)로 이관 완료
