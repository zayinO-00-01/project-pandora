import test from 'node:test';
import assert from 'node:assert/strict';
import { readFields, onboardingBody } from '../src/onboarding.js';
test('区分签订与生效日期，忽略甲方和无效日期', () => {
  const data = readFields('甲方：某公司 乙方（姓名）：陈小青 手机号：13800000000 签订日期：2026年1月2日 合同期限自2026年2月1日起至2028年1月31日止');
  assert.deepEqual(data, { name:'陈小青', phone:'13800000000', signedOn:'2026-01-02', startOn:'2026-02-01', endOn:'2028-01-31' });
  assert.equal(readFields('到期日期：2026-02-30').endOn, '');
});
test('建号时附带人工校对的合同，普通建号仍用 JSON', async () => {
  const user = { username:'alex' };
  assert.equal(onboardingBody(user, null),user);
  const data = onboardingBody(user,{file:new Blob(['%PDF-1.7']),title:'劳动合同',signedOn:'2026-01-01',startOn:'2026-02-01',endOn:'2027-01-01'});
  assert.deepEqual(JSON.parse(await data.get('account').text()),user);
  assert.equal(data.get('startOn'),'2026-02-01');
});
