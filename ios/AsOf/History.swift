import SwiftUI

struct VisibilityControl: View {
    @Environment(Session.self) private var session
    var body: some View {
        Button {
            session.hidden.toggle()
        } label: {
            Image(systemName: session.hidden ? "eye.slash" : "eye").frame(width: 44, height: 44)
        }.accessibilityLabel(session.hidden ? "Show balances" : "Hide balances")
    }
}

struct Amount: View {
    @Environment(Session.self) private var session
    let account: Account
    let entry: Entry

    var body: some View {
        Text(session.hidden ? "••••••" : account.amount(entry.minor))
            .font(.largeTitle.weight(.semibold)).monospacedDigit().tracking(-1)
            .minimumScaleFactor(0.65).fixedSize(horizontal: false, vertical: true).privacySensitive()
        Text("As of \(entry.date.formatted(date: .abbreviated, time: .shortened))")
            .foregroundStyle(Color(white: 0.82)).font(.footnote)
    }
}

struct Trend: View {
    let entries: [Entry]
    let days: Int

    var body: some View {
        Canvas { context, size in
            guard let last = entries.first,
                  let low = entries.map(\.minor).min(),
                  let high = entries.map(\.minor).max() else { return }
            let spread = NSDecimalNumber(decimal: Decimal(high) - Decimal(low)).doubleValue
            for row in 0...2 {
                var line = Path()
                let y = size.height * CGFloat(row) / 2
                line.move(to: CGPoint(x: 0, y: y))
                line.addLine(to: CGPoint(x: size.width, y: y))
                context.stroke(line, with: .color(.secondary.opacity(0.25)), style: StrokeStyle(lineWidth: 1, dash: [3, 4]))
            }
            var previous: Int?
            var path = Path()
            for entry in entries.reversed() {
                let delta = NSDecimalNumber(decimal: Decimal(entry.minor) - Decimal(low)).doubleValue
                let height = spread == 0 ? 0.5 : delta / spread
                let x = size.width * (1 - CGFloat(last.id - entry.id) / CGFloat(days - 1))
                let point = CGPoint(x: x, y: size.height * (1 - CGFloat(height)))
                if previous == entry.id - 1 { path.addLine(to: point) } else { path.move(to: point) }
                previous = entry.id
                let radius: CGFloat = entry.id == last.id ? 4 : 2
                let dot = CGRect(x: point.x - radius, y: point.y - radius, width: radius * 2, height: radius * 2)
                if entry.id == last.id {
                    context.fill(Path(ellipseIn: dot.insetBy(dx: -5, dy: -5)), with: .color(.white.opacity(0.22)))
                }
                context.fill(Path(ellipseIn: dot), with: .color(.primary))
            }
            context.stroke(path, with: .color(.primary), lineWidth: 2)
        }
        .frame(height: 82).padding(10)
        .accessibilityLabel("\(entries.count) recorded days in the \(days) days ending with the latest entry")
        if let last = entries.first {
            let format = Date.FormatStyle(timeZone: .gmt).day().month(.abbreviated)
            HStack {
                Text(last.date.addingTimeInterval(-Double(days - 1) * 86400).formatted(format))
                Spacer()
                Text("UTC")
                Spacer()
                Text(last.date.formatted(format))
            }.font(.caption).foregroundStyle(Color(white: 0.82))
        }
    }
}

struct History: View {
    let account: Account
    let startEditing: Bool
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State private var days = 30
    @State private var input = ""
    @State private var deleting = false
    @FocusState private var typing: Bool
    @State private var saved = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                if let latest = account.entries.first {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("Last saved").foregroundStyle(.secondary)
                            Spacer()
                            VisibilityControl()
                        }
                        Amount(account: account, entry: latest)
                        if account.entries.count > 1 {
                            if !session.hidden { Trend(entries: account.window(days: days), days: days) }
                            Picker("Days ending on the last entry", selection: $days) {
                                ForEach([7,14,30], id: \.self) { Text("\($0)D").tag($0) }
                            }.pickerStyle(.segmented)
                        }
                    }.snapshot()
                }
                editor
                if !account.entries.isEmpty {
                    let shown = account.window(days: days)
                    rows("Recent entries · UTC", entries: shown)
                    let earlier = Array(account.entries.dropFirst(shown.count))
                    if !earlier.isEmpty { rows("Earlier entries · UTC", entries: earlier) }
                }
                Button("Remove bank and history", role: .destructive) { deleting = true }
                    .frame(maxWidth: .infinity, minHeight: 44)
            }.padding(20)
        }
        .background(Color.canvas)
        .scrollDismissesKeyboard(.interactively)
        .navigationTitle(account.title)
        .task { if startEditing { typing = true } }
        .confirmationDialog("Erase this bank and all its entries?", isPresented: $deleting, titleVisibility: .visible) {
            Button("Erase from phone", role: .destructive) {
                if session.update({ $0.accounts.removeAll { $0.id == account.id } }) { dismiss() }
            }
        }
    }

    private var editor: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text(account.entries.isEmpty ? "Add balance" : "New entry").font(.headline)
                Spacer()
                if account.entries.isEmpty { VisibilityControl() }
            }
            HStack {
                Text(account.currency).fontWeight(.medium)
                Group {
                    if session.hidden {
                        SecureField("Balance", text: $input)
                    } else {
                        TextField("Balance", text: $input)
                    }
                }
                .focused($typing).font(.title2.monospacedDigit()).multilineTextAlignment(.trailing)
                #if os(iOS)
                .keyboardType(.decimalPad)
                #endif
                Button("±") {
                    if input.hasPrefix("-") { input.removeFirst() } else { input = "-" + input }
                }.font(.title2).frame(width: 44, height: 44).accessibilityLabel("Change sign")
            }
            Divider()
            let minor = account.parse(input)
            if minor == nil && !input.isEmpty && input != "-" {
                Text("Enter an amount without grouping and up to \(Account.scale(for: account.currency)) decimal places.").font(.footnote)
            }
            Text("One entry per UTC day. Saving again replaces that day’s balance.")
                .font(.footnote).foregroundStyle(.secondary)
            Button("Save balance") {
                guard let minor else { return }
                if session.update({ journal in
                    if let index = journal.accounts.firstIndex(where: { $0.id == account.id }) {
                        journal.accounts[index].record(minor)
                    }
                }) {
                    input = ""
                    typing = false
                    saved = true
                }
            }.buttonStyle(Pill()).disabled(minor == nil)
            if saved {
                Label("Balance saved on this device.", systemImage: "checkmark.circle")
                    .font(.footnote)
            }
        }.panel()
        .onChange(of: input) { _, value in if !value.isEmpty { saved = false } }
    }

    private func rows(_ title: String, entries: [Entry]) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(title).font(.headline)
            ForEach(entries) { entry in
                Divider()
                ViewThatFits(in: .horizontal) {
                    HStack { date(entry); Spacer(); value(entry) }.fixedSize(horizontal: false, vertical: true)
                    VStack(alignment: .leading) { date(entry); value(entry) }
                }
            }
        }.panel()
    }

    private func date(_ entry: Entry) -> some View {
        Text(entry.date.formatted(Date.FormatStyle(date: .abbreviated, time: .omitted, timeZone: .gmt)))
            .foregroundStyle(.secondary).font(.subheadline).fixedSize()
    }

    private func value(_ entry: Entry) -> some View {
        Text(session.hidden ? "••••••" : account.amount(entry.minor))
            .fontWeight(.medium).monospacedDigit().privacySensitive()
    }
}
