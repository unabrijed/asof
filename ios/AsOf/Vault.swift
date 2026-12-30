import Foundation
import CryptoKit
import Security

// Only the encryption key goes into Keychain. Removing the app discards the journal.
struct Vault {
    private let file = URL.applicationSupportDirectory
        .appending(path: "Hardbound", directoryHint: .isDirectory)
        .appending(path: "journal.bin")
    private let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "org.balanceproof.hardbound",
        kSecAttrAccount as String: "journal-v1"
    ]

    var exists: Bool { FileManager.default.fileExists(atPath: file.path) }

    private func key(create: Bool = false) throws -> SymmetricKey {
        var lookup = query
        lookup[kSecReturnData as String] = true
        var result: CFTypeRef?
        let status = SecItemCopyMatching(lookup as CFDictionary, &result)
        if status == errSecSuccess, let bytes = result as? Data, bytes.count == 32 {
            return SymmetricKey(data: bytes)
        }
        guard create, status == errSecItemNotFound, !exists else {
            throw CocoaError(.fileReadNoPermission)
        }
        let key = SymmetricKey(size: .bits256)
        var attributes = query
        attributes[kSecAttrAccessible as String] = kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
        attributes[kSecValueData as String] = key.withUnsafeBytes { Data($0) }
        guard SecItemAdd(attributes as CFDictionary, nil) == errSecSuccess else {
            throw CocoaError(.fileWriteNoPermission)
        }
        return key
    }

    func read() throws -> Journal {
        try Journal.open(Data(contentsOf: file), with: key())
    }

    func write(_ value: Journal, creating: Bool = false) throws {
        guard exists == !creating else { throw CocoaError(.fileWriteUnknown) }
        var folder = file.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var flags = URLResourceValues()
        flags.isExcludedFromBackup = true
        try folder.setResourceValues(flags)
        let encrypted = try value.sealed(with: key(create: creating))
        try encrypted.write(to: file, options: [.atomic, .completeFileProtection])
    }

    func erase() throws {
        try FileManager.default.removeItem(at: file)
        SecItemDelete(query as CFDictionary)
    }
}
