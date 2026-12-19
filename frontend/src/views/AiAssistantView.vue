<script setup lang="ts">
import { onUnmounted, ref, reactive, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api/http'
import { stream, type Citation, type Tool } from '../api/sse'
import MarkdownViewer from '../components/MarkdownViewer.vue'

interface Session { id: number, title: string, mode: string }
interface Message {
  role: string, content: string, citations: Citation[], toolCalls: Tool[],
  id?: number, mode?: string, tokenUsage?: number, notice?: string
}
const sessions = ref<Session[]>([])
const active = ref<Session>()
const messages = ref<Message[]>([])
const mode = ref('CHAT')
const draft = ref('')
const loading = ref(false)
const generating = ref(false)
const thread = ref<HTMLElement>()
let controller: AbortController | undefined
let version = 0

void api<Session[]>('/ai/sessions').then(rows => { sessions.value = rows })
function stop() {
  controller?.abort()
  controller = undefined
  generating.value = false
}
onUnmounted(() => { ++version; stop() })
async function scroll() {
  await nextTick()
  if (thread.value) thread.value.scrollTop = thread.value.scrollHeight
}
async function select(row?: Session) {
  stop()
  const current = ++version
  active.value = row
  messages.value = []
  draft.value = ''
  loading.value = !!row
  if (!row) return
  mode.value = row.mode
  try {
    const history = await api<Message[]>('/ai/sessions/' + row.id + '/messages')
    if (current === version) {
      messages.value = history
      await scroll()
    }
  } finally {
    if (current === version) loading.value = false
  }
}
async function send() {
  const message = draft.value.trim()
  if (!message || generating.value || loading.value) return
  const request = controller = new AbortController()
  generating.value = true
  const reply = reactive<Message>({ role:'assistant', content:'', citations:[], toolCalls:[] })
  try {
    if (!active.value) {
      const row = await api<Session>('/ai/sessions','POST',{ title:Array.from(message).slice(0,32).join(''), mode:mode.value })
      sessions.value.unshift(row)
      if (request.signal.aborted) return
      active.value = row
    }
    draft.value = ''
    messages.value.push({ role:'user', content:message, citations:[], toolCalls:[] },reply)
    void scroll()
    await stream({ sessionId:active.value.id, mode:mode.value, message },request.signal,(event,data) => {
      if (event === 'meta') {
        reply.mode = data.mode
        const user = messages.value.at(-2)
        if (user) user.id = data.messageId
      }
      if (event === 'tool_start') reply.toolCalls.push({ tool:data.tool, args:data.args, status:'running' })
      if (event === 'tool_result') {
        const call = reply.toolCalls.find(t => t.tool === data.tool && t.status === 'running')
        if (call) { call.status = 'done'; call.summary = data.summary }
      }
      if (event === 'citation') reply.citations.push(data)
      if (event === 'delta') reply.content += data.content
      if (event === 'done') { reply.id = data.messageId; reply.tokenUsage = data.tokenUsage }
      void scroll()
    })
  } catch (error) {
    reply.notice = request.signal.aborted ? '已停止生成' : (error as Error).message
    if (!request.signal.aborted) ElMessage.error(reply.notice)
  } finally {
    if (controller === request) {
      controller = undefined
      generating.value = false
    }
  }
}
</script>

<template>
  <div class="heading"><h1>AI 助手</h1><RouterLink to="/kb">管理知识库 ↗</RouterLink></div>
  <div class="assistant">
    <aside class="panel">
      <button class="primary" @click="select()">＋ 新建会话</button>
      <button v-for="row in sessions" :key="row.id" :class="{ chosen: row.id === active?.id }" @click="select(row)">
        <small>{{ row.mode }}</small><span>{{ row.title }}</span>
      </button>
    </aside>
    <section class="panel">
      <select v-model="mode" aria-label="对话模式" @change="select()">
        <option value="CHAT">技术问答</option><option value="RAG">知识库问答</option><option value="AGENT">学习规划</option>
      </select>
      <div ref="thread" class="thread">
        <p v-if="!messages.length">{{ loading ? '正在读取…' : mode === 'RAG' ? '根据可见文档回答，并列出参考片段。' : mode === 'AGENT' ? '告诉我你的学习目标和可用时间。' : '想了解哪项技术？' }}</p>
        <article v-for="(item,i) in messages" :key="i" :class="item.role">
          <strong>{{ item.role === 'user' ? '我' : 'TechFlow' }}</strong>
          <details v-for="tool in item.toolCalls" :key="tool.tool">
            <summary>{{ tool.status === 'running' && !item.notice ? '正在调用工具' : tool.summary }} · {{ tool.tool }}</summary>
            <code>{{ tool.args }}</code>
          </details>
          <MarkdownViewer :source="item.content" />
          <small v-if="item.notice">{{ item.notice }}</small>
          <template v-for="cite in item.citations" :key="cite.index">
            <RouterLink v-if="cite.sourceType === 'ARTICLE'" :to="'/articles/' + cite.id">[{{ cite.index }}] {{ cite.title }} · ID {{ cite.id }}</RouterLink>
            <button v-else @click="ElMessageBox.alert(cite.snippet,cite.title,{confirmButtonText:'确定'})">[{{ cite.index }}] {{ cite.title }}</button>
          </template>
          <small v-if="item.tokenUsage">{{ item.tokenUsage }} tokens</small>
        </article>
      </div>
      <form class="row" @submit.prevent="send">
        <textarea v-model="draft" rows="2" aria-label="问题" maxlength="8000" placeholder="输入问题，Ctrl + Enter 发送" @keydown.ctrl.enter.prevent="send" />
        <button v-if="generating" type="button" @click="stop">停止生成</button>
        <button v-else class="primary" :disabled="loading || !draft.trim()">发送</button>
      </form>
    </section>
  </div>
</template>

<style scoped>
.assistant { display:grid; grid-template-columns:240px minmax(0,1fr); gap:18px }
aside { max-height:70vh; overflow:auto }
aside button { width:100%; margin-bottom:8px; text-align:left }
aside span { overflow:hidden; white-space:nowrap; text-overflow:ellipsis }
.chosen,.user { background:#e7f5f1 }
.thread { height:52vh; overflow:auto; padding:18px 0; overflow-wrap:anywhere }
article { padding:14px; border-radius:12px }
.user { margin-left:10% }
summary { cursor:pointer; color:#11675e }
article a, article small { display:block; margin-top:8px; font-size:14px }
textarea { flex:1; min-width:0 }
@media(max-width:720px) { .assistant { grid-template-columns:100% } aside { max-height:150px } }
</style>
