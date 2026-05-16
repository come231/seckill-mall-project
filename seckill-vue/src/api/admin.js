import request from '@/utils/request'

export function adminLogin(data) {
  return request.post('/admin/login', null, { params: data })
}

export function getAdminInfo() {
  return request.get('/admin/info')
}

export function adminLogout() {
  return request.post('/admin/logout')
}

export function adminUpdatePassword(data) {
  return request.put('/admin/password', null, { params: data })
}

/** 网关日志分页（条件查询） */
export function getGatewayLogPage(params) {
  return request.get('/admin/gateway-log/page', { params })
}

export function deleteGatewayLog(id) {
  return request.delete(`/admin/gateway-log/${id}`)
}
