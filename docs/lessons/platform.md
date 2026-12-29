# 약신호등 교훈 — Android · iOS 플랫폼

대상 경로: `app/`, `iosApp/`

> 반복 발생할 수 있는 함정·설계 규칙만 기록한다. 15건을 넘으면 중복 항목을 합쳐 정리한다.

1. **Room KMP + `BundledSQLiteDriver`(2.7.0) R8 ProGuard:** `libsqliteJni.so` JNI `FindClass`를 위해 `app/proguard-rules.pro`에 `-keep class androidx.sqlite.SQLiteException { <init>(...); }` 규칙이 필수다.
2. **ML Kit 문서 스캐너 ProGuard & 동기 실패 방어:** `com.google.android.gms:play-services-mlkit-document-scanner:16.0.0`은 consumer `proguard.txt`를 포함하지 않는다. `app/proguard-rules.pro`에 명시적 `-keep` 규칙을 넣고, `getClient().getStartScanIntent(activity)`를 `runCatching`으로 감싸 동기 GMS/저메모리 실패를 방어한다.
3. **`MainActivity.onCreate()` 순서:** `SuperNotCalledException` 방지를 위해 `!isTaskRoot` `finish() + return` 가드보다 반드시 `super.onCreate(savedInstanceState)`를 먼저 호출한다.
4. **Android Ultra HDR(`has_gain_map=1`) / HEIC PhotoPicker:** `Bitmap.Config.RGB_565` + 다중 오픈 스트림 방식은 실패한다. API 28+ `ImageDecoder(ALLOCATOR_SOFTWARE)`를 사용하고, API 34+에서는 JPEG 압축 전에 `bitmap.setGainmap(null)`을 호출한다.
5. **iOS `AVCaptureSession` & 이미지 디코딩:** 설정·`startRunning`/`stopRunning`·torch·`capturePhotoWithSettings`는 전용 `sessionQueue`에서 `running + enabled connection` 체크와 함께 직렬화한다. 이미지 디코딩은 ObjC 예외와 48MP OOM 방지를 위해 메인 스레드 밖 `autoreleasepool` 안에서 ImageIO `CGImageSourceCreateThumbnailAtIndex`로 수행한다.
6. **외부 네이티브 문서 스캐너 세션 관리:** Android ML Kit `DocumentScanningActivity` / iOS `VNDocumentCameraViewController` 사용 시 `scannerMode`를 `nativeScannerLaunchedForSession`과 함께 saveable로 유지한다. 스캔 URI 디코딩은 `rememberCoroutineScope` 밖에서 실행하고, `presentedViewController != null`/`isBusy`일 때 무응답 반환하지 않으며, iOS 후속 콜백은 `dismissViewControllerAnimated` completion 안 one-shot 가드로 실행해 빈 대기 화면 고립을 막는다.
