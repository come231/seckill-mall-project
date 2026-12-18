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
    <!-- AI 智能客服悬浮球（全商城页面可见） -->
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
  background:
    radial-gradient(circle at 12% 0%, rgba(79, 70, 229, 0.06) 0%, transparent 36%),
    radial-gradient(circle at 88% 4%, rgba(244, 63, 94, 0.05) 0%, transparent 32%),
    var(--mall-bg);
}

.mall-header {
  background: rgba(17, 24, 39, 0.92);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  box-shadow: 0 6px 24px rgba(15, 23, 42, 0.16);
  position: sticky;
  top: 0;
  z-index: 100;
}

.header-content {
  max-width: 1280px;
  margin: 0 auto;
  padding: 0 24px;
  height: 66px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
}

.logo {
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 10px;
  user-select: none;
}

.logo-text {
  font-size: 20px;
  font-weight: 800;
  background: linear-gradient(135deg, #ffffff 0%, #c7d2fe 100%);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  letter-spacing: 0.08em;
}

.nav-menu {
  display: flex;
  align-items: center;
  gap: 12px;
}

.nav-item {
  color: rgba(255, 255, 255, 0.8);
  text-decoration: none;
  font-size: 15px;
  font-weight: 500;
  padding: 8px 18px;
  border-radius: 999px;
  transition: all 0.22s var(--mall-ease);
}

.nav-item:hover {
  color: #ffffff;
  background: rgba(255, 255, 255, 0.12);
}

.nav-item.router-link-exact-active {
  color: #ffffff;
  background: rgba(255, 255, 255, 0.18);
}

.nav-item.highlight {
  color: #ffffff;
  background: var(--mall-danger-grad);
  box-shadow: 0 4px 14px rgba(225, 29, 72, 0.36);
}

.nav-item.highlight:hover {
  transform: translateY(-1px);
  box-shadow: 0 6px 18px rgba(225, 29, 72, 0.48);
}

.header-right {
  display: flex;
  align-items: center;
  gap: 14px;
}

.cart-badge,
.notice-badge {
  cursor: pointer;
  color: #ffffff;
}

.cart-badge a,
.notice-badge a {
  color: rgba(255, 255, 255, 0.9);
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.1);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s var(--mall-ease);
}

.cart-badge a:hover,
.notice-badge a:hover {
  background: rgba(255, 255, 255, 0.2);
  transform: translateY(-1px);
}

.user-dropdown {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: #ffffff;
  padding: 4px 10px 4px 4px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.08);
  transition: background 0.2s;
}

.user-dropdown:hover {
  background: rgba(255, 255, 255, 0.16);
}

.avatar {
  background: linear-gradient(135deg, #6366f1 0%, #8b5cf6 100%);
  color: #ffffff;
  font-weight: 600;
}

.username {
  font-size: 14px;
  font-weight: 500;
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mall-main {
  flex: 1;
  max-width: 1280px;
  width: 100%;
  margin: 0 auto;
  padding: 24px;
}

.mall-footer {
  background: #0f172a;
  color: #94a3b8;
  text-align: center;
  padding: 22px 16px;
  font-size: 13px;
  margin-top: auto;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}

@media (max-width: 768px) {
  .header-content {
    padding: 0 14px;
    height: 58px;
  }

  .logo-text {
    font-size: 17px;
  }

  .nav-menu {
    gap: 6px;
  }

  .nav-item {
    font-size: 13px;
    padding: 6px 12px;
  }

  .username {
    display: none;
  }

  .mall-main {
    padding: 14px;
  }
}
</style>
