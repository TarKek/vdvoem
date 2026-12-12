import SwiftUI
import UIKit
import WidgetKit

struct CalendarWidgetView: View {
    let entry: SnapshotEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(WidgetCopy.calendar, systemImage: "calendar")
                .font(.headline)
                .foregroundStyle(.tint)

            if let title = entry.snapshot.nextCalendarEvent {
                Text(title)
                    .font(.title3.weight(.semibold))
                    .lineLimit(2)
                    .minimumScaleFactor(0.8)
                if let days = entry.snapshot.remainingDays {
                    Text(WidgetCopy.remainingDays(days))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            } else {
                Text(WidgetCopy.noEvents)
                    .font(.body)
                    .foregroundStyle(.secondary)
                    .lineLimit(3)
            }
            Spacer(minLength: 0)
        }
        .padding()
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .vdvoemWidgetBackground()
        .widgetURL(URL(string: "vdvoem://calendar"))
        .accessibilityElement(children: .combine)
        .accessibilityLabel(accessibilityLabel)
    }

    private var accessibilityLabel: String {
        guard let title = entry.snapshot.nextCalendarEvent else { return WidgetCopy.noEvents }
        if let days = entry.snapshot.remainingDays {
            return "\(title), \(WidgetCopy.remainingDays(days))"
        }
        return title
    }
}

struct VdvoemCalendarWidget: Widget {
    static let kind = "app.vdvoem.widget.calendar"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: SnapshotTimelineProvider()) { entry in
            CalendarWidgetView(entry: entry)
        }
        .configurationDisplayName(LocalizedStringKey(WidgetCopy.calendar))
        .description(LocalizedStringKey(WidgetCopy.calendarDescription))
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
