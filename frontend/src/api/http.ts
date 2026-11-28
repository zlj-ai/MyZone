import axios from 'axios'
import { ElMessage } from 'element-plus'

export const TOKEN_KEY = 'myzone_token'

export const http = axios.create({ baseURL: '/api', timeout: 120000 })

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (res) => {
    const body = res.data
    if (body && typeof body.code === 'number' && body.code !== 0) {
      if (body.code === 401) {
        localStorage.removeItem(TOKEN_KEY)
        if (location.pathname !== '/login') {
          location.href = '/login'
        }
      }
      ElMessage.error(body.msg || '操作失败')
      return Promise.reject(new Error(body.msg))
    }
    return body.data !== undefined ? body.data : body
  },
  (err) => {
    if (err.response?.status === 401) {
      localStorage.removeItem(TOKEN_KEY)
      if (location.pathname !== '/login') {
        location.href = '/login'
      }
    }
    const msg = err.response?.data?.msg || err.message || '网络错误'
    ElMessage.error(msg)
    return Promise.reject(err)
  }
)

/** 不走统一响应包装的原始请求(下载/分片等) */
export const rawHttp = axios.create({ baseURL: '/api', timeout: 600000 })

rawHttp.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

export function getToken(): string {
  return localStorage.getItem(TOKEN_KEY) || ''
}
