'use strict';

// Two fictional banks. The series are fictional amounts in pence and cents, newest entry last.
const accounts = [
  {
    bank: 'Fernhill Bank', country: 'GB', name: 'Everyday', currency: 'GBP', symbol: '£',
    samples: [404820,413700,412500,421250,414820,424450,431510,429000,434500,419220,
      416400,422250,419900,429100,443500,442900,452300,441660,439420,446160,
      448200,441990,459210,468940,466200,478420,473900,479430,475010,486240]
  },
  {
    bank: 'Copperline Bank', country: 'US', name: 'Checking', currency: 'USD', symbol: '$',
    samples: [223500,228820,225800,225200,221900,233500,231500,249410,247970,245920,
      244400,237500,239950,238660,234480,229980,229210,247300,246380,243200,
      238820,237900,248000,253400,264200,259100,268520,260940,259200,254011]
  }
];
const $ = selector => document.querySelector(selector);
const $$ = selector => document.querySelectorAll(selector);
const plot = $('#plot');
const tooltip = $('#tooltip');
const feedback = $('#feedback');
const editor = $('#entry');
const input = $('#sample');
const outage = $('#outage');
const guide = $('#guide');
const day = 86_400_000;
const lastDay = Math.floor(Date.now() / day);
const visibilityKey = 'asof.hideBalances';
const dateFormat = options => new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', ...options });
const shortDate = dateFormat({ day: 'numeric', month: 'short' });
const longDate = dateFormat({ day: 'numeric', month: 'long', year: 'numeric' });
const decimal = new Intl.NumberFormat('en-GB', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const compact = new Intl.NumberFormat('en-GB', { notation: 'compact', maximumSignificantDigits: 3 });
// Keep navigation inside the tab so clicking the wordmark preserves sample edits.
$('.brand').setAttribute('href', '#tour');
let account = accounts[0];
let days = 30;
let oldestFirst = false;
let masked = false;
let chart;
try { masked = localStorage.getItem(visibilityKey) === 'true' } catch { /* Optional preference. */ }

function stamp(ago, format = shortDate) {
  return format.format((lastDay - ago) * day);
}
function money(minor) {
  return (minor < 0 ? '−' : '') + account.symbol + decimal.format(Math.abs(minor) / 100);
}
function change(minor) {
  return (minor > 0 ? '+' : '') + money(minor);
}
function inHistory() {
  return location.hash === '#history';
}
function inSeal() {
  return location.hash === '#seal';
}
function inTour() {
  return !['#overview', '#history', '#seal'].includes(location.hash);
}
function make(tag, text) {
  const node = document.createElement(tag);
  node.textContent = text;
  return node;
}

// Animates a change of view. Without support, or with reduced motion, the change just happens.
function move(update) {
  if (!document.startViewTransition || matchMedia('(prefers-reduced-motion:reduce)').matches) return update();
  const view = document.startViewTransition(update);
  view.ready.catch(() => {}); // A newer change can skip this animation.
  return view.updateCallbackDone;
}

// Include the full extent of the selected series, using evenly spaced, rounded labels.
function scaleFor(values) {
  const low = Math.min(...values), high = Math.max(...values);
  const rough = Math.max(1, (high - low) / 4);
  const power = 10 ** Math.floor(Math.log10(rough));
  const step = Math.ceil([1,2,2.5,5,10].find(n => n * power >= rough) * power);
  const bottom = Math.floor(low / step) * step;
  const top = Math.max(bottom + step, Math.ceil(high / step) * step);
  return { bottom, top, step };
}
function axisLabel(minor, step) {
  if (step < 100) return money(minor);
  const value = Math.abs(minor) / 100;
  return (minor < 0 ? '−' : '') + account.symbol +
    (value >= 10000 ? compact.format(value) : value.toLocaleString('en-GB'));
}
function mark(index, inspect) {
  if (!chart) return;
  const { points, values, height } = chart;
  index = Math.max(0, Math.min(index, points.length - 1));
  chart.index = index;
  const [x,y] = points[index];
  for (const circle of $$('#plot circle[id]')) {
    circle.setAttribute('cx', x);
    circle.setAttribute('cy', y);
  }
  $('#cursor').setAttribute('d', inspect ? 'M'+x+' 0V'+height : '');
  const info = stamp(points.length - 1 - index) + ' · ' + money(values[index]);
  plot.setAttribute('aria-valuenow', index + 1);
  plot.setAttribute('aria-valuetext', info);
  tooltip.hidden = !inspect;
  if (inspect) {
    tooltip.textContent = info;
    const pad = tooltip.offsetWidth / 2;
    tooltip.style.left = Math.max(pad, Math.min(x, plot.clientWidth - pad)) + 'px';
    tooltip.style.bottom = (y < 50 ? height - y - tooltip.offsetHeight - 18 : height - y + 18) + 'px';
  }
}
function draw() {
  if (masked || inHistory() || inSeal() || !plot.clientWidth) {
    chart = null;
    plot.removeAttribute('aria-valuetext');
    tooltip.hidden = true;
    tooltip.textContent = $('#delta').textContent = '';
    return;
  }
  const values = account.samples.slice(-days);
  const { bottom, top, step } = scaleFor(values);
  const height = plot.clientHeight;
  const y = value => 10 + (height - 20) * (top - value) / (top - bottom);
  const ticks = [];
  for (let v = bottom; v <= top; v += step) {
    const label = make('span', axisLabel(v, step));
    label.style.top = y(v) + 'px';
    ticks.push(label);
  }
  $('.scale').replaceChildren(...ticks);
  const inset = Math.max(...ticks.map(label => label.offsetWidth)) + 22;
  const width = Math.max(1, plot.clientWidth - inset - 5);
  const points = values.map((v,i) => [5 + width * i / (values.length - 1), y(v)]);
  const line = 'M' + points.join('L');
  $('#grid').setAttribute('d', ticks.map(tick => 'M0 '+parseFloat(tick.style.top)+'H'+(width+10)).join(' '));
  $('#line').setAttribute('d', line);
  $('#area').setAttribute('d', line + 'V'+height+'H5Z');
  const axis = $('.axis');
  const count = Math.max(2, Math.min(days, 6, 1 + Math.floor(width/82)));
  axis.replaceChildren(...Array.from({ length: count }, (_, i) => {
    const index = Math.round(i * (days - 1) / (count - 1));
    const label = make('span', stamp(days - 1 - index));
    label.style.left = (i === 0 ? 0 : points[index][0]) + 'px';
    return label;
  }));
  const delta = values.at(-1) - values[0];
  $('#delta').textContent = change(delta);
  $('#compare').textContent = 'over ' + days + ' days';
  plot.setAttribute('aria-valuemax', values.length);
  chart = { values, points, index: values.length - 1, height, width };
  mark(chart.index, false);
}
function resetCursor() {
  if (chart) mark(chart.values.length - 1, false);
}
function inspect(event) {
  if (!chart) return;
  const x = event.clientX - plot.getBoundingClientRect().left - 5;
  mark(Math.round(x / chart.width * (chart.points.length - 1)), true);
}
plot.onpointerdown = inspect;
plot.onpointermove = inspect;
plot.onpointerleave = event => { if (event.pointerType === 'mouse') resetCursor() };
document.addEventListener('pointerdown', event => {
  if (!plot.contains(event.target) && !tooltip.hidden) resetCursor();
});
plot.onpointercancel = plot.onblur = resetCursor;
plot.onkeydown = event => {
  if (!chart) return;
  const i = chart.index;
  const keys = { ArrowLeft: i-1, ArrowDown: i-1, ArrowRight: i+1, ArrowUp: i+1, Home: 0, End: chart.points.length-1 };
  if (event.key === 'Escape') resetCursor();
  if (Object.hasOwn(keys, event.key)) {
    event.preventDefault();
    mark(keys[event.key], true);
  }
};

// History is a 30-day UTC sample. Using integer days keeps month boundaries independent of the device timezone.
const calendar = $('#calendar');
const wideScreen = matchMedia('(min-width:861px)');
const weekday = dateFormat({ weekday: 'short' });
const monthLabel = dateFormat({ month: 'long', year: 'numeric' });
let selectedAge = 0;
let month = monthStart(lastDay);
function monthStart(d, offset = 0) {
  const date = new Date(d * day);
  return Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + offset, 1) / day;
}
function syncLayout() {
  calendar.open = wideScreen.matches;
  // Keep keyboard navigation in the same order as the responsive layout.
  const entries = $('.entries');
  const story = $('.story');
  if (wideScreen.matches || inHistory()) entries.after(story);
  else entries.before(story);
}
wideScreen.addEventListener('change', syncLayout);
syncLayout();
function renderCalendar() {
  const next = monthStart(month, 1);
  const earliest = lastDay - account.samples.length + 1;
  const firstDay = (new Date(month * day).getUTCDay() + 6) % 7;
  $('#month').textContent = monthLabel.format(month * day);
  $('#prev-month').disabled = month <= earliest;
  $('#next-month').disabled = next > lastDay;
  const dates = [];
  for (let d = month; d < next; d++) {
    const enabled = d >= earliest && d <= lastDay;
    const item = make(enabled ? 'button' : 'span', d - month + 1);
    if (d === month) item.style.gridColumnStart = firstDay + 1;
    if (enabled) {
      const age = lastDay - d;
      item.dataset.age = age;
      item.setAttribute('aria-label', stamp(age, longDate));
      item.setAttribute('aria-pressed', age === selectedAge);
      item.tabIndex = age === selectedAge ? 0 : -1;
      item.onclick = () => selectDate(age, true);
    }
    dates.push(item);
  }
  $('#dates').replaceChildren(...dates);
  const available = $('#dates button');
  if (available && !$('#dates button[tabindex="0"]')) available.tabIndex = 0;
}
function selectDate(age, fromCalendar) {
  selectedAge = age;
  month = monthStart(lastDay - age);
  showAmount(age);
  renderCalendar();
  for (const button of $$('.select-day')) {
    const active = Number(button.dataset.age) === age;
    button.setAttribute('aria-pressed', active);
    button.closest('tr').classList.toggle('selected', active);
  }
  if (!fromCalendar) return;
  if (!wideScreen.matches) calendar.open = false;
  const row = $('#rows .selected');
  row.scrollIntoView({ block: wideScreen.matches ? 'nearest' : 'center' });
  const focusTarget = wideScreen.matches ? $('#dates [aria-pressed=true]') : row.querySelector('button');
  focusTarget.focus({ preventScroll:true });
}
function moveMonth(offset) {
  month = monthStart(month, offset);
  renderCalendar();
  $('#dates button[tabindex="0"]').focus({ preventScroll:true });
}
$('#prev-month').onclick = () => moveMonth(-1);
$('#next-month').onclick = () => moveMonth(1);
$('#dates').onkeydown = event => {
  const moves = { ArrowLeft:1, ArrowRight:-1, ArrowUp:7, ArrowDown:-7 };
  if (!Object.hasOwn(moves,event.key)) return;
  event.preventDefault();
  const age = Math.min(account.samples.length - 1, Math.max(0, Number(event.target.dataset.age) + moves[event.key]));
  if (monthStart(lastDay - age) !== month) {
    month = monthStart(lastDay - age);
    renderCalendar();
  }
  $('#dates button[tabindex="0"]').tabIndex = -1;
  const button = $('#dates [data-age="' + age + '"]');
  button.tabIndex = 0;
  button.focus();
};
function showAmount(age) {
  const amount = $('#amount');
  const value = money(account.samples.at(-1 - age));
  if (masked) amount.textContent = '••••••';
  else amount.replaceChildren(value.slice(0,-3), make('span', value.slice(-3)));
  amount.classList.toggle('long', !masked && value.length > 9);
  $('#as-of').textContent = 'As of ' + stamp(age,longDate);
}

function renderEntries(history) {
  const data = account.samples;
  const count = history ? data.length : 5;
  $('#logTitle').textContent = history ? 'Balance history' : 'Recent entries';
  $('#row-count').textContent = count + ' entries';
  $('#sort span').textContent = oldestFirst ? 'Oldest first' : 'Newest first';
  $('#sort').setAttribute('aria-label', oldestFirst ? 'Oldest first. Show newest first' : 'Newest first. Show oldest first');
  $('th:first-child').setAttribute('aria-sort', history && oldestFirst ? 'ascending' : 'descending');
  $('.entries').classList.toggle('wide', !masked && Math.abs(data.at(-1)) >= 1_000_000);
  $('#rows').replaceChildren(...Array.from({ length: count }, (_, j) => {
    const i = history && oldestFirst ? j : data.length - j - 1;
    const row = document.createElement('tr');
    const ago = data.length - i - 1;
    const date = row.insertCell();
    if (history) {
      const button = make('button', stamp(ago));
      button.className = 'select-day';
      button.dataset.age = ago;
      button.setAttribute('aria-label', stamp(ago,longDate));
      button.setAttribute('aria-pressed', ago === selectedAge);
      button.append(make('span', stamp(ago,weekday)));
      button.onclick = () => selectDate(ago, false);
      row.classList.toggle('selected', ago === selectedAge);
      date.append(button);
    } else {
      date.textContent = stamp(ago);
      date.setAttribute('aria-label', stamp(ago,longDate));
    }
    row.insertCell().textContent = masked ? '••••••' : money(data[i]);
    row.insertCell().textContent = masked ? '••••' : i ? change(data[i] - data[i-1]) : '—';
    return row;
  }));
}
function render() {
  const history = inHistory();
  for (const link of $$('.web-nav a')) {
    if (link.hash === (inSeal() ? '#seal' : inTour() ? '#tour' : '#overview')) link.setAttribute('aria-current','page');
    else link.removeAttribute('aria-current');
  }
  for (const button of $$('[data-index]')) {
    button.setAttribute('aria-pressed', accounts[Number(button.dataset.index)] === account);
  }
  for (const button of $$('[data-days]')) {
    button.setAttribute('aria-pressed', Number(button.dataset.days) === days);
  }
  $('.journal').classList.toggle('history', history);
  $('.journal').classList.toggle('masked', masked);
  $('.journal').classList.toggle('seal', inSeal());
  $('.journal').classList.toggle('tour', inTour());
  $('#heading').textContent = history ? 'History' : inSeal() ? 'Seal' : inTour() ? 'Tour' : 'Balance overview';
  $('#label').textContent = account.bank + ' · ' + account.name + ' account · ' + account.currency;
  $('#visibility').setAttribute('aria-label', masked ? 'Show balances' : 'Hide balances');
  showAmount(history ? selectedAge : 0);
  if (history) renderCalendar();
  $('#reset').hidden = !accounts.some(a => a.initial !== a.samples.at(-1));
  renderEntries(history);
  draw();
  if (inSeal()) return renderSeal();
  if (inTour()) return renderTour();
  syncSeals().catch(() => {});
}

function notify(message, undo) {
  feedback.textContent = message;
  if (undo) {
    const button = make('button', 'Undo');
    button.onclick = () => {
      undo();
      render();
      notify('Restored previous balance.');
      $('#edit').focus({preventScroll:true});
    };
    feedback.append(button);
  }
  const dismiss = make('button', '×');
  dismiss.setAttribute('aria-label', 'Dismiss message');
  dismiss.onclick = () => {
    feedback.replaceChildren();
    $('#edit').focus({preventScroll:true});
  };
  feedback.append(dismiss);
}
for (const button of $$('[data-index]')) {
  button.onclick = () => move(() => {
    account = accounts[Number(button.dataset.index)];
    feedback.replaceChildren();
    return render();
  });
}
for (const button of $$('[data-days]')) {
  button.onclick = () => move(() => { days = Number(button.dataset.days); render() });
}
$('#visibility').onclick = () => {
  masked = !masked;
  try { localStorage.setItem(visibilityKey, String(masked)) } catch { /* Private browsing. */ }
  render();
};
$('#sort').onclick = () => {
  oldestFirst = !oldestFirst;
  renderEntries(true);
};
$('#reset').onclick = () => {
  const previous = accounts.map(a => a.samples.at(-1));
  accounts.forEach(a => a.samples[a.samples.length - 1] = a.initial);
  render();
  notify('Samples reset.', () => accounts.forEach((a,i) => a.samples[a.samples.length - 1] = previous[i]));
  $('#edit').focus();
  window.scrollTo(0,0);
};

function parseMinor(value) {
  const match = /^(-?)(\d{1,7})(?:[.,](\d{1,2}))?$/.exec(value.trim());
  if (!match) return null;
  const minor = Number(match[2])*100 + Number((match[3] || '').padEnd(2,'0'));
  return match[1] ? -minor : minor;
}
const amountIssue = 'Use up to 7 digits and 2 decimal places, without thousands separators.';
function clearIssue() {
  input.removeAttribute('aria-invalid');
  $('#issue').textContent = '';
}
$('#edit').onclick = () => {
  $('#account-name').textContent = account.bank + ' · ' + stamp(0,longDate);
  $('#currency').textContent = account.currency;
  input.type = masked ? 'password' : 'text';
  input.value = '';
  clearIssue();
  editor.showModal();
  input.focus();
};
input.oninput = clearIssue;
$('#sign').onclick = () => {
  input.value = input.value.startsWith('-') ? input.value.slice(1) : '-' + input.value;
  clearIssue();
  input.focus();
};
$('#cancel').onclick = () => editor.close();
editor.onclose = () => {
  input.value = '';
  $('#edit').focus({preventScroll:true});
};
$('#sample-form').onsubmit = event => {
  event.preventDefault();
  const minor = parseMinor(input.value);
  if (minor === null) {
    input.setAttribute('aria-invalid','true');
    $('#issue').textContent = amountIssue;
    input.focus();
    return;
  }
  const samples = account.samples;
  const previous = samples.at(-1);
  samples[samples.length - 1] = minor;
  oldestFirst = false;
  selectedAge = 0;
  month = monthStart(lastDay);
  account.resave = true;
  editor.close();
  render();
  notify('Saved for ' + stamp(0) + '.', () => samples[samples.length - 1] = previous);
};

for (const button of $$('[data-guide]')) {
  button.onclick = () => {
    guide.onclose = () => button.focus({preventScroll:true});
    guide.showModal();
  };
}
$('#close').onclick = () => guide.close();
$('#try-outage').onclick = () => {
  $('#saved-example').hidden = true;
  $('#unavailable').hidden = false;
  $('#outage-account').textContent = account.bank;
  outage.setAttribute('aria-labelledby','outage-title');
  $('#show-saved').textContent = masked ? 'Reveal saved amount' : 'Check the saved entry';
  outage.showModal();
  $('#show-saved').focus();
};
$('#show-saved').onclick = () => {
  const amount = $('#saved-amount');
  amount.textContent = money(account.samples.at(-1));
  amount.classList.toggle('long', amount.textContent.length > 10);
  $('#saved-date').textContent = 'As of ' + stamp(0,longDate) + ' · UTC';
  $('#saved-account').textContent = account.bank + ' · Sample';
  $('#unavailable').hidden = true;
  $('#saved-example').hidden = false;
  outage.setAttribute('aria-labelledby','offline-title');
  amount.focus({preventScroll:true});
  outage.scrollTop = 0;
};
$('#end-outage').onclick = () => outage.close();
outage.onclose = () => {
  $('#saved-amount').textContent = '';
  $('#saved-example').hidden = true;
  $('#try-outage').focus({preventScroll:true});
};
window.onhashchange = () => move(() => {
  selectedAge = 0;
  month = monthStart(lastDay);
  syncLayout();
  const shown = render();
  $('#heading').focus({preventScroll:true});
  window.scrollTo(0,0);
  return shown;
});
// Sealed log. The same format as verify_seal.py and Seal.kt, built with WebCrypto.
const text = new TextEncoder();
const hex = bytes => Array.from(bytes, b => b.toString(16).padStart(2,'0')).join('');
const b64 = bytes => btoa(String.fromCharCode(...bytes));
const sha = async bytes => new Uint8Array(await crypto.subtle.digest('SHA-256', bytes));
const ECDSA = { name: 'ECDSA', namedCurve: 'P-256', hash: 'SHA-256' };
function sealedBytes(previous, index, time, commit) {
  const bytes = new Uint8Array(92);
  bytes.set(text.encode('asof-seal-v1'));
  bytes.set(previous, 12);
  const view = new DataView(bytes.buffer);
  view.setBigUint64(44, BigInt(index));
  view.setBigUint64(52, BigInt(time));
  bytes.set(commit, 60);
  return bytes;
}
async function commitment(salt, data) {
  const key = await crypto.subtle.importKey('raw', salt, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return new Uint8Array(await crypto.subtle.sign('HMAC', key, data));
}
function balanceData(owner, minor) {
  return text.encode(JSON.stringify({ kind: 'manual', country: owner.country, bank: owner.bank, currency: owner.currency, amount: (minor / 100).toFixed(2) }));
}
// Returns the head, or the first entry that fails. Each entry learns its own short seal for display.
async function checkSeal(seal) {
  let previous = await sha(seal.key);
  for (const [i, entry] of seal.entries.entries()) {
    const bytes = sealedBytes(previous, i, entry.time, entry.commit);
    const bound = hex(await commitment(entry.salt, entry.data)) === hex(entry.commit);
    if (!bound || !await crypto.subtle.verify(ECDSA, seal.keys.publicKey, entry.sig, bytes)) return { failed: i };
    previous = await sha(bytes);
    entry.seal = hex(previous).slice(0, 10);
  }
  return { head: hex(previous) };
}
async function appendSeal(owner, time, minor) {
  const seal = owner.seal;
  restore(seal);
  const { head } = await checkSeal(seal);
  const salt = crypto.getRandomValues(new Uint8Array(32));
  const data = balanceData(owner, minor);
  const commit = await commitment(salt, data);
  const previous = Uint8Array.from(head.match(/../g), pair => parseInt(pair, 16));
  const sig = new Uint8Array(await crypto.subtle.sign(ECDSA, seal.keys.privateKey, sealedBytes(previous, seal.entries.length, time, commit)));
  seal.entries.push({ time, minor, salt, data, commit, sig });
  seal.last = minor;
}
async function buildSeal(owner) {
  const keys = await crypto.subtle.generateKey(ECDSA, false, ['sign', 'verify']);
  owner.seal = { keys, key: new Uint8Array(await crypto.subtle.exportKey('spki', keys.publicKey)), entries: [], backup: null };
  for (const [i, minor] of owner.samples.entries()) {
    // 08:14 UTC each day, and never later than now.
    await appendSeal(owner, Math.min((lastDay - owner.samples.length + 1 + i) * day + 29_640_000, Date.now() - 60_000), minor);
  }
}
const sealsReady = globalThis.crypto?.subtle ? Promise.all(accounts.map(buildSeal)) : Promise.reject();
sealsReady.catch(() => {});
// A save, an undo or a reset each add an entry. Nothing is ever replaced.
let sealQueue = sealsReady;
function syncSeals() {
  return sealQueue = sealQueue.then(async () => {
    for (const owner of accounts) {
      if (owner.seal.last !== owner.samples.at(-1) || owner.resave) await appendSeal(owner, Date.now(), owner.samples.at(-1));
      owner.resave = false;
    }
  });
}
const regionName = new Intl.DisplayNames(['en'], { type: 'region' });
const sealTime = dateFormat({ day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });
async function renderSeal() {
  const verdict = $('#verdict');
  const owner = account;
  try { await syncSeals() } catch {
    verdict.replaceChildren(make('strong', 'This browser cannot run the check.'), make('p', 'Sealing needs a secure connection and a current browser.'));
    return;
  }
  const seal = owner.seal;
  const result = await checkSeal(seal);
  if (owner !== account || location.hash !== '#seal') return;
  const broken = result.failed !== undefined;
  verdict.classList.toggle('broken', broken);
  if (broken) {
    const when = shortDate.format(seal.entries[result.failed].time);
    verdict.replaceChildren(make('strong', 'Changed after it was saved.'),
      make('p', 'The entry for ' + when + ' fails its signature. It and every later entry are rejected.'));
  } else {
    verdict.replaceChildren(make('strong', 'Intact.'),
      make('p', seal.entries.length + ' entries. None changed.'));
    $('#print code').textContent = result.head;
  }
  $('#print').hidden = broken;
  // What the newest entry says. A typed entry names no holder or account: only a bank's reply can.
  const newest = seal.entries.at(-1);
  $('#facts').hidden = broken;
  $('#facts').replaceChildren(...[
    ['Bank', owner.bank + ', ' + regionName.of(owner.country)],
    ['Amount', masked ? '••••••' : money(newest.minor)],
    ['Saved', sealTime.format(newest.time) + ' UTC'],
    ['Source', 'Typed by you'],
    ['Holder', 'Not confirmed'],
    ['Account', 'Not confirmed']
  ].flatMap(([name, value]) => [make('dt', name), make('dd', value)]));
  $('#forge').textContent = 'Add ' + account.symbol + '1,000 to a balance';
  $('#forge').hidden = $('#erase').hidden = broken;
  $('#repair').hidden = !broken;
  const latest = seal.entries.length - 1;
  $('#chain').replaceChildren(...seal.entries.slice(-8).reverse().map((entry, j) => {
    const i = latest - j, row = document.createElement('tr');
    const replaced = seal.entries.slice(i + 1).some(later => Math.floor(later.time / day) === Math.floor(entry.time / day));
    row.className = broken && i === result.failed ? 'bad' : broken && i > result.failed ? 'after' : replaced ? 'was' : '';
    row.insertCell().textContent = sealTime.format(entry.time);
    row.insertCell().textContent = masked ? '••••••' : money(entry.minor) + (replaced ? ' · replaced' : '');
    row.insertCell().textContent = broken && i >= result.failed ? (i === result.failed ? 'broken' : 'rejected') : entry.seal;
    return row;
  }));
}
async function alter(change) {
  const seal = account.seal;
  seal.backup = seal.entries;
  seal.entries = seal.entries.map(entry => ({ ...entry }));
  await change(seal.entries);
}
function restore(seal) {
  if (!seal?.backup) return;
  seal.entries = seal.backup;
  seal.backup = null;
}
// What someone editing the saved file could do: rewrite the amount and its commitment. They cannot re-sign it.
async function addThousand(entry) {
  entry.minor += 100000;
  entry.data = balanceData(account, entry.minor);
  entry.commit = await commitment(entry.salt, entry.data);
}
async function tamper(change) {
  await alter(entries => change(entries, entries.length - 4));
  await renderSeal();
  $('#repair').focus({ preventScroll: true });
}
$('#forge').onclick = () => tamper((entries, i) => addThousand(entries[i]));
$('#erase').onclick = () => tamper((entries, i) => entries.splice(i, 1));
$('#repair').onclick = () => {
  restore(account.seal);
  renderSeal().then(() => $('#forge').focus({ preventScroll: true }));
};
// openssl and Java read DER signatures. WebCrypto writes the two numbers side by side.
function der(raw) {
  const integer = bytes => {
    let start = 0;
    while (start < 31 && !bytes[start]) start++;
    const body = [...bytes.slice(start)];
    return body[0] & 128 ? [2, body.length + 1, 0, ...body] : [2, body.length, ...body];
  };
  const body = [...integer(raw.slice(0, 32)), ...integer(raw.slice(32))];
  return new Uint8Array([48, body.length, ...body]);
}
function sealedLog() {
  const { key, entries } = account.seal, shown = entries.at(-1);
  return JSON.stringify({
    format: 'asof-seal/1', key: b64(key),
    entries: entries.map(entry => ({ time: entry.time, commit: b64(entry.commit), sig: b64(der(entry.sig)) })),
    opened: { [entries.length - 1]: { salt: b64(shown.salt), data: b64(shown.data) } }
  }, null, 1);
}
$('#export-seal').onclick = () => {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob([sealedLog()], { type: 'application/json' }));
  link.download = 'asof-sealed-' + account.name.toLowerCase() + '.json';
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
};
// The tour follows one balance: saved on a normal day, read during an outage, then checked against its seal.
const tourCopy = {
  1: ['Save your ', 'balance.', 'Copy it from your bank. No login.'],
  saved: ['Saved on ', 'your phone.', 'That’s all you do.'],
  2: ['Your bank goes ', 'down.', 'AsOf still has it, with no connection.'],
  3: ['Was it ', 'changed?', 'Edit it later and the seal breaks. Not in the app yet.']
};
let walk = 1, walkSaved = false, retries = 0;
async function renderTour() {
  const owner = account;
  const form = walk === 1 && !walkSaved;
  const [title, accent, body] = tourCopy[walk === 1 && walkSaved ? 'saved' : walk];
  $('#tour-title').replaceChildren(title, make('em', accent));
  $('#tour-text').textContent = body;
  for (const button of $$('[data-walk]')) {
    const step = Number(button.dataset.walk);
    button.setAttribute('aria-current', step === walk ? 'step' : 'false');
    button.classList.toggle('done', step < walk || step === 1 && walkSaved);
  }
  $('.stage').classList.toggle('check', walk === 3);
  $('#bank-up').hidden = walk > 1;
  $('#bank-down').hidden = walk === 1;
  $('#bank-name').textContent = $('#walk-bank').textContent = owner.bank;
  $('#bank-account').textContent = owner.name + ' account';
  $('#bank-amount').textContent = masked ? '••••••' : money(owner.initial);
  $('#walk-form').hidden = !form;
  $('#walk-saved').hidden = form;
  $('#walk-currency').textContent = owner.currency;
  const field = $('#walk-amount');
  field.type = masked ? 'password' : 'text';
  // Start from the bank's figure, so one tap saves it.
  if (form && !field.value && document.activeElement !== field) field.value = (owner.initial / 100).toFixed(2);
  $('#asof-state').textContent = walk === 1 ? 'On your phone' : 'No connection';
  $('#tour-next').hidden = form;
  $('#tour-log').hidden = $('#tour-end').hidden = walk < 3;
  let entry, broken = false;
  try {
    await syncSeals();
    broken = (await checkSeal(owner.seal)).failed !== undefined;
    entry = owner.seal.entries.at(-1);
  } catch { /* No WebCrypto. The tour still shows the saved balance. */ }
  if (owner !== account || !inTour()) return;
  $('#walk-shown').textContent = masked ? '••••••' : money(entry ? entry.minor : owner.samples.at(-1));
  $('#walk-as-of').textContent = 'As of ' + (entry ? sealTime.format(entry.time) + ' UTC' : stamp(0, longDate));
  // The phone lists today's entry once it is saved.
  const shown = [...owner.samples.slice(0, -1), entry ? entry.minor : owner.samples.at(-1)];
  $('#walk-recent').replaceChildren(...[0, 1, 2].map(i => {
    const age = i + (form ? 1 : 0), row = make('div', '');
    row.append(make('dt', stamp(age)), make('dd', masked ? '••••••' : money(shown.at(-1 - age))));
    return row;
  }));
  const low = Math.min(...shown), span = Math.max(...shown) - low || 1;
  $('#walk-line').toggleAttribute('hidden', masked);
  $('#walk-line polyline').setAttribute('points', shown.map((v, i) => i * 290 / (shown.length - 1) + ',' + (57 - 54 * (v - low) / span)).join(' '));
  const line = $('#walk-seal');
  line.hidden = walk < 3;
  line.classList.toggle('broken', broken || !entry);
  line.textContent = !entry ? 'This browser cannot run the check.' : broken ? 'Changed after saving.' : 'Seal intact.';
  $('.asof-app').classList.toggle('broken', broken && walk === 3);
  $('#tour-next').replaceChildren(walk === 1 ? 'Take the bank down' : walk === 2 ? 'Check the seal' : broken ? 'Undo' : 'Add ' + owner.symbol + '1,000 to it');
  if (walk === 3 && !entry) $('#tour-next').hidden = true;
}
function setWalk(step) {
  return move(() => {
    restore(account.seal);
    walk = step;
    retries = 0;
    endRetry();
    $('#bank-status').textContent = '';
    const shown = render();
    $('#tour-title').focus({ preventScroll: true });
    window.scrollTo(0, 0);
    return shown;
  });
}
for (const button of $$('[data-walk]')) button.onclick = () => {
  if (button.dataset.walk === '1') walkSaved = false;
  setWalk(Number(button.dataset.walk));
};
$('#walk-form').onsubmit = event => {
  event.preventDefault();
  const field = $('#walk-amount');
  const minor = parseMinor(field.value);
  if (minor === null) {
    field.setAttribute('aria-invalid', 'true');
    $('#walk-issue').textContent = amountIssue;
    field.focus();
    return;
  }
  account.samples[account.samples.length - 1] = minor;
  account.resave = walkSaved = true;
  field.value = '';
  render();
  $('#tour-next').focus({ preventScroll: true });
};
$('#walk-amount').oninput = () => {
  $('#walk-amount').removeAttribute('aria-invalid');
  $('#walk-issue').textContent = '';
};
let retry;
function endRetry() {
  clearTimeout(retry);
  $('#bank-retry').disabled = false;
  $('#bank-retry').classList.remove('busy');
}
$('#bank-retry').onclick = () => {
  $('#bank-retry').disabled = true;
  $('#bank-retry').classList.add('busy');
  $('#bank-status').textContent = 'Trying…';
  retry = setTimeout(() => {
    endRetry();
    $('#bank-status').textContent = 'Still down. Tried ' + (++retries) + (retries === 1 ? ' time.' : ' times.');
  }, 900);
};
$('#tour-next').onclick = async () => {
  if (walk < 3) return setWalk(walk + 1);
  if (account.seal.backup) restore(account.seal);
  else await alter(entries => addThousand(entries.at(-1)));
  await renderTour();
  $('#tour-next').focus({ preventScroll: true });
};
$('#to-seal').onclick = () => { outage.close(); location.hash = '#seal' };
accounts.forEach(a => a.initial = a.samples.at(-1));
render();
new ResizeObserver(draw).observe(plot);
