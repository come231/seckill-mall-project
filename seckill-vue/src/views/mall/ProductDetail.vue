<template>
  <div class="product-detail" v-if="product.id">
    <div class="product-main">
      <div class="product-image">
        <img :src="mainImgSrc" :alt="product.productName" @error="onMainImgError" />
      </div>
      <div class="product-info">
        <h1 class="product-name">{{ product.productName }}</h1>
        <p class="product-desc">{{ product.description || '精选好物，品质保证' }}</p>
        <div class="price-box">
          <div class="price-row">
            <span class="label">价格</span>
            <span class="price">¥{{ product.price }}</span>
          </div>
          <div v-if="product.seckillPrice" class="seckill-row">
            <span class="label">秒杀价</span>
            <span class="seckill-price">¥{{ product.seckillPrice }}</span>
            <el-tag type="danger" effect="dark" class="seckill-tag">限时秒杀</el-tag>
          </div>
        </div>
        <div class="stock-info">
          <span class="stock-label">库存</span>
          <span class="stock-value">{{ stockDisplay }}</span>
          <span v-if="stockInfo?.seckillStock != null" class="seckill-stock-hint"
            >秒杀配额 {{ stockInfo.seckillStock }}</span
          >
        </div>
        <div class="buy-section">
          <div class="quantity">
            <span class="label">数量</span>
            <el-input-number v-model="quantity" :min="1" :max="10" />
          </div>
          <div class="buy-buttons">
            <el-button type="danger" size="large" :loading="seckillLoading" @click="handleSeckill">
              {{
                seckillStatus === 'seckilling'
                  ? '抢购中...'
                  : seckillStatus === 'success'
                    ? '抢购成功'
                    : seckillStatus === 'failed'
                      ? '库存不足'
                      : '立即抢购'
              }}
            </el-button>
            <el-button type="warning" size="large" @click="handleAddToCart"> 加入购物车 </el-button>
          </div>
        </div>
      </div>
    </div>
    <div class="product-detail-info">
      <el-tabs>
        <el-tab-pane label="商品详情">
          <div class="detail-content">
            <p>{{ product.description || '暂无详情' }}</p>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
  <el-empty v-else description="商品不存在" />
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { addToCartApi } from '@/api/cart'
import { getProductDetail } from '@/api/product'
import { getStock } from '@/api/stock'
import { createOrder, getOrderStatusByOrderNo } from '@/api/order'
import { isUnauthorizedHandled } from '@/utils/request'
import { useUserStore } from '@/stores/user'
import { ElMessage, ElMessageBox } from 'element-plus'
import { resolveProductImage, onProductImgError } from '@/utils/image'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const product = ref({})
const stockInfo = ref(null)
const quantity = ref(1)
const loading = ref(false)
const seckillLoading = ref(false)
const seckillStatus = ref('')
let pollTimer = null

const mainImgSrc = computed(() => resolveProductImage(product.value.image, product.value.id))

const onMainImgError = (e) => onProductImgError(e, product.value.id)

const fetchProduct = async () => {
  try {
    const res = await getProductDetail(route.params.id)
    product.value = res.data
  } catch (e) {
    console.error('获取商品详情失败', e)
  }
}

const fetchStock = async () => {
  try {
    const res = await getStock(route.params.id)
    stockInfo.value = res.data
  } catch (e) {
    stockInfo.value = null
  }
}

const stockDisplay = computed(() => {
  if (!stockInfo.value) return '以结算时库存为准'
  const n = stockInfo.value.stockNum
  if (n == null) return '充足'
  return n > 20 ? '充足' : `${n} 件`
})

const handleSeckill = async () => {
  if (!userStore.token) {
    ElMessage.warning('请先登录')
    router.push('/login?redirect=' + route.fullPath)
    return
  }

  const userId = userStore.userInfo?.id
  if (!userId) {
    ElMessage.error('用户信息失效，请重新登录')
    userStore.logout()
    router.push('/login')
    return
  }

  try {
    await ElMessageBox.confirm(
      `确认抢购 ${product.value.productName} x ${quantity.value}？`,
      '确认订单',
      { confirmButtonText: '确认', cancelButtonText: '取消', type: 'info' }
    )

    seckillLoading.value = true
    seckillStatus.value = 'seckilling'
    const res = await createOrder({
      productId: product.value.id,
      num: quantity.value,
    })

    // 获取订单号，开始轮询订单状态
    const orderNo = res.data?.orderNo
    if (orderNo) {
      pollOrderStatus(orderNo)
    } else {
      ElMessage.error('订单创建失败')
      seckillLoading.value = false
      seckillStatus.value = ''
    }
  } catch (e) {
    if (e !== 'cancel' && !isUnauthorizedHandled(e)) {
      const msg = e?.msg || e?.message || '未知错误'
      ElMessage.error('抢购失败: ' + msg)
    }
    seckillLoading.value = false
    seckillStatus.value = ''
  }
}

// 轮询订单状态
const pollOrderStatus = (orderNo) => {
  let pollCount = 0
  const maxPollCount = 30 // 最多轮询30次

  pollTimer = setInterval(async () => {
    try {
      const res = await getOrderStatusByOrderNo(orderNo)
      const data = res.data
      const status = data.status

      if (status === 0) {
        // 待支付 - 库存足够，抢购成功
        clearInterval(pollTimer)
        seckillLoading.value = false
        seckillStatus.value = 'success'
        ElMessage.success('抢购成功！订单已创建')
        router.push('/order')
      } else if (status === 2) {
        // 已取消 - 库存不足
        clearInterval(pollTimer)
        seckillLoading.value = false
        seckillStatus.value = 'failed'
        ElMessage.warning('库存不足，抢购失败')
      } else if (pollCount >= maxPollCount) {
        // 轮询超时，跳转到订单页面查看
        clearInterval(pollTimer)
        seckillLoading.value = false
        seckillStatus.value = 'timeout'
        ElMessage.info('订单处理中，请稍后查看订单状态')
        router.push('/order')
      }

      pollCount++
    } catch (e) {
      console.error('查询订单状态失败', e)
      pollCount++
      if (pollCount >= maxPollCount) {
        clearInterval(pollTimer)
        seckillLoading.value = false
        seckillStatus.value = 'error'
        ElMessage.info('订单处理中，请稍后查看订单状态')
        router.push('/order')
      }
    }
  }, 1000) // 每秒轮询一次
}

const handleAddToCart = async () => {
  const token = localStorage.getItem('token')
  if (token) {
    try {
      await addToCartApi(product.value.id, quantity.value)
      window.dispatchEvent(new Event('cart-updated'))
      ElMessage.success('已添加到购物车')
    } catch (e) {
      console.error(e)
    }
    return
  }

  let cart = []
  const cartData = localStorage.getItem('cart')
  if (cartData) {
    try {
      cart = JSON.parse(cartData)
    } catch {
      cart = []
    }
  }
  const existingItem = cart.find((item) => item.productId === product.value.id)
  if (existingItem) {
    existingItem.quantity += quantity.value
  } else {
    cart.push({
      productId: product.value.id,
      productName: product.value.productName,
      price: product.value.price,
      image: product.value.image,
      description: product.value.description,
      quantity: quantity.value,
      maxBuy: 99,
    })
  }
  localStorage.setItem('cart', JSON.stringify(cart))
  window.dispatchEvent(new Event('cart-updated'))
  ElMessage.success('已添加到购物车')
}

onMounted(() => {
  fetchProduct()
  fetchStock()
})

onUnmounted(() => {
  if (pollTimer) {
    clearInterval(pollTimer)
  }
})
</script>

<style scoped>
.product-detail {
  background: white;
  border-radius: 20px;
  overflow: hidden;
  box-shadow: 0 12px 40px rgba(26, 26, 46, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.8);
}

.product-main {
  display: flex;
  padding: 30px;
  gap: 40px;
}

.product-image {
  width: 400px;
  height: 400px;
  flex-shrink: 0;
  border-radius: 16px;
  overflow: hidden;
  border: 1px solid var(--mall-border);
  background: var(--mall-surface-subtle);
  box-shadow: var(--mall-shadow-sm);
}

.product-image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.35s var(--mall-ease);
}

.product-image:hover img {
  transform: scale(1.04);
}

.product-info {
  flex: 1;
  min-width: 0;
}

.product-name {
  font-size: 24px;
  font-weight: 700;
  color: var(--mall-text-primary);
  margin-bottom: 10px;
  line-height: 1.35;
}

.product-desc {
  color: var(--mall-text-secondary);
  font-size: 14px;
  margin-bottom: 20px;
}

.price-box {
  background: linear-gradient(135deg, #fff1f2 0%, #fff7ed 100%);
  border: 1px solid rgba(244, 63, 94, 0.16);
  padding: 20px 22px;
  border-radius: 14px;
  margin-bottom: 20px;
}

.price-row,
.seckill-row {
  display: flex;
  align-items: center;
  gap: 16px;
}

.seckill-row {
  margin-top: 10px;
}

.label {
  color: var(--mall-text-muted);
  font-size: 14px;
  width: 52px;
}

.price {
  font-size: 24px;
  color: var(--mall-danger);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.seckill-price {
  font-size: 32px;
  color: var(--mall-danger);
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.seckill-tag {
  border-radius: 999px;
}

.stock-info {
  margin-bottom: 20px;
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 16px;
  background: var(--mall-surface-subtle);
  border: 1px solid var(--mall-border);
  border-radius: 12px;
  font-size: 14px;
}

.stock-label {
  color: var(--mall-text-muted);
}

.stock-value {
  color: var(--mall-text-primary);
  font-weight: 600;
}

.seckill-stock-hint {
  font-size: 12px;
  color: var(--mall-danger);
  background: rgba(225, 29, 72, 0.08);
  padding: 2px 10px;
  border-radius: 20px;
  font-weight: 500;
}

.buy-section {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.quantity {
  display: flex;
  align-items: center;
  gap: 16px;
}

.buy-buttons {
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
}

.buy-buttons .el-button {
  min-width: 148px;
  height: 44px;
  border-radius: 999px;
  font-weight: 600;
}

.product-detail-info {
  padding: 20px 30px 30px;
  border-top: 1px solid var(--mall-border);
}

.detail-content {
  padding: 20px 0;
  color: var(--mall-text-secondary);
  line-height: 1.8;
}

@media (max-width: 900px) {
  .product-main {
    flex-direction: column;
    padding: 20px;
  }

  .product-image {
    width: 100%;
    height: 300px;
  }
}
</style>
