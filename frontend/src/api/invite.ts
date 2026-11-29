import { http } from './http'

export interface MyInvite {
  id: number
  code: string
  usedBy: number | null
  usedAt: string | null
  createdAt: string
}

export const inviteApi = {
  my: () => http.get<unknown, MyInvite[]>('/invites/my'),
  generate: (count: number) => http.post<unknown, string[]>('/invites/generate', { count })
}
