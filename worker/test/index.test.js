import { test, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import worker, { Inbox } from '../src/index.js';

const { privateKey } = generateKeyPairSync('rsa', {
  modulusLength: 2048,
  privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
  publicKeyEncoding: { type: 'spki', format: 'pem' },
});
const services = (pkg) => JSON.stringify({
  project_info: { project_id: 'proj', project_number: '123' },
  client: [{ client_info: { mobilesdk_app_id: '1:123:android:ab', android_client_info: { package_name: pkg } }, api_key: [{ current_key: 'AIzaKey' }] }],
});
const env = (over = {}) => ({
  SERVICE_ACCOUNT: JSON.stringify({ project_id: 'proj', client_email: 'a@b.c', private_key: privateKey, token_uri: 'https://oauth2.googleapis.com/token' }),
  GOOGLE_SERVICES: services('io.github.longhangoc.nextpult'),
  LIMITER: { limit: async () => ({ success: true }) },
  ...over,
});

let calls, fcmReply;
beforeEach(() => {
  calls = [];
  fcmReply = () => Response.json({ name: 'ok' });
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), init });
    return String(url).includes('oauth2') ? Response.json({ access_token: 'at', expires_in: 3600 }) : fcmReply();
  };
});
const post = (body, e = env()) => worker.fetch(new Request('https://w.example/send', { method: 'POST', body: typeof body === 'string' ? body : JSON.stringify(body) }), e);
const get = (path, e = env()) => worker.fetch(new Request('https://w.example' + path), e);
const fcm = () => calls.filter((c) => c.url.includes('fcm'));

test('send forwards data message', async () => {
  const res = await post({ token: 't', payload: 'abc' });
  assert.equal(res.status, 200);
  const [c] = fcm();
  assert.equal(c.url, 'https://fcm.googleapis.com/v1/projects/proj/messages:send');
  assert.equal(c.init.headers.authorization, 'Bearer at');
  const { message, validate_only } = JSON.parse(c.init.body);
  assert.equal(validate_only, false);
  assert.deepEqual(message, { token: 't', data: { payload: 'abc' }, android: { priority: 'high', ttl: '86400s' } });
});

test('send rejects bad input', async () => {
  for (const body of ['nope', 'null', {}, { token: 't' }, { token: 1, payload: 'a' }, { token: '', payload: 'a' }, { token: 'x'.repeat(4097), payload: 'a' }, { token: 't', payload: 'x'.repeat(3401) }]) {
    assert.equal((await post(body)).status, 400, JSON.stringify(body).slice(0, 40));
  }
  assert.equal(fcm().length, 0);
});

test('unregistered maps to 410', async () => {
  fcmReply = () => Response.json({ error: { details: [{ errorCode: 'UNREGISTERED' }] } }, { status: 404 });
  assert.equal((await post({ token: 't', payload: 'a' })).status, 410);
  for (const [from, to] of [[400, 400], [429, 429], [500, 502], [403, 502]]) {
    fcmReply = () => Response.json({ error: {} }, { status: from });
    assert.equal((await post({ token: 't', payload: 'a' })).status, to);
  }
});

test('rate limited', async () => {
  const res = await post({ token: 't', payload: 'a' }, env({ LIMITER: { limit: async () => ({ success: false }) } }));
  assert.equal(res.status, 429);
  assert.equal(fcm().length, 0);
});

test('config exposes only client values', async () => {
  const text = await (await get('/config')).text();
  assert.deepEqual(JSON.parse(text), { projectId: 'proj', appId: '1:123:android:ab', apiKey: 'AIzaKey', senderId: '123' });
  assert.ok(!text.includes('private_key'));
});

test('config with wrong package or broken file', async () => {
  for (const bad of [services('com.other'), 'not json', undefined]) {
    const res = await get('/config', env({ GOOGLE_SERVICES: bad }));
    assert.equal(res.status, 500);
    assert.match(await res.text(), /io\.github\.longhangoc\.nextpult/);
  }
});

test('home page shows QR and deep link, unknown path is 404', async () => {
  const res = await get('/');
  const html = await res.text();
  assert.match(res.headers.get('content-type'), /text\/html/);
  assert.match(html, /<svg/);
  assert.match(html, /nextpult:\/\/setup\?url=https%3A%2F%2Fw\.example/);
  assert.equal((await get('/nope')).status, 404);
});

// The Durable Object's SQL interface, over Node's own SQLite.
const inboxes = () => {
  const made = new Map();
  const make = () => {
    const db = new DatabaseSync(':memory:');
    const storage = {
      alarm: null,
      sql: {
        exec: (query, ...values) => {
          const rows = db.prepare(query).all(...values);
          return { toArray: () => rows, one: () => rows[0] };
        },
      },
      getAlarm: async () => storage.alarm,
      setAlarm: async (at) => { storage.alarm = at; },
    };
    return { storage, object: new Inbox({ storage }) };
  };
  return {
    made,
    getByName: (name) => {
      if (!made.has(name)) made.set(name, make());
      return { fetch: (url, init) => made.get(name).object.fetch(new Request(url, init)) };
    },
  };
};
const inbox = async (body, e) => {
  const res = await worker.fetch(new Request('https://w.example/inbox', { method: 'POST', body: JSON.stringify(body) }), e);
  return res.status === 200 ? (await res.json()).mail : res.status;
};
const sealed = (i) => `${String(i).padStart(16, '0')}rest`;

test('inbox keeps what Google accepted, in order, until it is fetched', async () => {
  const e = env({ INBOX: inboxes() });
  for (const i of [1, 2, 2, 3]) await post({ token: 't', payload: sealed(i), box: 'b' }, e); // 2 was retried
  await post({ token: 't', payload: sealed(9), box: 'other' }, e);
  const mail = await inbox({ box: 'b', after: 0 }, e);
  assert.deepEqual(mail.map((m) => m.payload), [1, 2, 3].map(sealed));
  assert.ok(mail.every((m) => m.age >= 0 && m.age < 5000));
  assert.deepEqual((await inbox({ box: 'b', after: mail[1].n }, e)).map((m) => m.payload), [sealed(3)]);
  assert.equal((await inbox({ box: 'b', after: 0 }, e)).length, 1); // fetched ones are gone
});

test('inbox stores nothing Google refused, and only when asked', async () => {
  const e = env({ INBOX: inboxes() });
  await post({ token: 't', payload: sealed(1) }, e);
  fcmReply = () => Response.json({ error: {} }, { status: 500 });
  await post({ token: 't', payload: sealed(2), box: 'b' }, e);
  assert.equal(e.INBOX.made.size, 0);
});

test('priority: normal is pushed calmly, none only waits in the inbox', async () => {
  const e = env({ INBOX: inboxes() });
  const sent = () => JSON.parse(fcm().at(-1).init.body);
  await post({ token: 't', payload: sealed(1), box: 'b', priority: 'normal' }, e);
  assert.equal(sent().validate_only, false);
  assert.equal(sent().message.android.priority, 'normal');
  assert.equal((await post({ token: 't', payload: sealed(2), box: 'b', priority: 'none' }, e)).status, 200);
  assert.equal(sent().validate_only, true);
  assert.deepEqual((await inbox({ box: 'b', after: 0 }, e)).map((m) => m.payload), [1, 2].map(sealed));
  await post({ token: 't', payload: sealed(3), priority: 'none' }, env()); // no inbox: Google has to bring it
  assert.equal(sent().validate_only, false);
  assert.equal((await post({ token: 't', payload: 'a', priority: 'high' }, e)).status, 400);
  const broken = env({ INBOX: { getByName: () => ({ fetch: async () => { throw new Error('down'); } }) } });
  assert.equal((await post({ token: 't', payload: 'a', box: 'b', priority: 'none' }, broken)).status, 502);
  fcmReply = () => Response.json({ error: { details: [{ errorCode: 'UNREGISTERED' }] } }, { status: 404 });
  assert.equal((await post({ token: 't', payload: sealed(4), box: 'x', priority: 'none' }, e)).status, 410);
  assert.ok(!e.INBOX.made.has('x'));
});

test('a broken inbox does not fail the message', async () => {
  const e = env({ INBOX: { getByName: () => ({ fetch: async () => { throw new Error('down'); } }) } });
  assert.equal((await post({ token: 't', payload: 'a', box: 'b' }, e)).status, 200);
});

test('inbox forgets after a day', async (t) => {
  t.mock.timers.enable({ apis: ['Date'], now: 1_800_000_000_000 });
  const e = env({ INBOX: inboxes() });
  const hour = 3_600_000;
  await post({ token: 't', payload: sealed(1), box: 'b' }, e);
  const { storage, object } = e.INBOX.made.get('b');
  assert.equal(storage.alarm, Date.now() + 24 * hour);
  t.mock.timers.tick(23 * hour);
  await post({ token: 't', payload: sealed(2), box: 'b' }, e);
  t.mock.timers.tick(hour + 1);
  await object.alarm();
  assert.deepEqual((await inbox({ box: 'b', after: 0 }, e)).map((m) => m.payload), [sealed(2)]);
  assert.ok(storage.alarm > Date.now());
});

test('inbox rejects bad input and is absent on an old setup', async () => {
  const e = env({ INBOX: inboxes() });
  for (const body of [null, {}, { box: 'b' }, { box: 'b', after: -1 }, { box: 'b', after: '0' }, { box: 'x'.repeat(65), after: 0 }]) {
    assert.equal(await inbox(body, e), 400, JSON.stringify(body));
  }
  assert.equal((await post({ token: 't', payload: 'a', box: 1 }, e)).status, 400);
  assert.equal(await inbox({ box: 'b', after: 0 }, env()), 404);
  assert.equal(await inbox({ box: 'b', after: 0 }, env({ INBOX: inboxes(), LIMITER: { limit: async () => ({ success: false }) } })), 429);
});
