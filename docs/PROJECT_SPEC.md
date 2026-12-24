# 약신호등 (PillLight) 프로젝트 명세서

- **앱 이름:** 약신호등 (PillLight)
- **패키지명:** `zero.friends.pilllight`
- **기술 스택:** Kotlin Multiplatform (Android · iOS) + Compose Multiplatform + MVI + `Compottie` (Lottie)
- **Stitch 프로젝트:** `약신호등 (PillLight)` (`projects/18409014980397538922`)
- **Stitch 디자인 시스템:** `약신호등 Design System` (`assets/17367960725714844189`) · 로컬 문서: [design/DESIGN.md](../design/DESIGN.md)

---

## 1. 1차 출시(MVP) 범위

| 순서 | 화면 | 사용자 동작 및 규칙 |
|---|---|---|
| 0 | **스플래시** | 가로 알약 1개 팝인 → 통통 바운스 → 양옆 분리 → 가로 신호등 점등 (`yak_signal_splash.json`) |
| 1 | **최초 권한 온보딩** | 카메라(원본 서버 미저장 안내) · 알림/정각 알람 딱 2가지만 원클릭 허용 |
| 2 | **홈 · 복약 알리미** | `[방금 1포 먹었어요 ✓]` 원클릭(최소 복용 간격 자동 보정), 남은 포수, 연속 복약 스트릭, 하단 배너(320×50), 2탭 하단 바 |
| 3 | **약봉투 1초 촬영** | 초록 가이드 프레임, 배너·탭 제외, 기기 내 압축 후 텍스트 추출 |
| 4 | **DUR 룰렛 → 상단 전환** | 정중앙 가로 신호등 룰렛 회전(`dur_roulette_*.json`) → 결과 색 정지 → 상단 히어로 슬라이드 업 |
| 5 | **DUR 결과 + 첫 복용 선택** | 식사시간 근접 스마트 툴팁 + 추천 첫 복용 칩 하이라이트 + 원탭 3칩(`지금 바로` / `오늘 저녁` / `내일 아침`) + 의학 면책 문구 |
| 6 | **3초 초성 상비약 추가** | `ㅌㅇㄹㄴ` 초성 검색 + 인기 영양제 원탭 칩 + `[+ 추가]` |

## 2. 2차 배포로 분리된 기능
- 약사 질문 커뮤니티 연동 (`[앱 2] 약사 전용 앱` 연계)
- 전면 광고 / 보상형 광고 (초기 사용성 확보 후 검토)

## 3. 출시 전 스토어 · 개인정보 고지 체크리스트
- [docs/STORE_LAUNCH_CHECKLIST.md](./STORE_LAUNCH_CHECKLIST.md) 참고 (개인정보처리방침 URL, Google Play 데이터 보안, Apple App Privacy 및 `PrivacyInfo.xcprivacy`)
