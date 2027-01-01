# AsOf for iPhone

This is a native SwiftUI pilot for iOS 17 and later. It has no bank connections, network service, cloud sync or third-party packages. The Android demo and the website waitlist are separate.

## Open the app

Open `AsOf.xcodeproj` with Xcode 16 or newer. Select the shared AsOf scheme and an iPhone destination. For a device build select your signing team and a bundle identifier available to that team. The checked-in identifier is a development default. Use a passcode-enabled test device and fictional data.

## Local journal

**The app is paused until it can connect to a bank.** Balances come only from a bank, never from typing, and no connection exists on iPhone yet. The app can create a local profile and search the offline bank directory, and choosing a bank says it is not connected yet.

The directory and the search rules are the same as in the Android app. Both apps show the same bank icons, and initials for a bank that has none. `python3 ios/bank-icons.py` copies the icons from the Android app. The model keeps the latest 30 recorded UTC days for each account, and a second reading on one day replaces the first. The eye control remembers your choice across launches.

AsOf asks for device authentication when creating or reopening a journal. It clears the session in the background. It stores an encrypted file in Application Support, excludes the journal directory from backup, and stores the key in the device keychain with passcode protection. Removing the device passcode can make the journal unreadable. Deleting the app discards its journal. There is no recovery service.

## Verification

From this directory, run the model checks with the Swift command-line tools on macOS.

```sh
swiftc -swift-version 6 -parse-as-library AsOf/Journal.swift Tests/JournalChecks.swift -o /tmp/asof-journal-checks
/tmp/asof-journal-checks
```

With full Xcode installed, check an unsigned simulator build using the command below.

```sh
xcodebuild -project AsOf.xcodeproj -scheme AsOf -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

Before distributing the pilot, check device authentication and cancellation, background privacy, large text, VoiceOver, amount masking, relaunch and deletion on a passcode-enabled iPhone. The checks here cover the data model, encryption and the bank directory rules, and `DirectoryTest.kt` in the Android app compares both bank lists and their icons. The screens have only been type-checked against the macOS SDK, not built for iOS or run. The app still needs device verification.
