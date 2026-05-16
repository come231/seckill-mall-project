<template>
  <div class="admin-stock">
    <el-card class="stock-card">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <el-icon class="header-icon"><Box /></el-icon>
            <span class="header-title">库存管理</span>
          </div>
          <div class="header-right">
            <el-button type="primary" :icon="Refresh" @click="fetchStocks">刷新数据</el-button>
          </div>
        </div>
      </template>

      <el-table :data="stocks" v-loading="loading" stripe class="stock-table">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="productId" label="商品ID" width="120" />
        <el-table-column prop="stockNum" label="普通库存" min-width="120">
          <template #default="{ row }">
            <div class="stock-cell">
              <span class="stock-value">{{ row.stockNum || 0 }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="seckillStock" label="秒杀库存" min-width="120">
          <template #default="{ row }">
            <div class="stock-cell">
              <el-tag type="danger" effect="dark">{{ row.seckillStock || 0 }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="updateTime" label="更新时间" width="180" />
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button type="success" size="small" text @click="openAddStockDialog(row)">
              <el-icon><Plus /></el-icon> 进货
            </el-button>
            <el-button type="warning" size="small" text @click="openAddSeckillDialog(row)">
              <el-icon><Lightning /></el-icon> 秒杀库存
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 进货弹窗 -->
    <el-dialog v-model="addStockVisible" title="增加库存（进货）" width="400px">
      <el-form :model="stockForm" label-width="100px">
        <el-form-item label="商品ID">
          <el-input v-model="stockForm.productId" disabled />
        </el-form-item>
        <el-form-item label="当前库存">
          <el-input :value="currentStock" disabled />
        </el-form-item>
        <el-form-item label="增加数量">
          <el-input-number v-model="stockForm.num" :min="1" :max="10000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addStockVisible = false">取消</el-button>
        <el-button type="primary" @click="addStock" :loading="submitting">确定</el-button>
      </template>
    </el-dialog>

    <!-- 增加秒杀库存弹窗 -->
    <el-dialog v-model="addSeckillVisible" title="增加秒杀库存" width="400px">
      <el-form :model="stockForm" label-width="100px">
        <el-form-item label="商品ID">
          <el-input v-model="stockForm.productId" disabled />
        </el-form-item>
        <el-form-item label="当前秒杀库存">
          <el-input :value="currentSeckillStock" disabled />
        </el-form-item>
        <el-form-item label="增加数量">
          <el-input-number v-model="stockForm.num" :min="1" :max="10000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addSeckillVisible = false">取消</el-button>
        <el-button type="warning" @click="addSeckillStock" :loading="submitting">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import request from '@/utils/request'
import { ElMessage } from 'element-plus'
import { Refresh, Box, Plus, Lightning } from '@element-plus/icons-vue'

const stocks = ref([])
const loading = ref(false)
const addStockVisible = ref(false)
const addSeckillVisible = ref(false)
const submitting = ref(false)
const currentStock = ref(0)
const currentSeckillStock = ref(0)

const stockForm = reactive({
  productId: null,
  num: 1,
})

const fetchStocks = async () => {
  loading.value = true
  try {
    const res = await request.get('/stock/list')
    stocks.value = res.data || []
  } catch (e) {
    console.error('获取库存列表失败', e)
  } finally {
    loading.value = false
  }
}

const openAddStockDialog = (row) => {
  stockForm.productId = row.productId
  stockForm.num = 1
  currentStock.value = row.stockNum || 0
  addStockVisible.value = true
}

const openAddSeckillDialog = (row) => {
  stockForm.productId = row.productId
  stockForm.num = 1
  currentSeckillStock.value = row.seckillStock || 0
  addSeckillVisible.value = true
}

const addStock = async () => {
  submitting.value = true
  try {
    await request.post('/stock/add', null, {
      params: { product_id: stockForm.productId, num: stockForm.num },
    })
    ElMessage.success('库存增加成功')
    addStockVisible.value = false
    fetchStocks()
  } catch (e) {
    console.error('增加库存失败', e)
  } finally {
    submitting.value = false
  }
}

const addSeckillStock = async () => {
  submitting.value = true
  try {
    await request.post('/stock/add/seckill', null, {
      params: { product_id: stockForm.productId, num: stockForm.num },
    })
    ElMessage.success('秒杀库存增加成功')
    addSeckillVisible.value = false
    fetchStocks()
  } catch (e) {
    console.error('增加秒杀库存失败', e)
  } finally {
    submitting.value = false
  }
}

onMounted(fetchStocks)
</script>

<style scoped>
.admin-stock {
  padding: 0;
  min-height: 100%;
}

.stock-card {
  border-radius: 12px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.header-icon {
  font-size: 20px;
  color: #409eff;
}

.header-title {
  font-size: 18px;
  font-weight: 600;
  color: #303133;
}

.stock-table {
  margin: 0 -20px;
}

.stock-cell {
  display: flex;
  align-items: center;
}

.stock-value {
  font-weight: 600;
  color: #67c23a;
  font-size: 16px;
}
</style>
