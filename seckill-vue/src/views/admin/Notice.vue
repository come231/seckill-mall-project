<template>
  <div class="admin-notice">
    <el-card class="notice-card">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <el-icon class="header-icon"><Bell /></el-icon>
            <span class="header-title">通知管理</span>
            <el-tag type="info" size="small">共 {{ total }} 条</el-tag>
          </div>
          <div class="header-right">
            <el-button type="primary" :icon="Refresh" @click="fetchNotices">刷新</el-button>
            <el-button type="success" :icon="Plus" @click="handleAdd">发布公告</el-button>
          </div>
        </div>
      </template>

      <el-table :data="notices" v-loading="loading" stripe class="notice-table">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="title" label="标题" min-width="180">
          <template #default="{ row }">
            <span class="notice-title">{{ row.title }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="content" label="内容" show-overflow-tooltip min-width="250" />
        <el-table-column prop="noticeType" label="类型" width="120">
          <template #default="{ row }">
            <el-tag :type="row.noticeType === 1 ? 'primary' : 'success'" effect="dark">
              {{ row.noticeType === 1 ? '系统公告' : '个人消息' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="发布时间" min-width="180" />
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button type="danger" size="small" text @click="handleDelete(row)">
              <el-icon><Delete /></el-icon> 删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-container">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="pageSize"
          @current-change="handlePageChange"
        />
      </div>
    </el-card>

    <el-dialog v-model="dialogVisible" title="发布公告" width="500px" class="notice-dialog">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" placeholder="请输入公告标题" />
        </el-form-item>
        <el-form-item label="类型" prop="noticeType">
          <el-radio-group v-model="form.noticeType">
            <el-radio :value="1">系统公告</el-radio>
            <el-radio :value="2">个人消息</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.noticeType === 2" label="用户ID">
          <el-input v-model="form.userId" placeholder="请输入用户ID" />
        </el-form-item>
        <el-form-item label="内容" prop="content">
          <el-input v-model="form.content" type="textarea" :rows="4" placeholder="请输入公告内容" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">发布</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { getAdminNoticeList, sendNotice, deleteNotice } from '@/api/notice'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Bell, Refresh, Plus, Delete } from '@element-plus/icons-vue'

const notices = ref([])
const loading = ref(false)
const total = ref(0)
const pageSize = ref(10)
const currentPage = ref(1)
const dialogVisible = ref(false)
const submitLoading = ref(false)
const formRef = ref()

const form = reactive({
  title: '',
  content: '',
  noticeType: 1,
  userId: null,
})

const rules = {
  title: [{ required: true, message: '请输入标题', trigger: 'blur' }],
  content: [{ required: true, message: '请输入内容', trigger: 'blur' }],
  noticeType: [{ required: true, message: '请选择类型', trigger: 'change' }],
}

const fetchNotices = async () => {
  loading.value = true
  try {
    const res = await getAdminNoticeList({ page: currentPage.value, size: pageSize.value })
    notices.value = res.data.records || res.data
    total.value = res.data.total || notices.value.length
  } catch (e) {
    console.error('获取通知列表失败', e)
  } finally {
    loading.value = false
  }
}

const handleAdd = () => {
  Object.assign(form, { title: '', content: '', noticeType: 1, userId: null })
  dialogVisible.value = true
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm('确认删除该通知？', '提示', { type: 'warning' })
    await deleteNotice(row.id)
    ElMessage.success('删除成功')
    fetchNotices()
  } catch (e) {
    if (e !== 'cancel') console.error('删除失败', e)
  }
}

const handleSubmit = async () => {
  await formRef.value.validate()
  submitLoading.value = true
  try {
    await sendNotice(form)
    ElMessage.success('发布成功')
    dialogVisible.value = false
    fetchNotices()
  } catch (e) {
    console.error('发布失败', e)
  } finally {
    submitLoading.value = false
  }
}

const handlePageChange = (page) => {
  currentPage.value = page
  fetchNotices()
}

onMounted(fetchNotices)
</script>

<style scoped>
.admin-notice {
  padding: 0;
  min-height: 100%;
}

.notice-card {
  border-radius: 12px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.header-icon {
  font-size: 20px;
  color: #e6a23c;
}

.header-title {
  font-size: 18px;
  font-weight: 600;
  color: #303133;
}

.header-right {
  display: flex;
  gap: 10px;
}

.notice-table {
  margin: 0 -20px;
}

.notice-title {
  font-weight: 500;
  color: #303133;
}

.pagination-container {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}
</style>
