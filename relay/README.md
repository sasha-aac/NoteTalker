# NoteTalker relay

A small server that holds encrypted notes so the phone and the Firefox extension can sync. You run it yourself. One file, no dependencies, SQLite for storage.

It needs Node 22.13 or newer, because it uses the built-in `node:sqlite`.

```
cd relay
node server.js
```

It listens on `127.0.0.1:8787` and keeps its data in `./data/relay.db`.

## What it can and can't see

Notes are encrypted on the phone or in the browser before they get here, and the key never leaves those two. The relay stores blobs it can't open.

It can still see when you sync, how many notes you have, roughly how big each is, and your IP address. If that matters, put it somewhere you trust.

## Settings

Environment variables:

| Variable | Default | |
|---|---|---|
| `PORT` | `8787` | |
| `HOST` | `127.0.0.1` | |
| `RELAY_DB` | `./data/relay.db` | Where the database lives. Back this up. |
| `REGISTRATION_KEY` | none | If set, creating a new pairing needs this in an `X-Registration-Key` header. Worth setting if the server is public. |
| `TRUST_PROXY` | off | Set to `1` behind Caddy or nginx so rate limits use the real client address. Don't set it if nothing is in front of the relay, since anyone could fake the header. |

Limits, with their defaults. Right now they can only be changed through `createRelay()`'s options, not the environment: 300 requests a minute per IP, 20 new pairings an hour per IP, 1000 pairings in total, 20 live connections per pairing, 20,000 notes per pairing, 512 KB per note, 4 MB per request.

## Putting it online

Use https. The Android app won't talk to anything else. With Caddy it's about two lines:

```
notes.example.com {
    reverse_proxy 127.0.0.1:8787
}
```

Run it with `TRUST_PROXY=1`. Live updates use server-sent events, so if you use nginx, turn off buffering for the proxy (the relay already sends `X-Accel-Buffering: no`).

Keep it running with whatever you normally use, systemd for example. There's a health check at `/healthz`.

There's no admin page. To remove someone's data, unpair from the app or the extension, or delete the database.

## API

Everything is JSON. The pairing token goes in `Authorization: Bearer <token>`.

| | |
|---|---|
| `POST /v1/pairings` | Create the pairing for this token. Safe to repeat. |
| `DELETE /v1/pairings` | Unpair and delete everything stored for it. |
| `GET /v1/changes?since=<rev>` | Notes changed after that revision. |
| `POST /v1/push` | Upload notes. Each one carries the revision it was based on, and the relay reports a conflict if that's stale. |
| `GET /v1/events` | Event stream. Sends `{"latest": <rev>}` whenever something changes. |
| `GET /healthz` | Returns 200. |

The token is stored hashed. The CORS header is `*` on purpose: the extension needs it, and nothing here relies on cookies, so there's nothing for another site to borrow.

## Tests

```
node --test relay/*.test.js
```

(from the repo root.) They run against an in-memory database.
