import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync, symlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const here = fileURLToPath(new URL('.', import.meta.url));
function build(t, env = {}, failure = false) {
  const cwd = mkdtempSync(join(tmpdir(), 'asof-site-'));
  t.after(() => rmSync(cwd, { recursive: true, force: true }));
  symlinkSync(join(here, 'src'), join(cwd, 'src'), 'dir');
  const run = spawnSync(process.execPath, [join(here, 'build.mjs')], {
    cwd, env: { PATH: process.env.PATH, ...env }, encoding: 'utf8'
  });
  if (failure) {
    assert.equal(run.status, 1);
    return run.stderr;
  }
  assert.equal(run.status, 0, run.stderr);
  return (file, encoding = 'utf8') => readFileSync(join(cwd, 'dist', file), encoding);
}

test('public build keeps canonical URLs, social cards, answers and app identity together', t => {
  const site = 'https://journal.example';
  const read = build(t, { SITE_ORIGIN: site, VERCEL_ENV: 'production',
    VERCEL_PROJECT_PRODUCTION_URL: 'project.example' });
  const html = read('index.html');
  assert.doesNotMatch(html, /localhost|127\.0\.0\.1|project\.example|\{\{/);
  assert.ok(html.includes('<link rel="canonical" href="' + site + '/">'));
  assert.ok(html.includes('href="/demo"'));
  for (const tag of ['og:image', 'twitter:image']) {
    assert.ok(html.includes('"' + tag + '" content="' + site + '/brand/social.png"'));
  }
  assert.ok(read('robots.txt').includes('Sitemap: ' + site + '/sitemap.xml'));
  assert.ok(read('sitemap.xml').includes('<loc>' + site + '/</loc>'));
  // The whitepaper is a second public page. It must state what is not built and make no credit offer.
  const paper = read('whitepaper.html');
  assert.doesNotMatch(paper, /localhost|127\.0\.0\.1|project\.example|\{\{|pilot/i);
  assert.ok(paper.includes('<link rel="canonical" href="' + site + '/whitepaper">'));
  assert.ok(read('sitemap.xml').includes('<loc>' + site + '/whitepaper</loc>'));
  assert.ok(html.includes('href="/whitepaper"') && read('llms.txt').includes(site + '/whitepaper'));
  for (const claim of ['Bank connections run against test systems only', 'AsOf does not offer credit', 'AsOf does not offer or arrange insurance', 'That the account is yours', 'href="/demo#seal"']) {
    assert.ok(paper.includes(claim), claim);
  }
  // Brand page: every file it links to is published.
  const kit = read('brand.html');
  assert.doesNotMatch(kit, /localhost|127\.0\.0\.1|project\.example|\{\{/);
  assert.ok(kit.includes('<link rel="canonical" href="' + site + '/brand">'));
  assert.ok(html.includes('href="/brand"') && read('sitemap.xml').includes('<loc>' + site + '/brand</loc>'));
  const linked = [...kit.matchAll(/(?:src|href)="\/(brand\/[^"]+)"/g)].map(match => match[1]);
  assert.ok(linked.length > 8);
  for (const file of linked) assert.ok(read(file, null).length);
  // The roadmap says what is not built and offers no credit.
  const roadmap = html.split('id="next"')[1].split('</section>')[0];
  for (const claim of ['Working with test accounts', 'AsOf does not offer credit or insurance']) assert.ok(roadmap.includes(claim), claim);
  const graph = JSON.parse(html.match(/<script type="application\/ld\+json">(.*?)<\/script>/s)[1])['@graph'];
  const find = type => graph.find(node => node['@type'] === type);
  assert.equal(find('WebSite').url, site + '/');
  const app = find('MobileApplication');
  assert.equal(app.name, 'AsOf');
  assert.equal(find('WebSite').name, app.name);
  assert.equal(app.logo, site + '/brand/icon-512.png');
  assert.ok(html.includes('name="application-name" content="' + app.name + '"'));
  assert.ok(html.includes('property="og:site_name" content="' + app.name + '"'));
  assert.ok(html.includes('name="description" content="' + find('WebPage').description + '"'));
  for (const file of ['llms.txt', 'llms-full.txt', 'site.webmanifest']) {
    assert.match(read(file), /AsOf/);
  }
  const repository = 'https://github.com/unabrijed/asof';
  assert.equal(app.sameAs, repository);
  for (const tag of ['nav', 'footer']) {
    const section = html.split('<' + tag + ' ')[1].split('</' + tag + '>')[0];
    assert.ok(section.includes('href="' + repository + '"'));
  }
  assert.ok(read('llms.txt').includes(repository));
  assert.equal(app.headline, 'Your balance, offline.');
  assert.equal(app.softwareHelp['@id'], find('FAQPage')['@id']);
  assert.ok(html.includes('Your balance, <br><em>offline.</em>'));
  assert.ok(html.includes('src="brand/asof.svg"'));
  const symbol = read('mark.svg').match(/<path [^>]* d="([^"]+)"/)[1];
  assert.ok(read('brand/asof.svg').includes(symbol));
  assert.equal(read('brand/favicon-48.png', null).readUInt32BE(16), 48);
  assert.equal(read('brand/apple-touch-icon.png', null).readUInt32BE(16), 180);
  assert.match(read('llms.txt'), /^# AsOf\n/);
  const manifest = JSON.parse(read('site.webmanifest'));
  assert.equal(manifest.short_name, app.name);
  assert.ok(html.includes('As of 24 December'));
  assert.ok(html.includes('href="#waitlist-privacy"'));
  assert.equal(manifest.name, 'AsOf — See your last saved bank balance offline');
  assert.equal(find('WebPage').name, manifest.name);
  assert.ok(html.includes('<title>' + manifest.name + '</title>'));
  for (const prefix of ['og', 'twitter']) {
    assert.ok(html.includes('"' + prefix + ':title" content="' + manifest.name + '"'));
    assert.ok(html.includes('"' + prefix + ':description" content="' + find('WebPage').description + '"'));
  }
  const card = read('brand/social.png', null);
  assert.deepEqual([card.readUInt32BE(16), card.readUInt32BE(20)], [1200, 630]);
  const ids = Array.from(html.matchAll(/ id="([^"]+)"/g), match => match[1]);
  assert.equal(new Set(ids).size, ids.length, 'HTML ids must be unique');
  const questions = find('FAQPage').mainEntity;
  assert.equal(questions.length, html.match(/<details /g).length);
  for (const q of questions) {
    assert.ok(ids.includes(new URL(q.url).hash.slice(1)));
    assert.ok(html.includes('<summary>' + q.name + '</summary>'));
    assert.ok(html.includes(q.acceptedAnswer.text));
    assert.ok(read('llms.txt').includes(q.acceptedAnswer.text));
    assert.ok(read('llms-full.txt').includes(q.acceptedAnswer.text));
  }
  for (const icon of manifest.icons) {
    const data = read(icon.src, null);
    assert.equal(data.readUInt32BE(16) + 'x' + data.readUInt32BE(20), icon.sizes);
  }
});

test('production falls back to the landing project domain', t => {
  const read = build(t, { VERCEL_ENV: 'production', VERCEL_PROJECT_PRODUCTION_URL: 'asof.example' });
  for (const path of ['/demo', '/demo#history', '/privacy', '/terms']) {
    assert.ok(read('index.html').includes('href="' + path + '"'));
  }
  assert.ok(read('llms-full.txt').includes('https://asof.example/demo'));
  assert.match(read('robots.txt'), /Allow: \/\n/);
  assert.match(read('index.html'), /content="index,follow,max-image-preview:large"/);
  assert.match(read('sitemap.xml'), /https:\/\/asof\.example\//);
});

test('local and preview builds stay out of search', t => {
  for (const env of [{}, { VERCEL_ENV: 'preview', SITE_ORIGIN: 'https://journal.example' }]) {
    const read = build(t, env);
    assert.match(read('index.html'), /content="noindex,nofollow"/);
    assert.match(read('robots.txt'), /Disallow: \//);
  }
});

test('unsafe origins fail the build', t => {
  for (const env of [
    { SITE_ORIGIN: 'https://user:pass@site.example' },
    { SITE_ORIGIN: 'http://demo.example' },
    { SITE_ORIGIN: 'https://site.example/callback' },
    { VERCEL_ENV: 'production' }
  ]) assert.match(build(t, env, true), /bare HTTPS|Production requires/);
});

test('hosted signup requires configuration and never publishes the database password', t => {
  const env = { VERCEL_ENV: 'production', SITE_ORIGIN: 'https://journal.example' };
  const waiting = build(t, env)('index.html');
  assert.match(waiting, /class="signup" hidden/);
  assert.match(waiting, /Waitlist opens soon/);
  assert.match(waiting, /data-join hidden>Join waitlist/);
  assert.doesNotMatch(waiting, /name="description" content="[^"]*Join the waitlist/);
  const read = build(t, { ...env, SUPABASE_DB_PASSWORD: 'synthetic-test-password' });
  const live = read('index.html');
  assert.match(live, /name="description" content="Bank app down\?[^"]*Join the waitlist/);
  assert.ok(live.includes('Android &amp; iPhone launch emails.'));
  assert.ok(live.includes('aria-label="Join the AsOf waitlist"'));
  assert.ok(live.includes('Your balance may have changed since then.'));
  assert.ok(live.includes('Save my spot'));
  assert.ok(live.includes('Entering the same email again shows the same number.'));
  for (const file of ['index.html', 'style.css', 'preview.js', 'llms.txt', 'llms-full.txt', 'site.webmanifest']) {
    assert.doesNotMatch(read(file), /pilot/i);
  }
  assert.match(live, /method="post" action="\/api\/waitlist"/);
  assert.doesNotMatch(live, /class="signup" hidden|Waitlist opens soon/);
  for (const file of ['index.html', 'preview.js', 'llms.txt', 'site.webmanifest']) {
    assert.doesNotMatch(read(file), /synthetic-test-password|SUPABASE_DB_PASSWORD|postgresql:\/\//);
  }
});

test('share cards and crawler files describe the public landing site', t => {
  const site = 'https://journal.example';
  const env = { SITE_ORIGIN: site, VERCEL_ENV: 'production' };
  const read = build(t, { ...env, SUPABASE_DB_PASSWORD: 'synthetic-test-password' });
  const html = read('index.html');
  assert.match(html, /name="twitter:card" content="summary_large_image"/);
  for (const key of ['twitter:image:alt', 'og:image:alt']) {
    assert.ok(html.includes(`"${key}" content="AsOf`));
  }
  const card = read('brand/social-waitlist.png', null);
  assert.ok(html.includes(site + '/brand/social-waitlist.png'));
  assert.ok(html.includes('08:14. Join the waitlist.'));
  assert.ok(read('llms.txt').includes('When your bank app won’t open'));
  for (const [i, field] of ['width', 'height'].entries()) {
    assert.ok(html.includes(`property="og:image:${field}" content="${card.readUInt32BE(16 + i * 4)}"`));
  }
  assert.match(read('robots.txt'), /User-agent: \*\nAllow: \/\nDisallow: \/api\//);
  assert.ok(html.includes('href="' + site + '/llms.txt"'));
  assert.ok(read('llms.txt').includes(site + '/llms-full.txt'));
  const closed = build(t, env);
  assert.ok(closed('index.html').includes(site + '/brand/social.png'));
  assert.doesNotMatch(closed('index.html'), /social-waitlist|08:14. Join the waitlist/);
  for (const file of ['llms.txt', 'llms-full.txt']) {
    assert.ok(read(file).includes(site + '/#waitlist)'));
    assert.ok(!closed(file).includes(site + '/#waitlist)'));
    assert.doesNotMatch(read(file), /synthetic-test-password|SUPABASE_DB_PASSWORD|postgresql:\/\/|127\.0\.0\.1/);
  }
});
