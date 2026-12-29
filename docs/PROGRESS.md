# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 오래된 완료 항목은 git log에 위임한다. -->

- **기준일:** 2026-12-29
- **최신 커밋:** `7500a58` (이어서 알람 불변식 회귀 테스트·`PROGRESS.md` 커밋)
- **현재 단계:** 실제 OS 알람 + 코드리뷰 수정 + `startDayOffset` 자동 보정 + 알람 불변식 테스트/스누즈 정리 완료 → **실기기 확인 및 출시 전 점검 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 개인정보처리방침 URL 작성·게시(OCR 미매칭·교정 문자열 90일 D1 처리 명시) 및 앱 설정/스토어 등록 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] `./gradlew :app:assembleRelease` R8 릴리즈 빌드·서명 키스토어 및 ProGuard 규칙 검증 (Room `SQLiteException`, ML Kit 스캐너)
- [ ] AdMob 실 광고 단위 ID 노출 및 카메라·DUR 결과·전면 알람 무광고 최종 확인
- [ ] Google Play Console 데이터 보안(Data Safety) & App Store Connect 앱 개인정보 항목 제출
- [ ] Android `allowBackup=false`, iOS `NSURLIsExcludedFromBackupKey`, 릴리즈 Crashlytics 활성화 최종 확인
- [ ] `SM-S931N` 실기기 최종 검증 — 재부팅 복구·잠금화면 인증 열람·알림 직접 버튼·스누즈 중 홈 복용·사운드 미리듣기 (iOS 실기기 테스트 포함)

## 최근 완료 (최대 8건)

- (이번 커밋) 홈 복용 체크를 `CompleteAlarmSlotUseCase`로 단일화, `AlarmScenarioInvariantTest`(실제 Room 4시드×45스텝) 및 `HomeViewModel` 사전 복용/Undo 테스트 추가 (`toggleAlarm(false)` 시 스누즈 잔존 버그 검출)
- `7500a58` 복용 일정 수정 시 현재 시각 기준 `startDayOffset` 자동 보정·`오늘` 경과 비활성화 및 `ResyncUpcomingAlarmsUseCase` 스누즈 자동 정리 적용
- `305c93d` Android·iOS 실제 OS 알람 구현(`minSdk 29`, Room v7, `:feature:alarm-alert`, 내장 사운드 4종), `/code-review` 20건 수정 및 촬영 약봉투 미리보기 반영
- `8c949b9` Workers OCR 제형+용량 뒤 공백 성분명 분리·Gate 4 선두 토큰 폴백·Pass 2 탈락 재판독 및 subrequest 예산 방어 추가
- `566254d` 진행 현황 문서에 2차 스캔 집중 프롬프트 완료 및 OS 알람 할 일 반영
- `1fcf01d` Memory MCP 약신호등 교훈을 `docs/lessons`로 이관하고 `PROGRESS.md` 자동 로드 훅 추가
- `aef41ef` 2차 스캔 시 미매칭 약품 집중 재판독 프롬프트 추가 및 운영 D1 `ocr_corrections` 테이블 생성

## 보류 · 운영 결정

- **1.1 업데이트 예정 (강화 알람 B안):** Android `SYSTEM_ALERT_WINDOW`(다른 앱 위에 표시) 권한 추가해 휴대폰 사용 중에도 다른 앱 위로 전면 알람 액티비티 즉시 표시 (1차 출시는 A안 `USE_FULL_SCREEN_INTENT`로 심사 통과 후 확장)
- **1.1 업데이트 예정 (다국어 지원):** 한·영·일·중(간체) 기본 + 국내 체류외국인 비율 상위 베트남어·태국어(선택: 러시아어) 확장 — UI·알림 리소스 분리(`composeResources/values*/strings.xml`, Android/iOS 네이티브), 도메인 한글 조건 분기(`식후 30분`·`필요시 복용`·`영양제`) 타입화, 스캔 결과(효능·DUR 사유) 서버 번역 포함
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종(임부금기·노인주의·용량주의·투여기간주의, 사용자 프로필 도입 시점) ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
- **실기기 설치 제한:** `SM-S911N` 설치 금지, `SM-S931N` 시리얼 지정 설치만 사용
- **교훈 문서 이관:** Memory MCP `Project-PillLight` 41건을 `docs/lessons/` 4개 파일(`workers.md`, `data-room.md`, `ui-compose.md`, `platform.md`)로 이관 완료
