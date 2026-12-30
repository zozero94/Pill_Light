import SwiftUI
import UIKit
import PillLightShared

final class StatusBarHostViewController: UIViewController {
    var useLightStatusBarContent: Bool = false {
        didSet {
            if oldValue != useLightStatusBarContent {
                setNeedsStatusBarAppearanceUpdate()
            }
        }
    }

    private var lastAppliedUiStyle: UIUserInterfaceStyle?

    override var preferredStatusBarStyle: UIStatusBarStyle {
        useLightStatusBarContent ? .lightContent : .darkContent
    }

    func applyThemeMode(_ mode: ModelAppThemeMode) {
        let uiStyle: UIUserInterfaceStyle
        switch mode {
        case .light:
            uiStyle = .light
        case .dark:
            uiStyle = .dark
        default:
            uiStyle = .unspecified
        }
        guard let window = view.window else { return }
        if lastAppliedUiStyle == uiStyle && window.overrideUserInterfaceStyle == uiStyle {
            return
        }
        lastAppliedUiStyle = uiStyle
        window.overrideUserInterfaceStyle = uiStyle
    }

    func attachChild(_ child: UIViewController) {
        addChild(child)
        child.view.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(child.view)
        NSLayoutConstraint.activate([
            child.view.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            child.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            child.view.topAnchor.constraint(equalTo: view.topAnchor),
            child.view.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])
        child.didMove(toParent: self)
    }
}

struct ComposeView: UIViewControllerRepresentable {
    let themeMode: ModelAppThemeMode
    let useDarkSystemBars: Bool
    let onThemeModeChanged: (ModelAppThemeMode) -> Void
    let onDarkSystemBarsChanged: (Bool) -> Void

    func makeUIViewController(context: Context) -> StatusBarHostViewController {
        #if DEBUG
        let isDebugBuild = true
        #else
        let isDebugBuild = false
        #endif
        let host = StatusBarHostViewController()
        weak var weakHost = host
        let composeVC = MainViewControllerKt.MainViewController(
            isDebugBuild: isDebugBuild,
            onThemeModeChanged: { mode in
                let update = {
                    weakHost?.applyThemeMode(mode)
                    onThemeModeChanged(mode)
                }
                if Thread.isMainThread {
                    update()
                } else {
                    DispatchQueue.main.async(execute: update)
                }
            },
            onDarkSystemBarsChanged: { darkBackground in
                let useLight = darkBackground.boolValue
                let update = {
                    weakHost?.useLightStatusBarContent = useLight
                    onDarkSystemBarsChanged(useLight)
                }
                if Thread.isMainThread {
                    update()
                } else {
                    DispatchQueue.main.async(execute: update)
                }
            }
        )
        host.attachChild(composeVC)
        return host
    }

    func updateUIViewController(_ uiViewController: StatusBarHostViewController, context: Context) {
        uiViewController.useLightStatusBarContent = useDarkSystemBars
        uiViewController.applyThemeMode(themeMode)
    }
}

struct ContentView: View {
    @State private var themeMode: ModelAppThemeMode = .system
    @State private var useDarkSystemBars: Bool = false

    var body: some View {
        ComposeView(
            themeMode: themeMode,
            useDarkSystemBars: useDarkSystemBars,
            onThemeModeChanged: { nextMode in
                if themeMode != nextMode {
                    themeMode = nextMode
                }
            },
            onDarkSystemBarsChanged: { nextUseDark in
                if useDarkSystemBars != nextUseDark {
                    useDarkSystemBars = nextUseDark
                }
            }
        )
        .ignoresSafeArea(.all)
    }
}
