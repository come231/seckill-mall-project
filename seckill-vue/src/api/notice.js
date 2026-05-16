import request from '@/utils/request'

export function getSystemNotices(params) {
  return request.get('/notice/system', { params })
}

export function getMyNotices(params) {
  return request.get('/notice/my', { params })
}

export function getSystemUnreadCount() {
  return request.get('/notice/unread/system/count', { skipErrorToast: true })
}

export function markAsRead(id) {
  return request.put(`/notice/read/${id}`)
}

export function markAllAsRead() {
  return request.put('/notice/read/all')
}

export function markAllSystemAsRead() {
  return request.put('/notice/read/system/all')
}

export function getUnreadCount() {
  return request.get('/notice/unread/count', { skipErrorToast: true })
}

export function getAdminNoticeList(params) {
  return request.get('/admin/notice/list', { params })
}

export function sendNotice(data) {
  return request.post('/admin/notice/send', data)
}

export function deleteNotice(id) {
  return request.delete(`/admin/notice/${id}`)
}
