import request from '@/utils/request'

/** 购物车列表（登录态：Redis+DB；未登录请用 localStorage） */
export function getCartList() {
  return request.get('/cart/list')
}

export function getCartCount() {
  return request.get('/cart/count')
}

export function addToCartApi(productId, quantity) {
  return request.post('/cart/add', null, {
    params: { productId, quantity },
  })
}

export function updateCartQuantity(productId, quantity) {
  return request.put(`/cart/update/${productId}`, null, {
    params: { quantity },
  })
}

export function removeCartItem(productId) {
  return request.delete(`/cart/remove/${productId}`)
}

export function batchRemoveCartItems(productIds) {
  const q = productIds.map((id) => `productIds=${encodeURIComponent(id)}`).join('&')
  return request.delete(`/cart/batch-remove?${q}`)
}

export function clearCartApi() {
  return request.delete('/cart/clear')
}

/** 登录成功后：将本机 localStorage 中的行合并到服务端 */
export function batchImportLocalCart(lines) {
  return request.post('/cart/batch-import', lines)
}
