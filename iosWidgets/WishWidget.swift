import SwiftUI
import UIKit
import WidgetKit

struct WishWidgetView: View {
    let entry: SnapshotEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(WidgetCopy.wish, systemImage: "heart")
                .font(.headline)
                .foregroundStyle(.tint)

            if let title = entry.snapshot.wishOfDayTitle {
                Text(title)
                    .font(.title3.weight(.semibold))
                    .lineLimit(4)
                    .minimumScaleFactor(0.8)
            } else {
                Text(WidgetCopy.noWishes)
                    .font(.body)
                    .foregroundStyle(.secondary)
                    .lineLimit(3)
            }
            Spacer(minLength: 0)
        }
        .padding()
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .vdvoemWidgetBackground()
        .widgetURL(URL(string: "vdvoem://wishes"))
        .accessibilityElement(children: .combine)
        .accessibilityLabel(entry.snapshot.wishOfDayTitle ?? WidgetCopy.noWishes)
    }
}

struct VdvoemWishWidget: Widget {
    static let kind = "app.vdvoem.widget.wish"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: SnapshotTimelineProvider()) { entry in
            WishWidgetView(entry: entry)
        }
        .configurationDisplayName(LocalizedStringKey(WidgetCopy.wish))
        .description(LocalizedStringKey(WidgetCopy.wishDescription))
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
