<template>
  <div class="notice-page">
    <h2 class="page-title">
      <el-icon><Bell /></el-icon>
      消息通知
    </h2>

    <el-tabs v-model="activeTab" class="notice-tabs">
      <el-tab-pane name="system">
        <template #label>
          <span
            ><el-icon><Notification /></el-icon> 系统通知</span
          >
        </template>
        <div class="tab-header">
          <el-button
            type="primary"
            size="small"
            :disabled="systemUnreadCount === 0"
            @click="handleMarkAllSystemAsRead"
          >
            <el-icon><Check /></el-icon> 全部已读
          </el-button>
          <span class="unread-tip" v-if="systemUnreadCount > 0"
            >还有 {{ systemUnreadCount }} 条未读</span
          >
        </div>
      </el-tab-pane>

      <el-tab-pane name="my">
        <template #label>
          <span
            ><el-icon><Message /></el-icon> 我的消息</span
          >
        </template>
        <div class="tab-header">
          <el-button
            type="primary"
            size="small"
            :disabled="myUnreadCount === 0"
            @click="handleMarkAllAsRead"
          >
            <el-icon><Check /></el-icon> 全部已读
          </el-button>
          <span class="unread-tip" v-if="myUnreadCount > 0">还有 {{ myUnreadCount }} 条未读</span>
        </div>
      </el-tab-pane>
    </el-tabs>

    <div class="notice-list" v-if="notices.length > 0">
      <transition-group name="list">
        <div
          v-for="notice in notices"
          :key="notice.id"
          class="notice-card"
          :class="{ unread: notice.isRead === 0 }"
          @click="showNoticeDetail(notice)"
        >
          <div class="notice-icon">
            <el-icon :size="24" :class="notice.noticeType === 1 ? 'system-icon' : 'user-icon'">
              <component :is="notice.noticeType === 1 ? 'Notification' : 'Message'" />
            </el-icon>
          </div>
          <div class="notice-content">
            <div class="notice-header">
              <span class="notice-title">{{ notice.title }}</span>
              <el-tag v-if="notice.isRead === 0" type="danger" size="small" effect="dark"
                >未读</el-tag
              >
              <el-tag v-else type="success" size="small">已读</el-tag>
            </div>
            <p class="notice-text">{{ notice.content }}</p>
            <div class="notice-footer">
              <span class="notice-time">
                <el-icon><Clock /></el-icon>
                {{ notice.createTime }}
              </span>
            </div>
          </div>
        </div>
      </transition-group>
    </div>

    <el-empty v-else description="暂无消息">
      <el-button type="primary" @click="fetchNotices">刷新</el-button>
    </el-empty>

    <div v-if="noticeTotal > 0" class="notice-pagination">
      <el-pagination
        :current-page="noticePage"
        background
        layout="total, prev, pager, next, sizes"
        :total="noticeTotal"
        :page-size="noticePageSize"
        :page-sizes="[10, 20, 50]"
        @current-change="onNoticePageChange"
        @size-change="onNoticeSizeChange"
      />
    </div>

    <el-dialog v-model="dialogVisible" :title="currentNotice.title" width="500px">
      <div class="notice-detail">
        <p class="detail-content">{{ currentNotice.content }}</p>
        <div class="detail-time">
          <el-icon><Clock /></el-icon>
          {{ currentNotice.createTime }}
        </div>
      </div>
      <template #footer>
        <el-button type="primary" @click="closeDialog">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, watch, onMounted } from 'vue'
import {
  getSystemNotices,
  getMyNotices,
  markAsRead,
  markAllAsRead,
  markAllSystemAsRead,
  getUnreadCount,
  getSystemUnreadCount,
} from '@/api/notice'
import { useUserStore } from '@/stores/user'
import { ElMessage } from 'element-plus'
import { Bell, Notification, Message, Clock, Check } from '@element-plus/icons-vue'

const userStore = useUserStore()
const activeTab = ref('system')
const notices = ref([])
const dialogVisible = ref(false)
const currentNotice = ref({})
const systemUnreadCount = ref(0)
const myUnreadCount = ref(0)
const noticeTotal = ref(0)
const noticePage = ref(1)
const noticePageSize = ref(10)

// 获取消息列表（分页）
const fetchNotices = async () => {
  try {
    const params = { page: noticePage.value, size: noticePageSize.value }
    if (activeTab.value === 'system') {
      const res = await getSystemNotices(params)
      const data = res.data
      notices.value = data?.records ?? data ?? []
      noticeTotal.value = data?.total ?? notices.value.length
    } else {
      const res = await getMyNotices(params)
      const data = res.data
      notices.value = data?.records ?? data ?? []
      noticeTotal.value = data?.total ?? notices.value.length
    }
  } catch (e) {
    console.error('获取通知失败', e)
    notices.value = []
    noticeTotal.value = 0
  }
}

// ✅ 修复：查看详情 + 标记已读
const showNoticeDetail = async (notice) => {
  currentNotice.value = notice
  dialogVisible.value = true

  if (notice.isRead === 0) {
    try {
      await markAsRead(notice.id)
      notice.isRead = 1
      fetchUnreadCount() // 实时刷新数量
    } catch (e) {
      console.error('标记已读失败', e)
    }
  }
}

const closeDialog = () => {
  dialogVisible.value = false
}

// ✅ 修复：获取未读数量（真实 100% 准确）
const fetchUnreadCount = async () => {
  try {
    const sysRes = await getSystemUnreadCount()
    systemUnreadCount.value = Number(sysRes.data) || 0
  } catch (e) {
    systemUnreadCount.value = 0
  }
  try {
    const res = await getUnreadCount()
    myUnreadCount.value = res.data || 0
  } catch (e) {
    myUnreadCount.value = 0
  } finally {
    // 通知顶栏铃铛刷新（与消息页本地统计无关，Layout 会重新请求接口）
    window.dispatchEvent(new Event('unreadCountUpdate'))
  }
}

// ✅ 修复：全部标为已读
const handleMarkAllAsRead = async () => {
  try {
    await markAllAsRead()
    ElMessage.success('全部已读')
    noticePage.value = 1
    await fetchNotices()
    fetchUnreadCount()
  } catch (e) {
    ElMessage.error('失败')
  }
}

const handleMarkAllSystemAsRead = async () => {
  try {
    await markAllSystemAsRead()
    ElMessage.success('全部已读')
    noticePage.value = 1
    await fetchNotices()
    fetchUnreadCount()
  } catch (e) {
    ElMessage.error('失败')
  }
}

const onNoticePageChange = (p) => {
  noticePage.value = p
  fetchNotices()
}

const onNoticeSizeChange = (s) => {
  noticePageSize.value = s
  noticePage.value = 1
  fetchNotices()
}

watch(activeTab, () => {
  noticePage.value = 1
  fetchNotices()
  fetchUnreadCount()
})

onMounted(() => {
  fetchNotices()
  fetchUnreadCount()
})
</script>

<style scoped>
.notice-page {
  background: white;
  border-radius: 16px;
  padding: 24px;
  min-height: 500px;
}
.page-title {
  font-size: 22px;
  color: #303133;
  margin-bottom: 20px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.page-title .el-icon {
  color: #409eff;
}
.notice-tabs {
  margin-bottom: 20px;
}
.tab-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.unread-tip {
  color: #909399;
  font-size: 13px;
}
.notice-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.notice-card {
  display: flex;
  gap: 16px;
  padding: 20px;
  border-radius: 12px;
  background: #f8f9fa;
  transition: all 0.3s;
  border: 2px solid transparent;
  cursor: pointer;
}
.notice-card:hover {
  background: #f0f2f5;
  transform: translateX(4px);
}
.notice-card.unread {
  background: linear-gradient(135deg, #f0f7ff 0%, #e8f4ff 100%);
  border-color: #409eff;
}
.notice-icon {
  flex-shrink: 0;
  width: 48px;
  height: 48px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: white;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.05);
}
.system-icon {
  color: #409eff;
}
.user-icon {
  color: #67c23a;
}
.notice-content {
  flex: 1;
  min-width: 0;
}
.notice-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.notice-title {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}
.notice-text {
  color: #606266;
  font-size: 14px;
  line-height: 1.6;
  margin-bottom: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.notice-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.notice-time {
  font-size: 12px;
  color: #909399;
  display: flex;
  align-items: center;
  gap: 4px;
}
.notice-detail .detail-content {
  font-size: 15px;
  color: #606266;
  line-height: 1.8;
  margin-bottom: 20px;
}
.notice-detail .detail-time {
  font-size: 13px;
  color: #909399;
  display: flex;
  align-items: center;
  gap: 4px;
}
.list-enter-active,
.list-leave-active {
  transition: all 0.3s ease;
}
.list-enter-from,
.list-leave-to {
  opacity: 0;
  transform: translateX(-30px);
}

.notice-pagination {
  margin-top: 24px;
  display: flex;
  justify-content: center;
}
</style>
