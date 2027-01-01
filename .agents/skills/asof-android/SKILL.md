---
name: asof-android
description: Modify or verify AsOf’s Kotlin and Compose app, bank connections, sealed log, device storage, or pilot APKs.
---

# AsOf Android

Work from `android/` using the included Gradle wrapper, JDK 17 and Android SDK 36. See the [Android guide](../../../android/README.md) for device setup and App Links.

## Pick the affected path

- Start in `connect/src/main/kotlin/proof/connect/`. Follow UI actions from `MainActivity.kt` into `Banks.kt` for connections, `BankDirectory.kt` for search, `Seal.kt` for the sealed log, or `Local.kt` for encrypted storage, deletion and scheduled readings.
- Balances come only from a connection. Never add typed entry.
- Use integer minor units and the currency’s fraction digits. For amount changes, exercise zero and fractional currencies, overprecision, negative amounts and out-of-range input. For history changes, check replacement, a UTC midnight boundary, gaps and the 31st recorded day.
- Preserve existing encrypted records across updates. Check compatibility before changing serialized fields, key aliases or preference names. Test with a disposable profile.
- Review `connect/build.gradle` and both main and demo manifests when changing permissions, dependencies or intents. The app ID is `org.balanceproof.connect`.

## Check the build

```sh
./gradlew :connect:testDemoDebugUnitTest
./gradlew :connect:lintDemoDebug
./gradlew :connect:assembleDemoDebug
```

For permission or packaging changes, inspect the merged manifests or built APKs under `connect/build/outputs/apk/`. App Links need the sandbox DNS hostname in `-PstarlingSandboxHost`, without a scheme or path.

The smoke script changes the emulator PIN and deletes its test profile. Use the dedicated disposable emulator described in the Android guide. Unit tests run without a device.
