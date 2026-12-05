<template>
  <div class="share-page">
    <ThemeToggle class="corner-toggle" />
    <div class="box" v-if="loaded && !error">
      <div class="head">
        <div class="logo">☁️</div>
        <div>
          <div class="title">MyZone 分享</div>
          <div class="muted small">私人加密云盘 · 共享内容</div>
        </div>
      </div>

      <!-- 提取码 -->
      <div v-if="needCode && !st" class="code-area">
        <div class="lock">🔒</div>
        <p class="tip">该分享设置了提取码</p>
        <el-input v-model="code" placeholder="请输入提取码" size="large" maxlength="8" class="code-input"
                  @keyup.enter="verify">
          <template #prefix><el-icon><Key /></el-icon></template>
        </el-input>
        <el-button type="primary" size="large" class="code-btn" :loading="verifying" @click="verify">访 问</el-button>
      </div>

      <!-- 内容 -->
      <template v-else-if="st">
        <div class="crumbs">
          <span class="crumb" :class="{ active: trail.length === 0 }" @click="goTrail(-1)">
            {{ isFolder ? '📦' : '📄' }} {{ rootName }}
          </span>
          <template v-for="(t, i) in trail" :key="t.id">
            <span class="sep">›</span>
            <span class="crumb" :class="{ active: i === trail.length - 1 }" @click="goTrail(i)">📁 {{ t.name }}</span>
          </template>
        </div>

        <!-- 单文件 -->
        <div v-if="!isFolder" class="hero">
          <div class="hero-icon">{{ heroIcon }}</div>
          <div class="hero-name" :title="rootName">{{ rootName }}</div>
          <div class="muted">{{ formatSize(info?.size) }}</div>
          <div class="hero-actions">
            <el-button v-if="heroPreviewable" type="primary" size="large" @click="preview(singleItem)">
              👁 预览
            </el-button>
            <el-button type="success" size="large" plain @click="download(singleItem)">⬇ 下载</el-button>
          </div>
        </div>

        <!-- 文件夹 -->
        <template v-else>
          <div class="folder-bar">
            <span class="muted">{{ children.length }} 项</span>
            <el-button type="primary" plain :icon="Download" @click="downloadFolderZip">
              {{ trail.length === 0 ? '整包下载 (zip)' : '下载此文件夹 (zip)' }}
            </el-button>
          </div>
          <div class="grid" v-if="children.length">
            <div v-for="item in children" :key="item.id" class="item"
                 @click="item.isFolder ? enter(item) : preview(item)">
              <div class="thumb">
                <img v-if="item.hasThumb && thumbOk[item.id] !== false" :src="thumbSrc(item)" :alt="item.name"
                     loading="lazy" @error="thumbOk[item.id] = false" />
                <span v-else class="big-icon">{{ categoryIcon(item) }}</span>
              </div>
              <div class="name" :title="item.name">{{ item.name }}</div>
              <div class="meta">
                <span class="muted">{{ item.isFolder ? '文件夹' : formatSize(item.size) }}</span>
                <span class="acts" @click.stop>
                  <el-button v-if="!item.isFolder && previewable(item)" link type="primary" size="small"
                             @click="preview(item)">预览</el-button>
                  <el-button v-if="!item.isFolder" link type="primary" size="small" @click="download(item)">下载</el-button>
                </span>
              </div>
            </div>
          </div>
          <el-empty v-else description="文件夹为空" />
        </template>
      </template>
    </div>

    <div class="box error-box" v-else-if="loaded">
      <div class="sad">:(</div>
      <p class="tip">{{ error }}</p>
      <p class="muted small">链接可能已被取消、已过期或不存在</p>
    </div>

    <div class="box loading-box" v-else>
      <el-icon class="is-loading" :size="30"><Loading /></el-icon>
    </div>

    <p class="foot">由 ☁️ MyZone 私人云盘提供 · 文件加密存储</p>

    <!-- 预览 -->
    <el-image-viewer v-if="viewer.visible" :url-list="viewer.urls" :initial-index="viewer.index"
                     @close="viewer.visible = false" />
    <el-dialog v-model="videoDlg.visible" :title="videoDlg.name" width="860px" destroy-on-close top="6vh">
      <video v-if="videoDlg.visible" :src="videoDlg.url" controls autoplay
             style="width: 100%; max-height: 70vh; border-radius: 6px; background: #000" />
    </el-dialog>
    <el-dialog v-model="audioDlg.visible" :title="audioDlg.name" width="460px" destroy-on-close>
      <div style="text-align: center; font-size: 42px; margin-bottom: 8px">🎵</div>
      <audio v-if="audioDlg.visible" :src="audioDlg.url" controls autoplay style="width: 100%" />
    </el-dialog>
    <el-dialog v-model="pdfDlg.visible" :title="pdfDlg.name" width="900px" destroy-on-close top="4vh">
      <iframe v-if="pdfDlg.visible" :src="pdfDlg.url"
              style="width: 100%; height: 74vh; border: none; border-radius: 6px" />
    </el-dialog>
    <el-dialog v-model="textDlg.visible" :title="textDlg.name" width="820px" destroy-on-close top="5vh">
      <pre class="text-pre">{{ textDlg.content }}</pre>
    </el-dialog>
    <!-- Office 文档在线预览(docx / xlsx) -->
    <el-dialog v-model="officeDlg.visible" :title="officeDlg.name" width="960px" destroy-on-close top="4vh">
      <OfficePreview v-if="officeDlg.visible" :kind="officeDlg.kind" :url="officeDlg.url"
                     :download-url="officeDlg.downloadUrl" />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Key, Loading, Download } from '@element-plus/icons-vue'
import ThemeToggle from '../components/ThemeToggle.vue'
import OfficePreview from '../components/OfficePreview.vue'
import { shareApi } from '../api/share'
import type { ShareAccessInfo } from '../api/share'
import {
  formatSize, categoryIcon, isImage, isVideo, isAudio, isPdf, isText, isOfficeDoc, officeKind
} from '../utils/format'

const route = useRoute()
const token = route.params.token as string

const loaded = ref(false)
const error = ref('')
const info = ref<ShareAccessInfo | null>(null)
const needCode = ref(false)
const code = ref('')
const verifying = ref(false)
const st = ref('')
/** 分享根是否为文件夹 */
const isFolder = ref(false)
const rootName = ref('')
/** 当前所在子文件夹路径(分享根为空) */
const trail = ref<Array<{ id: number; name: string }>>([])
const children = ref<any[]>([])
const thumbOk = reactive<Record<number, boolean>>({})

const videoDlg = reactive({ visible: false, name: '', url: '' })
const audioDlg = reactive({ visible: false, name: '', url: '' })
const pdfDlg = reactive({ visible: false, name: '', url: '' })
const textDlg = reactive({ visible: false, name: '', content: '' })
const officeDlg = reactive({
  visible: false, name: '', kind: 'docx' as 'docx' | 'xlsx', url: '', downloadUrl: ''
})
const viewer = reactive({ visible: false, urls: [] as string[], index: 0 })

/** 单文件分享时 children 里唯一的伪条目(id=0) */
const singleItem = computed(() => (isFolder.value ? null : children.value[0]))
const heroIcon = computed(() =>
  categoryIcon({ isFolder: false, category: info.value?.category || 'OTHER' }))
const heroPreviewable = computed(() => !!singleItem.value && previewable(singleItem.value))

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
  verifying.value = true
  try {
    const data = await shareApi.verify(token, code.value)
    st.value = data.st
    rootName.value = data.name
    trail.value = []
    isFolder.value = !!data.isFolder
    if (data.isFolder) {
      children.value = data.items
    } else {
      children.value = [{
        id: 0, name: data.name, isFolder: false, size: data.size,
        category: data.category, hasThumb: false, mime: null,
        playable: null, transcodeStatus: null
      }]
    }
  } finally {
    verifying.value = false
  }
}

async function enter(folder: any) {
  if (!folder.isFolder) {
    preview(folder)
    return
  }
  const items = await shareApi.children(token, st.value, folder.id || null)
  const idx = trail.value.findIndex((t) => t.id === folder.id)
  // 已在路径中 → 回到该层;否则下钻一层
  trail.value = idx >= 0
    ? trail.value.slice(0, idx + 1)
    : [...trail.value, { id: folder.id, name: folder.name }]
  children.value = items
}

/** 面包屑跳转:-1 为分享根 */
async function goTrail(i: number) {
  if (i < 0) {
    children.value = await shareApi.children(token, st.value, null)
    trail.value = []
    return
  }
  await enter({ ...trail.value[i], isFolder: true })
}

function thumbSrc(item: any): string {
  return shareApi.thumbUrl(token, st.value, item.id)
}

function downloadFolderZip() {
  const cur = trail.value[trail.value.length - 1]
  window.open(shareApi.zipUrl(token, st.value, cur ? [cur.id] : undefined), '_blank')
}

function previewable(item: any): boolean {
  return isImage(item) || isVideo(item) || isAudio(item) || isPdf(item) || isText(item) || isOfficeDoc(item)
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
  } else if (isOfficeDoc(item)) {
    officeDlg.name = item.name
    officeDlg.kind = officeKind(item.name)
    officeDlg.url = shareApi.rawUrl(token, st.value, shareIdOf(item))
    officeDlg.downloadUrl = shareApi.downloadUrl(token, st.value, shareIdOf(item) ?? -1)
    officeDlg.visible = true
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
  min-height: 100vh; display: flex; flex-direction: column; align-items: center;
  background: linear-gradient(135deg, #e0f2ff 0%, #f5f7fa 60%);
  padding: 48px 16px 24px; position: relative;
}
.dark .share-page { background: var(--mz-page-bg); }
.corner-toggle { position: fixed; top: 18px; right: 18px; z-index: 5; }
.box {
  width: min(960px, 94vw); background: var(--mz-surface); border: 1px solid var(--mz-border);
  border-radius: var(--mz-radius); padding: 24px; box-shadow: var(--mz-shadow);
  animation: riseIn 0.4s cubic-bezier(0.34, 1.2, 0.64, 1) backwards;
  transition: background 0.3s, border-color 0.3s;
}
.error-box, .loading-box { width: min(460px, 94vw); text-align: center; padding: 44px 24px; }
.sad { font-size: 40px; font-weight: 700; color: var(--mz-text-muted); margin-bottom: 10px; }
.head { display: flex; align-items: center; gap: 12px; margin-bottom: 18px; }
.logo {
  width: 44px; height: 44px; border-radius: 12px; font-size: 24px; line-height: 44px; text-align: center;
  background: var(--mz-gradient); box-shadow: var(--mz-shadow);
}
.title { font-weight: 700; font-size: 16px; }
.small { font-size: 12px; }
.muted { color: var(--mz-text-muted); }

/* 提取码 */
.code-area { text-align: center; padding: 28px 0 12px; }
.lock { font-size: 44px; animation: bounce 2.4s ease-in-out infinite; }
.code-area .tip { font-size: 16px; font-weight: 600; margin: 10px 0 16px; }
.code-input { width: 240px; margin-right: 10px; }
.code-btn { width: 110px; }
@keyframes bounce {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-6px); }
}

/* 面包屑 */
.crumbs {
  display: flex; align-items: center; flex-wrap: wrap; gap: 6px; font-size: 13px;
  padding: 8px 12px; margin-bottom: 14px;
  background: var(--mz-hover-bg); border-radius: 8px;
}
.crumb { cursor: pointer; color: var(--mz-text-muted); transition: color 0.15s; }
.crumb:hover, .crumb.active { color: #409eff; }
.sep { color: var(--mz-text-muted); }

/* 单文件英雄卡 */
.hero { text-align: center; padding: 28px 0 18px; }
.hero-icon { font-size: 72px; line-height: 1.2; animation: floaty 3.6s ease-in-out infinite; }
.hero-name {
  font-size: 18px; font-weight: 600; margin: 14px auto 4px; max-width: 640px;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.hero-actions { margin-top: 22px; display: flex; justify-content: center; gap: 12px; }
@keyframes floaty {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-8px); }
}

/* 文件夹 */
.folder-bar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(156px, 1fr)); gap: 12px; }
.item {
  background: var(--mz-surface); border: 1px solid var(--mz-border); border-radius: var(--mz-radius);
  padding: 10px; cursor: pointer;
  transition: transform var(--mz-transition), box-shadow var(--mz-transition), border-color var(--mz-transition);
  animation: riseIn 0.35s ease backwards;
}
.item:hover { transform: translateY(-4px); box-shadow: var(--mz-shadow-hover); border-color: var(--mz-accent-border); }
.thumb {
  aspect-ratio: 4 / 3; border-radius: 8px; overflow: hidden; position: relative;
  background: var(--mz-hover-bg); display: flex; align-items: center; justify-content: center;
}
.thumb img { width: 100%; height: 100%; object-fit: cover; display: block; }
.big-icon { font-size: 42px; }
.name {
  margin-top: 8px; font-size: 13px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.meta {
  display: flex; justify-content: space-between; align-items: center;
  margin-top: 2px; min-height: 24px; font-size: 12px;
}
.acts { opacity: 0; transition: opacity 0.15s; }
.item:hover .acts { opacity: 1; }
/* 触屏设备无悬停,操作按钮常显 */
@media (hover: none) { .acts { opacity: 1; } }

.text-pre {
  max-height: 70vh; overflow: auto; white-space: pre-wrap; word-break: break-all; font-size: 13px;
  margin: 0; padding: 12px; background: var(--mz-hover-bg); border-radius: 8px;
}
.foot { margin-top: 18px; font-size: 12px; color: var(--mz-text-muted); }
@keyframes riseIn {
  from { opacity: 0; transform: translateY(14px); }
  to { opacity: 1; transform: translateY(0); }
}
@media (max-width: 600px) {
  .code-input { width: 100%; margin: 0 0 10px; }
  .code-btn { width: 100%; }
}
</style>
