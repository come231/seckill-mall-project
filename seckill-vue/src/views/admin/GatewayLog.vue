<template>
  <div class="admin-gateway-log">
    <el-card class="log-card">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <h3>网关访问日志</h3>
            <span class="sub">数据由网关写入表 gateway_log，可按条件筛选</span>
          </div>
          <div class="header-actions">
            <el-button type="primary" :icon="Refresh" @click="fetchLogs">刷新</el-button>
          </div>
        </div>
      </template>

      <el-form :inline="true" class="filter-form" @submit.prevent="handleSearch">
        <el-form-item label="路径">
          <el-input v-model="filters.requestPath" placeholder="模糊匹配" clearable style="width: 200px" />
        </el-form-item>
        <el-form-item label="方法">
          <el-select v-model="filters.requestMethod" placeholder="全部" clearable style="width: 110px">
            <el-option label="GET" value="GET" />
            <el-option label="POST" value="POST" />
            <el-option label="PUT" value="PUT" />
            <el-option label="DELETE" value="DELETE" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态码">
          <el-input-number
            v-model="filters.status"
            :min="0"
            :max="999"
            controls-position="right"
            placeholder="如 200"
            style="width: 130px"
          />
        </el-form-item>
        <el-form-item label="用户ID">
          <el-input-number v-model="filters.userId" :min="0" controls-position="right" style="width: 140px" />
        </el-form-item>
        <el-form-item label="IP">
          <el-input v-model="filters.ip" placeholder="模糊匹配" clearable style="width: 150px" />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="filters.messageKeyword" placeholder="消息关键字" clearable style="width: 160px" />
        </el-form-item>
        <el-form-item label="时间">
          <el-date-picker
            v-model="timeRange"
            type="datetimerange"
            range-separator="至"
            start-placeholder="开始"
            end-placeholder="结束"
            value-format="YYYY-MM-DD HH:mm:ss"
            style="width: 360px"
            clearable
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="rows" v-loading="loading" stripe class="log-table">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="createTime" label="时间" width="170" />
        <el-table-column prop="requestPath" label="路径" min-width="200" show-overflow-tooltip />
        <el-table-column prop="requestMethod" label="方法" width="88" />
        <el-table-column prop="ip" label="IP" width="140" show-overflow-tooltip />
        <el-table-column prop="userId" label="用户ID" width="96">
          <template #default="{ row }">
            {{ row.userId != null && row.userId !== 0 ? row.userId : '—' }}
          </template>
        </el-table-column>
        <el-table-column prop="costTime" label="耗时(ms)" width="100" />
        <el-table-column prop="status" label="状态" width="88">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="160" show-overflow-tooltip />
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button type="danger" size="small" text @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-container">
        <el-pagination
          background
          layout="total, prev, pager, next, sizes"
          :total="total"
          v-model:page-size="pageSize"
          v-model:current-page="currentPage"
          :page-sizes="[10, 20, 50]"
          @current-change="fetchLogs"
          @size-change="onSizeChange"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { getGatewayLogPage, deleteGatewayLog } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'

const rows = ref([])
const loading = ref(false)
const total = ref(0)
const pageSize = ref(10)
const currentPage = ref(1)
const timeRange = ref(null)

const filters = reactive({
  requestPath: '',
  requestMethod: '',
  status: undefined,
  userId: undefined,
  ip: '',
  messageKeyword: '',
})

const statusTagType = (status) => {
  if (status >= 200 && status < 300) return 'success'
  if (status === 401) return 'warning'
  if (status >= 400) return 'danger'
  return 'info'
}

const buildParams = () => {
  const params = {
    page: currentPage.value,
    size: pageSize.value,
  }
  if (filters.requestPath) params.requestPath = filters.requestPath
  if (filters.requestMethod) params.requestMethod = filters.requestMethod
  if (filters.status !== undefined && filters.status !== null) params.status = filters.status
  if (filters.userId !== undefined && filters.userId !== null) params.userId = filters.userId
  if (filters.ip) params.ip = filters.ip
  if (filters.messageKeyword) params.messageKeyword = filters.messageKeyword
  if (timeRange.value && timeRange.value.length === 2) {
    params.beginTime = timeRange.value[0]
    params.endTime = timeRange.value[1]
  }
  return params
}

const fetchLogs = async () => {
  loading.value = true
  try {
    const res = await getGatewayLogPage(buildParams())
    const data = res.data
    rows.value = data?.records ?? []
    total.value = data?.total ?? 0
  } catch (e) {
    console.error('加载网关日志失败', e)
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  currentPage.value = 1
  fetchLogs()
}

const handleReset = () => {
  filters.requestPath = ''
  filters.requestMethod = ''
  filters.status = undefined
  filters.userId = undefined
  filters.ip = ''
  filters.messageKeyword = ''
  timeRange.value = null
  currentPage.value = 1
  fetchLogs()
}

const onSizeChange = () => {
  currentPage.value = 1
  fetchLogs()
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm('确认删除该条日志？', '提示', { type: 'warning' })
    await deleteGatewayLog(row.id)
    ElMessage.success('已删除')
    fetchLogs()
  } catch (e) {
    if (e !== 'cancel') console.error('删除失败', e)
  }
}

onMounted(() => {
  fetchLogs()
})
</script>

<style scoped>
.admin-gateway-log {
  padding: 0;
}

.log-card {
  border-radius: 12px;
  border: none;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.06);
}

.card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.header-left h3 {
  margin: 0 0 6px;
  font-size: 18px;
  font-weight: 600;
  color: #303133;
}

.sub {
  font-size: 13px;
  color: #909399;
}

.filter-form {
  margin-bottom: 16px;
}

.log-table {
  width: 100%;
}

.pagination-container {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
