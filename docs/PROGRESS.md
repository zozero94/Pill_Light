# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 최신 커밋 해시는 세션 시작 훅의 git log에 위임한다. -->

- **기준일:** 2027-01-01
- **현재 단계:** **1.0.0 양대 스토어 심사 제출 완료 · Workers 운영 중** — App Store Connect(`1.0.0 Build 4`) 심사 대기, Google Play(`1.0.0`) 검토 중, Cloudflare Workers `8b7fd788` 배포 완료

## 다음 할 일

- [ ] App Store Connect (`6854552480`) — `1.0.0 (4)` 심사 결과 추적 및 승인 시 수동 출시
- [ ] Google Play Console (`4974358293039592167`) — 프로덕션 검토 결과 추적 및 출시 확인
- [ ] 라이브 관찰 2건 선택 점검 — `뷁뷂뷃` 0건 검색 시 MFDS 응답 지연(~5.4s)으로 네거티브 캐시 미적용, `프리아정` 검색 시 정확 부분일치 3건만 반환되고 오타 `프리야정` 미포함
- [ ] 공용 Google Drive 폴더 생성 및 약봉투 사진 업로드 (OCR + 조합별 DUR 자동 검증용; 케이스는 `workers/test/fixtures/dur-regressions.json`에 추가)

## 최근 완료 (최대 8건)

- Workers 2차 정밀 재판독 1순위 `gemini-helium`(`thinking_level: "minimal"`) 승격·배포 (`8b7fd788`, 테스트 103/103 통과)
- `894df78` iOS 왼쪽 가장자리 스와이프 뒤로가기 구현·리뷰 12건 반영 및 1.0.0 제출 준비
- `cf9ce75` 코드 리뷰 9건 반영: 채널 검사·SSOT·권한 복구·토스트 지연·다이얼로그 UX 보강
- `c1517cd` Android·iOS 약 등록·알람 ON·설정 알림 권한 요청 동선 보강 및 재동기화 추가
- `5dedf81` 알림 권한 꺼짐 상태에서 알람 FGS 시작 크래시 방어 및 교훈 기록
- `2e46ed6` Room DB 버전 1 초기화·구 마이그레이션 및 fallbackToDestructiveMigration 제거
- `fb9f5f2` 임시 시안 유입 금지 규칙 및 세션 시작 저장소 위생 감지 추가
- `e06838a` 미사용 초기 시안·구버전 로띠 산출물 제거 및 문서 링크 정리

## 보류 · 운영 결정

- **Room `v1` 클린 출시 (`fallbackToDestructiveMigration` 제거):** 출시 전 개발 마이그레이션(`v3~v8`)과 destructive fallback을 제거하고 `version = 1`로 초기화. `1.0.0` 이후 스키마 변경 시 반드시 명시적 `Migration`을 작성
- **1.0.0 무광고 출시 (1.0.1 AdMob 일괄 도입):** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob·`AD_ID` 제거. 승인 후 1.0.1에서 네이티브 배너 일괄 도입 ([ARCHITECTURE.md](./ARCHITECTURE.md))
- **1차 출시 강제 업데이트 제외:** Apple Guideline 5.6 리젝 방지를 위해 1.1+에서 스토어 공식 API로 대비
- **강화 알람 B안 도입 보류 (A안 유지):** `USE_FULL_SCREEN_INTENT` 유지
- **1.1.0 업데이트 예정 (백로그):**
  - iOS 26+ `AlarmKit` 분기 도입 — `@available(iOS 26.0, *)`로 iOS 26 이상 기기에서 무음·집중 모드 우회 및 잠금화면 전체 화면 복약 알람 지원, iOS 26 미만은 기존 `UNUserNotificationCenter` 유지
  - 다국어 확장 및 Play Integrity / App Attest 도입
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종 ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
