<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
const router = useRouter()
const route = useRoute()
const q = ref(String(route.query.q || ''))
function submit() {
  if (q.value) router.push({ path: '/search', query: { q: q.value } })
}
</script>

<template>
  <form class="searchbar" @submit.prevent="submit">
    <input v-model.trim="q" type="search" placeholder="搜索标题、摘要或正文" aria-label="搜索文章" required maxlength="128">
    <button class="primary">搜索</button>
  </form>
</template>
