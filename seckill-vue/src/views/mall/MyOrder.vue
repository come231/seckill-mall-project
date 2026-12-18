<template>
  <div class="my-order-page">
    <div class="page-header">
      <h2 class="page-title">我的订单</h2>
      <div class="order-stats">
        <div class="stat-item" @click="handleTabChange('0')">
          <span class="stat-num">{{ statusCounts[0] || 0 }}</span>
          <span class="stat-label">待支付</span>
        </div>
        <div class="stat-item" @click="handleTabChange('1')">
          <span class="stat-num">{{ statusCounts[1] || 0 }}</span>
          <span class="stat-label">待收货</span>
        </div>
        <div class="stat-item" @click="handleTabChange('3')">
          <span class="stat-num">{{ statusCounts[3] || 0 }}</span>
          <span class="stat-label">已完成</span>
        </div>
      </div>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange" class="order-tabs">
      <el-tab-pane label="全部订单" name="all" />
      <el-tab-pane label="待支付" name="0" />
      <el-tab-pane label="已支付" name="1" />
      <el-tab-pane label="已取消" name="2" />
      <el-tab-pane label="已完成" name="3" />
    </el-tabs>

    <div class="order-list" v-if="orders.length > 0">
      <div v-for="order in orders" :key="order.id" class="order-card">
        <div class="order-header">
          <div class="order-info">
            <span class="order-no">{{ order.orderNo }}</span>
            <span class="order-time">{{ formatTime(order.createTime) }}</span>
          </div>
          <el-tag :type="getStatusType(order.status)" size="small" class="status-tag">
            {{ getStatusText(order.status) }}
          </el-tag>
        </div>
        <div class="order-content">
          <div class="product-section">
            <div class="product-info">
              <div class="product-thumb-wrap">
                <img
                  v-if="orderItems(order).length"
                  :src="orderPrimaryImage(order)"
                  class="product-thumb"
                  alt=""
                  @error="(e) => onOrderImgError(e, order)"
                />
                <div v-else class="product-icon">
                  <el-icon><ShoppingBag /></el-icon>
                </div>
              </div>
              <div class="product-detail">
                <span class="product-name">{{ orderTitle(order) }}</span>
                <span class="product-price">{{ orderSubline(order) }}</span>
              </div>
            </div>
            <div class="order-total">
              <span class="total-label">实付：</span>
              <span class="total-price">¥{{ order.totalAmount }}</span>
            </div>
          </div>
        </div>
        <div class="order-footer">
          <div class="order-time-info" v-if="order.status === 0">
            <el-icon><Clock /></el-icon>
            <span class="warning-text" v-if="getRemainingTime(order) === '已超时'"
              >订单已超时，请取消后重新下单</span
            >
            <span class="warning-text" v-else>剩余支付时间：{{ getRemainingTime(order) }}</span>
          </div>
          <div class="order-actions">
            <el-button size="small" @click="handleDetail(order)">
              <el-icon><Document /></el-icon> 详情
            </el-button>
            <el-button
              v-if="order.status === 0"
              type="primary"
              size="small"
              @click="handlePay(order)"
            >
              <el-icon><Wallet /></el-icon> 立即支付
            </el-button>
            <el-button v-if="order.status === 0" size="small" @click="handleCancel(order)">
              取消订单
            </el-button>
            <el-button
              v-if="order.status === 1"
              type="success"
              size="small"
              @click="handleConfirm(order)"
            >
              <el-icon><CircleCheck /></el-icon> 确认收货
            </el-button>
          </div>
        </div>
      </div>
    </div>
    <el-empty v-else description="暂无订单">
      <el-button type="primary" @click="$router.push('/')">去购物</el-button>
    </el-empty>

    <el-pagination
      v-if="total > 0"
      class="pagination"
      background
      layout="total, prev, pager, next, sizes"
      :current-page="currentPage"
      :total="total"
      :page-size="pageSize"
      :page-sizes="[5, 10, 20]"
      @current-change="handlePageChange"
      @size-change="handlePageSizeChange"
    />

    <!-- 订单详情弹窗 -->
    <el-dialog v-model="detailVisible" title="订单详情" width="500px" class="order-detail-dialog">
      <div class="detail-content" v-if="currentOrder">
        <div class="detail-section">
          <h4>订单信息</h4>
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
            <span class="value">{{ formatTime(currentOrder.createTime) }}</span>
          </div>
          <div class="detail-row" v-if="currentOrder.payTime">
            <span class="label">支付时间：</span>
            <span class="value">{{ formatTime(currentOrder.payTime) }}</span>
          </div>
        </div>
        <div class="detail-section">
          <h4>商品明细</h4>
          <div v-for="line in orderItems(currentOrder)" :key="line.id" class="detail-line">
            <div class="line-main">
              <span class="line-name">{{ line.productName }}</span>
              <span class="line-meta">¥{{ line.productPrice }} × {{ line.buyNum }}</span>
            </div>
            <div v-if="line.seckillPrice && Number(line.seckillPrice) > 0" class="line-seckill">
              秒杀价快照 ¥{{ line.seckillPrice }}
            </div>
          </div>
          <div v-if="!orderItems(currentOrder).length" class="detail-row">
            <span class="value">暂无明细</span>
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
      </template>
    </el-dialog>

    <!-- 支付弹窗 -->
    <el-dialog v-model="payDialogVisible" title="确认支付" width="400px" class="pay-dialog">
      <div class="pay-content" v-if="payingOrder">
        <div class="pay-info">
          <div class="pay-row">
            <span class="pay-label">订单编号：</span>
            <span class="pay-value">{{ payingOrder.orderNo }}</span>
          </div>
          <div class="pay-row">
            <span class="pay-label">商品件数：</span>
            <span class="pay-value">{{ orderTotalQty(payingOrder) }} 件</span>
          </div>
          <div class="pay-row">
            <span class="pay-label">摘要：</span>
            <span class="pay-value pay-summary">{{ orderTitle(payingOrder) }}</span>
          </div>
        </div>
        <div class="pay-total">
          <span class="pay-total-label">支付金额：</span>
          <span class="pay-total-amount">¥{{ payingOrder.totalAmount }}</span>
        </div>
      </div>
      <template #footer>
        <el-button @click="cancelPay">取消</el-button>
        <el-button type="primary" @click="confirmPay">确认支付</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onUnmounted } from 'vue'
import { getMyOrders, cancelOrder, payOrder, confirmOrder, getOrderStats } from '@/api/order'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ShoppingBag, Document, Wallet, CircleCheck, Clock } from '@element-plus/icons-vue'
import { resolveProductImage, onProductImgError } from '@/utils/image'

const activeTab = ref('all')
const orders = ref([])
const total = ref(0)
const pageSize = ref(10)
const currentPage = ref(1)
const statusCounts = reactive({})
const detailVisible = ref(false)
const currentOrder = ref(null)
const payDialogVisible = ref(false)
const payingOrder = ref(null)
const currentTime = ref(Date.now())
let timer = null

// 订单超时时间（毫秒）：30分钟
const ORDER_TIMEOUT = 30 * 60 * 1000

// 后端容器与 MySQL 统一使用 Asia/Shanghai (+08:00)，返回的 LocalDateTime 不带时区后缀。
// 若浏览器不在东八区，直接 new Date(str) 会按本机时区解析导致偏移（如 UTC-7 会多出 900 分钟）。
const parseServerTime = (raw) => {
  if (!raw) return NaN
  if (typeof raw === 'number') return raw
  const str = String(raw).trim()
  // 已带 Z 或 ±HH:MM 偏移量则直接解析
  if (/[zZ]$|[+-]\d{2}:?\d{2}$/.test(str)) {
    return new Date(str).getTime()
  }
  return new Date(str.replace(' ', 'T') + '+08:00').getTime()
}

// 计算剩余支付时间
const getRemainingTime = (order) => {
  if (order.status !== 0) return null
  if (!order.createTime) return null

  const createTime = parseServerTime(order.createTime)
  if (Number.isNaN(createTime)) return null
  const expireTime = createTime + ORDER_TIMEOUT
  const remaining = expireTime - currentTime.value

  if (remaining <= 0) {
    return '已超时'
  }

  const minutes = Math.floor(remaining / 60000)
  const seconds = String(Math.floor((remaining % 60000) / 1000)).padStart(2, '0')
  return `${minutes}分${seconds}秒`
}

const statusMap = {
  0: { text: '待支付', type: 'warning' },
  1: { text: '已支付', type: 'success' },
  2: { text: '已取消', type: 'info' },
  3: { text: '已完成', type: 'success' },
}

const getStatusText = (status) => statusMap[status]?.text || '未知'
const getStatusType = (status) => statusMap[status]?.type || 'info'

const orderItems = (order) => order.items || []

const orderTitle = (order) => {
  const items = orderItems(order)
  if (!items.length) return '暂无商品明细'
  if (items.length === 1) return items[0].productName
  return `${items[0].productName} 等 ${items.length} 种`
}

const orderSubline = (order) =>
  orderItems(order)
    .map((i) => `¥${i.productPrice} × ${i.buyNum}`)
    .join(' · ')

const orderPrimaryImage = (order) => {
  const it = orderItems(order)[0]
  return resolveProductImage(it?.productImage, it?.productId)
}

const onOrderImgError = (e, order) => {
  const it = orderItems(order)[0]
  onProductImgError(e, it?.productId)
}

const orderTotalQty = (order) => orderItems(order).reduce((sum, i) => sum + (i.buyNum || 0), 0)

const formatTime = (time) => {
  if (!time) return '-'
  const date = new Date(time)
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  const seconds = String(date.getSeconds()).padStart(2, '0')
  return `${year}-${month}-${day} ${hours}:${minutes}:${seconds}`
}

// 获取订单统计数据
const fetchStats = async () => {
  try {
    const res = await getOrderStats()
    if (res.code === 200 && res.data) {
      // 后端返回: pending(待支付), shipped(待收货), completed(已完成), cancelled(已取消), total(全部)
      const data = res.data
      statusCounts['0'] = data.pending || 0
      statusCounts['1'] = data.shipped || 0
      statusCounts['3'] = data.completed || 0
      statusCounts['all'] = data.total || 0
    }
  } catch (e) {
    console.error('获取订单统计失败', e)
  }
}

const fetchOrders = async () => {
  try {
    const params = {
      page: currentPage.value,
      size: pageSize.value,
      status: activeTab.value === 'all' ? null : activeTab.value,
    }
    const res = await getMyOrders(params)
    orders.value = res.data.records || res.data
    total.value = res.data.total || orders.value.length
  } catch (e) {
    console.error('获取订单失败', e)
  }
}

const handleTabChange = (tab) => {
  currentPage.value = 1
  activeTab.value = tab
  fetchOrders()
}

const handlePageChange = (page) => {
  currentPage.value = page
  fetchOrders()
}

const handlePageSizeChange = (size) => {
  pageSize.value = size
  currentPage.value = 1
  fetchOrders()
}

const handlePay = (order) => {
  payingOrder.value = order
  payDialogVisible.value = true
}

const confirmPay = async () => {
  if (!payingOrder.value) return
  try {
    await payOrder(payingOrder.value.id)
    ElMessage.success('支付成功')
    payDialogVisible.value = false
    payingOrder.value = null
    fetchOrders()
    fetchStats()
  } catch (e) {
    console.error('支付失败', e)
  }
}

const cancelPay = () => {
  payDialogVisible.value = false
  payingOrder.value = null
}

const handleCancel = async (order) => {
  try {
    await ElMessageBox.confirm('确认取消该订单？取消后库存将自动返还。', '取消确认', {
      type: 'warning',
    })
    await cancelOrder(order.id)
    ElMessage.success('订单已取消')
    fetchOrders()
    fetchStats()
  } catch (e) {
    if (e !== 'cancel') console.error('取消失败', e)
  }
}

const handleConfirm = async (order) => {
  try {
    await ElMessageBox.confirm('确认已收到商品？', '确认收货', { type: 'success' })
    await confirmOrder(order.id)
    ElMessage.success('确认收货成功')
    fetchOrders()
    fetchStats()
  } catch (e) {
    if (e !== 'cancel') console.error('确认收货失败', e)
  }
}

const handleDetail = async (order) => {
  currentOrder.value = order
  detailVisible.value = true
}

onMounted(() => {
  fetchOrders()
  fetchStats()
  // 每秒更新倒计时
  timer = setInterval(() => {
    currentTime.value = Date.now()
  }, 1000)
})

onUnmounted(() => {
  if (timer) {
    clearInterval(timer)
  }
})
</script>

<style scoped>
.my-order-page {
  background: white;
  border-radius: 20px;
  padding: 28px;
  box-shadow: 0 12px 40px rgba(26, 26, 46, 0.06);
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 20px;
  border-bottom: 1px solid #ebeef5;
}

.page-title {
  font-size: 22px;
  color: #303133;
  font-weight: 600;
  margin: 0;
}

.order-stats {
  display: flex;
  gap: 30px;
}

.stat-item {
  text-align: center;
  cursor: pointer;
  padding: 10px 20px;
  border-radius: 8px;
  transition: all 0.3s;
}

.stat-item:hover {
  background: #f5f7fa;
}

.stat-num {
  display: block;
  font-size: 24px;
  font-weight: bold;
  color: #409eff;
}

.stat-label {
  font-size: 12px;
  color: #909399;
}

.order-tabs {
  margin-bottom: 20px;
}

.order-list {
  margin-top: 20px;
}

.order-card {
  border: 1px solid #ebeef5;
  border-radius: 12px;
  margin-bottom: 20px;
  overflow: hidden;
  transition: all 0.3s;
}

.order-card:hover {
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
}

.order-header {
  background: linear-gradient(135deg, #f5f7fa 0%, #eef1f5 100%);
  padding: 16px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.order-info {
  display: flex;
  align-items: center;
  gap: 20px;
}

.order-no {
  color: #303133;
  font-weight: 500;
}

.order-time {
  color: #909399;
  font-size: 13px;
}

.order-content {
  padding: 20px;
}

.product-section {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.product-info {
  display: flex;
  align-items: center;
  gap: 16px;
}

.product-thumb-wrap {
  flex-shrink: 0;
}

.product-thumb {
  width: 56px;
  height: 56px;
  border-radius: 12px;
  object-fit: cover;
  border: 1px solid #ebeef5;
}

.product-icon {
  width: 56px;
  height: 56px;
  background: linear-gradient(135deg, #302b63 0%, #24243e 100%);
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  font-size: 22px;
}

.detail-line {
  padding: 12px 0;
  border-bottom: 1px dashed #ebeef5;
}

.detail-line:last-child {
  border-bottom: none;
}

.line-main {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  align-items: baseline;
}

.line-name {
  color: #303133;
  font-weight: 500;
  flex: 1;
}

.line-meta {
  color: #909399;
  font-size: 13px;
  white-space: nowrap;
}

.line-seckill {
  font-size: 12px;
  color: #cf1322;
  margin-top: 6px;
}

.pay-summary {
  max-width: 220px;
  text-align: right;
  line-height: 1.4;
}

.product-detail {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.product-name {
  color: #303133;
  font-weight: 500;
}

.product-price {
  color: #909399;
  font-size: 13px;
}

.order-total {
  text-align: right;
}

.total-label {
  color: #909399;
  font-size: 14px;
}

.total-price {
  font-size: 22px;
  font-weight: bold;
  color: #f56c6c;
  margin-left: 8px;
}

.order-footer {
  padding: 16px 20px;
  border-top: 1px solid #ebeef5;
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.order-time-info {
  color: #909399;
  font-size: 13px;
}

.warning-text {
  color: #e6a23c;
}

.order-actions {
  display: flex;
  gap: 10px;
}

.pagination {
  margin-top: 30px;
  display: flex;
  justify-content: center;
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

/* 支付弹窗样式 */
.pay-content {
  padding: 10px 0;
}

.pay-info {
  background: #f5f7fa;
  padding: 16px;
  border-radius: 8px;
  margin-bottom: 20px;
}

.pay-row {
  display: flex;
  justify-content: space-between;
  margin-bottom: 12px;
}

.pay-row:last-child {
  margin-bottom: 0;
}

.pay-label {
  color: #909399;
  font-size: 14px;
}

.pay-value {
  color: #303133;
  font-size: 14px;
}

.pay-total {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20px;
  background: #fdf6ec;
  border-radius: 8px;
  border: 2px solid #f5c97f;
}

.pay-total-label {
  font-size: 16px;
  color: #303133;
}

.pay-total-amount {
  font-size: 28px;
  font-weight: bold;
  color: #f56c6c;
}

.order-time-info {
  display: flex;
  align-items: center;
  gap: 5px;
  color: #909399;
  font-size: 13px;
}

.order-time-info .warning-text {
  color: #e6a23c;
  font-weight: 500;
}
</style>
