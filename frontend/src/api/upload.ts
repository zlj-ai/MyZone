import { http, getToken } from './http'

export const uploadApi = {
  init: (name: string, size: number, parentId: number | null) =>
    http.post<unknown, { uploadId: string; chunkSize: number; totalChunks: number; uploadedIndexes: number[] }>(
      '/upload/init', { name, size, parentId }),
  instant: (name: string, size: number, parentId: number | null, sha256: string) =>
    http.post<unknown, import('../types').FileItem | null>('/upload/instant', { name, size, parentId, sha256 }),
  status: (uploadId: string) =>
    http.get<unknown, { uploadId: string; chunkSize: number; totalChunks: number; uploadedIndexes: number[] }>(
      `/upload/${uploadId}/status`),
  chunk: (uploadId: string, index: number, data: ArrayBuffer) =>
    fetch(`/api/upload/${uploadId}/chunk?index=${index}`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${getToken()}`,
        'Content-Type': 'application/octet-stream'
      },
      body: data
    }).then(async (r) => {
      const body = await r.json()
      if (body.code !== 0) {
        throw new Error(body.msg || '分片上传失败')
      }
      return body.data as number
    }),
  complete: (uploadId: string) =>
    http.post<unknown, unknown>(`/upload/${uploadId}/complete`),
  cancel: (uploadId: string) => http.delete(`/upload/${uploadId}`)
}
