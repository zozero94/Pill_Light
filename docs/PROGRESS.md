# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 최신 커밋 해시는 세션 시작 훅의 git log에 위임한다. -->

- **기준일:** 2026-12-30
- **현재 단계:** 요청 기능 4종(회차 괄호 제거 · 없는 약 직접 추가/빈 검색 바텀시트 · 약봉투 삭제 · 복용일정 무제한 반복) 구현·리뷰·검증 완료 → **실기기 검증 및 스토어 등록·제출 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 실기기 최종 검증 (`SM-S931N` Android + `SM-F776N` + iPhone) — 무제한 일정 등록/리필/혼합 병합 카드, 약봉투 삭제, 빈 검색 직접 추가 시트, 알람 즉시/5초 발화, 잠금화면 인증 열람, 재부팅 복구, 릴리즈 Crashlytics 확인
- [ ] 스토어 등록 문구·이미지 에셋 준비 (UI 최종 확정 후: 설명·출시 노트·키워드·심사 메모, 512×512 아이콘, 1024×500 그래픽 이미지, 실기기 스크린샷)
- [ ] Google Play Console 등록 및 `app-release.aab` 업로드 — 개인정보처리방침 URL(`https://zozero94.github.io/Pill_Light/privacy`), 데이터 보안(`1.0.0` 무광고·광고 ID 미사용), 콘텐츠 등급 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] App Store Connect 등록 및 Xcode `Archive` 업로드 — 개인정보처리방침·지원 URL(`https://zozero94.github.io/Pill_Light/`), 앱 개인정보 보호 4개 항목 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))

## 최근 완료 (최대 8건)

- (이번 작업) 복용일정 무제한 반복 추가(옵션 A `무제한` 알약 스위치, `totalDoses = 0` + 90일/45일 롤링 자동 리필, `PrescriptionScheduleStats` 집계 쿼리, 전 호출부 `localHourMinute`/`refillNow` 전달, 혼합 병합 카드 보존, WCAG 대비·TalkBack 개선)
- `f74110e` 약봉투 개별 약 삭제·복용 중 영구 삭제 기능 추가 및 미사용 `CardQuickAction` 정리
- `f1bf0fb` 약 검색 빈 화면 직접 추가 바텀시트 구현 및 공용 바텀시트 인셋·포커스 정리
- `b6a3b08` 홈·월간·일정 설정 캘린더 버튼 리플을 시각적 칩 외곽선과 일치시킴
- `5e5afda` 없는 약 이름으로 직접 추가 기능 및 약 검색 하단 Edge-to-Edge 대응
- `3753bd0` 복약 캘린더 하단 스크롤 Edge-to-Edge 대응 및 진행도 문서 갱신
- `2221a73` `PROGRESS.md` 최신화 및 진행도 갱신·무광고 규칙 `AGENTS.md` 반영
- `7a803ca` iOS 서명 팀 설정 및 Firebase Analytics·Crashlytics SPM 연동

## 보류 · 운영 결정

- **1.0.0 무광고 출시 (1.0.1 AdMob 일괄 도입):** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob·`AD_ID` 제거. 승인 후 1.0.1에서 네이티브 배너 일괄 도입 ([ARCHITECTURE.md](./ARCHITECTURE.md))
- **1차 출시 강제 업데이트 제외:** Apple Guideline 5.6 리젝 방지를 위해 1.1+에서 스토어 공식 API로 대비
- **강화 알람 B안 도입 보류 (A안 유지):** `USE_FULL_SCREEN_INTENT` 유지
- **1.1 업데이트 예정:** 다국어 확장 및 Play Integrity / App Attest 도입
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종 ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
- **실기기 설치 제한:** `SM-S911N` 설치 금지, `SM-S931N`(및 요청 시 `SM-F776N`) 시리얼 지정 설치만 사용
