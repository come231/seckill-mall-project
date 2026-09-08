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
      </div>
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
      <el-form label-width="120px" class="key-form">
        <el-form-item label="引导密钥" required>
          <el-input
            v-model="masterInput"
            type="password"
            show-password
            placeholder="robot.master-key(仅超管持有,存于本地密钥文件)"
          />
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
  Refresh
} from '@element-plus/icons-vue'
import {
  robotKnowledgeList,
  robotKnowledgeStats,
  robotKnowledgeDelete,
  robotKnowledgeManual,
  robotKnowledgeSeed,
  robotKnowledgeSyncProduct,
  robotAdminKeyGenerate,
  robotAdminKeyStatus,
  getAdminKey,
  setAdminKey
} from '@/api/robot'

const docs = ref([])
const loading = ref(false)
const total = ref(0)
const hasKey = computed(() => !!getAdminKey())

const keyInput = ref('')
const saveKey = () => {
  if (!keyInput.value.trim()) return ElMessage.warning('请输入管理密钥')
  setAdminKey(keyInput.value.trim())
  keyInput.value = ''
  ElMessage.success('管理密钥已保存')
  loadDocs()
  loadStats()
}

const sourceTag = (s) =>
  ({
    manual: { type: 'primary', text: '手工' },
    seed: { type: 'success', text: '预置FAQ' },
    product: { type: 'warning', text: '商品' }
  })[s] || { type: 'info', text: s || '-' }

const statTags = ref([])
async function loadStats() {
  if (!getAdminKey()) return
  try {
    const res = await robotKnowledgeStats()
    const bySource = res.data?.docsBySource || []
    statTags.value = bySource.map((s) => ({
      label: { manual: '手工', seed: '预置FAQ', product: '商品' }[s.st] || s.st,
      n: s.n,
      chunks: s.chunks,
      type: s.st === 'manual' ? 'primary' : s.st === 'product' ? 'warning' : 'success'
    }))
  } catch (e) {
    ElMessage.error(e.message || '获取统计失败(检查密钥/服务)')
  }
}

async function loadDocs() {
  if (!getAdminKey()) {
    docs.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const res = await robotKnowledgeList()
    docs.value = res.data || []
    total.value = docs.value.length
  } catch (e) {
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
    ElMessage.error(e.message || '载入失败')
  }
}

// 密钥管理
const keyDialogVisible = ref(false)
const masterInput = ref('')
const expireHours = ref(24)
const remark = ref('')
const generated = ref(null)
const genLoading = ref(false)

const openKeyDialog = async () => {
  keyDialogVisible.value = true
  generated.value = null
  masterInput.value = ''
  expireHours.value = 24
  remark.value = ''
}

async function generateKey() {
  if (!masterInput.value.trim()) return ElMessage.warning('请输入引导密钥(X-Master-Key)')
  genLoading.value = true
  generated.value = null
  try {
    const res = await robotAdminKeyGenerate(expireHours.value, remark.value.trim())
    const { adminKey, expireTime } = res.data
    generated.value = { adminKey, expireTime }
    setAdminKey(adminKey) // 自动切换为新钥
    ElMessage.success('新密钥已生成,旧密钥已作废')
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
