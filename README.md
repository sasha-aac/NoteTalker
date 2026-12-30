# NoteTalker

A notes app for Android that reads your notes out loud. Notes and checklists, reminders, labels, colours, pinning, archive. Everything stays on the phone unless you turn sync on.

There are three pieces in this repo:

- `app/` is the Android app. This is the main thing.
- `extension/` is a Firefox extension with the same notes, for the desktop.
- `relay/` is a small server that passes encrypted notes between the two. It's optional and you host it yourself.

If you only want the app, ignore the other two folders.

## Building the app

You need JDK 17 or newer and the Android SDK. Point `local.properties` at the SDK (Android Studio does this for you), then:

```
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
```

The release build is minified. It only gets signed if you give Gradle a keystore, otherwise you get `app-release-unsigned.apk`. Put these in `~/.gradle/gradle.properties`, not in the repo:

```
NOTETALKER_STORE_FILE=/path/to/release.jks
NOTETALKER_STORE_PASSWORD=...
NOTETALKER_KEY_ALIAS=...
NOTETALKER_KEY_PASSWORD=...
```

Then `./gradlew :app:assembleRelease`.

Min SDK is 24, target is 34.

## Sync

Sync is off by default. When you turn it on, the phone and the extension share a key that never goes to the server. Notes are encrypted with it before they're uploaded, so the relay only holds data it can't read. See `relay/README.md` for what it can still see.

To pair, open the extension's settings, enter your server address and press "Pair phone". On the phone, go to Settings, turn on Local Server Sync and scan the QR code. The code expires after five minutes. Anyone who scans it can read and change your notes, so don't post a screenshot of it.

Images aren't synced yet, and they aren't in the export file either. Text, checklists, labels, colours, pinned and archived all sync. Reminders stay on the phone.

## Backup

Settings has Export and Import. The file is plain JSON, so it isn't encrypted. Importing the same file twice won't duplicate notes.

Android's own backup also covers the notes. It leaves out the sync credentials, so after restoring on a new phone you pair again.

## Tests

```
./gradlew :app:testDebugUnitTest
node --test extension/*.test.js
node --test relay/*.test.js
```

`extension/crypto-vector.json` is a test vector used by both the Android and the JS tests. If you change the encryption format, change it in both places or the tests will tell you.

## Licences

NoteTalker itself is MIT licensed, see `LICENSE`. Third-party licences are in `THIRD_PARTY_NOTICES.txt`, and in the app under "Open-source licences".
