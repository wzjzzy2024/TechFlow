<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useUser } from './stores/user'
import { api } from './api/http'
import { watch } from 'vue'

const store = useUser()
const router = useRouter()
watch(() => store.user?.id, (id, _, cleanup) => {
  if (!id) return
  const refresh = async () => {
    if (document.hidden) return
    const result = await api<{ unreadCount: number }>('/notifications/unread-count')
    if (store.user?.id === id) store.setUnread(result.unreadCount)
  }
  void refresh()
  const timer = window.setInterval(refresh, 30000)
  cleanup(() => window.clearInterval(timer))
}, { immediate: true })
async function logout() {
  await api('/auth/logout', 'POST')
  store.clear()
  await router.push('/')
}
</script>

<template>
  <header><nav>
    <RouterLink to="/" class="brand"><i aria-hidden="true">↗</i>TechFlow</RouterLink>
    <RouterLink to="/campaigns">限量活动</RouterLink>
    <RouterLink to="/kb">知识库</RouterLink>
    <RouterLink to="/ai">AI 助手</RouterLink>
    <RouterLink to="/editor" class="primary">＋ 写文章</RouterLink>
    <template v-if="store.user">
      <RouterLink v-if="store.user.role === 'ADMIN'" to="/admin">管理</RouterLink>
      <RouterLink to="/profile">通知 <b v-if="store.unreadNotifyCount">{{ store.unreadNotifyCount }}</b></RouterLink>
      <button @click="logout">退出</button>
    </template>
    <RouterLink v-else :to="{ path: '/login', query: { redirect: $route.path === '/login' ? '/' : $route.fullPath } }">登录</RouterLink>
  </nav></header>
  <main><RouterView :key="$route.fullPath + ':' + store.user?.id" /></main>
</template>
