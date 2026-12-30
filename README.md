# 약신호등 (PillLight)

약봉투 1장 촬영으로 식약처 DUR 3색 신호등과 원클릭 복약 알람을 제공하는 KMP(Android · iOS) 앱입니다.

## 지원 · 정책
- **개인정보처리방침 (Privacy Policy)**: [https://zozero94.github.io/Pill_Light/privacy](https://zozero94.github.io/Pill_Light/privacy)
- **문의처 (Support)**: ZeroFriends ([zozero94@gmail.com](mailto:zozero94@gmail.com))

## 주요 문서
- [docs/PROJECT_SPEC.md](docs/PROJECT_SPEC.md) — 1차 출시(MVP) 기능 명세
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 무료 서버리스 구성 · 멀티모듈 MVI 아키텍처
- [design/DESIGN.md](design/DESIGN.md) — 디자인 시스템 토큰 및 Stitch ID
- [AGENTS.md](AGENTS.md) — 개발·테스트 규칙

## 빠른 실행 명령

```bash
# 1. 도메인 & MVI 단위 테스트 실행
./gradlew testDebugUnitTest

# 2. Android 디버그 APK 빌드
./gradlew :app:assembleDebug

# 3. Maestro E2E 테스트 실행 (에뮬레이터/시뮬레이터 전용 안전 스크립트)
./maestro/run_emulator_only.sh <emulator-XXXX | iOS-Simulator-UDID> maestro/flows/
```

## 애니메이션 미리보기
- 스플래시 Lottie: `lottie/splash/preview.html`
- 촬영 직후 룰렛 → 상단 전환 프로토타입: `lottie/dur_roulette/flow_preview.html`
