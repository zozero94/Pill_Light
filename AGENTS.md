# AGENTS.md — 약신호등 (PillLight)

## 1. 아키텍처 원칙 (필수)
- **MVI 단방향 데이터 흐름:** 모든 `:feature:*` 모듈은 `Contract (UiState, UiIntent, UiEffect)` + `MviViewModel<S, I, E>` 구조를 따른다.
- **엄격한 멀티모듈 레이어 분리:**
  - `:feature:*` → `:domain`, `:core:model`, `:core:mvi`, `:core:designsystem`
  - `:data` → `:domain`, `:core:model`
  - `:domain` → `:core:model`만 의존 (Android / iOS / Compose / Room / HTTP 라이브러리 import 절대 금지)
- **DI & 로컬 DB:** `kotlin-inject` + KSP 2단 구조(`DataComponent` in `:data` → `AppComponent` in `:shared` / `AndroidAppComponent` in `:app`)와 `Room KMP` (`BundledSQLiteDriver`)를 사용한다. 플랫폼 전용 기능(알람, 광고 등)은 `DelegatingRegistry`로 연결한다.
- **서버리스 무료 플랜 원칙:** 상시 서버(EC2/RDS 등)를 두지 않는다. `GEMINI_API_KEY`와 식약처 키는 앱 코드에 절대 넣지 않고 `workers/`(Cloudflare Workers Secret)에만 둔다.
- **타입 중심 상태·식별자 설계 (임시 플래그·마법값 금지):** 상호 배타적이거나 단계가 나뉘는 상태는 여러 `Boolean`·`nullable` 변수 조합이나 `Long.MAX_VALUE` 같은 마법값 대신 `sealed interface` / `sealed class`로 표현해 불가능한 상태를 컴파일 단계에서 차단한다. 도메인 식별자(`ItemSeq`, `IngredientCode`, `MedicationId`, `PrescriptionId`, `CardGroupId`, `FolderId`, `ScheduleId`)와 시간·오프셋 단위(`EpochMinute`, `UtcOffsetMinutes`)는 원시 `String`·`Long` 대신 `@JvmInline value class`를 사용한다.
- **단일 책임 파일·클래스 분리 (`*Mvi.kt`·범용 이름 금지):** 한 파일에 Contract·ViewModel·Screen·컴포넌트를 합친 `*Mvi.kt`를 두지 않고 `*Contract.kt`, `*ViewModel.kt`, `*Screen.kt` 및 역할별 파일로 분리한다. `Mvi`, `Manager`, `Helper`, `Util` 같은 범용 이름이나 ViewModel에 세부 비즈니스 로직을 몰아넣는 구조를 피하고, 문제가 생겼을 때 해당 책임을 가진 클래스·파일 하나만 수정할 수 있게 구체적인 도메인 이름을 부여한다. 프로덕션 파일은 원칙적으로 **200~600줄(최대 800줄 이하)**을 지향한다.

## 2. 테스트 원칙 (필수)
- **의미 있는 단위 테스트:** `:domain` 비즈니스 규칙(DUR 판정, 최소 복용 간격 자동 보정, `T₀` 첫 복용 추천/툴팁, 초성 검색)과 `:feature:*` MVI ViewModel 상태·이펙트 전이를 `Fake` 구현체(`:core:testing`)로 검증한다.
- **Maestro E2E 테스트 자동화:** 모든 인터랙티브 Compose 컴포넌트에 `YakTestTags`의 `Modifier.testTag(...)`를 부여한다. Android 루트에서는 `semantics { testTagsAsResourceId = true }`를 유지한다.
- 코드 변경 후 검증 명령: `./gradlew testDebugUnitTest :app:assembleDebug`

## 3. UX & 디자인 규칙 (토스 원클릭 기준)
- **색상 대비:** 노란색(`#FACC15`, `#FEF9C3`) 위 글씨는 반드시 진한 먹색(`#1F2937`)만 사용한다.
- **광고 규칙:** 1.0.0 첫 출시는 Android·iOS 모두 무광고로 배포한다. 1.0.1에서 네이티브 배너 광고를 홈·알리미(하단 고정), 내 약봉투(하단 고정), 월간 복약 캘린더(하단 인라인)에 일괄 도입하며, 카메라 촬영·DUR 결과·전면 알람 화면에는 광고를 넣지 않는다.
- **하단 탭:** 1차 출시는 3탭(`홈·알리미`, `약봉투 찍기`, `내 약봉투`)을 유지한다. (약사 질문 커뮤니티는 2차 분리)
- **모션:** Lottie (`Compottie` KMP)를 사용한다 (`core/designsystem/src/commonMain/composeResources/files/`).

## 4. Git 커밋 및 작업 마무리 규칙 (필수)
- **한글 커밋 메시지:** 모든 Git 커밋 메시지는 영어가 아닌 한글로 작성한다. (`KMP`, `MVI`, `Room`, `CameraX`, `DUR` 같은 개발 고유명사는 그대로 표기한다.)
- **논리 단위 분리:** 변경 사항은 의미 있는 단위로 나누어 커밋한다.
- **작업 마무리 정리 (불필요 파일·코드·데이터 제거):** 작업 종료·커밋 전 이번 작업으로 더 이상 쓰지 않는 파일·일회성 스크립트·미사용 코드/심볼·임시/스왑/캐시 파일(`.swp`, `.DS_Store`, 로컬 테스트 DB 등)·오래된 캐시나 테스트 데이터를 점검해 제거한다. 단, 운영 필수 설정·시크릿·병행 작업 중인 다른 수정 파일은 건드리지 않는다.
- **임시 시안·미리보기 산출물 저장소 유입 금지:** 리뷰 리포트·화면 시안·애니메이션 미리보기(`.html`, 프레임 캡처 `.png`, 일회성 생성 `.py` 등)는 프로젝트 폴더가 아닌 대화 아티팩트/스크래치 디렉터리에만 저장한다. 리소스를 앱 경로(`core/designsystem/src/commonMain/composeResources/` 등)에 반영한 뒤에는 원본 시안·구버전 복사본을 남기지 않고, 삭제·이동한 경로가 언급된 `README.md`·`docs/`·`design/DESIGN.md` 링크를 같은 작업에서 즉시 갱신한다.

## 5. 진행도·교훈 문서 관리 (필수)
- **영역별 교훈 선별 읽기:** 아래 폴더를 수정·리뷰할 때는 작업 전 해당하는 `docs/lessons/*.md` 1개만 읽고 시작한다.
  - `workers/` → `docs/lessons/workers.md`
  - `data/`, `domain/` → `docs/lessons/data-room.md`
  - `feature/`, `core/designsystem/`, `shared/` → `docs/lessons/ui-compose.md`
  - `app/`, `iosApp/` → `docs/lessons/platform.md`
- **진행도 자동 갱신:** 기능 구현·버그 수정 커밋 직전(또는 큰 작업 단위 종료 시) `git log -n 8 --oneline`을 대조해 `docs/PROGRESS.md`의 상단(`기준일`·`현재 단계`), `다음 할 일`, `최근 완료`(최대 8건)를 80줄 이내로 전체 덮어쓰기한다. 커밋 직전 수정 시 자기 해시가 없어 1커밋 뒤처지는 `최신 커밋` 수동 줄은 두지 않고 세션 시작 훅의 `git log`에 위임하며, 채팅에서 합의한 남은 작업은 반드시 `docs/PROGRESS.md`에 단일 기준으로 반영한다.
- **새 교훈 기록:** 반복 발생할 만한 함정·규칙이 생기면 Memory MCP가 아니라 해당 영역의 `docs/lessons/*.md`에 1~2줄로 추가하고, 파일당 15건을 넘으면 중복 항목을 합쳐 정리한다.
