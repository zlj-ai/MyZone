export function formatSize(bytes: number | null | undefined): string {
  if (bytes == null || bytes === 0) return bytes === 0 ? '0 B' : '-'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let v = bytes
  let i = 0
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024
    i++
  }
  return `${v.toFixed(i === 0 ? 0 : 1)} ${units[i]}`
}

export function formatDate(s: string | null | undefined): string {
  if (!s) return '-'
  return s.replace('T', ' ').slice(0, 19)
}

export function categoryIcon(item: { isFolder: boolean; category: string }): string {
  if (item.isFolder) return '📁'
  switch (item.category) {
    case 'IMAGE': return '🖼️'
    case 'VIDEO': return '🎬'
    case 'AUDIO': return '🎵'
    case 'DOCUMENT': return '📄'
    default: return '📦'
  }
}

export function isImage(item: { category: string; isFolder: boolean }): boolean {
  return !item.isFolder && item.category === 'IMAGE'
}

export function isVideo(item: { category: string; isFolder: boolean }): boolean {
  return !item.isFolder && item.category === 'VIDEO'
}

export function isAudio(item: { category: string; isFolder: boolean }): boolean {
  return !item.isFolder && item.category === 'AUDIO'
}

export function isPdf(item: { mime: string | null }): boolean {
  return item.mime === 'application/pdf'
}

export function isText(item: { mime: string | null }): boolean {
  return !!item.mime && (item.mime.startsWith('text/') || ['application/json', 'application/xml'].includes(item.mime))
}

/** 支持在线预览的 Office 文档(按扩展名判断;旧版 .doc/.xls/.ppt 与 .pptx 仅支持下载) */
export function isOfficeDoc(item: { name: string; isFolder?: boolean }): boolean {
  if (item.isFolder) return false
  const ext = item.name.split('.').pop()?.toLowerCase() ?? ''
  return ext === 'docx' || ext === 'xlsx'
}

export function officeKind(name: string): 'docx' | 'xlsx' {
  return name.split('.').pop()?.toLowerCase() === 'xlsx' ? 'xlsx' : 'docx'
}
