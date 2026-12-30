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
}

struct Account: Codable, Identifiable, Equatable {
    var id = UUID()
    let name: String
    let currency: String
    let ending: String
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
