import { test, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import worker from '../src/index.js';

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
  const { message } = JSON.parse(c.init.body);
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
