import { http, getToken } from './http'
import type { FileItem, PageResult, Breadcrumb, StorageSummary } from '../types'

export const fileApi = {
  list: (params: Record<string, unknown>) =>
    http.get<unknown, PageResult<FileItem>>('/files/list', { params }),
  mkdir: (parentId: number | null, name: string) =>
    http.post<unknown, FileItem>('/files/folder', { parentId, name }),
  tree: () => http.get<unknown, any[]>('/files/tree'),
  breadcrumbs: (id: number) =>
    http.get<unknown, Breadcrumb[]>(`/files/breadcrumbs/${id}`),
  rename: (id: number, name: string) =>
    http.put<unknown, FileItem>(`/files/${id}/name`, { name }),
  move: (ids: number[], targetParentId: number | null) =>
    http.post('/files/batch/move', { ids, targetParentId }),
  trash: (ids: number[]) => http.post('/files/batch/trash', { ids }),
  zipUrl: (ids: number[]) =>
    `/api/files/zip?ids=${ids.join(',')}&token=${encodeURIComponent(getToken())}`,
  trashList: (page: number, size: number) =>
    http.get<unknown, PageResult<FileItem>>('/files/trash/list', { params: { page, size } }),
  restore: (id: number) => http.put(`/files/trash/${id}/restore`),
  purge: (id: number) => http.delete(`/files/trash/${id}`),
  emptyTrash: () => http.delete('/files/trash'),
  rawUrl: (id: number) => `/api/files/${id}/raw?token=${encodeURIComponent(getToken())}`,
  thumbUrl: (id: number) => `/api/files/${id}/thumb?token=${encodeURIComponent(getToken())}`,
  downloadUrl: (id: number) => `/api/files/${id}/download?token=${encodeURIComponent(getToken())}`,
  summary: () => http.get<unknown, StorageSummary>('/storage/summary'),
  duplicates: () => http.get<unknown, Array<{ sha256: string; size: number; items: FileItem[] }>>('/files/duplicates'),
  textContent: (id: number) =>
    fetch(`/api/files/${id}/raw?token=${encodeURIComponent(getToken())}`)
      .then((r) => r.text()),
  updateText: (id: number, content: string) =>
    http.put<unknown, unknown>(`/files/${id}/content`, { content }),
  transcodeStart: (id: number) => http.post(`/files/${id}/transcode`),
  transcodeCancel: (id: number) => http.delete(`/files/${id}/transcode`),
  transcodeStatus: (id: number) =>
    http.get<unknown, { status: number | null; progress: number | null; ready: boolean }>(
      `/files/${id}/transcode`),
  transcodeRawUrl: (id: number) =>
    `/api/files/${id}/transcode-raw?token=${encodeURIComponent(getToken())}`
}
