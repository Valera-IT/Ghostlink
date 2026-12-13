// Worker Ghostlink: выдаёт подписанные ссылки на фото чатов в приватном бакете Backblaze B2 и шлёт push.
// Ключ B2 и сервис-аккаунт лежат только в секретах Worker; приложение получает ссылки на один файл, живущие минуты.
//
//   POST /media/upload    { chatId, sizes: [байты, …] }  → { files: [{ key, url, headers }] }
//   POST /media/download  { chatId, keys: [key, …] }     → { urls: { key: url } }
//   POST /push            { chatId, messageId }          → { sent } — см. push.js
//
// Заголовок Authorization: Bearer <Firebase ID-токен>. Пускаем только участников чата: Worker читает
// chats/{chatId} через REST Firestore тем же токеном, и правила Firestore отдают документ только участнику.

import { AuthError, verifyIdToken } from './auth.js';
import { accessToken, deviceCustomToken, NotConfiguredError } from './google.js';
import { push, pushCall, pushReaction } from './push.js';
import { presign } from './sigv4.js';

/** Совпадают с ограничениями в приложении (MediaLimits) и в firestore.rules. */
export const MAX_FILE_BYTES = 12 * 1024 * 1024;
export const MAX_FILES_PER_UPLOAD = 2;
export const MAX_KEYS_PER_DOWNLOAD = 100;

/** Сколько живёт ссылка: загрузка и скачивание начинаются сразу после ответа. */
const UPLOAD_URL_TTL_SECONDS = 600;
const DOWNLOAD_URL_TTL_SECONDS = 60;

const CHAT_ID = /^[A-Za-z0-9_-]{1,128}$/;
const FILE_NAME = /^[0-9a-z]+-[0-9a-f]{16}\.(jpg|m4a|mp4)$/;

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (e) {
      if (e instanceof HttpError) return json({ error: e.message }, e.status);
      if (e instanceof NotConfiguredError) return json({ error: 'Push is not configured' }, 503);
      console.error(e);
      return json({ error: 'Internal error' }, 500);
    }
  },
};

async function route(request, env) {
  const { pathname } = new URL(request.url);
  if (request.method !== 'POST') throw new HttpError(405, 'Method not allowed');
  if (pathname === '/sessions/exchange') return exchangeDeviceSession(request, env);
  if (pathname === '/media/upload') return upload(request, env);
  if (pathname === '/media/download') return download(request, env);
  if (pathname === '/calls/push') {
    const args = await authenticate(request, env);
    await limit(env.PUSH_LIMITER, args.user.uid);
    return json(await pushCall({ ...args, env, HttpError }));
  }
  if (pathname === '/calls/ice') {
    const { user, protectedText } = await authorize(request, env);
    if (protectedText) throw new HttpError(403, 'Calls are unavailable in protected text chats');
    await limit(env.PUSH_LIMITER, user.uid);
    if (env.TURN_KEY_ID && env.TURN_KEY_API_TOKEN) {
      const keyId = encodeURIComponent(env.TURN_KEY_ID);
      const response = await fetch('https://rtc.live.cloudflare.com/v1/turn/keys/' + keyId + '/credentials/generate-ice-servers', {
        method: 'POST',
        headers: { authorization: 'Bearer ' + env.TURN_KEY_API_TOKEN, 'content-type': 'application/json' },
        body: JSON.stringify({ ttl: 3600 }),
      });
      if (!response.ok) throw new HttpError(503, 'TURN temporarily unavailable');
      const { iceServers } = await response.json();
      if (!Array.isArray(iceServers) || !iceServers.length) throw new HttpError(503, 'TURN configuration unavailable');
      return Response.json({ iceServers }, { headers: { 'cache-control': 'no-store' } });
    }
    const iceServers = [{ urls: 'stun:stun.cloudflare.com:3478' }];
    if (env.TURN_URL && env.TURN_SECRET) {
      const username = Math.floor(Date.now() / 1000 + 3600) + ':' + user.uid;
      const bytes = new TextEncoder();
      const key = await crypto.subtle.importKey('raw', bytes.encode(env.TURN_SECRET), { name: 'HMAC', hash: 'SHA-1' }, false, ['sign']);
      const mac = await crypto.subtle.sign('HMAC', key, bytes.encode(username));
      iceServers.push({ urls: env.TURN_URL, username, credential: btoa(String.fromCharCode(...new Uint8Array(mac))) });
    }
    return Response.json({ iceServers }, { headers: { 'cache-control': 'no-store' } });
  }
  if (pathname === '/push' || pathname === '/push/reaction') {
    return pushMessage(request, env, pathname === '/push/reaction' ? pushReaction : push);
  }
  throw new HttpError(404, 'Not found');
}

async function upload(request, env) {
  const { user, chatId, body, protectedText } = await authorize(request, env);
  if (protectedText) throw new HttpError(403, 'Attachments are unavailable in protected text chats');
  await limit(env.UPLOAD_LIMITER, user.uid);
  const sizes = body.sizes;
  if (!Array.isArray(sizes) || sizes.length === 0 || sizes.length > MAX_FILES_PER_UPLOAD) throw new HttpError(400, 'Bad sizes');
  if (!sizes.every((size) => Number.isInteger(size) && size > 0 && size <= MAX_FILE_BYTES)) {
    throw new HttpError(413, 'File too large');
  }
  const types = body.contentTypes ?? sizes.map(() => 'image/jpeg');
  const extensions = { 'image/jpeg': 'jpg', 'audio/mp4': 'm4a', 'video/mp4': 'mp4' };
  if (!Array.isArray(types) || types.length !== sizes.length || !types.every(type => Object.hasOwn(extensions, type))) {
    throw new HttpError(400, 'Bad content types');
  }
  if (sizes.some((size, i) => size > (types[i] === 'image/jpeg' ? 1024 * 1024 : MAX_FILE_BYTES))) throw new HttpError(413, 'File too large');
  // Имя файла начинается со времени: по нему клиентский кэш выбрасывает старые фото первыми.
  const stamp = Date.now().toString(36);
  const files = await Promise.all(
    sizes.map(async (size, i) => {
      const key = `${user.projectId}/${chatId}/${user.uid}/${stamp}-${randomHex(8)}.${extensions[types[i]]}`;
      const headers = { 'content-type': types[i], 'content-length': String(size) };
      const url = await sign(env, 'PUT', key, UPLOAD_URL_TTL_SECONDS, headers);
      return { key, url, headers };
    }),
  );
  return json({ files });
}

async function download(request, env) {
  const { user, chatId, body, token } = await authorize(request, env);
  await limit(env.DOWNLOAD_LIMITER, user.uid);
  const keys = body.keys;
  if (!Array.isArray(keys) || keys.length === 0 || keys.length > MAX_KEYS_PER_DOWNLOAD) throw new HttpError(400, 'Bad keys');
  // Скачать можно только файлы этого чата: членство проверено именно для него.
  if (!keys.every((key) => isChatFile(key, user.projectId, chatId))) throw new HttpError(403, 'Not a file of this chat');
  const requested = [...new Set(keys)];
  const deadlines = await attachmentDeadlines(env, user, chatId, token, requested);
  const urls = {};
  for (const key of requested) {
    const ttl = Math.min(DOWNLOAD_URL_TTL_SECONDS, Math.floor(((deadlines.get(key) ?? 0) - Date.now()) / 1000));
    if (ttl < 1) throw new HttpError(403, 'Attachment is unavailable');
    urls[key] = await sign(env, 'GET', key, ttl);
  }
  return json({ urls });
}

// Ищем сообщения по обоим полям, включая вложения старых клиентов.
async function attachmentDeadlines(env, user, chatId, token, keys) {
  const base = env.FIRESTORE_URL ?? 'https://firestore.googleapis.com';
  const url = `${base}/v1/projects/${user.projectId}/databases/(default)/documents/chats/${chatId}:runQuery`;
  const queries = [];
  for (let offset = 0; offset < keys.length; offset += 30) {
    const values = keys.slice(offset, offset + 30).map((stringValue) => ({ stringValue }));
    for (const fieldPath of ['attachment.key', 'attachment.thumbKey']) {
      queries.push({
        from: [{ collectionId: 'messages' }],
        where: { fieldFilter: { field: { fieldPath }, op: 'IN', value: { arrayValue: { values } } } },
        select: { fields: ['attachment', 'sentAt', 'ttl', 'deletedAt'].map((fieldPath) => ({ fieldPath })) },
      });
    }
  }
  const results = await Promise.all(queries.map(async (structuredQuery) => {
    const response = await fetch(url, {
      method: 'POST',
      headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
      body: JSON.stringify({ structuredQuery }),
    });
    if (response.status === 403) throw new HttpError(403, 'Attachment is unavailable');
    if (!response.ok) throw new Error(`Firestore attachment lookup: HTTP ${response.status}`);
    return response.json();
  }));
  const deadlines = new Map();
  for (const row of results.flat()) {
    const fields = row.document?.fields;
    const attachment = fields?.attachment?.mapValue?.fields;
    if (!attachment || fields.deletedAt || attachment.expired?.booleanValue) continue;
    const ttl = fields.ttl?.integerValue ?? fields.ttl?.doubleValue;
    const deadline = ttl == null ? Infinity : Date.parse(fields.sentAt?.timestampValue) + Number(ttl) * 1000;
    if (!(deadline > Date.now())) continue;
    for (const key of [attachment.key?.stringValue, attachment.thumbKey?.stringValue]) {
      if (key) deadlines.set(key, Math.max(deadlines.get(key) ?? 0, deadline));
    }
  }
  return deadlines;
}

async function pushMessage(request, env, deliver) {
  // Членство проверяет само чтение сообщения токеном автора, отдельный запрос чата не нужен.
  const { user, chatId, body, token } = await authenticate(request, env);
  await limit(env.PUSH_LIMITER, user.uid);
  return json(await deliver({ env, user, chatId, body, token, HttpError }));
}

/** Токен, тело запроса и членство в чате из него. */
async function authorize(request, env) {
  const { user, chatId, body, token } = await authenticate(request, env);
  const { members, protectedText } = await chatAccess(env, user, chatId, token);
  if (!members.includes(user.uid)) throw new HttpError(403, 'Not a member of this chat');
  return { user, chatId, body, token, protectedText };
}

async function authenticatedUser(request, env) {
  const token = /^Bearer (.+)$/.exec(request.headers.get('authorization') ?? '')?.[1];
  try {
    const user = await verifyIdToken(token, env.FIREBASE_PROJECTS.split(','));
    return { user, token };
  } catch (e) {
    if (e instanceof AuthError) throw new HttpError(401, e.message);
    throw e;
  }
}

async function exchangeDeviceSession(request, env) {
  const { user, token } = await authenticatedUser(request, env);
  await limit(env.SESSION_LIMITER, user.uid);
  const body = await request.json().catch(() => null);
  const deviceId = body?.deviceId;
  if (typeof deviceId !== 'string' || !CHAT_ID.test(deviceId)) throw new HttpError(400, 'Bad device ID');
  const base = env.FIRESTORE_URL ?? 'https://firestore.googleapis.com';
  const documents = `${base}/v1/projects/${user.projectId}/databases/(default)/documents`;
  const uid = encodeURIComponent(user.uid);
  const policy = await fetch(`${documents}/deviceSessionPolicies/${uid}`, { headers: { authorization: `Bearer ${token}` } });
  if (policy.status === 404) return Response.json({ customToken: null }, { headers: { 'cache-control': 'no-store' } });
  if (policy.status === 401 || policy.status === 403) throw new HttpError(401, 'Fresh password sign-in required');
  if (!policy.ok) throw new Error(`Firestore device policy: HTTP ${policy.status}`);

  const sessionId = randomHex(32);
  const customToken = await deviceCustomToken(env, user.projectId, user.uid, deviceId, sessionId);
  const admin = await accessToken(env, user.projectId);
  const result = await fetch(`${documents}/users/${uid}/deviceSessions/${deviceId}`, {
    method: 'PATCH',
    headers: { authorization: `Bearer ${admin}`, 'content-type': 'application/json' },
    body: JSON.stringify({ fields: { sessionId: { stringValue: sessionId } } }),
  });
  if (!result.ok) throw new Error(`Firestore device session: HTTP ${result.status}`);
  return Response.json({ customToken }, { headers: { 'cache-control': 'no-store' } });
}

/** Пользователь из токена и chatId из тела запроса. */
async function authenticate(request, env) {
  const { user, token } = await authenticatedUser(request, env);
  const body = await request.json().catch(() => null);
  const chatId = body?.chatId;
  if (typeof chatId !== 'string' || !CHAT_ID.test(chatId)) throw new HttpError(400, 'Bad chatId');
  const base = env.FIRESTORE_URL ?? 'https://firestore.googleapis.com';
  const url = `${base}/v1/projects/${user.projectId}/databases/(default)/documents/sessionCutoffs/${encodeURIComponent(user.uid)}`;
  const response = await fetch(url, { headers: { authorization: `Bearer ${token}` } });
  if (response.status === 401 || response.status === 403) throw new HttpError(401, 'Session is no longer authorized');
  if (!response.ok && response.status !== 404) throw new Error(`Firestore session check: HTTP ${response.status}`);
  return { user, chatId, body, token };
}

async function chatAccess(env, user, chatId, token) {
  const base = env.FIRESTORE_URL ?? 'https://firestore.googleapis.com';
  const url = `${base}/v1/projects/${user.projectId}/databases/(default)/documents/chats/${chatId}?mask.fieldPaths=members&mask.fieldPaths=type&mask.fieldPaths=secureTextReady`;
  const response = await fetch(url, { headers: { authorization: `Bearer ${token}` } });
  if (response.status === 403 || response.status === 404) return { members: [], protectedText: false };
  if (!response.ok) throw new Error(`Firestore: HTTP ${response.status}`);
  const fields = (await response.json()).fields ?? {};
  const members = (fields.members?.arrayValue?.values ?? []).map(value => value.stringValue);
  const ready = fields.secureTextReady?.mapValue?.fields ?? {};
  const protectedText = !fields.type && members.length === 2 && members.every(uid => ready[uid]?.booleanValue === true);
  return { members, protectedText };
}

function isChatFile(key, projectId, chatId) {
  if (typeof key !== 'string') return false;
  const parts = key.split('/');
  return parts.length === 4 && parts[0] === projectId && parts[1] === chatId && CHAT_ID.test(parts[2]) && FILE_NAME.test(parts[3]);
}

/** Лимит частоты на пользователя (Rate Limiting API Cloudflare); без привязки в wrangler.toml — без лимита. */
async function limit(limiter, uid) {
  if (limiter && !(await limiter.limit({ key: uid })).success) throw new HttpError(429, 'Too many requests');
}

function sign(env, method, key, expiresIn, headers) {
  return presign({
    method,
    host: `${env.B2_BUCKET}.${env.B2_ENDPOINT}`,
    region: env.B2_REGION,
    accessKeyId: env.B2_KEY_ID,
    secretKey: env.B2_APP_KEY,
    key,
    expiresIn,
    headers,
  });
}

function randomHex(bytes) {
  return Array.from(crypto.getRandomValues(new Uint8Array(bytes)), (b) => b.toString(16).padStart(2, '0')).join('');
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}
