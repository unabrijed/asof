'use strict';

// The two series are fictional amounts in pence and cents, newest entry last.
const accounts = [
  {
    name: 'Everyday', currency: 'GBP', symbol: '£',
    samples: [404820,413700,412500,421250,414820,424450,431510,429000,434500,419220,
      416400,422250,419900,429100,443500,442900,452300,441660,439420,446160,
      448200,441990,459210,468940,466200,478420,473900,479430,475010,486240]
  },
  {
    name: 'Checking', currency: 'USD', symbol: '$',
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
$('.brand').setAttribute('href', '#overview');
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
function make(tag, text) {
  const node = document.createElement(tag);
  node.textContent = text;
  return node;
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
  if (masked || inHistory() || !plot.clientWidth) {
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
    if (link.hash === (history ? '#history' : '#overview')) link.setAttribute('aria-current','page');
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
  $('#heading').textContent = history ? 'History' : 'Balance overview';
  $('#label').textContent = account.name + ' account · ' + account.currency;
  $('#visibility').setAttribute('aria-label', masked ? 'Show balances' : 'Hide balances');
  showAmount(history ? selectedAge : 0);
  if (history) renderCalendar();
  $('#reset').hidden = !accounts.some(a => a.initial !== a.samples.at(-1));
  renderEntries(history);
  draw();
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
  button.onclick = () => {
    account = accounts[Number(button.dataset.index)];
    feedback.replaceChildren();
    render();
  };
}
for (const button of $$('[data-days]')) {
  button.onclick = () => { days = Number(button.dataset.days); render() };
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

function clearIssue() {
  input.removeAttribute('aria-invalid');
  $('#issue').textContent = '';
}
$('#edit').onclick = () => {
  $('#account-name').textContent = account.name + ' account · ' + stamp(0,longDate);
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
  const match = /^(-?)(\d{1,7})(?:[.,](\d{1,2}))?$/.exec(input.value.trim());
  if (!match) {
    input.setAttribute('aria-invalid','true');
    $('#issue').textContent = 'Use up to 7 digits and 2 decimal places, without thousands separators.';
    input.focus();
    return;
  }
  const minor = Number(match[2])*100 + Number((match[3] || '').padEnd(2,'0'));
  const samples = account.samples;
  const previous = samples.at(-1);
  samples[samples.length - 1] = match[1] ? -minor : minor;
  oldestFirst = false;
  selectedAge = 0;
  month = monthStart(lastDay);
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
  $('#outage-account').textContent = account.name;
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
  $('#saved-account').textContent = account.name + ' account · Sample';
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
window.onhashchange = () => {
  selectedAge = 0;
  month = monthStart(lastDay);
  syncLayout();
  render();
  $('#heading').focus({preventScroll:true});
  window.scrollTo(0,0);
};
accounts.forEach(a => a.initial = a.samples.at(-1));
render();
new ResizeObserver(draw).observe(plot);
