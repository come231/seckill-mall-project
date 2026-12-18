import request from '@/utils/request'

export function getProductList(params) {
  return request.get('/product/list', { params })
}

export function getProductDetail(id) {
  return request.get(`/product/${id}`)
}

export function getSeckillList() {
  return request.get('/product/seckill/list')
}

export function getTopSales(limit = 5) {
  return request.get('/product/top-sales', { params: { limit } })
}

export function getCategories() {
  return request.get('/product/categories')
}

export function addProduct(data) {
  return request.post('/admin/product/add', data)
}

export function updateProduct(data) {
  return request.put('/admin/product/update', data)
}

export function offlineProduct(id) {
  return request.put(`/admin/product/${id}/offline`)
}

export function onlineProduct(id) {
  return request.put(`/admin/product/${id}/online`)
}

export function deleteProduct(id) {
  return request.delete(`/admin/product/${id}`)
}

export function getAdminProductList(params) {
  return request.get('/admin/product/list', { params })
}
