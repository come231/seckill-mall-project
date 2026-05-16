import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useWebSocketStore = defineStore('websocket', {
  state: () => ({
    ws: null, // 全局唯一的WebSocket实例
    latestMessage: ref(null), // 最新收到的消息，供所有组件监听
    isConnected: ref(false) // 连接状态
  }),

  actions: {
    // 初始化连接
    initWebSocket(userId) {
      // 1. 已存在连接，先关闭
      if (this.ws && this.ws.readyState === WebSocket.OPEN) {
        this.ws.close()
      }

      // 2. 创建新连接
      this.ws = new WebSocket(`ws://localhost:8000/notice/ws/${userId}`)

      // 3. 连接成功
      this.ws.onopen = () => {
        console.log("✅ 全局WebSocket连接已打开，用户ID:", userId)
        this.isConnected = true
      }

      // 4. 收到消息（核心：更新全局消息状态）
      this.ws.onmessage = (event) => {
        console.log("📩 收到全局消息:", event.data)
        this.latestMessage = event.data // 把消息存到全局状态
      }

      // 5. 连接关闭（自动重连）
      this.ws.onclose = () => {
        console.log("❌ WebSocket连接已关闭，3秒后自动重连...")
        this.isConnected = false
        setTimeout(() => {
          // 重连时需要用户ID，这里从userStore拿
          const userStore = useUserStore()
          if (userStore.userInfo?.userId) {
            this.initWebSocket(userStore.userInfo.userId)
          }
        }, 3000)
      }

      // 6. 连接错误
      this.ws.onerror = (error) => {
        console.error("⚠️ WebSocket错误:", error)
      }
    },

    // 关闭连接
    closeWebSocket() {
      if (this.ws) {
        this.ws.close()
        this.ws = null
        this.isConnected = false
      }
    }
  }
})