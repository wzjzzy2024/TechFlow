<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useUser } from '../stores/user'
import DOMPurify from 'dompurify'
import { api, type Category, type Page } from '../api/http'
import SearchBar from '../components/SearchBar.vue'

interface Hit {
  id: number
  titleHighlight: string
  summaryHighlight: string
  tags: string[]
  categoryName: string
}
const q = String(useRoute().query.q || '')
if (q.trim() && q.length <= 128 && useUser().user) void api('/behaviors','POST',{actionType:'SEARCH',keyword:q})
const category = ref(0)
const tag = ref('')
const sort = ref('relevance')
const page = ref(1)
const categories = ref<Category[]>([])
const result = ref<Page<Hit> & { engine: string }>()
const clean = (value: string) => DOMPurify.sanitize(value, { ALLOWED_TAGS: ['em'], ALLOWED_ATTR: [] })
let latest = 0
api<Category[]>('/categories').then(data => categories.value = data)
watch([sort, category, tag], () => { page.value = 1 })
watch([page, sort, category, tag], async () => {
  if (!q) return
  const request = ++latest
  const params = new URLSearchParams({ q, page: String(page.value), sort: sort.value })
  if (category.value) params.set('categoryId', String(category.value))
  if (tag.value) params.set('tag', tag.value)
  const data = await api<Page<Hit> & { engine: string }>('/search/articles?' + params)
  if (request === latest) result.value = data
}, { immediate: true })
</script>

<template>
  <div class="heading"><h1>搜索文章</h1><SearchBar /></div>
  <div class="filters">
    <select v-model="category" aria-label="分类">
      <option :value="0">全部分类</option>
      <option v-for="item in categories" :key="item.id" :value="item.id">{{ item.name }}</option>
    </select>
    <input v-model.lazy.trim="tag" type="search" placeholder="按标签筛选，回车确认" aria-label="标签" maxlength="32">
    <select v-model="sort" aria-label="排序">
      <option value="relevance">相关度</option><option value="latest">最新</option><option value="hot">热度</option>
    </select>
  </div>
  <section v-if="result">
    <p class="meta">“{{ q }}” 的搜索结果 · {{ result.total }} 篇</p>
    <RouterLink v-for="item in result.items" :key="item.id" class="card panel" :to="'/articles/' + item.id">
      <h2 v-html="clean(item.titleHighlight)"></h2>
      <p v-html="clean(item.summaryHighlight)"></p>
      <div class="meta"><b>{{ item.categoryName }}</b><span v-for="name in item.tags" :key="name"># {{ name }}</span></div>
    </RouterLink>
    <button v-if="page > 1" @click="page--">上一页</button>
    <button v-if="result.hasMore" @click="page++">下一页</button>
  </section>
</template>

<style scoped>
.filters { display: grid; grid-template-columns: repeat(auto-fit,minmax(170px,1fr)); gap: 12px; }
p.meta { margin: 20px 0; }
</style>
