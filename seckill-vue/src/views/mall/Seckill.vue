<template>
  <div class="seckill-page">
    <div class="seckill-header">
      <h1>限时秒杀</h1>
      <div class="countdown">
        <span>距离结束还剩：</span>
        <span class="time">{{ countdown }}</span>
      </div>
    </div>

    <div class="seckill-list" v-if="products.length > 0">
      <div v-for="product in products" :key="product.id" class="seckill-card">
        <div class="card-image">
          <img
            :src="productImg(product)"
            :alt="product.productName"
            @error="(e) => onProductImageErr(e, product)"
          />
          <div class="seckill-badge">秒杀</div>
        </div>
        <div class="card-content">
          <h3 class="product-name">{{ product.productName }}</h3>
          <div class="price-info">
            <span class="seckill-price">¥{{ product.seckillPrice || product.price }}</span>
            <span class="original-price">¥{{ product.price }}</span>
          </div>
          <div class="progress-bar">
            <div class="progress" :style="{ width: getProgress(product) + '%' }"></div>
          </div>
          <p class="stock-text">已抢 {{ Math.floor(Math.random() * 80 + 10) }}%</p>
          <el-button type="danger" class="buy-btn" @click="handleBuy(product)">
            立即抢购
          </el-button>
        </div>
      </div>
    </div>
    <el-empty v-else description="暂无秒杀商品" />
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { getSeckillList } from '@/api/product'
import { resolveProductImage, onProductImgError } from '@/utils/image'

const router = useRouter()
const products = ref([])
const countdown = ref('00:00:00')
let timer = null

const productImg = (p) => resolveProductImage(p?.image, p?.id)
const onProductImageErr = (e, p) => onProductImgError(e, p?.id)

const fetchProducts = async () => {
  try {
    const res = await getSeckillList()
    products.value = res.data || []
  } catch (e) {
    console.error('获取秒杀商品失败', e)
  }
}

const updateCountdown = () => {
  const now = new Date()
  const end = new Date()
  end.setHours(23, 59, 59, 999)

  const diff = end - now
  if (diff <= 0) {
    countdown.value = '00:00:00'
    return
  }

  const hours = Math.floor(diff / (1000 * 60 * 60))
  const minutes = Math.floor((diff % (1000 * 60 * 60)) / (1000 * 60))
  const seconds = Math.floor((diff % (1000 * 60)) / 1000)

  countdown.value = `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`
}

const getProgress = (product) => {
  return Math.floor(Math.random() * 80 + 10)
}

const handleBuy = (product) => {
  router.push(`/product/${product.id}`)
}

onMounted(() => {
  fetchProducts()
  updateCountdown()
  timer = setInterval(updateCountdown, 1000)
})

onUnmounted(() => {
  if (timer) clearInterval(timer)
})
</script>

<style scoped>
.seckill-page {
  padding-bottom: 40px;
}

.seckill-header {
  background: linear-gradient(120deg, #cf1322 0%, #ff4d4f 40%, #ff7875 100%);
  border-radius: 20px;
  padding: 28px 32px;
  color: white;
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 28px;
  box-shadow: 0 16px 48px rgba(207, 19, 34, 0.35);
}

.seckill-header h1 {
  font-size: 28px;
}

.countdown {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 16px;
}

.time {
  background: rgba(0, 0, 0, 0.2);
  padding: 8px 16px;
  border-radius: 6px;
  font-family: monospace;
  font-size: 20px;
  font-weight: bold;
}

.seckill-list {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 20px;
}

.seckill-card {
  background: white;
  border-radius: 18px;
  overflow: hidden;
  transition:
    transform 0.25s ease,
    box-shadow 0.25s ease;
  box-shadow: 0 8px 28px rgba(26, 26, 46, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.9);
}

.seckill-card:hover {
  transform: translateY(-6px);
  box-shadow: 0 20px 40px rgba(26, 26, 46, 0.12);
}

.card-image {
  position: relative;
  height: 180px;
  overflow: hidden;
}

.card-image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.seckill-badge {
  position: absolute;
  top: 10px;
  left: 10px;
  background: linear-gradient(135deg, #ff6b6b 0%, #ee5a24 100%);
  color: white;
  padding: 4px 12px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: bold;
}

.card-content {
  padding: 16px;
}

.product-name {
  font-size: 16px;
  color: #303133;
  margin-bottom: 10px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.price-info {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 12px;
}

.seckill-price {
  font-size: 22px;
  font-weight: bold;
  color: #f56c6c;
}

.original-price {
  font-size: 14px;
  color: #909399;
  text-decoration: line-through;
}

.progress-bar {
  height: 6px;
  background: #f5f7fa;
  border-radius: 3px;
  overflow: hidden;
  margin-bottom: 8px;
}

.progress {
  height: 100%;
  background: linear-gradient(90deg, #ff6b6b 0%, #ee5a24 100%);
  border-radius: 3px;
  transition: width 0.3s;
}

.stock-text {
  font-size: 12px;
  color: #909399;
  margin-bottom: 12px;
}

.buy-btn {
  width: 100%;
}

@media (max-width: 992px) {
  .seckill-list {
    grid-template-columns: repeat(3, 1fr);
  }
}

@media (max-width: 768px) {
  .seckill-list {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
