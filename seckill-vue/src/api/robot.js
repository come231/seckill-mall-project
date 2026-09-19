import axios from 'axios'

// ============ 智能客服(独立服务 8900,经 vite /robot 代理同源转发) ============
// 说明:
//  - 不用项目共享 axios(它 baseURL 指网关 8000 且会自动注入老系统 token / 401 跳登录)。
//  - robot 接口返回统一 {code,msg,data};code!==200 时 reject 一个 {msg} 对象,由页面自行提示。

const robotReq = axios.create({ timeout: 30000 })

// 带上商城登录态:客服服务自己验签解出 userId,才能查「本账户」的订单(免报订单号)。
// 与 utils/request.js:56 同款做法 —— 直接读 localStorage 而不是注入 Pinia,
// 这样 x-new-token 续期写回 localStorage 后这里立刻就是新值,也不必在模块顶层调用 useUserStore()。
// 未登录时不带这个头,客服降级为匿名对话(订单类工具会回「请先登录」)。
robotReq.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('token')
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error)
)

robotReq.interceptors.response.use(
  (resp) => {
    const res = resp.data
    if (res && typeof res === 'object' && 'code' in res) {
      if (res.code === 200) return res
      const err = new Error(res.msg || '请求失败')
      err.code = res.code
      return Promise.reject(err)
    }
    return res
  },
  (err) => Promise.reject(err)
)

// ---------- 密钥存取(localStorage,不入库) ----------
const KEY_ADMIN = 'robot_admin_key'
const KEY_MASTER = 'robot_master_key'
export const getAdminKey = () => localStorage.getItem(KEY_ADMIN) || ''
export const setAdminKey = (v) =>
  v ? localStorage.setItem(KEY_ADMIN, v) : localStorage.removeItem(KEY_ADMIN)
export const getMasterKey = () => localStorage.getItem(KEY_MASTER) || ''
export const setMasterKey = (v) =>
  v ? localStorage.setItem(KEY_MASTER, v) : localStorage.removeItem(KEY_MASTER)

// ---------- 知识库管理(需 X-Admin-Key) ----------
export function robotKnowledgeList() {
  return robotReq.get('/robot/knowledge/list', { headers: { 'X-Admin-Key': getAdminKey() } })
}
export function robotKnowledgeStats() {
  return robotReq.get('/robot/knowledge/stats', { headers: { 'X-Admin-Key': getAdminKey() } })
}
export function robotKnowledgeDelete(id) {
  return robotReq.delete(`/robot/knowledge/${id}`, { headers: { 'X-Admin-Key': getAdminKey() } })
}
export function robotKnowledgeManual(title, content) {
  return robotReq.post('/robot/knowledge/manual', { title, content }, { headers: { 'X-Admin-Key': getAdminKey() } })
}
export function robotKnowledgeSeed() {
  return robotReq.post('/robot/knowledge/seed', null, { headers: { 'X-Admin-Key': getAdminKey() } })
}
export function robotKnowledgeSyncProduct() {
  return robotReq.post('/robot/knowledge/sync/product', null, { headers: { 'X-Admin-Key': getAdminKey() } })
}
/** 用 MySQL 文档原文重建向量索引(向量库被清空/换实例后一键恢复)。 */
export function robotKnowledgeReindex() {
  return robotReq.post('/robot/knowledge/reindex', null, { headers: { 'X-Admin-Key': getAdminKey() } })
}

// ---------- 运行时配置(需 X-Admin-Key) ----------
/** 当前生效的模型/RAG/记忆配置(api-key 为打码值)。 */
export function robotSettingsGet() {
  return robotReq.get('/robot/settings', { headers: { 'X-Admin-Key': getAdminKey() } })
}
/** 保存配置;字段留空 = 该项恢复默认。apiKey 留空/原样回传打码值 = 不改。 */
export function robotSettingsSave(payload) {
  return robotReq.post('/robot/settings', payload, { headers: { 'X-Admin-Key': getAdminKey() } })
}
/** 用当前表单值真发一次对话,验证地址/密钥/模型是否可用(不落库)。 */
export function robotSettingsTest(payload) {
  return robotReq.post('/robot/settings/test', payload, {
    headers: { 'X-Admin-Key': getAdminKey() },
    timeout: 60000 // 真实调用模型,比普通接口慢
  })
}
/** 全部恢复 application.yml 默认。 */
export function robotSettingsRestore() {
  return robotReq.post('/robot/settings/restore', null, { headers: { 'X-Admin-Key': getAdminKey() } })
}

// ---------- 管理密钥(需 X-Master-Key = 超管引导密钥) ----------
// masterKey 省略时用 localStorage 里存的那把;显式传参用于"用户刚敲进来还没保存"的校验场景
export function robotAdminKeyGenerate(expireHours, remark, masterKey) {
  return robotReq.post('/robot/admin-key/generate', { expireHours, remark }, { headers: { 'X-Master-Key': masterKey ?? getMasterKey() } })
}
export function robotAdminKeyStatus(masterKey) {
  return robotReq.get('/robot/admin-key/status', { headers: { 'X-Master-Key': masterKey ?? getMasterKey() } })
}
/** 引导密钥配置摘要(免鉴权):是否已配置 + 打码提示,用来判断"该输哪把钥匙"。 */
export function robotAdminKeyConfig() {
  return robotReq.get('/robot/admin-key/config')
}

// ---------- 对话 ----------
/** 新开会话,返回 sessionId。 */
export function robotOpenSession() {
  return robotReq.post('/robot/chat/open')
}

/** 阻塞问答(SSE 不可用时的兜底)。 */
export function robotChat(message, sessionId) {
  return robotReq.post('/robot/chat', { message, sessionId })
}

/** 会话状态(含是否已转人工)。 */
export function robotSessionInfo(sessionId) {
  return robotReq.get('/robot/chat/session', { params: { sessionId } })
}

/** 解析单条 SSE 原始块并触发对应回调。 */
function dispatchSse(raw, cbs) {
  let event = 'message'
  const dataLines = []
  for (const line of raw.split('\n')) {
    const l = line.replace(/\r$/, '')
    if (l.startsWith('event:')) event = l.slice(6).trim()
    else if (l.startsWith('data:')) dataLines.push(l.slice(5).trim())
  }
  if (!dataLines.length) return
  const text = dataLines.join('\n')
  let payload
  try {
    payload = JSON.parse(text)
  } catch {
    payload = { content: text }
  }
  if (event === 'hello') cbs.onHello?.(payload)
  else if (event === 'token') cbs.onToken?.(payload?.content ?? '')
  else if (event === 'done') cbs.onDone?.(payload?.full ?? '')
  else if (event === 'error') cbs.onError?.(payload?.message || payload?.content || '服务异常')
  else cbs.onToken?.(text)
}

/**
 * SSE 流式对话:fetch 读流逐块解析(EventSource 只能 GET,故用 fetch POST)。
 * @returns Promise<{ok, receivedTokens, full}>
 */
export async function sendRobotSSE(message, sessionId, cbs = {}) {
  const state = { ok: false, receivedTokens: false, full: '' }
  // 这里是裸 fetch,不走 robotReq 的请求拦截器,登录态必须自己带。
  // ⚠️ 漏了这行不会报错:客服只会当成匿名访客,订单类工具一律回「请先登录」——
  // 看起来像模型不听话,实际是 token 没送到。
  const headers = { 'Content-Type': 'application/json' }
  const token = localStorage.getItem('token')
  if (token) headers.Authorization = `Bearer ${token}`
  let resp
  try {
    resp = await fetch('/robot/chat/stream', {
      method: 'POST',
      headers,
      body: JSON.stringify({ message, sessionId })
    })
  } catch (e) {
    cbs.onError?.('无法连接客服服务')
    return { ...state, full: state.full }
  }
  if (!resp.ok || !resp.body) {
    cbs.onError?.(`连接失败(HTTP ${resp.status})`)
    return state
  }
  try {
    const reader = resp.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    // eslint-disable-next-line no-constant-condition
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      let idx
      while ((idx = buffer.indexOf('\n\n')) !== -1) {
        const raw = buffer.slice(0, idx)
        buffer = buffer.slice(idx + 2)
        if (raw.trim()) dispatchSse(raw, cbs)
      }
    }
    if (buffer.trim()) dispatchSse(buffer, cbs)
    state.ok = true
  } catch (e) {
    cbs.onError?.('流式中断,请重试')
  }
  return state
}
