<template>
  <div class="admin-home">
    <el-row :gutter="20">
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-icon user">
            <el-icon :size="32"><User /></el-icon>
          </div>
          <div class="stat-info">
            <p class="stat-value">{{ stats.userCount }}</p>
            <p class="stat-label">用户总数</p>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-icon product">
            <el-icon :size="32"><Goods /></el-icon>
          </div>
          <div class="stat-info">
            <p class="stat-value">{{ stats.productCount }}</p>
            <p class="stat-label">商品总数</p>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-icon order">
            <el-icon :size="32"><List /></el-icon>
          </div>
          <div class="stat-info">
            <p class="stat-value">{{ stats.orderCount }}</p>
            <p class="stat-label">订单总数</p>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-icon amount">
            <el-icon :size="32"><Money /></el-icon>
          </div>
          <div class="stat-info">
            <p class="stat-value">¥{{ stats.totalAmount }}</p>
            <p class="stat-label">销售总额</p>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="20" style="margin-top: 20px">
      <el-col :span="12">
        <el-card class="quick-card">
          <template #header>
            <div class="card-header">
              <span
                ><el-icon><Operation /></el-icon> 快捷操作</span
              >
            </div>
          </template>
          <div class="quick-actions">
            <div class="action-item" @click="$router.push('/admin/product')">
              <div class="action-icon primary">
                <el-icon><Plus /></el-icon>
              </div>
              <span>添加商品</span>
            </div>
            <div class="action-item" @click="$router.push('/admin/order')">
              <div class="action-icon success">
                <el-icon><List /></el-icon>
              </div>
              <span>处理订单</span>
            </div>
            <div class="action-item" @click="$router.push('/admin/notice')">
              <div class="action-icon warning">
                <el-icon><Bell /></el-icon>
              </div>
              <span>发布公告</span>
            </div>
            <div class="action-item" @click="$router.push('/admin/stock')">
              <div class="action-icon info">
                <el-icon><Box /></el-icon>
              </div>
              <span>库存管理</span>
            </div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card class="info-card">
          <template #header>
            <div class="card-header">
              <span
                ><el-icon><InfoFilled /></el-icon> 系统信息</span
              >
            </div>
          </template>
          <el-descriptions :column="1" border>
            <el-descriptions-item label="系统名称">秒杀商城后台管理系统</el-descriptions-item>
            <el-descriptions-item label="技术栈"
              >Spring Cloud + Vue3 + Element Plus</el-descriptions-item
            >
            <el-descriptions-item label="核心功能"
              >高并发秒杀、分布式事务、消息队列</el-descriptions-item
            >
            <el-descriptions-item label="当前时间">{{ currentTime }}</el-descriptions-item>
          </el-descriptions>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="20" style="margin-top: 20px">
      <el-col :span="24">
        <el-card class="welcome-card">
          <div class="welcome-content">
            <div class="welcome-text">
              <h2>欢迎使用秒杀商城后台管理系统</h2>
              <p>高效、安全、稳定的电商解决方案</p>
            </div>
            <div class="welcome-illustration">
              <el-icon :size="80"><ShoppingBag /></el-icon>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import {
  User,
  Goods,
  List,
  Money,
  Operation,
  Plus,
  Bell,
  Box,
  InfoFilled,
  ShoppingBag,
} from '@element-plus/icons-vue'

const stats = ref({
  userCount: 0,
  productCount: 0,
  orderCount: 0,
  totalAmount: '0.00',
})

const currentTime = ref('')
let timer = null

const updateTime = () => {
  const now = new Date()
  currentTime.value = now.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  })
}

onMounted(() => {
  updateTime()
  timer = setInterval(updateTime, 1000)

  // 模拟数据
  stats.value = {
    userCount: Math.floor(Math.random() * 1000 + 100),
    productCount: Math.floor(Math.random() * 100 + 20),
    orderCount: Math.floor(Math.random() * 500 + 50),
    totalAmount: (Math.random() * 100000 + 10000).toFixed(2),
  }
})

onUnmounted(() => {
  if (timer) {
    clearInterval(timer)
  }
})
</script>

<style scoped>
.admin-home {
  padding: 10px;
  min-height: 100%;
}

.stat-card {
  border-radius: 12px;
  transition: all 0.3s;
}

.stat-card:hover {
  transform: translateY(-5px);
}

.stat-card :deep(.el-card__body) {
  display: flex;
  align-items: center;
  width: 100%;
  padding: 20px;
}

.stat-icon {
  width: 64px;
  height: 64px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  margin-right: 16px;
  flex-shrink: 0;
}

.stat-icon.user {
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
}
.stat-icon.product {
  background: linear-gradient(135deg, #11998e 0%, #38ef7d 100%);
}
.stat-icon.order {
  background: linear-gradient(135deg, #f093fb 0%, #f5576c 100%);
}
.stat-icon.amount {
  background: linear-gradient(135deg, #ee9ca7 0%, #ffdde1 100%);
  color: #333;
}

.stat-info {
  flex: 1;
  min-width: 0;
}

.stat-value {
  font-size: 28px;
  font-weight: bold;
  color: #303133;
  margin-bottom: 4px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.stat-label {
  font-size: 14px;
  color: #909399;
}

.quick-card,
.info-card {
  border-radius: 12px;
}

.card-header {
  display: flex;
  align-items: center;
  font-weight: 600;
}

.card-header span {
  display: flex;
  align-items: center;
  gap: 8px;
}

.quick-actions {
  display: flex;
  gap: 20px;
  justify-content: space-around;
}

.action-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  cursor: pointer;
  padding: 15px 20px;
  border-radius: 12px;
  transition: all 0.3s;
}

.action-item:hover {
  background: #f5f7fa;
  transform: translateY(-3px);
}

.action-icon {
  width: 50px;
  height: 50px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  font-size: 24px;
}

.action-icon.primary {
  background: linear-gradient(135deg, #409eff 0%, #66b1ff 100%);
}
.action-icon.success {
  background: linear-gradient(135deg, #67c23a 0%, #85ce61 100%);
}
.action-icon.warning {
  background: linear-gradient(135deg, #e6a23c 0%, #ebb563 100%);
}
.action-icon.info {
  background: linear-gradient(135deg, #909399 0%, #a6a9ad 100%);
}

.action-item span {
  font-size: 14px;
  color: #606266;
}

.welcome-card {
  border-radius: 12px;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  border: none;
}

.welcome-card :deep(.el-card__body) {
  padding: 30px;
}

.welcome-content {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.welcome-text h2 {
  margin: 0 0 10px 0;
  color: white;
  font-size: 24px;
}

.welcome-text p {
  margin: 0;
  color: rgba(255, 255, 255, 0.8);
  font-size: 14px;
}

.welcome-illustration {
  color: rgba(255, 255, 255, 0.3);
}

/* 响应式调整 */
@media (max-width: 1200px) {
  .stat-card :deep(.el-card__body) {
    padding: 15px;
  }
  .stat-icon {
    width: 50px;
    height: 50px;
  }
  .stat-value {
    font-size: 22px;
  }
}

@media (max-width: 768px) {
  .quick-actions {
    flex-wrap: wrap;
    gap: 10px;
  }
  .action-item {
    padding: 10px 15px;
  }
}
</style>
