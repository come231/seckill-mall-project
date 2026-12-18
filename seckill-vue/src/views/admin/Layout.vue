<template>
  <div class="admin-layout">
    <el-container>
      <el-aside width="240px" class="admin-aside">
        <div class="logo">
          <div class="logo-icon">
            <el-icon :size="28"><ShoppingBag /></el-icon>
          </div>
          <div class="logo-text">
            <span>秒杀商城</span>
            <span class="sub">后台管理</span>
          </div>
        </div>
        <el-menu
          :default-active="activeMenu"
          background-color="#1d1e1f"
          text-color="#8c92a4"
          active-text-color="#409eff"
          router
          class="admin-menu"
        >
          <el-menu-item index="/admin">
            <el-icon><HomeFilled /></el-icon>
            <span>首页概览</span>
          </el-menu-item>
          <el-menu-item index="/admin/user">
            <el-icon><User /></el-icon>
            <span>用户管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/product">
            <el-icon><Goods /></el-icon>
            <span>商品管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/order">
            <el-icon><List /></el-icon>
            <span>订单管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/stock">
            <el-icon><Box /></el-icon>
            <span>库存管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/notice">
            <el-icon><Bell /></el-icon>
            <span>通知管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/operation-log">
            <el-icon><Tickets /></el-icon>
            <span>操作日志</span>
          </el-menu-item>
          <el-menu-item index="/admin/knowledge">
            <el-icon><ChatDotRound /></el-icon>
            <span>AI 客服·知识库</span>
          </el-menu-item>
          <el-menu-item index="/admin/robot-settings">
            <el-icon><Setting /></el-icon>
            <span>AI 客服·参数配置</span>
          </el-menu-item>
        </el-menu>
      </el-aside>
      <el-container>
        <el-header class="admin-header">
          <div class="header-left">
            <el-breadcrumb separator="/">
              <el-breadcrumb-item :to="{ path: '/admin' }">首页</el-breadcrumb-item>
              <el-breadcrumb-item>{{ currentTitle }}</el-breadcrumb-item>
            </el-breadcrumb>
          </div>
          <div class="header-right">
            <el-dropdown @command="handleCommand">
              <span class="user-info">
                <el-avatar :size="36" class="user-avatar">
                  {{ userStore.userInfo.username?.charAt(0) }}
                </el-avatar>
                <span class="username">{{ userStore.userInfo.username || '管理员' }}</span>
                <el-icon class="dropdown-icon"><ArrowDown /></el-icon>
              </span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="mall">
                    <el-icon><Shop /></el-icon>前台商城
                  </el-dropdown-item>
                  <el-dropdown-item command="logout" divided>
                    <el-icon><SwitchButton /></el-icon>退出登录
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </el-header>
        <el-main class="admin-main">
          <router-view />
        </el-main>
      </el-container>
    </el-container>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import {
  HomeFilled,
  User,
  Goods,
  List,
  Box,
  Bell,
  Tickets,
  ChatDotRound,
  Setting,
  ShoppingBag,
  ArrowDown,
  Shop,
  SwitchButton,
} from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const activeMenu = computed(() => route.path)
const currentTitle = computed(() => {
  const titles = {
    '/admin': '首页概览',
    '/admin/user': '用户管理',
    '/admin/product': '商品管理',
    '/admin/order': '订单管理',
    '/admin/stock': '库存管理',
    '/admin/notice': '通知管理',
    '/admin/operation-log': '操作日志',
    '/admin/knowledge': 'AI 客服·知识库',
    '/admin/robot-settings': 'AI 客服·参数配置',
  }
  return titles[route.path] || '后台管理'
})

const handleCommand = (command) => {
  if (command === 'logout') {
    userStore.logout()
    router.push('/admin/login')
  } else if (command === 'mall') {
    router.push('/')
  }
}
</script>

<style scoped>
.admin-layout {
  height: 100vh;
  display: flex;
  flex-direction: column;
}

.admin-aside {
  background: linear-gradient(180deg, #1d1e1f 0%, #25262b 100%);
  overflow: hidden;
  display: flex;
  flex-direction: column;
  height: 100%;
}

.logo {
  height: 70px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 0 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}

.logo-icon {
  width: 44px;
  height: 44px;
  background: linear-gradient(135deg, #409eff 0%, #67c23a 100%);
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
}

.logo-text {
  display: flex;
  flex-direction: column;
}

.logo-text span:first-child {
  font-size: 16px;
  font-weight: bold;
  color: white;
  letter-spacing: 1px;
}

.logo-text .sub {
  font-size: 11px;
  color: #8c92a4;
  margin-top: 2px;
}

.admin-menu {
  border-right: none;
  flex: 1;
}

.admin-menu :deep(.el-menu-item) {
  height: 50px;
  margin: 4px 10px;
  border-radius: 10px;
  transition: all 0.3s;
}

.admin-menu :deep(.el-menu-item:hover) {
  background: rgba(64, 158, 255, 0.1) !important;
}

.admin-menu :deep(.el-menu-item.is-active) {
  background: linear-gradient(
    135deg,
    rgba(64, 158, 255, 0.2) 0%,
    rgba(103, 194, 58, 0.1) 100%
  ) !important;
}

.admin-menu :deep(.el-menu-item.is-active::before) {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  transform: translateY(-50%);
  width: 4px;
  height: 24px;
  background: #409eff;
  border-radius: 0 4px 4px 0;
}

.admin-header {
  background: white;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
  padding: 0 24px;
}

.header-left :deep(.el-breadcrumb__item) {
  font-size: 14px;
}

.header-right {
  display: flex;
  align-items: center;
}

.user-info {
  display: flex;
  align-items: center;
  gap: 10px;
  cursor: pointer;
  padding: 6px 12px;
  border-radius: 8px;
  transition: all 0.3s;
}

.user-info:hover {
  background: #f5f7fa;
}

.user-avatar {
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: white;
  font-weight: 600;
}

.username {
  font-size: 14px;
  color: #303133;
  font-weight: 500;
}

.dropdown-icon {
  color: #909399;
  font-size: 12px;
}

.admin-main {
  background: #f0f2f5;
  padding: 20px;
  flex: 1;
  overflow-y: auto;
}

:deep(.el-dropdown-menu__item) {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
