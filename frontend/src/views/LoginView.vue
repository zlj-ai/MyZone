<template>
  <div class="login-wrap">
    <div class="login-card">
      <h1>☁️ MyZone</h1>
      <p class="sub">私人加密云盘</p>
      <el-tabs v-model="tab" stretch>
        <el-tab-pane label="登录" name="login">
          <el-form @submit.prevent="doLogin">
            <el-form-item>
              <el-input v-model="loginForm.username" placeholder="用户名" size="large">
                <template #prefix><el-icon><User /></el-icon></template>
              </el-input>
            </el-form-item>
            <el-form-item>
              <el-input v-model="loginForm.password" type="password" placeholder="密码" size="large" show-password
                        @keyup.enter="doLogin">
                <template #prefix><el-icon><Lock /></el-icon></template>
              </el-input>
            </el-form-item>
            <el-button type="primary" size="large" style="width: 100%" :loading="loading" @click="doLogin">
              登 录
            </el-button>
          </el-form>
        </el-tab-pane>
        <el-tab-pane label="注册" name="register">
          <el-form @submit.prevent="doRegister">
            <el-form-item>
              <el-input v-model="regForm.inviteCode" placeholder="邀请码(向管理员获取)" size="large" />
            </el-form-item>
            <el-form-item>
              <el-input v-model="regForm.username" placeholder="用户名(2~32 字符)" size="large" />
            </el-form-item>
            <el-form-item>
              <el-input v-model="regForm.password" type="password" placeholder="密码(至少 6 位)" size="large" show-password
                        @keyup.enter="doRegister" />
            </el-form-item>
            <el-button type="primary" size="large" style="width: 100%" :loading="loading" @click="doRegister">
              注 册
            </el-button>
          </el-form>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const auth = useAuthStore()
const tab = ref('login')
const loading = ref(false)
const loginForm = reactive({ username: '', password: '' })
const regForm = reactive({ username: '', password: '', inviteCode: '' })

async function doLogin() {
  if (!loginForm.username || !loginForm.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    await auth.login(loginForm.username, loginForm.password)
    router.push('/')
  } finally {
    loading.value = false
  }
}

async function doRegister() {
  if (!regForm.inviteCode || !regForm.username || regForm.password.length < 6) {
    ElMessage.warning('请填写邀请码、用户名,密码至少 6 位')
    return
  }
  loading.value = true
  try {
    await auth.register(regForm.username, regForm.password, regForm.inviteCode)
    ElMessage.success('注册成功')
    router.push('/')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-wrap {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #e0f2ff 0%, #f5f7fa 50%, #e8ffe8 100%);
}
.login-card {
  width: 400px;
  background: #fff;
  border-radius: 14px;
  padding: 40px 36px 30px;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.1);
}
.login-card h1 { text-align: center; margin: 0 0 4px; font-size: 26px; }
.login-card .sub { text-align: center; color: #909399; margin: 0 0 18px; font-size: 13px; }
</style>
