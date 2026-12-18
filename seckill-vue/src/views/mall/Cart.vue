<template>
  <div class="cart-page">
    <h2 class="page-title">购物车</h2>
    <p class="page-sub">数量上限可在结算时以库存服务为准，此处单种商品最多 99 件。</p>

    <div v-if="cartList.length > 0" class="cart-content" v-loading="listLoading">
      <el-table :data="cartList" stripe @selection-change="handleSelectionChange">
        <el-table-column type="selection" width="55" />
        <el-table-column label="商品信息" min-width="300">
          <template #default="{ row }">
            <div class="product-info">
              <img
                :src="cartRowImg(row)"
                class="product-image"
                @error="(e) => onCartImgErr(e, row)"
              />
              <div class="product-detail">
                <div class="product-name">{{ row.productName }}</div>
                <div class="product-desc">{{ row.description || '精选好物' }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="单价" width="120">
          <template #default="{ row }">
            <span class="price">¥{{ row.price }}</span>
          </template>
        </el-table-column>
        <el-table-column label="数量" width="150">
          <template #default="{ row }">
            <el-input-number
              v-model="row.quantity"
              :min="1"
              :max="row.maxBuy || 99"
              size="small"
              @change="updateQuantity(row)"
            />
          </template>
        </el-table-column>
        <el-table-column label="小计" width="120">
          <template #default="{ row }">
            <span class="subtotal">¥{{ (row.price * row.quantity).toFixed(2) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button type="danger" text @click="removeFromCart(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="cart-footer">
        <div class="footer-left">
          <el-checkbox v-model="selectAll" @change="handleSelectAll">全选</el-checkbox>
          <el-button type="text" @click="clearSelected" :disabled="selectedItems.length === 0">
            批量删除
          </el-button>
        </div>
        <div class="footer-right">
          <div class="total-info">
            <span class="total-label">已选 {{ selectedItems.length }} 件商品，总计：</span>
            <span class="total-price">¥{{ totalPrice.toFixed(2) }}</span>
          </div>
          <el-button type="danger" size="large" :loading="checkoutLoading" @click="handleCheckout">
            {{
              seckillStatus === 'seckilling'
                ? '抢购中...'
                : seckillStatus === 'success'
                  ? '抢购成功'
                  : seckillStatus === 'failed'
                    ? '库存不足'
                    : '结算'
            }}
          </el-button>
        </div>
      </div>
    </div>

    <div v-else class="empty-cart">
      <el-empty description="购物车还是空的">
        <el-button type="primary" @click="$router.push('/')">去逛逛</el-button>
      </el-empty>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createCartOrder, getOrderStatusByOrderNo } from '@/api/order'
import { getCartList, updateCartQuantity, removeCartItem, batchRemoveCartItems } from '@/api/cart'
import { isUnauthorizedHandled } from '@/utils/request'
import { useUserStore } from '@/stores/user'
import { resolveProductImage, onProductImgError } from '@/utils/image'

const router = useRouter()
const userStore = useUserStore()
const cartList = ref([])
const selectedItems = ref([])
const selectAll = ref(false)
const checkoutLoading = ref(false)
const seckillStatus = ref('')
const listLoading = ref(false)
let pollTimer = null

const cartRowImg = (row) => resolveProductImage(row?.image, row?.productId)
const onCartImgErr = (e, row) => onProductImgError(e, row?.productId)

const isServerCart = () => !!userStore.token

const mapFromServer = (data) => {
  const list = data?.items || data?.data?.items || []
  if (!Array.isArray(list)) return []
  return list.map((item) => ({
    productId: item.productId,
    productName: item.productName,
    price: Number(item.price || 0),
    image: item.productImage,
    description: item.description,
    quantity: item.quantity,
    maxBuy: item.stockNum > 0 ? item.stockNum : 99,
  }))
}

// 未登录：localStorage；已登录：从服务端拉取
const loadCart = async () => {
  if (isServerCart()) {
    listLoading.value = true
    try {
      const res = await getCartList()
      const data = res.data
      cartList.value = mapFromServer({ items: data?.items || [] })
    } catch (e) {
      console.error('加载购物车', e)
      if (!isUnauthorizedHandled(e)) {
        ElMessage.error(e?.msg || e?.message || '加载失败')
      }
    } finally {
      listLoading.value = false
    }
    return
  }
  const cart = localStorage.getItem('cart')
  if (cart) {
    try {
      const raw = JSON.parse(cart)
      cartList.value = raw.map((item) => ({
        ...item,
        maxBuy: item.maxBuy || item.stock || 99,
      }))
    } catch {
      cartList.value = []
    }
  } else {
    cartList.value = []
  }
}

// 未登录时同步到本机
const saveLocalCart = () => {
  localStorage.setItem('cart', JSON.stringify(cartList.value))
  window.dispatchEvent(new Event('cart-updated'))
}

// 添加商品到购物车（子页面 ref 用）
const addToCart = (product, quantity = 1) => {
  const existingItem = cartList.value.find((item) => item.productId === product.id)

  if (existingItem) {
    existingItem.quantity += quantity
  } else {
    cartList.value.push({
      productId: product.id,
      productName: product.productName,
      price: product.price,
      image: product.image,
      description: product.description,
      quantity: quantity,
      maxBuy: 99,
    })
  }
  if (!isServerCart()) {
    saveLocalCart()
  }
  ElMessage.success('已添加到购物车')
}

// 更新数量
const updateQuantity = async (item) => {
  if (isServerCart()) {
    try {
      await updateCartQuantity(item.productId, item.quantity)
    } catch (e) {
      await loadCart()
    }
  } else {
    saveLocalCart()
  }
}

// 从购物车删除
const removeFromCart = async (item) => {
  try {
    await ElMessageBox.confirm('确认从购物车删除该商品？', '提示', { type: 'warning' })
    if (isServerCart()) {
      await removeCartItem(item.productId)
      await loadCart()
    } else {
      cartList.value = cartList.value.filter((i) => i.productId !== item.productId)
      saveLocalCart()
    }
    ElMessage.success('已删除')
  } catch (e) {
    // 用户取消
  }
}

// 全选
const handleSelectAll = (val) => {
  if (val) {
    selectedItems.value = [...cartList.value]
  } else {
    selectedItems.value = []
  }
}

// 选择变化
const handleSelectionChange = (selection) => {
  selectedItems.value = selection
}

// 批量删除
const clearSelected = async () => {
  try {
    await ElMessageBox.confirm(`确认删除选中的 ${selectedItems.value.length} 件商品？`, '提示', {
      type: 'warning',
    })
    const selectedIds = selectedItems.value.map((item) => item.productId)
    if (isServerCart()) {
      await batchRemoveCartItems(selectedIds)
      await loadCart()
    } else {
      cartList.value = cartList.value.filter((item) => !selectedIds.includes(item.productId))
      saveLocalCart()
    }
    selectedItems.value = []
    ElMessage.success('批量删除成功')
  } catch (e) {
    // 用户取消
  }
}

// 计算总价
const totalPrice = computed(() => {
  return selectedItems.value.reduce((sum, item) => sum + item.price * item.quantity, 0)
})

// 结算
const handleCheckout = async () => {
  if (selectedItems.value.length === 0) {
    ElMessage.warning('请选择要结算的商品')
    return
  }

  if (!userStore.token) {
    try {
      await ElMessageBox.confirm(
        '结算需要先登录。登录后，本机购物车中的商品会自动合并到您的账户购物车。',
        '需要登录',
        { confirmButtonText: '去登录', cancelButtonText: '取消', type: 'info' }
      )
    } catch {
      return
    }
    router.push({ path: '/login', query: { redirect: '/cart' } })
    return
  }

  // 检查用户ID是否存在
  const userId = userStore.userInfo?.id
  if (!userId) {
    ElMessage.error('用户信息失效，请重新登录')
    userStore.logout()
    router.push('/login')
    return
  }

  checkoutLoading.value = true
  seckillStatus.value = 'seckilling'
  try {
    await ElMessageBox.confirm(
      `确认结算 ${selectedItems.value.length} 件商品，总计 ¥${totalPrice.value.toFixed(2)}？`,
      '确认订单',
      { confirmButtonText: '确认', cancelButtonText: '取消', type: 'info' }
    )

    const lines = selectedItems.value.map((item) => ({
      productId: item.productId,
      num: item.quantity,
    }))
    const res = await createCartOrder(lines)
    console.log('购物车订单创建响应:', res)
    const orderNo = res.data?.orderNo
    if (orderNo) {
      await pollOrderStatuses([{ orderNo, productName: '订单' }], [])
    } else {
      ElMessage.error(res.msg || '订单创建失败')
      seckillStatus.value = 'failed'
    }
  } catch (e) {
    if (e !== 'cancel' && !isUnauthorizedHandled(e)) {
      const msg = e?.msg || e?.message || '未知错误'
      ElMessage.error('结算失败: ' + msg)
    }
    seckillStatus.value = ''
  } finally {
    checkoutLoading.value = false
  }
}

// 轮询订单状态
const pollOrderStatuses = async (orderNos, failedProducts = []) => {
  let pollCount = 0
  const maxPollCount = 30
  const processedOrders = new Set() // 已处理的订单

  return new Promise((resolve) => {
    pollTimer = setInterval(async () => {
      try {
        let allResolved = true
        let hasFailed = false

        for (const orderInfo of orderNos) {
          if (processedOrders.has(orderInfo.orderNo)) {
            continue
          }

          const res = await getOrderStatusByOrderNo(orderInfo.orderNo)
          const data = res.data
          const status = data.status

          if (status === 0) {
            // 待支付 - 库存足够，标记为已处理
            processedOrders.add(orderInfo.orderNo)
          } else if (status === 2) {
            // 已取消 - 库存不足
            hasFailed = true
            failedProducts.push(orderInfo.productName)
            processedOrders.add(orderInfo.orderNo)
          } else {
            // 其他状态，还在处理中
            allResolved = false
          }
        }

        if (allResolved || pollCount >= maxPollCount) {
          // 所有订单都已确定状态或超时
          clearInterval(pollTimer)
          checkoutLoading.value = false

          const selectedIds = selectedItems.value.map((item) => item.productId)
          const orderOk = allResolved && !hasFailed
          if (orderOk && selectedIds.length > 0) {
            if (isServerCart()) {
              try {
                await batchRemoveCartItems(selectedIds)
              } catch (e) {
                console.warn('结算后清理购物车未完全成功，可稍后在购物车中手动删除', e)
              }
              await loadCart()
            } else {
              cartList.value = cartList.value.filter((item) => !selectedIds.includes(item.productId))
              saveLocalCart()
            }
          } else if (isServerCart() && (hasFailed || (pollCount >= maxPollCount && !allResolved))) {
            await loadCart()
          }

          selectedItems.value = []

          if (hasFailed) {
            seckillStatus.value = 'failed'
            if (failedProducts.length > 0) {
              ElMessage.warning('部分商品库存不足，请查看订单')
            }
          } else if (pollCount >= maxPollCount && !allResolved) {
            seckillStatus.value = 'timeout'
            ElMessage.info('订单处理中，请稍后查看订单状态')
          } else {
            seckillStatus.value = 'success'
            ElMessage.success('订单创建成功')
          }

          router.push('/order')
          resolve()
        }

        pollCount++
      } catch (e) {
        console.error('查询订单状态失败', e)
        pollCount++
        if (pollCount >= maxPollCount) {
          clearInterval(pollTimer)
          checkoutLoading.value = false
          seckillStatus.value = 'timeout'
          ElMessage.info('订单处理中，请稍后查看订单状态')
          if (isServerCart()) {
            await loadCart()
          }
          selectedItems.value = []
          router.push('/order')
          resolve()
        }
      }
    }, 1000)
  })
}

// 暴露方法给其他组件
defineExpose({
  addToCart,
})

const onCartUpdated = () => {
  if (!isServerCart()) {
    loadCart()
  }
}

onMounted(() => {
  loadCart()
  window.addEventListener('cart-updated', onCartUpdated)
})

watch(
  () => userStore.token,
  () => {
    loadCart()
  }
)

onUnmounted(() => {
  window.removeEventListener('cart-updated', onCartUpdated)
  if (pollTimer) {
    clearInterval(pollTimer)
  }
})
</script>

<style scoped>
.cart-page {
  background: white;
  border-radius: 20px;
  padding: 28px;
  min-height: 400px;
  box-shadow: 0 12px 40px rgba(26, 26, 46, 0.06);
}

.page-title {
  font-size: 22px;
  color: #1a1a2e;
  margin: 0 0 8px 0;
  font-weight: 700;
}

.page-sub {
  font-size: 13px;
  color: #909399;
  margin: 0 0 20px 0;
}

.product-info {
  display: flex;
  align-items: center;
  gap: 12px;
}

.product-image {
  width: 60px;
  height: 60px;
  border-radius: 8px;
  object-fit: cover;
}

.product-detail {
  flex: 1;
}

.product-name {
  font-size: 14px;
  color: #303133;
  margin-bottom: 4px;
}

.product-desc {
  font-size: 12px;
  color: #909399;
}

.price {
  color: #f56c6c;
  font-weight: bold;
}

.subtotal {
  color: #f56c6c;
  font-size: 16px;
  font-weight: bold;
}

.cart-footer {
  margin-top: 22px;
  padding: 18px 22px;
  background: rgba(248, 250, 252, 0.94);
  backdrop-filter: blur(10px);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-md);
  box-shadow: var(--mall-shadow-md);
  position: sticky;
  bottom: 16px;
  z-index: 10;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
}

.footer-left {
  display: flex;
  align-items: center;
  gap: 18px;
}

.footer-right {
  display: flex;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
}

.total-info {
  display: flex;
  align-items: baseline;
}

.total-label {
  color: var(--mall-text-secondary);
  font-size: 14px;
}

.total-price {
  font-size: 24px;
  color: var(--mall-danger);
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  margin-left: 8px;
}

.empty-cart {
  display: flex;
  justify-content: center;
  align-items: center;
  min-height: 400px;
}
</style>
