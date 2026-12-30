# 약신호등 (PillLight) 아키텍처 & 무료 서버리스 구성

## 1. 백엔드 서버가 필요 없는 이유 (월 고정 서버비 ₩0)

상시 실행 백엔드 서버(EC2, Spring Boot 서버, RDS 등)를 운영하지 않습니다. 모든 기능은 **기기 로컬 저장 + Cloudflare 무료 기본 플랜 + Firebase 무료 기본 플랜(Spark)**으로 구성합니다.

| 영역 | 사용 서비스 (플랜) | 맡는 역할 | 고정비 |
|---|---|---|---|
| **스마트폰 기기 내부** | `Room KMP` · OS 알람 스케줄러 | 내 복용약 목록, 남은 포수, 복약 알람, 연속 기록, 약봉투 원본 사진(서버 미전송) | ₩0 |
| **Cloudflare Edge** | `Workers Free` (일 10만 요청) · `D1 Free` (5GB / 일 500만 read) · `Cron` | `GEMINI_API_KEY`·식약처 인증키 보관(앱 유출 방지), 기기당 일일 스캔 한도, 식약처 DB 0.1초 캐시 조회 | ₩0 |
| **Firebase** | `Spark Plan` (무료) | `FCM`(회수 약품 경고 푸시), `Remote Config`(프롬프트·한도 핫픽스), `Crashlytics` | ₩0 |
| **AI 추출** | `Gemini Flash` (Workers에서 호출) | 약봉투 사진 → 약품명·횟수·일수 JSON 추출 (무료 티어 또는 건당 ₩0.3 미만 + GCP 월 예산 상한) | 종량(초소액) |

---

## 2. 멀티모듈 의존성 구조 (Clean Architecture + MVI)

```text
:app (Android Entrypoint, PillLightApplication, AndroidAppComponent, Maestro testTagsAsResourceId)
 └── :shared (iOS Framework PillLightShared, AppComponent, DelegatingRegistry Bridges, PillLightApp)
      ├── :feature:onboarding       (MVI)
      ├── :feature:home             (MVI)
      ├── :feature:camera           (MVI)
      ├── :feature:dur-result       (MVI)
      ├── :feature:medicine-search  (MVI)
      ├── :data                     (DataComponent, Room KMP PillLightDatabase, Repositories)
      ├── :domain                   (Pure Kotlin UseCases, Rules, Repository Interfaces)
      └── :core
           ├── :core:model          (Pure Kotlin Domain Models & Enums)
           ├── :core:mvi            (UiState, UiIntent, UiEffect, MviViewModel, ClockProvider)
           ├── :core:designsystem   (YakColors, YakTestTags, Compottie Lottie Resources)
           └── :core:testing        (Fakes: FakeClockProvider, FakeAlarmScheduler, FakeRepos)
```

### DI & 플랫폼 브리지
- **DI (`kotlin-inject` 0.9.0 + KSP):** `:data`의 `DataComponent`가 `Room KMP` (`BundledSQLiteDriver`)와 Repository 싱글톤을 제공하고, `:shared`의 `AppComponent`가 도메인 UseCase와 각 `:feature:*` ViewModel 팩토리 람다(`() -> ViewModel`)를 컴파일 타임에 생성합니다.
- **플랫폼 브리지 (`DelegatingRegistry`):** OS 알람(`AlarmSchedulerRegistry`), 홈 하단 배너(`BannerAdSlotRegistry`) 등 플랫폼 의존 기능은 `:shared` 레지스트리에 런타임 등록해 화면 코드를 순수 Compose Multiplatform으로 유지합니다.

### MVI 데이터 흐름
`Compose UI (Screen)` → `UiIntent` → `MviViewModel` → `UseCase (:domain)` → `Repository (:data)` → `StateFlow<UiState>` & `Channel<UiEffect>` → `Compose UI`

---

## 3. 테스트 자동화 2단 전략

1. **단위 테스트 (`./gradlew testDebugUnitTest`):**
   - `:domain`: DUR 충돌 우선순위(`DANGER > WARN > SAFE`), `T₀` 식사시간 근접 툴팁 & 첫 복용 추천, `[방금 1포 먹었어요]` 최소 복용 간격 자동 보정(5h/8h), 한글 초성 검색(`ㅌㅇㄹㄴ`).
   - `:feature:*`: `DurResultViewModel` 룰렛→정지→칩 변경→알람 등록 이펙트, `HomeViewModel` 복용 완료→잔여 포수 차감→알람 밀기 검증.
2. **UI E2E 자동화 (`maestro/flows/*.yaml`):**
   - `YakTestTags` 기반으로 온보딩 → 홈 복약 체크 → 촬영/룰렛/첫 복용 선택/알람 등록 → 초성 추가 시나리오를 Maestro로 자동 검증.

---

## 4. AdMob 광고 구성 (1.0.1 도입 예정 · 1.0.0 무광고 출시)

- **1.0.0 출시 결정:** 첫 심사 통과와 관리 단순화를 위해 Android·iOS 모두 1.0.0에서 AdMob과 `AD_ID`를 제외합니다. 아래 발급 ID는 1.0.1 재도입 시 사용합니다. (제거 전 Android 구현은 커밋 `e5828a3` 보관)

- **노출 위치:** `홈·알리미` 하단 고정, `내 약봉투` 하단 고정, `월간 복약 캘린더` 하단 인라인 3곳(`BannerAdSlotRegistry` · `NativeAdPlacement`)을 사용하며, `약봉투 찍기`, `DUR 결과`, `약봉투 상세` 화면에는 배치하지 않습니다.
- **디버그 안전장치:** Android `debug` 빌드는 Google 공식 테스트 ID(`ca-app-pub-3940256099942544/2247696110`)만 사용합니다.

| 플랫폼 | AdMob 앱 ID (`약신호등`) | 네이티브 고급 (`홈 하단 네이티브`) |
|---|---|---|
| Android | `ca-app-pub-4169469417741632~8027991109` | `ca-app-pub-4169469417741632/3269276998` |
| iOS | `ca-app-pub-4169469417741632~2256789671` | `ca-app-pub-4169469417741632/2335469279` |
