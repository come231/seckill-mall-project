<template>
  <div class="robot-settings">
    <!-- 密钥 + 说明 -->
    <el-card shadow="never" class="top-card">
      <div class="key-row">
        <el-icon class="key-icon"><Key /></el-icon>
        <el-input
          v-model="keyInput"
          type="password"
          show-password
          placeholder="请输入管理密钥(X-Admin-Key,与知识库页共用;不输入无法保存配置)"
          class="key-input"
          @keydown.enter="saveKey"
        />
        <el-button type="primary" :icon="Lock" @click="saveKey">保存并加载</el-button>
        <el-tag v-if="!hasKey" type="info">未设置密钥</el-tag>
        <el-tag v-else-if="keyState === 'checking'" type="info">校验中…</el-tag>
        <el-tag v-else-if="keyState === 'ok'" type="success">密钥有效</el-tag>
        <el-tag v-else type="danger">密钥无效</el-tag>
      </div>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="这里的配置存在数据库 ai_setting 表,保存后立即生效,不用重启服务。"
        description="留空一项不会清掉它;要整体回到 application.yml / local-keys.properties 的原始值,点右下角「恢复默认」。"
      />
    </el-card>

    <el-card shadow="never" class="form-card" v-loading="loading">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <el-icon class="header-icon"><Cpu /></el-icon>
            <span class="header-title">大模型配置</span>
            <el-tag v-if="overridden.includes('llm.api-key')" type="warning" size="small">已覆盖 yml</el-tag>
          </div>
          <span class="header-tip">DeepSeek 走 OpenAI 兼容协议</span>
        </div>
      </template>
      <el-form :model="form" label-width="140px" class="setting-form">
        <el-form-item label="接口地址">
          <el-input v-model="form.baseUrl" placeholder="https://api.deepseek.com" />
          <span class="tip">换服务商(如自建 vLLM、其它 OpenAI 兼容网关)时改这里</span>
        </el-form-item>
        <el-form-item label="API Key">
          <el-input
            v-model="form.apiKey"
            type="password"
            show-password
            :placeholder="apiKeyConfigured ? `当前:${apiKeyMasked}(留空表示不修改)` : '尚未配置,请填写'"
          />
          <span class="tip">出于安全,这里不回显明文;留空即保持原值不变</span>
        </el-form-item>
        <el-form-item label="模型名">
          <el-input v-model="form.model" placeholder="deepseek-chat" />
        </el-form-item>
        <el-form-item label="温度 temperature">
          <el-input-number v-model="form.temperature" :min="0" :max="2" :step="0.1" :precision="1" />
          <span class="tip">越低越稳定保守,客服场景建议 0.2~0.5</span>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="form-card" v-loading="loading">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <el-icon class="header-icon"><Search /></el-icon>
            <span class="header-title">检索(RAG)与记忆</span>
          </div>
          <span class="header-tip">阈值调低会召回更多资料,但更容易答偏</span>
        </div>
      </template>
      <el-form :model="form" label-width="140px" class="setting-form">
        <el-form-item label="召回条数 topK">
          <el-input-number v-model="form.ragTopK" :min="1" :max="20" />
          <span class="tip">每次问答注入提示词的资料片段数</span>
        </el-form-item>
        <el-form-item label="相似度阈值">
          <el-input-number v-model="form.ragMinScore" :min="0" :max="1" :step="0.05" :precision="2" />
          <span class="tip">低于该分数的片段视为未命中。答不出政策类问题时,可先试着降到 0.5</span>
        </el-form-item>
        <el-form-item label="标注引用来源">
          <el-switch v-model="form.ragShowSource" />
          <span class="tip">开启后回答末尾会带一行【来源:文档标题】,答辩演示时便于溯源</span>
        </el-form-item>
        <el-form-item label="记忆 token 预算">
          <el-input-number v-model="form.memoryTokenBudget" :min="0" :max="32000" :step="200" />
          <span class="tip">
            单会话注入模型的历史上下文预算(摘要 + 近期原文合计)。按 token 从<b>最新消息往前</b>累加,
            达到预算即停,优先保留最新对话;调大记性更好但更费 token
          </span>
        </el-form-item>
        <el-form-item label="摘要 token 上限">
          <el-input-number v-model="form.memorySummaryTokens" :min="0" :max="4000" :step="100" />
          <span class="tip">
            更早的对话会被压缩成摘要留在这个额度里;不能超过记忆 token 预算,否则摘要会把近期原文挤空
          </span>
        </el-form-item>
        <el-form-item label="自动压缩旧消息">
          <el-switch v-model="form.memorySummaryEnabled" />
          <span class="tip">
            开启后每轮回答结束异步把挤出 token 窗口的旧消息折进摘要(调模型压缩,失败不影响对话);
            关闭则超预算的旧内容直接丢弃
          </span>
        </el-form-item>
      </el-form>

      <div class="actions">
        <el-button :icon="RefreshLeft" @click="restore">恢复默认</el-button>
        <el-button :icon="Connection" :loading="testing" @click="testConnection">测试连接</el-button>
        <el-button type="primary" :icon="Check" :loading="saving" @click="save">保存配置</el-button>
      </div>

      <el-alert
        v-if="testResult"
        :type="testResult.ok ? 'success' : 'error'"
        :closable="false"
        show-icon
        :title="testResult.ok ? `连接正常(${testResult.costMs}ms)` : `测试失败:${testResult.msg}`"
        :description="testResult.ok ? `模型 ${testResult.model} 返回:${testResult.reply}` : '常见的坑:密钥写错/过期(401)、地址多了或少了一层路径、网络不通。'"
        class="test-result"
      />
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, Connection, Cpu, Key, Lock, RefreshLeft, Search } from '@element-plus/icons-vue'
import {
  robotSettingsGet,
  robotSettingsSave,
  robotSettingsTest,
  robotSettingsRestore,
  getAdminKey,
  setAdminKey
} from '@/api/robot'

const adminKey = ref(getAdminKey())
const hasKey = computed(() => !!adminKey.value)
const keyState = ref('unknown')
const keyInput = ref('')

const loading = ref(false)
const saving = ref(false)
const testing = ref(false)
const testResult = ref(null)
const overridden = ref([])
const apiKeyMasked = ref('')
const apiKeyConfigured = ref(false)

const form = ref({
  baseUrl: '',
  apiKey: '',
  model: '',
  temperature: null,
  ragTopK: null,
  ragMinScore: null,
  ragShowSource: true,
  memoryTokenBudget: null,
  memorySummaryTokens: null,
  memorySummaryEnabled: true
})

async function loadConfig() {
  if (!hasKey.value) {
    keyState.value = 'unknown'
    return
  }
  loading.value = true
  keyState.value = 'checking'
  try {
    const { data } = await robotSettingsGet()
    form.value = {
      baseUrl: data.baseUrl || '',
      apiKey: '', // 明文不回显;留空提交 = 不改
      model: data.model || '',
      temperature: data.temperature,
      ragTopK: data.ragTopK,
      ragMinScore: data.ragMinScore,
      ragShowSource: !!data.ragShowSource,
      memoryTokenBudget: data.memoryTokenBudget,
      memorySummaryTokens: data.memorySummaryTokens,
      memorySummaryEnabled: !!data.memorySummaryEnabled
    }
    apiKeyMasked.value = data.apiKeyMasked || ''
    apiKeyConfigured.value = !!data.apiKeyConfigured
    overridden.value = data.overridden || []
    keyState.value = 'ok'
  } catch (e) {
    keyState.value = 'bad'
    ElMessage.error(e.message || '读取配置失败(检查管理密钥/服务)')
  } finally {
    loading.value = false
  }
}

async function saveKey() {
  const v = keyInput.value.trim()
  if (!v) return ElMessage.warning('请输入管理密钥')
  setAdminKey(v)
  adminKey.value = v
  keyInput.value = ''
  await loadConfig()
  if (keyState.value === 'ok') ElMessage.success('管理密钥已保存,校验通过')
}

async function save() {
  if (!hasKey.value) return ElMessage.warning('请先设置管理密钥并点「保存并加载」')
  saving.value = true
  try {
    await robotSettingsSave({ ...form.value })
    ElMessage.success('配置已保存并立即生效')
    await loadConfig()
    // 保存后清掉密钥输入框,避免误以为要再提交一次
    form.value.apiKey = ''
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function testConnection() {
  if (!hasKey.value) return ElMessage.warning('请先设置管理密钥并点「保存并加载」')
  testing.value = true
  testResult.value = null
  try {
    const { data } = await robotSettingsTest({ ...form.value })
    testResult.value = { ok: true, ...data }
  } catch (e) {
    testResult.value = { ok: false, msg: e.message || '未知错误' }
  } finally {
    testing.value = false
  }
}

async function restore() {
  await ElMessageBox.confirm(
    '将清除数据库里的全部运行时配置,回到 application.yml / local-keys.properties 的默认值(包括 API Key)。确认恢复?',
    '恢复默认',
    { type: 'warning' }
  )
  try {
    await robotSettingsRestore()
    ElMessage.success('已恢复默认配置')
    testResult.value = null
    await loadConfig()
  } catch (e) {
    ElMessage.error(e.message || '恢复失败')
  }
}

onMounted(loadConfig)
</script>

<style scoped>
.top-card {
  margin-bottom: 16px;
}
.key-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}
.key-icon {
  font-size: 22px;
  color: #409eff;
}
.key-input {
  max-width: 460px;
}
.form-card {
  margin-bottom: 16px;
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.header-left {
  display: flex;
  align-items: center;
  gap: 8px;
}
.header-icon {
  color: #409eff;
}
.header-title {
  font-weight: 600;
}
.header-tip {
  font-size: 12px;
  color: #909399;
}
.setting-form {
  max-width: 720px;
}
.setting-form :deep(.el-form-item) {
  margin-bottom: 20px;
}
.tip {
  display: block;
  width: 100%;
  font-size: 12px;
  color: #909399;
  line-height: 1.6;
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 4px;
}
.test-result {
  margin-top: 16px;
}
</style>
