# AsOf for Android

Use fictional data only. The APK is a locally signed test build, **AsOf Demo** (`org.balanceproof.connect`). It upgrades previous test installs signed with the same key. Every balance comes from a connection. There is no manual entry.

The country picker, directory and [bank icons](LOGOS.md) are local. No provider is called while browsing. The directory is a shortlist, and most banks in it cannot be connected yet.

AsOf runs on Android 11 or newer with a screen lock enabled. It stores the profile and up to 30 daily readings per account on the device. Removing the app erases the local history. Manual logs saved by earlier versions stay encrypted on the phone and are no longer shown. Deleting the profile erases them.

Use **Hide** on the dashboard or in history to conceal balances across screens and restarts. **View history** opens the account’s readings. Charts end on the most recent entry and the line breaks across missing days.

## Store listing draft

The [English listing and artwork](fastlane/metadata/android/en-US/) are drafts for review before publication.

## Build and test

Use JDK 17 and the Android SDK with platform 36 installed. Set `ANDROID_HOME` to the SDK directory. Run these commands from `android/`.

```sh
./gradlew :connect:testDemoDebugUnitTest :connect:lintDemoDebug :connect:assembleDemoDebug
```

Install the APK from `connect/build/outputs/apk/demo/debug/`. It supports the practice bank, SimpleFIN and bunq. To enable the gateway-backed sandbox options, supply the hostname of your configured [sandbox service](../README.md#sandbox-configuration).

```sh
./gradlew :connect:assembleDemoRelease -PstarlingSandboxHost=your-sandbox.example.org
```

The release variant uses the local debug signing identity for testing. Keep provider secrets on the server. Only the gateway hostname is compiled into the app.

## App Links

Register `https://HOST/callback` for Starling, `https://HOST/truelayer/callback` for TrueLayer and `https://HOST/finverse/callback` for Finverse. Supply the same host to Gradle and the gateway. The service exposes `starling_site/assetlinks.json` at `/.well-known/assetlinks.json`. This file contains the SHA-256 signing certificate fingerprint of the distributed demo APK. For your own deployment, replace the fingerprint with the one from `apksigner verify --print-certs` on your APK. Never upload a signing key. Use a dedicated release identity before distributing a public build.

Choose **United Kingdom → Starling Bank**. Leave the reference blank for all authorized GBP accounts or enter a sandbox account UUID. Matching an eight-digit number requires enabling **Name, number and sort code**. Select **Request connection** to approve in the browser. The number is never an authorization credential. For TrueLayer choose **Mock Bank**. For Finverse choose **Singapore** or **Hong Kong**, then **Finverse Test Bank**. If Android does not open the app directly, use **Open AsOf** in Chrome on the same phone. Unlock the app and tap **Finish connecting**. Start over if the app is recreated, the request is cancelled, or five minutes elapse. A browser denial never initiates a token exchange.

Starling requests `account-list:read` and `balance:read` by default. Enable `account-identifier:read` and `account-holder-name:read` on the sandbox application to support the optional details switch. **Show details** reads directly from Starling after consent. History can request additional consent for the same account without replacing the log. The gateway receives a consent flag. Matching uses only approved accounts on the phone. AsOf retains the account UUID with the encrypted connection and does not save the matching input. With the switch on, each fetched balance is saved and sealed with the holder’s name, account number and sort code as Starling returned them.

## Try the practice bank

1. Confirm the suggested device region or tap **Change**. The country picker uses Android’s country list and needs no GPS access.
2. Create a local profile and unlock with your device credentials.
3. On **Choose a bank**, switch the bank country independently of the profile. Two letters or more also search other countries. In India, a whole IFSC such as the synthetic `HDFC0ABC123` finds its bank. A bank that cannot be connected says so.
4. Open **Test connections → Practice bank → Start demo**.

The [data flow guide](../README.md#what-leaves-the-phone) explains which connections contact a backend.

## Emulator tests

The unit tests use fixtures. The optional instrumented storage tests require a fresh, disposable emulator and the `newTrial=yes` instrumentation argument. They create and erase a test profile.

The UI smoke test in `tools/connect-smoke.py` expects a dedicated fresh AVD named `AlertsTrial` under `android/.local/avd`, running on port 5584 with AsOf installed. Build with a sandbox host to exercise the request form. Run `python3 tools/connect-smoke.py` from this directory. It sets a temporary emulator PIN, exercises the country picker, bank search and the practice bank, saves a sealed export and reads it with `verify_seal.py`. It then deletes the test profile and clears the PIN. Never run it on a personal device.
