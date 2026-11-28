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
  stats: () => http.get<unknown, AdminStats>('/admin/stats')
}
