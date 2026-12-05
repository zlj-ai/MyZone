<template>
  <div class="office-preview">
    <div v-if="loading" class="center">
      <el-icon class="is-loading" :size="28"><Loading /></el-icon>
      <p class="muted">正在解析文档…</p>
    </div>

    <el-alert v-else-if="error" type="warning" :closable="false" show-icon :title="error">
      <el-button v-if="downloadUrl" type="primary" size="small" style="margin-top: 8px" @click="download">
        下载文件
      </el-button>
    </el-alert>

    <!-- Excel:每个工作表一张表,首行作为表头 -->
    <template v-else-if="kind === 'xlsx'">
      <el-tabs v-if="sheets.length > 1" v-model="activeSheet" size="small" type="card">
        <el-tab-pane v-for="s in sheets" :key="s.name" :label="s.name" :name="s.name" />
      </el-tabs>
      <div class="sheet-wrap">
        <table v-if="activeRows.length" class="sheet">
          <tbody>
            <tr v-for="(row, ri) in activeRows" :key="ri">
              <td v-for="(cell, ci) in row" :key="ci" :class="{ head: ri === 0 }">{{ cell }}</td>
            </tr>
          </tbody>
        </table>
        <el-empty v-else description="该工作表为空" :image-size="60" />
      </div>
      <div class="muted small" v-if="activeTruncated">
        数据量较大,仅显示前 {{ MAX_ROWS }} 行 × {{ MAX_COLS }} 列,完整内容请下载查看
      </div>
    </template>

    <!-- Word:交给 docx-preview 渲染为分页文档 -->
    <div v-else ref="docxEl" class="docx-wrap"></div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { Loading } from '@element-plus/icons-vue'

const props = defineProps<{
  kind: 'docx' | 'xlsx'
  url: string
  downloadUrl?: string
}>()

/** 超过此大小的文档不做在线解析(提示下载) */
const MAX_BYTES = 20 * 1024 * 1024
/** Excel 大表只渲染前若干行列,避免拖垮页面 */
const MAX_ROWS = 500
const MAX_COLS = 40

type Sheet = { name: string; rows: string[][]; truncated: boolean }

const loading = ref(true)
const error = ref('')
const sheets = shallowRef<Sheet[]>([])
const activeSheet = ref('')
const docxEl = ref<HTMLElement>()
let disposed = false

const active = computed(() => sheets.value.find((s) => s.name === activeSheet.value))
const activeRows = computed(() => active.value?.rows ?? [])
const activeTruncated = computed(() => active.value?.truncated ?? false)

onMounted(load)
onBeforeUnmount(() => { disposed = true })

async function load() {
  try {
    const res = await fetch(props.url)
    if (!res.ok) throw new Error(`文档读取失败(${res.status})`)
    const buf = await res.arrayBuffer()
    if (buf.byteLength > MAX_BYTES) throw new Error('文档超过 20MB,请下载后查看')
    if (disposed) return
    if (props.kind === 'xlsx') {
      await renderXlsx(buf)
    } else {
      // 先渲染出容器节点,再交给 docx-preview
      loading.value = false
      await nextTick()
      if (!disposed && docxEl.value) {
        await renderDocx(buf, docxEl.value)
      }
      return
    }
  } catch (e: any) {
    error.value = e?.message || '文档解析失败,请下载后查看'
  }
  loading.value = false
}

async function renderXlsx(buf: ArrayBuffer) {
  const XLSX = await import('xlsx')
  const wb = XLSX.read(buf, { type: 'array' })
  sheets.value = wb.SheetNames.map((name) => {
    const ws = wb.Sheets[name]
    if (!ws || !ws['!ref']) {
      return { name, rows: [], truncated: false }
    }
    const full = XLSX.utils.decode_range(ws['!ref'])
    const part = { ...full, e: { r: Math.min(full.e.r, MAX_ROWS - 1), c: Math.min(full.e.c, MAX_COLS - 1) } }
    const aoa = XLSX.utils.sheet_to_json<unknown[]>(ws, { header: 1, raw: false, defval: '', range: part })
    return {
      name,
      rows: aoa.map((row) => (row ?? []).map((cell) => String(cell ?? ''))),
      truncated: full.e.r > part.e.r || full.e.c > part.e.c
    }
  })
  activeSheet.value = wb.SheetNames[0] ?? ''
}

async function renderDocx(buf: ArrayBuffer, el: HTMLElement) {
  const { renderAsync } = await import('docx-preview')
  await renderAsync(buf, el, null, {
    className: 'docx',
    inWrapper: true,
    breakPages: true,
    ignoreLastRenderedPageBreak: true
  })
}

function download() {
  if (props.downloadUrl) window.open(props.downloadUrl, '_blank')
}
</script>

<style scoped>
.office-preview { min-height: 200px; }
.office-preview .center { text-align: center; padding: 60px 0; }
.office-preview .small { font-size: 12px; margin-top: 6px; }

/* Excel */
.sheet-wrap {
  max-height: 64vh; overflow: auto; border: 1px solid var(--mz-border); border-radius: 8px;
  background: var(--mz-surface);
}
.sheet { border-collapse: collapse; font-size: 13px; white-space: nowrap; }
.sheet td {
  border: 1px solid var(--mz-border); padding: 5px 10px; min-width: 48px; max-width: 360px;
  overflow: hidden; text-overflow: ellipsis;
}
.sheet td.head { background: var(--mz-hover-bg); font-weight: 600; position: sticky; top: 0; z-index: 1; }

/* Word:文档页保持白底(与打印效果一致),外围跟随主题 */
.docx-wrap {
  max-height: 72vh; overflow: auto; border-radius: 8px; background: var(--mz-hover-bg);
}
.docx-wrap :deep(.docx-wrapper) { background: transparent; padding: 16px; }
.docx-wrap :deep(.docx-wrapper > section.docx) {
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.22); margin-bottom: 16px;
}
</style>
