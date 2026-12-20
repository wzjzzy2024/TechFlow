<script setup lang="ts">
import { ref, watch } from 'vue'
import { useUser } from '../stores/user'
import { api, type Page } from '../api/http'

interface Notice {
  id: number
  title: string
  type: string
  content: string
  isRead: number
  createdAt: string
  refId: number | null
}
const store = useUser()
interface Link { id:number, title:string, status:number }
interface Study { articleId:number, title:string, actionType:string, durationSec:number }
const library = ref<{ articles:Link[], favorites:Link[], history:Study[] }>()
void api<typeof library.value>('/users/me/library').then(data => library.value = data)
const page = ref(1)
const unread = ref(false)
const result = ref<Page<Notice>>()
let sequence = 0
async function refresh() {
  const current = ++sequence
  const user = store.user?.id
  const [data, count] = await Promise.all([
    api<Page<Notice>>('/notifications?page=' + page.value + (unread.value ? '&isRead=0' : '')),
    api<{ unreadCount: number }>('/notifications/unread-count')
  ])
  if (current !== sequence || user !== store.user?.id) return
  if (!data.items.length && page.value > 1) {
    page.value--
    return
  }
  result.value = data
  store.setUnread(count.unreadCount)
}
async function mark(id?: number) {
  await api(id ? '/notifications/' + id + '/read' : '/notifications/read-all', 'PUT')
  await refresh()
}
watch([page, unread], refresh, { immediate: true })
</script>

<template>
  <details class="panel">
    <summary>{{ store.user?.nickname }} · 近期学习记录</summary>
    <p v-if="!library?.history.length">暂无记录</p>
    <p v-for="(item,i) in library?.history" :key="i">
      <RouterLink :to="'/articles/' + item.articleId">{{ item.title }}</RouterLink>
      · {{ item.actionType }} {{ item.durationSec ? item.durationSec + ' 秒' : '' }}
    </p>
  </details>
  <details class="panel" v-for="(items,label) in { 我的文章:library?.articles, 我的收藏:library?.favorites }" :key="label">
    <summary>{{ label }} · 最近 20 篇</summary>
    <p v-if="!items?.length">暂无文章</p>
    <p v-for="item in items" :key="item.id">
      <RouterLink :to="'/articles/'+item.id">{{ item.title }} {{ item.status===0?'（草稿）':'' }}</RouterLink>
    </p>
  </details>
  <div class="heading">
    <h1>站内通知</h1>
    <div>
      <button :class="{ selected: unread }" @click="page = 1; unread = !unread">只看未读</button>
      <button :disabled="!store.unreadNotifyCount" @click="mark()">全部已读</button>
      <button @click="refresh">刷新</button>
    </div>
  </div>
  <section v-if="result">
    <p v-if="!result.items.length" class="panel">{{ unread ? '没有未读通知' : '暂无通知' }}</p>
    <article v-for="item in result.items" :key="item.id" class="panel">
      <div class="meta"><b v-if="!item.isRead">未读</b>{{ new Date(item.createdAt).toLocaleString() }}</div>
      <h2>{{ item.title }}</h2>
      <p>{{ item.content }}</p>
      <RouterLink v-if="item.type === 'CAMPAIGN'" to="/campaigns">查看领取记录</RouterLink>
      <RouterLink v-else-if="item.refId" :to="'/articles/' + item.refId">查看文章</RouterLink>
      <button v-if="!item.isRead" @click="mark(item.id)">标为已读</button>
    </article>
    <button v-if="page > 1" @click="page--">上一页</button>
    <button v-if="result.hasMore" @click="page++">下一页</button>
  </section>
</template>

<style scoped>
h2, p { margin: 10px 0; }
</style>
