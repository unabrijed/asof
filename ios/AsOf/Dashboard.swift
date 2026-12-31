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
                        Text(Directory.flag(journal.country) + "  " + Catalog.title(journal.country) + "  ·  Offline")
                            .foregroundStyle(.secondary)
                        // A flag tells the same bank name apart once a log is from another country.
                        let abroad = Set(journal.accounts.map { $0.country ?? journal.country } + [journal.country]).count > 1
                        if journal.accounts.isEmpty {
                            VStack(alignment: .leading, spacing: 14) {
                                Image(systemName: "book.closed").font(.title)
                                Text("Your first balance").font(.title2.bold())
                                Text("Choose a bank and save your balance. If your bank goes down, open AsOf to read it.")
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
                                    Text("No balance yet. Add the first one.").foregroundStyle(.secondary)
                                }
                                ViewThatFits(in: .horizontal) {
                                    HStack { actions(for: account) }.fixedSize(horizontal: true, vertical: false)
                                    VStack { actions(for: account) }
                                }.frame(maxWidth: .infinity)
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

struct BankChoice: Hashable {
    let country: String
    let name: String
    let code: String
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

struct AddBank: View {
    @Environment(\.dismiss) private var dismiss
    @State private var country: String
    @State private var query = ""
    @State private var path: [BankChoice] = []
    let onAdd: (UUID) -> Void

    init(country: String, onAdd: @escaping (UUID) -> Void) {
        _country = State(initialValue: country)
        self.onAdd = onAdd
    }

    private var hits: [Suggestion] {
        Directory.search(Catalog.banks, region: country, query: query, title: Catalog.title)
    }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                Section { CountryMenu(label: "Bank country", code: $country) }
                Section {
                    if hits.isEmpty {
                        Text(query.trimmingCharacters(in: .whitespaces).isEmpty
                             ? "No listed banks yet. Enter your bank below." : "No banks found.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(hits) { hit in
                        Button { pick(hit) } label: {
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
                                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                            }.frame(minHeight: 44)
                        }
                    }
                    Button("Other bank  ·  \(Directory.code(for: country).label) or name") {
                        path.append(BankChoice(country: country, name: "", code: ""))
                    }.frame(minHeight: 44)
                }
            }
            .searchable(text: $query, prompt: country == "IN" ? "Bank name or IFSC" : "Search banks")
            .onChange(of: country) { _, _ in query = "" }
            .navigationTitle("Choose a bank")
            .navigationDestination(for: BankChoice.self) { choice in
                BankForm(choice: choice) { id in
                    dismiss()
                    onAdd(id)
                }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
    }

    // A bank from another country brings its country with it. A whole IFSC typed into the search fills the code.
    private func pick(_ hit: Suggestion) {
        path.append(BankChoice(country: hit.country, name: hit.name, code: Directory.ifscCode(hit.country, query)))
        country = hit.country
    }
}

struct BankForm: View {
    @Environment(Session.self) private var session
    let choice: BankChoice
    let onAdd: (UUID) -> Void
    @State private var rawCode: String
    @State private var entered: String?
    @State private var ending = ""
    @State private var currency: String

    init(choice: BankChoice, onAdd: @escaping (UUID) -> Void) {
        self.choice = choice
        self.onAdd = onAdd
        _rawCode = State(initialValue: choice.code)
        _currency = State(initialValue: Directory.currencies(for: choice.country, in: Catalog.regions).first ?? "USD")
    }

    private var kind: Directory.Code { Directory.code(for: choice.country) }
    private var code: String { Directory.clean(rawCode) }
    private var detected: String { kind == .ifsc ? Directory.ifsc[String(code.prefix(4))] ?? "" : "" }
    private var name: String {
        (choice.name.isEmpty ? entered ?? detected : choice.name).trimmingCharacters(in: .whitespacesAndNewlines)
    }
    private var issue: String? { Directory.issue(region: choice.country, code: code, pick: name, title: Catalog.title) }

    var body: some View {
        Form {
            Section {
                TextField(kind.label + " (optional)", text: $rawCode)
                    .autocorrectionDisabled()
                    #if os(iOS)
                    .textInputAutocapitalization(.characters)
                    .keyboardType(kind.numeric ? .numberPad : .asciiCapable)
                    #endif
                    .onChange(of: rawCode) { _, text in rawCode = String(text.prefix(24)) }
            } header: {
                Text(Directory.flag(choice.country) + "  " + Catalog.title(choice.country) + "  ·  Manual log")
            } footer: {
                Text(issue ?? kind.hint).foregroundStyle(issue != nil && code.count >= 6 ? Color.red : Color.secondary)
            }
            Section {
                if choice.name.isEmpty {
                    TextField("Bank name", text: Binding(get: { entered ?? detected }, set: { entered = String($0.prefix(80)) }))
                }
                TextField("Last 4 digits (optional)", text: $ending)
                    #if os(iOS)
                    .keyboardType(.numberPad)
                    #endif
                    .onChange(of: ending) { _, digits in
                        ending = String(digits.filter { $0.isASCII && $0.isNumber }.prefix(4))
                    }
                // The country's own currency comes first, then USD, EUR and GBP, as in the Android app.
                Picker("Currency", selection: $currency) {
                    ForEach(Directory.currencies(for: choice.country, in: Catalog.regions), id: \.self) { Text($0).tag($0) }
                }
            } footer: {
                Text(!ending.isEmpty && ending.count != 4 ? "Enter all four digits or leave this field blank."
                     : "No bank is contacted. You’ll enter your balance next.")
            }
        }
        .navigationTitle(choice.name.isEmpty ? "Other bank" : choice.name)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("Save bank") {
                    let account = Account(name: name, currency: currency, ending: ending, country: choice.country, code: code)
                    if session.update({ $0.accounts.append(account) }) { onAdd(account.id) }
                }.disabled(name.isEmpty || name.count > 80 || issue != nil || (!ending.isEmpty && ending.count != 4))
            }
        }
    }
}
