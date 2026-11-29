<template>
  <div class="share-page">
    <div class="box" v-if="loaded">
      <div class="head">
        <span>☁️ MyZone 分享</span>
        <el-tag v-if="info" size="small" type="info">{{ info.isFolder ? '文件夹' : formatSize(info.size) }}</el-tag>
      </div>

      <!-- 提取码 -->
      <div v-if="needCode && !st" class="code-area">
        <p>🔒 该分享设置了提取码</p>
        <el-input v-model="code" placeholder="请输入提取码" style="width: 220px" @keyup.enter="verify" />
        <el-button type="primary" @click="verify">访 问</el-button>
      </div>

      <!-- 内容 -->
      <template v-else-if="st">
        <div class="crumbs">
          <span class="crumb" @click="enter(current)">📦 {{ currentName }}</span>
          <el-button v-if="currentIsFolder" link type="primary" size="small" style="margin-left: 10px"
                     @click="downloadAllZip">⬇ 整包下载(zip)</el-button>
        </div>
        <el-table :data="children" size="small" v-if="children.length">
          <el-table-column label="名称">
            <template #default="{ row }">
              <div class="fname" @click="row.isFolder ? enter(row) : preview(row)">
                <span class="icon">{{ categoryIcon(row) }}</span>{{ row.name }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="大小" width="110">
            <template #default="{ row }">{{ row.isFolder ? '-' : formatSize(row.size) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="180">
            <template #default="{ row }">
              <el-button v-if="!row.isFolder" link type="primary" size="small"
                         @click="preview(row)">预览</el-button>
              <el-button link type="primary" size="small"
                         @click="download(row)">下载</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="文件夹为空" />

        <!-- 预览 -->
        <el-image-viewer v-if="viewer.visible" :url-list="viewer.urls" :initial-index="viewer.index"
                         @close="viewer.visible = false" />
        <el-dialog v-model="videoDlg.visible" :title="videoDlg.name" width="860px" destroy-on-close top="6vh">
          <video v-if="videoDlg.visible" :src="videoDlg.url" controls autoplay
                 style="width: 100%; max-height: 70vh; border-radius: 6px; background: #000" />
        </el-dialog>
        <el-dialog v-model="audioDlg.visible" :title="audioDlg.name" width="460px" destroy-on-close>
          <audio v-if="audioDlg.visible" :src="audioDlg.url" controls autoplay style="width: 100%" />
        </el-dialog>
        <el-dialog v-model="pdfDlg.visible" :title="pdfDlg.name" width="900px" destroy-on-close top="4vh">
          <iframe v-if="pdfDlg.visible" :src="pdfDlg.url"
                  style="width: 100%; height: 74vh; border: none; border-radius: 6px" />
        </el-dialog>
        <el-dialog v-model="textDlg.visible" :title="textDlg.name" width="820px" destroy-on-close top="5vh">
          <pre style="max-height: 70vh; overflow: auto; white-space: pre-wrap; word-break: break-all; font-size: 13px">{{ textDlg.content }}</pre>
        </el-dialog>
      </template>
    </div>

    <div class="box error-box" v-else-if="error">
      <h2> :( </h2>
      <p>{{ error }}</p>
    </div>
    <div class="box" v-else style="text-align:center">
      <el-icon class="is-loading" :size="30"><Loading /></el-icon>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Loading } from '@element-plus/icons-vue'
import { shareApi } from '../api/share'
import type { ShareAccessInfo } from '../api/share'
import { formatSize, categoryIcon, isImage, isVideo, isAudio, isPdf, isText } from '../utils/format'

const route = useRoute()
const token = route.params.token as string

const loaded = ref(false)
const error = ref('')
const info = ref<ShareAccessInfo | null>(null)
const needCode = ref(false)
const code = ref('')
const st = ref('')
const current = ref<number | null>(null)
const currentName = ref('')
const currentIsFolder = ref(false)
const children = ref<any[]>([])

const videoDlg = reactive({ visible: false, name: '', url: '' })
const audioDlg = reactive({ visible: false, name: '', url: '' })
const pdfDlg = reactive({ visible: false, name: '', url: '' })
const textDlg = reactive({ visible: false, name: '', content: '' })
const viewer = reactive({ visible: false, urls: [] as string[], index: 0 })

init()

async function init() {
  try {
    info.value = await shareApi.info(token)
    needCode.value = info.value.needCode
    if (!needCode.value) {
      await verify()
    }
    loaded.value = true
  } catch (e: any) {
    error.value = e?.message || '分享不存在或已失效'
    loaded.value = true
  }
}

async function verify() {
  const data = await shareApi.verify(token, code.value)
  st.value = data.st
  currentName.value = data.name
  current.value = null
  currentIsFolder.value = data.isFolder
  if (data.isFolder) {
    children.value = data.items
  } else {
    children.value = [{
      id: 0, name: data.name, isFolder: false, size: data.size,
      category: data.category, hasThumb: false, mime: null,
      playable: null, transcodeStatus: null
    }]
  }
}

async function enter(folder: any) {
  if (!folder.isFolder) {
    preview(folder)
    return
  }
  const items = await shareApi.children(token, st.value, folder.id || null)
  current.value = folder.id || null
  currentName.value = folder.name
  currentIsFolder.value = true
  children.value = items
}

function downloadAllZip() {
  window.open(shareApi.zipUrl(token, st.value), '_blank')
}

function preview(item: any) {
  if (isImage(item)) {
    const images = children.value.filter((i) => isImage(i))
    viewer.urls = images.map((i) => shareApi.rawUrl(token, st.value, shareIdOf(i)))
    viewer.index = Math.max(0, images.findIndex((i) => i.id === item.id))
    viewer.visible = true
  } else if (isVideo(item)) {
    // 有转码版 → 播转码版;编码不可播 → 提示下载
    if (item.transcodeStatus === 3) {
      videoDlg.name = item.name + '(转码版)'
      videoDlg.url = shareApi.transcodeRawUrl(token, st.value, shareIdOf(item))
      videoDlg.visible = true
      return
    }
    if (item.playable === false) {
      ElMessage.warning('该视频编码浏览器无法播放,请下载后观看')
      return
    }
    videoDlg.name = item.name
    videoDlg.url = shareApi.rawUrl(token, st.value, shareIdOf(item))
    videoDlg.visible = true
  } else if (isAudio(item)) {
    audioDlg.name = item.name
    audioDlg.url = shareApi.rawUrl(token, st.value, shareIdOf(item))
    audioDlg.visible = true
  } else if (isPdf(item)) {
    pdfDlg.name = item.name
    pdfDlg.url = shareApi.rawUrl(token, st.value, shareIdOf(item))
    pdfDlg.visible = true
  } else if (isText(item)) {
    fetch(shareApi.rawUrl(token, st.value, shareIdOf(item)))
      .then((r) => r.text())
      .then((text) => {
        textDlg.name = item.name
        textDlg.content = text.slice(0, 200_000)
        textDlg.visible = true
      })
  } else {
    download(item)
  }
}

/** 单文件分享时 children 里 id=0,此时使用分享根文件(不带 id 参数)。 */
function shareIdOf(item: any): number | undefined {
  return item.id === 0 ? undefined : item.id
}

function download(item: any) {
  window.open(shareApi.downloadUrl(token, st.value, shareIdOf(item) ?? -1), '_blank')
}
</script>

<style scoped>
.share-page {
  min-height: 100vh; display: flex; justify-content: center;
  background: linear-gradient(135deg, #e0f2ff 0%, #f5f7fa 60%);
  padding: 60px 16px;
}
.box {
  width: 760px; background: #fff; border-radius: 12px; padding: 24px;
  box-shadow: 0 8px 30px rgba(0, 0, 0, 0.08); align-self: flex-start;
}
.head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; font-weight: 700; }
.code-area { text-align: center; padding: 30px 0; }
.code-area p { margin-bottom: 14px; }
.code-area .el-input { margin-bottom: 12px; }
.crumbs { margin-bottom: 10px; }
.crumb { cursor: pointer; }
.crumb:hover { color: #409eff; }
.fname { cursor: pointer; display: flex; align-items: center; gap: 6px; }
.fname:hover { color: #409eff; }
.error-box { text-align: center; padding: 50px; }
</style>
