<template>
  <div class="admin-operation-log">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span class="title">操作日志</span>
          <span class="sub">记录用户和管理员的所有操作，数据写入表 sys_operation_log</span>
        </div>
      </template>

      <!-- 筛选栏 -->
      <el-form :inline="true" :model="filters" size="default" class="filter-form">
        <el-form-item label="模块">
          <el-select v-model="filters.module" placeholder="全部" clearable style="width:120px">
            <el-option v-for="m in MODULES" :key="m" :label="m" :value="m" />
          </el-select>
        </el-form-item>
        <el-form-item label="操作">
          <el-select v-model="filters.action" placeholder="全部" clearable style="width:110px">
            <el-option v-for="a in ACTIONS" :key="a" :label="a" :value="a" />
          </el-select>
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="filters.role" placeholder="全部" clearable style="width:100px">
            <el-option label="管理员" value="admin" />
            <el-option label="用户" value="user" />
            <el-option label="匿名" value="anonymous" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filters.status" placeholder="全部" clearable style="width:90px">
            <el-option label="成功" :value="1" />
            <el-option label="失败" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="filters.keyword"
            placeholder="用户/描述/路径"
            clearable
            style="width:180px"
            @keydown.enter="search"
          />
        </el-form-item>
        <el-form-item label="时间">
          <el-date-picker
            v-model="dateRange"
            type="datetimerange"
            range-separator="~"
            start-placeholder="开始"
            end-placeholder="结束"
            value-format="YYYY-MM-DD HH:mm:ss"
            style="width:340px"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="search">查询</el-button>
          <el-button :icon="RefreshLeft" @click="reset">重置</el-button>
        </el-form-item>
      </el-form>

      <!-- 表格 -->
      <el-table :data="list" v-loading="loading" stripe class="log-table">
        <el-table-column prop="id" label="ID" width="72" />
        <el-table-column label="角色" width="72">
          <template #default="{ row }">
            <el-tag :type="roleTag(row.role)" size="small" effect="dark">
              {{ roleLabel(row.role) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="username" label="用户" width="100" show-overflow-tooltip />
        <el-table-column label="模块" width="72">
          <template #default="{ row }">
            <el-tag size="small">{{ row.module }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="72">
          <template #default="{ row }">
            <span :style="{ color: actionColor(row.action), fontWeight: 600 }">
              {{ row.action }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="描述" min-width="180" show-overflow-tooltip />
        <el-table-column label="结果" width="64" align="center">
          <template #default="{ row }">
            <el-icon v-if="row.status === 1" style="color:#67c23a"><CircleCheck /></el-icon>
            <el-tooltip v-else :content="row.errorMsg" placement="top">
              <el-icon style="color:#f56c6c; cursor: pointer"><CircleClose /></el-icon>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column prop="ip" label="IP" width="130" />
        <el-table-column prop="costMs" label="耗时" width="72" align="right">
          <template #default="{ row }">
            <span v-if="row.costMs != null">{{ row.costMs }}ms</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="时间" width="160" />
        <el-table-column label="操作" width="64" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="danger" size="small" text @click="handleDelete(row)">
              <el-icon><Delete /></el-icon>
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 详情弹窗 -->
      <el-dialog v-model="detailVisible" title="操作详情" width="560px">
        <el-descriptions :column="2" border v-if="currentRow">
          <el-descriptions-item label="用户">{{ currentRow.username || '-' }}</el-descriptions-item>
          <el-descriptions-item label="角色">{{ roleLabel(currentRow.role) }}</el-descriptions-item>
          <el-descriptions-item label="模块">{{ currentRow.module }}</el-descriptions-item>
          <el-descriptions-item label="操作">{{ currentRow.action }}</el-descriptions-item>
          <el-descriptions-item label="描述" :span="2">{{ currentRow.description || '-' }}</el-descriptions-item>
          <el-descriptions-item label="请求路径" :span="2">{{ currentRow.requestUri }}</el-descriptions-item>
          <el-descriptions-item label="方法">{{ currentRow.method }}</el-descriptions-item>
          <el-descriptions-item label="IP">{{ currentRow.ip }}</el-descriptions-item>
          <el-descriptions-item label="耗时">{{ currentRow.costMs != null ? currentRow.costMs + 'ms' : '-' }}</el-descriptions-item>
          <el-descriptions-item label="结果">
            <el-tag :type="currentRow.status === 1 ? 'success' : 'danger'" size="small">
              {{ currentRow.status === 1 ? '成功' : '失败' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item v-if="currentRow.errorMsg" label="失败原因" :span="2">
            <span style="color: #f56c6c">{{ currentRow.errorMsg }}</span>
          </el-descriptions-item>
          <el-descriptions-item v-if="currentRow.params" label="请求参数" :span="2">
            <pre class="params-pre">{{ formatJson(currentRow.params) }}</pre>
          </el-descriptions-item>
        </el-descriptions>
      </el-dialog>

      <!-- 分页 -->
      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="filters.pageNum"
          v-model:page-size="filters.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="search"
          @current-change="search"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, RefreshLeft, Delete, CircleCheck, CircleClose } from '@element-plus/icons-vue'
import { getOperationLogPage, deleteOperationLog } from '@/api/admin'

const MODULES = ['商品', '订单', '库存', '用户', '通知', '登录', '注册', '系统']
const ACTIONS = ['创建', '更新', '删除', '查询', '下单', '支付', '取消', '登录', '注册', '导出']

const list = ref([])
const loading = ref(false)
const total = ref(0)
const detailVisible = ref(false)
const currentRow = ref(null)
const dateRange = ref(null)

const filters = reactive({
  pageSize: 10,
  pageNum: 1,
  module: '',
  action: '',
  role: '',
  keyword: '',
  status: null,
  beginTime: '',
  endTime: ''
})

const roleTag = (r) => ({ admin: 'warning', user: 'primary', anonymous: 'info' }[r] || 'info')
const roleLabel = (r) => ({ admin: '管理员', user: '用户', anonymous: '匿名' }[r] || r)
const actionColor = (a) => {
  if (['删除', '取消'].includes(a)) return '#f56c6c'
  if (['创建', '下单', '支付'].includes(a)) return '#67c23a'
  return '#409eff'
}

const buildParams = () => {
  const p = {
    pageSize: filters.pageSize,
    pageNum: filters.pageNum,
    module: filters.module || undefined,
    action: filters.action || undefined,
    role: filters.role || undefined,
    keyword: filters.keyword || undefined,
    status: filters.status != null ? filters.status : undefined
  }
  if (dateRange.value && dateRange.value.length === 2) {
    p.beginTime = dateRange.value[0]
    p.endTime = dateRange.value[1]
  }
  return p
}

const search = async () => {
  loading.value = true
  try {
    const res = await getOperationLogPage(buildParams())
    const data = res.data
    list.value = data.records || []
    total.value = data.total || 0
  } catch {
    ElMessage.error('查询失败')
  } finally {
    loading.value = false
  }
}

const reset = () => {
  filters.module = ''
  filters.action = ''
  filters.role = ''
  filters.keyword = ''
  filters.status = null
  filters.pageNum = 1
  dateRange.value = null
  search()
}

const showDetail = (row) => {
  currentRow.value = row
  detailVisible.value = true
}

const formatJson = (str) => {
  try { return JSON.stringify(JSON.parse(str), null, 2) } catch { return str }
}

const handleDelete = async (row) => {
  await ElMessageBox.confirm('确认删除这条日志？', '提示', { type: 'warning' })
  try {
    await deleteOperationLog(row.id)
    ElMessage.success('已删除')
    search()
  } catch {
    ElMessage.error('删除失败')
  }
}

onMounted(() => search())
</script>

<style scoped>
.card-header { display: flex; align-items: center; gap: 12px }
.card-header .title { font-weight: 600; font-size: 15px }
.card-header .sub { color: #909399; font-size: 13px }
.filter-form { margin-bottom: 8px }
.filter-form :deep(.el-form-item) { margin-bottom: 8px }
.log-table { margin-bottom: 12px }
.params-pre {
  max-height: 240px; overflow: auto; margin: 0;
  background: #f5f7fa; padding: 8px; border-radius: 4px;
  font-size: 12px; white-space: pre-wrap; word-break: break-all;
}
.pagination-wrap { display: flex; justify-content: flex-end }
</style>