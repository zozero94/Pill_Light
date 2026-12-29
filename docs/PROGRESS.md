# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 오래된 완료 항목은 git log에 위임한다. -->

- **기준일:** 2026-12-29
- **최신 커밋:** `1fcf01d` (코드 최신: `aef41ef`)
- **현재 단계:** 1차 출시(MVP) 핵심 화면·D1 사전 적재 DUR 엔진·Room 병용금기 영구 저장·2차 스캔 집중 프롬프트 완료 → **실제 OS 알람 구현 및 출시 점검 단계**

## 다음 할 일 (출시 전 점검)

- [ ] **실제 OS 알람 구현** (Android `AlarmManager` + 재부팅/시간변경 복구 리시버 + 알림 `'먹었어요'` 액션, iOS `UNUserNotificationCenter` — 현재 `NoOpAlarmScheduler`)
- [ ] 개인정보처리방침 URL 작성·게시 및 앱 설정/스토어 등록 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] `./gradlew :app:assembleRelease` R8 릴리즈 빌드·서명 키스토어 및 ProGuard 규칙 검증 (Room `SQLiteException`, ML Kit 스캐너)
- [ ] AdMob 실 광고 단위 ID 노출 및 카메라·DUR 결과 무광고 최종 확인
- [ ] Google Play Console 데이터 보안(Data Safety) & App Store Connect 앱 개인정보 항목 제출
- [ ] Android `allowBackup=false`, iOS `NSURLIsExcludedFromBackupKey`, 릴리즈 Crashlytics 활성화 최종 확인

## 최근 완료 (최대 8건)

- `1fcf01d` Memory MCP 약신호등 교훈을 `docs/lessons`로 이관하고 `PROGRESS.md` 자동 로드 훅 추가
- `aef41ef` 2차 스캔 시 미매칭 약품 집중 재판독 프롬프트 추가 및 운영 D1 `ocr_corrections` 테이블 생성
- `c29a7e8` 코드리뷰 12건 수정 및 서버·앱 변경 감지 diff 동기화 적용
- `f7d279c` 병용금기 규칙 Room 영구 저장 및 Local·Remote DataSource 계층 분리
- `e94510f` 느린 품목 병용금기 API(`getUsjntTabooInfoList03`)와 실시간 적재 코드 제거
- `5fdd426` 비급여 접두사·공백 성분명 정리, 느린 병용금기 API 차단 및 Pass 2 중복 조회 생략
- `3f12655` 앱 DUR 검사에 복합제 다중 성분코드 대조 및 식약처 실제 금기 사유 표시 추가
- `5f8f242` D1 사전 적재 기반 DUR 즉시 조회 엔진·효능군중복 시딩 및 성분 병용금기 자동 동기화 추가

## 보류 · 운영 결정

- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종(임부금기·노인주의·용량주의·투여기간주의, 사용자 프로필 도입 시점), 강력 알람(`다른 앱 위에 표시`) ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
- **실기기 설치 제한:** `SM-S911N` 설치 금지, `SM-S931N` 시리얼 지정 설치만 사용
- **교훈 문서 이관:** Memory MCP `Project-PillLight` 41건을 `docs/lessons/` 4개 파일(`workers.md`, `data-room.md`, `ui-compose.md`, `platform.md`)로 이관 완료
