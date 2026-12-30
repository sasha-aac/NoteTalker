import test from 'node:test';
import assert from 'node:assert/strict';
import { createRelay } from './server.js';

const TOKEN_A = 'A'.repeat(43);
const TOKEN_B = 'B'.repeat(43);
const UUID_1 = '11111111-1111-4111-8111-111111111111';

async function withRelay(options, fn) {
  const relay = createRelay({ dbPath: ':memory:', ...options });
  await new Promise((resolve) => relay.server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${relay.server.address().port}`;
  const call = async (method, path, { token, body, headers } = {}) => {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(body ? { 'Content-Type': 'application/json' } : {}),
        ...headers,
      },
      body: body ? JSON.stringify(body) : undefined,
    });
    return { status: res.status, json: await res.json().catch(() => null) };
  };
  try {
    await fn(call, base);
  } finally {
    await relay.close();
  }
}

test('rejects unauthenticated and unknown pairings', async () => {
  await withRelay({}, async (call) => {
    assert.equal((await call('GET', '/v1/changes')).status, 401);
    assert.equal((await call('GET', '/v1/changes', { token: TOKEN_A })).status, 401);
    assert.equal((await call('GET', '/healthz')).status, 200);
  });
});

test('push, pull and optimistic-concurrency conflicts', async () => {
  await withRelay({}, async (call) => {
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_A })).status, 200);
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_A })).status, 200); // idempotent

    const first = await call('POST', '/v1/push', { token: TOKEN_A, body: { records: [{ uuid: UUID_1, baseRev: 0, blob: 'AAAA' }] } });
    assert.deepEqual(first.json.results, [{ uuid: UUID_1, status: 'ok', rev: 1 }]);

    const stale = await call('POST', '/v1/push', { token: TOKEN_A, body: { records: [{ uuid: UUID_1, baseRev: 0, blob: 'BBBB' }] } });
    assert.deepEqual(stale.json.results, [{ uuid: UUID_1, status: 'conflict', rev: 1 }]);

    const second = await call('POST', '/v1/push', { token: TOKEN_A, body: { records: [{ uuid: UUID_1, baseRev: 1, blob: 'CCCC' }] } });
    assert.equal(second.json.results[0].rev, 2);

    const all = await call('GET', '/v1/changes?since=0', { token: TOKEN_A });
    assert.deepEqual(all.json.records, [{ uuid: UUID_1, rev: 2, blob: 'CCCC' }]);
    assert.equal(all.json.latest, 2);
    const none = await call('GET', '/v1/changes?since=2', { token: TOKEN_A });
    assert.deepEqual(none.json.records, []);
  });
});

test('pairings are isolated from each other', async () => {
  await withRelay({}, async (call) => {
    await call('POST', '/v1/pairings', { token: TOKEN_A });
    await call('POST', '/v1/pairings', { token: TOKEN_B });
    await call('POST', '/v1/push', { token: TOKEN_A, body: { records: [{ uuid: UUID_1, baseRev: 0, blob: 'AAAA' }] } });
    assert.deepEqual((await call('GET', '/v1/changes?since=0', { token: TOKEN_B })).json.records, []);
  });
});

test('validates input', async () => {
  await withRelay({}, async (call) => {
    await call('POST', '/v1/pairings', { token: TOKEN_A });
    const bad = (record) => call('POST', '/v1/push', { token: TOKEN_A, body: { records: [record] } });
    assert.equal((await bad({ uuid: 'nope', baseRev: 0, blob: 'AAAA' })).status, 400);
    assert.equal((await bad({ uuid: UUID_1, baseRev: -1, blob: 'AAAA' })).status, 400);
    assert.equal((await bad({ uuid: UUID_1, baseRev: 0, blob: '<script>' })).status, 400);
    assert.equal((await call('GET', '/v1/changes?since=abc', { token: TOKEN_A })).status, 400);
    assert.equal((await call('GET', '/v1/changes', { token: 'short' })).status, 401);
  });
});

test('registration key is enforced when configured', async () => {
  await withRelay({ registrationKey: 'secret' }, async (call) => {
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_A })).status, 403);
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_A, headers: { 'X-Registration-Key': 'wrong' } })).status, 403);
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_A, headers: { 'X-Registration-Key': 'secret' } })).status, 200);
  });
});

test('unpairing deletes the data and the credential', async () => {
  await withRelay({}, async (call) => {
    await call('POST', '/v1/pairings', { token: TOKEN_A });
    await call('POST', '/v1/push', { token: TOKEN_A, body: { records: [{ uuid: UUID_1, baseRev: 0, blob: 'AAAA' }] } });
    assert.equal((await call('DELETE', '/v1/pairings', { token: TOKEN_A })).status, 200);
    assert.equal((await call('GET', '/v1/changes?since=0', { token: TOKEN_A })).status, 401);
  });
});

test('rate limiting kicks in', async () => {
  await withRelay({ rateLimit: 3 }, async (call) => {
    const statuses = [];
    for (let i = 0; i < 5; i++) statuses.push((await call('GET', '/v1/changes', { token: TOKEN_A })).status);
    assert.equal(statuses.at(-1), 429);
  });
});

test('the number of pairings is capped, existing ones can still re-register', async () => {
  await withRelay({ maxPairings: 1 }, async (call) => {
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_A })).status, 200);
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_B })).status, 503);
    assert.equal((await call('POST', '/v1/pairings', { token: TOKEN_A })).status, 200);
  });
});

test('live event streams are capped per pairing', async () => {
  await withRelay({ maxListeners: 2 }, async (call, base) => {
    await call('POST', '/v1/pairings', { token: TOKEN_A });
    const controllers = [];
    const open = async () => {
      const ctl = new AbortController();
      controllers.push(ctl);
      return fetch(`${base}/v1/events`, { headers: { Authorization: `Bearer ${TOKEN_A}` }, signal: ctl.signal });
    };
    try {
      assert.equal((await open()).status, 200);
      assert.equal((await open()).status, 200);
      assert.equal((await open()).status, 429);
    } finally {
      controllers.forEach((c) => c.abort());
    }
  });
});
