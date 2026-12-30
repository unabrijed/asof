# AsOf landing page

[AsOf](https://asof-balance.vercel.app/) runs as a static website with a same-origin Node function for the Android and iPhone waitlist. The preview chart uses fictional balances and makes no calls to the bank demo.

## Local development

Run these commands from `landing/` with Node.js 22.9 or later.

```sh
npm ci
npm test
npm run dev
```

Open http://127.0.0.1:4173/. Restart the development server after editing the source or local environment. The same server exposes /demo and /checks. Set up the [Python environment](../README.md#local-development) first.

Tests run against isolated in-memory PostgreSQL and need no password. The local form is visible for layout testing without credentials. It reports an error until a real database is configured. To exercise manual submissions use a test database with `WAITLIST_DATABASE_URL` and `SUPABASE_DB_PASSWORD` in an ignored `.env.local`. See [.env.example](.env.example). Running only a static server omits the API.

## Mobile waitlist

Set `SUPABASE_DB_PASSWORD` to the raw database password in **Production** on the Vercel project. Redeploy from the repository root after changing it. The build uses only the presence of the password to switch between the form and “Waitlist opens soon”. Leave production credentials out of preview deployments.

- `api/waitlist.js` accepts JSON POST requests at `/api/waitlist`. The first valid signup initializes `asof_private.waitlist` in a transaction. A waitlist kept under an earlier schema name is renamed in the same transaction, so signups keep their numbers. The configured database role needs permission to create or rename the private schema, table and numbering trigger on first use.
- `lib/waitlist.js` uses the Supabase transaction pooler on port 6543 with verified TLS. `WAITLIST_DATABASE_URL` can override the host, user, port and database without embedding a password. The current pooler needs the Supabase database root certificate in `WAITLIST_DB_CA`. Use the PEM contents with literal newlines or escaped line breaks. Certificate and hostname verification stay enabled.
- The private table contains a normalized unique email address, signup timestamp and stable signup number. Existing rows are numbered in signup order when the schema is upgraded. A database trigger assigns later numbers under a transaction lock, including submissions from older clients. Row level security stays enabled. Keep this schema outside the Supabase Data API. A successful POST returns only `{ "ok": true, "position": 1 }` with the assigned number. Anyone who submits the same address gets the same number, without a new row. There is no GET lookup and the endpoint sends no email.
- To check the count without displaying addresses, run `select count(*) from asof_private.waitlist;` in the Supabase SQL editor after the first signup.

## One deployment

Deploy from the repository root, with the Vercel project root set to the repository root. The root vercel.json runs npm ci and the build in landing/, serves landing/dist and keeps the Python gateway separate from the Node waitlist function. Deploy the whole site together. Keep the previous landing project disconnected from Git to avoid duplicate builds.

| Setting | Use |
| --- | --- |
| SITE_ORIGIN | Public HTTPS origin without a path. Currently https://asof-balance.vercel.app. Set this when moving domains and rebuild the site to update canonical links, social metadata, crawler files and the sitemap. |
| ASOF_HOST | Host registered for sandbox callbacks, asof-balance.vercel.app. The bank registrations and Android demo builds must use the same host. |
| VERCEL_ENV | Vercel sets this automatically. Local and preview builds discourage indexing. |

The landing page links to /demo and /demo#history. The demo links back to /#waitlist. The old demo root redirects to /demo so existing links with #history still work. Bank checks open on the callback origin to keep the two browser windows on the same origin. Callback paths and Android API routes stay unchanged. To change the bank host later, coordinate [provider redirects](../README.md#sandbox-configuration) and [Android App Links](../android/README.md#app-links). Publishing the site does not enable live banking.

Verify the homepage, waitlist validation, demo, history, privacy, terms, /health, /checks and /.well-known/assetlinks.json before promotion. Keep OAuth URLs and credentials out of test output. Leave the submitted sitemap limited to the public homepage.

## Content and identity

Edit `questions.mjs` to change the visible FAQ, JSON-LD answers and the plain text guides together. The build publishes a linked index at `/llms.txt` and the full answers at `/llms-full.txt`. The X large image and Open Graph card use the same 1200 × 630 artwork. Keep the distinction between a manual entry and a live balance explicit. The Android app is in testing. There is no public store offer or rating to publish.

The app tile is `src/mark.svg`. Use the dotted A in `src/brand/symbol.svg` without a background, or `src/brand/asof.svg` for the full wordmark. Both have white versions with the `-reverse` suffix. The [identity sheet](src/brand/identity.png) shows its use on light and dark backgrounds. The [social image](src/brand/social.png) is 1200 × 630. The wordmark uses outlined Inter Bold lettering. The Android adaptive icon uses the same dotted A with extra room for launcher masks. Only web assets on the build list are published.

Use [the X profile cover](src/brand/x-cover.png) for the 1500 × 500 banner. The X link preview uses [the social card](src/brand/social.png). The profile cover is kept outside the public build.

## Cross-client browser checks

From the repository root, run `node landing/journal.browser.cjs` with Chrome, a resolvable `playwright-core`, the landing dependencies and the project Python virtual environment installed. The script uses the combined local site on port 4173. Use `ASOF_PREVIEWS` to choose where screenshots go. It defaults to the current directory’s `dist/`.

The checks cover the demo tour, the seal check, the demo guide, numbered waitlist confirmations, UTC dates, journal editing, undo, persistent masking, keyboard chart controls, account selection, full history and mocked sandbox results. The screenshot of provider checks uses a mocked response. No live account or mailing list is required.

## Share previews

The public link uses the waitlist card only while signups are enabled. A closed waitlist uses the same balance example without the invitation. To refresh the two 1200 × 630 cards, run `node social.browser.cjs` with Chrome and `playwright-core` available. The script uses the approved wordmark and fictional GBP balance. The site build copies the PNG assets and needs no browser.
