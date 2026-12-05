import { http } from './http'
import type { InviteCode, PageResult, UserInfo } from '../types'

export interface AdminStats {
  userCount: number
  fileCount: number
  folderCount: number
  trashCount: number
  categorySize: Record<string, number>
  perUser: Array<{ username: string; usedBytes: number; quotaBytes: number }>
}

/** 旧文件 SHA-256 补算任务状态 */
export interface HashBackfillStatus {
  running: boolean
  pending: number
  processed: number
  failed: number
  startedAt: string | null
  finishedAt: string | null
}

/** 未完成上传任务统计 */
export interface UploadTaskStats {
  pending: number
  stale: number
  staleHours: number
  removed?: number
}

export const adminApi = {
  users: (page: number, size: number, keyword: string) =>
    http.get<unknown, PageResult<UserInfo>>('/admin/users', {
      params: { page, size, keyword: keyword || undefined }
    }),
  updateUser: (id: number, data: { quotaBytes?: number; status?: number; newPassword?: string }) =>
    http.put(`/admin/users/${id}`, data),
  deleteUser: (id: number) => http.delete(`/admin/users/${id}`),
  invites: () => http.get<unknown, InviteCode[]>('/admin/invites'),
  generateInvites: (count: number) =>
    http.post<unknown, string[]>('/admin/invites', { count }),
  deleteInvite: (id: number) => http.delete(`/admin/invites/${id}`),
  stats: () => http.get<unknown, AdminStats>('/admin/stats'),
  hashBackfillStatus: () =>
    http.get<unknown, HashBackfillStatus>('/admin/maintenance/hash-backfill'),
  runHashBackfill: () =>
    http.post<unknown, HashBackfillStatus>('/admin/maintenance/hash-backfill/run'),
  uploadTaskStats: () =>
    http.get<unknown, UploadTaskStats>('/admin/maintenance/upload-tasks'),
  purgeUploadTasks: () =>
    http.post<unknown, UploadTaskStats>('/admin/maintenance/upload-tasks/purge')
}
