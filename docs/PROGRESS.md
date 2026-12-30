# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 오래된 완료 항목은 git log에 위임한다. -->

- **기준일:** 2026-12-30
- **최신 커밋:** `ffb062b` (이어서 패키지명·번들 ID `zero.pilllight` 전환 커밋)
- **현재 단계:** 실제 OS 알람 + 디버그 화면 + 3D 캡슐 브랜딩 + 설정 1뎁스 분리 + 회차 통일 완료 → **실기기 확인 및 출시 전 점검 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 개인정보처리방침 URL 작성·게시(OCR 미매칭·교정 문자열 90일 D1 처리 명시) 및 앱 설정/스토어 등록 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] `./gradlew :app:assembleRelease` R8 릴리즈 빌드·서명 키스토어 및 ProGuard 규칙 검증 (Room `SQLiteException`, ML Kit 스캐너)
- [ ] AdMob 실 광고 단위 ID 노출 및 카메라·DUR 결과·전면 알람 무광고 최종 확인
- [ ] Google Play Console 데이터 보안(Data Safety) & App Store Connect 앱 개인정보 항목 제출
- [ ] Android `allowBackup=false`, iOS `NSURLIsExcludedFromBackupKey`, 릴리즈 Crashlytics 활성화 최종 확인
- [ ] `SM-S931N` 실기기 최종 검증 — 디버그 화면에서 알람 즉시/5초 뒤 발화·잠금화면 인증 열람·더미 데이터·DUR 프리뷰·재부팅 복구 확인 (iOS 실기기 테스트 포함)

## 최근 완료 (최대 8건)

- (이번 커밋) Android 패키지명·iOS 번들 ID를 `zero.friends.pilllight`에서 `zero.pilllight`로 통일 및 Firebase(`pill-light-app`·`gostopcalculator`) 구 앱 정리·설정 파일 교체
- `ffb062b` `.gitignore`에 Kotlin Gradle 캐시(`.kotlin/`) 제외 추가
- `0c03cea` 스플래시 Lottie 리소스 갱신 및 진행 현황 문서 최신화
- `3c8c80a` 홈 오늘 카드 회차 표기 통일(`N/M포`) 및 설정 화면 1뎁스 카테고리 분리(루트 4메뉴, `SettingsSection`, Maestro 플로우 갱신)
- `e8d1c74` 일정 수정 시 기존 복용 횟수 차감 및 회차·분모 통일(`365→366` 방지)
- `ef53964` 스플래시 Lottie에서 사각 바탕을 제거하고 알약 단독 신호등 연출로 개선
- `2cbc23c` 3D 반투명 캡슐 디자인으로 Android·iOS 앱 아이콘, 투명 배경 가로형 상단바 엠블럼, 알람 화면 펄스 아이콘, 스플래시 Lottie 및 Compottie 파싱 테스트 교체
- `f36a3c1` 디버그 빌드 전용 개발자 디버그 화면(`:feature:debug`) 구현 — 설정 하단 진입(`BuildConfig.DEBUG` / `#if DEBUG`), 알람 즉시·5초 뒤 발화/모드 오버라이드/전면·잠금 숨김 프리뷰/사운드 4종/OS 예약 조회, 더미 데이터 3종 주입·초기화, DUR 5시나리오·스플래시·온보딩 프리뷰, 권한·AdMob ID·DB·Crashlytics 점검 및 단위 테스트 추가

## 보류 · 운영 결정

- **강화 알람 B안 도입 보류 (A안 유지):** Android `SYSTEM_ALERT_WINDOW`(다른 앱 위에 표시)는 내비게이션·결제 등 사용 중 화면을 덮는 UX 방해 및 스토어 심사 부담이 커 도입 보류. 잠금화면·화면 꺼짐 시 자동 전면 표시 + 사용 중 헤드업 알림을 제공하는 현재 A안(`USE_FULL_SCREEN_INTENT`) 유지
- **1.1 업데이트 예정 (다국어 지원):** 한·영·일·중(간체) 기본 + 국내 체류외국인 비율 상위 베트남어·태국어(선택: 러시아어) 확장 — UI·알림 리소스 분리(`composeResources/values*/strings.xml`, Android/iOS 네이티브), 도메인 한글 조건 분기(`식후 30분`·`필요시 복용`·`영양제`) 타입화, 스캔 결과(효능·DUR 사유) 서버 번역 포함
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종(임부금기·노인주의·용량주의·투여기간주의, 사용자 프로필 도입 시점) ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
- **실기기 설치 제한:** `SM-S911N` 설치 금지, `SM-S931N` 시리얼 지정 설치만 사용
- **교훈 문서 이관:** Memory MCP `Project-PillLight` 41건을 `docs/lessons/` 4개 파일(`workers.md`, `data-room.md`, `ui-compose.md`, `platform.md`)로 이관 완료
