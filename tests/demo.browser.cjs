'use strict';

// From the checkout with playwright-core, Chrome and the project virtualenv:
// node tests/demo.browser.cjs
// Optional DEMO_PREVIEWS saves screenshots. WIDTHS=390,1280 limits the sizes. BROWSER and BROWSER_PATH select another engine.
// The fixture preserves the service's response headers. No network listener or credentials.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync, spawnSync } = require('node:child_process');
const playwright = require('playwright-core');
const root = path.resolve(process.env.PROJECT_ROOT || path.join(__dirname, '..'));
const target = path.resolve(process.env.DEMO_COPY || root);
const output = process.env.DEMO_PREVIEWS;
const engine = process.env.BROWSER || 'chromium';
const origin = 'https://demo.asof.test';
const isMain = fs.existsSync(path.join(target, 'starling_site/checks.html'));
const demoPath = isMain ? '/demo' : '/';
const urls = [demoPath, '/privacy', '/terms', ...(isMain ? ['/checks'] : [])];
const fixture = `
import io, json, sys
from starling_site.site_app import application
pages = {}
for url in sys.argv[1:]:
    meta = []
    env = {'REQUEST_METHOD':'GET','PATH_INFO':url,'QUERY_STRING':'','wsgi.input':io.BytesIO()}
    body = b''.join(application(env, lambda status, headers: meta.extend([status,dict(headers)])))
    assert meta[0] == '200 OK'
    pages[url] = dict(body=body.decode(), headers=meta[1])
print(json.dumps(pages))`;
const pages = JSON.parse(execFileSync(path.join(root, '.venv/bin/python'), ['-B','-c',fixture,...urls], {
  encoding: 'utf8', cwd: target, env:{PATH:process.env.PATH, VERCEL:'1'}, maxBuffer: 4e6
}));
async function run() {
  const browser = await playwright[engine].launch({
    ...(engine === 'chromium' && !process.env.BROWSER_PATH ? { channel:'chrome' } : {}),
    executablePath:process.env.BROWSER_PATH, headless:true
  });
  try {
    const errors = [];
    const context = await browser.newContext({
      reducedMotion: 'reduce', hasTouch: true, locale: 'en-GB', timezoneId: 'Asia/Kolkata'
    });
    await context.route('**/*', route => {
      const { origin:host, pathname } = new URL(route.request().url());
      if (host === origin && pages[pathname] && route.request().method() === 'GET') {
        return route.fulfill(pages[pathname]);
      }
      if (host === origin && pathname === '/checks/simplefin') return route.fulfill({json:{minor:1203,currency:'USD'}});
      errors.push('Unexpected request ' + pathname);
      return route.abort();
    });
    const page = await context.newPage();
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', item => { if (item.type()==='error') errors.push(item.text()) });
    page.setDefaultTimeout(5000);
    if (output) fs.mkdirSync(output, {recursive:true});
    const capture = async (file, fullPage = true) => {
      if (output) await page.screenshot({ path:path.join(output,file+'.png'), fullPage, animations:'disabled' });
    };
    const resize = (width, height=844) => page.setViewportSize({width,height});
    const ensureFit = async label => {
      const issues = await page.evaluate(() => {
        const tags = [document.documentElement, ...document.querySelectorAll('button, strong, td, th, .amount-row, .account, dialog, .actions, .plot-head, .mast-inner, .comparison, #feedback, .entries, .tools, .identity, .accounts')];
        return tags.filter(el => el.clientWidth && !el.closest('.wide thead') && (el.scrollWidth > el.clientWidth+2 || el.getBoundingClientRect().right > innerWidth+2 || el.getBoundingClientRect().left < -2))
          .map(el => [el.id || el.className || el.tagName, el.scrollWidth, el.clientWidth, Math.round(el.getBoundingClientRect().right)]);
      });
      if (issues.length) errors.push([label,issues]);
    };

    const click = selector => page.locator(selector).first().click();
    const content = selector => page.locator(selector).first().textContent();
    const attr = (selector, key) => page.locator(selector).first().getAttribute(key);
    const focused = id => page.waitForFunction(id => document.activeElement.id === id, id);
    const amount = async expected => assert.equal(await content('#amount'), expected);
    const refresh = async expected => {
      await click('#refresh');
      await page.waitForFunction(text => document.querySelector('#amount').textContent === text, expected);
      await focused('refresh');
    };
    const waitlist = isMain ? '/#waitlist' : 'https://useasof.com/#waitlist';
    const outage = async (expected, hidden, screenshot) => {
      await context.setOffline(true);
      try {
        await click('#try-outage');
        await focused('show-saved');
        assert.equal(await page.isVisible('#saved-example'), false);
        assert.equal(await content('#saved-amount'), '');
        if (hidden) assert.equal(await content('#show-saved'), 'Reveal saved amount');
        if (screenshot) await capture('asof-simulation', false);
        await click('#show-saved');
        assert.equal(await content('#saved-amount'), expected);
        assert.equal(await attr('#saved-example a','href'), waitlist);
        assert.ok(await page.locator('#outage').evaluate(el => el.scrollWidth <= el.clientWidth));
        if (screenshot) await capture('asof-outage', false);
        await page.keyboard.press('Escape');
        await page.waitForFunction(() => !document.querySelector('#saved-amount').textContent);
        await focused('try-outage');
      } finally { await context.setOffline(false) }
    };

    const widths = (process.env.WIDTHS || '320,360,390,610,768,861,1024,1280,1440').split(',').map(Number);
    for (const width of widths) {
      await resize(width, width === 1280 ? 768 : width > 900 ? 940 : 844);
      const response = await page.goto(origin + demoPath);
      assert.equal(response.headers()['x-robots-tag'], 'noindex, nofollow');
      assert.match(response.headers()['cache-control'], /no-store/);
      assert.match(response.headers()['content-security-policy'], /sha256-/);
      assert.ok((await page.title()).includes('AsOf'));
      assert.equal(await attr('.join-asof', 'href'), waitlist);
      assert.equal(await page.isVisible('.checks-mode'), isMain);
      // The tour: save, outage, seal check, then an edit that breaks the seal.
      await ensureFit('tour ' + width);
      await capture('asof-tour-' + width);
      assert.equal(await page.locator('input').count(), 0); // Nothing can be typed in.
      await click('#walk-save');
      assert.ok(await page.isDisabled('#walk-save'));
      await page.waitForSelector('#walk-saved');
      await page.waitForFunction(() => document.querySelector('#walk-shown').textContent === '£4,862.40');
      assert.equal(await content('#walk-recent dd'), '£4,862.40');
      await capture('asof-tour-saved-' + width);
      await click('#tour-next');
      await click('#bank-retry');
      assert.equal(await content('#bank-status'), 'Trying…');
      await page.waitForFunction(() => /Tried 1 time/.test(document.querySelector('#bank-status').textContent));
      await ensureFit('tour outage ' + width);
      await capture('asof-tour-outage-' + width);
      await click('#tour-next');
      await page.waitForFunction(() => document.querySelector('#walk-seal').textContent === 'Seal intact.');
      await capture('asof-tour-check-' + width);
      await click('#tour-next');
      await page.waitForSelector('#walk-seal.broken');
      assert.equal(await content('#walk-shown'), '£5,862.40');
      await ensureFit('tour broken ' + width);
      await capture('asof-tour-broken-' + width);
      await click('#tour-next');
      await page.waitForSelector('#walk-seal:not(.broken)');
      await click('#tour-log');
      await page.waitForFunction(() => document.querySelector('#verdict strong').textContent === 'Intact.');
      assert.equal(await page.isVisible('.summary'), false);
      await ensureFit('seal ' + width);
      await capture('asof-seal-' + width);
      if (width === 390) {
        const check = async () => spawnSync('python3', [path.join(root,'verify_seal.py'),'/dev/stdin'], {input:await page.evaluate(() => sealedLog()), encoding:'utf8'});
        const good = await check();
        assert.equal(good.status, 2, good.stdout + good.stderr);
        assert.match(good.stdout, /INTACT, NOT PINNED/);
        assert.ok(good.stdout.includes(await content('#print code')) && good.stdout.includes('Sample Holder'));
        await click('#forge');
        await page.waitForSelector('#verdict.broken');
        assert.equal((await check()).status, 1);
        await click('#repair');
        await page.waitForSelector('#verdict:not(.broken)');
      }
      await click('#erase');
      await page.waitForSelector('#verdict.broken');
      await click('#repair');
      await page.waitForSelector('#verdict:not(.broken)');
      await click('.web-nav [href="#overview"]');
      await page.waitForSelector('#rows tr');
      await amount('£4,862.40');
      assert.equal(await page.locator('#rows tr').count(), 5);
      const storyFirst = await page.evaluate(() => document.querySelector('.story').nextElementSibling === document.querySelector('.entries'));
      assert.equal(storyFirst, width <= 860);
      await ensureFit('overview ' + width);
      await capture('asof-demo-' + width);
      for (const days of [7, 14, 30]) {
        await click('[data-days="' + days + '"]');
        assert.equal(await content('#compare'), 'over ' + days + ' days');
        await page.focus('#plot');
        await page.keyboard.press('Home');
        assert.equal(await attr('#plot','aria-valuenow'), '1');
        await page.keyboard.press('ArrowRight');
        assert.equal(await attr('#plot','aria-valuenow'), '2');
        await page.keyboard.press('End');
        assert.match(await attr('#plot','aria-valuetext'), /£4,862\.40/);
        assert.equal(await attr('#plot','aria-valuenow'), String(days));
        await page.keyboard.press('Escape');
        assert.equal(await page.isVisible('#tooltip'), false);
      }
      await page.locator('#plot').tap({position:{x:18,y:65}});
      assert.equal(await page.isVisible('#tooltip'), true);
      await page.locator('#as-of').tap();
      assert.equal(await page.isVisible('#tooltip'), false);
      await outage('£4,862.40', false, width === 390);
      await refresh('£4,825.90');
      assert.equal(await content('#rows td:nth-child(2)'), '£4,825.90');
      assert.match(await content('#feedback'), /Fetched from Fernhill Bank/);
      await refresh('£4,813.15');
      await click('#visibility');
      await outage('£4,813.15', true);
      await amount('••••••');
      assert.equal(await page.isVisible('#plot'), false);
      assert.equal(await attr('#plot','aria-valuetext'), null);
      assert.doesNotMatch(await page.innerText('#rows'), /[£$]/);
      assert.deepEqual(await page.evaluate(() => ({...localStorage})), {'asof.hideBalances':'true'});
      await page.reload();
      await amount('••••••');
      await click('#visibility');
      await amount('£4,862.40');
      await click('[data-index="1"]');
      await amount('$2,540.11');
      await page.evaluate(() => { account.samples[account.samples.length - 1] = -999999999; account.resave = true; render() });
      await amount('−$9,999,999.99');
      await ensureFit('large amount ' + width);
      await outage('−$9,999,999.99', false);
      await click('#all');
      await page.waitForSelector('#rows tr:nth-child(30)');
      await ensureFit('large history ' + width);
      await click('.web-nav [href="#overview"]');
      await page.waitForSelector('#plot');
      await amount('−$9,999,999.99');
      await click('#reset');
      await amount('$2,540.11');
      await click('#feedback button');
      await amount('−$9,999,999.99');
      await click('[data-index="0"]');
      await amount('£4,862.40');
      await click('#all');
      await page.waitForSelector('#rows tr:nth-child(30)');
      assert.ok(await page.evaluate(() => document.querySelector('.entries').nextElementSibling === document.querySelector('.story')));
      await ensureFit('history ' + width);
      if (width === 390) await capture('asof-history', false);
      if (width === 1440) await capture('asof-history-desktop', false);
      if (width <= 860) await click('#calendar summary');
      if (width === 390) await capture('asof-calendar', false);
      await page.locator('#dates [aria-pressed="true"]').focus();
      await page.keyboard.press('ArrowLeft');
      await page.keyboard.press('Enter');
      await amount('£4,750.10');
      assert.equal(await attr('.selected .select-day', 'data-age'), '1');
      await click('#sort');
      assert.equal(await attr('th', 'aria-sort'), 'ascending');
      assert.equal(await attr('.select-day', 'data-age'), '29');
      await click('.select-day');
      await amount('£4,048.20');
      await click('.to-overview');
      await page.waitForSelector('#plot');
      await amount('£4,862.40');
      await click('.tools [data-guide]');
      await click('#guide summary');
      await ensureFit('guide ' + width);
      await page.keyboard.press('Escape');
      await page.waitForFunction(() => document.activeElement === document.querySelector('.tools [data-guide]'));
      for (const url of urls.slice(1)) {
        const result = await page.goto(origin + url);
        assert.equal(result.headers()['x-robots-tag'], 'noindex, nofollow');
        await ensureFit(url + ' ' + width);
        assert.equal(await page.isVisible('.return-link'), true);
        assert.equal(await page.isVisible('.journal'), false);
        if (url === '/checks') {
          await click('[data-country=SG]');
          assert.deepEqual(await page.$$eval('.provider:not([hidden])', rows => rows.map(row => row.dataset.id)), ['finverse']);
          assert.equal(await page.evaluate(() => location.hash), '#SG');
          await click('[data-country=US]');
          assert.deepEqual(await page.$$eval('.provider:not([hidden])', rows => rows.map(row => row.dataset.id)), ['simplefin']);
          await click('[data-id=simplefin] button');
          await page.waitForSelector('[data-id=simplefin][data-status=passed]');
          assert.match(await content('#check-summary'), /1 of 1 checks passed/);
          if (width === 390) await capture('asof-checks');
          await click('#clear');
          assert.equal(await page.isDisabled('#download'), true);
          await click('[data-country=""]');
          assert.equal(await page.locator('.provider:not([hidden])').count(), 5);
        }
      }
      console.log(engine, width, 'flows checked');
    }
    // UTC dates just before midnight differ from the local device date in this timezone.
    await resize(390);
    for (const [day, previous] of [['2027-01-01', '31 December 2026'], ['2028-03-01', '29 February 2028']]) {
      // The same URL and hash would keep the previous journal alive.
      await page.goto('about:blank');
      await page.clock.setFixedTime(new Date(day + 'T23:59:00Z'));
      await page.goto(origin + demoPath + '#history');
      await page.waitForSelector('#rows tr:nth-child(30)');
      assert.equal(await attr('.select-day', 'data-age'), '0');
      await click('#calendar summary');
      await page.focus('#dates [aria-pressed=true]');
      await page.keyboard.press('ArrowLeft');
      assert.equal(await page.evaluate(() => document.activeElement.getAttribute('aria-label')), previous);
      await page.keyboard.press('Enter');
      assert.equal(await content('#as-of'), 'As of ' + previous);
      await click('#calendar summary');
      await click('#next-month');
      assert.ok(await page.isDisabled('#next-month'));
      await click('#prev-month');
      assert.ok(await page.isDisabled('#prev-month'));
    }
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
}
run().catch(err => { console.error(err); process.exitCode=1 });
