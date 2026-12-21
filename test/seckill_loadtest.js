import http from 'k6/http'
import { check } from 'k6'
import { Counter, Rate } from 'k6/metrics'

// ============================================================================
// mall-seckill 秒杀接口分档压测脚本 (k6)
// - 每个 VU 绑定独立用户 Token（避免单用户限流失真）
// - 支持通过环境变量指定档位：VU_COUNT=50|100|200|500, DURATION=20s
// - 精确区分：成功 / 售罄 / 重复购买 / 限流 / 系统异常
// - 输出：QPS、成功下单 TPS、平均耗时、P90、P95、P99
// ============================================================================

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8025'
const PRODUCT_ID = __ENV.PRODUCT_ID || '9'
const VU_COUNT = parseInt(__ENV.VU_COUNT || '50', 10)
const DURATION = __ENV.DURATION || '20s'
const WARMUP_DURATION = __ENV.WARMUP_DURATION || '0s' // 可设为 30s 排除 JIT 冷启动
const USER_PREFIX = __ENV.USER_PREFIX || 'load_user_'
const USER_PASSWORD = __ENV.USER_PASSWORD || '123456'
const MAX_USERS = parseInt(__ENV.MAX_USERS || String(VU_COUNT), 10)
const STAGE_LABEL = __ENV.STAGE_LABEL || `${VU_COUNT}vu`

// 自定义业务细分计数器
const bizSuccess = new Counter('biz_success')
const bizSoldOut = new Counter('biz_sold_out')
const bizDuplicate = new Counter('biz_duplicate')
const bizRateLimited = new Counter('biz_rate_limited')
const bizSysError = new Counter('biz_sys_error')
const bizAuthError = new Counter('biz_auth_error')
const orderSuccessRate = new Rate('order_success_rate')

const scenarios = {}
if (WARMUP_DURATION !== '0s' && WARMUP_DURATION !== '0') {
  scenarios.warmup = {
    executor: 'constant-vus',
    vus: Math.min(20, VU_COUNT),
    duration: WARMUP_DURATION,
    exec: 'warmupOnly',
  }
}
scenarios.seckill_load = {
  executor: 'constant-vus',
  vus: VU_COUNT,
  duration: DURATION,
  startTime: WARMUP_DURATION !== '0s' && WARMUP_DURATION !== '0' ? WARMUP_DURATION : '0s',
}

export const options = {
  scenarios,
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  setupTimeout: '120s',
}

export function warmupOnly() {
  http.get(`${BASE_URL}/product/list?page=1&size=5`, { tags: { name: 'warmup' } })
}

function pad3(n) {
  return String(n).padStart(3, '0')
}

export function setup() {
  const tokens = []
  const batchSize = 25
  for (let start = 1; start <= MAX_USERS; start += batchSize) {
    const reqs = []
    const end = Math.min(start + batchSize - 1, MAX_USERS)
    for (let i = start; i <= end; i++) {
      const username = `${USER_PREFIX}${pad3(i)}`
      reqs.push([
        'POST',
        `${BASE_URL}/user/login`,
        JSON.stringify({ username, password: USER_PASSWORD }),
        { headers: { 'Content-Type': 'application/json' }, tags: { name: 'login' } },
      ])
    }
    const responses = http.batch(reqs)
    for (const res of responses) {
      if (res.status === 200) {
        try {
          const body = res.json()
          const token = body?.data?.accessToken || body?.data?.token
          if (token) {
            tokens.push(token)
          }
        } catch (_) {
          // ignore malformed login response
        }
      }
    }
  }
  if (tokens.length === 0) {
    throw new Error(`未能获取任何压测用户 Token，请先执行 prepare_loadtest.sql 并确认 ${BASE_URL}/user/login 可用`)
  }
  return { tokens }
}

export default function (data) {
  const token = data.tokens[(__VU - 1) % data.tokens.length]
  const res = http.get(`${BASE_URL}/order/create?productId=${PRODUCT_ID}&num=1`, {
    headers: {
      Authorization: `Bearer ${token}`,
    },
    tags: { name: 'seckill_create' },
  })

  if (res.status === 429) {
    bizRateLimited.add(1)
    orderSuccessRate.add(false)
    return
  }
  if (res.status === 401 || res.status === 403) {
    bizAuthError.add(1)
    orderSuccessRate.add(false)
    return
  }
  if (res.status >= 500 || res.status === 0) {
    bizSysError.add(1)
    orderSuccessRate.add(false)
    return
  }

  let body = null
  try {
    body = res.json()
  } catch (_) {
    bizSysError.add(1)
    orderSuccessRate.add(false)
    return
  }

  const code = body?.code
  const msg = String(body?.msg || body?.message || '')

  if (code === 200) {
    bizSuccess.add(1)
    orderSuccessRate.add(true)
    check(res, { 'order created': () => true })
  } else if (msg.includes('火爆') || msg.includes('限流') || msg.includes('繁忙') || code === 429) {
    bizRateLimited.add(1)
    orderSuccessRate.add(false)
  } else if (msg.includes('重复') || msg.includes('已购买') || msg.includes('限购')) {
    bizDuplicate.add(1)
    orderSuccessRate.add(false)
  } else if (msg.includes('库存') || msg.includes('售罄') || msg.includes('不足')) {
    bizSoldOut.add(1)
    orderSuccessRate.add(false)
  } else {
    bizSysError.add(1)
    orderSuccessRate.add(false)
  }
}

export function handleSummary(data) {
  const m = data.metrics
  const durSec = (data.state.testRunDurationMs || 1) / 1000
  const totalReqs = m.http_reqs?.values?.count || 0
  const qps = (totalReqs / durSec).toFixed(2)
  const okCount = m.biz_success?.values?.count || 0
  const okTps = (okCount / durSec).toFixed(2)
  const soldOut = m.biz_sold_out?.values?.count || 0
  const dup = m.biz_duplicate?.values?.count || 0
  const limited = m.biz_rate_limited?.values?.count || 0
  const sysErr = m.biz_sys_error?.values?.count || 0
  const authErr = m.biz_auth_error?.values?.count || 0
  const reqDur = m['http_req_duration{name:seckill_create}']?.values || m.http_req_duration?.values || {}

  const summary = [
    `\n==================== k6 秒杀压测汇总 [${STAGE_LABEL}] ====================`,
    `并发用户数 (VU)  : ${VU_COUNT} (独立 Token 数: ${MAX_USERS})`,
    `压测时长         : ${durSec.toFixed(2)} s`,
    `总请求数         : ${totalReqs}`,
    `总 QPS           : ${qps} req/s`,
    `成功下单数 / TPS : ${okCount} / ${okTps} tx/s`,
    `业务分布         : 成功=${okCount} | 售罄=${soldOut} | 重复购买=${dup} | 限流=${limited} | 鉴权失败=${authErr} | 系统异常=${sysErr}`,
    `响应耗时 (ms)    : avg=${(reqDur.avg || 0).toFixed(2)} | p90=${(reqDur['p(90)'] || 0).toFixed(2)} | p95=${(reqDur['p(95)'] || 0).toFixed(2)} | p99=${(reqDur['p(99)'] || 0).toFixed(2)} | max=${(reqDur.max || 0).toFixed(2)}`,
    `==========================================================================\n`,
  ].join('\n')

  return {
    stdout: summary,
  }
}
