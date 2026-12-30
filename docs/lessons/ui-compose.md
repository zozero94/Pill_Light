# 약신호등 교훈 — UI · Compose · MVI · Compottie

대상 경로: `feature/`, `core/designsystem/`, `shared/`

> 반복 발생할 수 있는 함정·설계 규칙만 기록한다. 15건을 넘으면 중복 항목을 합쳐 정리한다.

1. **다크모드 경고 노랑·입력창 칩 대비:** 다크모드 `WarnYellowTint`(`#332B10`)에는 `OnYellowDark`(`#1F2937`) 대신 `YakColors.OnWarnYellowTint`(다크 `#FACC15`, 라이트 `#1F2937`)를 사용하고, `YakTheme`에서 `LocalContentColor`를 제공해 텍스트가 검정으로 폴백되지 않게 한다. `DarkYakColors`에서 `cardInnerRowBg`와 `softSurfaceChip`이 모두 `#202A37`로 같으므로 입력창 내부 배지·지우기 버튼에는 `SoftSurfaceChip` 대신 라이트/다크 모두 대비가 나오는 별도 토큰을 사용한다.
2. **접히는 상단 바(Collapsing Top Bar) & 상단 E2E:** 매 프레임 형제 `ScrollState` 뷰포트 높이를 줄이지 말고 루트 `Box` 오버레이로 본문을 상태바 뒤(`y=0`)까지 그려 스크롤 시 잘림을 막는다. 높이는 measure 블록 state write 대신 `onSizeChanged`로 갱신하고, 숨김 전환은 `showTopBar` 파라미터로 제어한다. 펼침 상태의 빈 영역 고스트 클릭은 `detectTapGestures(onTap = {})`으로 막고, 상태바 배경 알파는 TopBar `fadeAlpha`와 동기화하며, `visibleHeight <= 0`일 때는 `placeable.place*()`를 생략해 숨겨진 버튼 포커스를 차단한다. 상단 여백은 `yakTopSystemBarInsets()`(`statusBars ∪ displayCutout` Top)를 사용한다.
3. **Compottie 캐시·재재생 가드:**
   - `rememberLottieComposition(key) { ... }` 람다 오버로드는 재마운트마다 동기 캐시를 건너뛰어 리소스 I/O·폴백 깜빡임을 유발한다. 반복 노출 공용 Lottie는 고정 `key` 싱글톤 `LottieCompositionSpec`을 사용한다.
   - `DurRouletteLottie` 재검사 시 `rememberLottieComposition`은 밖에 두고 `animateLottieCompositionAsState`만 `key(generation)`으로 감싸며, `resultReachedEnd`에 `compositionResult.value != null` 가드를 걸어 이전 `progressState=1f`로 0프레임 종료되지 않게 한다.
4. **`rememberSaveable` 커스텀 `Saver`:** 원시 `Saver + listOf(...)`는 `Collections$SingletonList`/`Arrays$ArrayList`의 `Serializable` 구현 때문에 요소별 `canBeSaved` 검사를 우회하고 프로세스 복원 시 `NotSerializableException`을 낼 수 있다. 반드시 `listSaver<State, Any?>()`를 사용한다.
5. **Sealed-interface MVI 단계 머신:** `DurAnalysisPhase`, `OnboardingStep` 등에서 비동기 완료 시 정확한 source phase + generation을 검증하고, `RegisteringAlarms` 중 변이를 차단한다. `Reevaluating`의 모든 취소/덮어쓰기는 `SpinningToResult`로 빠져나오게 보장하고, 파생 권한 상태(`AllGranted`)를 프롬프트 UI 상태에 중복 저장하지 않는다.
6. **`PillLightApp` 루트 Crossfade `ViewModelStore` 누수:** `NavHost` 없는 Crossfade에서 동적 `viewModel(key = "route_$id")` 키는 Activity `ViewModelStore`에 누적돼 `init` Flow 수집기가 백그라운드에 살아남는다. 이탈 시 전용 서브 라우트 `ViewModelStore`를 `clear()`하거나 단일 고정 키 재사용 + 명시적 세션 초기화를 사용한다.
7. **`BagDetail` 자동 이탈 & 알람 동기화 보호:** `LaunchedEffect(isLoaded, medications.isEmpty())`에는 `!isMutating`과 현재 라우트 일치 조건을 함께 걸고, `syncUpcomingAlarms`는 `withContext(NonCancellable)`로 보호해 복구/완료 직후 OS 알람 동기화가 취소되지 않게 한다.
8. **`YakAnimatedBottomSheet` 퇴장 중 상태·고스트 클릭 방지:** 퇴장 애니메이션 중 `retainedData`로 직전 콘텐츠를 유지할 때는 `scrollable`·패딩·간격·`sheetModifier`를 외부 state가 아닌 `retainedData` 기준 콜백으로 파생한다. `MutableTransitionState` 종료 시 `retainedData = null`로 정리하고 `!visible` 중 `Initial` pass 포인터 소비로 고스트 클릭을 차단하며, `visible` 전이 시 포커스·IME 정리, `focusProperties { canFocus = visible }`, `navigationBars ∪ displayCutout (Horizontal + Bottom)` 통합 인셋(`imeAware == true`일 때만 `ime` 제외)을 시트 호스트에서 공통 처리한다.
9. **`YakWheelTimePicker` 3열 드럼롤 휠:** 동시 플링 덮어쓰기를 막기 위해 동기 `mutableState` 홀더(`latestPartsHolder`)를 둔다. 순환 재정렬 시 햅틱 오발동 방지는 `snapshotFlow { centeredIndex }.map { it.mod(itemCount) }.distinctUntilChanged()`로 처리하고, 부모 `verticalScroll` 다이얼로그 안 비순환 AM/PM 휠 오버스크롤 누수는 `NestedScrollConnection`으로 잔여 수직 델타를 소비해 막는다.
10. **`HorizontalPager` ↔ MVI 양방향 동기화:** `snapshotFlow` + `Job` 취소로 무한 재시도와 `combine()` 폭풍을 막는다. 애니메이션 중 드래그 취소로 시작 페이지에 머무는 경우까지 잡으려면 `settledPage` 단독 대신 `snapshotFlow { isScrollInProgress to settledPage }.distinctUntilChanged()`를 구독하고 `programmaticTargetPage` 가드를 함께 둔다.
11. **Compose 권한 자동 요청:** `LaunchedEffect(session)` 자동 요청과 `LaunchedEffect(vm)` 재시도/설정 이펙트에서는 `rememberUpdatedState`로 최신 권한 상태/플로우를 참조한다. `RequestPermission()`은 in-flight 플래그로 연타 오거부를 막고, `SyncCameraPermission(granted = false)` 시 `CameraCaptureState.Error`를 유지한다.
12. **48dp 터치 영역 칩의 리플 일치:** `48.dp` 외부 터치 래퍼가 내부 `34~36.dp` 알약 칩보다 클 때는 외부에서 `.clip(...)`을 제거하고 `MutableInteractionSource` + `indication = null`로 클릭을 받은 뒤, 내부 시각적 칩의 `.clip(...)`/`.background(...)`/`.border(...)` 직후에 `.indication(interactionSource, LocalIndication.current)`를 붙여 리플이 칩 외곽선과 정확히 일치하게 한다.
