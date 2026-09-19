<template>
  <div class="robot-widget">
    <!-- 悬浮球 -->
    <transition name="ball">
      <div v-if="!open" class="robot-ball" @click="open = true" title="智能客服小M">
        <el-icon :size="30"><ChatDotRound /></el-icon>
        <span class="ball-dot"></span>
      </div>
    </transition>

    <!-- 聊天面板 -->
    <transition name="panel">
      <div v-if="open" class="robot-panel">
        <div class="panel-header">
          <div class="hd-left">
            <div class="hd-avatar"><el-icon :size="18"><Service /></el-icon></div>
            <div class="hd-text">
              <div class="hd-title">智能客服 · 小M</div>
              <div class="hd-sub">{{ transferred ? '已为您转接人工客服' : '在线 · 通常秒回' }}</div>
            </div>
          </div>
          <div class="hd-right">
            <el-tooltip content="清空会话" placement="bottom">
              <el-button text circle :icon="Delete" @click="resetChat" />
            </el-tooltip>
            <el-tooltip content="收起" placement="bottom">
              <el-button text circle :icon="Close" @click="open = false" />
            </el-tooltip>
          </div>
        </div>

        <!-- 消息区 -->
        <div ref="msgBoxRef" class="panel-body">
          <div
            v-for="(m, i) in messages"
            :key="i"
            class="msg-row"
            :class="m.role === 'user' ? 'from-user' : 'from-robot'"
          >
            <div v-if="m.role !== 'user'" class="avatar robot"><el-icon><Service /></el-icon></div>
            <div class="bubble">
              <span class="plain" v-html="renderText(m.content)"></span>
              <span v-if="m.streaming" class="cursor">▍</span>
            </div>
            <div v-if="m.role === 'user'" class="avatar user">
              <el-icon><User /></el-icon>
            </div>
          </div>
          <div v-if="transferredBanner" class="transfer-banner">
            <el-icon><PhoneFilled /></el-icon>
            <span>会话已转人工。人工客服将稍后接入,请留意回复;如需加急可留下手机号/订单号。</span>
          </div>
        </div>

        <!-- 快捷问题 -->
        <div v-if="!transferred" class="quick-chips">
          <span
            v-for="q in quickQuestions"
            :key="q"
            class="chip"
            @click="send(q)"
            :disabled="sending"
          >{{ q }}</span>
        </div>

        <!-- 输入区 -->
        <div class="panel-input">
          <el-input
            v-model="input"
            type="textarea"
            :autosize="{ minRows: 1, maxRows: 3 }"
            resize="none"
            placeholder="问我售后政策、商品价格,或「我最近的订单到哪了」…"
            @keydown.enter.exact.prevent="send(input)"
          />
          <el-button type="primary" :icon="Promotion" :loading="sending" :disabled="!input.trim()"
            @click="send(input)" />
        </div>
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, nextTick, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { ChatDotRound, Close, Delete, PhoneFilled, Promotion, Service, User } from '@element-plus/icons-vue'
import { sendRobotSSE, robotChat, robotSessionInfo } from '@/api/robot'

const SESSION_KEY = 'robot_session_id'
const GREETING =
  '您好,我是「小M」,秒杀商城智能客服 🤖\n我可以帮您:\n• 解答退换货 / 发货 / 售后政策\n• 查询商品价格与库存\n• 查订单进度、买过什么、花了多少钱(不用报订单号,直接问就行)\n• 想买什么说需求,我按预算给您推荐\n有疑问也可随时让我转接人工客服。'

const open = ref(false)
const input = ref('')
const sending = ref(false)
const messages = ref([{ role: 'assistant', content: GREETING }])
const transferred = ref(false)
const transferredBanner = ref(false)
const msgBoxRef = ref(null)

const quickQuestions = ['我最近的订单到哪了？', '我想买个耳机，预算 300 以内', '华为 Mate 70 多少钱', '帮我转人工']

const renderText = (t) => (t || '').replace(/\n/g, '<br/>')
const ensureSessionId = () => localStorage.getItem(SESSION_KEY) || null
const saveSessionId = (sid) => sid && localStorage.setItem(SESSION_KEY, sid)

function scrollBottom() {
  nextTick(() => {
    const el = msgBoxRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

async function send(raw) {
  const msg = (raw || '').trim()
  if (!msg || sending.value) return
  if (transferred.value) {
    ElMessage.warning('当前会话已转人工,请直接在人工客服处沟通')
    return
  }
  input.value = ''
  messages.value.push({ role: 'user', content: msg })
  const ai = { role: 'assistant', content: '', streaming: true }
  messages.value.push(ai)
  sending.value = true
  scrollBottom()

  let sessionId = ensureSessionId()
  let gotHello = false
  let tokens = ''

  const onToken = (tok) => {
    if (tok) {
      tokens += tok
      ai.content = tokens
      scrollBottom()
    }
  }
  const onHello = (p) => {
    gotHello = true
    if (p?.sessionId) saveSessionId(p.sessionId)
    sessionId = p?.sessionId || sessionId
  }
  const onDone = (full) => {
    if (full && full !== tokens) {
      tokens = full
      ai.content = tokens
    }
    void checkTransferred(sessionId)
  }
  const onError = (m) => {
    ai.content = ai.content || `抱歉,出错了:${m || '未知错误'}`
  }

  try {
    const state = await sendRobotSSE(msg, sessionId, { onHello, onToken, onDone, onError })
    // SSE 未打通 → 阻塞兜底,保证可用
    if (!state.ok || (!gotHello && !tokens)) {
      const sid = ensureSessionId() || sessionId
      const res = await robotChat(msg, sid)
      saveSessionId(sid)
      ai.content = res.data || ''
      void checkTransferred(sid)
    }
  } catch (e) {
    ai.content = ai.content || '抱歉,我刚刚开小差了,请稍后再试一次。'
  } finally {
    ai.streaming = false
    sending.value = false
    scrollBottom()
  }
}

async function checkTransferred(sid) {
  if (!sid) return
  try {
    const res = await robotSessionInfo(sid)
    const info = res.data
    if (info && (info.status === 'transferred')) {
      transferred.value = true
      transferredBanner.value = true
    }
  } catch {
    // 忽略
  }
}

function resetChat() {
  messages.value = [{ role: 'assistant', content: GREETING }]
  transferred.value = false
  transferredBanner.value = false
  localStorage.removeItem(SESSION_KEY)
}

onMounted(() => {
  // 若刷新前该会话已转人工,回显状态
  const sid = ensureSessionId()
  if (sid) void checkTransferred(sid)
})
</script>

<style scoped>
.robot-widget {
  position: fixed;
  right: 24px;
  bottom: 24px;
  z-index: 2000;
  font-family: inherit;
}
.robot-ball {
  width: 56px;
  height: 56px;
  border-radius: 50%;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  background: linear-gradient(135deg, #409eff 0%, #1d4fd7 100%);
  box-shadow: 0 8px 24px rgba(29, 79, 215, 0.45);
  transition: transform 0.2s;
}
.robot-ball:hover {
  transform: scale(1.08);
}
.ball-dot {
  position: absolute;
  width: 12px;
  height: 12px;
  right: 1px;
  top: 1px;
  background: #f56c6c;
  border: 2px solid #fff;
  border-radius: 50%;
  animation: breathe 1.6s infinite;
}
@keyframes breathe {
  0%, 100% { box-shadow: 0 0 0 0 rgba(245, 108, 108, 0.6); }
  50% { box-shadow: 0 0 0 6px rgba(245, 108, 108, 0); }
}

.robot-panel {
  position: absolute;
  right: 0;
  bottom: 0;
  width: 380px;
  height: 560px;
  max-height: calc(100vh - 48px);
  display: flex;
  flex-direction: column;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 16px 48px rgba(15, 23, 42, 0.28);
  overflow: hidden;
}
.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  color: #fff;
  background: linear-gradient(120deg, #1d4fd7 0%, #409eff 100%);
}
.hd-left { display: flex; align-items: center; gap: 10px; }
.hd-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.22);
  display: flex;
  align-items: center;
  justify-content: center;
}
.hd-title { font-size: 15px; font-weight: 600; }
.hd-sub { font-size: 12px; opacity: 0.85; }
.hd-right :deep(.el-button) { color: #fff; }

.panel-body {
  flex: 1;
  overflow-y: auto;
  padding: 14px;
  background: #f4f6fb;
}
.msg-row {
  display: flex;
  margin-bottom: 12px;
  align-items: flex-start;
}
.from-robot { justify-content: flex-start; }
.from-user { justify-content: flex-end; }
.avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  flex: none;
}
.avatar.robot { background: #409eff; margin-right: 8px; }
.avatar.user { background: #f5a623; margin-left: 8px; }
.bubble {
  max-width: 74%;
  padding: 9px 12px;
  border-radius: 12px;
  font-size: 14px;
  line-height: 1.55;
  word-break: break-word;
  white-space: pre-wrap;
}
.from-robot .bubble {
  background: #fff;
  color: #303133;
  border-top-left-radius: 3px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.05);
}
.from-user .bubble {
  background: linear-gradient(135deg, #409eff, #1d4fd7);
  color: #fff;
  border-top-right-radius: 3px;
}
.plain { word-break: break-word; }
.cursor { color: #409eff; animation: blink 0.9s infinite; }
@keyframes blink { 0%, 100% { opacity: 1; } 50% { opacity: 0; } }

.transfer-banner {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  margin: 6px 0;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fff7e6;
  color: #ad6800;
  font-size: 12px;
  line-height: 1.5;
}

.quick-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 14px 2px;
  background: #fff;
}
.chip {
  font-size: 12px;
  color: #409eff;
  background: #ecf5ff;
  border: 1px solid #d9ecff;
  padding: 3px 10px;
  border-radius: 999px;
  cursor: pointer;
  transition: all 0.2s;
}
.chip:hover { background: #409eff; color: #fff; }

.panel-input {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 10px 12px;
  background: #fff;
  border-top: 1px solid #eee;
}
.panel-input :deep(.el-textarea__inner) { border-radius: 8px; }

/* 动画 */
.ball-enter-active, .ball-leave-active, .panel-enter-active, .panel-leave-active {
  transition: all 0.25s ease;
}
.panel-enter-from { opacity: 0; transform: translateY(16px) scale(0.98); }
.panel-leave-to { opacity: 0; transform: translateY(16px) scale(0.98); }
</style>
