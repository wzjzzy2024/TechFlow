<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api } from '../api/http'
import { useUser } from '../stores/user'

interface Campaign {
  id: number
  title: string
  description: string
  remainingQuota: number
  totalQuota: number
  startTime: string
  endTime: string
  status: number
}
interface Receipt { campaignId: number, title: string, claimCode: string }

const router = useRouter()
const store = useUser()
const campaigns = ref<Campaign[]>([])
const receipts = ref<Receipt[]>([])
const pending = ref(new Set<number>())
const now = ref(Date.now())
let timer: number
let loading = false

function claimed(id: number) {
  return receipts.value.some(row => row.campaignId === id)
}

function countdown(item: Campaign) {
  if (item.status === 2 || Date.parse(item.endTime) <= now.value) return '已结束'
  const upcoming = Date.parse(item.startTime) > now.value
  const until = Date.parse(upcoming ? item.startTime : item.endTime)
  const seconds = Math.ceil((until - now.value) / 1000)
  const clock = [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
    .map(value => String(value).padStart(2, '0')).join(':')
  return (upcoming ? '距开始 ' : '距结束 ') + clock
}

async function refresh() {
  if (loading) return
  loading = true
  try {
    campaigns.value = await api<Campaign[]>('/campaigns')
    if (store.user) receipts.value = await api<Receipt[]>('/campaigns/my-claims')
    for (const id of pending.value) if (claimed(id)) pending.value.delete(id)
  } finally {
    loading = false
  }
}

async function claim(id: number) {
  if (!store.user) return router.push({ path: '/login', query: { redirect: '/campaigns' } })
  if (pending.value.has(id)) return
  pending.value.add(id)
  try {
    const result = await api<{ tip: string }>('/campaigns/' + id + '/claim', 'POST')
    ElMessage.success(result.tip)
  } catch (error) {
    pending.value.delete(id)
    throw error
  } finally {
    await refresh()
  }
}

onMounted(() => {
  void refresh()
  let ticks = 0
  timer = window.setInterval(() => {
    now.value = Date.now()
    if (!document.hidden && (pending.value.size || ++ticks % 10 === 0)) void refresh()
  }, 1000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <div class="heading"><h1>限量活动</h1><button @click="refresh">刷新余量</button></div>
  <article v-for="item in campaigns" :key="item.id" class="panel">
    <div class="meta"><b>{{ countdown(item) }}</b>剩余 {{ item.remainingQuota }} / {{ item.totalQuota }}</div>
    <h2>{{ item.title }}</h2>
    <p>{{ item.description }}</p>
    <button class="primary" :disabled="item.status !== 1 || Date.parse(item.endTime) <= now ||
      !item.remainingQuota || pending.has(item.id) || claimed(item.id)" @click="claim(item.id)">
      {{ claimed(item.id) ? '已领取' : pending.has(item.id) ? '发放中…' :
        !item.remainingQuota ? '已抢光' : store.user ? '立即领取' : '登录领取' }}
    </button>
  </article>
  <section v-if="store.user" class="panel">
    <h2>我的凭证码</h2>
    <p v-if="!receipts.length">暂无领取记录</p>
    <p v-for="row in receipts" :key="row.campaignId">{{ row.title }}<br><code>{{ row.claimCode }}</code></p>
  </section>
</template>

<style scoped>
h2 { margin: 12px 0; }
p { color: #526671; margin-bottom: 16px; }
code { color: #006254; user-select: all; }
</style>
