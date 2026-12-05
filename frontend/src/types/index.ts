export interface UserInfo {
  id: number
  username: string
  role: string
  quotaBytes: number
  usedBytes: number
  status: number
  createdAt: string
}

export interface FileItem {
  id: number
  parentId: number | null
  name: string
  isFolder: boolean
  size: number
  mime: string | null
  category: string
  hasThumb: boolean
  sha256: string | null
  playable: boolean | null
  transcodeStatus: number | null
  transcodeProgress: number | null
  updatedAt: string
  path: string | null
}

export interface PageResult<T> {
  records: T[]
  total: number
}

export interface Breadcrumb {
  id: number | null
  name: string
}

/** status:0 有效 / 1 已取消 / 2 已过期 */
export interface ShareItem {
  id: number
  token: string
  fileId: number
  fileName: string
  fileExists: boolean
  isFolder: boolean
  size: number
  extractCode: string | null
  expireAt: string | null
  status: number
  viewCount: number
  downloadCount: number
  createdAt: string
}

export interface ShareStats {
  total: number
  active: number
  invalid: number
}

export interface InviteCode {
  id: number
  code: string
  usedBy: number | null
  usedAt: string | null
  createdAt: string
}

export interface StorageSummary {
  quotaBytes: number
  usedBytes: number
  fileCount: number
  trashCount: number
  categorySize: Record<string, number>
}
