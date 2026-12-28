import { browserStore as store } from './store.js';
import { PAIRING_LIFETIME_MS, createSyncer, normalizeRelayUrl } from './sync.js';
import { clearQr, drawQr } from './qr.js';

const $ = (id) => document.getElementById(id);
const syncer = createSyncer({ store });
let countdown = null;

function showError(message) {
  $('error').textContent = message ?? '';
  $('error').hidden = !message;
}

function hideQr() {
  clearInterval(countdown);
  clearQr($('qr'));
  $('qr-box').hidden = true;
}

function showQr(pairing) {
  const expiresAt = Date.now() + PAIRING_LIFETIME_MS;
  drawQr($('qr'), syncer.pairingLink(pairing, expiresAt));
  $('qr-box').hidden = false;
  clearInterval(countdown);
  const update = () => {
    const left = expiresAt - Date.now();
    if (left <= 0) {
      hideQr();
      $('pair').textContent = 'Show a new code';
      showError('The pairing code expired. Show a new one.');
      return;
    }
    const s = Math.ceil(left / 1000);
    $('qr-timer').textContent = `Code expires in ${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
  };
  update();
  countdown = setInterval(update, 1000);
}

async function refresh() {
  const [settings, pairing] = await Promise.all([store.getSettings(), store.getPairing()]);
  $('relay-url').value = pairing?.relayUrl ?? settings.relayUrl;
  $('relay-url').disabled = !!pairing; // changing the server means unpairing first
  $('registration-key').value = settings.registrationKey;
  $('registration-key').disabled = !!pairing;
  $('http-warning').hidden = !/^http:/i.test($('relay-url').value.trim());
  $('unpair').hidden = !pairing;
  $('pair').textContent = pairing ? 'Show pairing code' : 'Pair phone';
  $('pair-state').textContent = pairing
    ? 'Paired. Notes sync while NoteTalker is open in this browser.'
    : 'Not paired. Enter your server address, then choose Pair phone.';
}

$('relay-url').addEventListener('input', () => {
  $('http-warning').hidden = !/^http:/i.test($('relay-url').value.trim());
});

$('pair').addEventListener('click', async () => {
  showError('');
  $('pair').disabled = true;
  try {
    let pairing = await store.getPairing();
    if (!pairing) {
      const relayUrl = normalizeRelayUrl($('relay-url').value);
      if (!relayUrl) throw new Error('Enter a valid server address, for example https://notes.example.com');
      const registrationKey = $('registration-key').value;
      await store.saveSettings({ relayUrl, registrationKey });
      pairing = await syncer.createPairing({ relayUrl, registrationKey });
      await refresh();
    }
    showQr(pairing);
  } catch (e) {
    showError(e.message || 'Could not create the pairing');
  } finally {
    $('pair').disabled = false;
  }
});

$('unpair').addEventListener('click', async () => {
  if (!confirm('Unpair? The copy on the server is deleted. Notes stay in this browser and on the phone, but stop syncing.')) return;
  showError('');
  hideQr();
  try {
    await syncer.unpair();
  } catch (e) {
    if (!confirm(`${e.message}\n\nUnpair anyway? The server copy will not be deleted.`)) return;
    await syncer.unpair({ force: true });
  }
  await refresh();
});

refresh();
