---
name: hardbound-landing
description: Build or change AsOf’s public landing page, interactive phone preview, SEO, the waitlist, FAQ answers, social metadata, or shared site deployment configuration.
---

# AsOf landing page

Work in `landing/` with Node.js 22.9 or later. See the [landing guide](../../../landing/README.md) for hosting settings.

## Choose the source

- Edit `src/index.html`, `src/style.css` and `src/preview.js` for the layout and interactive example. The chart uses fictional GBP amounts in pence. Keep the sample consistent with the browser demo when changing shared examples.
- Edit `questions.mjs` for visible answers, FAQ structured data and `llms.txt`. Keep existing question IDs stable for inbound links. Put the direct answer first and distinguish saved entries from current bank data.
- Update `build.mjs` for canonical URLs, JSON-LD, robots, sitemap and the list of published assets. Check `src/site.webmanifest` separately. Make changes in source because builds regenerate `dist/`.
- Deploy from the repository root. Use /demo and /demo#history for the fictional journal. SITE_ORIGIN controls public metadata. Keep local and preview builds out of search. Preserve the sandbox callback host and Android App Links.
- Keep waitlist writes in `api/waitlist.js` and `lib/waitlist.js`. Production uses the Supabase pooler. Keep credentials in the server environment. Test locally with the isolated database in `waitlist.test.mjs` and verify the hosted fallback when the password is missing.

## Verify

```sh
npm ci
npm test
npm run dev
```

Set up the root Python virtual environment for the integrated demo. Open [the local preview](http://127.0.0.1:4173/) at narrow phone and desktop widths. Check menu and pilot dialog keyboard behavior, balance visibility, chart ranges, direct FAQ links and the demo destination as relevant.

For metadata changes, check the generated HTML, manifest, social image, sitemap and plain text answers against the visible page. The build tests use temporary production and preview configurations without publishing anything.
