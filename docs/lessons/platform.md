# 약신호등 교훈 — Android · iOS 플랫폼

대상 경로: `app/`, `iosApp/`

> 반복 발생할 수 있는 함정·설계 규칙만 기록한다. 15건을 넘으면 중복 항목을 합쳐 정리한다.

1. **Room KMP + `BundledSQLiteDriver`(2.7.0) R8 ProGuard:** `libsqliteJni.so` JNI `FindClass`를 위해 `app/proguard-rules.pro`에 `-keep class androidx.sqlite.SQLiteException { <init>(...); }` 규칙이 필수다.
2. **ML Kit 문서 스캐너 ProGuard & 동기 실패 방어:** `com.google.android.gms:play-services-mlkit-document-scanner:16.0.0`은 consumer `proguard.txt`를 포함하지 않는다. `app/proguard-rules.pro`에 명시적 `-keep` 규칙을 넣고, `getClient().getStartScanIntent(activity)`를 `runCatching`으로 감싸 동기 GMS/저메모리 실패를 방어한다.
3. **`MainActivity.onCreate()` 순서:** `SuperNotCalledException` 방지를 위해 `!isTaskRoot` `finish() + return` 가드보다 반드시 `super.onCreate(savedInstanceState)`를 먼저 호출한다.
4. **Android Ultra HDR(`has_gain_map=1`) / HEIC PhotoPicker:** `Bitmap.Config.RGB_565` + 다중 오픈 스트림 방식은 실패한다. API 28+ `ImageDecoder(ALLOCATOR_SOFTWARE)`를 사용하고, API 34+에서는 JPEG 압축 전에 `bitmap.setGainmap(null)`을 호출한다.
5. **iOS `AVCaptureSession` & 이미지 디코딩:** 설정·`startRunning`/`stopRunning`·torch·`capturePhotoWithSettings`는 전용 `sessionQueue`에서 `running + enabled connection` 체크와 함께 직렬화한다. 이미지 디코딩은 ObjC 예외와 48MP OOM 방지를 위해 메인 스레드 밖 `autoreleasepool` 안에서 ImageIO `CGImageSourceCreateThumbnailAtIndex`로 수행한다.
6. **외부 네이티브 문서 스캐너 세션 관리:** Android ML Kit `DocumentScanningActivity` / iOS `VNDocumentCameraViewController` 사용 시 `scannerMode`를 `nativeScannerLaunchedForSession`과 함께 saveable로 유지한다. 스캔 URI 디코딩은 `rememberCoroutineScope` 밖에서 실행하고, `presentedViewController != null`/`isBusy`일 때 무응답 반환하지 않으며, iOS 후속 콜백은 `dismissViewControllerAnimated` completion 안 one-shot 가드로 실행해 빈 대기 화면 고립을 막는다.
7. **Android 14~16(`targetSdk 36`) 복약 알람 함정:** (1) `SCHEDULE_EXACT_ALARM` 거부 시 비정확 알람은 백그라운드 FGS 시작 예외를 받지 못하므로 `startForegroundService` 실패 시 기본음 폴백 알림 채널로 즉시 게시한다. (2) `AlarmRingingService`는 첫 `startForeground`부터 실제 `AlarmPreferences`(`STRONG` 채널·`fullScreenIntent`)로 호출해야 `setOnlyAlertOnce`에 막히지 않는다. 호출 전 `AlarmChannelInitializer.isNotificationChannelEnabled()`로 앱 전체+대상 채널 활성 여부를 선확인해 정상 경로의 FGS 진입을 막고, 레이스(TOCTOU) 안전망으로만 경량 무음 `startForeground` 후 `stopSelf(startId)` 1회 종료를 둔다. (3) 정각 발화 직후 `resyncUpcomingAlarms`는 반드시 `max(nowMin, scheduledAt) + 1분`부터 조회하고 `syncUnifiedSlotAlarms`는 미래 슬롯(`> nowMs`)만 예약해 1초 무한 루프를 차단한다.
8. **iOS `UNUserNotificationCenter` 초기화·동시성:** `delegate`는 `MainViewController()`가 아니라 `AppDelegate.didFinishLaunchingWithOptions`에서 등록하고, `syncUnifiedSlotAlarms`는 `Mutex` + `suspendCancellableCoroutine`으로 조회·삭제·등록을 순차 대기한다. 내장 알람음 `.wav`는 Xcode `PBXResourcesBuildPhase` 개별 파일 참조로 번들 루트에 복사하고, `Time Sensitive`는 `.entitlements` 등록 + 에러 시 `Active` 폴백을 둔다.
9. **App Store Guideline 5.6 오탐 방지 (강제 업데이트·디버그 코드):** 첫 출시에 `FirebaseRemoteConfig`(라이브 값 `0`) + 전면 차단 팝업 + 외부 스토어 URL 조합을 넣지 않는다. 출시 후 버전 안내가 필요하면 Play In-App Updates · `itunes.apple.com/lookup` 또는 Workers `426` 응답으로 처리하고, iOS 디버그 코드는 Release 바이너리에 남지 않게 관리한다.
10. **iOS SwiftUI 테마·상태바 복귀 고착 방지:** 루트 `.preferredColorScheme(nil)`은 이전 `.light`/`.dark` 오버라이드를 `.unspecified`로 되돌리지 못할 수 있다. `observeThemeMode()`를 iOS에서 중복 구독하지 말고 `PillLightApp`에서 `AppThemeMode`(호스트 윈도우 `overrideUserInterfaceStyle` 단일 적용)와 `onDarkSystemBarsChanged`(`preferredStatusBarStyle`)를 분리해 전달한다.
