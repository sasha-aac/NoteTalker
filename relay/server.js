// NoteTalker relay: stores end-to-end encrypted note blobs so the phone and the Firefox
// extension can sync. The relay never sees note contents or the encryption key.
//
// Run:   node server.js            (Node 22.13+ is required for the built-in node:sqlite module)
// Env:   PORT (8787), HOST (127.0.0.1), RELAY_DB (./data/relay.db),
//        REGISTRATION_KEY (optional; when set, creating a pairing needs the X-Registration-Key header),
//        TRUST_PROXY=1 (use X-Forwarded-For for rate limiting when behind Caddy/nginx).
// Always put it behind HTTPS (e.g. Caddy `reverse_proxy 127.0.0.1:8787`).
//
// API (all JSON, `Authorization: Bearer <token>` where the token is the pairing secret):
//   POST   /v1/pairings   create the pairing for this token (idempotent)
//   DELETE /v1/pairings   unpair and delete all stored data
//   GET    /v1/changes?since=<rev>   -> { records: [{uuid, rev, blob}], latest, more }
//   POST   /v1/push       { records: [{uuid, baseRev, blob}] } -> { results: [{uuid, status, rev}], latest }
//   GET    /v1/events     text/event-stream, emits {"latest": <rev>} whenever notes change
//   GET    /healthz

import http from 'node:http';
import { createHash, timingSafeEqual } from 'node:crypto';
import { mkdirSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DatabaseSync } from 'node:sqlite';

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TOKEN_RE = /^[A-Za-z0-9_-]{32,128}$/;
const BLOB_RE = /^[A-Za-z0-9+/_=-]+$/;

export function createRelay(options = {}) {
  const dbPath = options.dbPath ?? process.env.RELAY_DB ?? './data/relay.db';
  const registrationKey = options.registrationKey ?? process.env.REGISTRATION_KEY ?? '';
  const trustProxy = options.trustProxy ?? process.env.TRUST_PROXY === '1';
  const maxBody = options.maxBody ?? 4 * 1024 * 1024;
  const maxBlob = options.maxBlob ?? 512 * 1024;
  const maxRecords = options.maxRecords ?? 20000;
  const maxPairings = options.maxPairings ?? 1000;
  const maxListeners = options.maxListeners ?? 20; // live event streams per pairing
  const rateLimit = options.rateLimit ?? 300; // requests per minute per IP
  const registerLimit = options.registerLimit ?? 20; // pairings per hour per IP

  if (dbPath !== ':memory:') mkdirSync(path.dirname(dbPath), { recursive: true });
  const db = new DatabaseSync(dbPath);
  db.exec(`
    PRAGMA journal_mode = WAL;
    CREATE TABLE IF NOT EXISTS pairings (
      id TEXT PRIMARY KEY,
      created_at INTEGER NOT NULL,
      rev INTEGER NOT NULL DEFAULT 0
    );
    CREATE TABLE IF NOT EXISTS records (
      pairing TEXT NOT NULL,
      uuid TEXT NOT NULL,
      rev INTEGER NOT NULL,
      blob TEXT NOT NULL,
      PRIMARY KEY (pairing, uuid)
    ) WITHOUT ROWID;
    CREATE INDEX IF NOT EXISTS records_rev ON records (pairing, rev);
  `);

  const q = {
    pairing: db.prepare('SELECT id, rev FROM pairings WHERE id = ?'),
    countPairings: db.prepare('SELECT COUNT(*) AS n FROM pairings'),
    createPairing: db.prepare('INSERT OR IGNORE INTO pairings (id, created_at, rev) VALUES (?, ?, 0)'),
    deletePairing: db.prepare('DELETE FROM pairings WHERE id = ?'),
    deleteRecords: db.prepare('DELETE FROM records WHERE pairing = ?'),
    record: db.prepare('SELECT rev FROM records WHERE pairing = ? AND uuid = ?'),
    count: db.prepare('SELECT COUNT(*) AS n FROM records WHERE pairing = ?'),
    upsert: db.prepare(
      'INSERT INTO records (pairing, uuid, rev, blob) VALUES (?, ?, ?, ?) ' +
        'ON CONFLICT(pairing, uuid) DO UPDATE SET rev = excluded.rev, blob = excluded.blob',
    ),
    setRev: db.prepare('UPDATE pairings SET rev = ? WHERE id = ?'),
    changes: db.prepare('SELECT uuid, rev, blob FROM records WHERE pairing = ? AND rev > ? ORDER BY rev ASC LIMIT ?'),
  };

  // ---- rate limiting (fixed window, in memory) ----
  const windows = new Map();
  function hit(bucket, key, limit, windowMs) {
    const now = Date.now();
    const k = `${bucket}:${key}`;
    let w = windows.get(k);
    if (!w || w.reset <= now) {
      w = { count: 0, reset: now + windowMs };
      windows.set(k, w);
    }
    w.count += 1;
    return w.count <= limit;
  }
  const sweeper = setInterval(() => {
    const now = Date.now();
    for (const [k, w] of windows) if (w.reset <= now) windows.delete(k);
  }, 60_000);
  sweeper.unref();

  // ---- live events ----
  const listeners = new Map(); // pairing id -> Set<ServerResponse>
  function notify(id, latest) {
    const set = listeners.get(id);
    if (!set) return;
    for (const res of set) res.write(`data: ${JSON.stringify({ latest })}\n\n`);
  }

  // ---- helpers ----
  const hashToken = (token) => createHash('sha256').update(token).digest('hex');

  function cors(res) {
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type, X-Registration-Key');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, DELETE, OPTIONS');
    res.setHeader('Access-Control-Max-Age', '86400');
  }

  function send(res, status, body) {
    const data = JSON.stringify(body);
    res.writeHead(status, {
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Length': Buffer.byteLength(data),
      'Cache-Control': 'no-store',
    });
    res.end(data);
  }

  class HttpError extends Error {
    constructor(status, message) {
      super(message);
      this.status = status;
    }
  }

  function readJson(req) {
    return new Promise((resolve, reject) => {
      let size = 0;
      const chunks = [];
      req.on('data', (c) => {
        size += c.length;
        if (size > maxBody) {
          reject(new HttpError(413, 'Body too large'));
          req.destroy();
          return;
        }
        chunks.push(c);
      });
      req.on('end', () => {
        try {
          resolve(chunks.length ? JSON.parse(Buffer.concat(chunks).toString('utf8')) : {});
        } catch {
          reject(new HttpError(400, 'Invalid JSON'));
        }
      });
      req.on('error', reject);
    });
  }

  function bearer(req) {
    const header = req.headers.authorization ?? '';
    const m = /^Bearer (.+)$/.exec(header);
    if (!m || !TOKEN_RE.test(m[1])) throw new HttpError(401, 'Missing or malformed token');
    return m[1];
  }

  function authenticate(req) {
    const id = hashToken(bearer(req));
    const row = q.pairing.get(id);
    if (!row) throw new HttpError(401, 'Unknown pairing');
    return { id, rev: row.rev };
  }

  function clientIp(req) {
    if (trustProxy) {
      const fwd = req.headers['x-forwarded-for'];
      if (typeof fwd === 'string' && fwd) return fwd.split(',')[0].trim();
    }
    return req.socket.remoteAddress ?? 'unknown';
  }

  function safeEqual(a, b) {
    const x = Buffer.from(a);
    const y = Buffer.from(b);
    return x.length === y.length && timingSafeEqual(x, y);
  }

  function push(id, records) {
    const results = [];
    db.exec('BEGIN IMMEDIATE');
    try {
      let rev = q.pairing.get(id).rev;
      let total = q.count.get(id).n;
      for (const r of records) {
        const current = q.record.get(id, r.uuid);
        const currentRev = current ? current.rev : 0;
        if (currentRev !== r.baseRev) {
          results.push({ uuid: r.uuid, status: 'conflict', rev: currentRev });
          continue;
        }
        if (!current) {
          if (total >= maxRecords) {
            results.push({ uuid: r.uuid, status: 'full', rev: 0 });
            continue;
          }
          total += 1;
        }
        rev += 1;
        q.upsert.run(id, r.uuid, rev, r.blob);
        results.push({ uuid: r.uuid, status: 'ok', rev });
      }
      q.setRev.run(rev, id);
      db.exec('COMMIT');
      return { results, latest: rev };
    } catch (e) {
      db.exec('ROLLBACK');
      throw e;
    }
  }

  // ---- routes ----
  async function handle(req, res) {
    const url = new URL(req.url, 'http://relay.local');
    const route = `${req.method} ${url.pathname}`;

    if (route === 'GET /healthz') return send(res, 200, { ok: true });

    const ip = clientIp(req);
    if (!hit('all', ip, rateLimit, 60_000)) throw new HttpError(429, 'Too many requests');

    switch (route) {
      case 'POST /v1/pairings': {
        const token = bearer(req);
        if (registrationKey) {
          const given = String(req.headers['x-registration-key'] ?? '');
          if (!safeEqual(given, registrationKey)) throw new HttpError(403, 'Registration key required');
        }
        if (!hit('register', ip, registerLimit, 3_600_000)) throw new HttpError(429, 'Too many pairings');
        const pairingId = hashToken(token);
        if (!q.pairing.get(pairingId) && q.countPairings.get().n >= maxPairings) {
          throw new HttpError(503, 'Relay is full');
        }
        q.createPairing.run(pairingId, Date.now());
        return send(res, 200, { ok: true });
      }

      case 'DELETE /v1/pairings': {
        const { id } = authenticate(req);
        db.exec('BEGIN');
        try {
          q.deleteRecords.run(id);
          q.deletePairing.run(id);
          db.exec('COMMIT');
        } catch (e) {
          db.exec('ROLLBACK');
          throw e;
        }
        for (const l of listeners.get(id) ?? []) l.end();
        listeners.delete(id);
        return send(res, 200, { ok: true });
      }

      case 'GET /v1/changes': {
        const { id, rev } = authenticate(req);
        const since = Number.parseInt(url.searchParams.get('since') ?? '0', 10);
        if (!Number.isInteger(since) || since < 0) throw new HttpError(400, 'Invalid since');
        const limit = 500;
        const rows = q.changes.all(id, since, limit + 1);
        const more = rows.length > limit;
        const records = (more ? rows.slice(0, limit) : rows).map((r) => ({ uuid: r.uuid, rev: r.rev, blob: r.blob }));
        const latest = more ? records[records.length - 1].rev : rev;
        return send(res, 200, { records, latest, more });
      }

      case 'POST /v1/push': {
        const { id } = authenticate(req);
        const body = await readJson(req);
        const records = body.records;
        if (!Array.isArray(records) || records.length > 200) throw new HttpError(400, 'records must be an array of at most 200');
        const seen = new Set();
        for (const r of records) {
          if (
            !r || typeof r.uuid !== 'string' || !UUID_RE.test(r.uuid) ||
            !Number.isSafeInteger(r.baseRev) || r.baseRev < 0 ||
            typeof r.blob !== 'string' || r.blob.length === 0 || r.blob.length > maxBlob || !BLOB_RE.test(r.blob)
          ) throw new HttpError(400, 'Invalid record');
          r.uuid = r.uuid.toLowerCase();
          if (seen.has(r.uuid)) throw new HttpError(400, 'Duplicate uuid in push');
          seen.add(r.uuid);
        }
        const out = push(id, records);
        if (out.results.some((r) => r.status === 'ok')) notify(id, out.latest);
        return send(res, 200, out);
      }

      case 'GET /v1/events': {
        const { id, rev } = authenticate(req);
        if ((listeners.get(id)?.size ?? 0) >= maxListeners) throw new HttpError(429, 'Too many live connections');
        res.writeHead(200, {
          'Content-Type': 'text/event-stream',
          'Cache-Control': 'no-store',
          Connection: 'keep-alive',
          'X-Accel-Buffering': 'no',
        });
        res.write(`data: ${JSON.stringify({ latest: rev })}\n\n`);
        let set = listeners.get(id);
        if (!set) listeners.set(id, (set = new Set()));
        set.add(res);
        const beat = setInterval(() => res.write(': keep-alive\n\n'), 25_000);
        req.on('close', () => {
          clearInterval(beat);
          set.delete(res);
          if (set.size === 0) listeners.delete(id);
        });
        return undefined;
      }

      default:
        throw new HttpError(404, 'Not found');
    }
  }

  const server = http.createServer((req, res) => {
    cors(res);
    if (req.method === 'OPTIONS') {
      res.writeHead(204);
      res.end();
      return;
    }
    handle(req, res).catch((err) => {
      if (res.headersSent) return res.end();
      if (err instanceof HttpError) return send(res, err.status, { error: err.message });
      console.error(err);
      return send(res, 500, { error: 'Internal error' });
    });
  });

  return {
    server,
    close() {
      for (const set of listeners.values()) for (const l of set) l.end();
      clearInterval(sweeper);
      return new Promise((resolve) => server.close(() => { db.close(); resolve(); }));
    },
  };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const port = Number(process.env.PORT ?? 8787);
  const host = process.env.HOST ?? '127.0.0.1';
  const relay = createRelay();
  relay.server.listen(port, host, () => console.log(`NoteTalker relay listening on http://${host}:${port}`));
}
