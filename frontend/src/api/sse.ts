import { refresh } from './http'
import { useUser } from '../stores/user'

export interface Citation { index: number, sourceType: string, id: number, title: string, snippet: string }
export interface Tool { tool: string, args: object, summary?: string, status?: 'running' | 'done' }
type Frame = Citation & Tool & { content: string, message: string, messageId: number, mode: string, tokenUsage: number }

export async function stream(body: object, signal: AbortSignal, receive: (event: string, data: Frame) => void) {
  const store = useUser()
  const post = () => fetch('/api/v1/ai/chat/stream', {
    method: 'POST', signal, body: JSON.stringify(body),
    headers: { Authorization: 'Bearer ' + store.accessToken, 'Content-Type': 'application/json',
      'X-Request-Id': crypto.randomUUID() }
  })
  const token = store.accessToken
  let response = await post()
  if (response.status === 401 && store.refreshToken && (await response.clone().json()).code === 40101) {
    signal.throwIfAborted()
    if (store.accessToken === token) await refresh()
    response = await post()
  }
  if (!response.ok || !response.body) throw new Error((await response.json()).message || '对话服务暂时不可用')
  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  try {
    while (true) {
      const { value, done } = await reader.read()
      buffer = (buffer + decoder.decode(value, { stream: !done })).replace(/\r\n/g, '\n')
      const frames = buffer.split('\n\n')
      buffer = frames.pop()!
      for (const frame of frames) {
        const lines = frame.split('\n')
        const name = lines.find(line => line.startsWith('event:'))?.slice(6).trim()
        if (!name) continue
        const data = JSON.parse(lines.filter(line => line.startsWith('data:')).map(line => line.slice(5)).join('\n'))
        if (name === 'error') throw new Error(data.message)
        receive(name, data)
        if (name === 'done') return
      }
      if (done) throw new Error('回答连接中断，请重试')
    }
  } finally {
    reader.releaseLock()
  }
}
