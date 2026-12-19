import { defineStore } from 'pinia'

export interface User {
  id: number
  username: string
  nickname: string
  avatarUrl: string | null
  role: 'USER' | 'ADMIN'
}

export interface Tokens {
  accessToken: string
  refreshToken: string
  expiresIn: number
}

export const useUser = defineStore('user', {
  state: () => ({
    user: JSON.parse(localStorage.getItem('tf_user') || 'null') as User | null,
    accessToken: localStorage.getItem('tf_accessToken'),
    refreshToken: localStorage.getItem('tf_refreshToken'),
    unreadNotifyCount: Number(localStorage.getItem('tf_unreadNotifyCount') || 0),
  }),
  actions: {
    setUnread(count: number) {
      this.unreadNotifyCount = count
      localStorage.setItem('tf_unreadNotifyCount', String(count))
    },
    save(tokens: Tokens, user?: User) {
      if (user) this.user = user
      this.accessToken = tokens.accessToken
      this.refreshToken = tokens.refreshToken
      localStorage.setItem('tf_user', JSON.stringify(this.user))
      localStorage.setItem('tf_accessToken', tokens.accessToken)
      localStorage.setItem('tf_refreshToken', tokens.refreshToken)
      localStorage.setItem('tf_unreadNotifyCount', String(this.unreadNotifyCount))
    },
    clear() {
      for (const name of ['user', 'accessToken', 'refreshToken', 'unreadNotifyCount']) {
        localStorage.removeItem('tf_' + name)
      }
      this.$reset()
    }
  }
})
