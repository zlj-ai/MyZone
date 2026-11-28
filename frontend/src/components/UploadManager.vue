<template>
  <div class="upload-panel" v-if="upload.items.length">
    <div class="head" @click="upload.collapsed = !upload.collapsed">
      <span>📤 传输列表({{ upload.activeCount }} 个进行中)</span>
      <span>
        <el-button link size="small" style="color:#fff" @click.stop="upload.clearFinished()">清空已完成</el-button>
        <el-icon style="vertical-align:middle"><ArrowDown v-if="!upload.collapsed" /><ArrowUp v-else /></el-icon>
      </span>
    </div>
    <div class="list" v-show="!upload.collapsed">
      <div class="upload-item" v-for="item in upload.items" :key="item.key">
        <div class="row1">
          <span class="nm" :title="item.name">{{ item.name }}</span>
          <span style="flex-shrink:0">
            <el-button v-if="item.state === 'uploading'" link size="small" @click="upload.pause(item.key)">暂停</el-button>
            <el-button v-if="item.state === 'paused' || item.state === 'error'" link size="small" type="primary"
                       @click="upload.resume(item.key)">继续</el-button>
            <el-button link size="small" type="danger" @click="upload.remove(item.key)">移除</el-button>
          </span>
        </div>
        <el-progress :percentage="item.progress" :status="item.state === 'error' ? 'exception' : item.state === 'done' ? 'success' : undefined"
                     :stroke-width="6" style="margin-top:4px" />
        <div class="muted" style="margin-top:2px">
          <template v-if="item.state === 'error'"><span style="color:#f56c6c">{{ item.error }}</span></template>
          <template v-else-if="item.state === 'done'">已完成 ✓</template>
          <template v-else-if="item.state === 'paused'">已暂停</template>
          <template v-else-if="item.state === 'hashing'">正在计算文件指纹(秒传校验){{ item.progress }}%</template>
          <template v-else>
            {{ formatSize(item.uploadedBytes) }} / {{ formatSize(item.size) }}
            <span v-if="item.speed"> · {{ formatSize(item.speed) }}/s</span>
          </template>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ArrowDown, ArrowUp } from '@element-plus/icons-vue'
import { useUploadStore } from '../stores/upload'
import { formatSize } from '../utils/format'

const upload = useUploadStore()
</script>
