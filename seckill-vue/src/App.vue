<template>
  <div id="app">
    <!-- 你的路由视图 / 全局布局 -->
    <router-view />
  </div>
</template>

<script setup>
import { getUserInfo } from '@/api/user'
import { useUserStore } from '@/stores/user'
import { useWebSocketStore } from '@/stores/websocket'
import { ref, onMounted , watch} from 'vue'
import { ElNotification } from 'element-plus'

const userInfo = ref(null)
const userStore = useUserStore()
const wsStore = useWebSocketStore()

onMounted(async () => {
  const token = localStorage.getItem('token')
  if (!token) {
    userInfo.value = null
    userStore.clearUser()
    return
  }

  try {
    const res = await getUserInfo()
    if (res.code === 200) {
      userInfo.value = res.data
      userStore.$patch({ userInfo: res.data })
      localStorage.setItem('userInfo', JSON.stringify(res.data))
    }
  } catch {
    userInfo.value = null
    userStore.clearUser()
  }
   

   if (userStore.userInfo?.userId) {
    wsStore.initWebSocket(userStore.userInfo.userId)
  }
  
})

// 监听全局消息变化，收到消息就弹通知（所有页面都生效）
watch(
  () => wsStore.latestMessage,
  (newMessage) => {
    if (newMessage) {
      ElNotification({
        title: '业务通知',
        message: newMessage,
        position: 'top-right',
        duration: 3000
      })
    }
  }
)
</script>

<style>
/* 你的全局样式 */
#app {
  font-family: Avenir, Helvetica, Arial, sans-serif;
  -webkit-font-smoothing: antialiased;
  -moz-osx-font-smoothing: grayscale;
}
</style>
