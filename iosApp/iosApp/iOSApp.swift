import FirebaseAnalytics
import FirebaseCore
import FirebaseCrashlytics
import SwiftUI
import UIKit
import PillLightShared

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        if FirebaseApp.app() == nil,
           Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil {
            FirebaseApp.configure()
            #if DEBUG
            Crashlytics.crashlytics().setCrashlyticsCollectionEnabled(false)
            #else
            Crashlytics.crashlytics().setCrashlyticsCollectionEnabled(true)
            #endif
        }
        MainViewControllerKt.installIosAnalyticsTracker(tracker: IosFirebaseAnalyticsTracker.shared)
        MainViewControllerKt.initializeIosAlarmBridge()
        return true
    }
}

private final class IosFirebaseAnalyticsTracker: NSObject, AnalyticsTracker {
    static let shared = IosFirebaseAnalyticsTracker()

    private static let maxLogMessageLength: Int32 = 200
    private static let maxCustomKeyValueLength: Int32 = 100

    func logScreenView(screenName: String, screenClass: String) {
        guard FirebaseApp.app() != nil else { return }
        let safeName = AnalyticsSanitizer.shared.sanitizeName(raw: screenName)
        let safeClass = AnalyticsSanitizer.shared.sanitizeName(raw: screenClass)
        Analytics.logEvent(
            AnalyticsEventScreenView,
            parameters: [
                AnalyticsParameterScreenName: safeName,
                AnalyticsParameterScreenClass: safeClass,
            ]
        )
        Crashlytics.crashlytics().setCustomValue(safeName, forKey: "last_screen")
        #if DEBUG
        print("[PillLightAnalytics] screen_view: \(safeName)")
        #endif
    }

    func logScreenDwell(screenName: String, durationSeconds: Int64) {
        guard durationSeconds > 0 else { return }
        let safeName = AnalyticsSanitizer.shared.sanitizeName(raw: screenName)
        logEvent(
            name: "screen_dwell",
            params: [
                "screen_name": safeName,
                "duration_sec": NSNumber(value: durationSeconds),
            ]
        )
    }

    func logEvent(name: String, params: [String: Any]) {
        guard FirebaseApp.app() != nil else { return }
        let safeName = AnalyticsSanitizer.shared.sanitizeName(raw: name)
        let safeParams = AnalyticsSanitizer.shared.sanitizeParams(params: params)
        var firebaseParams: [String: Any] = [:]
        for (key, value) in safeParams {
            if let str = value as? String {
                firebaseParams[key] = str
            } else if let num = value as? NSNumber {
                firebaseParams[key] = num
            } else if let intVal = value as? Int64 {
                firebaseParams[key] = NSNumber(value: intVal)
            } else if let intVal = value as? Int {
                firebaseParams[key] = NSNumber(value: intVal)
            } else if let doubleVal = value as? Double {
                firebaseParams[key] = NSNumber(value: doubleVal)
            } else if let boolVal = value as? Bool {
                firebaseParams[key] = NSNumber(value: boolVal ? 1 : 0)
            } else {
                firebaseParams[key] = String(describing: value)
            }
        }
        Analytics.logEvent(safeName, parameters: firebaseParams.isEmpty ? nil : firebaseParams)
        #if DEBUG
        print("[PillLightAnalytics] event: \(safeName) params=\(firebaseParams)")
        #endif
    }

    func logBreadcrumb(message: String) {
        guard FirebaseApp.app() != nil else { return }
        let safeMsg = AnalyticsSanitizer.shared.sanitizeMessage(
            raw: message,
            maxLength: Self.maxLogMessageLength
        )
        Crashlytics.crashlytics().log(safeMsg)
        #if DEBUG
        print("[PillLightAnalytics] breadcrumb: \(safeMsg)")
        #endif
    }

    func setCustomKey(key: String, value: String) {
        guard FirebaseApp.app() != nil else { return }
        let safeKey = AnalyticsSanitizer.shared.sanitizeName(raw: key)
        if AnalyticsSanitizer.shared.isBlockedKey(sanitizedKey: safeKey) {
            return
        }
        let safeValue = AnalyticsSanitizer.shared.sanitizeMessage(
            raw: value,
            maxLength: Self.maxCustomKeyValueLength
        )
        Crashlytics.crashlytics().setCustomValue(safeValue, forKey: safeKey)
        #if DEBUG
        print("[PillLightAnalytics] custom_key: \(safeKey)=\(safeValue)")
        #endif
    }

    func recordNonFatal(tag: String, message: String, throwable: KotlinThrowable?) {
        guard FirebaseApp.app() != nil else { return }
        let safeTag = AnalyticsSanitizer.shared.sanitizeName(raw: tag)
        let safeMsg = AnalyticsSanitizer.shared.sanitizeMessage(
            raw: message,
            maxLength: Self.maxLogMessageLength
        )
        let exceptionType: String
        if let throwable {
            exceptionType = String(describing: type(of: throwable))
        } else {
            exceptionType = "NonFatal"
        }
        let sanitizedLog = "[\(safeTag)][\(exceptionType)] \(safeMsg)"
        Crashlytics.crashlytics().log(sanitizedLog)
        let error = NSError(
            domain: "zero.pilllight.nonfatal.\(safeTag)",
            code: 1,
            userInfo: [NSLocalizedDescriptionKey: sanitizedLog]
        )
        Crashlytics.crashlytics().record(error: error)
        #if DEBUG
        print("[PillLightAnalytics] non_fatal: \(sanitizedLog)")
        #endif
    }
}

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
