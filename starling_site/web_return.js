'use strict';
const params = new URLSearchParams(location.search);
history.replaceState(null, '', location.pathname);
const channel = new BroadcastChannel('hardbound-' + params.get('state'));
const message = document.querySelector('.prose p');
channel.onmessage = () => {
  channel.close();
  message.textContent = 'You can close this window and return to API checks.';
  window.close();
};
channel.postMessage({path: location.pathname, code: params.get('code')});
setTimeout(() => {
  channel.close();
  message.textContent = 'If the checks tab is still waiting, cancel the check and try again in this browser.';
}, 5000);
