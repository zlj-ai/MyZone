<template>
  <el-dialog v-model="visible" title="分享文件" width="440px">
    <div v-if="!result">
      <div class="share-file muted">分享对象:{{ fileName }}</div>
      <el-form label-width="90px">
        <el-form-item label="提取码">
          <el-input v-model="extractCode" placeholder="4~8 位字母数字,留空则无需提取码" maxlength="8" clearable />
        </el-form-item>
        <el-form-item label="有效期">
          <el-select v-model="expireDays">
            <el-option label="1 天" :value="1" />
            <el-option label="7 天" :value="7" />
            <el-option label="30 天" :value="30" />
            <el-option label="永久有效" :value="0" />
          </el-select>
        </el-form-item>
      </el-form>
    </div>
    <div v-else>
      <el-alert type="success" :closable="false" title="分享创建成功,链接如下" />
      <el-input :model-value="link" readonly style="margin-top: 12px">
        <template #append>
          <el-button @click="copy">复制</el-button>
        </template>
      </el-input>
      <div class="muted" style="margin-top: 8px">
        提取码:{{ result.extractCode || '无需提取码' }}
      </div>
    </div>
    <template #footer>
      <el-button v-if="!result" @click="visible = false">取消</el-button>
      <el-button v-if="!result" type="primary" :loading="creating" @click="create">创建分享</el-button>
      <el-button v-else type="primary" @click="visible = false">完成</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { shareApi } from '../api/share'

const visible = ref(false)
const fileName = ref('')
const fileId = ref(0)
const extractCode = ref('')
const expireDays = ref(7)
const creating = ref(false)
const result = ref<{ id: number; token: string; extractCode: string } | null>(null)

const link = computed(() =>
  result.value ? `${location.origin}/s/${result.value.token}` : ''
)

function open(id: number, name: string) {
  fileId.value = id
  fileName.value = name
  extractCode.value = ''
  expireDays.value = 7
  result.value = null
  visible.value = true
}

async function create() {
  if (extractCode.value && !/^[A-Za-z0-9]{4,8}$/.test(extractCode.value)) {
    ElMessage.warning('提取码需为 4~8 位字母或数字')
    return
  }
  creating.value = true
  try {
    result.value = await shareApi.create(fileId.value, extractCode.value, expireDays.value)
  } finally {
    creating.value = false
  }
}

async function copy() {
  try {
    await navigator.clipboard.writeText(link.value)
    ElMessage.success('链接已复制')
  } catch {
    ElMessage.warning('复制失败,请手动选择复制')
  }
}

defineExpose({ open })
</script>

<style scoped>
.share-file { margin-bottom: 12px; }
</style>
