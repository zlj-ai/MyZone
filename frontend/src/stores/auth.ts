import { defineStore } from 'pinia'
import { authApi } from '../api/auth'
import { TOKEN_KEY } from '../api/http'
import type { UserInfo } from '../types'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    user: null as UserInfo | null
  }),
  getters: {
    isLoggedIn: (s) => !!s.token,
    isAdmin: (s) => s.user?.role === 'ADMIN'
  },
  actions: {
    async login(username: string, password: string) {
      const result = await authApi.login(username, password)
      this.apply(result)
    },
    async register(username: string, password: string, inviteCode: string) {
      const result = await authApi.register(username, password, inviteCode)
      this.apply(result)
    },
    apply(result: { token: string; user: UserInfo }) {
      this.token = result.token
      this.user = result.user
      localStorage.setItem(TOKEN_KEY, result.token)
    },
    async refreshMe() {
      this.user = await authApi.me()
    },
    async logout() {
      // 服务端令牌失效(失败不阻塞本地登出)
      try {
        await authApi.logout()
      } catch { /* ignore */ }
      this.token = ''
      this.user = null
      localStorage.removeItem(TOKEN_KEY)
    }
  }
})
