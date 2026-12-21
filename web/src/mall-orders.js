export const mallHeaders = [
  '序号', '用户名称', '会员到期日', '会员备注', '会员权益已省金额', '活动参与次数', '未中奖次数',
  '订单编号', '收货人', '手机号', '收货地址', '交易单号', '快递公司', '快递单号', '商品信息',
  '订单金额', '实付金额', '订单状态', '下单时间', '支付状态',
];

const normalizedHeader = 'source,memberNumber,orderNumber,product,status,amount,refundAmount,paidOn,refundedOn,name,phone,ownerId,orderAmount,productDescription,orderedAt,membershipExpiresOn';
const products = new Set(['GENERAL', 'MEMBERSHIP', 'ANNUAL_CARD']);
const statuses = new Map([
  ['已支付', 'PAID'], ['支付成功', 'PAID'], ['已付款', 'PAID'], ['付款成功', 'PAID'], ['PAID', 'PAID'],
  ['未支付', 'UNPAID'], ['待支付', 'UNPAID'], ['未付款', 'UNPAID'], ['待付款', 'UNPAID'], ['UNPAID', 'UNPAID'],
  ['部分退款', 'PARTIAL_REFUND'], ['部分已退款', 'PARTIAL_REFUND'], ['PARTIAL_REFUND', 'PARTIAL_REFUND'],
  ['已退款', 'REFUNDED'], ['全额退款', 'REFUNDED'], ['REFUNDED', 'REFUNDED'],
]);
const text = value => value == null ? '' : String(value).trim();
const amount = value => text(value).replace(/^[¥￥]\s*/, '').replace(
  /^(\d{1,3}(?:,\d{3})+)(\.\d{1,2})?$/, (_, integral, decimal = '') => integral.replaceAll(',', '') + decimal,
);

function dateTime(value) {
  if (value instanceof Date) return value.toISOString().slice(0, 19);
  const input = text(value);
  const parsed = /^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$/.exec(input);
  if (!parsed) return input;
  const [, year, month, day, hour = '00', minute = '00', second = '00'] = parsed;
  return `${year}-${month.padStart(2, '0')}-${day.padStart(2, '0')}T${hour.padStart(2, '0')}:${minute}:${second}`;
}

function onlyDate(value) {
  const result = dateTime(value);
  return /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(result) ? result.slice(0, 10) : result;
}

function orderStatus(order, payment) {
  // Refund information can appear in either status column.
  if (/申请退款|待退款|退款中|退款失败|取消退款/.test(`${order} ${payment}`)) return '';
  if (statuses.get(order) === 'PARTIAL_REFUND' || statuses.get(payment) === 'PARTIAL_REFUND') return 'PARTIAL_REFUND';
  if (statuses.get(order) === 'REFUNDED' || statuses.get(payment) === 'REFUNDED') return 'REFUNDED';
  return payment ? statuses.get(payment) || '' : statuses.get(order) || '';
}

export function mallSheetRows(sheets) {
  const candidates = sheets.filter(sheet => mallHeaders.every(header => sheet.data[0]?.map(text).includes(header)));
  if (candidates.length !== 1) throw new Error(candidates.length
    ? '文件里有多张订单表，请每次上传一张。' : '未找到甲方商城订单表头，请检查原始导出文件。');
  const [header, ...rows] = candidates[0].data;
  const names = header.map(text);
  const known = names.filter(Boolean);
  if (new Set(known).size !== known.length) throw new Error('订单表存在重复列名，请核对表头。');
  const columns = new Map(names.map((name, index) => [name, index]));
  const metadata = new Map();
  const fields = ['订单编号','原会员键','负责人编号','支付日期','退款日期','累计退款金额'];
  for (const sheet of sheets) {
    if (!fields.every((name,i) => sheet.data[0]?.[i] === name)) continue;
    for (const [number, key, owner, paidOn, refundedOn, refund] of sheet.data.slice(1)) {
      const id = text(number).toLowerCase();
      if (metadata.has(id)) throw new Error('回导明细中订单编号重复。');
      if (!/^[a-zA-Z0-9_-]{1,80}$/.test(text(key)) || !/^[1-9]\d*$/.test(text(owner)))
        throw new Error('回导明细的会员或负责人编号无效。');
      metadata.set(id, { originalKey:text(key), originalOwner:text(owner), paidOn:onlyDate(paidOn),
        refundedOn:onlyDate(refundedOn), refund:amount(refund) });
    }
  }
  const result = [];
  for (const [index, row] of rows.entries()) {
    if (!row.some(value => text(value))) continue;
    const get = name => row[columns.get(name)];
    const number = get('订单编号');
    // Excel only preserves 15 significant digits in a numeric cell.
    const unsafeNumber = typeof number === 'number' && (!Number.isSafeInteger(number) || Math.abs(number) >= 1e15);
    const buyer = text(get('用户名称'));
    const recipient = text(get('收货人'));
    const payment = text(get('支付状态'));
    const order = text(get('订单状态'));
    result.push({
      row: index + 2, number: text(number), unsafeNumber,
      buyer: buyer || recipient, phone: !buyer || buyer === recipient ? text(get('手机号')) : '',
      cashback: amount(get('合作返现') ?? get('合作返现金额')),
      description: text(get('商品信息')), orderAmount: amount(get('订单金额')),
      received: amount(get('实付金额')), exportedReceived: amount(get('实付金额')),
      orderedAt: dateTime(get('下单时间')), expiresOn: onlyDate(get('会员到期日')),
      product: text(get('商品类型')) || 'GENERAL', status: orderStatus(order, payment),
      originalStatus: [order, payment].filter(Boolean).join(' / '),
      member: text(get('会员编号')), paidOn: onlyDate(get('支付日期')),
      refundedOn: onlyDate(get('退款日期')), refund: amount(get('累计退款金额')),
      ...metadata.get(text(number).toLowerCase()),
    });
  }
  if (!result.length) throw new Error('这份 Excel 只有表头，没有订单。');
  if (result.length > 1000) throw new Error('每次最多导入 1000 条订单，请拆分文件。');
  return result;
}

const csvCell = value => `"${String(value ?? '').replaceAll('"', '""')}"`;
export const mallKey = row => `mall-export:${row.member ? `m-${row.member}` : row.originalKey || `o-${row.number}`}`.toLowerCase();
const validAmount = value => /^\d{1,9}(?:\.\d{1,2})?$/.test(value);
const validDay = value => /^\d{4}-\d{2}-\d{2}$/.test(value);

export function mallImportRows(rows, owner) {
  const withCashback = rows.some(row => row.cashback);
  const lines = [];
  const issues = [];
  const seen = new Set();
  for (const row of rows) {
    const complain = message => issues.push({ row: row.row, memberKey: mallKey(row), orderNumber: row.number, message, result: 'ERROR' });
    const key = row.number.toLowerCase();
    const duplicate = seen.has(key);
    seen.add(key);
    if (row.unsafeNumber || !/^[a-zA-Z0-9_-]{1,78}$/.test(row.number)) {
      complain('订单编号无效。长编号请将原始值按文本格式重新导出。');
      continue;
    }
    if (duplicate) { complain('文件内存在重复订单编号。'); continue; }
    if (!row.buyer || !row.description || !validAmount(row.orderAmount)
      || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(row.orderedAt)) {
      complain('请核对用户名称、商品信息、订单金额和下单时间。'); continue;
    }
    if (!products.has(row.product) || !['UNPAID', 'PAID', 'PARTIAL_REFUND', 'REFUNDED'].includes(row.status)
      || (row.member && !/^[a-zA-Z0-9_-]{1,78}$/.test(row.member))) {
      complain('请核对商品类型、支付状态和会员编号。'); continue;
    }
    const paid = row.status !== 'UNPAID';
    const refunded = row.status === 'PARTIAL_REFUND' || row.status === 'REFUNDED';
    if (paid && (!validDay(row.paidOn) || !validAmount(row.received))) {
      complain('已支付或已退款的订单需核对支付日期和原实付金额。'); continue;
    }
    if (refunded && (!validDay(row.refundedOn) || !validAmount(row.refund))) {
      complain('退款订单需填退款日期和累计退款金额。'); continue;
    }
    if (row.product === 'MEMBERSHIP' && row.expiresOn && !validDay(row.expiresOn)) {
      complain('请核对会员到期日。'); continue;
    }
    if (row.cashback && (!validAmount(row.cashback) || Number(row.cashback) > (paid ? Number(row.received) : 0))) {
      complain('合作返现须为非负金额且不超过实付金额。'); continue;
    }
    lines.push([
      'mall-export', mallKey(row).slice('mall-export:'.length), row.number, row.product, row.status,
      paid ? row.received : '0', refunded ? row.refund : '', paid ? row.paidOn : '', refunded ? row.refundedOn : '',
      row.buyer, row.phone, row.originalOwner || owner, row.orderAmount, row.description, row.orderedAt,
      row.product === 'MEMBERSHIP' ? row.expiresOn : '',
      ...(withCashback ? [row.cashback] : []),
    ].map(csvCell).join(','));
  }
  return { csv: issues.length ? '' : [withCashback ? normalizedHeader + ',cashbackAmount' : normalizedHeader, ...lines].join('\n'), issues };
}
