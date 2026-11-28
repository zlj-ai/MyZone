import { http } from './http'
import type { UserInfo } from '../types'

export interface LoginResult {
  token: string
  user: UserInfo
}

export const authApi = {
  login: (username: string, password: string) =>
    http.post<unknown, LoginResult>('/auth/login', { username, password }),
  register: (username: string, password: string, inviteCode: string) =>
    http.post<unknown, LoginResult>('/auth/register', { username, password, inviteCode }),
  me: () => http.get<unknown, UserInfo>('/auth/me'),
  changePassword: (oldPassword: string, newPassword: string) =>
    http.post('/auth/password', { oldPassword, newPassword })
}
