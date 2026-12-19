<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useUser } from './stores/user'
import { api } from './api/http'

const store = useUser()
const router = useRouter()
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
    <RouterLink to="/editor" class="primary">＋ 写文章</RouterLink>
    <template v-if="store.user">
      <span class="nickname">{{ store.user.nickname }}</span>
      <button @click="logout">退出</button>
    </template>
    <RouterLink v-else :to="{ path: '/login', query: { redirect: $route.path === '/login' ? '/' : $route.fullPath } }">登录</RouterLink>
  </nav></header>
  <main><RouterView :key="$route.fullPath + ':' + store.user?.id" /></main>
</template>
