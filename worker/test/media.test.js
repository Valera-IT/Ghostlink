import { createHmac } from 'node:crypto';
import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { GOOGLE_KEYS_URL } from '../src/auth.js';
import worker, { MAX_FILE_BYTES } from '../src/index.js';
import { idToken, JWKS, PROJECT } from './helpers.js';

const env = {
  FIREBASE_PROJECTS: `${PROJECT},ghostlink-other`,
  B2_BUCKET: 'bucket',
  B2_REGION: 'eu-central-003',
  B2_ENDPOINT: 's3.eu-central-003.backblazeb2.com',
  B2_KEY_ID: 'key-id',
  B2_APP_KEY: 'app-key',
};

/** Чаты поддельного Firestore: id → участники. Как и правила, чужой чат отдаёт 403. */
let chats;
let protectedChats;
let attachments;
let revokedSessions;

beforeEach(() => {
  attachments = new Map();
  protectedChats = new Set();
  revokedSessions = new Set();
  chats = { alice_bob: ['alice', 'bob'], group1: ['alice', 'bob', 'carol'] };
  globalThis.fetch = async (url, init) => {
    if (url === GOOGLE_KEYS_URL) {
      return new Response(JSON.stringify({ keys: JWKS }), { headers: { 'cache-control': 'public, max-age=3600' } });
    }
    if (url.includes('/documents/sessionCutoffs/')) {
      const uid = url.split('/').at(-1);
      return new Response('{}', { status: revokedSessions.has(uid) ? 403 : 404 });
    }
    const match = /\/v1\/projects\/([^/]+)\/databases\/\(default\)\/documents\/chats\/([^?:]+)(?:\?|:runQuery)/.exec(url);
    assert.ok(match, `unexpected fetch ${url}`);
    const uid = JSON.parse(Buffer.from(init.headers.authorization.split('.')[1], 'base64url')).sub;
    const members = chats[match[2]];
    if (!members) return new Response('{}', { status: 403 });
    if (!members.includes(uid)) return new Response('{}', { status: 403 });
    if (url.endsWith(':runQuery')) {
      const { field, value } = JSON.parse(init.body).structuredQuery.where.fieldFilter;
      const keyField = field.fieldPath.split('.')[1];
      const keys = value.arrayValue.values.map(({ stringValue }) => stringValue);
      return Response.json([...attachments.values()]
        .filter((fields) => keys.includes(fields.attachment.mapValue.fields[keyField]?.stringValue))
        .map((fields) => ({ document: { fields } })));
    }
    const values = members.map((stringValue) => ({ stringValue }));
    const fields = { members: { arrayValue: { values } } };
    if (protectedChats.has(match[2])) {
      fields.secureTextReady = { mapValue: { fields: Object.fromEntries(members.map(id => [id, { booleanValue: true }])) } };
    }
    return Response.json({ fields });
  };
});

async function call(path, body, uid = 'alice', method = 'POST') {
  const headers = uid ? { authorization: `Bearer ${await idToken(uid)}` } : {};
  const request = new Request(`https://worker.example${path}`, {
    method,
    headers,
    body: method === 'POST' ? JSON.stringify(body) : undefined,
  });
  const response = await worker.fetch(request, env);
  return { status: response.status, body: await response.json() };
}

test('member gets upload URLs for a photo and its preview', async () => {
  const { status, body } = await call('/media/upload', { chatId: 'alice_bob', sizes: [200_000, 20_000] });
  assert.equal(status, 200);
  assert.equal(body.files.length, 2);
  for (const [i, file] of body.files.entries()) {
    assert.match(file.key, new RegExp(`^${PROJECT}/alice_bob/alice/[0-9a-z]+-[0-9a-f]{16}\\.jpg$`));
    assert.ok(file.url.startsWith(`https://bucket.s3.eu-central-003.backblazeb2.com/${file.key}?`));
    assert.deepEqual(file.headers, { 'content-type': 'image/jpeg', 'content-length': String([200_000, 20_000][i]) });
  }
  assert.notEqual(body.files[0].key, body.files[1].key);
});

test('any group member can download, outsiders cannot', async () => {
  const { body } = await call('/media/upload', { chatId: 'group1', sizes: [1000] });
  const key = body.files[0].key;
  attachments.set(key, { attachment: { mapValue: { fields: { key: { stringValue: key } } } } });
  const forCarol = await call('/media/download', { chatId: 'group1', keys: [key] }, 'carol');
  assert.equal(forCarol.status, 200);
  assert.ok(forCarol.body.urls[key].includes('X-Amz-Signature='));
  assert.equal(new URL(forCarol.body.urls[key]).searchParams.get('X-Amz-Expires'), '60');
  chats.group1 = ['alice'];
  assert.equal((await call('/media/download', { chatId: 'group1', keys: [key] }, 'carol')).status, 403);
  assert.equal((await call('/media/download', { chatId: 'group1', keys: [key] }, 'mallory')).status, 403);
  assert.equal((await call('/media/upload', { chatId: 'group1', sizes: [1000] }, 'mallory')).status, 403);
});

test('download requires a live attachment reference', async () => {
  const { body } = await call('/media/upload', { chatId: 'alice_bob', sizes: [1000] });
  const key = body.files[0].key;
  const download = () => call('/media/download', { chatId: 'alice_bob', keys: [key] }, 'bob');
  assert.equal((await download()).status, 403);
  const fields = {
    attachment: { mapValue: { fields: { thumbKey: { stringValue: key } } } },
    ttl: { integerValue: '3600' },
    sentAt: { timestampValue: new Date(Date.now() - 3590_000).toISOString() },
  };
  attachments.set(key, fields);
  const active = await download();
  assert.equal(active.status, 200);
  assert.ok(Number(new URL(active.body.urls[key]).searchParams.get('X-Amz-Expires')) <= 10);
  fields.sentAt.timestampValue = new Date(Date.now() - 3601_000).toISOString();
  assert.equal((await download()).status, 403);
  delete fields.ttl;
  fields.attachment.mapValue.fields.expired = { booleanValue: true };
  assert.equal((await download()).status, 403);
});

test('files of another chat cannot be downloaded through a chat you are in', async () => {
  const { body } = await call('/media/upload', { chatId: 'group1', sizes: [1000] });
  const response = await call('/media/download', { chatId: 'alice_bob', keys: [body.files[0].key] });
  assert.equal(response.status, 403);
  const traversal = await call('/media/download', { chatId: 'alice_bob', keys: [`${PROJECT}/alice_bob/../group1/x.jpg`] });
  assert.equal(traversal.status, 403);
});

test('revoked sessions cannot request new upload, download or TURN access', async () => {
  revokedSessions.add('alice');
  for (const [path, body] of [
    ['/media/upload', { sizes: [1000] }],
    ['/media/download', { keys: ['a'] }],
    ['/calls/ice', {}],
  ]) {
    assert.equal((await call(path, { chatId: 'alice_bob', ...body })).status, 401);
  }
});

test('rejects bad requests', async () => {
  const cases = [
    [401, '/media/upload', { chatId: 'alice_bob', sizes: [1] }, null],
    [400, '/media/upload', { chatId: '../users', sizes: [1] }],
    [400, '/media/upload', { chatId: 'alice_bob', sizes: [] }],
    [400, '/media/upload', { chatId: 'alice_bob', sizes: [1, 1, 1] }],
    [413, '/media/upload', { chatId: 'alice_bob', sizes: [MAX_FILE_BYTES + 1] }],
    [413, '/media/upload', { chatId: 'alice_bob', sizes: [1.5] }],
    [400, '/media/download', { chatId: 'alice_bob', keys: [] }],
    [404, '/media/nothing', { chatId: 'alice_bob' }],
  ];
  for (const [status, path, body, uid = 'alice'] of cases) {
    assert.equal((await call(path, body, uid)).status, status, `${path} ${JSON.stringify(body)}`);
  }
  assert.equal((await call('/media/upload', null, 'alice', 'GET')).status, 405);
});

test('rate limit answers 429', async () => {
  const limited = { ...env, UPLOAD_LIMITER: { limit: async () => ({ success: false }) } };
  const request = new Request('https://worker.example/media/upload', {
    method: 'POST',
    headers: { authorization: `Bearer ${await idToken('alice')}` },
    body: JSON.stringify({ chatId: 'alice_bob', sizes: [1] }),
  });
  assert.equal((await worker.fetch(request, limited)).status, 429);
});

test('voice and video are signed with their MIME type and allow up to 12 MB', async () => {
  for (const [type, extension] of [['audio/mp4', 'm4a'], ['video/mp4', 'mp4']]) {
    const result = await call('/media/upload', { chatId: 'alice_bob', sizes: [MAX_FILE_BYTES], contentTypes: [type] });
    assert.equal(result.status, 200);
    const file = result.body.files[0];
    assert.ok(file.key.endsWith(`.${extension}`));
    assert.equal(file.headers['content-type'], type);
    attachments.set(file.key, { attachment: { mapValue: { fields: { key: { stringValue: file.key } } } } });
    assert.equal((await call('/media/download', { chatId: 'alice_bob', keys: [file.key] })).status, 200);
  }
  assert.equal((await call('/media/upload', { chatId: 'alice_bob', sizes: [20], contentTypes: ['text/html'] })).status, 400);
  assert.equal((await call('/media/upload', { chatId: 'alice_bob', sizes: [20], contentTypes: [] })).status, 400);
  assert.equal((await call('/media/upload', { chatId: 'alice_bob', sizes: [MAX_FILE_BYTES + 1], contentTypes: ['video/mp4'] })).status, 413);
  assert.equal((await call('/media/upload', { chatId: 'alice_bob', sizes: [MAX_FILE_BYTES] })).status, 413);
});

test('TURN credentials are time limited and issued only to chat members', async () => {
  env.TURN_URL = 'turn:relay.example:3478';
  env.TURN_SECRET = 'test-secret';
  try {
    assert.equal((await call('/calls/ice', { chatId: 'alice_bob' }, 'mallory')).status, 403);
    const { body } = await call('/calls/ice', { chatId: 'alice_bob' });
    const relay = body.iceServers[1];
    const [expiry, uid] = relay.username.split(':');
    assert.equal(uid, 'alice');
    assert.ok(Math.abs(Number(expiry) - Date.now() / 1000 - 3600) < 2);
    assert.equal(relay.credential, createHmac('sha1', env.TURN_SECRET).update(relay.username).digest('base64'));
  } finally {
    delete env.TURN_URL;
    delete env.TURN_SECRET;
  }
});

test('managed TURN exchanges the server key for temporary ICE servers', async () => {
  const providerUrl = 'https://rtc.live.cloudflare.com/v1/turn/keys/test-key/credentials/generate-ice-servers';
  const iceServers = [{ urls: ['turn:relay.example:3478'], username: 'temporary', credential: 'temporary-password' }];
  const upstream = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    if (url !== providerUrl) return upstream(url, init);
    assert.equal(init.headers.authorization, 'Bearer server-only');
    assert.deepEqual(JSON.parse(init.body), { ttl: 3600 });
    return Response.json({ iceServers });
  };
  try {
    const request = new Request('https://worker.example/calls/ice', {
      method: 'POST', headers: { authorization: 'Bearer ' + await idToken('alice') }, body: JSON.stringify({ chatId: 'alice_bob' }),
    });
    const result = await worker.fetch(request, { ...env, TURN_KEY_ID: 'test-key', TURN_KEY_API_TOKEN: 'server-only' });
    assert.equal(result.status, 200);
    assert.equal(result.headers.get('cache-control'), 'no-store');
    assert.deepEqual(await result.json(), { iceServers });
  } finally {
    globalThis.fetch = upstream;
  }
});

test('protected text chats refuse uploads and TURN access', async () => {
  protectedChats.add('alice_bob');
  assert.equal((await call('/media/upload', { chatId: 'alice_bob', sizes: [1] })).status, 403);
  assert.equal((await call('/calls/ice', { chatId: 'alice_bob' })).status, 403);
});
