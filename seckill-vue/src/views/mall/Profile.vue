<template>
  <div class="profile-page">
    <h2 class="page-title">个人中心</h2>
    <el-card class="profile-card">
      <template #header>
        <span>基本信息</span>
      </template>
      <div class="user-info">
        <el-avatar :size="80" class="avatar">{{
          userStore.userInfo.username?.charAt(0)
        }}</el-avatar>
        <div class="info-detail">
          <p class="username">{{ userStore.userInfo.username }}</p>
          <p class="phone">手机号：{{ userStore.userInfo.phone || '未绑定' }}</p>
        </div>
      </div>
    </el-card>

    <el-card class="password-card">
      <template #header>
        <span>修改密码</span>
      </template>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="原密码" prop="oldPassword">
          <el-input v-model="form.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="form.newPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input v-model="form.confirmPassword" type="password" show-password />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="handleUpdatePassword"
            >确认修改</el-button
          >
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useUserStore } from '@/stores/user'
import { updatePassword } from '@/api/user'
import { ElMessage } from 'element-plus'

const userStore = useUserStore()
const formRef = ref()
const loading = ref(false)

const form = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
})

const validateConfirmPassword = (rule, value, callback) => {
  if (value !== form.newPassword) {
    callback(new Error('两次输入的密码不一致'))
  } else {
    callback()
  }
}

const rules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 20, message: '密码长度在6-20个字符', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请确认新密码', trigger: 'blur' },
    { validator: validateConfirmPassword, trigger: 'blur' },
  ],
}

const handleUpdatePassword = async () => {
  await formRef.value.validate()
  loading.value = true
  try {
    await updatePassword({ oldPassword: form.oldPassword, newPassword: form.newPassword })
    ElMessage.success('密码修改成功')
    formRef.value.resetFields()
  } catch (e) {
    console.error('修改密码失败', e)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.profile-page {
  background: white;
  border-radius: 12px;
  padding: 24px;
}

.page-title {
  font-size: 20px;
  color: #303133;
  margin-bottom: 20px;
}

.profile-card {
  margin-bottom: 20px;
}

.user-info {
  display: flex;
  align-items: center;
  gap: 20px;
}

.avatar {
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: white;
  font-size: 32px;
}

.info-detail .username {
  font-size: 20px;
  font-weight: 500;
  color: #303133;
  margin-bottom: 8px;
}

.info-detail .phone {
  color: #909399;
  font-size: 14px;
}

.password-card {
  max-width: 500px;
}
</style>
