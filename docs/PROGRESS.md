# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 최신 커밋 해시는 세션 시작 훅의 git log에 위임한다. -->

- **기준일:** 2026-12-31
- **현재 단계:** Android R8 릴리즈·iOS Release·Workers 배포, 스토어 문구·이미지 에셋, 알람 FGS 크래시 방어·알림 권한 동선 보강 및 코드 리뷰 9건 수정 완료 → **실기기(`SM-S911N`·`SM-S931N`·iPhone) 최종 확인 및 스토어 제출 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 실기기 최종 확인 (`SM-S911N` 최신 릴리즈 APK, `SM-S931N` Room `v1` 실사용 DB, iPhone 물리 기기) — 스플래시 캡슐 빛반사 제거, DUR 3D 신호등·로띠 전환, 바텀시트 드래그 닫기, 일정 버튼(ON/OFF), 약 검색 로딩 로띠, `싱귤레어정` 재스캔, 권한 꺼짐·개별 채널 OFF 알람 미크래시·알림 권한 요청 동선·토스트 지연, 알람 발화·잠금화면 인증 열람·재부팅 복구 확인
- [ ] 라이브 관찰 2건 선택 점검 — `뷁뷂뷃` 0건 검색 시 MFDS 응답 지연(~5.4s)으로 네거티브 캐시 미적용, `프리아정` 검색 시 정확 부분일치 3건만 반환되고 오타 `프리야정` 미포함
- [ ] 공용 Google Drive 폴더 생성 및 약봉투 사진 업로드 (OCR + 조합별 DUR 자동 검증용; 케이스는 `workers/test/fixtures/dur-regressions.json`에 추가)
- [ ] Google Play Console 등록 및 최신 `app-release.aab` 업로드 — 개인정보처리방침 URL(`https://zozero94.github.io/Pill_Light/privacy`), 데이터 보안(`1.0.0` 무광고·광고 ID 미사용), 콘텐츠 등급, 아이콘/그래픽/스크린샷 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] App Store Connect 등록 및 Xcode `Archive` 업로드 — 개인정보처리방침·지원 URL(`https://zozero94.github.io/Pill_Light/`), 앱 개인정보 보호 4개 항목, iPhone 스크린샷 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))

## 최근 완료 (최대 8건)

- `c1517cd` Android·iOS 약 등록·알람 ON·설정 알림 권한 요청 동선 보강 및 재동기화 추가
- `5dedf81` 알림 권한 꺼짐 상태에서 알람 FGS 시작 크래시 방어 및 교훈 기록
- `2e46ed6` Room DB 버전 1 초기화·구 마이그레이션 및 fallbackToDestructiveMigration 제거
- `fb9f5f2` 임시 시안 유입 금지 규칙 및 세션 시작 저장소 위생 감지 추가
- `e06838a` 미사용 초기 시안·구버전 로띠 산출물 제거 및 문서 링크 정리
- `c0e01d9` 스플래시 캡슐 껍데기 빛반사 제거 및 진행 현황 갱신
- `f12754b` 복용 일정 설정 화면 기간·반복 섹션 분리 및 진행 현황 갱신
- `7a0136e` 주요 ViewModel·DUR 카드 책임 분리 및 상태 경합·초기화 결함 수정

## 보류 · 운영 결정

- **Room `v1` 클린 출시 (`fallbackToDestructiveMigration` 제거):** 출시 전 개발 마이그레이션(`v3~v8`)과 destructive fallback을 제거하고 `version = 1`로 초기화. `1.0.0` 이후 스키마 변경 시 반드시 명시적 `Migration`을 작성
- **1.0.0 무광고 출시 (1.0.1 AdMob 일괄 도입):** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob·`AD_ID` 제거. 승인 후 1.0.1에서 네이티브 배너 일괄 도입 ([ARCHITECTURE.md](./ARCHITECTURE.md))
- **1차 출시 강제 업데이트 제외:** Apple Guideline 5.6 리젝 방지를 위해 1.1+에서 스토어 공식 API로 대비
- **강화 알람 B안 도입 보류 (A안 유지):** `USE_FULL_SCREEN_INTENT` 유지
- **1.1 업데이트 예정:** 다국어 확장 및 Play Integrity / App Attest 도입
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종 ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
