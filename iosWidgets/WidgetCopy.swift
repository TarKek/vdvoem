import Foundation

enum WidgetCopy {
    static var isRussian: Bool {
        Locale.current.languageCode?.lowercased().hasPrefix("ru") == true
    }

    static var calendar: String { isRussian ? "Календарь" : "Calendar" }
    static var calendarDescription: String {
        isRussian ? "Ближайшее событие пары" : "Your next shared event"
    }
    static var cycle: String { isRussian ? "Цикл" : "Cycle" }
    static var cycleDescription: String {
        isRussian ? "День и фаза цикла" : "Cycle day and phase"
    }
    static var wish: String { isRussian ? "Желание дня" : "Wish of the day" }
    static var wishDescription: String {
        isRussian ? "Одно желание пары на сегодня" : "One shared wish for today"
    }

    static var noEvents: String {
        isRussian ? "Нет ближайших событий" : "No upcoming events"
    }
    static var noCycle: String {
        isRussian ? "Отметьте начало месячных" : "Mark the start of a period"
    }
    static var noWishes: String {
        isRussian ? "Пока нет желаний" : "No wishes yet"
    }

    static func remainingDays(_ value: Int64) -> String {
        switch value {
        case 0: return isRussian ? "Сегодня" : "Today"
        case 1: return isRussian ? "Завтра" : "Tomorrow"
        default:
            return isRussian ? "Через \(value) дн." : "In \(value) days"
        }
    }

    static func cycleDay(_ value: Int) -> String {
        isRussian ? "День цикла \(value)" : "Cycle day \(value)"
    }

    static func phase(_ raw: String) -> String {
        guard isRussian else {
            switch raw {
            case "PERIOD": return "Period"
            case "FOLLICULAR": return "Follicular phase"
            case "OVULATION": return "Ovulation"
            case "LUTEAL": return "Luteal phase"
            default: return raw.capitalized
            }
        }
        switch raw {
        case "PERIOD": return "Месячные"
        case "FOLLICULAR": return "Фолликулярная фаза"
        case "OVULATION": return "Овуляция"
        case "LUTEAL": return "Лютеиновая фаза"
        default: return raw
        }
    }

    static func nextPeriod(_ isoDate: String) -> String {
        let parser = DateFormatter()
        parser.locale = Locale(identifier: "en_US_POSIX")
        parser.calendar = Calendar(identifier: .gregorian)
        parser.timeZone = TimeZone(secondsFromGMT: 0)
        parser.dateFormat = "yyyy-MM-dd"
        guard let date = parser.date(from: isoDate) else { return isoDate }

        let formatter = DateFormatter()
        formatter.locale = Locale.current
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateStyle = .medium
        formatter.timeStyle = .none
        return formatter.string(from: date)
    }
}
