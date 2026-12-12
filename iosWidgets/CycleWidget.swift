import SwiftUI
import UIKit
import WidgetKit

struct CycleWidgetView: View {
    let entry: SnapshotEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            Label(WidgetCopy.cycle, systemImage: "circle.dashed")
                .font(.headline)
                .foregroundStyle(.tint)

            if let phase = entry.snapshot.cyclePhase, let day = entry.snapshot.cycleDay {
                Text(WidgetCopy.cycleDay(day))
                    .font(.title3.weight(.semibold))
                    .lineLimit(1)
                Text(WidgetCopy.phase(phase))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
                if let nextPeriod = entry.snapshot.nextPeriod {
                    Text(WidgetCopy.isRussian ? "Следующие: \(WidgetCopy.nextPeriod(nextPeriod))" : "Next: \(WidgetCopy.nextPeriod(nextPeriod))")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
            } else {
                Text(WidgetCopy.noCycle)
                    .font(.body)
                    .foregroundStyle(.secondary)
                    .lineLimit(3)
            }
            Spacer(minLength: 0)
        }
        .padding()
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .vdvoemWidgetBackground()
        .widgetURL(URL(string: "vdvoem://cycle"))
        .accessibilityElement(children: .combine)
        .accessibilityLabel(accessibilityLabel)
    }

    private var accessibilityLabel: String {
        guard let phase = entry.snapshot.cyclePhase, let day = entry.snapshot.cycleDay else {
            return WidgetCopy.noCycle
        }
        return "\(WidgetCopy.cycleDay(day)), \(WidgetCopy.phase(phase))"
    }
}

struct VdvoemCycleWidget: Widget {
    static let kind = "app.vdvoem.widget.cycle"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: SnapshotTimelineProvider()) { entry in
            CycleWidgetView(entry: entry)
        }
        .configurationDisplayName(LocalizedStringKey(WidgetCopy.cycle))
        .description(LocalizedStringKey(WidgetCopy.cycleDescription))
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
