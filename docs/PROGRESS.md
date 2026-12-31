# 약신호등 (PillLight) 진행 현황

<!-- 덮어쓰기 방식으로 최대 80줄 이내를 유지한다. 최신 커밋 해시는 세션 시작 훅의 git log에 위임한다. -->

- **기준일:** 2026-12-31
- **현재 단계:** 비대 파일 14개 1차 구조 분리(`AGENTS.md` 단일 책임 규칙 추가, Workers 비순환 모듈화, `PillLightApp` 호스트 분리, 4개 병렬 코드리뷰 및 수정 반영) 완료 → **2차 단일 책임 클래스 분리 후 GitHub APK 릴리즈(`v0.1.0-debug.3`) 및 스토어 등록·제출 단계**

## 다음 할 일 (출시 전 점검)

- [ ] 2차 단일 책임 클래스 분리 — `Workers`(`drug-normalizer`, `mfds-client`), `Data`(`RoomMedicationRepository`), `Feature`(`HomeViewModel`, `DurResultViewModel`, `DurScheduleAndDrugCards`, `BagDetailViewModel`, `MyBagsViewModel`), `DesignSystem`(`YakCustomScheduleScreen`)
- [ ] 실기기 최종 확인 (`SM-S931N`, `SM-S911N`) — `v0.1.0-debug.3` APK 기준 Room `v7→v8` 마이그레이션, DUR 3D 신호등·로띠 전환, DUR 충돌 약 포함 등록·병용금기 확인 창, 바텀시트 드래그 닫기, 약봉투 상세 복용 일정 버튼(ON/OFF), 약 검색 로딩 로띠, `싱귤레어정` 약봉투 재스캔, 알람 발화·잠금화면 인증 열람·재부팅 복구 확인
- [ ] 라이브 관찰 2건 선택 점검 — `뷁뷂뷃` 0건 검색 시 MFDS 응답 지연(~5.4s)으로 네거티브 캐시 미적용, `프리아정` 검색 시 정확 부분일치 3건(`프리아제정`·`프리아틸정`·`타프리아정`)만 반환되고 오타 `프리야정` 미포함
- [ ] 공용 Google Drive 폴더 생성 및 약봉투 사진 업로드 (OCR + 조합별 DUR 자동 검증용; 케이스는 `workers/test/fixtures/dur-regressions.json`에 추가)
- [ ] 스토어 등록 문구·이미지 에셋 준비 (UI 최종 확정 후: 설명·출시 노트·키워드·심사 메모, 512×512 아이콘, 1024×500 그래픽 이미지, 실기기 스크린샷)
- [ ] Google Play Console 등록 및 `app-release.aab` 업로드 — 개인정보처리방침 URL(`https://zozero94.github.io/Pill_Light/privacy`), 데이터 보안(`1.0.0` 무광고·광고 ID 미사용), 콘텐츠 등급 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))
- [ ] App Store Connect 등록 및 Xcode `Archive` 업로드 — 개인정보처리방침·지원 URL(`https://zozero94.github.io/Pill_Light/`), 앱 개인정보 보호 4개 항목 제출 ([STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md))

## 최근 완료 (최대 8건)

- `25f3830` DUR 충돌 약 포함 전체 알람 등록(A안) 및 병용금기 확인 다이얼로그 추가
- `bfff949` OCR 오독 경합 시 2차 정밀 재판독 후보 힌트 전달 및 괄호 성분 필터 개선
- `80717f4` UI 교훈 및 진행 현황 문서 갱신
- `41ab73e` 복용 일정 스테퍼·바텀시트 드래그 닫기·약 검색 신호등 로딩 로띠 개선
- `ca60f6d` 홈·내 약봉투 펼침 상태 유지 및 약봉투 상세 복용 일정 진입 버튼 개선
- `84924d3` DUR 3D 발광 신호등·공용 칩·로띠 4종 통일 및 퇴장 애니메이션 보강
- `c24b15f` `AGENTS.md`에 작업 마무리 잔여물 정리 규칙 추가
- `6c3b021` 완료된 일회성 D1 패치 스크립트(`patch:master`) 제거

## 보류 · 운영 결정

- **1.0.0 무광고 출시 (1.0.1 AdMob 일괄 도입):** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob·`AD_ID` 제거. 승인 후 1.0.1에서 네이티브 배너 일괄 도입 ([ARCHITECTURE.md](./ARCHITECTURE.md))
- **1차 출시 강제 업데이트 제외:** Apple Guideline 5.6 리젝 방지를 위해 1.1+에서 스토어 공식 API로 대비
- **강화 알람 B안 도입 보류 (A안 유지):** `USE_FULL_SCREEN_INTENT` 유지
- **1.1 업데이트 예정:** 다국어 확장 및 Play Integrity / App Attest 도입
- **2차 배포 분리:** 약사 질문 커뮤니티, 전면/보상형 광고, 추가 DUR 4종 ([PROJECT_SPEC.md](./PROJECT_SPEC.md))
