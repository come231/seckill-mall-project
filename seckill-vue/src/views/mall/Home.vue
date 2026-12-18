<template>
  <div class="home-page">
    <div class="page-container">
      <div class="left-sidebar">
        <div class="activity-card">
          <h3>🔥 限时秒杀</h3>
          <p>每日精选好物</p>
          <el-button type="danger" size="small" @click="$router.push('/seckill')"
            >立即参与</el-button
          >
        </div>
        <div class="activity-card">
          <h3>🎁 新人专享</h3>
          <p>注册送100积分</p>
          <el-button type="warning" size="small" @click="$router.push('/register')"
            >立即注册</el-button
          >
        </div>
        <div class="activity-card">
          <h3>💎 VIP特权</h3>
          <p>会员9折优惠</p>
          <el-button type="primary" size="small">了解更多</el-button>
        </div>
      </div>

      <div class="main-content">
        <div class="hero-section">
          <el-carousel height="300px" :interval="5000">
            <el-carousel-item v-for="item in bannerItems" :key="item.id">
              <div class="banner-item" :style="{ background: item.bg }">
                <div class="banner-content">
                  <h2>{{ item.title }}</h2>
                  <p>{{ item.desc }}</p>
                  <el-button type="danger" size="large" round @click="$router.push(item.link)">
                    {{ item.btnText }}
                  </el-button>
                </div>
              </div>
            </el-carousel-item>
          </el-carousel>
        </div>

        <div class="top-sales-section" v-if="topProducts.length > 0">
          <div class="section-header">
            <h2>
              <el-icon><Trophy /></el-icon> 热销榜单 TOP 5
            </h2>
          </div>
          <div class="top-sales-list">
            <div
              v-for="(item, index) in topProducts"
              :key="item.id"
              class="top-sales-item"
              @click="$router.push(`/product/${item.id}`)"
            >
              <div class="rank" :class="'rank-' + (index + 1)">{{ index + 1 }}</div>
              <img
                :src="productImg(item)"
                :alt="item.productName"
                class="item-image"
                @error="(e) => onProductImageErr(e, item)"
              />
              <div class="item-info">
                <h4>{{ item.productName }}</h4>
                <div class="item-price">
                  <span class="price">¥{{ item.price }}</span>
                  <span class="sales">已售 {{ item.num || 0 }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div class="category-section" v-if="categories.length > 0">
          <div class="category-list">
            <el-button
              :type="selectedCategoryId === null ? 'primary' : 'default'"
              round
              @click="selectCategory(null)"
            >
              全部
            </el-button>
            <el-button
              v-for="cat in categories"
              :key="cat.id"
              :type="selectedCategoryId === cat.id ? 'primary' : 'default'"
              round
              @click="selectCategory(cat.id)"
            >
              {{ cat.categoryName }}
            </el-button>
          </div>
        </div>

        <div class="section">
          <div class="section-header">
            <h2>
              <el-icon><Goods /></el-icon> {{ selectedCategoryName || '热门商品' }}
            </h2>
          </div>
          <div class="product-grid" v-if="products.length > 0">
            <div
              v-for="product in products"
              :key="product.id"
              class="product-card"
              @click="$router.push(`/product/${product.id}`)"
            >
              <div class="product-image">
                <img
                  :src="productImg(product)"
                  :alt="product.productName"
                  @error="(e) => onProductImageErr(e, product)"
                />
                <div v-if="product.seckillPrice" class="seckill-tag">
                  <el-icon><Lightning /></el-icon> 秒杀
                </div>
              </div>
              <div class="product-info">
                <h3 class="product-name">{{ product.productName }}</h3>
                <p class="product-desc">{{ product.description || '精选好物' }}</p>
                <div class="product-meta">
                  <div class="product-price">
                    <span class="current-price">¥{{ product.price }}</span>
                  </div>
                  <div class="product-sales">已售 {{ product.num || 0 }}</div>
                </div>
              </div>
            </div>
          </div>
          <el-empty v-else description="暂无商品" />
        </div>
      </div>

      <div class="right-sidebar">
        <div class="notice-card">
          <h3>📢 公告</h3>
          <div class="notice-list">
            <div class="notice-item" v-for="notice in notices" :key="notice.id">
              <span class="notice-dot"></span>
              {{ notice.title }}
            </div>
          </div>
        </div>
        <div class="stats-card">
          <h3>📊 今日数据</h3>
          <div class="stat-item">
            <span class="stat-value">{{ stats.orders }}</span>
            <span class="stat-label">订单数</span>
          </div>
          <div class="stat-item">
            <span class="stat-value">{{ stats.users }}</span>
            <span class="stat-label">用户数</span>
          </div>
          <div class="stat-item">
            <span class="stat-value">{{ stats.sales }}</span>
            <span class="stat-label">销售额</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { getProductList, getTopSales, getCategories } from '@/api/product'
import { getSystemNotices } from '@/api/notice'
import { Lightning, Goods, Trophy } from '@element-plus/icons-vue'
import { resolveProductImage, onProductImgError } from '@/utils/image'

const products = ref([])
const topProducts = ref([])
const categories = ref([])
const notices = ref([])
const selectedCategoryId = ref(null)

const productImg = (p) => resolveProductImage(p?.image, p?.id)
const onProductImageErr = (e, p) => onProductImgError(e, p?.id)

const stats = ref({
  orders: 1280,
  users: 3560,
  sales: '¥89.6万',
})

const bannerItems = [
  {
    id: 1,
    title: '🔥 限时秒杀',
    desc: 'iPhone 15 Pro Max 低至8999元',
    btnText: '立即抢购',
    link: '/seckill',
    bg: 'linear-gradient(135deg, #ff6b6b 0%, #ee5a24 100%)',
  },
  {
    id: 2,
    title: '🎁 新人专享',
    desc: '注册即送100积分，首单再送50积分',
    btnText: '立即注册',
    link: '/register',
    bg: 'linear-gradient(135deg, #667eea 0%, #764ba2 100%)',
  },
  {
    id: 3,
    title: '💎 VIP会员',
    desc: '会员专享9折优惠，更多特权等你解锁',
    btnText: '了解详情',
    link: '/',
    bg: 'linear-gradient(135deg, #f093fb 0%, #f5576c 100%)',
  },
]

const selectedCategoryName = computed(() => {
  if (!selectedCategoryId.value) return ''
  const cat = categories.value.find((c) => c.id === selectedCategoryId.value)
  return cat ? cat.categoryName : ''
})

const fetchProducts = async () => {
  try {
    const params = { page: 1, size: 8 }
    if (selectedCategoryId.value) {
      params.categoryId = selectedCategoryId.value
    }
    const res = await getProductList(params)
    products.value = res.data.records || res.data || []
  } catch (e) {
    console.error('获取商品列表失败', e)
    products.value = []
  }
}

const fetchTopSales = async () => {
  try {
    const res = await getTopSales(5)
    topProducts.value = res.data || []
  } catch (e) {
    console.error('获取热销商品失败', e)
    topProducts.value = []
  }
}

const fetchCategories = async () => {
  try {
    const res = await getCategories()
    categories.value = res.data || []
  } catch (e) {
    console.error('获取分类失败', e)
    categories.value = []
  }
}

const fetchNotices = async () => {
  try {
    const res = await getSystemNotices({ page: 1, size: 5 })
    const data = res.data
    notices.value = (data?.records ?? data ?? []).slice(0, 5)
  } catch (e) {
    console.error('获取公告失败', e)
    notices.value = []
  }
}

const selectCategory = (catId) => {
  selectedCategoryId.value = catId
  fetchProducts()
}

onMounted(() => {
  fetchProducts()
  fetchTopSales()
  fetchCategories()
  fetchNotices()
})
</script>

<style scoped>
.home-page {
  padding-bottom: 24px;
}

.page-container {
  display: flex;
  gap: 20px;
  align-items: flex-start;
}

.left-sidebar,
.right-sidebar {
  width: 210px;
  flex-shrink: 0;
  position: sticky;
  top: 86px;
}

.main-content {
  flex: 1;
  min-width: 0;
}

.activity-card {
  background: var(--mall-surface);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-md);
  padding: 18px;
  margin-bottom: 14px;
  box-shadow: var(--mall-shadow-sm);
  transition: transform 0.24s var(--mall-ease), box-shadow 0.24s var(--mall-ease);
}

.activity-card:hover {
  transform: translateY(-3px);
  box-shadow: var(--mall-shadow-md);
}

.activity-card h3 {
  font-size: 15px;
  font-weight: 700;
  color: var(--mall-text-primary);
  margin-bottom: 6px;
}

.activity-card p {
  font-size: 13px;
  color: var(--mall-text-muted);
  margin-bottom: 12px;
}

.hero-section {
  margin-bottom: 20px;
  border-radius: var(--mall-radius-lg);
  overflow: hidden;
  box-shadow: var(--mall-shadow-md);
}

.banner-item {
  height: 300px;
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
  overflow: hidden;
}

.banner-item::after {
  content: '';
  position: absolute;
  inset: 0;
  background: radial-gradient(circle at 80% 20%, rgba(255, 255, 255, 0.22), transparent 55%);
  pointer-events: none;
}

.banner-content {
  text-align: center;
  color: white;
  padding: 0 24px;
  position: relative;
  z-index: 1;
}

.banner-content h2 {
  font-size: 34px;
  font-weight: 800;
  letter-spacing: 0.02em;
  margin-bottom: 10px;
  text-shadow: 0 4px 16px rgba(0, 0, 0, 0.18);
}

.banner-content p {
  font-size: 16px;
  margin-bottom: 22px;
  opacity: 0.94;
}

.top-sales-section {
  background: var(--mall-surface);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-lg);
  padding: 20px 22px;
  margin-bottom: 20px;
  box-shadow: var(--mall-shadow-sm);
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}

.section-header h2 {
  font-size: 18px;
  font-weight: 700;
  color: var(--mall-text-primary);
  display: flex;
  align-items: center;
  gap: 8px;
}

.section-header h2 .el-icon {
  color: var(--mall-danger);
}

.top-sales-list {
  display: flex;
  gap: 14px;
  overflow-x: auto;
  padding: 2px 2px 10px;
}

.top-sales-item {
  flex-shrink: 0;
  width: 176px;
  background: var(--mall-surface-subtle);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-md);
  padding: 12px;
  cursor: pointer;
  transition: all 0.25s var(--mall-ease);
  position: relative;
}

.top-sales-item:hover {
  transform: translateY(-4px);
  background: var(--mall-surface);
  box-shadow: var(--mall-shadow-md);
}

.rank {
  position: absolute;
  top: 10px;
  left: 10px;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: #64748b;
  color: white;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.2);
  z-index: 2;
}

.rank-1 {
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
}
.rank-2 {
  background: linear-gradient(135deg, #94a3b8 0%, #64748b 100%);
}
.rank-3 {
  background: linear-gradient(135deg, #d97706 0%, #92400e 100%);
}

.item-image {
  width: 100%;
  height: 118px;
  object-fit: cover;
  border-radius: 10px;
  margin-bottom: 10px;
  display: block;
}

.item-info h4 {
  font-size: 14px;
  font-weight: 600;
  color: var(--mall-text-primary);
  margin-bottom: 6px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.item-price {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 6px;
}

.item-price .price {
  font-size: 17px;
  font-weight: 700;
  color: var(--mall-danger);
  font-variant-numeric: tabular-nums;
}

.item-price .sales {
  font-size: 12px;
  color: var(--mall-text-muted);
}

.category-section {
  margin-bottom: 18px;
}

.category-list {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.section {
  background: var(--mall-surface);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-lg);
  padding: 20px 22px;
  box-shadow: var(--mall-shadow-sm);
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
}

.product-card {
  background: var(--mall-surface);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-md);
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.25s var(--mall-ease), box-shadow 0.25s var(--mall-ease), border-color 0.25s;
}

.product-card:hover {
  transform: translateY(-5px);
  border-color: rgba(79, 70, 229, 0.24);
  box-shadow: var(--mall-shadow-md);
}

.product-image {
  position: relative;
  height: 160px;
  overflow: hidden;
  background: var(--mall-surface-subtle);
}

.product-image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.35s var(--mall-ease);
}

.product-card:hover .product-image img {
  transform: scale(1.06);
}

.seckill-tag {
  position: absolute;
  top: 10px;
  left: 10px;
  background: var(--mall-danger-grad);
  color: white;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 3px;
  box-shadow: 0 4px 10px rgba(225, 29, 72, 0.3);
}

.product-info {
  padding: 14px;
}

.product-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--mall-text-primary);
  margin-bottom: 5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.product-desc {
  font-size: 12px;
  color: var(--mall-text-muted);
  margin-bottom: 10px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.product-meta {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
}

.current-price {
  font-size: 18px;
  font-weight: 700;
  color: var(--mall-danger);
  font-variant-numeric: tabular-nums;
}

.product-sales {
  font-size: 12px;
  color: var(--mall-text-muted);
}

.notice-card,
.stats-card {
  background: var(--mall-surface);
  border: 1px solid var(--mall-border);
  border-radius: var(--mall-radius-md);
  padding: 18px;
  margin-bottom: 14px;
  box-shadow: var(--mall-shadow-sm);
}

.notice-card h3,
.stats-card h3 {
  font-size: 15px;
  font-weight: 700;
  color: var(--mall-text-primary);
  margin-bottom: 12px;
}

.notice-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.notice-item {
  font-size: 13px;
  color: var(--mall-text-secondary);
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  transition: color 0.2s;
}

.notice-item:hover {
  color: var(--mall-primary);
}

.notice-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--mall-primary);
  flex-shrink: 0;
}

.stat-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 0;
  border-bottom: 1px solid var(--mall-border);
}

.stat-item:last-child {
  border-bottom: none;
  padding-bottom: 0;
}

.stat-value {
  font-size: 17px;
  font-weight: 700;
  color: var(--mall-danger);
  font-variant-numeric: tabular-nums;
}

.stat-label {
  font-size: 13px;
  color: var(--mall-text-muted);
}

@media (max-width: 1200px) {
  .left-sidebar,
  .right-sidebar {
    display: none;
  }

  .product-grid {
    grid-template-columns: repeat(3, 1fr);
  }
}

@media (max-width: 768px) {
  .banner-content h2 {
    font-size: 24px;
  }

  .banner-content p {
    font-size: 14px;
  }

  .product-grid {
    grid-template-columns: repeat(2, 1fr);
    gap: 12px;
  }
}
</style>
