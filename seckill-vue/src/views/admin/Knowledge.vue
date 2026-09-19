<template>
  <div class="admin-knowledge">
    <!-- 密钥设置 + 统计 -->
    <el-card shadow="never" class="top-card">
      <div class="key-row">
        <el-icon class="key-icon"><Key /></el-icon>
        <el-input
          v-model="keyInput"
          type="password"
          show-password
          placeholder="请输入管理密钥(X-Admin-Key,由超管签发;不输入无法管理知识库)"
          class="key-input"
          @keydown.enter="saveKey"
        />
        <el-button type="primary" :icon="Lock" @click="saveKey">保存并加载</el-button>
        <el-button :icon="Key" @click="openKeyDialog">密钥管理(超管)</el-button>
        <!-- 让"密钥到底行不行"一眼可见,别等点了按钮才弹一个语焉不详的错 -->
        <el-tag v-if="!hasKey" type="info">未设置密钥</el-tag>
        <el-tag v-else-if="keyState === 'checking'" type="info">校验中…</el-tag>
        <el-tag v-else-if="keyState === 'ok'" type="success">密钥有效</el-tag>
        <el-tag v-else type="danger" class="key-bad" @click="showKeyError">密钥无效,点此看原因</el-tag>
      </div>
      <el-alert
        v-if="keyError"
        type="error"
        :closable="true"
        show-icon
        :title="keyError"
        description="提示:管理密钥由超管在「密钥管理(超管)」里签发;共享钥被轮换后旧钥立即失效,需要重新签发。"
        class="key-error"
        @close="keyError = ''"
      />
      <div class="stat-row">
        <el-tag v-for="s in statTags" :key="s.label" class="stat-tag" :type="s.type">
          {{ s.label }}: {{ s.n }} 篇 / {{ s.chunks }} chunk
        </el-tag>
        <el-tag v-if="statTags.length === 0" type="info">暂无统计(请先输入管理密钥)</el-tag>
      </div>
    </el-card>

    <!-- 文档列表 -->
    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <el-icon class="header-icon"><Collection /></el-icon>
            <span class="header-title">知识库文档</span>
            <el-tag type="info" size="small">共 {{ total }} 篇</el-tag>
          </div>
          <div class="header-right">
            <el-button :icon="Refresh" @click="loadDocs">刷新</el-button>
            <el-button type="success" :icon="DocumentAdd" @click="dialogVisible = true">手工录入</el-button>
            <el-button type="warning" :icon="Box" @click="syncProduct">同步商品</el-button>
            <el-button type="primary" plain :icon="MagicStick" @click="seedFaq">载入FAQ种子</el-button>
            <el-button type="danger" plain :icon="RefreshRight" @click="reindex">重建向量</el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="!hasKey"
        type="warning"
        :closable="false"
        show-icon
        title="请先在顶部输入管理密钥并「保存并加载」"
        description="密钥由超级管理员通过「密钥管理」轮换签发;本页所有操作都需要它。"
        class="no-key-hint"
      />

      <el-table :data="docs" v-loading="loading" stripe class="doc-table">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
        <el-table-column label="来源" width="110">
          <template #default="{ row }">
            <el-tag :type="sourceTag(row.sourceType).type" effect="dark" size="small">
              {{ sourceTag(row.sourceType).text }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="chunkCount" label="Chunk" width="90" />
        <el-table-column prop="createTime" label="创建时间" min-width="170" />
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button type="danger" size="small" text :disabled="!hasKey" @click="handleDelete(row)">
              <el-icon><Delete /></el-icon> 删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 手工录入 -->
    <el-dialog v-model="dialogVisible" title="录入知识" width="560px">
      <el-form :model="manualForm" label-width="80px">
        <el-form-item label="标题" required>
          <el-input v-model="manualForm.title" placeholder="如:耳机退换货补充说明" />
        </el-form-item>
        <el-form-item label="内容" required>
          <el-input
            v-model="manualForm.content"
            type="textarea"
            :rows="7"
            placeholder="填写完整知识原文,系统会自动切块并写入向量库,保存后立即可被客服问答检索到"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleManual">保存</el-button>
      </template>
    </el-dialog>

    <!-- 密钥管理(超管) -->
    <el-dialog v-model="keyDialogVisible" title="管理密钥 · 超级管理员" width="520px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="说明:生成新密钥后,旧密钥立即作废;新密钥明文仅显示一次,请复制保存并分发给其它管理员。"
        class="key-hint"
      />
      <!-- 引导密钥从哪来、配没配:原来是纯靠猜,这里直接说清楚 -->
      <el-alert
        v-if="masterConfig"
        :type="masterConfig.masterKeyConfigured ? 'success' : 'error'"
        :closable="false"
        show-icon
        :title="
          masterConfig.masterKeyConfigured
            ? `服务端已配置引导密钥(${masterConfig.masterKeyHint}),来源:${masterConfig.masterKeySource}`
            : '服务端未配置引导密钥:请先在 local-keys.properties 里设置 robot.master-key 并重启服务'
        "
        class="key-hint"
      />
      <el-form label-width="120px" class="key-form">
        <el-form-item label="引导密钥" required>
          <el-input
            v-model="masterInput"
            type="password"
            show-password
            placeholder="robot.master-key(仅超管持有,存于本地密钥文件)"
          >
            <template #append>
              <el-button :icon="View" :loading="statusLoading" @click="checkMasterStatus">查看当前密钥</el-button>
            </template>
          </el-input>
        </el-form-item>
        <el-form-item v-if="masterStatus" label="有效共享钥">
          <div class="status-block">
            <el-tag :type="masterStatus.count > 0 ? 'success' : 'danger'">
              {{ masterStatus.count }} 把有效
            </el-tag>
            <div v-for="k in masterStatus.activeKeys" :key="k.id" class="status-item">
              #{{ k.id }} · {{ k.remark || '无备注' }} · 过期:{{ k.expireTime || '不过期' }}
            </div>
            <div v-if="masterStatus.count === 0" class="status-item warn">
              当前没有任何有效共享钥 —— 知识库接口只能用引导密钥本身,或现在签发一把新钥。
            </div>
          </div>
        </el-form-item>
        <el-form-item label="有效期(小时)">
          <el-input-number v-model="expireHours" :min="0" :max="8760" placeholder="0=不过期" />
          <span class="expire-tip">0 表示不过期;留空按系统默认(24h)</span>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="remark" placeholder="如:课程答辩用 / 给运营管理员" />
        </el-form-item>
      </el-form>
      <div v-if="generated" class="generated-box">
        <div class="gen-label">新密钥(请复制保存)</div>
        <el-input :model-value="generated.adminKey" readonly>
          <template #append>
            <el-button :icon="CopyDocument" @click="copyKey">复制</el-button>
          </template>
        </el-input>
        <div class="gen-meta">
          <el-tag type="warning">已自动设为当前管理密钥</el-tag>
          <el-tag type="info">过期:{{ generated.expireTime || '不过期' }}</el-tag>
        </div>
      </div>
      <template #footer>
        <el-button @click="keyDialogVisible = false">关闭</el-button>
        <el-button type="primary" :loading="genLoading" @click="generateKey">生成新密钥(旧钥作废)</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Box,
  Collection,
  CopyDocument,
  Delete,
  DocumentAdd,
  Key,
  Lock,
  MagicStick,
  Refresh,
  RefreshRight,
  View
} from '@element-plus/icons-vue'
import {
  robotKnowledgeList,
  robotKnowledgeStats,
  robotKnowledgeDelete,
  robotKnowledgeManual,
  robotKnowledgeSeed,
  robotKnowledgeSyncProduct,
  robotKnowledgeReindex,
  robotAdminKeyGenerate,
  robotAdminKeyStatus,
  robotAdminKeyConfig,
  getAdminKey,
  setAdminKey,
  getMasterKey,
  setMasterKey
} from '@/api/robot'

const docs = ref([])
const loading = ref(false)
const total = ref(0)

// 密钥状态。注意不能用 computed 直接读 localStorage:它不响应式,setAdminKey 之后
// computed 不会重算,页面会一直显示"未设置密钥"、删除按钮一直灰着。必须用 ref 手动同步。
const adminKey = ref(getAdminKey())
const hasKey = computed(() => !!adminKey.value)
const keyState = ref('unknown') // unknown | checking | ok | bad
const keyError = ref('')

function markKeyOk() {
  keyState.value = 'ok'
  keyError.value = ''
}

function markKeyBad(e) {
  keyState.value = 'bad'
  keyError.value = e?.message || '管理密钥校验失败'
}

function showKeyError() {
  if (keyError.value) ElMessage.error(keyError.value)
}

const keyInput = ref('')
const saveKey = async () => {
  const v = keyInput.value.trim()
  if (!v) return ElMessage.warning('请输入管理密钥')
  setAdminKey(v)
  adminKey.value = v
  keyInput.value = ''
  keyError.value = ''
  keyState.value = 'checking'
  await Promise.all([loadDocs(), loadStats()])
  if (keyState.value === 'ok') ElMessage.success('管理密钥已保存,校验通过')
}

const sourceTag = (s) =>
  ({
    manual: { type: 'primary', text: '手工' },
    seed: { type: 'success', text: '预置FAQ' },
    product: { type: 'warning', text: '商品' }
  })[s] || { type: 'info', text: s || '-' }

const statTags = ref([])
async function loadStats() {
  if (!hasKey.value) return
  try {
    const res = await robotKnowledgeStats()
    const bySource = res.data?.docsBySource || []
    statTags.value = bySource.map((s) => ({
      label: { manual: '手工', seed: '预置FAQ', product: '商品' }[s.st] || s.st,
      n: s.n,
      chunks: s.chunks,
      type: s.st === 'manual' ? 'primary' : s.st === 'product' ? 'warning' : 'success'
    }))
    markKeyOk()
  } catch (e) {
    markKeyBad(e)
    ElMessage.error(e.message || '获取统计失败(检查密钥/服务)')
  }
}

async function loadDocs() {
  if (!hasKey.value) {
    docs.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const res = await robotKnowledgeList()
    docs.value = res.data || []
    total.value = docs.value.length
    markKeyOk()
  } catch (e) {
    markKeyBad(e)
    ElMessage.error(e.message || '加载失败(检查密钥/服务)')
    docs.value = []
  } finally {
    loading.value = false
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`确认删除「${row.title}」?将同时清除向量,删除后不可再答。`, '提示', {
    type: 'warning'
  })
  try {
    await robotKnowledgeDelete(row.id)
    ElMessage.success('已删除')
    loadDocs()
    loadStats()
  } catch (e) {
    markKeyBad(e)
    ElMessage.error(e.message || '删除失败')
  }
}

// 手工录入
const dialogVisible = ref(false)
const saving = ref(false)
const manualForm = ref({ title: '', content: '' })
async function handleManual() {
  const { title, content } = manualForm.value
  if (!title.trim() || !content.trim()) return ElMessage.warning('标题与内容不能为空')
  saving.value = true
  try {
    const res = await robotKnowledgeManual(title.trim(), content.trim())
    ElMessage.success(`已录入(docId=${res.data?.docId}),立即可检索`)
    dialogVisible.value = false
    manualForm.value = { title: '', content: '' }
    loadDocs()
    loadStats()
  } catch (e) {
    ElMessage.error(e.message || '录入失败')
  } finally {
    saving.value = false
  }
}

async function syncProduct() {
  try {
    const res = await robotKnowledgeSyncProduct()
    ElMessage.success(`商品知识已同步 ${res.data?.synced ?? ''} 条`)
    loadDocs()
    loadStats()
  } catch (e) {
    ElMessage.error(e.message || '同步失败')
  }
}

async function seedFaq() {
  try {
    const res = await robotKnowledgeSeed()
    ElMessage.success(`FAQ 种子已载入 ${res.data?.seeded ?? ''} 篇`)
    loadDocs()
    loadStats()
  } catch (e) {
    markKeyBad(e)
    ElMessage.error(e.message || '载入失败')
  }
}

/**
 * 重建向量索引:向量库被清空(容器重建丢卷)或换了实例时,一键从 MySQL 原文把索引长回来。
 * 这是"文档都在、检索却 0 命中"这类静默故障的兜底开关。
 */
async function reindex() {
  try {
    const res = await robotKnowledgeReindex()
    ElMessage.success(
      `向量已重建:${res.data?.reindexed ?? 0} 篇(库内文档共 ${res.data?.docsInDb ?? 0} 篇),现在可以正常检索了`
    )
    loadStats()
  } catch (e) {
    markKeyBad(e)
    ElMessage.error(e.message || '重建失败')
  }
}

// 密钥管理
const keyDialogVisible = ref(false)
const masterInput = ref('')
const expireHours = ref(24)
const remark = ref('')
const generated = ref(null)
const genLoading = ref(false)
const statusLoading = ref(false)
const masterConfig = ref(null)
const masterStatus = ref(null)

const openKeyDialog = async () => {
  keyDialogVisible.value = true
  generated.value = null
  masterInput.value = getMasterKey() // 记住上次填过的引导密钥,不用每次重敲
  expireHours.value = 24
  remark.value = ''
  masterStatus.value = null
  loadMasterConfig()
}

/** 引导密钥配没配、打码长什么样(免鉴权接口,不泄露明文)。 */
async function loadMasterConfig() {
  try {
    masterConfig.value = (await robotAdminKeyConfig()).data
  } catch {
    masterConfig.value = null
  }
}

/** 用当前输入的引导密钥查"现在有几把有效共享钥"。 */
async function checkMasterStatus() {
  const mk = masterInput.value.trim()
  if (!mk) return ElMessage.warning('请先输入引导密钥(X-Master-Key)')
  statusLoading.value = true
  try {
    const res = await robotAdminKeyStatus(mk)
    masterStatus.value = res.data
    setMasterKey(mk)
    ElMessage.success(`引导密钥有效,当前有效共享钥 ${res.data?.count ?? 0} 把`)
  } catch (e) {
    masterStatus.value = null
    ElMessage.error(e.message || '引导密钥校验失败')
  } finally {
    statusLoading.value = false
  }
}

async function generateKey() {
  const mk = masterInput.value.trim()
  if (!mk) return ElMessage.warning('请输入引导密钥(X-Master-Key)')
  genLoading.value = true
  generated.value = null
  try {
    const res = await robotAdminKeyGenerate(expireHours.value, remark.value.trim(), mk)
    setMasterKey(mk) // 记住引导密钥,下次打开自动带出
    const { adminKey: newKey, expireTime } = res.data
    generated.value = { adminKey: newKey, expireTime }
    setAdminKey(newKey) // 自动切换为新钥
    adminKey.value = newKey
    markKeyOk()
    ElMessage.success('新密钥已生成,旧密钥已作废,并已设为当前管理密钥')
    await checkMasterStatus()
    loadDocs()
    loadStats()
  } catch (e) {
    ElMessage.error(e.message || '生成失败(核对引导密钥)')
  } finally {
    genLoading.value = false
  }
}

async function copyKey() {
  try {
    await navigator.clipboard.writeText(generated.value.adminKey)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败,请手动选中复制')
  }
}

onMounted(() => {
  loadStats()
  loadDocs()
})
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
.stat-row {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.stat-tag {
  font-weight: normal;
}
.key-bad {
  cursor: pointer;
}
.key-error {
  margin-bottom: 14px;
}
.status-block {
  width: 100%;
}
.status-item {
  margin-top: 6px;
  font-size: 12px;
  color: #606266;
}
.status-item.warn {
  color: #e6a23c;
}
.no-key-hint {
  margin-bottom: 14px;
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
.header-title {
  font-weight: 600;
}
.key-hint {
  margin-bottom: 16px;
}
.key-form {
  margin-top: 4px;
}
.expire-tip {
  margin-left: 10px;
  color: #909399;
  font-size: 12px;
}
.generated-box {
  background: #f6ffed;
  border: 1px solid #b7eb8f;
  border-radius: 8px;
  padding: 12px;
  margin-top: 8px;
}
.gen-label {
  font-size: 13px;
  color: #389e0d;
  margin-bottom: 8px;
}
.gen-meta {
  display: flex;
  gap: 10px;
  margin-top: 10px;
}
</style>
