import WidgetKit
import SwiftUI
import UIKit

struct VdvoemWidgetBackground: ViewModifier {
    func body(content: Content) -> some View {
        if #available(iOS 17.0, *) {
            content.containerBackground(for: .widget) {
                Color(.systemBackground)
            }
        } else {
            content.background(Color(.systemBackground))
        }
    }
}

extension View {
    func vdvoemWidgetBackground() -> some View {
        modifier(VdvoemWidgetBackground())
    }
}

@main
struct VdvoemWidgets: WidgetBundle {
    var body: some Widget {
        VdvoemCalendarWidget()
        VdvoemCycleWidget()
        VdvoemWishWidget()
    }
}
