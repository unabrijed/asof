---
name: asof-brand
description: Apply AsOf’s monochrome visual identity and voice across logos, launcher artwork, product copy, social cards and Android store listing drafts.
---

# AsOf identity

Use **AsOf** for the product and **AsOf Demo** for the test app. The product headline is **Your balance, offline.** Pair it with a plain description of what the user can do, such as “Read your last saved balance even when your bank’s app is down.”

Use black and white, quiet greys, generous spacing and clear type. Reserve colour for meaningful exceptions such as original bank logos. The dotted A is the first letter in the wordmark. Use the standalone symbol only when the wordmark is absent. The [identity sheet](../../../landing/src/brand/identity.png) shows the light and dark versions.

## Update the affected surfaces

| Surface | Source and checks |
| --- | --- |
| Logo and wordmark | `landing/src/mark.svg` and `landing/src/brand/`. Match the outlined Inter Bold lettering and test both backgrounds. |
| Website and sharing | Check the favicon, touch icon, manifest icons and 1200 × 630 `social.png` against the HTML and `landing/build.mjs` asset list. The demo embeds its own mark and favicon in `starling_site/index.html`. |
| Android launcher | Check `android/connect/src/main/res/drawable/` and `mipmap-anydpi/asof.xml`. Keep the adaptive and monochrome foreground clear of launcher masks. |
| Store draft | [English listing](../../../android/fastlane/metadata/android/en-US/) includes the title, short and full descriptions, 512 × 512 icon and 1024 × 500 feature graphic. Describe the test app as it is. Never mention typing a balance. |

When changing claims, compare the visible copy, FAQ, metadata and affected guides to the app’s actual behavior. Keep private pilot availability clear. Avoid promises of live balances, guaranteed access, cloud recovery or public store availability. Preserve technical identifiers when changing display names.
