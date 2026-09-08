<template>
  <div class="mall-layout">
    <header class="mall-header">
      <div class="header-content">
        <div class="logo" @click="$router.push('/')">
          <span class="logo-text">秒杀商城</span>
        </div>
        <nav class="nav-menu">
          <router-link to="/" class="nav-item">首页</router-link>
          <router-link to="/seckill" class="nav-item highlight">限时秒杀</router-link>
        </nav>
        <div class="header-right">
          <!-- 未登录也可进购物车，角标在商城页始终显示 -->
          <el-badge :value="cartCount" :hidden="cartCount === 0" class="cart-badge">
            <router-link to="/cart" title="购物车">
              <el-icon :size="20"><ShoppingCart /></el-icon>
            </router-link>
          </el-badge>
          <!-- 与改坏前一致：仅「前台已登录且非后台标记」时显示消息+下拉；否则显示登录/注册（避免 isAdmin 时整块被 v-if 吃掉） -->
          <template v-if="userStore.isLoggedIn && !userStore.isAdmin">
            <el-badge :value="unreadCount" :hidden="unreadCount === 0" class="notice-badge">
              <router-link to="/notice">
                <el-icon :size="20"><Bell /></el-icon>
              </router-link>
            </el-badge>
            <el-dropdown @command="handleCommand">
              <span class="user-dropdown">
                <el-avatar :size="32" class="avatar">{{
                  userStore.userInfo.username?.charAt(0)
                }}</el-avatar>
                <span class="username">{{ userStore.userInfo.username }}</span>
              </span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="profile">个人中心</el-dropdown-item>
                  <el-dropdown-item command="order">我的订单</el-dropdown-item>
                  <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
          <template v-else>
            <el-button type="primary" @click="$router.push('/login')">登录</el-button>
            <el-button @click="$router.push('/register')">注册</el-button>
          </template>
        </div>
      </div>
    </header>
    <main class="mall-main">
      <router-view />
    </main>
    <footer class="mall-footer">
      <p>© 2026 秒杀商城 · 高并发秒杀演示</p>
    </footer>
    <!-- D4: AI 智能客服悬浮球(全商城页面可见) -->
    <RobotWidget />
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { getCartCount } from '@/api/cart'
import { getUnreadCount, getSystemUnreadCount } from '@/api/notice'
import { Bell, ShoppingCart } from '@element-plus/icons-vue'
import RobotWidget from '@/components/RobotWidget.vue'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const unreadCount = ref(0)
const cartCount = ref(0)

// 已登录走网关 /cart/count；未登录用 localStorage 或 cart-updated 事件
const refreshCartCount = async () => {
  if (userStore.isAdmin) {
    cartCount.value = 0
    return
  }
  if (userStore.isLoggedIn) {
    try {
      const res = await getCartCount()
      const n = res.data
      cartCount.value = typeof n === 'number' ? n : 0
    } catch {
      const cartData = localStorage.getItem('cart')
      if (!cartData) {
        cartCount.value = 0
        return
      }
      try {
        const cart = JSON.parse(cartData)
        cartCount.value = cart.reduce((sum, item) => sum + (item.quantity || 0), 0)
      } catch {
        cartCount.value = 0
      }
    }
    return
  }
  const cartData = localStorage.getItem('cart')
  if (!cartData) {
    cartCount.value = 0
    return
  }
  try {
    const cart = JSON.parse(cartData)
    cartCount.value = cart.reduce((sum, item) => sum + (item.quantity || 0), 0)
  } catch {
    cartCount.value = 0
  }
}

const handleCommand = (command) => {
  if (command === 'logout') {
    userStore.logout()
  } else if (command === 'profile') {
    router.push('/profile')
  } else if (command === 'order') {
    router.push('/order')
  }
}

const fetchUnreadCount = async () => {
  if (userStore.token && !userStore.isAdmin) {
    try {
      const [sysRes, myRes] = await Promise.all([getSystemUnreadCount(), getUnreadCount()])
      const sys = Number(sysRes.data)
      const my = Number(myRes.data)
      const sum = (Number.isFinite(sys) ? sys : 0) + (Number.isFinite(my) ? my : 0)
      unreadCount.value = sum
    } catch {
      unreadCount.value = 0
    }
  } else {
    unreadCount.value = 0
  }
}

const onCartUpdated = () => refreshCartCount()
const onUnreadUpdated = () => fetchUnreadCount()

watch(
  () => [userStore.token, userStore.isAdmin, userStore.isLoggedIn],
  () => {
    void refreshCartCount()
    void fetchUnreadCount()
  }
)

// 切换页面时同步角标（例如下单后返回、从详情加购返回）
watch(
  () => route.fullPath,
  () => {
    if (!userStore.isAdmin) {
      void refreshCartCount()
    }
    if (userStore.isLoggedIn && !userStore.isAdmin) {
      void fetchUnreadCount()
    }
  }
)

onMounted(() => {
  void refreshCartCount()
  void fetchUnreadCount()
  window.addEventListener('cart-updated', onCartUpdated)
  window.addEventListener('unreadCountUpdate', onUnreadUpdated)
})

onUnmounted(() => {
  window.removeEventListener('cart-updated', onCartUpdated)
  window.removeEventListener('unreadCountUpdate', onUnreadUpdated)
})
</script>

<style scoped>
.mall-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: linear-gradient(180deg, #f0f4ff 0%, #f5f7fa 32%, #eef2f7 100%);
}

.mall-header {
  background: linear-gradient(120deg, #1a1a2e 0%, #302b63 45%, #24243e 100%);
  box-shadow: 0 8px 32px rgba(26, 26, 46, 0.35);
  position: sticky;
  top: 0;
  z-index: 100;
}

.header-content {
  max-width: 1200px;
  margin: 0 auto;
  padding: 0 20px;
  height: 64px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.logo {
  cursor: pointer;
}

.logo-text {
  font-size: 22px;
  font-weight: 700;
  color: white;
  letter-spacing: 0.12em;
  text-shadow: 0 2px 20px rgba(255, 255, 255, 0.25);
}

.nav-menu {
  display: flex;
  gap: 30px;
}

.nav-item {
  color: rgba(255, 255, 255, 0.85);
  text-decoration: none;
  font-size: 16px;
  padding: 8px 16px;
  border-radius: 4px;
  transition: all 0.3s;
}

.nav-item:hover,
.nav-item.router-link-active {
  color: white;
  background: rgba(255, 255, 255, 0.2);
}

.nav-item.highlight {
  background: linear-gradient(135deg, #ff4d4f 0%, #cf1322 100%);
  box-shadow: 0 4px 14px rgba(207, 19, 34, 0.45);
  animation: pulse 2s infinite;
}

@keyframes pulse {
  0%,
  100% {
    transform: scale(1);
  }
  50% {
    transform: scale(1.05);
  }
}

.header-right {
  display: flex;
  align-items: center;
  gap: 16px;
}

.cart-badge,
.notice-badge {
  cursor: pointer;
  color: white;
}

.cart-badge a,
.notice-badge a {
  color: white;
}

.user-dropdown {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: white;
}

.avatar {
  background: rgba(255, 255, 255, 0.3);
  color: white;
}

.username {
  font-size: 14px;
}

.mall-main {
  flex: 1;
  max-width: 1200px;
  width: 100%;
  margin: 0 auto;
  padding: 20px;
}

.mall-footer {
  background: linear-gradient(180deg, #1a1a2e 0%, #0f0f1a 100%);
  color: #8b9dc3;
  text-align: center;
  padding: 24px;
  font-size: 13px;
  margin-top: auto;
}
</style>
