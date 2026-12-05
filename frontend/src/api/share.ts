import { http } from './http'
import type { PageResult, ShareItem, ShareStats } from '../types'

export type ShareFilter = 'all' | 'active' | 'invalid'

export interface ShareAccessInfo {
  name: string
  isFolder: boolean
  size: number
  category: string
  needCode: boolean
}

export interface ShareAccessData extends ShareAccessInfo {
  st: string
  items: Array<{
    id: number
    name: string
    isFolder: boolean
    size: number
    category: string
    hasThumb: boolean
    mime: string | null
  }>
}

export const shareApi = {
  list: (page: number, size: number, filter: ShareFilter = 'all') =>
    http.get<unknown, PageResult<ShareItem>>('/shares/list', {
      params: { page, size, filter: filter === 'all' ? undefined : filter }
    }),
  stats: () => http.get<unknown, ShareStats>('/shares/stats'),
  create: (fileId: number, extractCode: string, expireDays: number) =>
    http.post<unknown, { id: number; token: string; extractCode: string }>('/shares/create', {
      fileId, extractCode: extractCode || null, expireDays
    }),
  cancel: (id: number) => http.delete(`/shares/${id}`),
  /** 删除一条已失效(已取消/已过期)的分享记录 */
  removeRecord: (id: number) => http.delete(`/shares/${id}/record`),
  /** 清理全部已失效分享,返回清理条数 */
  purgeInvalid: () => http.delete<unknown, number>('/shares/expired'),

  // 公开访问
  info: (token: string) =>
    http.get<unknown, ShareAccessInfo>(`/public/share/${token}`),
  verify: (token: string, code: string) =>
    http.post<unknown, ShareAccessData>(`/public/share/${token}/verify`, { code: code || null }),
  children: (token: string, st: string, id: number | null) =>
    http.get<unknown, ShareAccessData['items']>(`/public/share/${token}/list`, {
      params: { st, id: id ?? undefined }
    }),
  rawUrl: (token: string, st: string, id: number) =>
    `/api/public/share/${token}/raw?st=${encodeURIComponent(st)}&id=${id}`,
  transcodeRawUrl: (token: string, st: string, id: number) =>
    `/api/public/share/${token}/transcode-raw?st=${encodeURIComponent(st)}&id=${id}`,
  zipUrl: (token: string, st: string, ids?: number[]) =>
    `/api/public/share/${token}/zip?st=${encodeURIComponent(st)}` +
    (ids && ids.length ? `&ids=${ids.join(',')}` : ''),
  downloadUrl: (token: string, st: string, id: number) =>
    `/api/public/share/${token}/download?st=${encodeURIComponent(st)}&id=${id}`,
  thumbUrl: (token: string, st: string, id: number) =>
    `/api/public/share/${token}/thumb?st=${encodeURIComponent(st)}&id=${id}`
}
