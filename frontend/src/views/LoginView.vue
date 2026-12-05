<template>
  <div class="login-wrap">
    <ThemeToggle class="corner-toggle" />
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
    <p class="foot">🔒 AES-256 加密存储 · 仅限受邀用户注册</p>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { User, Lock } from '@element-plus/icons-vue'
import { useAuthStore } from '../stores/auth'
import ThemeToggle from '../components/ThemeToggle.vue'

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
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: linear-gradient(-45deg, #e0f2ff, #f5f7fa, #e8ffe8, #e0f2ff);
  background-size: 400% 400%;
  animation: bgShift 14s ease infinite;
  position: relative;
  overflow: hidden;
  color: var(--mz-text);
  transition: background 0.4s;
}
/* 暗色:同构的深色渐变,保持背景流动动效 */
.dark .login-wrap {
  background: linear-gradient(-45deg, #0f1b2d, #141c26, #0e1f19, #101a2e);
  background-size: 400% 400%;
}
/* 漂浮装饰 */
.login-wrap::before, .login-wrap::after {
  content: '';
  position: absolute;
  border-radius: 50%;
  filter: blur(60px);
  opacity: 0.5;
  pointer-events: none;
  transition: opacity 0.4s;
}
.dark .login-wrap::before, .dark .login-wrap::after { opacity: 0.28; }
.login-wrap::before {
  width: 420px; height: 420px;
  background: radial-gradient(circle, #79bbff 0%, transparent 70%);
  top: -120px; left: -100px;
  animation: float1 12s ease-in-out infinite;
}
.login-wrap::after {
  width: 380px; height: 380px;
  background: radial-gradient(circle, #95de64 0%, transparent 70%);
  bottom: -100px; right: -80px;
  animation: float2 14s ease-in-out infinite;
}
.corner-toggle { position: absolute; top: 18px; right: 18px; z-index: 2; }
.login-card {
  width: min(400px, 92vw);
  background: var(--mz-surface-trans);
  backdrop-filter: blur(14px);
  border: 1px solid var(--mz-border);
  border-radius: 18px;
  padding: 40px 36px 30px;
  box-shadow: var(--mz-shadow-hover);
  animation: riseIn 0.5s cubic-bezier(0.34, 1.3, 0.64, 1) backwards;
  position: relative;
  z-index: 1;
  transition: background 0.3s, border-color 0.3s;
}
.login-card h1 { text-align: center; margin: 0 0 4px; font-size: 26px; }
.login-card .sub { text-align: center; color: var(--mz-text-muted); margin: 0 0 18px; font-size: 13px; }
.foot {
  position: relative; z-index: 1; margin: 18px 0 0; font-size: 12px;
  color: var(--mz-text-muted); letter-spacing: 0.5px;
  animation: riseIn 0.5s 0.15s cubic-bezier(0.34, 1.3, 0.64, 1) backwards;
}
@keyframes bgShift {
  0% { background-position: 0% 50%; }
  50% { background-position: 100% 50%; }
  100% { background-position: 0% 50%; }
}
@keyframes float1 {
  0%, 100% { transform: translate(0, 0) scale(1); }
  50% { transform: translate(60px, 40px) scale(1.15); }
}
@keyframes float2 {
  0%, 100% { transform: translate(0, 0) scale(1); }
  50% { transform: translate(-50px, -30px) scale(1.1); }
}
@keyframes riseIn {
  from { opacity: 0; transform: translateY(30px) scale(0.96); }
  to { opacity: 1; transform: translateY(0) scale(1); }
}
</style>
