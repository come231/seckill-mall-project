import request from '@/utils/request'

export function login(data) {
  return request.post('/user/login', data)
}

export function register(data) {
  return request.post('/user/register', data)
}

/** 启动时校验会话：401 仅静默清登录态，不弹窗、不强制跳登录页（避免打扰浏览首页） */
export function getUserInfo() {
  return request.get('/user/info', { skipAuthHandling: true })
}

export function updatePassword(data) {
  return request.put('/user/password', null, { params: data })
}

export function logout() {
  return request.post('/user/logout')
}
