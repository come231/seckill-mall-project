<template>
  <div class="admin-order">
    <el-card class="order-card">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <h3>订单管理</h3>
          </div>
          <div class="header-right">
            <el-select
              v-model="statusFilter"
              placeholder="订单状态"
              clearable
              @change="fetchOrders"
              style="width: 150px"
            >
              <el-option label="全部" :value="null" />
              <el-option label="待支付" :value="0" />
              <el-option label="已支付" :value="1" />
              <el-option label="已取消" :value="2" />
              <el-option label="已完成" :value="3" />
            </el-select>
            <el-button type="primary" :icon="Refresh" @click="fetchOrders">刷新</el-button>
          </div>
        </div>
      </template>
      <el-table :data="orders" v-loading="loading" stripe class="order-table">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="orderNo" label="订单号" min-width="180">
          <template #default="{ row }">
            <span class="order-no">{{ row.orderNo }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="userId" label="用户ID" width="100" />
        <el-table-column label="商品摘要" min-width="200">
          <template #default="{ row }">
            <span class="summary">{{ orderSummary(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="件数" width="72">
          <template #default="{ row }">
            {{ orderQty(row) }}
          </template>
        </el-table-column>
        <el-table-column prop="totalAmount" label="金额" width="120">
          <template #default="{ row }">
            <span class="amount">¥{{ row.totalAmount }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">{{ getStatusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" size="small" text @click="handleDetail(row)">
              <el-icon><Document /></el-icon> 详情
            </el-button>
            <el-button
              v-if="row.status === 1"
              type="success"
              size="small"
              text
              @click="handleDeliver(row)"
            >
              <el-icon><Van /></el-icon> 发货
            </el-button>
            <el-button
              v-if="row.status === 0"
              type="danger"
              size="small"
              text
              @click="handleCancel(row)"
            >
              <el-icon><Close /></el-icon> 取消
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

    <!-- 订单详情弹窗 -->
    <el-dialog v-model="detailVisible" title="订单详情" width="500px" class="order-detail-dialog">
      <div class="detail-content" v-if="currentOrder">
        <div class="detail-section">
          <h4>订单信息</h4>
          <div class="detail-row">
            <span class="label">订单ID：</span>
            <span class="value">{{ currentOrder.id }}</span>
          </div>
          <div class="detail-row">
            <span class="label">订单编号：</span>
            <span class="value">{{ currentOrder.orderNo }}</span>
          </div>
          <div class="detail-row">
            <span class="label">订单状态：</span>
            <el-tag :type="getStatusType(currentOrder.status)" size="small">
              {{ getStatusText(currentOrder.status) }}
            </el-tag>
          </div>
          <div class="detail-row">
            <span class="label">创建时间：</span>
            <span class="value">{{ currentOrder.createTime || '-' }}</span>
          </div>
          <div class="detail-row" v-if="currentOrder.payTime">
            <span class="label">支付时间：</span>
            <span class="value">{{ currentOrder.payTime }}</span>
          </div>
        </div>
        <div class="detail-section">
          <h4>用户与明细</h4>
          <div class="detail-row">
            <span class="label">用户ID：</span>
            <span class="value">{{ currentOrder.userId }}</span>
          </div>
          <div v-for="line in currentOrder.items || []" :key="line.id" class="detail-line-admin">
            <div class="detail-row">
              <span class="label">{{ line.productName }}</span>
              <span class="value">¥{{ line.productPrice }} × {{ line.buyNum }}</span>
            </div>
          </div>
        </div>
        <div class="detail-section total-section">
          <div class="detail-row">
            <span class="label">订单金额：</span>
            <span class="value price">¥{{ currentOrder.totalAmount }}</span>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button
          v-if="currentOrder && currentOrder.status === 1"
          type="primary"
          @click="handleDeliver(currentOrder)"
        >
          <el-icon><Van /></el-icon> 发货
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { getAdminOrderList, deliverOrder, cancelOrder } from '@/api/order'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Document, Van, Close } from '@element-plus/icons-vue'

const orders = ref([])
const loading = ref(false)
const total = ref(0)
const pageSize = ref(10)
const currentPage = ref(1)
const statusFilter = ref(null)
const detailVisible = ref(false)
const currentOrder = ref(null)

const statusMap = {
  '-1': { text: '处理中', type: 'info' },
  0: { text: '待支付', type: 'warning' },
  1: { text: '已支付', type: 'success' },
  2: { text: '已取消', type: 'info' },
  3: { text: '已完成', type: 'success' },
}

const getStatusText = (status) => statusMap[status]?.text || '未知'
const getStatusType = (status) => statusMap[status]?.type || 'info'

const orderItemsOf = (row) => row.items || []

const orderSummary = (row) => {
  const items = orderItemsOf(row)
  if (!items.length) return '—'
  if (items.length === 1) return items[0].productName
  return `${items[0].productName} 等${items.length}种`
}

const orderQty = (row) => orderItemsOf(row).reduce((s, i) => s + (i.buyNum || 0), 0)

const fetchOrders = async () => {
  loading.value = true
  try {
    const params = { page: currentPage.value, size: pageSize.value }
    if (statusFilter.value !== null) params.status = statusFilter.value
    const res = await getAdminOrderList(params)
    orders.value = res.data.records || res.data
    total.value = res.data.total || orders.value.length
  } catch (e) {
    console.error('获取订单列表失败', e)
  } finally {
    loading.value = false
  }
}

const handleDetail = (row) => {
  currentOrder.value = row
  detailVisible.value = true
}

const handleDeliver = async (row) => {
  try {
    await ElMessageBox.confirm('确认发货？', '提示', { type: 'info' })
    await deliverOrder(row.id)
    ElMessage.success('发货成功')
    detailVisible.value = false
    fetchOrders()
  } catch (e) {
    if (e !== 'cancel') console.error('发货失败', e)
  }
}

const handleCancel = async (row) => {
  try {
    await ElMessageBox.confirm('确认取消该订单？', '提示', { type: 'warning' })
    await cancelOrder(row.id)
    ElMessage.success('取消成功')
    fetchOrders()
  } catch (e) {
    if (e !== 'cancel') console.error('取消失败', e)
  }
}

const handlePageChange = (page) => {
  currentPage.value = page
  fetchOrders()
}

onMounted(fetchOrders)
</script>

<style scoped>
.admin-order {
  padding: 0;
  min-height: 100%;
}

.order-card {
  border-radius: 12px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.card-header h3 {
  margin: 0;
  font-size: 18px;
  color: #303133;
}

.header-left {
  display: flex;
  align-items: center;
}

.header-right {
  display: flex;
  gap: 12px;
}

.order-table {
  margin: 0 -20px;
}

.order-no {
  font-family: 'Monaco', 'Menlo', monospace;
  font-size: 12px;
  color: #606266;
}

.amount {
  color: #f56c6c;
  font-weight: bold;
}

.pagination-container {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

/* 详情弹窗样式 */
.detail-content {
  padding: 10px 0;
}

.detail-section {
  margin-bottom: 24px;
  padding-bottom: 16px;
  border-bottom: 1px dashed #ebeef5;
}

.detail-section:last-child {
  border-bottom: none;
  margin-bottom: 0;
}

.detail-section h4 {
  margin: 0 0 16px 0;
  color: #303133;
  font-size: 16px;
  font-weight: 600;
}

.detail-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.detail-row:last-child {
  margin-bottom: 0;
}

.detail-row .label {
  color: #909399;
  font-size: 14px;
}

.detail-row .value {
  color: #303133;
  font-size: 14px;
}

.detail-row .value.price {
  font-size: 20px;
  font-weight: bold;
  color: #f56c6c;
}

.total-section {
  background: #fdf6ec;
  padding: 16px;
  border-radius: 8px;
  border: none;
}

.summary {
  color: #606266;
  font-size: 13px;
}

.detail-line-admin {
  margin-top: 8px;
}
</style>
