import request from '@/utils/request'

export function getStockList() {
  return request.get('/stock/list')
}

export function getStock(productId) {
  return request.get(`/stock/${productId}`)
}
