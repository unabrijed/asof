import SwiftUI
import LocalAuthentication

@MainActor @Observable
final class Session {
    private let vault = Vault()
    private var authentication: LAContext?
    private(set) var journal: Journal?
    private(set) var working = false
    private(set) var hasProfile = false
    var hidden = UserDefaults.standard.bool(forKey: "hideBalances") {
        didSet { UserDefaults.standard.set(hidden, forKey: "hideBalances") }
    }
    var failure: String?

    init() { hasProfile = vault.exists }

    func unlock(creating profile: Journal? = nil) async {
        guard !working, journal == nil else { return }
        let context = LAContext()
        authentication = context
        working = true
        defer {
            working = false
            authentication = nil
        }
        do {
            let approved = try await context.evaluatePolicy(.deviceOwnerAuthentication,
                localizedReason: profile == nil ? "Unlock your offline journal" : "Protect your new journal")
            guard approved, authentication === context else { return }
            if let profile {
                try vault.write(profile, creating: true)
                hasProfile = true
                journal = profile
            } else {
                journal = try vault.read()
            }
        } catch {
            guard authentication === context else { return }
            failure = error is LAError ? "Use your device passcode or biometrics to continue." :
                "Couldn’t open the journal. Check your device passcode and available storage."
        }
    }

    func lock() {
        authentication?.invalidate()
        authentication = nil
        journal = nil
        failure = nil
    }

    @discardableResult
    func update(_ change: (inout Journal) -> Void) -> Bool {
        guard var next = journal else { return false }
        change(&next)
        do {
            try vault.write(next)
            journal = next
            return true
        } catch {
            failure = "Changes weren’t saved. Check your device lock and free space, then try again."
            return false
        }
    }

    func erase() {
        guard journal != nil else { return }
        do {
            try vault.erase()
            hasProfile = false
            lock()
        } catch {
            failure = "The journal couldn’t be removed."
        }
    }
}

@main
struct AsOfApp: App {
    @State private var session = Session()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Group {
                if session.journal != nil {
                    Dashboard()
                } else {
                    Start()
                }
            }
            .tint(.primary)
            .privacyScreen()
            .environment(session)
            .onChange(of: phase) { _, newPhase in
                if newPhase == .background { session.lock() }
            }
        }
    }
}

private struct PrivacyScreen: ViewModifier {
    @Environment(\.scenePhase) private var phase
    @Environment(Session.self) private var session

    func body(content: Content) -> some View {
        content.overlay {
            if phase != .active {
                Color.canvas.ignoresSafeArea().overlay { Brand() }
            }
        }
        .alert("AsOf", isPresented: Binding(
            get: { session.failure != nil },
            set: { if !$0 { session.failure = nil } }
        )) {
            Button("OK") { session.failure = nil }
        } message: {
            Text(session.failure ?? "")
        }
    }
}

extension View {
    func privacyScreen() -> some View { modifier(PrivacyScreen()) }

    func snapshot() -> some View {
        padding(20).frame(maxWidth: .infinity, alignment: .leading)
            .background(LinearGradient(colors: [Color(white: 0.06), Color(white: 0.16)],
                                       startPoint: .topLeading, endPoint: .bottomTrailing),
                        in: .rect(cornerRadius: 22))
            .environment(\.colorScheme, .dark)
    }

    func panel() -> some View {
        padding(18).frame(maxWidth: .infinity, alignment: .leading)
            .background(.background, in: .rect(cornerRadius: 22))
            .overlay(RoundedRectangle(cornerRadius: 22).stroke(.primary.opacity(0.07)))
    }
}

extension Color {
    static var canvas: Color {
        #if os(iOS)
        Color(uiColor: UIColor { traits in traits.userInterfaceStyle == .dark ? .black : UIColor(white: 0.97, alpha: 1) })
        #else
        Color(nsColor: .windowBackgroundColor)
        #endif
    }
}

struct Brand: View {
    var body: some View {
        Image("Wordmark").resizable().scaledToFit().frame(width: 72, height: 23)
            .accessibilityLabel("AsOf")
    }
}

struct Pill: ButtonStyle {
    var primary = true
    @Environment(\.isEnabled) private var enabled
    @Environment(\.colorScheme) private var scheme
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.body.weight(.semibold))
            .padding(.horizontal, 16).frame(maxWidth: .infinity, minHeight: 52)
            .foregroundStyle(primary ? (scheme == .dark ? Color.black : Color.white) : Color.primary)
            .background(primary ? Color.primary : Color.primary.opacity(0.07), in: Capsule())
            .opacity(enabled ? (configuration.isPressed ? 0.68 : 1) : 0.4)
    }
}

struct Start: View {
    @Environment(Session.self) private var session
    @State private var nickname = ""
    @State private var country = Locale.current.region?.identifier ?? "US"

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    Brand()
                    Divider()
                    if session.hasProfile {
                        Text("Welcome back").font(.largeTitle.bold()).padding(.top, 36)
                        Text("Unlock to read the last balance you saved on this iPhone.").foregroundStyle(.secondary)
                        Button("Unlock") { Task { await session.unlock() } }
                            .buttonStyle(Pill()).disabled(session.working)
                    } else {
                        VStack(alignment: .leading, spacing: 0) {
                            Text("Your balance,").font(.largeTitle.weight(.medium)).tracking(-1)
                            Text("offline.").font(.system(.largeTitle, design: .serif).italic())
                        }.padding(.top, 20)
                        Text("Save your balance by hand. Read your last entry even when your bank’s app is down.")
                            .foregroundStyle(.secondary)
                        VStack(spacing: 16) {
                            CountryMenu(code: $country)
                            Divider()
                            TextField("Nickname (optional)", text: $nickname).frame(minHeight: 44)
                        }.panel()
                        Button("Create local profile") {
                            let profile = Journal(nickname: String(nickname.trimmingCharacters(in: .whitespacesAndNewlines).prefix(32)), country: country)
                            Task { await session.unlock(creating: profile) }
                        }.buttonStyle(Pill()).disabled(session.working)
                        Text("Private pilot · Use fictional details. Your journal stays on this iPhone. Deleting the app erases it.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    if session.working { ProgressView().frame(maxWidth: .infinity) }
                }.padding(20)
            }.background(Color.canvas)
        }
    }
}

// A row that opens a searchable list of every country, as the Android app's country row does.
struct CountryMenu: View {
    var label = "Country"
    @Binding var code: String
    @State private var open = false

    var body: some View {
        Button { open = true } label: {
            HStack(spacing: 12) {
                Text(Directory.flag(code)).font(.title2)
                VStack(alignment: .leading, spacing: 2) {
                    Text(label).font(.caption).foregroundStyle(.secondary)
                    Text(Catalog.title(code)).fontWeight(.medium).foregroundStyle(.primary)
                }
                Spacer()
                Text("Change").font(.subheadline.weight(.medium)).foregroundStyle(.primary)
            }.frame(minHeight: 44).contentShape(.rect)
        }
        .buttonStyle(.plain)
        .sheet(isPresented: $open) { CountryList(selected: $code).privacyScreen() }
    }
}

struct CountryList: View {
    @Binding var selected: String
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""

    var body: some View {
        let found = Directory.countries(matching: query, in: Catalog.regions, title: Catalog.title)
        NavigationStack {
            List(found, id: \.self) { code in
                Button {
                    selected = code
                    dismiss()
                } label: {
                    HStack(spacing: 12) {
                        Text(Directory.flag(code))
                        Text(Catalog.title(code)).foregroundStyle(.primary)
                        Spacer()
                        if code == selected { Image(systemName: "checkmark") }
                    }.frame(minHeight: 40)
                }
            }
            .overlay { if found.isEmpty { Text("No countries found.").foregroundStyle(.secondary) } }
            .searchable(text: $query, prompt: "Search country or code")
            .navigationTitle("All countries")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
    }
}
