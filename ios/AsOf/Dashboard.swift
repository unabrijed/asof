import SwiftUI

enum Catalog {
    static func title(_ code: String) -> String {
        Locale.current.localizedString(forRegionCode: code) ?? code
    }

    static let regions = Locale.Region.isoRegions.map(\.identifier)
        .filter { $0.count == 2 }
        .sorted { title($0).localizedStandardCompare(title($1)) == .orderedAscending }

    static let banks: [String: [String]] = {
        guard let file = Bundle.main.url(forResource: "Banks", withExtension: "json"),
              let data = try? Data(contentsOf: file),
              let result = try? JSONDecoder().decode([String: [String]].self, from: data) else { return [:] }
        return result
    }()
}

struct Dashboard: View {
    @Environment(Session.self) private var session
    @State private var adding = false
    @State private var editing = false
    @State private var path: [UUID] = []

    var body: some View {
        NavigationStack(path: $path) {
            if let journal = session.journal {
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        HStack {
                            Text("Your journal").font(.largeTitle.bold()).tracking(-1)
                            Spacer()
                            if !journal.accounts.isEmpty { VisibilityControl() }
                        }
                        Text(Directory.flag(journal.country) + "  " + Catalog.title(journal.country) + "  ·  Offline")
                            .foregroundStyle(.secondary)
                        // A flag tells the same bank name apart once a log is from another country.
                        let abroad = Set(journal.accounts.map { $0.country ?? journal.country } + [journal.country]).count > 1
                        if journal.accounts.isEmpty {
                            VStack(alignment: .leading, spacing: 14) {
                                Image(systemName: "book.closed").font(.title)
                                Text("Your first balance").font(.title2.bold())
                                Text("Connect a bank to save your balance. If the bank goes down, open AsOf to read it.")
                                    .foregroundStyle(.secondary)
                            }.snapshot()
                        }
                        ForEach(journal.accounts) { account in
                            VStack(alignment: .leading, spacing: 12) {
                                HStack(spacing: 12) {
                                    BankMark(country: account.country ?? journal.country, name: account.name)
                                    Text((abroad ? Directory.flag(account.country ?? journal.country) + "  " : "") + account.title)
                                        .font(.headline)
                                }
                                if let last = account.entries.first {
                                    Amount(account: account, entry: last)
                                    Text(last.saved()).font(.footnote)
                                    if !session.hidden && account.entries.count > 1 {
                                        Trend(entries: account.window(days: 30), days: 30)
                                    }
                                } else {
                                    Text("No balance yet.").foregroundStyle(.secondary)
                                }
                                Button("View history") { path.append(account.id) }.buttonStyle(Pill(primary: false))
                            }.snapshot()
                        }
                        Button("Choose a bank") { adding = true }
                            .buttonStyle(Pill(primary: journal.accounts.isEmpty))
                        Label("Encrypted on this device. Times are local.", systemImage: "lock")
                            .font(.footnote).foregroundStyle(.secondary)
                    }.padding(20)
                }
                .background(Color.canvas)
                .toolbar {
                    ToolbarItem(placement: .principal) { Brand() }
                    ToolbarItem(placement: .primaryAction) {
                        Button("Profile", systemImage: "person.crop.circle") { editing = true }
                    }
                }
                .sheet(isPresented: $editing) { Profile(journal: journal).privacyScreen() }
                .sheet(isPresented: $adding) {
                    BankPicker(country: journal.country).privacyScreen()
                }
                .navigationDestination(for: UUID.self) { id in
                    if let account = session.journal?.accounts.first(where: { $0.id == id }) {
                        History(account: account)
                    }
                }
            }
        }
    }
}

struct Profile: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State private var deleting = false
    @State private var country: String
    @State private var nickname: String

    init(journal: Journal) {
        _country = State(initialValue: journal.country)
        _nickname = State(initialValue: journal.nickname)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    CountryMenu(code: $country)
                    TextField("Nickname (optional)", text: $nickname)
                } footer: {
                    Text("The country sets which banks are listed first.")
                }
                Button("Lock journal") { session.lock() }
                Button("Delete profile and all records", role: .destructive) { deleting = true }
            }
            .navigationTitle("Your profile")
            .confirmationDialog("Erase your profile and every entry from this iPhone?", isPresented: $deleting, titleVisibility: .visible) {
                Button("Erase from phone", role: .destructive) { session.erase() }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if session.update({ profile in
                            profile.nickname = String(nickname.prefix(32))
                            profile.country = country
                        }) { dismiss() }
                    }
                }
            }
        }
    }
}

// The bank's icon in a tile, or its initials when the app has no icon for it. The Android app shows the same tile.
struct BankMark: View {
    let country: String
    let name: String
    var body: some View {
        let icon = Directory.icon(country: country, name: name)
        let found = bundled(icon)
        RoundedRectangle(cornerRadius: 12).fill(found ? Color.white : Color.primary.opacity(0.1)).frame(width: 42, height: 42)
            .overlay {
                if found { Image(icon).resizable().scaledToFit().frame(width: 30, height: 30) }
                else { Text(Directory.initials(name)).font(.subheadline.weight(.semibold)) }
            }
            .overlay { RoundedRectangle(cornerRadius: 12).stroke(Color.primary.opacity(0.08)) }
            .accessibilityHidden(true)
    }
}

#if canImport(UIKit)
private func bundled(_ asset: String) -> Bool { UIImage(named: asset) != nil }
#else
private func bundled(_ asset: String) -> Bool { NSImage(named: asset) != nil }
#endif

// No bank connects on iPhone yet, so choosing one only says so. Balances are never typed in.
struct BankPicker: View {
    @Environment(\.dismiss) private var dismiss
    @State private var country: String
    @State private var query = ""
    @State private var picked: Suggestion?

    init(country: String) { _country = State(initialValue: country) }

    private var hits: [Suggestion] {
        Directory.search(Catalog.banks, region: country, query: query, title: Catalog.title)
    }

    var body: some View {
        NavigationStack {
            List {
                Section { CountryMenu(label: "Bank country", code: $country) }
                Section {
                    if hits.isEmpty {
                        Text(query.trimmingCharacters(in: .whitespaces).isEmpty
                             ? "No listed banks yet." : "No banks found.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(hits) { hit in
                        Button { picked = hit } label: {
                            HStack(spacing: 13) {
                                BankMark(country: hit.country, name: hit.name)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(hit.name).fontWeight(.medium)
                                    if hit.country != country {
                                        Text(Directory.flag(hit.country) + "  " + Catalog.title(hit.country))
                                            .font(.caption).foregroundStyle(.secondary)
                                    }
                                }
                                Spacer()
                            }.frame(minHeight: 44)
                        }
                    }
                }
            }
            .searchable(text: $query, prompt: country == "IN" ? "Bank name or IFSC" : "Search banks")
            .onChange(of: country) { _, _ in query = "" }
            .navigationTitle("Choose a bank")
            .alert("\(picked?.name ?? "") isn’t connected yet.", isPresented: Binding(
                get: { picked != nil }, set: { if !$0 { picked = nil } }
            )) { Button("OK") { } }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
    }
}
