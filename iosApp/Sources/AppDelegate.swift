import UIKit
import UserNotifications
import VdvoemApp
import WidgetKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    var window: UIWindow?
    private var widgetSnapshotObserver: NSObjectProtocol?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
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

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        // При синхронизации сердечки приходят именно в активное приложение.
        completionHandler([.banner, .list, .sound])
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
