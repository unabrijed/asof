# AsOf

AsOf saves a person’s bank balance on their phone and seals it, so they can read it and show it when their bank is down. There is an Android pilot and an iPhone app in development. **Your balance, offline.** A saved entry cannot establish a live balance or prove ownership.

## Where to work

Paths below start at the root of `unabrijed/asof`. Follow the relevant project skill for the change.

| Task | Entry points | Skill |
| --- | --- | --- |
| Android app, connections, sealed log, APKs | `android/connect/`, [Android guide](android/README.md) | [asof-android](.agents/skills/asof-android/SKILL.md) |
| Native iPhone app | `ios/AsOf/`, [Swift checks and build](ios/README.md) | SwiftUI, paused until it can connect to a bank |
| Public site, search and answer metadata | `landing/src/`, `landing/build.mjs`, [site guide](landing/README.md) | [asof-landing](.agents/skills/asof-landing/SKILL.md) |
| Browser demo, provider sandbox, App Links | `api/index.py`, `starling_site/`, [service guide](README.md) | [asof-sandbox](.agents/skills/asof-sandbox/SKILL.md) |
| Identity, copy, icons, store listing | `landing/src/brand/`, `android/fastlane/` | [asof-brand](.agents/skills/asof-brand/SKILL.md) |

## Product boundaries

- Balances come only from a bank connection. Never add typed or manual entry, not even as a fallback. `verify_seal.py` rejects it.
- Preserve package IDs, signing identities, stored keys and existing callback hosts through branding changes.
- Each account keeps the latest 30 recorded UTC days. A second reading on the same day replaces the first. Gaps stay blank.
- Deploy the landing page, waitlist, /demo and sandbox gateway together from the repository root. Keep sandbox credentials, callback data and private journals out of the static landing build.
- Use fictional balances and synthetic credentials in fixtures, previews and screenshots. Keep tokens, callback query strings, personal data, signing keys and environment files out of logs, commits and shared artifacts.

## Verification and release

Run the checks in the affected skills. For cross-project changes, test the handoff as well as each side. Report what ran and distinguish local builds from anything published.

Vercel watches `main` for production deployments. A push there can put changes live. Keep publication within the user's requested scope. The Android pilot uses a local debug signing identity even for release builds.
