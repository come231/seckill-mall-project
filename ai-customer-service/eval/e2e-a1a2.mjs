// A1/A2 端到端回归:Feign 订单/商品 + 会话业务记忆复用
const BASE = 'http://127.0.0.1:8900/robot/chat';

async function open() {
  const r = await fetch(BASE + '/open', { method: 'POST' });
  const j = await r.json();
  return j.data;
}

async function chat(sessionId, message) {
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), 90000);
  try {
    const r = await fetch(BASE, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sessionId, message }),
      signal: ctrl.signal,
    });
    const j = await r.json();
    return j;
  } finally { clearTimeout(t); }
}

function cut(s) { return s == null ? '(null)' : (s.length > 380 ? s.slice(0, 380) + '…' : s); }

const out = [];
const s1 = await open();
out.push(`[S1 ${s1}] Q1=查订单(Feign订单回归)`);
out.push('  user: 帮我查一下订单 ORD1788853990353 现在到哪一步了');
let a = await chat(s1, '帮我查一下订单 ORD1788853990353 现在到哪一步了');
out.push(`  bot: ${cut(a.data)}`);

out.push(`[S1] Q2=不报号问金额(A1 记忆复用)`);
a = await chat(s1, '这单我一共付了多少钱');
out.push(`  bot: ${cut(a.data)}`);

const s2 = await open();
out.push(`[S2 ${s2}] Q1=商品价格(Feign商品回归)`);
a = await chat(s2, 'Apple iPhone 16 现在卖多少钱');
out.push(`  bot: ${cut(a.data)}`);

out.push(`[S2] Q2=指代问库存(A1 商品记忆)`);
a = await chat(s2, '那这款还有货吗');
out.push(`  bot: ${cut(a.data)}`);

const s3 = await open();
out.push(`[S3 ${s3}] Q1=查不存在订单(兜底)`);
a = await chat(s3, '查一下订单 ORDNOTEXIST123 到哪了');
out.push(`  bot: ${cut(a.data)}`);

console.log(out.join('\n'));
