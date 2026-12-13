import Foundation

enum WidgetSnapshotStore {
    static let appGroup = "group.app.vdvoem.shared"
    static let snapshotKey = "vdvoem.widget.snapshot.v1"

    static func load() -> WidgetSnapshot {
        // Do not fall back to UserDefaults.standard: that would cross the App Group
        // privacy boundary and could make an incorrectly signed extension look healthy.
        guard
            FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroup) != nil,
            let defaults = UserDefaults(suiteName: appGroup),
            let raw = defaults.string(forKey: snapshotKey),
            let data = raw.data(using: .utf8),
            let snapshot = try? JSONDecoder().decode(WidgetSnapshot.self, from: data),
            snapshot.schemaVersion == 1
        else {
            return .empty
        }
        return snapshot
    }
}
