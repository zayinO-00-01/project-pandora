export function readFields(text) {
  const source = text.replace(/\s+/g, ' ').replace(/[：]/g, ':');
  const date = label => {
    const match = source.replace(/\s/g,'').match(new RegExp(`(?:${label}):?(20\\d{2})[年./-](\\d{1,2})[月./-](\\d{1,2})(?!\\d)`));
    if (!match) return '';
    const iso = match.slice(1).map(value => value.padStart(2,'0')).join('-');
    const d = new Date(iso);
    return Number.isFinite(+d) && d.toISOString().startsWith(iso) ? iso : '';
  };
  const employee = source.split(/乙方|劳动者/).slice(1).join(' ') || source;
  return {
    name: employee.match(/(?:姓名[）)]?|^)[ :]*([\u4e00-\u9fff]{2,4}|[a-zA-Z]{2,64})(?= |$|[,，;；]|手机|身份证|电话)/)?.[1] || '',
    phone: employee.match(/(?:手机号码?|联系电话|手机|电话)[ :]*(1[3-9]\d{9})(?!\d)/)?.[1] || '',
    signedOn: date('签订日期|签署日期|签约日期|签字日期|签订时间'),
    startOn: date('起始日期|开始日期|生效日期|合同开始|自|从'),
    endOn: date('到期日期|到期日|终止日期|截止日期|结束日期|至|到'),
  };
}

export function onboardingBody(account, contract) {
  if (!contract) return account;
  const body = new FormData();
  body.append('account',new Blob([JSON.stringify(account)], {type:'application/json'}));
  for (const key of ['file','title','signedOn','startOn','endOn']) body.append(key,contract[key]);
  return body;
}

export async function extractContract(file) {
  const [pdf, worker] = await Promise.all([import('pdfjs-dist'),import('pdfjs-dist/build/pdf.worker.min.mjs?url')]);
  pdf.GlobalWorkerOptions.workerSrc = worker.default;
  const cMapUrl = import.meta.env.DEV ? '/node_modules/pdfjs-dist/cmaps/' : '/cmaps/';
  const task = pdf.getDocument({ cMapUrl, cMapPacked:true, data: await file.arrayBuffer(), isEvalSupported:false });
  try {
    const doc = await task.promise;
    const pages = [];
    for (let i=1;i<=doc.numPages;i++) {
      if (i>10 && i<doc.numPages-1) continue;
      const page = await doc.getPage(i);
      const content = await page.getTextContent();
      pages.push(content.items.map(item => item.str || '').join(' '));
      page.cleanup();
    }
    return readFields(pages.join('\n'));
  } finally { await task.destroy(); }
}
