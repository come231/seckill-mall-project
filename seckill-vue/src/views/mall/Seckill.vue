<template>
  <div class="seckill-page">
    <div class="seckill-header">
      <div class="header-title">
        <h1>限时秒杀</h1>
        <p class="header-sub">每日限量好物直降 · 高并发实时抢购</p>
      </div>
      <div class="countdown">
        <span class="countdown-label">距本场结束</span>
        <div class="time-blocks">
          <span class="time-box">{{ countdownParts[0] }}</span>
          <span class="time-sep">:</span>
          <span class="time-box">{{ countdownParts[1] }}</span>
          <span class="time-sep">:</span>
          <span class="time-box">{{ countdownParts[2] }}</span>
        </div>
      </div>
    </div>

    <div class="seckill-list" v-if="products.length > 0">
      <div
        v-for="product in products"
        :key="product.id"
        class="seckill-card"
        @click="handleBuy(product)"
      >
        <div class="card-image">
          <img
            :src="productImg(product)"
            :alt="product.productName"
            @error="(e) => onProductImageErr(e, product)"
          />
          <div class="seckill-badge">限时秒杀</div>
        </div>
        <div class="card-content">
          <h3 class="product-name">{{ product.productName }}</h3>
          <div class="price-info">
            <span class="seckill-price">¥{{ product.seckillPrice || product.price }}</span>
            <span v-if="product.seckillPrice" class="original-price">¥{{ product.price }}</span>
          </div>
          <div class="progress-bar">
            <div class="progress" :style="{ width: getProgress(product) + '%' }"></div>
          </div>
          <p class="stock-text">已抢 {{ getProgress(product) }}%</p>
          <el-button type="danger" round class="buy-btn" @click.stop="handleBuy(product)">
            立即抢购
          </el-button>
        </div>
      </div>
    </div>
    <el-empty v-else description="暂无秒杀商品" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { getSeckillList } from '@/api/product'
import { resolveProductImage, onProductImgError } from '@/utils/image'

const router = useRouter()
const products = ref([])
const countdown = ref('00:00:00')
const countdownParts = computed(() => countdown.value.split(':'))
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

// 按商品 ID 与销量稳定计算已抢进度，避免每秒倒计时刷新时随机值导致进度条抖动
const getProgress = (product) => {
  const sold = Number(product?.num || 0)
  const seed = Number(product?.id || 1)
  return Math.min(96, Math.max(18, (sold * 7 + seed * 19) % 75 + 20))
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
  background: linear-gradient(125deg, #be123c 0%, #e11d48 48%, #fb7185 100%);
  border-radius: var(--mall-radius-lg);
  padding: 28px 32px;
  color: white;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
  margin-bottom: 26px;
  box-shadow: 0 14px 36px rgba(225, 29, 72, 0.28);
}

.seckill-header h1 {
  font-size: 28px;
  font-weight: 800;
  letter-spacing: 0.03em;
}

.header-sub {
  margin-top: 6px;
  font-size: 13px;
  opacity: 0.88;
}

.countdown {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 15px;
}

.countdown-label {
  opacity: 0.92;
  font-weight: 500;
}

.time-blocks {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.time-box {
  background: rgba(15, 23, 42, 0.28);
  backdrop-filter: blur(6px);
  border: 1px solid rgba(255, 255, 255, 0.2);
  padding: 6px 12px;
  border-radius: 10px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-variant-numeric: tabular-nums;
  font-size: 20px;
  font-weight: 800;
  min-width: 44px;
  text-align: center;
}

.time-sep {
  font-weight: 800;
  font-size: 18px;
  opacity: 0.85;
}

.seckill-list {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 20px;
}

.seckill-card {
  background: var(--mall-surface);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-md);
  overflow: hidden;
  cursor: pointer;
  transition:
    transform 0.25s var(--mall-ease),
    box-shadow 0.25s var(--mall-ease),
    border-color 0.25s;
  box-shadow: var(--mall-shadow-sm);
}

.seckill-card:hover {
  transform: translateY(-6px);
  border-color: rgba(225, 29, 72, 0.26);
  box-shadow: var(--mall-shadow-lg);
}

.card-image {
  position: relative;
  height: 186px;
  overflow: hidden;
  background: var(--mall-surface-subtle);
}

.card-image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.35s var(--mall-ease);
}

.seckill-card:hover .card-image img {
  transform: scale(1.06);
}

.seckill-badge {
  position: absolute;
  top: 10px;
  left: 10px;
  background: var(--mall-danger-grad);
  color: white;
  padding: 4px 12px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
  box-shadow: 0 4px 10px rgba(225, 29, 72, 0.3);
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
