import test from 'node:test';
import assert from 'node:assert/strict';
import { api } from '../src/api.js';

test('Web login uses its own session and distinguishes a replaced login from expiry', async t => {
  let submitted;
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/auth/login')) {
      submitted = JSON.parse(options.body);
      return Response.json({ token: 'web' });
    }
    return Response.json({error:'SESSION_REPLACED',message:'您的账号已在其他设备登录，请重新登录。'}, {status:401});
  });
  const { token } = await api('/auth/login', {method:'POST', body:{username:'staff',password:'example'}});
  assert.equal(submitted.client, 'WEB');
  await assert.rejects(api('/crm/capabilities', {token}), {status:401, message:'您的账号已在其他设备登录，请重新登录。'});
});
