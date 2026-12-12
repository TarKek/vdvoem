import Foundation

/// The versioned JSON contract written by composeApp's IosWidgetRefresher.
struct WidgetSnapshot: Codable {
    let schemaVersion: Int
    let generatedAt: Int64
    let nextCalendarEvent: String?
    let remainingDays: Int64?
    let cyclePhase: String?
    let cycleDay: Int?
    let nextPeriod: String?
    let wishOfDayTitle: String?

    static let empty = WidgetSnapshot(
        schemaVersion: 1,
        generatedAt: 0,
        nextCalendarEvent: nil,
        remainingDays: nil,
        cyclePhase: nil,
        cycleDay: nil,
        nextPeriod: nil,
        wishOfDayTitle: nil
    )

    static let preview = WidgetSnapshot(
        schemaVersion: 1,
        generatedAt: 0,
        nextCalendarEvent: "Наша годовщина",
        remainingDays: 2,
        cyclePhase: "FOLLICULAR",
        cycleDay: 8,
        nextPeriod: "2026-12-21",
        wishOfDayTitle: "Ужин вместе"
    )
}
