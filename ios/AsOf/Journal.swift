import Foundation
import CryptoKit

struct Journal: Codable, Equatable {
    var nickname: String
    var country: String
    var accounts: [Account] = []

    func sealed(with key: SymmetricKey) throws -> Data {
        let box = try AES.GCM.seal(JSONEncoder().encode(self), using: key)
        guard let data = box.combined else { throw CocoaError(.fileWriteUnknown) }
        return data
    }

    static func open(_ data: Data, with key: SymmetricKey) throws -> Journal {
        let bytes = try AES.GCM.open(AES.GCM.SealedBox(combined: data), using: key)
        return try JSONDecoder().decode(Journal.self, from: bytes)
    }
}

struct Entry: Codable, Equatable, Identifiable {
    let date: Date
    let minor: Int64
    var id: Int { Int(floor(date.timeIntervalSince1970 / 86_400)) }

    // How old the entry is on the phone's calendar, and what to do about it. savedWhen in ManualLog.kt matches.
    func saved(now: Date = .now, calendar: Calendar = .current) -> String {
        let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: date), to: calendar.startOfDay(for: now)).day ?? 0
        if days <= 0 { return "Saved today" }
        return (days == 1 ? "Saved yesterday" : "Saved \(days) days ago") + ". Add today’s balance."
    }
}

struct Account: Codable, Identifiable, Equatable {
    var id = UUID()
    let name: String
    let currency: String
    let ending: String
    // Absent on accounts saved before the bank's country and code were kept.
    var country: String?
    var code: String?
    private(set) var entries: [Entry] = []

    var title: String { ending.isEmpty ? name : "\(name)  ·  ••\(ending)" }

    mutating func record(_ minor: Int64, at date: Date = .now) {
        let entry = Entry(date: date, minor: minor)
        entries.removeAll { $0.id == entry.id }
        entries.append(entry)
        entries.sort { $0.date > $1.date }
        if entries.count > 30 { entries.removeLast(entries.count - 30) }
    }

    func window(days: Int) -> [Entry] {
        guard let latest = entries.first else { return [] }
        return Array(entries.prefix { latest.id - $0.id < days })
    }

    static func scale(for currency: String) -> Int {
        let format = NumberFormatter()
        format.locale = Locale(identifier: "en_US")
        format.numberStyle = .currency
        format.currencyCode = currency
        return format.maximumFractionDigits
    }

    func parse(_ raw: String) -> Int64? {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let negative = text.hasPrefix("-")
        let parts = text.dropFirst(negative ? 1 : 0).split(
            omittingEmptySubsequences: false, whereSeparator: { $0 == "." || $0 == "," })
        let digits = Self.scale(for: currency)
        guard (1...2).contains(parts.count), parts.allSatisfy({
            !$0.isEmpty && $0.allSatisfy { $0.isASCII && $0.isNumber }
        }) else { return nil }
        let fraction = parts.count == 2 ? String(parts[1]) : ""
        guard fraction.count <= digits else { return nil }
        let zeros = String(repeating: "0", count: digits - fraction.count)
        return Int64((negative ? "-" : "") + String(parts[0]) + fraction + zeros)
    }

    func amount(_ minor: Int64) -> String {
        let scale = Self.scale(for: currency)
        let number = NSDecimalNumber(mantissa: minor.magnitude, exponent: Int16(-scale), isNegative: minor < 0)
        let format = NumberFormatter()
        format.numberStyle = .decimal
        format.minimumFractionDigits = scale
        format.maximumFractionDigits = scale
        return currency + " " + (format.string(from: number) ?? number.stringValue)
    }
}

struct Suggestion: Identifiable, Hashable {
    let country: String
    let name: String
    var id: String { country + "/" + name }
}

// The bank directory rules. They mirror BankDirectory.kt in the Android app, and DirectoryTest.kt there
// compares both lists, so the two apps find the same banks for the same search.
enum Directory {
    static let ifsc = [
        "SBIN": "State Bank of India", "HDFC": "HDFC Bank", "ICIC": "ICICI Bank",
        "UTIB": "Axis Bank", "KKBK": "Kotak Mahindra Bank", "PUNB": "Punjab National Bank",
        "BARB": "Bank of Baroda", "CNRB": "Canara Bank", "UBIN": "Union Bank of India",
        "IDFB": "IDFC FIRST Bank", "INDB": "IndusInd Bank", "YESB": "YES BANK",
        "FDRL": "Federal Bank", "BKID": "Bank of India", "IDIB": "Indian Bank",
        "IOBA": "Indian Overseas Bank", "CBIN": "Central Bank of India", "IBKL": "IDBI Bank",
        "AUBL": "AU Small Finance Bank", "RATN": "RBL Bank", "SIBL": "South Indian Bank"
    ]

    static func flag(_ code: String) -> String {
        String(String.UnicodeScalarView(code.unicodeScalars.compactMap { UnicodeScalar(0x1F1E6 + $0.value - 65) }))
    }

    // Letters and digits only, without accents or case.
    static func fold(_ text: String) -> String {
        String(String.UnicodeScalarView(text.decomposedStringWithCanonicalMapping.unicodeScalars.filter {
            switch $0.properties.generalCategory {
            case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber: return true
            default: return false
            }
        })).lowercased()
    }

    static func initials(_ name: String) -> String {
        String(name.split(separator: " ").filter { $0 != "of" }.compactMap(\.first).prefix(2)).uppercased()
    }

    static func countries(matching query: String, in regions: [String], title: (String) -> String) -> [String] {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if term.isEmpty { return regions }
        let key = fold(term)
        let exact = key == "uk" ? "GB" : key == "usa" ? "US" : key.uppercased()
        let found = regions.filter { $0 == exact || flag($0) == term || (!key.isEmpty && fold(title($0)).contains(key)) }
        return found.filter { $0 == exact } + found.filter { $0 != exact }
    }

    enum Code {
        case ifsc, routing, sort, bsb, transit, bic

        var label: String {
            switch self {
            case .ifsc: "IFSC code"
            case .routing: "ABA routing number"
            case .sort: "Sort code"
            case .bsb: "BSB"
            case .transit: "Transit and institution"
            case .bic: "SWIFT / BIC"
            }
        }
        var hint: String {
            switch self {
            case .ifsc: "4 letters, 0, then 6 letters or digits"
            case .routing: "9 digits"
            case .sort, .bsb: "6 digits"
            case .transit: "5 branch digits, then 3 institution digits"
            case .bic: "8 or 11 letters or digits"
            }
        }
        var pattern: String {
            switch self {
            case .ifsc: "[A-Z]{4}0[A-Z0-9]{6}"
            case .routing: "[0-9]{9}"
            case .sort, .bsb: "[0-9]{6}"
            case .transit: "[0-9]{8}"
            case .bic: "[A-Z0-9]{4}[A-Z]{2}[A-Z0-9]{2}([A-Z0-9]{3})?"
            }
        }
        var numeric: Bool { self != .ifsc && self != .bic }
        func matches(_ code: String) -> Bool { code.range(of: "^(" + pattern + ")$", options: .regularExpression) != nil }
    }

    static func code(for region: String) -> Code {
        switch region {
        case "IN": .ifsc
        case "US": .routing
        case "GB": .sort
        case "AU": .bsb
        case "CA": .transit
        default: .bic
        }
    }

    static func clean(_ raw: String) -> String { raw.filter { !$0.isWhitespace && $0 != "-" }.uppercased() }

    // A whole IFSC typed into the search. Empty for anything else.
    static func ifscCode(_ region: String, _ query: String) -> String {
        let code = clean(query)
        return region == "IN" && Code.ifsc.matches(code) ? code : ""
    }

    static func issue(region: String, code: String, pick: String, title: (String) -> String) -> String? {
        if code.isEmpty { return nil }
        let kind = Directory.code(for: region)
        if !kind.matches(code) { return kind.hint }
        if kind == .bic && String(Array(code)[4..<6]) != region { return "Use a BIC for \(title(region))." }
        if kind == .ifsc, !pick.isEmpty, let prefix = ifsc.first(where: { $0.value == pick })?.key, !code.hasPrefix(prefix) {
            return "An IFSC for \(pick) starts with \(prefix)0."
        }
        return nil
    }

    static func choices(_ banks: [String: [String]], region: String, query: String) -> [String] {
        let listed = banks[region] ?? []
        let term = fold(query)
        if term.isEmpty { return listed }
        let whole = ifscCode(region, query)
        if !whole.isEmpty { return [ifsc[String(whole.prefix(4))]].compactMap { $0 } }
        return listed.filter { name in
            let words = name.split(separator: " ")
            func letters(_ parts: [Substring]) -> String { fold(String(parts.compactMap(\.first))) }
            return fold(name).contains(term) || letters(words) == term || letters(words.filter { $0 != "of" }) == term ||
                (region == "IN" && ifsc[term.uppercased()] == name)
        }
    }

    // The selected country first. Two letters or more also search every other listed country,
    // so a bank abroad is found without changing country first.
    static func search(_ banks: [String: [String]], region: String, query: String, title: (String) -> String) -> [Suggestion] {
        let local = choices(banks, region: region, query: query).map { Suggestion(country: region, name: $0) }
        let term = fold(query)
        if term.count < 2 { return local }
        let abroad = banks.keys.filter { $0 != region }.sorted { title($0) < title($1) }
            .flatMap { other in choices(banks, region: other, query: query).map { Suggestion(country: other, name: $0) } }
        return local + abroad.filter { fold($0.name).hasPrefix(term) } + abroad.filter { !fold($0.name).hasPrefix(term) }
    }

    // The asset name of a bank's icon, in ASCII. bank-icons.py writes each asset under the same name.
    static func icon(country: String, name: String) -> String {
        "bank_" + country.lowercased() + "_" + fold(name).filter(\.isASCII)
    }

    static func currency(for region: String) -> String? { Locale(identifier: "en_" + region).currency?.identifier }

    // The country's own currency, then the three most common in foreign-currency accounts, then every currency a country uses.
    static func currencies(for region: String, in regions: [String]) -> [String] {
        var seen = Set<String>()
        return ([currency(for: region), "USD", "EUR", "GBP"].compactMap { $0 } + regions.compactMap(currency).sorted())
            .filter { seen.insert($0).inserted }
    }
}
