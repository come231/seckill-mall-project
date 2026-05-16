import request from '@/utils/request'

/** 用户 ID 由网关/后端的登录 Token 解析，无需传 userId */
export function createOrder(params) {
  const { productId, num } = params
  return request.get('/order/create', { params: { productId, num } })
}

/** 购物车合并为一笔订单：lines 为 { productId, num }[] */
export function createCartOrder(lines) {
  return request.post('/order/create/cart', { lines })
}

export function getOrderDetail(id) {
  return request.get(`/order/${id}`)
}

export function getMyOrders(params) {
  return request.get('/order/my', { params })
}

export function getOrderStats() {
  return request.get('/order/stats')
}

export function cancelOrder(id) {
  return request.put(`/order/cancel/${id}`)
}

export function payOrder(id) {
  return request.post(`/order/pay/${id}`)
}

export function confirmOrder(id) {
  return request.post(`/order/confirm/${id}`)
}

/**
 * 根据订单号查询订单状态（用于抢购后轮询）
 */
export function getOrderStatusByOrderNo(orderNo) {
  return request.get('/order/status/by-order-no', { params: { orderNo } })
}

export function getAdminOrderList(params) {
  return request.get('/admin/order/list', { params })
}

export function deliverOrder(id) {
  return request.put(`/admin/order/deliver/${id}`)
}
