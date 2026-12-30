# NoteTalker for Firefox

The desktop side of NoteTalker. Notes and checklists in a toolbar tab or the sidebar, stored in the browser. If you want them on your phone too, it can sync with the Android app through your own server.

Needs Firefox 140 or newer (142 on Android). There's no build step and no npm dependencies, it's just the files in this folder.

## Trying it

Go to `about:debugging`, pick "This Firefox", then "Load Temporary Add-on" and choose `manifest.json`. It goes away when you restart Firefox.

The toolbar button opens NoteTalker in a tab. The sidebar is under View > Sidebars.

## Syncing with the phone

1. Run the relay (see `../relay/README.md`) somewhere your phone can reach over https.
2. Open the extension's options page and enter the server address. If the server wants a registration key, put that in too.
3. Press "Pair phone". A QR code shows up.
4. On the phone: Settings, Local Server Sync on, then scan the code.

The code is good for five minutes. It carries the encryption key, so anyone who scans it can read your notes. Pairing again with the same setup shows the same key, which is how you add a second phone.

Sync only runs while NoteTalker is open in the browser. Unpairing deletes the copy on the server. Your notes stay in the browser.

The options page warns you if the address is `http`. The Android app refuses anything but https, so that only works for testing.

## What's in here

| File | What it does |
|---|---|
| `manifest.json`, `background.js` | Manifest and the toolbar button |
| `app.html`, `app.js`, `app.css` | The notes UI |
| `notes.js`, `store.js` | Note model and browser storage |
| `crypto.js` | Encryption: AES-256-GCM, the note's uuid as associated data |
| `sync.js` | Talks to the relay |
| `qr.js`, `vendor/qrcode.js` | Draws the pairing QR code |
| `options.html`, `options.js` | Server address and pairing |

`vendor/qrcode.js` is [qrcode-generator](http://www.d-project.com/) by Kazuhiko Arase, MIT. The licence is in `vendor/qrcode.LICENSE.txt`.

## Tests

```
node --test extension/*.test.js
```

(from the repo root). They cover the crypto, the notes logic and the sync client. They run under Node, so none of this has been exercised in an actual Firefox beyond loading it by hand. `crypto-vector.json` is shared with the Android tests. To regenerate it, run `node extension/gen-vector.mjs`, and then the Android side has to match.

## Publishing

Zip the folder for addons.mozilla.org. Leave out the `*.test.js` files, `gen-vector.mjs`, `crypto-vector.json` and `package.json`. Nothing here is minified or generated, so reviewers can read the source as it is.
