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

    static func currency(for region: String) -> String {
        Locale(identifier: "en_" + region).currency?.identifier ?? "USD"
    }
}

struct Dashboard: View {
    @Environment(Session.self) private var session
    @State private var adding = false
    @State private var editing = false
    @State private var path: [UUID] = []
    @State private var focusEntry = false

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
                        Text(Catalog.title(journal.country) + "  ·  Offline").foregroundStyle(.secondary)
                        if journal.accounts.isEmpty {
                            VStack(alignment: .leading, spacing: 14) {
                                Image(systemName: "book.closed").font(.title)
                                Text("Your first balance").font(.title2.bold())
                                Text("Choose a bank and enter an amount. You’ll see the date you saved it here.")
                                    .foregroundStyle(.secondary)
                            }.snapshot()
                        }
                        ForEach(journal.accounts) { account in
                            VStack(alignment: .leading, spacing: 12) {
                                Label(account.title, systemImage: "building.columns").font(.headline)
                                if let last = account.entries.first {
                                    Amount(account: account, entry: last)
                                    if !session.hidden && account.entries.count > 1 {
                                        Trend(entries: account.window(days: 30), days: 30)
                                    }
                                } else {
                                    Text("No entries yet").foregroundStyle(.secondary)
                                }
                                ViewThatFits(in: .horizontal) {
                                    HStack { actions(for: account) }.fixedSize(horizontal: true, vertical: false)
                                    VStack { actions(for: account) }
                                }.frame(maxWidth: .infinity)
                            }.snapshot()
                        }
                        Button("Choose a bank") { adding = true }
                            .buttonStyle(Pill(primary: journal.accounts.isEmpty))
                        Label("Encrypted on this device", systemImage: "lock")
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
                    AddBank(country: journal.country) { id in
                        focusEntry = false
                        path.append(id)
                    }.privacyScreen()
                }
                .navigationDestination(for: UUID.self) { id in
                    if let account = session.journal?.accounts.first(where: { $0.id == id }) {
                        History(account: account, startEditing: focusEntry)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func actions(for account: Account) -> some View {
        Button("Add balance") {
            focusEntry = true
            path.append(account.id)
        }.buttonStyle(Pill())
        if !account.entries.isEmpty {
            Button("View history") {
                focusEntry = false
                path.append(account.id)
            }.buttonStyle(Pill(primary: false))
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
                    Text("The country sets the default for new banks. Existing currencies stay the same.")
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

struct Suggestion: Identifiable {
    let country: String
    let name: String
    var id: String { country + "/" + name }
}

struct AddBank: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State private var country: String
    @State private var currency: String
    @State private var bank = ""
    @State private var ending = ""
    let onAdd: (UUID) -> Void

    init(country: String, onAdd: @escaping (UUID) -> Void) {
        _country = State(initialValue: country)
        _currency = State(initialValue: Catalog.currency(for: country))
        self.onAdd = onAdd
    }

    private var name: String { bank.trimmingCharacters(in: .whitespacesAndNewlines) }
    // The selected country first. Two letters or more also search every other listed country.
    private var suggestions: [Suggestion] {
        let local = (Catalog.banks[country] ?? []).filter { name.isEmpty || $0.localizedStandardContains(name) }
            .map { Suggestion(country: country, name: $0) }
        guard name.count >= 2 else { return local }
        return local + Catalog.banks.keys.filter { $0 != country }
            .sorted { Catalog.title($0).localizedStandardCompare(Catalog.title($1)) == .orderedAscending }
            .flatMap { region in
                (Catalog.banks[region] ?? []).filter { $0.localizedStandardContains(name) }
                    .map { Suggestion(country: region, name: $0) }
            }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    CountryMenu(code: $country).onChange(of: country) { _, newValue in
                        // A bank picked from another country brings its country with it. Keep the name.
                        if !(Catalog.banks[newValue] ?? []).contains(name) { bank = "" }
                        ending = ""
                        currency = Catalog.currency(for: newValue)
                    }
                    TextField("Bank name", text: $bank)
                    Picker("Currency", selection: $currency) {
                        ForEach(Locale.commonISOCurrencyCodes.sorted(), id: \.self) { Text($0).tag($0) }
                    }
                    TextField("Last 4 digits (optional)", text: $ending)
                        #if os(iOS)
                        .keyboardType(.numberPad)
                        #endif
                        .onChange(of: ending) { _, digits in
                            ending = String(digits.filter { $0.isASCII && $0.isNumber }.prefix(4))
                        }
                } footer: {
                    if !ending.isEmpty && ending.count != 4 {
                        Text("Enter all four digits or leave this field blank.")
                    } else if name.count > 80 {
                        Text("Use up to 80 characters for the bank name.")
                    } else {
                        Text("Check the currency before saving. No bank is contacted. You’ll enter your balance next.")
                    }
                }
                if !suggestions.isEmpty {
                    Section("Banks") {
                        ForEach(suggestions) { suggestion in
                            Button {
                                country = suggestion.country
                                bank = suggestion.name
                            } label: {
                                HStack {
                                    Text(suggestion.name)
                                    Spacer()
                                    if suggestion.country != country {
                                        Text(Catalog.title(suggestion.country)).foregroundStyle(.secondary)
                                    } else if name == suggestion.name { Image(systemName: "checkmark") }
                                }.frame(minHeight: 40)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Choose a bank")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save bank") {
                        let account = Account(name: name, currency: currency, ending: ending)
                        if session.update({ $0.accounts.append(account) }) {
                            dismiss()
                            onAdd(account.id)
                        }
                    }.disabled(name.isEmpty || name.count > 80 || (!ending.isEmpty && ending.count != 4))
                }
            }
        }
    }
}
