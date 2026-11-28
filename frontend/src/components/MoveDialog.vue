<template>
  <div class="move-dialog">
    <el-dialog v-model="visible" title="移动到..." width="420px">
      <div class="tree-box">
        <el-tree
          ref="treeRef"
          :data="tree"
          node-key="id"
          :props="{ label: 'name', children: 'children' }"
          highlight-current
          default-expand-all
          @node-click="onPick"
        >
          <template #default="{ data }">
            <span>📁 {{ data.name }}</span>
          </template>
        </el-tree>
        <div class="root-row" @click="pickRoot">
          🗂️ 全部文件(根目录)
        </div>
      </div>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :disabled="target === undefined" @click="confirm">
          移动到这里
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fileApi } from '../api/file'

const visible = ref(false)
const tree = ref<any[]>([])
const target = ref<number | null | undefined>(undefined)
let resolver: ((v: number | null) => void) | null = null

function open(): Promise<number | null> {
  target.value = undefined
  resolver = null
  fileApi.tree().then((t) => {
    tree.value = t
  })
  visible.value = true
  return new Promise((resolve) => {
    resolver = resolve
  })
}

function onPick(data: any) {
  target.value = data.id
}

function pickRoot() {
  target.value = null
}

function confirm() {
  if (target.value === undefined) return
  visible.value = false
  resolver?.(target.value)
}

defineExpose({ open })
</script>

<style scoped>
.tree-box { max-height: 360px; overflow-y: auto; border: 1px solid #ebeef5; border-radius: 6px; padding: 8px; }
.root-row { padding: 8px; cursor: pointer; border-radius: 4px; }
.root-row:hover { background: #f5f7fa; }
</style>
