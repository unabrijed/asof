# AsOf for Android

Use fictional data only. Both APKs are locally signed test builds. Select the environment at build time. There is no runtime switch.

| Environment | App | Package | Bank access |
| --- | --- | --- | --- |
| `demo` | AsOf Demo | `org.balanceproof.connect` | Real bank directory plus clearly marked test connections. Upgrades previous test installs signed with the same key. |
| `prod` | AsOf | `org.balanceproof.asof` | Real bank directory and offline manual logs only. Separate app storage, no internet permission or OAuth callback. |

The country picker, directory and [bank icons](LOGOS.md) are local. No provider is called while browsing. The directory is a shortlist. You can still enter a bank manually in any country.

AsOf runs on Android 11 or newer with a screen lock enabled. It stores the profile and up to 30 daily readings per log on the device. Removing the app erases the local history. The new production package installs separately. Keep the previous app installed to access journals saved there.

Use **Hide** on the dashboard or in history to conceal balances across screens and restarts. **Add balance** focuses the editor. **View history** opens the same log for reading. Use **±** to change the sign. Manual charts show 7, 14 or 30 UTC days ending on the most recent entry. The line breaks across missing days. The journal lists earlier saved entries below the selected range.

## Store listing draft

The [English listing and artwork](fastlane/metadata/android/en-US/) describe the offline app. They are for review before publication. The demo has separate permissions and capabilities.

## Build and test

Use JDK 17 and the Android SDK with platform 36 installed. Set `ANDROID_HOME` to the SDK directory. Run these commands from `android/`.

```sh
./gradlew :connect:testDemoDebugUnitTest :connect:testProdDebugUnitTest :connect:lintDemoDebug :connect:lintProdDebug :connect:assembleDemoDebug :connect:assembleProdDebug
```

Install either or both APKs from `connect/build/outputs/apk/{demo,prod}/debug/`. Demo supports manual logs, the offline demo, SimpleFIN and bunq. To enable the gateway-backed sandbox options, supply the hostname of your configured [sandbox service](../README.md#sandbox-configuration).

```sh
./gradlew :connect:assembleDemoRelease :connect:assembleProdRelease -PstarlingSandboxHost=your-sandbox.example.org
```

The release variant uses the local debug signing identity for testing. Keep provider secrets on the server. Only the gateway hostname is compiled into the app.

## App Links

Register `https://HOST/callback` for Starling and `https://HOST/truelayer/callback` for TrueLayer. Supply the same host to Gradle and the gateway. The service exposes `starling_site/assetlinks.json` at `/.well-known/assetlinks.json`. This file contains the SHA-256 signing certificate fingerprint of the distributed demo APK. For your own deployment, replace the fingerprint with the one from `apksigner verify --print-certs` on your APK. Never upload a signing key. Use a dedicated release identity before distributing a production build.

In Demo choose **United Kingdom → Starling Bank**. Leave the reference blank for all authorized GBP accounts or enter a sandbox account UUID. Matching an eight-digit number requires enabling **Name, number and sort code**. Select **Request connection** to approve in the browser. The number is never an authorization credential. For TrueLayer choose **Mock Bank**. If Android does not open the app directly, use **Open AsOf** in Chrome on the same phone. Unlock the app and tap **Finish connecting**. Start over if the app is recreated, the request is cancelled, or five minutes elapse. A browser denial never initiates a token exchange.

Starling requests `account-list:read` and `balance:read` by default. Enable `account-identifier:read` and `account-holder-name:read` on the sandbox application to support the optional details switch. **Show details** reads directly from Starling after consent. History can request additional consent for the same account without replacing the log. The gateway receives a consent flag. Matching uses only approved accounts on the phone. AsOf retains the account UUID with the encrypted connection and does not save the matching input. With the switch on, each fetched balance is saved and sealed with the holder’s name, account number and sort code as Starling returned them.

## Try a local log

1. Confirm the suggested device region or tap **Change**. The country picker uses Android’s country list and needs no GPS access.
2. Create a local profile and unlock with your device credentials.
3. On **Choose a bank**, switch the bank country independently of the profile. Search the offline shortlist or choose **Other bank**. Two letters or more also search other countries. A bank picked from another country switches the country.
4. Change the account currency if it differs from the country’s. The list starts with the country’s own, then USD, EUR and GBP, then every other currency.
5. For India, try the synthetic IFSC `HDFC0ABC123`. The prefix suggests a bank. The app checks the format without verifying the branch. Other optional fields include UK sort codes, US routing numbers, Australian BSB, Canadian transit and institution digits and SWIFT/BIC.
6. Choose **Save bank**, enter an amount and tap **Save balance**. A second entry on the same UTC day replaces the first. **Remove bank and history** deletes the manual log.

In Demo, for simulated automatic readings, open **Test connections → Practice bank → Start demo**. The [data flow guide](../README.md#what-leaves-the-phone) explains which connections contact a backend.

## Emulator tests

The unit tests use fixtures. The optional instrumented storage tests require a fresh, disposable emulator and the `newTrial=yes` instrumentation argument. They create and erase a test profile.

The UI smoke test in `tools/connect-smoke.py` expects a dedicated fresh AVD named `AlertsTrial` under `android/.local/avd`, running on port 5584 with AsOf installed. Build Demo with a sandbox host to exercise the request form. Run `python3 tools/connect-smoke.py` for Demo or `ASOF_ENV=prod python3 tools/connect-smoke.py` for Production from this directory. It sets a temporary emulator PIN, exercises the country picker, a bank from another country, the currency choice, manual logging and the offline demo. In Demo it also saves a sealed export and reads it with `verify_seal.py`. It then deletes the test profile and clears the PIN. Never run it on a personal device.
