import { trafficSources, ensureWebsiteStats, websiteStatStatements } from './website-stats.ts';
import { preferredPickupTime } from './pickup-times.ts';

export type PickupRecord = {
  id: string;
  created_at: number;
  name: string;
  phone: string;
  address: string;
  amount: string;
  date: string;
  timeSlot: string;
  pickupMethod: string;
  message: string;
  status: 'new' | 'contacted' | 'done';
  reservedTime: string;
  adminNote: string;
  adminNoteUpdatedAt: number;
  trafficSource: string;
  hasContactlessDetails: number;
  customerFlag: '' | 'regular' | 'blacklist';
};

export type ContactlessDetails = { entryCode: string; accountHolder: string; bankName: string; accountNumber: string };
export type NewPickup = Pick<PickupRecord, 'name' | 'phone' | 'address' | 'amount' | 'date' | 'timeSlot' | 'pickupMethod' | 'message'> & Partial<ContactlessDetails>;

export type CustomerMemo = {
  id: string; phone: string; name: string; title: string; content: string;
  created_at: number; updated_at: number;
};
export type MemoInput = Pick<CustomerMemo, 'phone' | 'name' | 'title' | 'content'>;

export function adminReady(env: NodeJS.ProcessEnv, db?: D1Database): boolean {
  return !!db && !!env.ADMIN_PASSWORD && env.ADMIN_PASSWORD.length >= 16 &&
    !!env.ADMIN_SESSION_SECRET && env.ADMIN_SESSION_SECRET.length >= 32;
}

const preparedDatabases = new WeakSet<D1Database>();

export async function ensureTables(db: D1Database) {
  if (!preparedDatabases.has(db)) {
    await prepareTables(db);
    preparedDatabases.add(db);
  }
  const cutoffDate = new Date();
  cutoffDate.setUTCFullYear(cutoffDate.getUTCFullYear() - 10);
  const cutoff = cutoffDate.getTime();
  const cleanup = [
    db.prepare('DELETE FROM customer_flags WHERE updated_at < ? AND phone NOT IN (SELECT phone FROM pickup_requests WHERE last_activity_at >= ?)').bind(cutoff, cutoff),
    db.prepare('DELETE FROM calendar_memos WHERE updated_at < ?').bind(cutoff),
    db.prepare('DELETE FROM customer_memos WHERE updated_at < ? AND phone NOT IN (SELECT phone FROM pickup_requests WHERE last_activity_at >= ?)').bind(cutoff, cutoff),
    db.prepare('DELETE FROM pickup_requests WHERE last_activity_at < ? AND phone NOT IN (SELECT phone FROM customer_memos WHERE updated_at >= ?)').bind(cutoff, cutoff),
  ];
  if (typeof db.batch === 'function') await db.batch(cleanup);
  else for (const statement of cleanup) await statement.run();
}

async function prepareTables(db: D1Database) {
  await db.prepare(`CREATE TABLE IF NOT EXISTS customer_flags (
    phone TEXT PRIMARY KEY, flag TEXT NOT NULL, updated_at INTEGER NOT NULL
  )`).run();
  await db.prepare(`CREATE TABLE IF NOT EXISTS pickup_requests (
    id TEXT PRIMARY KEY, created_at INTEGER NOT NULL, name TEXT NOT NULL,
    phone TEXT NOT NULL, address TEXT NOT NULL, amount TEXT NOT NULL,
    date TEXT NOT NULL, time_slot TEXT NOT NULL DEFAULT '미기재',
    pickup_method TEXT NOT NULL DEFAULT '미기재',
    message TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'new',
    last_activity_at INTEGER NOT NULL DEFAULT 0,
    reserved_time TEXT NOT NULL DEFAULT '', admin_note TEXT NOT NULL DEFAULT '',
    admin_note_updated_at INTEGER NOT NULL DEFAULT 0,
    traffic_source TEXT NOT NULL DEFAULT 'unknown',
    entry_code TEXT NOT NULL DEFAULT '', account_holder TEXT NOT NULL DEFAULT '', bank_name TEXT NOT NULL DEFAULT '', account_number TEXT NOT NULL DEFAULT ''
  )`).run();
  const columns = await db.prepare('PRAGMA table_info(pickup_requests)').all<{ name: string }>();
  for (const column of ['time_slot', 'pickup_method', 'last_activity_at', 'reserved_time', 'admin_note', 'admin_note_updated_at', 'traffic_source', 'entry_code', 'account_holder', 'bank_name', 'account_number']) {
    if (columns.results.some(item => item.name === column)) continue;
    try {
      const definition = ['last_activity_at', 'admin_note_updated_at'].includes(column)
        ? 'INTEGER NOT NULL DEFAULT 0'
        : `TEXT NOT NULL DEFAULT '${['time_slot', 'pickup_method'].includes(column) ? '미기재' : column === 'traffic_source' ? 'unknown' : ''}'`;
      await db.prepare(`ALTER TABLE pickup_requests ADD COLUMN ${column} ${definition}`).run();
    } catch (error) {
      // Another request may have added the column first; verify before continuing.
      const current = await db.prepare('PRAGMA table_info(pickup_requests)').all<{ name: string }>();
      if (!current.results.some(item => item.name === column)) throw error;
    }
  }
  await db.prepare(`CREATE TABLE IF NOT EXISTS admin_devices (
    token TEXT PRIMARY KEY, created_at INTEGER NOT NULL
  )`).run();
  await db.prepare(`CREATE TABLE IF NOT EXISTS admin_login_attempts (
    ip TEXT PRIMARY KEY, attempts INTEGER NOT NULL, reset_at INTEGER NOT NULL
  )`).run();
  await db.prepare(`CREATE TABLE IF NOT EXISTS customer_memos (
    id TEXT PRIMARY KEY, phone TEXT NOT NULL, name TEXT NOT NULL,
    title TEXT NOT NULL, content TEXT NOT NULL,
    created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
  )`).run();
  await db.prepare('CREATE INDEX IF NOT EXISTS customer_memos_phone ON customer_memos(phone)').run();
  await db.prepare(`CREATE TABLE IF NOT EXISTS calendar_memos (
    date TEXT PRIMARY KEY, content TEXT NOT NULL, updated_at INTEGER NOT NULL
  )`).run();
  await db.prepare('UPDATE pickup_requests SET last_activity_at = created_at WHERE last_activity_at = 0').run();

}

export async function savePickup(db: D1Database, pickup: NewPickup, requestId?: string, website = false, source: unknown = undefined) {
  await ensureTables(db);
  const id = requestId || crypto.randomUUID();
  const trafficSource = website ? (typeof source === 'string' && (trafficSources as readonly string[]).includes(source) ? source : 'unknown') : 'manual';
  const contactless = website && pickup.pickupMethod === '비대면 수거';
  const insert = db.prepare(`INSERT INTO pickup_requests
    (id, created_at, name, phone, address, amount, date, time_slot, pickup_method, message, status, last_activity_at, traffic_source, entry_code, account_holder, bank_name, account_number, reserved_time)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'new', ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(id) DO NOTHING`)
    .bind(id, Date.now(), pickup.name, pickup.phone, pickup.address, pickup.amount, pickup.date,
      pickup.timeSlot, pickup.pickupMethod, pickup.message, Date.now(), trafficSource,
      contactless ? pickup.entryCode ?? '' : '', contactless ? pickup.accountHolder ?? '' : '', contactless ? pickup.bankName ?? '' : '', contactless ? pickup.accountNumber ?? '' : '',
      preferredPickupTime(pickup.timeSlot));
  if (website && typeof db.batch === 'function') {
    await ensureWebsiteStats(db);
    // Commit the accepted website request and its anonymous count together.
    await db.batch([insert, ...websiteStatStatements(db, `request:${id}`, 'request')]);
  } else await insert.run();
  return id;
}

export async function listPickups(db: D1Database) {
  await ensureTables(db);
  const result = await db.prepare(`SELECT id, created_at, name, phone, address, amount, date,
    time_slot AS timeSlot, pickup_method AS pickupMethod, message, status, traffic_source AS trafficSource,
    (pickup_method = '비대면 수거' AND (entry_code <> '' OR account_holder <> '' OR bank_name <> '' OR account_number <> '')) AS hasContactlessDetails,
    reserved_time AS reservedTime, admin_note AS adminNote, admin_note_updated_at AS adminNoteUpdatedAt
    , COALESCE((SELECT flag FROM customer_flags WHERE phone =
      CASE WHEN replace(replace(replace(replace(pickup_requests.phone, '-', ''), ' ', ''), '(', ''), ')', '') LIKE '+82%'
      THEN '0' || substr(replace(replace(replace(replace(pickup_requests.phone, '-', ''), ' ', ''), '(', ''), ')', ''), 4)
      ELSE replace(replace(replace(replace(pickup_requests.phone, '-', ''), ' ', ''), '(', ''), ')', '') END), '') AS customerFlag
    FROM pickup_requests ORDER BY created_at DESC`).all<PickupRecord>();
  // Older hourly requests receive the same initial value without rewriting stored data.
  // An administrator's explicit time or prior edit/clear always takes precedence.
  return result.results.map(row => !row.reservedTime && row.adminNoteUpdatedAt === 0
    ? { ...row, reservedTime: preferredPickupTime(row.timeSlot) }
    : row);
}

export async function getContactlessDetails(db: D1Database, id: string) {
  await ensureTables(db);
  const result = await db.prepare(`SELECT entry_code AS entryCode, account_holder AS accountHolder, bank_name AS bankName, account_number AS accountNumber
    FROM pickup_requests WHERE id = ? AND pickup_method = '비대면 수거'`).bind(id).all<ContactlessDetails>();
  return result.results[0] ?? null;
}

export async function setPickupStatus(db: D1Database, id: string, status: PickupRecord['status']) {
  await ensureTables(db);
  const result = await db.prepare("UPDATE pickup_requests SET status = ?, last_activity_at = ?, entry_code = CASE WHEN ? = 'done' THEN '' ELSE entry_code END WHERE id = ?")
    .bind(status, Date.now(), status, id).run();
  return (result.meta.changes ?? 0) > 0;
}

export async function deletePickup(db: D1Database, id: string) {
  await ensureTables(db);
  const result = await db.prepare('DELETE FROM pickup_requests WHERE id = ?').bind(id).run();
  return (result.meta.changes ?? 0) > 0;
}

export async function listMemos(db: D1Database) {
  await ensureTables(db);
  const result = await db.prepare(`SELECT id, phone, name, title, content, created_at, updated_at
    FROM customer_memos ORDER BY updated_at DESC`).all<CustomerMemo>();
  return result.results;
}

export function parseCustomerFlag(data: Record<string, unknown>) {
  if (typeof data.phone !== 'string' || data.phone.length > 30 || typeof data.flag !== 'string' || !['', 'regular', 'blacklist'].includes(data.flag)) return null;
  const phone = data.phone.replace(/[\s()-]/g, '').replace(/^\+82/, '0');
  if (!/^0\d{8,10}$/.test(phone)) return null;
  return { phone, flag: data.flag as '' | 'regular' | 'blacklist' };
}

export async function saveCustomerFlag(db: D1Database, phone: string, flag: '' | 'regular' | 'blacklist') {
  await ensureTables(db);
  if (!flag) await db.prepare('DELETE FROM customer_flags WHERE phone = ?').bind(phone).run();
  else await db.prepare(`INSERT INTO customer_flags (phone, flag, updated_at) VALUES (?, ?, ?)
    ON CONFLICT(phone) DO UPDATE SET flag = excluded.flag, updated_at = excluded.updated_at`).bind(phone, flag, Date.now()).run();
}

export async function getCustomerFlag(db: D1Database, phone: string) {
  const row = await db.prepare('SELECT flag FROM customer_flags WHERE phone = ?').bind(phone).first<{ flag: string }>();
  return row?.flag || '';
}

export async function saveMemo(db: D1Database, input: MemoInput, id?: string) {
  await ensureTables(db);
  const now = Date.now();
  if (id) {
    const result = await db.prepare(`UPDATE customer_memos SET phone = ?, name = ?, title = ?, content = ?, updated_at = ? WHERE id = ?`)
      .bind(input.phone, input.name, input.title, input.content, now, id).run();
    return (result.meta.changes ?? 0) > 0 ? id : null;
  }
  const newId = crypto.randomUUID();
  await db.prepare(`INSERT INTO customer_memos (id, phone, name, title, content, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)`).bind(newId, input.phone, input.name, input.title, input.content, now, now).run();
  return newId;
}

export async function deleteMemo(db: D1Database, id: string) {
  await ensureTables(db);
  const result = await db.prepare('DELETE FROM customer_memos WHERE id = ?').bind(id).run();
  return (result.meta.changes ?? 0) > 0;
}

const encoder = new TextEncoder();

function b64url(bytes: Uint8Array) {
  let raw = '';
  for (const byte of bytes) raw += String.fromCharCode(byte);
  return btoa(raw).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
}

function fromB64url(value: string) {
  const raw = atob(value.replaceAll('-', '+').replaceAll('_', '/'));
  return Uint8Array.from(raw, char => char.charCodeAt(0));
}

async function hmac(secret: string, value: string) {
  const key = await crypto.subtle.importKey('raw', encoder.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return b64url(new Uint8Array(await crypto.subtle.sign('HMAC', key, encoder.encode(value))));
}

export async function makeSession(secret: string) {
  const expires = Date.now() + 30 * 86400000;
  const nonce = crypto.randomUUID();
  const body = `${expires}.${nonce}`;
  return `${body}.${await hmac(secret, body)}`;
}

// Installed administrator clients keep their signed device credential until logout.
// Keep legacy time-limited sessions separate so expired credentials cannot be revived.
export async function makeDeviceSession(secret: string) {
  const body = `device.${crypto.randomUUID()}`;
  return `${body}.${await hmac(secret, body)}`;
}

async function validDeviceSession(token: string, secret?: string) {
  if (!secret || !/^device\.[0-9a-f-]{36}\.[A-Za-z0-9_-]{43}$/.test(token)) return false;
  const parts = token.split('.');
  const expected = await hmac(secret, `${parts[0]}.${parts[1]}`);
  let different = 0;
  for (let i = 0; i < expected.length; i++) different |= expected.charCodeAt(i) ^ parts[2].charCodeAt(i);
  return different === 0;
}

export async function validAdminToken(token: string | undefined, secret?: string) {
  if (!secret) return false;
  if (!token) return false;
  const parts = token.split('.');
  if (parts.length !== 3 || !/^\d+$/.test(parts[0]) || Number(parts[0]) < Date.now()) return false;
  const expected = await hmac(secret, `${parts[0]}.${parts[1]}`);
  const given = parts[2];
  if (expected.length !== given.length) return false;
  let different = 0;
  for (let i = 0; i < expected.length; i++) different |= expected.charCodeAt(i) ^ given.charCodeAt(i);
  return different === 0;
}

export async function validBearer(request: Request, secret?: string) {
  const header = request.headers.get('authorization');
  const token = header?.startsWith('Bearer ') ? header.slice(7) : undefined;
  if (token?.startsWith('device.')) return validDeviceSession(token, secret);
  return validAdminToken(token, secret);
}

export function sameOrigin(request: Request) {
  const origin = request.headers.get('origin');
  return origin === new URL(request.url).origin;
}

export function privateJson(value: unknown, status = 200) {
  return Response.json(value, { status, headers: { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' } });
}

export async function passwordMatches(input: string, expected: string) {
  const [a, b] = await Promise.all([crypto.subtle.digest('SHA-256', encoder.encode(input)), crypto.subtle.digest('SHA-256', encoder.encode(expected))]);
  const left = new Uint8Array(a), right = new Uint8Array(b);
  let different = 0;
  for (let i = 0; i < left.length; i++) different |= left[i] ^ right[i];
  return different === 0;
}

export async function loginAllowed(db: D1Database, ip: string) {
  await ensureTables(db);
  const row = await db.prepare('SELECT attempts, reset_at FROM admin_login_attempts WHERE ip = ?').bind(ip).first<{ attempts: number; reset_at: number }>();
  return !row || row.reset_at < Date.now() || row.attempts < 5;
}

export async function recordLoginFailure(db: D1Database, ip: string) {
  const now = Date.now();
  await db.prepare(`INSERT INTO admin_login_attempts (ip, attempts, reset_at) VALUES (?, 1, ?)
    ON CONFLICT(ip) DO UPDATE SET attempts = CASE WHEN reset_at < ? THEN 1 ELSE attempts + 1 END,
    reset_at = CASE WHEN reset_at < ? THEN excluded.reset_at ELSE reset_at END`)
    .bind(ip, now + 15 * 60000, now, now).run();
}

export async function clearLoginFailures(db: D1Database, ip: string) {
  await db.prepare('DELETE FROM admin_login_attempts WHERE ip = ?').bind(ip).run();
}

export async function addDeviceToken(db: D1Database, token: string) {
  await ensureTables(db);
  await db.prepare(`INSERT INTO admin_devices (token, created_at) VALUES (?, ?)
    ON CONFLICT(token) DO UPDATE SET created_at = excluded.created_at`)
    .bind(token, Date.now()).run();
}

export async function removeDeviceToken(db: D1Database, token: string) {
  await db.prepare('DELETE FROM admin_devices WHERE token = ?').bind(token).run();
}

type ServiceAccount = { project_id: string; client_email: string; private_key: string };
let cachedAccessToken: { value: string; expires: number } | null = null;

function serviceAccount(env: NodeJS.ProcessEnv): ServiceAccount | null {
  if (!env.FCM_SERVICE_ACCOUNT_JSON && !env.FCM_SERVICE_ACCOUNT_JSON_BASE64) return null;
  try {
    const json = env.FCM_SERVICE_ACCOUNT_JSON ||
      new TextDecoder().decode(fromB64url(env.FCM_SERVICE_ACCOUNT_JSON_BASE64!));
    const parsed = JSON.parse(json) as ServiceAccount;
    if (!parsed.project_id || !parsed.client_email || !parsed.private_key) return null;
    return parsed;
  } catch { return null; }
}

async function accessToken(account: ServiceAccount, send: typeof fetch) {
  if (cachedAccessToken && cachedAccessToken.expires > Date.now() + 60000) return cachedAccessToken.value;
  const pem = account.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, '');
  const raw = Uint8Array.from(atob(pem), char => char.charCodeAt(0));
  const key = await crypto.subtle.importKey('pkcs8', raw, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const now = Math.floor(Date.now() / 1000);
  const header = b64url(encoder.encode(JSON.stringify({ alg: 'RS256', typ: 'JWT' })));
  const claims = b64url(encoder.encode(JSON.stringify({ iss: account.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: 'https://oauth2.googleapis.com/token',
    iat: now, exp: now + 3600 })));
  const body = `${header}.${claims}`;
  const signature = b64url(new Uint8Array(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, encoder.encode(body))));
  const response = await send('https://oauth2.googleapis.com/token', { method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: `${body}.${signature}` }),
    signal: AbortSignal.timeout(8000) });
  if (!response.ok) throw new Error('FCM OAuth failed');
  const result = await response.json() as { access_token?: string; expires_in?: number };
  if (!result.access_token) throw new Error('FCM OAuth missing access token');
  cachedAccessToken = { value: result.access_token, expires: Date.now() + (result.expires_in || 3600) * 1000 };
  return result.access_token;
}

export async function notifyAdmins(db: D1Database, env: NodeJS.ProcessEnv, send: typeof fetch = fetch) {
  const account = serviceAccount(env);
  if (!account) return { devices: 0, accepted: 0 };
  const { results } = await db.prepare('SELECT token FROM admin_devices ORDER BY created_at DESC LIMIT 10').all<{ token: string }>();
  if (!results.length) return { devices: 0, accepted: 0 };
  const bearer = await accessToken(account, send);
  const sent = await Promise.allSettled(results.map(async ({ token }) => {
    try {
      const response = await send(`https://fcm.googleapis.com/v1/projects/${encodeURIComponent(account.project_id)}/messages:send`, {
        method: 'POST', headers: { Authorization: `Bearer ${bearer}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ message: { token, data: { type: 'pickup_request' }, android: { priority: 'high' } } }),
        signal: AbortSignal.timeout(4000),
      });
      if (response.status === 404) await removeDeviceToken(db, token);
      return response.ok;
    } catch { return false; }
  }));
  return { devices: results.length, accepted: sent.filter(item => item.status === 'fulfilled' && item.value).length };
}
