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
        print("Passed amounts, precision, UTC replacement, gaps, retention, windows and encrypted storage round trip")
    }
}
