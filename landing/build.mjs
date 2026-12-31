import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises';
import { questions } from './questions.mjs';

function origin(value, name) {
  const url = new URL(value);
  const local = ['localhost', '127.0.0.1'].includes(url.hostname);
  if (url.href !== url.origin + '/' || !/^[a-z0-9.-]+$/.test(url.hostname) ||
      (url.protocol !== 'https:' && !(local && url.protocol === 'http:'))) {
    throw new Error(name + ' must be a bare HTTPS origin or a local development origin');
  }
  return url.origin;
}

const { SITE_ORIGIN, VERCEL_PROJECT_PRODUCTION_URL, VERCEL_ENV } = process.env;
const productionHost = VERCEL_PROJECT_PRODUCTION_URL && 'https://' + VERCEL_PROJECT_PRODUCTION_URL;
const site = origin(SITE_ORIGIN || productionHost || 'http://127.0.0.1:4173', 'SITE_ORIGIN');
const local = ['127.0.0.1', 'localhost'].includes(new URL(site).hostname);
const indexable = !local && (!VERCEL_ENV || VERCEL_ENV === 'production');
if (VERCEL_ENV === 'production' && local) throw new Error('Production requires a public SITE_ORIGIN');

// A hosted build without a server credential should never invite a failed signup.
const waitlistOpen = !VERCEL_ENV || Boolean(process.env.SUPABASE_DB_PASSWORD &&
  process.env.SUPABASE_DB_PASSWORD !== '[YOUR-DATABASE-PASSWORD]');
const name = 'AsOf';
const repository = 'https://github.com/unabrijed/asof';
const title = `${name} — See your last saved bank balance offline`;
const description = 'Bank app down? AsOf shows the last balance you entered by hand and when you saved it, even offline. ' +
  (waitlistOpen ? 'Join the waitlist for Android and iPhone launch updates.' : 'Keep an encrypted record on your phone.');
const home = site + '/';
const socialFile = waitlistOpen ? 'brand/social-waitlist.png' : 'brand/social.png';
const social = home + socialFile;
const socialAlt = 'AsOf — Bank app down? See your last saved balance offline. A sample shows £4,862.40 saved on 24 December at 08:14.' +
  (waitlistOpen ? ' Join the waitlist.' : '');
const schema = {
  '@context': 'https://schema.org',
  '@graph': [
    {
      '@type': 'WebSite', '@id': home + '#website', url: home,
      name, description, inLanguage: 'en-GB'
    },
    {
      '@type': 'WebPage', '@id': home + '#page', url: home, name: title,
      description, inLanguage: 'en-GB', isPartOf: { '@id': home + '#website' },
      mainEntity: { '@id': home + '#app' }, image: social,
      hasPart: { '@id': home + '#faq' }
    },
    {
      '@type': 'MobileApplication', '@id': home + '#app', name, url: home,
      description: questions[0].answer, applicationCategory: 'FinanceApplication',
      logo: home + 'brand/icon-512.png', inLanguage: 'en-GB',
      operatingSystem: 'Android 11 or later', softwareRequirements: 'Device screen lock',
      image: home + 'brand/icon-512.png', headline: 'Your balance, offline.',
      softwareHelp: { '@id': home + '#faq' }, sameAs: repository,
      featureList: ['Manual balance entry', 'Offline history for 30 recorded days', 'On-device encryption']
    },
    {
      '@type': 'FAQPage', '@id': home + '#faq', url: home + '#faq', name: name + ' questions',
      mainEntity: questions.map(({ id, title, answer }) => ({
        '@type': 'Question', url: home + '#' + id, name: title,
        acceptedAnswer: { '@type': 'Answer', text: answer }
      }))
    }
  ]
};

const faq = questions.map(({ id, title, answer, link }) => {
  const extra = link ? ` <a href="${link.path}">${link.label}</a>.`
    : ['waitlist-privacy', 'iphone', 'android'].includes(id) && waitlistOpen ? ' <a href="#waitlist" data-join>Join the waitlist</a>.'
    : '';
  return `<details id="${id}">
          <summary>${title}</summary>
          <p>${answer}${extra}</p>
        </details>`;
}).join('\n        ');

const paperTitle = 'AsOf whitepaper — A balance record you can check without the bank';
const paperDescription = 'How AsOf seals each saved balance so anyone can check, offline, that nothing was changed later. What is built, what is not, and what it cannot prove.';
const brandTitle = 'AsOf brand — Logos, colours and name';
const brandDescription = 'Download the AsOf wordmark and symbol, and see the colours, type and how to write the name.';
const tokens = {
  brandTitle, brandDescription,
  home, title, description, social, socialAlt, faq, repository, paperTitle, paperDescription,
  waitlistHidden: waitlistOpen ? '' : 'hidden',
  waitlistNote: waitlistOpen ? 'Android &amp; iPhone launch emails.' : 'Waitlist opens soon.',
  schema: JSON.stringify(schema).replaceAll('<', '\\u003c'),
  robots: indexable ? 'index,follow,max-image-preview:large' : 'noindex,nofollow'
};
const page = async file => (await readFile('src/' + file, 'utf8')).replace(/\{\{(\w+)\}\}/g, (_, key) => {
  if (!Object.hasOwn(tokens, key)) throw new Error('Unknown template token ' + key);
  return tokens[key];
});
const html = await page('index.html');

await mkdir('dist/brand', { recursive: true });
const files = ['style.css', 'preview.js', 'mark.svg', 'site.webmanifest',
  'brand/apple-touch-icon.png', 'brand/favicon-48.png', 'brand/icon-192.png',
  'brand/icon-512.png', 'brand/asof.svg', 'brand/asof.png', 'brand/asof-reverse.svg', 'brand/asof-reverse.png',
  'brand/symbol.svg', 'brand/symbol-reverse.svg', 'brand/social.png', ...(waitlistOpen ? [socialFile] : [])];
for (const file of files) await copyFile('src/' + file, 'dist/' + file);

await writeFile('dist/index.html', html);
await writeFile('dist/whitepaper.html', await page('whitepaper.html'));
await writeFile('dist/brand.html', await page('brand.html'));
await writeFile('dist/robots.txt', indexable
  ? `User-agent: *\nAllow: /\nDisallow: /api/\n\nSitemap: ${home}sitemap.xml\n`
  : 'User-agent: *\nDisallow: /\n');
await writeFile('dist/sitemap.xml', `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
  <url><loc>${home}</loc></url>
  <url><loc>${home}whitepaper</loc></url>
  <url><loc>${home}brand</loc></url>
</urlset>
`);
const resources = [
  `- [AsOf](${home})`,
  `- [The problem](${home}#problem)`,
  `- [What we’re building](${home}#next)`,
  `- [How it works](${home}#how)`,
  `- [Whitepaper: sealed balance logs](${home}whitepaper)`,
  ...(waitlistOpen ? [`- [Join the waitlist](${home}#waitlist)`] : []),
  `- [Brand and logos](${home}brand)`,
  `- [AsOf on GitHub](${repository})`
];
await writeFile('dist/llms.txt', [
  '# AsOf', '> ' + questions[0].answer,
  '## Resources',
  [...resources, `- [Full product guide](${home}llms-full.txt)`].join('\n'),
  '## Questions and answers',
  questions.slice(1).map(q => `- [${q.title}](${home}#${q.id}): ${q.answer}`).join('\n')
].join('\n\n') + '\n');

await writeFile('dist/llms-full.txt', [
  '# ' + title,
  '> ' + questions[0].answer,
  '## Product and availability',
  resources.join('\n'),
  ...questions.slice(1).map(({title, answer, link}) => [
    '## ' + title, answer, ...(link ? [`[${link.label}](${site}${link.path})`] : [])
  ].join('\n\n'))
].join('\n\n') + '\n');
