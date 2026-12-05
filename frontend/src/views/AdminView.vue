<template>
  <div class="admin">
    <aside class="sidebar">
      <div class="brand">⚙️ 管理后台</div>
      <div class="nav">
        <div class="nav-item" @click="router.push('/')">← 返回云盘</div>
      </div>
      <el-dropdown>
        <el-button circle>{{ auth.user?.username?.slice(0, 1)?.toUpperCase() }}</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item @click="logout">退出登录</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </aside>

    <main class="main">
      <!-- 统计卡片 -->
      <div class="cards" v-if="stats">
        <div class="page-card card">
          <div class="num">{{ stats.userCount }}</div>
          <div class="muted">用户数</div>
        </div>
        <div class="page-card card">
          <div class="num">{{ stats.fileCount }}</div>
          <div class="muted">文件数</div>
        </div>
        <div class="page-card card">
          <div class="num">{{ stats.folderCount }}</div>
          <div class="muted">文件夹数</div>
        </div>
        <div class="page-card card">
          <div class="num">{{ formatSize(totalUsed) }}</div>
          <div class="muted">已用总空间</div>
        </div>
      </div>

      <div class="cols">
        <!-- 用户管理 -->
        <div class="page-card" style="flex: 2">
          <div class="card-head">
            <b>用户管理</b>
            <el-input v-model="keyword" placeholder="搜索用户名" clearable style="width: 200px"
                      @keyup.enter="loadUsers" @clear="loadUsers" />
          </div>
          <el-table :data="users" size="small">
            <el-table-column prop="username" label="用户名" min-width="120" />
            <el-table-column prop="role" label="角色" width="80">
              <template #default="{ row }">
                <el-tag :type="row.role === 'ADMIN' ? 'danger' : 'info'" size="small">{{ row.role }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="已用 / 配额" min-width="150">
              <template #default="{ row }">
                {{ formatSize(row.usedBytes) }} / {{ formatSize(row.quotaBytes) }}
                <el-progress :percentage="usagePercent(row)" :stroke-width="5" v-if="row.quotaBytes" />
              </template>
            </el-table-column>
            <el-table-column label="状态" width="70">
              <template #default="{ row }">
                <el-switch :model-value="row.status === 1" :disabled="row.role === 'ADMIN'"
                           @change="(v: any) => toggleUser(row, v)" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="200">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="editQuota(row)">配额</el-button>
                <el-button link type="primary" size="small" @click="resetPwd(row)">重置密码</el-button>
                <el-button link type="danger" size="small" @click="delUser(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <!-- 邀请码 -->
        <div class="page-card" style="flex: 1">
          <div class="card-head">
            <b>邀请码</b>
            <div style="display: flex; align-items: center; gap: 8px">
              <el-input-number v-model="inviteCount" :min="1" :max="20" size="small" style="width: 100px" />
              <el-button type="primary" size="small" :loading="genLoading" @click="genInvites">生成</el-button>
            </div>
          </div>
          <el-table :data="invites" size="small" max-height="420">
            <el-table-column prop="code" label="邀请码" min-width="110" />
            <el-table-column label="状态" width="70">
              <template #default="{ row }">
                <el-tag :type="row.usedBy ? 'info' : 'success'" size="small">{{ row.usedBy ? '已用' : '可用' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="" width="60">
              <template #default="{ row }">
                <el-button v-if="!row.usedBy" link type="danger" size="small" @click="delInvite(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>

      <!-- 系统维护 -->
      <div class="page-card maint-card">
        <div class="card-head">
          <b>🛠 系统维护</b>
          <el-button type="primary" size="small" plain :loading="backfill?.running"
                     :disabled="backfill?.running || !backfill || backfill.pending === 0" @click="runBackfill">
            立即补算
          </el-button>
        </div>
        <template v-if="backfill">
          <div class="maint-row">
            <el-tag :type="backfillState.type" size="small">{{ backfillState.text }}</el-tag>
            <span class="muted">
              待补算 {{ backfill.pending }} 个 · 本次已处理 {{ backfill.processed }} 个
              <template v-if="backfill.failed"> · 失败 {{ backfill.failed }} 个</template>
            </span>
          </div>
          <el-progress v-if="backfill.running" :percentage="backfillPercent" :stroke-width="8" />
          <div class="muted small">
            为早期缺少 SHA-256 的文件补算哈希,使其可参与秒传与重复文件检测;服务每次启动 30 秒后也会自动执行。
            <template v-if="backfill.finishedAt">上次完成:{{ formatDate(backfill.finishedAt) }}。</template>
          </div>
        </template>
        <el-divider style="margin: 14px 0" />
        <div class="maint-row">
          <el-tag :type="uploadTasks && uploadTasks.stale > 0 ? 'warning' : 'success'" size="small">
            未完成上传任务
          </el-tag>
          <span class="muted" v-if="uploadTasks">
            上传中 {{ uploadTasks.pending }} 个
            <template v-if="uploadTasks.staleHours > 0">
              ,其中超过 {{ uploadTasks.staleHours }} 小时无进展 {{ uploadTasks.stale }} 个(每天 03:30 自动清理)
            </template>
            <template v-else>(自动清理已关闭)</template>
          </span>
          <el-button type="warning" size="small" plain :disabled="!uploadTasks || uploadTasks.stale === 0"
                     @click="purgeUploadTasks">清理超时任务</el-button>
        </div>
        <div class="muted small">半途而废的上传会留下暂存分片与任务记录,超过时限后自动删除以免占用存储空间。</div>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { adminApi } from '../api/admin'
import type { HashBackfillStatus, UploadTaskStats } from '../api/admin'
import type { InviteCode, UserInfo } from '../types'
import { useAuthStore } from '../stores/auth'
import { formatDate, formatSize } from '../utils/format'

const router = useRouter()
const auth = useAuthStore()
const users = ref<UserInfo[]>([])
const invites = ref<InviteCode[]>([])
const stats = ref<AdminApiStats | null>(null)
const keyword = ref('')

type AdminApiStats = Awaited<ReturnType<typeof adminApi.stats>>
const totalUsed = computed(() =>
  stats.value ? stats.value.perUser.reduce((s, u) => s + u.usedBytes, 0) : 0)

onMounted(() => {
  loadUsers()
  loadInvites()
  adminApi.stats().then((s) => {
    stats.value = s
  })
  loadBackfill()
  loadUploadTasks()
})

onBeforeUnmount(() => {
  if (backfillTimer) {
    clearInterval(backfillTimer)
  }
})

// ---------- 系统维护:旧文件哈希补算 ----------
const backfill = ref<HashBackfillStatus | null>(null)
let backfillTimer = 0

const backfillState = computed(() => {
  if (!backfill.value) return { type: 'info' as const, text: '加载中' }
  if (backfill.value.running) return { type: 'primary' as const, text: '补算中' }
  if (backfill.value.pending > 0) return { type: 'warning' as const, text: '有待补算文件' }
  return { type: 'success' as const, text: '全部完成' }
})

const backfillPercent = computed(() => {
  const b = backfill.value
  if (!b) return 0
  const total = b.processed + b.pending + b.failed
  return total > 0 ? Math.round(((b.processed + b.failed) / total) * 100) : 100
})

async function loadBackfill() {
  try {
    backfill.value = await adminApi.hashBackfillStatus()
  } catch {
    return
  }
  // 运行中每 2 秒刷新,结束后停止
  if (backfill.value.running && !backfillTimer) {
    backfillTimer = window.setInterval(loadBackfill, 2000)
  } else if (!backfill.value.running && backfillTimer) {
    clearInterval(backfillTimer)
    backfillTimer = 0
  }
}

async function runBackfill() {
  await adminApi.runHashBackfill()
  await loadBackfill()
}

// ---------- 系统维护:未完成上传任务 ----------
const uploadTasks = ref<UploadTaskStats | null>(null)

async function loadUploadTasks() {
  try {
    uploadTasks.value = await adminApi.uploadTaskStats()
  } catch { /* ignore */ }
}

async function purgeUploadTasks() {
  const r = await adminApi.purgeUploadTasks()
  uploadTasks.value = r
  ElMessage.success(`已清理 ${r.removed ?? 0} 个超时任务`)
}

async function loadUsers() {
  const r = await adminApi.users(1, 100, keyword.value)
  users.value = r.records
}

async function loadInvites() {
  invites.value = await adminApi.invites()
}

function usagePercent(row: UserInfo) {
  return Math.min(100, Math.round((row.usedBytes / (row.quotaBytes || 1)) * 100))
}

async function editQuota(row: UserInfo) {
  const { value } = await ElMessageBox.prompt(
    `为 ${row.username} 设置新的配额(GB)`, '修改配额',
    { inputValue: String(Math.max(1, Math.round((row.quotaBytes || 0) / 1024 / 1024 / 1024))) })
  const gb = Number(value)
  if (!Number.isFinite(gb) || gb <= 0) {
    ElMessage.warning('请输入合法的 GB 数值')
    return
  }
  await adminApi.updateUser(row.id, { quotaBytes: Math.round(gb * 1024 * 1024 * 1024) })
  ElMessage.success('配额已更新')
  loadUsers()
}

async function toggleUser(row: UserInfo, enable: boolean) {
  await adminApi.updateUser(row.id, { status: enable ? 1 : 0 })
  ElMessage.success(enable ? '已启用' : '已禁用')
  loadUsers()
}

async function resetPwd(row: UserInfo) {
  const { value } = await ElMessageBox.prompt(`为 ${row.username} 设置新密码(至少 6 位)`, '重置密码', {})
  if (!value || value.length < 6) {
    ElMessage.warning('密码至少 6 位')
    return
  }
  await adminApi.updateUser(row.id, { newPassword: value })
  ElMessage.success('密码已重置')
}

async function delUser(row: UserInfo) {
  await ElMessageBox.confirm(
    `删除用户「${row.username}」将同时销毁其加密密钥,该用户全部文件将永久不可读且被清除!`,
    '危险操作', { type: 'error', confirmButtonText: '我已了解后果,删除', cancelButtonText: '取消' })
  await adminApi.deleteUser(row.id)
  ElMessage.success('用户已删除')
  loadUsers()
}

const inviteCount = ref(5)
const genLoading = ref(false)

async function genInvites() {
  genLoading.value = true
  try {
    const codes = await adminApi.generateInvites(inviteCount.value)
    try {
      await navigator.clipboard.writeText(codes.join('\n'))
      ElMessage.success(`已生成 ${codes.length} 个邀请码并复制到剪贴板`)
    } catch {
      ElMessage.success(`已生成 ${codes.length} 个邀请码`)
    }
    await ElMessageBox.alert(codes.join('\n'), `新邀请码(可用 ${codes.length} 个,已复制)`,
      { customStyle: { whiteSpace: 'pre-wrap' } })
    loadInvites()
  } finally {
    genLoading.value = false
  }
}

async function delInvite(row: InviteCode) {
  await adminApi.deleteInvite(row.id)
  loadInvites()
}

function logout() {
  auth.logout()
  router.push('/login')
}
</script>

<style scoped>
.admin { display: flex; height: 100vh; }
.sidebar {
  width: 200px; background: var(--mz-surface-trans); border-right: 1px solid var(--mz-border);
  display: flex; flex-direction: column; padding: 16px 12px; gap: 12px;
}
.brand { font-size: 18px; font-weight: 700; }
.nav-item { padding: 10px 12px; border-radius: 8px; cursor: pointer; }
.nav-item:hover { background: var(--mz-hover-bg); }
.main { flex: 1; overflow-y: auto; padding: 20px; }
.cards { display: flex; gap: 14px; margin-bottom: 16px; }
.card { flex: 1; text-align: center; }
.card .num { font-size: 26px; font-weight: 700; }
.cols { display: flex; gap: 14px; align-items: flex-start; }
.card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.maint-card { margin-top: 14px; }
.maint-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 10px; }
.maint-card .el-progress { margin-bottom: 10px; }
.small { font-size: 12px; }
@media (max-width: 768px) {
  .cols { flex-direction: column; }
  .cards { flex-wrap: wrap; }
  .card { min-width: 45%; }
}
</style>
