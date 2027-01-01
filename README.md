<picture>
  <source media="(prefers-color-scheme: dark)" srcset="landing/src/brand/asof-reverse.png">
  <img src="landing/src/brand/asof.png" alt="AsOf" width="158">
</picture>

**Your balance, offline.** Read the last balance saved on your phone and see when it was recorded, even when your bank’s app is down. A saved reading can go stale and cannot prove account ownership.

**Starling Bank is the first integration we’re working to complete.** The immediate goal is to read a simulated GBP balance with permission, save it on Android and reopen it offline. We’re deferring paid services, production onboarding and expansion to other banks. No live customer accounts are connected.

Balances always come from a bank connection. **A balance can never be typed in**, and `verify_seal.py` rejects a log that holds one. The [Android app](android/README.md) is one test build, AsOf Demo, which contacts sandbox providers. The browser preview uses fictional balances.

[Join the waitlist](https://useasof.com/#waitlist) · [Open the interactive preview](https://useasof.com/demo) · [Check the deployed revision](https://useasof.com/health)

## Starling first

**The hosted read works.** Approval, token exchange and **Read balance** complete on [the live checks page](https://useasof.com/checks) with a simulated customer. The same flow in the Android app still needs an end-to-end test.

### Next test in AsOf Demo

1. Create a fictional GBP customer in the [Starling simulator](https://developer.starlingbank.com/). In Android Demo choose **United Kingdom → Starling Bank**. Leave the account reference blank and **Name, number and sort code** off. The first test only needs `account-list:read` and `balance:read`.
2. Tap **Request connection**, approve in Starling, return to the same phone, unlock and tap **Finish connecting** within five minutes. Select the simulated GBP account.
3. Compare the cleared balance with the simulator. Check the effective balance separately if returned. Change the simulated balance and tap **Refresh balance**. Confirm the new reading replaces the same UTC day’s entry.
4. Reopen the app in airplane mode. Check that the last saved amount and receipt time remain visible. A failed refresh must leave both unchanged. Check denial, expiry and a later daily read before calling the integration complete.

### Before connecting customers

Keep paid plans, trials that convert to paid plans and production applications on hold until we revisit the budget. For live access, confirm the customer consent flow, the provider’s fees and minimums, the permitted refresh frequency and whether the phone may retain 30 recorded days after access ends.

[Starling’s production requirements](https://developer.starlingbank.com/faq) cover regulated third parties and approved Marketplace partners. Another option is to evaluate a regulated account information provider such as [Yapily Connect](https://www.yapily.com/product/yapilyconnect). Confirm who provides the service under the [FCA’s agency guidance](https://www.fca.org.uk/firms/agency-models-under-psd2). Never ask customers for personal access tokens. See the [Starling pilot brief](STARLING-PILOT.md) for the questions to ask when funding is available.

[Browse bank data providers by market](#worldwide-bank-data-providers) for future research.

## Signed bunq balances

bunq signs its replies. AsOf Demo stores each signed sandbox reply, and **History → Export signed balance** saves one as a JSON file that somebody else can check.

```sh
python3 verify_bunq.py asof-bunq-2026-12-30.json
```

bunq issues a separate signing key to every installation, so a signature by itself is no evidence: anyone can create a key and sign a file. The verifier uses the installation token in the export to ask bunq over TLS which key it issued. It confirms the balance only if that key matches. Sandbox checks on 30 December 2026 found that the token could read the key and was refused account access.

- **Check the key before an outage.** While bunq is unreachable the verifier reports **NOT CONFIRMED** and exits with 2. A reviewer who confirmed the key earlier can pass its fingerprint with `--pin`.
- **bunq does not sign the time of the reading.** The saved time comes from the phone.
- **The export is private and unencrypted.** It holds the full reply, which can include a name and IBAN, and the installation token. The balance cannot be redacted out of it without breaking the signature.
- **Sandbox only.** The balances and customers are fictional. bunq has [paused creating sandbox users](https://doc.bunq.com/sandbox-users) but existing ones still work, so the app also accepts the key of an existing sandbox user. On 31 December the live sandbox issued a signing key and its signature verified. A complete run with a bunq test account is still to do.

## Sealed log

A sealed log is an append-only chain of signed entries, so a saved balance cannot be changed, removed or reordered later without the check failing. The [whitepaper](https://useasof.com/whitepaper) explains the design and its limits. Its source is `landing/src/whitepaper.html`.

```sh
python3 verify_seal.py asof-sealed-everyday.json
python3 verify_seal.py asof-sealed-everyday.json --pin HEAD
```

- **Three implementations agree.** `verify_seal.py`, `Seal.kt` and the demo’s **Seal** view each read logs the others wrote. `test_verify_seal.py`, `SealTest.kt` and `tests/demo.browser.cjs` hold the cross-checks.
- **AsOf Demo seals every balance it fetches.** The entry names the bank and its country, the service it came through, the amount and the SHA-256 of the stored reply, and says whether the bank signed that reply. It also holds the account holder’s name and the account number when the bank’s reply gave them. Today that is bunq, whose signed reply lists the name and IBAN, Starling, once you allow the name, number and sort code, and the practice bank, which uses a fictional pair. The other connections report neither yet. The signing key is made in the Android Keystore and cannot be exported. **Export sealed balance** writes the whole chain and shows only the chosen reading. It asks first, because the file shows any holder name and account number in full. On an emulator a practice-bank balance was sealed, exported through the system file screen and read by `verify_seal.py`. This has not been run on a physical phone.
- **Typed balances are rejected.** An entry with kind `manual` fails the check. The browser demo seals its fictional balances with a key that lives in the tab.
- **A seal is not the bank’s signature.** It shows the phone recorded this reading and did not change it afterwards. Only bunq signs its replies. Every connection is a sandbox.
- **A seal does not show whose account it is.** The holder and account number are what the bank’s reply said, as the phone recorded it. Unless the bank signed that reply, the phone is the only witness. Nothing shows that the person presenting a log is the holder, so a reviewer still matches the name to an ID. A sealed export shows the name and number in full.
- **An intact log is not a dated log.** The owner can write a new one. Only a head saved earlier, checked with `--pin`, shows that a log was not rewritten or cut short.

## iPhone app

The [iPhone pilot](ios/README.md) is a native SwiftUI implementation in development for iOS 17 and later. It has the bank directory and encrypted history, and cannot connect to a bank yet, so it cannot save a balance.

## Public website

[AsOf](https://useasof.com/) and the [demo](https://useasof.com/demo) share one root Vercel deployment. The landing page is static. The Node [waitlist API](landing/README.md#mobile-waitlist) and Python sandbox run in separate functions. Only the demo can start test bank connections.

## Deployment

The [bank API checks](https://useasof.com/checks) open on the registered callback host. Plaid creates a temporary sandbox item and requests its removal after reading the balance. SimpleFIN uses the developer demo. Starling and TrueLayer require approval in a separate window on the registered callback origin. Confirm **Read balance** in the original tab within five minutes. These checks use synthetic accounts only.

Each successful check returns the amount and currency. The browser keeps results in memory until you clear them or leave. **Download JSON** saves the latest outcome per provider, including untested or unconfigured providers. A setup flag alone never counts as a successful read. Hosting and provider logs can still include request metadata and callback URLs.

Deploy from the repository root using the existing Vercel project. The root configuration builds landing/dist, serves the waitlist at /api/waitlist, and routes the demo, callbacks and App Links to api/index.py. See [deployment settings](landing/README.md#one-deployment) before switching public domains. Git deployments report their first 12 commit characters at /health. Manual CLI builds may report local.

## Local development

Use Python 3.11 or newer. The sandbox gateway runs without a database.

```sh
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements.txt
python -m unittest discover
npm ci --prefix landing
npm run dev --prefix landing
```

Open http://127.0.0.1:4173/ for the homepage or http://127.0.0.1:4173/demo for the fictional journal. The development server starts the Python sandbox on a private loopback port. Use fictional data only.

## What leaves the phone

The profile and balance history stay on the phone. The practice bank runs without a backend.

* **Starling and TrueLayer** return to the phone via HTTPS App Links. The phone holds the pending request in memory for five minutes. AsOf’s gateway validates the request, exchanges the code and refreshes tokens. It saves no pending approvals or tokens. The phone fetches balances directly from the provider.
* **Plaid Sandbox** sends simulated balances through the gateway. The phone stores an encrypted connection handle.
* **SimpleFIN and bunq** communicate directly with the Android app.

If an HTTPS callback opens in the browser, the fallback page offers **Open AsOf**. This request includes the provider’s code or denial and state in its URL. The page removes the query from the current history entry. Browser, hosting and provider logs have separate retention policies. Avoid recording request URLs or bodies. These test flows do not certify account ownership or a real balance.

Demo 0.9 offers optional Starling account matching. With it on, each fetched balance is saved and sealed with the holder’s name, account number and sort code. Enable `account-identifier:read` and `account-holder-name:read` on the Starling sandbox app for this feature. The phone sends only a consent flag to request these extra scopes, then queries Starling directly for them. See [Android setup](android/README.md#app-links).

Use AsOf Demo 0.8 or newer to start a browser approval. Earlier releases can still refresh existing connections. After the demo host change, restart pending approvals and reconnect existing Plaid sandbox accounts.

## Finverse test bank

`/checks` can read one balance from Finverse’s test bank, which covers Singapore and Hong Kong. The gateway asks for that bank by name, rejects any other, and deletes the link and its data after the read. On 1 January 2027 a full run against Finverse signed in to the test bank, read a balance in Hong Kong dollars and deleted the link.

The Android app lists it as **Finverse Test Bank** under Singapore and Hong Kong. It saves the account the customer picks, with its number. It saves the holder’s name only when Finverse gives one name for that account. The test bank gives several, so the name stays blank.

**Finverse links a real bank by asking the customer for their bank login on its own page.** Its servers hold the fetched data until the link is deleted. Finverse can refresh a balance in the background only if it stores that login. AsOf does not ask it to, so every refresh is a new sign-in and there is no daily log.

## Sandbox configuration

The dashboard works without credentials. Use Vercel's environment settings for sandbox credentials and redeploy after changing them. Keep provider settings out of preview deployments and the Git history.

| Provider | Variables | Redirect path |
| --- | --- | --- |
| Plaid | `PLAID_API_ID`, `PLAID_API_SECRET` or `PLAID_CLIENT_ID`, `PLAID_SANDBOX_SECRET` | Simulator, no browser redirect |
| TrueLayer Data v1 | `TRUELAYER_CLIENT_ID`, `TRUELAYER_CLIENT_SECRET` | `/truelayer/callback` |
| Starling | `STARLING_CLIENT_ID`, `STARLING_CLIENT_SECRET` | `/callback` |
| Finverse | `FINVERSE_CLIENT_ID`, `FINVERSE_CLIENT_SECRET` | `/finverse/callback` |

### Developer accounts

| Platform | Sign up or sign in | Used for |
| --- | --- | --- |
| Starling | [developer.starlingbank.com](https://developer.starlingbank.com/signup) | UK sandbox |
| TrueLayer | [console.truelayer.com](https://console.truelayer.com/) | UK sandbox, needs the callback below |
| Plaid | [dashboard.plaid.com](https://dashboard.plaid.com/signup) | Sandbox keys |
| Finverse | [dashboard.finverse.com](https://dashboard.finverse.com/) | Singapore, Hong Kong and Southeast Asia. Test bank only, needs the callback below |
| Setu | [bridge.setu.co](https://bridge.setu.co/v2/signup) | India. Not integrated |
| Lean | [docs.leantech.me](https://docs.leantech.me/) | UAE. Not integrated, Lean opens the account |
| bunq | [bunq.com/developers](https://www.bunq.com/developers), [docs](https://doc.bunq.com/) | New sandbox users are [paused](https://doc.bunq.com/sandbox-users) |
| SimpleFIN | [beta-bridge.simplefin.org](https://beta-bridge.simplefin.org/) | Public demo, no account needed |
| Yapily | [console.yapily.com](https://console.yapily.com/) | Not integrated |
| Tink | [console.tink.com](https://console.tink.com/) | Not integrated |
| Enable Banking | [enablebanking.com](https://enablebanking.com/sign-in/) | Not integrated |
| Google Play | [play.google.com/console](https://play.google.com/console/signup) | Android release |
| Apple | [developer.apple.com](https://developer.apple.com/programs/enroll/) | iPhone release |

For local Plaid tests, put one complete pair of sandbox credentials in `.env` at the repository root and restart the server. Exported Plaid settings take precedence over the file. The original `PLAID_CLIENT_ID` pair wins if both pairs are complete. Vercel uses its own environment settings.

For the hosted demo, register `https://useasof.com/callback` with Starling, `https://useasof.com/truelayer/callback` with TrueLayer and `https://useasof.com/finverse/callback` with Finverse. Compile the same hostname into Android. The gateway uses `ASOF_HOST` or `VERCEL_PROJECT_PRODUCTION_URL`. Configure [Android App Links](android/README.md#app-links) for that host. The health flags describe configuration only.

### Stateless approval

The app creates a fresh PKCE verifier. The gateway accepts its S256 challenge at `/start` and returns an authorization URL, random state and an authenticated, expiring ticket bound to that state, challenge, client and redirect. The app keeps the ticket and verifier out of the browser. It checks the callback host, provider path and state before accepting a single response. After unlock, the user taps **Finish connecting**. The app consumes the request and sends the code, ticket, state and verifier in the HTTPS POST body. The gateway checks the ticket and verifier before contacting the provider. The provider must enforce single-use authorization codes. The gateway has no replay database. Both providers receive PKCE parameters. Confirm provider support and rejection of reused codes before any use beyond sandbox testing.

Use fictional accounts only. The Plaid simulator relays synthetic balances. In-memory usage limits are per function instance. Restrict sandbox access and configure deployment-wide limits before expanding testing. This repository does not include Android builds, private keys or personal account data.

## Worldwide bank data providers

**For later research.** Starling is the only current priority. Android Demo also has test connections for TrueLayer, Plaid, SimpleFIN and bunq. All five use simulated accounts. The directory below includes other banks, intermediaries and national networks to investigate if we expand. Coverage changes by institution, product and account type. A listing implies neither free access nor approval for AsOf.

<details>
<summary>Browse providers by market and check local eligibility</summary>

Reviewed 22 December 2026. Markets are examples. Use the linked directories to find additional participants and confirm current coverage.

| Market | Bank APIs and data providers | What to check for AsOf |
| --- | --- | --- |
| United Kingdom | [Starling](https://developer.starlingbank.com/docs), [Monzo](https://docs.monzo.com/open-banking/), [Revolut](https://developer.revolut.com/docs/api/open-banking), [TrueLayer](https://docs.truelayer.com/docs/data-api-basics), [Yapily](https://status-institutions.yapily.com/), [Moneyhub](https://moneyhub.com/products/data-aggregation/) | Check [Open Banking’s directory](https://www.openbanking.org.uk/regulated-providers/) and confirm the service provider’s permissions. |
| Continental Europe | [Tink](https://tink.com/products/account-aggregation), [Enable Banking](https://enablebanking.com/accounts-api/), [Powens](https://www.powens.com/products/financial-data-aggregation), [finAPI](https://www.finapi.io/en/products/country-coverage/), [Salt Edge](https://www.saltedge.com/products/account_information) | Check account information coverage for each bank and country separately from payment coverage. |
| Netherlands and Nordic countries | [bunq](https://doc.bunq.com/monetary-account), [ABN AMRO](https://developer.abnamro.com/api-products/account-information-psd2/reference-documentation), [Nordea](https://developer.nordeaopenbanking.com/products/accounts-information) | Confirm the bank’s definition of available, booked or current balance before charting it. |
| United States and Canada | [Plaid](https://plaid.com/docs/institutions/), [MX](https://docs.mx.com/), [Flinks](https://docs.flinks.com/guides/getting-started/about-flinks), [SimpleFIN](https://beta-bridge.simplefin.org/search-institutions) | Verify balance coverage by institution and whether a connection permits recurring reads. |
| United States | [Akoya](https://docs.akoya.com/reference/balances), [Teller](https://teller.io/docs/api/), [Mastercard Open Finance](https://www.mastercard.com/us/en/business/open-finance/solutions/data/data-connect.html) | Confirm that the product allows ongoing balance display outside a payment or lending workflow. |
| Brazil | [Belvo](https://developers.belvo.com/products/aggregation_brazil/aggregation-brazil-introduction), [Pluggy](https://docs.pluggy.ai/pt/docs/open-finance/overview) | Check [Open Finance Brasil](https://dados.openfinancebrasil.org.br/) and supported account types. |
| Mexico | [Finerio Connect](https://blog.finerioconnect.com/que-es-la-conexion-a-bancos/), [Syncfy](https://syncfy.com/es/) | Verify whether the bank reports the balance directly. |
| Chile | [Fintoc](https://www.fintoc.com/cl/producto/connections) | Confirm personal account eligibility and whether a balance is available without importing transactions. |
| Nigeria | [Mono](https://docs.mono.co/docs/coverage) | Check the institution list and refresh requirements. |
| South Africa | [truID](https://www.truid.co.za/) | Confirm whether customers can grant ongoing access or only share a statement. |
| Bahrain, Saudi Arabia and UAE | [Tarabut](https://tarabut.com/bh/solutions/connect-insights), [Lean Technologies](https://docs.leantech.me/reference/fetchbalancesv2) | Check local availability and which balance types carry a timestamp. |
| India | [Finvu](https://docs.finvu.in/), [Anumati](https://www.anumati.co.in/how-anumati-works/), Setu AA, CAMSfinserv, OneMoney and other [Sahamati members](https://sahamati.org.in/wp-content/uploads/2026/11/Stewarding-Open-Finance-Sahamati-Annual-Report-2026.pdf#page=46) | Under the [Account Aggregator framework](https://www.financialservices.gov.in/account-aggregator-framework), identify an eligible regulated Financial Information User. Check [participating institutions](https://sahamati.org.in/fip-fiu-in-account-aggregators-ecosystem/). |
| Japan | [Moneytree LINK](https://faq.getmoneytree.com/data-from-moneytree-link) | Verify deposit account coverage and when balances were last updated. |
| South Korea | [KFTC Open Banking](https://openapi.kftc.or.kr/openapi/openbanking/balanceInquiry) | Check eligibility to use the national balance inquiry service. |
| Hong Kong, Singapore, Malaysia, Vietnam and Indonesia | [Finverse](https://www.finverse.com/bank-data-api) | Check individual and business account coverage separately for each bank. |
| Philippines and Indonesia | [Brankas](https://api-reference.brankas.com/) | Confirm customer consent and balance access for the target institution. |
| Australia | [Basiq](https://api.basiq.io/v2.1/reference/accounts), [Fiskil](https://www.fiskil.com/grow/banking-api/open-banking-au/cdr-data-access) | Check the [Consumer Data Right register](https://www.cdr.gov.au/find-a-provider) and permitted uses of saved data. |
| New Zealand | [Akahu](https://www.akahu.nz/products-data) | Check one-time versus ongoing account access and refresh limits. |

</details>
