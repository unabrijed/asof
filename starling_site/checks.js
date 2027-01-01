'use strict';
const providers = [...document.querySelectorAll('.provider')];
const download = document.querySelector('#download');
const clear = document.querySelector('#clear');
const results = new Map();
const running = new Map();

// Animates a change of view. Without support, or with reduced motion, the change just happens.
function move(update) {
  if (!document.startViewTransition || matchMedia('(prefers-reduced-motion:reduce)').matches) return update();
  const view = document.startViewTransition(update);
  view.ready.catch(() => {}); // A newer change can skip this animation.
  return view.updateCallbackDone;
}

// The country lives in the address, so a link can open one country's checks.
const countries = [...document.querySelectorAll('[data-country]')];
function showCountry() {
  const chosen = countries.find(button => button.dataset.country && '#' + button.dataset.country === location.hash) || countries[0];
  for (const button of countries) button.setAttribute('aria-pressed', button === chosen);
  for (const row of providers) row.hidden = Boolean(chosen.dataset.country) && !row.dataset.countries.split(' ').includes(chosen.dataset.country);
  updateActions();
}
for (const button of countries) button.onclick = () => {
  history.replaceState(null, '', '#' + button.dataset.country);
  move(showCountry);
};
window.addEventListener('hashchange', () => move(showCountry));

function updateActions() {
  const passed = [...results.values()].filter(result => result.status === 'passed').length;
  const shown = providers.filter(row => !row.hidden);
  const available = shown.filter(row => row.dataset.setup === 'Configured').length;
  document.querySelector('#check-summary').textContent = running.size
    ? running.size + ' in progress · ' + passed + ' passed'
    : results.size ? passed + ' of ' + results.size + ' checks passed'
    : available + ' of ' + shown.length + (shown.length === 1 ? ' provider' : ' providers') + ' available';
  download.disabled = !results.size || running.size > 0;
  clear.disabled = !results.size && !running.size;
}

function reset(row) {
  const id = row.dataset.id;
  const ready = row.dataset.setup === 'Configured';
  const button = row.querySelector('button');
  delete row.dataset.stage;
  row.dataset.status = ready ? 'untested' : 'unconfigured';
  row.querySelector('small').textContent = ready ? '' : 'Not set up on this site yet.';
  row.querySelector('.answer').textContent = '';
  button.disabled = !ready;
  button.textContent = needsApproval(id) ? 'Connect' : 'Run check';
  button.onclick = () => run(row);
}

const approvals = {
  starling: {host: /^oauth-sandbox\.starlingbank\.com$/, callback: '/callback'},
  truelayer: {host: /^auth\.truelayer-sandbox\.com$/, callback: '/truelayer/callback'},
  finverse: {host: /^link\.[a-z]+\.finverse\.net$/, callback: '/finverse/callback'}
};

function needsApproval(id) {
  return Object.hasOwn(approvals, id);
}

const errors = {
  blocked: 'Allow pop-ups and try again.',
  denied: 'Approval declined.',
  expired: 'Approval expired. Please reconnect.',
  cancelled: 'Check cancelled.',
  setup: 'Sandbox setup required.',
  approval: 'Approval failed. Reconnect and try again.',
  limit: 'Request limit reached. Try again later.',
  balance: 'The sandbox did not return a valid balance.',
  network: 'Could not reach the checks service.',
  timeout: 'The balance request timed out.'
};

async function post(path, data, signal) {
  const response = await fetch('/checks/' + path, {
    method: 'POST', headers: {'Content-Type':'application/json'}, credentials: 'omit',
    body: JSON.stringify(data), cache: 'no-store', redirect: 'error', signal
  });
  if (response.status === 429) throw 'limit';
  if (response.status === 503) throw 'setup';
  const body = await response.json();
  if (!response.ok) throw body.error === 'approval' || path.endsWith('/start') ? 'approval' : 'balance';
  return body;
}

function base64url(bytes) {
  return btoa(String.fromCharCode(...bytes)).replaceAll('+','-').replaceAll('/','_').replaceAll('=','');
}

async function approve(id, status, button, signal) {
  const popup = window.open('about:blank', '_blank');
  if (!popup) throw 'blocked';
  popup.opener = null;
  let channel;
  try {
    const verifier = base64url(crypto.getRandomValues(new Uint8Array(32)));
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
    const {url, state, ticket} = await post(id + '/start', {challenge: base64url(new Uint8Array(digest))}, signal);
    const starling = id === 'starling';
    const {host, callback} = approvals[id];
    const target = new URL(url);
    const redirect = target.searchParams.get('redirect_uri');
    // Finverse keeps the redirect address inside its own link token.
    if (target.protocol !== 'https:' || !host.test(target.host) ||
        (id !== 'finverse' && redirect !== location.origin + callback)) throw 'setup';
    channel = new BroadcastChannel('asof-' + state);
    status.textContent = starling
      ? 'Waiting for your approval. Skip the phone form.'
      : 'Waiting for sandbox approval…';
    if (status.nextElementSibling) status.nextElementSibling.open = true;
    const code = await new Promise((resolve, reject) => {
      channel.onmessage = ({data}) => {
        if (data?.path !== callback) return;
        channel.postMessage('received');
        if (data.code) resolve(data.code);
        else reject('denied');
      };
      signal.addEventListener('abort', () => reject(signal.reason), {once:true});
      popup.location.replace(url);
    });
    status.textContent = 'Approved. Read the sample balance to finish.';
    await new Promise((resolve, reject) => {
      button.textContent = 'Read balance';
      button.onclick = resolve;
      signal.addEventListener('abort', () => reject(signal.reason), {once:true});
    });
    return {state, ticket, verifier, code};
  } finally {
    channel?.close();
    popup.close();
  }
}

async function run(row) {
  const id = row.dataset.id;
  const button = row.querySelector('button');
  const status = row.querySelector('small');
  const controller = new AbortController();
  running.set(id, controller);
  results.delete(id);
  updateActions();
  row.dataset.status = 'running';
  row.querySelector('.answer').textContent = '';
  status.textContent = 'Connecting…';
  button.textContent = 'Cancel';
  button.onclick = () => controller.abort('cancelled');
  let timer = setTimeout(() => controller.abort('expired'), 300000);
  const result = {provider: id};
  let started = performance.now();
  try {
    const args = needsApproval(id) ? await approve(id, status, button, controller.signal) : {};
    clearTimeout(timer);
    timer = setTimeout(() => controller.abort('timeout'), id === 'finverse' ? 60000 : 40000);
    status.textContent = 'Reading balance…';
    row.dataset.stage = 'reading';
    button.textContent = 'Cancel';
    button.onclick = () => controller.abort('cancelled');
    started = performance.now();
    const {minor, currency} = await post(id, args, controller.signal);
    if (!Number.isSafeInteger(minor) || !['HKD','SGD','MYR','PHP','GBP','USD','EUR'].includes(currency)) throw 'balance';
    const digits = String(Math.abs(minor)).padStart(3, '0');
    const amount = (minor < 0 ? '-' : '') + digits.slice(0,-2) + '.' + digits.slice(-2);
    Object.assign(result, {status:'passed', amount, currency});
  } catch (error) {
    const reason = controller.signal.reason || error;
    result.status = reason === 'cancelled' ? 'cancelled' : 'failed';
    result.error = Object.hasOwn(errors, reason) ? reason : 'network';
  } finally {
    clearTimeout(timer);
  }
  if (running.get(id) !== controller) return;
  running.delete(id);
  result.checkedAt = new Date().toISOString();
  result.durationMs = Math.round(performance.now() - started);
  results.set(id, result);
  move(() => {
    if (results.get(id) !== result) return; // Cleared or run again meanwhile.
    reset(row);
    row.dataset.status = result.status;
    status.textContent = result.error ? errors[result.error] :
      'Passed in ' + (result.durationMs / 1000).toFixed(1) + ' s';
    if (result.status === 'passed') {
      // Hong Kong and Singapore dollars need their code: both would print as $.
      row.querySelector('.answer').textContent = new Intl.NumberFormat('en-GB',
        {style: 'currency', currency: result.currency, currencyDisplay: ['GBP', 'USD', 'EUR'].includes(result.currency) ? 'narrowSymbol' : 'code'}).format(result.amount);
      button.textContent = 'Run again';
    }
    updateActions();
  });
}

function clearResults() {
  for (const controller of running.values()) controller.abort('cancelled');
  running.clear();
  results.clear();
  providers.forEach(reset);
  updateActions();
}
clear.onclick = () => move(clearResults);
window.addEventListener('pagehide', clearResults);
download.onclick = () => {
  const checks = providers.map(row => results.get(row.dataset.id) ||
    {provider: row.dataset.id, status: row.dataset.status});
  const report = {environment: 'sandbox', exportedAt: new Date().toISOString(), checks};
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob([JSON.stringify(report, null, 2)], {type:'application/json'}));
  link.download = 'asof-checks-' + Date.now() + '.json';
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
};
clearResults();
showCountry();
