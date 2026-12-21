import http from 'k6/http'
import { Counter } from 'k6/metrics'

// ============================================================================
// 限流与降级专项验证脚本（验证令牌桶 UserQpsLimiter + 网关 Sentinel）
// 使用单个用户高频突刺（10 VU 持续 5 秒请求 /order/create），预期稳定触发：
//   - 订单服务令牌桶限流（"秒杀过于火爆，请稍后再试"）
//   - 若配置了 Sentinel 网关流控规则，还会触发网关 HTTP 429 / 降级文案
// ============================================================================

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8025'
const PRODUCT_ID = __ENV.PRODUCT_ID || '9'
const USERNAME = __ENV.USERNAME || 'user001'
const PASSWORD = __ENV.PASSWORD || '123456'

const okCnt = new Counter('rl_ok')
const tokenBucketCnt = new Counter('rl_token_bucket_blocked')
const sentinelCnt = new Counter('rl_sentinel_blocked')
const soldOutCnt = new Counter('rl_sold_out')
const otherErrCnt = new Counter('rl_other_err')

export const options = {
  vus: 10,
  duration: '5s',
  summaryTrendStats: ['avg', 'p(90)', 'p(95)', 'p(99)'],
}

export function setup() {
  const res = http.post(
    `${BASE_URL}/user/login`,
    JSON.stringify({ username: USERNAME, password: PASSWORD }),
    { headers: { 'Content-Type': 'application/json' } }
  )
  const token = res.json()?.data?.accessToken
  if (!token) {
    throw new Error(`登录失败: status=${res.status}, body=${res.body}`)
  }
  return { token }
}

export default function (data) {
  const res = http.get(`${BASE_URL}/order/create?productId=${PRODUCT_ID}&num=1`, {
    headers: { Authorization: `Bearer ${data.token}` },
  })
  if (res.status === 429) {
    sentinelCnt.add(1)
    return
  }
  let body = null
  try {
    body = res.json()
  } catch (_) {
    otherErrCnt.add(1)
    return
  }
  const msg = String(body?.msg || '')
  if (body?.code === 200) {
    okCnt.add(1)
  } else if (msg.includes('火爆')) {
    tokenBucketCnt.add(1)
  } else if (msg.includes('繁忙') || msg.includes('限流')) {
    sentinelCnt.add(1)
  } else if (msg.includes('库存')) {
    soldOutCnt.add(1)
  } else {
    otherErrCnt.add(1)
  }
}

export function handleSummary(data) {
  const m = data.metrics
  const out = [
    `\n============= 限流 / 降级专项验证汇总 (单用户 ${USERNAME} 突刺) =============`,
    `总请求数         : ${m.http_reqs?.values?.count || 0}`,
    `放行下单成功     : ${m.rl_ok?.values?.count || 0}`,
    `令牌桶拦截       : ${m.rl_token_bucket_blocked?.values?.count || 0}`,
    `Sentinel拦截/降级: ${m.rl_sentinel_blocked?.values?.count || 0}`,
    `库存不足         : ${m.rl_sold_out?.values?.count || 0}`,
    `其他异常         : ${m.rl_other_err?.values?.count || 0}`,
    `========================================================================\n`,
  ].join('\n')
  return { stdout: out }
}
