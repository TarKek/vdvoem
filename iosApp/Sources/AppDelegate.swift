import UIKit
import VdvoemApp
import WidgetKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private var widgetSnapshotObserver: NSObjectProtocol?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        // Install before MainViewController starts the shared repository collector.
        widgetSnapshotObserver = NotificationCenter.default.addObserver(
            forName: Notification.Name("app.vdvoem.widget.snapshotDidChange"),
            object: nil,
            queue: .main
        ) { _ in
            WidgetCenter.shared.reloadAllTimelines()
        }
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = MainViewControllerKt.MainViewController()
        self.window = window
        window.makeKeyAndVisible()
        return true
    }

    func applicationDidBecomeActive(_ application: UIApplication) {
        WidgetCenter.shared.reloadAllTimelines()
    }

    func applicationWillTerminate(_ application: UIApplication) {
        if let observer = widgetSnapshotObserver {
            NotificationCenter.default.removeObserver(observer)
            widgetSnapshotObserver = nil
        }
        MainViewControllerKt.stopIosWidgetRefresher()
    }
}
