import axios, { type InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import { useUser, type Tokens } from '../stores/user'
import router from '../router'

const http = axios.create({ baseURL: '/api/v1', timeout: 15000 })
let isRefreshing = false
type Waiter = { resolve: (token: string) => void, reject: (reason: unknown) => void }
const pendingQueue: Waiter[] = []

http.interceptors.request.use(config => {
  const token = useUser().accessToken
  if (token) config.headers.Authorization = 'Bearer ' + token
  config.headers['X-Request-Id'] = crypto.randomUUID()
  return config
})

export async function refresh() {
  if (isRefreshing) return new Promise<string>((resolve, reject) => pendingQueue.push({ resolve, reject }))
  const store = useUser()
  const refreshToken = store.refreshToken
  isRefreshing = true
  try {
    const response = await axios.post<{ data: Tokens }>('/api/v1/auth/refresh', { refreshToken }, {
      headers: { 'X-Request-Id': crypto.randomUUID() }, timeout: 15000
    })
    if (store.refreshToken !== refreshToken) throw new Error('登录状态已变化')
    const tokens = response.data.data
    store.save(tokens)
    pendingQueue.splice(0).forEach(item => item.resolve(tokens.accessToken))
    return tokens.accessToken
  } catch (error) {
    pendingQueue.splice(0).forEach(item => item.reject(error))
    if (store.refreshToken === refreshToken) {
      store.clear()
      ElMessage.error('登录已过期，请重新登录')
      void router.replace({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
    }
    throw error
  } finally {
    isRefreshing = false
  }
}

http.interceptors.response.use(response => response.data.data, async error => {
  const config = error.config as InternalAxiosRequestConfig & { retried?: boolean }
  const store = useUser()
  if (error.response?.status === 401 && error.response.data?.code === 40101 &&
      store.refreshToken && !config.retried && !['/auth/login', '/auth/refresh'].includes(config.url || '')) {
    config.retried = true
    if (config.headers.Authorization === 'Bearer ' + store.accessToken) await refresh()
    return http.request(config)
  }
  ElMessage.error(error.response?.data?.message || '网络连接失败，请稍后重试')
  return Promise.reject(error)
})

export function api<T>(url: string, method = 'GET', data?: unknown, headers?: Record<string, string>) {
  return http.request<unknown, T>({ url, method, data, headers })
}

export interface Page<T> { items: T[], total: number, hasMore: boolean }
export interface Category { id: number, name: string, articleCount: number }
export interface Article {
  id: number
  title: string
  categoryId: number
  summary: string
  contentMd: string
  tags: string[]
  coverUrl: string | null
  status: number
  publishedAt: string | null
  likeCount: number
  favoriteCount: number
  commentCount: number
  liked: boolean
  favorited: boolean
  editable: boolean
}
