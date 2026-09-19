// SSE 流式冒烟: hello → token×N → done,事件齐全、文本非空
//
// 用法:
//   node eval/sse-smoke.mjs                        # 匿名冒烟(默认问订单号,验证老工具)
//   node eval/sse-smoke.mjs "我最近的订单到哪了"     # 匿名问订单 → 应回「请先登录」
//   MALL_TOKEN=<商城的 accessToken> node eval/sse-smoke.mjs "我最近的订单到哪了"
//                                                  # 带 token → 走 queryMyOrders,验证免订单号查订单
//   MALL_TOKEN=<...> node eval/sse-smoke.mjs "我想买个耳机,预算 300 以内"
//
// 为什么要带 token:订单类工具的身份来自 JWT 验签(见 docs/07 §6),
// 不带 token 的请求一律按匿名处理,订单类工具只会回「请先登录」——
// 也就是说**不带 token 的冒烟脚本根本测不到本次改造的核心功能**。
// token 从浏览器 DevTools 的 localStorage.getItem('token') 里取,或用登录接口现取。
const BASE = 'http://127.0.0.1:8900/robot/chat';
const TOKEN = process.env.MALL_TOKEN || '';
const MSG = process.argv[2] || '帮我查一下订单 ORD1788853990353 到哪一步了';

async function open() {
  const r = await fetch(BASE + '/open', { method: 'POST' });
  return (await r.json()).data;
}
const sid = await open();
const headers = { 'Content-Type': 'application/json' };
if (TOKEN) headers.Authorization = `Bearer ${TOKEN}`;
const ctrl = new AbortController();
setTimeout(() => ctrl.abort(), 120000);
const resp = await fetch(BASE + '/stream', {
  method: 'POST',
  headers,
  body: JSON.stringify({ sessionId: sid, message: MSG, token: TOKEN }),
  signal: ctrl.signal,
});
const text = await resp.text();
let hello = 0, tokens = 0, done = 0, fullLen = 0;
let doneFull = '';
const re = /event:(\w+)\ndata:(.*?)(?=\nevent:|\n\n)/gs;
let m;
const events = [];
while ((m = re.exec(text)) !== null) {
  events.push({ ev: m[1], data: m[2] });
}
for (const e of events) {
  if (e.ev === 'hello') hello++;
  if (e.ev === 'token') { tokens++; fullLen += JSON.parse(e.data).content.length; }
  if (e.ev === 'done') { done++; try { doneFull = JSON.parse(e.data).full || ''; } catch { doneFull = e.data; } }
}
console.log('sessionId=', sid);
console.log('登录态=', TOKEN ? '已带 token(订单类工具可用)' : '匿名(订单类工具应回「请先登录」)');
console.log('提问=', MSG);
console.log(`events: hello=${hello} token=${tokens} done=${done}`);
console.log(`token累计长度=${fullLen}  doneFull前400=${doneFull.slice(0, 400)}`);
