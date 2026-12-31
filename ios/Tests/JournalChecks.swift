import Foundation
import CryptoKit

@main
struct JournalChecks {
    static func main() throws {
        var log = Account(name: "Practice", currency: "GBP", ending: "1234")
        precondition(log.parse(" -5,20 ") == -520 && log.parse("4.568") == nil)
        precondition(log.parse("92233720368547758.08") == nil && log.parse("-92233720368547758.08") == .min)
        for input in ["", " ", "1.2.3", ".", "1.", "-", "4e5", "1 000.77", "1,000.77"] {
            precondition(log.parse(input) == nil)
        }
        precondition(Account(name: "A", currency: "JPY", ending: "").parse("1.1") == nil)
        precondition(Account(name: "A", currency: "KWD", ending: "").parse("1.123") == 1123)
        log.record(1, at: Date(timeIntervalSince1970: 86399))
        log.record(2, at: Date(timeIntervalSince1970: 86400))
        log.record(3, at: Date(timeIntervalSince1970: 86401))
        precondition(log.entries.map(\.minor) == [3, 1])
        for i in 2...40 {
            log.record(Int64(i), at: Date(timeIntervalSince1970: Double(i * 2 * 86400)))
        }
        precondition(log.entries.count == 30 && log.entries.last?.minor == 11)
        precondition(log.window(days: 7).count == 4 && log.window(days: 14).count == 7)
        let value = Journal(nickname: "Example", country: "GB", accounts: [log])
        let key = SymmetricKey(size: .bits256)
        let sealed = try value.sealed(with: key)
        let opened = try Journal.open(sealed, with: key)
        precondition(value == opened)
        precondition((try? Journal.open(sealed, with: SymmetricKey(size: .bits256))) == nil)
        var changed = sealed
        changed[20] ^= 1
        precondition((try? Journal.open(changed, with: key)) == nil)
        // An account saved before the country and code were kept still opens.
        let older = try JSONDecoder().decode(Account.self, from: Data(#"{"id":"5F0B3B1C-0000-4000-8000-000000000001","name":"A","currency":"GBP","ending":"","entries":[]}"#.utf8))
        precondition(older.country == nil && older.code == nil && older.title == "A")
        try directory()
        // Calendar days in India: 23:30 and 00:30 are an hour apart but on different days.
        var india = Calendar(identifier: .gregorian)
        india.timeZone = TimeZone(identifier: "Asia/Kolkata")!
        let late = Entry(date: Date(timeIntervalSince1970: 1_798_653_600), minor: 1)
        precondition(late.saved(now: late.date, calendar: india) == "Saved today")
        precondition(late.saved(now: late.date + 3_600, calendar: india) == "Saved yesterday. Add today’s balance.")
        precondition(late.saved(now: late.date + 3 * 86_400, calendar: india) == "Saved 3 days ago. Add today’s balance.")
        precondition(late.saved(now: late.date - 86_400, calendar: india) == "Saved today")
        print("Passed amounts, precision, UTC replacement, gaps, retention, windows, encrypted storage round trip and the bank directory")
    }

    // The same cases as DirectoryTest.kt in the Android app. Run from the ios directory.
    static func directory() throws {
        let banks = try JSONDecoder().decode([String: [String]].self, from: Data(contentsOf: URL(fileURLWithPath: "AsOf/Banks.json")))
        let english = Locale(identifier: "en")
        func title(_ code: String) -> String { english.localizedString(forRegionCode: code) ?? code }
        func found(_ region: String, _ query: String) -> [String] {
            Directory.search(banks, region: region, query: query, title: title).map(\.id)
        }
        precondition(Set(Directory.ifsc.values) == Set(banks["IN"] ?? []))
        precondition(found("IN", "") == (banks["IN"] ?? []).map { "IN/" + $0 })
        precondition(found("IN", "h").allSatisfy { $0.hasPrefix("IN/") })
        precondition(found("IN", "hdfc").first == "IN/HDFC Bank" && found("IN", "sbi").first == "IN/State Bank of India")
        precondition(found("IN", "utib").first == "IN/Axis Bank")
        let hsbc = found("IN", "hsbc")
        precondition(["GB/HSBC UK", "HK/HSBC", "MX/HSBC", "MT/HSBC Malta"].allSatisfy(hsbc.contains) && Set(hsbc).count == hsbc.count)
        precondition(found("IN", "bbva").last == "TR/Garanti BBVA")
        precondition(found("GB", "hdfc0abc123") == ["IN/HDFC Bank"] && found("IN", "ABCD0ABC123").isEmpty)
        precondition(found("GB", "boa") == ["MA/Bank of Africa", "US/Bank of America"])
        precondition(found("GB", "credit agricole") == ["FR/Crédit Agricole"])
        precondition(found("AQ", "starl") == ["GB/Starling Bank"] && found("IN", "zzzz").isEmpty)
        precondition(Directory.ifscCode("IN", "hdfc 0abc123") == "HDFC0ABC123" && Directory.ifscCode("US", "HDFC0ABC123").isEmpty)

        let regions = ["IN", "GB", "US", "DE", "FR", "JP", "AQ"]
        precondition(Directory.countries(matching: "", in: regions, title: title) == regions)
        precondition(Directory.countries(matching: " UK ", in: regions, title: title).first == "GB")
        precondition(Directory.countries(matching: "in", in: regions, title: title).first == "IN")
        precondition(Directory.countries(matching: "🇮🇳", in: regions, title: title) == ["IN"])
        precondition(Directory.countries(matching: "United States", in: regions, title: title).first == "US")
        precondition(Directory.countries(matching: "Atlantis", in: regions, title: title).isEmpty)
        precondition(Directory.flag("IN") == "🇮🇳" && Directory.initials("Bank of America") == "BA")

        // Every bank icon in the asset catalog belongs to a listed bank, under the name the app looks up.
        let icons = try FileManager.default.contentsOfDirectory(atPath: "AsOf/Assets.xcassets").filter { $0.hasPrefix("bank_") }
        let listed = Set(banks.flatMap { country, names in names.map { Directory.icon(country: country, name: $0) + ".imageset" } })
        precondition(icons.count >= 300 && icons.allSatisfy(listed.contains))
        precondition(Directory.icon(country: "TR", name: "Ziraat Bankası") == "bank_tr_ziraatbankas")

        func valid(_ region: String, _ raw: String, _ pick: String = "") -> Bool {
            Directory.issue(region: region, code: Directory.clean(raw), pick: pick, title: title) == nil
        }
        precondition(valid("IN", "hdfc 0abc123", "HDFC Bank") && !valid("IN", "SBIN0123456", "HDFC Bank"))
        precondition(!valid("IN", "HDFC1123456") && !valid("IN", "HDFC012345") && valid("IN", "ABCD0ABC123"))
        precondition(valid("GB", "00-11-22") && valid("AU", "012-345") && valid("CA", "12345-678"))
        precondition(valid("US", "012345678") && !valid("US", "01234567"))
        precondition(valid("DE", "abcddeff") && valid("DE", "abcddeff123") && !valid("FR", "ABCDDEFF"))

        precondition(Array(Directory.currencies(for: "IN", in: regions).prefix(4)) == ["INR", "USD", "EUR", "GBP"])
        precondition(Array(Directory.currencies(for: "GB", in: regions).prefix(3)) == ["GBP", "USD", "EUR"])
        precondition(Directory.currencies(for: "IN", in: regions).contains("JPY"))
        precondition(Set(Directory.currencies(for: "IN", in: regions)).count == Directory.currencies(for: "IN", in: regions).count)
    }
}
