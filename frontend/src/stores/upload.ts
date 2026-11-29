import { defineStore } from 'pinia'
import { uploadApi } from '../api/upload'

export interface UploadItem {
  key: string
  file: File
  name: string
  size: number
  parentId: number | null
  state: 'waiting' | 'hashing' | 'uploading' | 'paused' | 'done' | 'error'
  progress: number
  uploadedBytes: number
  speed: number
  uploadId: string
  uploaded: Set<number>
  totalChunks: number
  chunkSize: number
  error: string
}

async function fileSha256(file: File, onProgress: (p: number) => void): Promise<string> {
  const { createSHA256 } = await import('hash-wasm')
  const hasher = await createSHA256()
  const chunkSize = 8 * 1024 * 1024
  for (let off = 0; off < file.size; off += chunkSize) {
    const buf = await file.slice(off, Math.min(off + chunkSize, file.size)).arrayBuffer()
    hasher.update(new Uint8Array(buf))
    onProgress(Math.min(99, Math.round(((off + chunkSize) / Math.max(file.size, 1)) * 100)))
  }
  return hasher.digest('hex')
}

let runnerRunning = false
let onComplete: (() => void) | null = null

export const useUploadStore = defineStore('upload', {
  state: () => ({
    items: [] as UploadItem[],
    collapsed: false
  }),
  getters: {
    activeCount: (s) => s.items.filter((i) => i.state === 'uploading' || i.state === 'waiting').length
  },
  actions: {
    onCompleted(cb: () => void) {
      onComplete = cb
    },
    addFiles(files: File[], parentId: number | null) {
      for (const file of files) {
        this.items.push({
          key: `${file.name}-${file.size}-${Date.now()}-${Math.random()}`,
          file, name: file.name, size: file.size, parentId,
          state: 'waiting', progress: 0, uploadedBytes: 0, speed: 0,
          uploadId: '', uploaded: new Set(), totalChunks: 0, chunkSize: 0, error: ''
        })
      }
      this.run()
    },
    async run() {
      if (runnerRunning) return
      runnerRunning = true
      try {
        while (true) {
          const item = this.items.find((i) => i.state === 'waiting')
          if (!item) break
          await this.uploadOne(item)
        }
      } finally {
        runnerRunning = false
      }
      if (onComplete && this.items.some((i) => i.state === 'done')) {
        onComplete()
      }
    },
    async uploadOne(item: UploadItem) {
      try {
        // 0. 计算整文件 SHA-256,尝试秒传;哈希失败仅跳过秒传,不阻断上传
        if (!item.uploadId) {
          try {
            item.state = 'hashing'
            const sha = await fileSha256(item.file, (p) => { item.progress = p })
            item.progress = 100
            const hit = await uploadApi.instant(item.name, item.size, item.parentId, sha)
            if (hit) {
              item.state = 'done'
              return
            }
          } catch (e) {
            console.warn('秒传校验失败,回退正常上传:', e)
          }
        }
        // 1. 初始化(或恢复)任务
        item.state = 'uploading'
        item.progress = 0
        if (!item.uploadId) {
          const init = await uploadApi.init(item.name, item.size, item.parentId)
          item.uploadId = init.uploadId
          item.chunkSize = init.chunkSize
          item.totalChunks = init.totalChunks
          item.uploaded = new Set(init.uploadedIndexes)
        } else {
          const st = await uploadApi.status(item.uploadId)
          item.uploaded = new Set(st.uploadedIndexes)
        }
        if (item.totalChunks === 0) {
          // 空文件
          await uploadApi.complete(item.uploadId)
          item.state = 'done'
          item.progress = 100
          return
        }

        // 2. 顺序上传分片(断点续传:跳过已上传)
        const file = item.file
        let lastTime = Date.now()
        let lastBytes = item.uploadedBytes
        for (let index = 0; index < item.totalChunks; index++) {
          if (item.state === 'paused') return // 暂停退出,保留 uploadId 可续传
          if (item.uploaded.has(index)) {
            item.uploadedBytes = Math.min((index + 1) * item.chunkSize, item.size)
            item.progress = Math.floor((item.uploadedBytes / item.size) * 100)
            continue
          }
          const start = index * item.chunkSize
          const end = Math.min(start + item.chunkSize, item.size)
          const blob = await file.slice(start, end).arrayBuffer()
          await withRetry(() => uploadApi.chunk(item.uploadId, index, blob), 3)
          item.uploaded.add(index)
          item.uploadedBytes = end
          item.progress = Math.floor((item.uploadedBytes / item.size) * 100)
          const now = Date.now()
          if (now - lastTime > 500) {
            item.speed = ((item.uploadedBytes - lastBytes) / (now - lastTime)) * 1000
            lastTime = now
            lastBytes = item.uploadedBytes
          }
        }

        // 3. 完成
        await uploadApi.complete(item.uploadId)
        item.state = 'done'
        item.progress = 100
        item.speed = 0
      } catch (e: any) {
        item.state = 'error'
        item.error = e?.message || '上传失败'
        item.speed = 0
      }
    },
    pause(key: string) {
      const item = this.items.find((i) => i.key === key)
      if (item && item.state === 'uploading') item.state = 'paused'
    },
    resume(key: string) {
      const item = this.items.find((i) => i.key === key)
      if (item && (item.state === 'paused' || item.state === 'error')) {
        item.state = 'waiting'
        item.error = ''
        this.run()
      }
    },
    remove(key: string) {
      const idx = this.items.findIndex((i) => i.key === key)
      if (idx >= 0) {
        const item = this.items[idx]
        if (item.state === 'uploading') item.state = 'paused'
        if (item.uploadId && item.state !== 'done') {
          uploadApi.cancel(item.uploadId).catch(() => {})
        }
        this.items.splice(idx, 1)
      }
    },
    clearFinished() {
      this.items = this.items.filter((i) => i.state !== 'done')
    }
  }
})

async function withRetry<T>(fn: () => Promise<T>, attempts: number): Promise<T> {
  let lastErr: unknown
  for (let i = 0; i < attempts; i++) {
    try {
      return await fn()
    } catch (e) {
      lastErr = e
      await new Promise((r) => setTimeout(r, 1000 * (i + 1)))
    }
  }
  throw lastErr
}
