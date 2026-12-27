'use strict';

const select = selector => document.querySelector(selector);

// Each contour follows a slightly different pair of curves across the hero.
const waves = select('.waves g');
for (let i = 0; i < 45; i++) {
  const t = i / 44;
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  path.setAttribute('d', `M-10 ${465 + 195*t}
    C${200 + 100*t} ${620 + 85*t} ${364 + 130*t} ${740 - 220*t} 745 ${518 + 115*t}
    S1180 ${70 + 560*t} 1450 ${202 + 160*t}`);
  waves.append(path);
}

// Fictional GBP entries in pence, matching the dashboard’s everyday account.
const historyGBP = [
  404820, 413700, 412500, 421250, 414820, 424450, 431510, 429000, 434500, 419220,
  416400, 422250, 419900, 429100, 443500, 442900, 452300, 441660, 439420, 446160,
  448200, 441990, 459210, 468940, 466200, 478420, 473900, 479430, 475010, 486240
];
// Use the same UTC dates as the browser demo, including around local midnight.
const latest = new Date();
function sampleDate(offset, month) {
  const date = new Date(latest);
  date.setUTCDate(date.getUTCDate() - offset);
  return date.toLocaleDateString('en-GB', { day: 'numeric', month, timeZone: 'UTC' });
}
select('.as-of').textContent = 'As of ' + sampleDate(0, 'long');
document.querySelectorAll('.screen dt').forEach((label, i) => {
  label.textContent = sampleDate(i, 'short');
});

const ranges = document.querySelectorAll('[data-days]');
function draw(days) {
  const values = historyGBP.slice(-days);
  const low = Math.min(...values);
  const high = Math.max(...values);
  const points = values.map((v, i) => [
    4 + 256 * i / (days - 1),
    93 - 84 * (v - low) / (high - low || 1)
  ]);
  const line = 'M' + points.join(' L');
  select('#line').setAttribute('d', line);
  select('#area').setAttribute('d', line + ' V107 H4 Z');
  select('#end').setAttribute('cx', points.at(-1)[0]);
  select('#end').setAttribute('cy', points.at(-1)[1]);
  const change = (values.at(-1) - values[0]) / 100;
  select('#change').textContent = (change >= 0 ? '↗ £' : '↘ £') + Math.abs(change).toFixed(2);
  select('#period').textContent = 'in ' + days + ' days';
  for (const button of ranges) {
    button.setAttribute('aria-pressed', Number(button.dataset.days) === days);
  }
}
for (const button of ranges) {
  button.addEventListener('click', () => draw(Number(button.dataset.days)));
}
draw(30);

const eye = select('#visibility');
eye.addEventListener('click', () => {
  const hidden = select('.screen').classList.toggle('masked');
  eye.setAttribute('aria-label', hidden ? 'Show balances' : 'Hide balances');
  for (const value of document.querySelectorAll('.value')) {
    value.setAttribute('aria-hidden', hidden);
  }
});

const toggle = select('.toggle');
const menu = select('#menu');
function setMenu(open) {
  toggle.setAttribute('aria-expanded', open);
  menu.classList.toggle('open', open);
}
function revealAnswer() {
  const target = document.getElementById(location.hash.slice(1));
  if (target instanceof HTMLDetailsElement) target.open = true;
}
revealAnswer();
window.addEventListener('hashchange', revealAnswer);
select('[href="#privacy"]').addEventListener('click', () => {
  select('#privacy').open = true;
});
document.addEventListener('click', event => {
  setMenu(toggle.contains(event.target) && !menu.classList.contains('open'));
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && menu.classList.contains('open')) {
    setMenu(false);
    toggle.focus();
  }
});

const form = select('#waitlist');
const email = form.elements.email;
const submit = form.querySelector('button');
const statusLine = select('#waitlist-status');
const submitText = submit.querySelector('span');
const idleText = submitText.textContent;

function confirmSignup(position) {
  form.reset();
  form.classList.add('joined');
  const title = document.createElement('strong');
  if (Number.isSafeInteger(position) && position > 0) {
    const spot = document.createElement('span');
    spot.textContent = '#' + position.toLocaleString('en-GB');
    title.append('You’re ', spot, ' on the waitlist.');
    const line = document.createElement('span');
    line.textContent = 'One less number to remember.';
    statusLine.replaceChildren(title, line);
  } else {
    // A cached, earlier version of the endpoint can confirm without a number.
    title.textContent = 'You’re on the waitlist.';
    statusLine.replaceChildren(title);
  }
  select('.header-join').textContent = 'Spot saved';
  select('#waitlist-note').textContent = 'We’ll email you at launch.';
  statusLine.tabIndex = -1;
  statusLine.focus({ preventScroll: true });
}

for (const join of document.querySelectorAll('[data-join]')) {
  join.addEventListener('click', event => {
    event.preventDefault();
    form.scrollIntoView({ block: 'center' });
    (form.classList.contains('joined') ? statusLine : email).focus({ preventScroll: true });
  });
}

email.addEventListener('input', () => {
  email.removeAttribute('aria-invalid');
  statusLine.textContent = '';
});
form.addEventListener('submit', async event => {
  event.preventDefault();
  if (submit.disabled || form.classList.contains('joined')) return;
  statusLine.textContent = '';
  submit.disabled = true;
  email.readOnly = true;
  submitText.textContent = 'Joining…';
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 15000);
  try {
    const response = await fetch(form.action, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: email.value.trim(), website: form.elements.website.value }),
      signal: controller.signal
    });
    if (response.status === 400) {
      email.setAttribute('aria-invalid', 'true');
      statusLine.textContent = 'Check your email address and try again.';
      email.focus();
    } else {
      if (!response.ok) throw new Error('Unavailable');
      const result = await response.json();
      if (result.ok !== true) throw new Error('Unavailable');
      confirmSignup(result.position);
    }
  } catch {
    statusLine.textContent = 'We couldn’t save your email. Please try again in a moment.';
  } finally {
    clearTimeout(timer);
    submit.disabled = false;
    email.readOnly = false;
    submitText.textContent = idleText;
  }
});
