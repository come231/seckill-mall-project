<template>
  <div class="login-page">
    <div class="login-container">
      <div class="login-top">
        <el-button text class="back-btn" @click="goBack">
          <el-icon class="el-icon--left"><Back /></el-icon>
          返回
        </el-button>
      </div>
      <div class="login-header">
        <h2>用户登录</h2>
        <p>欢迎回到秒杀商城</p>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" class="login-form">
        <el-form-item prop="username">
          <el-input
            v-model="form.username"
            placeholder="请输入用户名"
            size="large"
            prefix-icon="User"
          />
        </el-form-item>
        <el-form-item prop="password">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            size="large"
            prefix-icon="Lock"
            show-password
          />
        </el-form-item>
        <el-form-item>
          <el-button
            type="primary"
            size="large"
            :loading="loading"
            class="login-btn"
            @click="handleLogin"
          >
            登录
          </el-button>
        </el-form-item>
      </el-form>
      <div class="login-footer">
        <span>还没有账号？</span>
        <router-link to="/register">立即注册</router-link>
        <span class="divider">|</span>
        <router-link to="/admin/login" class="admin-link">后台管理</router-link>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { ElMessage } from 'element-plus'
import { Back } from '@element-plus/icons-vue'
import { batchImportLocalCart } from '@/api/cart'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const formRef = ref()
const loading = ref(false)

const goBack = () => {
  if (window.history.length > 1) {
    router.back()
  } else {
    router.push('/')
  }
}

const form = reactive({
  username: '',
  password: '',
})

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

const mergeLocalCartToServer = async () => {
  const raw = localStorage.getItem('cart')
  if (!raw) return
  let list
  try {
    list = JSON.parse(raw)
  } catch {
    return
  }
  if (!Array.isArray(list) || list.length === 0) return
  const byPid = new Map()
  for (const row of list) {
    if (!row?.productId) continue
    const q = Number(row.quantity) || 0
    if (q <= 0) continue
    byPid.set(row.productId, (byPid.get(row.productId) || 0) + q)
  }
  if (byPid.size === 0) return
  const lines = [...byPid.entries()].map(([productId, quantity]) => ({ productId, quantity }))
  try {
    await batchImportLocalCart(lines)
    localStorage.removeItem('cart')
    window.dispatchEvent(new Event('cart-updated'))
  } catch (e) {
    console.warn('本机购物车合并到服务端未完全成功，可在购物车重试', e)
  }
}
let ws=null;
const handleLogin = async () => {
  await formRef.value.validate()
  loading.value = true
  try {
    await userStore.login(form)
    await mergeLocalCartToServer()
    ElMessage.success('登录成功')

 // 登录成功后，初始化全局WebSocket连接
    if (userStore.userInfo?.userId) {
      const wsStore = useWebSocketStore()
      wsStore.initWebSocket(userStore.userInfo.userId)
    }

    const redirect = route.query.redirect || '/'
    await router.push(redirect)
  } catch (e) {
    console.error('登录失败', e)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
}

.login-container {
  width: 420px;
  background: white;
  border-radius: 16px;
  padding: 40px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.2);
}

.login-top {
  margin: -8px 0 12px;
}

.back-btn {
  color: #606266;
  padding-left: 0;
}

.back-btn:hover {
  color: #667eea;
}

.login-header {
  text-align: center;
  margin-bottom: 30px;
}

.login-header h2 {
  font-size: 28px;
  color: #303133;
  margin-bottom: 8px;
}

.login-header p {
  color: #909399;
  font-size: 14px;
}

.login-form {
  margin-bottom: 20px;
}

.login-btn {
  width: 100%;
  height: 44px;
  font-size: 16px;
}

.login-footer {
  text-align: center;
  color: #909399;
  font-size: 14px;
}

.login-footer a {
  color: #667eea;
  text-decoration: none;
  margin-left: 4px;
}

.login-footer a:hover {
  text-decoration: underline;
}

.divider {
  margin: 0 12px;
  color: #dcdfe6;
}

.admin-link {
  color: #e6a23c !important;
  font-weight: 500;
}
</style>
