<template>
  <div class="admin-product">
    <el-card>
      <template #header>
        <div class="card-header">
          <div class="header-titles">
            <span class="title-main">商品列表</span>
            <span class="title-sub">库存请在「库存管理」中维护，不在此表存储</span>
          </div>
          <el-button type="primary" @click="handleAdd">添加商品</el-button>
        </div>
      </template>
      <el-table :data="products" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="productName" label="商品名称" />
        <el-table-column prop="price" label="价格" width="120">
          <template #default="{ row }">
            <span class="price">¥{{ row.price }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="seckillPrice" label="秒杀价" width="120">
          <template #default="{ row }">
            <span v-if="row.seckillPrice" class="seckill-price">¥{{ row.seckillPrice }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '上架' : '下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220">
          <template #default="{ row }">
            <el-button type="primary" size="small" text @click="handleEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status === 1"
              type="warning"
              size="small"
              text
              @click="handleOffline(row)"
            >
              下架
            </el-button>
            <el-button v-else type="success" size="small" text @click="handleOnline(row)">
              上架
            </el-button>
            <el-button type="danger" size="small" text @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        class="pagination"
        background
        layout="total, prev, pager, next"
        :total="total"
        :page-size="pageSize"
        @current-change="handlePageChange"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑商品' : '添加商品'" width="500px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="商品名称" prop="productName">
          <el-input v-model="form.productName" />
        </el-form-item>
        <el-form-item label="商品价格" prop="price">
          <el-input-number v-model="form.price" :min="0" :precision="2" />
        </el-form-item>
        <el-form-item label="秒杀价格">
          <el-input-number v-model="form.seckillPrice" :min="0" :precision="2" />
        </el-form-item>
        <el-form-item label="商品描述">
          <el-input v-model="form.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import {
  getAdminProductList,
  addProduct,
  updateProduct,
  offlineProduct,
  onlineProduct,
  deleteProduct,
} from '@/api/product'
import { ElMessage, ElMessageBox } from 'element-plus'

const products = ref([])
const loading = ref(false)
const total = ref(0)
const pageSize = ref(10)
const currentPage = ref(1)
const dialogVisible = ref(false)
const isEdit = ref(false)
const submitLoading = ref(false)
const formRef = ref()

const form = reactive({
  id: null,
  productName: '',
  price: 0,
  seckillPrice: null,
  description: '',
})

const rules = {
  productName: [{ required: true, message: '请输入商品名称', trigger: 'blur' }],
  price: [{ required: true, message: '请输入商品价格', trigger: 'blur' }],
}

const fetchProducts = async () => {
  loading.value = true
  try {
    const res = await getAdminProductList({ page: currentPage.value, size: pageSize.value })
    products.value = res.data.records || res.data
    total.value = res.data.total || products.value.length
  } catch (e) {
    console.error('获取商品列表失败', e)
  } finally {
    loading.value = false
  }
}

const handleAdd = () => {
  isEdit.value = false
  Object.assign(form, { id: null, productName: '', price: 0, seckillPrice: null, description: '' })
  dialogVisible.value = true
}

const handleEdit = (row) => {
  isEdit.value = true
  Object.assign(form, row)
  dialogVisible.value = true
}

const handleOffline = async (row) => {
  try {
    await ElMessageBox.confirm(`确认下架商品「${row.productName}」？下架后可随时重新上架。`, '提示', {
      type: 'warning',
    })
    await offlineProduct(row.id)
    ElMessage.success('下架成功')
    fetchProducts()
  } catch (e) {
    if (e !== 'cancel') console.error('下架失败', e)
  }
}

const handleOnline = async (row) => {
  try {
    await ElMessageBox.confirm(`确认重新上架商品「${row.productName}」？`, '提示', {
      type: 'info',
    })
    await onlineProduct(row.id)
    ElMessage.success('上架成功')
    fetchProducts()
  } catch (e) {
    if (e !== 'cancel') console.error('上架失败', e)
  }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(`确认永久删除商品「${row.productName}」？此操作不可恢复！`, '删除确认', {
      type: 'error',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消',
    })
    await deleteProduct(row.id)
    ElMessage.success('删除成功')
    fetchProducts()
  } catch (e) {
    if (e !== 'cancel') console.error('删除失败', e)
  }
}

const handleSubmit = async () => {
  await formRef.value.validate()
  submitLoading.value = true
  try {
    if (isEdit.value) {
      await updateProduct(form)
      ElMessage.success('更新成功')
    } else {
      await addProduct(form)
      ElMessage.success('添加成功')
    }
    dialogVisible.value = false
    fetchProducts()
  } catch (e) {
    console.error('操作失败', e)
  } finally {
    submitLoading.value = false
  }
}

const handlePageChange = (page) => {
  currentPage.value = page
  fetchProducts()
}

onMounted(fetchProducts)
</script>

<style scoped>
.admin-product {
  min-height: 100%;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.header-titles {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.title-main {
  font-weight: 600;
  color: #303133;
}

.title-sub {
  font-size: 12px;
  color: #909399;
}

.price {
  color: #606266;
}

.seckill-price {
  color: #f56c6c;
  font-weight: bold;
}

.pagination {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}
</style>
