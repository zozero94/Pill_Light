# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 최신 커밋 해시는 세션 시작 훅의 git log에 위임한다. -->

- **기준일:** 2026-12-31
- **현재 단계:** 11개 에이전트 `/code-review` 근본 원인 일괄 수정 커밋 완료 + 원격 D1 `drug_master_fts`(31,835건) 적재·`pill-light-edge` `v4` 배포(`072896e9-0b03-4530-98e6-31ea117001c0`)·라이브 API 검증 완료 → **실기기 재설치 검증 및 스토어 등록·제출 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 실기기 재설치 및 검증 (`SM-S931N`, `SM-S911N`) — Room `v7→v8` 마이그레이션, 새 DUR 토스트·배너 UI, 검색·따로 등록 경고, 알람 발화, 잠금화면 인증 열람, 재부팅 복구, 릴리즈 Crashlytics 확인
- [ ] 라이브 관찰 2건 선택 점검 — `뷁뷂뷃` 0건 검색 시 MFDS 응답 지연(~5.4s)으로 네거티브 캐시 미적용, `프리아정` 검색 시 정확 부분일치 3건(`프리아제정`·`프리아틸정`·`타프리아정`)만 반환되고 오타 `프리야정` 미포함
- [ ] 공용 Google Drive 폴더 생성 및 약봉투 사진 업로드 (OCR + 조합별 DUR 자동 검증용; 케이스는 `workers/test/fixtures/dur-regressions.json`에 추가)
- [ ] 스토어 등록 문구·이미지 에셋 준비 (UI 최종 확정 후: 설명·출시 노트·키워드·심사 메모, 512×512 아이콘, 1024×500 그래픽 이미지, 실기기 스크린샷)
- [ ] Google Play Console 등록 및 `app-release.aab` 업로드 — 개인정보처리방침 URL(`https://zozero94.github.io/Pill_Light/privacy`), 데이터 보안(`1.0.0` 무광고·광고 ID 미사용), 콘텐츠 등급 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] App Store Connect 등록 및 Xcode `Archive` 업로드 — 개인정보처리방침·지원 URL(`https://zozero94.github.io/Pill_Light/`), 앱 개인정보 보호 4개 항목 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))

## 최근 완료 (최대 8건)

- `83b3c92` 홈·내 약봉투·약 검색 DUR 즉시 경고 UI 및 접근성 개선
- `03172a0` Room `v7→v8` 마이그레이션·DUR 규칙 스코프 교체 및 `enrich` 폴백 보호
- `95a157c` Domain DUR 판정 단일화·성분 정규화 보강 및 초성 검색 우선순위 개선
- `0b32d32` Workers DUR 정제·FTS5 검색·캐시 가드 개선 및 회귀 테스트 구축 (`drug_master_fts` 31,835행·`v4` 배포 `072896e9-0b03-4530-98e6-31ea117001c0` 완료)
- `434522c` `AGENTS.md`와 `PROGRESS.md`에서 `SM-S911N` 기기 설치 제한 규칙 제거
- `a2efe0e` 복용일정 무제한 반복 추가 및 롤링 자동 리필·혼합 병합 카드·접근성 개선
- `f74110e` 약봉투 개별 약 삭제·복용 중 영구 삭제 기능 추가 및 미사용 `CardQuickAction` 정리
- `f1bf0fb` 약 검색 빈 화면 직접 추가 바텀시트 구현 및 공용 바텀시트 인셋·포커스 정리

## 보류 · 운영 결정

- **1.0.0 무광고 출시 (1.0.1 AdMob 일괄 도입):** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob·`AD_ID` 제거. 승인 후 1.0.1에서 네이티브 배너 일괄 도입 ([ARCHITECTURE.md](./ARCHITECTURE.md))
- **1차 출시 강제 업데이트 제외:** Apple Guideline 5.6 리젝 방지를 위해 1.1+에서 스토어 공식 API로 대비
- **강화 알람 B안 도입 보류 (A안 유지):** `USE_FULL_SCREEN_INTENT` 유지
- **1.1 업데이트 예정:** 다국어 확장 및 Play Integrity / App Attest 도입
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종 ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
