import qrcode from 'qrcode-generator';

const PACKAGE = 'io.github.longhangoc.nextpult';
let cached; // { email, token, until }

const b64url = (data) => Buffer.from(data).toString('base64url');
const reply = (status, body = {}) => Response.json(body, { status });

async function accessToken(account) {
  if (cached?.email === account.client_email && Date.now() < cached.until) return cached.token;
  const now = Math.floor(Date.now() / 1000);
  const unsigned = `${b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }))}.${b64url(JSON.stringify({
    iss: account.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: account.token_uri,
    iat: now,
    exp: now + 3600,
  }))}`;
  const der = Buffer.from(account.private_key.replace(/-----[^-]+-----|\s/g, ''), 'base64');
  const key = await crypto.subtle.importKey('pkcs8', der, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const signature = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, Buffer.from(unsigned));
  const res = await fetch(account.token_uri, {
    method: 'POST',
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: `${unsigned}.${b64url(signature)}` }),
  });
  if (!res.ok) throw new Error(`oauth ${res.status}`);
  const { access_token, expires_in } = await res.json();
  cached = { email: account.client_email, token: access_token, until: Date.now() + (expires_in - 60) * 1000 };
  return access_token;
}

const isString = (v, max) => typeof v === 'string' && v.length > 0 && v.length <= max;

async function send(request, env) {
  const allow = async (key) => (await env.LIMITER.limit({ key })).success;
  if (!(await allow(`ip:${request.headers.get('cf-connecting-ip')}`))) return reply(429);
  const { token, payload } = (await request.json().catch(() => null)) ?? {};
  if (!isString(token, 4096) || !isString(payload, 3400)) return reply(400);
  if (!(await allow(`tok:${token.slice(-64)}`))) return reply(429); // rate limit keys are size capped

  const account = JSON.parse(env.SERVICE_ACCOUNT);
  const res = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
    method: 'POST',
    headers: { authorization: `Bearer ${await accessToken(account)}`, 'content-type': 'application/json' },
    body: JSON.stringify({ message: { token, data: { payload }, android: { priority: 'high', ttl: '86400s' } } }),
  });
  if (res.ok) return reply(200);
  const { error } = await res.json().catch(() => ({}));
  if (error?.details?.some((d) => d.errorCode === 'UNREGISTERED')) return reply(410);
  return reply(res.status === 400 || res.status === 429 ? res.status : 502);
}

function config(env) {
  try {
    const services = JSON.parse(env.GOOGLE_SERVICES);
    const client = services.client.find((c) => c.client_info.android_client_info.package_name === PACKAGE);
    const values = {
      projectId: services.project_info.project_id,
      appId: client.client_info.mobilesdk_app_id,
      apiKey: client.api_key[0].current_key,
      senderId: services.project_info.project_number,
    };
    if (Object.values(values).every((v) => isString(v, 500))) return reply(200, values);
  } catch {
    // fall through to the setup hint
  }
  return reply(500, { error: `GOOGLE_SERVICES phải là nội dung google-services.json có app Android ${PACKAGE}` });
}

function home(origin) {
  const qr = qrcode(0, 'M');
  qr.addData(origin);
  qr.make();
  return new Response(`<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>NextPult</title><body style="font-family:sans-serif;text-align:center">
<h1>NextPult</h1><p>Trên máy nhận, mở NextPult và quét mã này.</p>
${qr.createSvgTag({ cellSize: 6, margin: 24, alt: 'Mã QR chứa địa chỉ máy chủ' })}
<p><a href="nextpult://setup?url=${encodeURIComponent(origin)}">Đang ở trên máy nhận? Bấm để mở trong NextPult</a></p>
<p>${origin}</p></body></html>`, { headers: { 'content-type': 'text/html; charset=utf-8' } });
}

export default {
  async fetch(request, env) {
    const { pathname, origin } = new URL(request.url);
    const route = `${request.method} ${pathname}`;
    if (route === 'POST /send') return send(request, env).catch(() => reply(502));
    if (route === 'GET /config') return config(env);
    if (route === 'GET /') return home(origin);
    return reply(404);
  },
};
