import test from 'node:test';
import assert from 'node:assert/strict';
import { makeDeviceSession, makeSession, validAdminToken, validBearer } from '../lib/admin.ts';

const secret = 'device-session-test-secret-not-production';
const request = token => new Request('https://example.test/api/admin/native-requests', { headers: token ? { Authorization: `Bearer ${token}` } : {} });

test('installed device login remains valid after months but still requires its signed credential', async () => {
  const token = await makeDeviceSession(secret);
  const originalNow = Date.now;
  try {
    Date.now = () => originalNow() + 5 * 365 * 86400000;
    assert.equal(await validBearer(request(token), secret), true);
    assert.equal(await validBearer(request(token), 'wrong-secret'), false);
    assert.equal(await validBearer(request(token.replace('device.', 'device.modified')), secret), false);
    assert.equal(await validBearer(request(), secret), false);
    assert.equal(await validBearer(request(token)), false);
    assert.equal(await validAdminToken(token, secret), false);
  } finally { Date.now = originalNow; }
});

test('legacy signed logins can upgrade while valid, without reviving expired credentials', async () => {
  const token = await makeSession(secret);
  assert.equal(await validBearer(request(token), secret), true);
  const originalNow = Date.now;
  try {
    Date.now = () => originalNow() + 31 * 86400000;
    assert.equal(await validBearer(request(token), secret), false);
  } finally { Date.now = originalNow; }
});
