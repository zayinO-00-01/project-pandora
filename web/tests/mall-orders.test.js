import assert from 'node:assert/strict';
import test from 'node:test';
import { mallHeaders, mallImportRows, mallSheetRows } from '../src/mall-orders.js';

const row = (overrides = {}) => {
  const cells = {
    用户名称: '买家', 收货人: '收货人', 手机号: '2025550133', 订单编号: '000012345678901234',
    商品信息: '跨年演出,"一等座"', 订单金额: '￥1,000.00', 实付金额: 880,
    下单时间: new Date('2026-09-30T23:30:00Z'), 支付状态: '已支付', ...overrides,
  };
  return mallHeaders.map(name => cells[name] ?? null);
};

test('the mall export preserves text order numbers, separates amounts and requires a real payment date', () => {
  const rows = mallSheetRows([{ data: [mallHeaders, row()] }]);
  assert.equal(rows[0].phone, '');
  assert.equal(rows[0].orderedAt, '2026-09-30T23:30:00');
  assert.match(mallImportRows(rows, 2).issues[0].message, /支付日期/);
  rows[0].paidOn = '2026-10-01';
  const result = mallImportRows(rows, 2);
  assert.equal(result.issues.length, 0);
  assert.match(result.csv, /"000012345678901234","GENERAL","PAID","880"/);
  assert.match(result.csv, /"1000.00","跨年演出,""一等座"""/);
});

test('refunds need amount and date and two rows with the same order number cannot be imported', () => {
  const rows = mallSheetRows([{ data: [mallHeaders, row({ 订单状态: '部分退款' }), row()] }]);
  rows[0].paidOn = '2026-09-30';
  assert.equal(rows[0].status, 'PARTIAL_REFUND');
  const result = mallImportRows(rows, 2);
  assert.equal(result.csv, '');
  assert.deepEqual(result.issues.map(issue => issue.row), [2, 3]);
  assert.match(result.issues[0].message, /退款日期/);
  assert.match(result.issues[1].message, /重复订单/);
});

test('blank templates and possibly truncated Excel numeric identifiers are rejected', () => {
  assert.throws(() => mallSheetRows([{ data: [mallHeaders] }]), /只有表头/);
  const rows = mallSheetRows([{ data: [mallHeaders, row({ 订单编号: 1234567890123456, 支付状态: '未支付' })] }]);
  assert.match(mallImportRows(rows, 2).issues[0].message, /文本格式/);
});

test('optional order rebate is carried through Excel import without guessing', () => {
  const rows = mallSheetRows([{data:[[...mallHeaders,'合作返现'],[...row(),'8.90']]}]);
  rows[0].paidOn='2026-11-11';
  assert.match(mallImportRows(rows,2).csv, /cashbackAmount\n.*"8.90"$/);
  rows[0].cashback='-1';
  assert.equal(mallImportRows(rows,2).issues.length,1);
});
test('20 列订单按编号匹配回导明细，保留原会员键、负责人、退款日期和长编号', () => {
  const data = [mallHeaders, row({ 会员到期日:'非会员', 支付状态:'部分退款' })];
  const extra = [['订单编号','原会员键','负责人编号','支付日期','退款日期','累计退款金额'],
    ['000012345678901234','member77','8','2026-10-01','2026-10-02','1.23']];
  const rows = mallSheetRows([{ data }, { data: extra }]);
  const draft = mallImportRows(rows, 2);
  assert.deepEqual(draft.issues, []);
  assert.match(draft.csv, /"member77","000012345678901234","GENERAL","PARTIAL_REFUND","880","1.23","2026-10-01","2026-10-02"/);
  assert.match(draft.csv, /"8","1000.00"/);
  assert.throws(() => mallSheetRows([{ data }, { data: [...extra,extra[1]] }]), /重复/);
});
