import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { useUserStore } from '@/stores/user'

const request = axios.create({
  //生产环境
  baseURL: '/api',
  //baseURL: 'http://localhost:8000', //使用nginx反向代理，前端请求相对路径即可'/api',
  //正常直接转发到网关地址http://localhost:8000
  timeout: 10000,
})

/** 由拦截器写入，业务 catch 中若已统一处理登录失效则不再弹「Request failed...」 */
export function isUnauthorizedHandled(err) {
  return !!(err && err.__authHandled)
}

let handling401 = false

/**
 * 登录态失效：清空 Pinia + localStorage，提示并跳转登录（已在登录页则只清理不跳转）
 */
function handleSessionExpired({ silent = false } = {}) {
  const userStore = useUserStore()
  userStore.clearUser()

  const current = router.currentRoute.value
  const path = current?.path || ''
  if (path === '/login' || path === '/register' || path === '/admin/login') {
    return
  }

  if (!silent) {
    if (handling401) return
    handling401 = true
    ElMessage.error('登录已失效，请重新登录')
    const fullPath = current?.fullPath || '/'
    const adminSection = path.startsWith('/admin')
    const loginPath = adminSection ? '/admin/login' : '/login'
    router
      .replace({
        path: loginPath,
        query: fullPath && fullPath !== loginPath ? { redirect: fullPath } : undefined,
      })
      .finally(() => {
        setTimeout(() => {
          handling401 = false
        }, 400)
      })
  }
}

request.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('token')
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error)
)

request.interceptors.response.use(
  (response) => {
    const newToken = response.headers['x-new-token']
    if (newToken) {
      const userStore = useUserStore()
      userStore.updateToken(newToken)
      localStorage.setItem('token', newToken)
      window.dispatchEvent(new CustomEvent('token-refreshed', { detail: newToken }))
    }

    const res = response.data

    if (res.code !== 200) {
      if (res.code === 401) {
        handleSessionExpired({ silent: !!response.config?.skipAuthHandling })
        return Promise.reject({ __authHandled: true, msg: res.msg })
      }
      if (!response.config?.skipErrorToast) {
        ElMessage.error(res.msg || '请求失败')
      }
      return Promise.reject(res)
    }
    return res
  },
  (error) => {
    if (error.code === 'ERR_CANCELED') return Promise.reject(error)

    const status = error.response?.status
    const data = error.response?.data
    const skip = error.config?.skipAuthHandling

    if (status === 401 || data?.code === 401) {
      handleSessionExpired({ silent: !!skip })
      return Promise.reject({ __authHandled: true })
    }

    if (!error.config?.skipErrorToast) {
      ElMessage.error(error.message || '网络错误')
    }
    return Promise.reject(error)
  }
)

export default request
