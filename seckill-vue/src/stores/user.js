import { defineStore } from 'pinia'
import { login, logout, getUserInfo } from '@/api/user'
import router from '@/router'

export const useUserStore = defineStore('user', {
  state: () => {
    const token = localStorage.getItem('token') || ''
    const userInfoStr = localStorage.getItem('userInfo')
    const userInfo = userInfoStr ? JSON.parse(userInfoStr) : {}
    return {
      token,
      userInfo,
      isAdmin: localStorage.getItem('isAdmin') === 'true',
    }
  },

  getters: {
    // token + 用户信息（后端 UserDTO 使用 id 字段）
    isLoggedIn: (state) => !!state.token && !!(state.userInfo?.id ?? state.userInfo?.userId),
  },

  actions: {
    async login(loginForm) {
      const res = await login(loginForm)
      const accessToken = res.data.accessToken
      const userInfo = res.data.user
      // 前台用户登录必须清掉后台标记，否则 Layout 仍认为 isAdmin 而不显示头像/购物车
      localStorage.removeItem('isAdmin')
      localStorage.removeItem('adminInfo')
      this.$patch({
        token: accessToken,
        userInfo: userInfo,
        isAdmin: false,
      })
      localStorage.setItem('token', accessToken)
      localStorage.setItem('userInfo', JSON.stringify(userInfo))
      if (res.data.refreshToken) {
        localStorage.setItem('refreshToken', res.data.refreshToken)
      }
      return res
    },

    async getUserInfo() {
      const res = await getUserInfo()
      this.userInfo = res.data
      localStorage.setItem('userInfo', JSON.stringify(this.userInfo))
      return res
    },

    async logout() {
      try {
        if (this.token) await logout()
      } catch (e) {
        console.error('退出失败', e)
      } finally {
        this.clearUser()
        router.push('/login')
      }
    },

    // ✅ 最终清理函数
    clearUser() {
      this.token = ''
      this.userInfo = {}
      this.isAdmin = false

      localStorage.removeItem('token')
      localStorage.removeItem('userInfo')
      localStorage.removeItem('isAdmin')
      localStorage.removeItem('refreshToken')
    },

    updateToken(newToken) {
      this.token = newToken
      localStorage.setItem('token', newToken)
    },
  },
})
