<script setup lang="ts">
import { ref, watch } from 'vue'
import SearchBar from '../components/SearchBar.vue'
import { api, type Page, type Category, type Article } from '../api/http'

const categories = ref<Category[]>([])
const hot = ref<Article[]>([])
api<Article[]>('/articles/hot?limit=10').then(data => hot.value = data)
const category = ref(0)
const page = ref(1)
const sort = ref('latest')
const result = ref<Page<Article>>()
let sequence = 0
api<Category[]>('/categories').then(data => categories.value = data)

watch([page, category, sort], async () => {
  const current = ++sequence
  const query = new URLSearchParams({ page: String(page.value), sort: sort.value })
  if (category.value) query.set('categoryId', String(category.value))
  if (sort.value === 'recommend') {
    const items = await api<Article[]>('/recommendations/articles?limit=10' + (category.value ? '&categoryId=' + category.value : ''))
    if (sequence === current) result.value = { items, total:items.length, hasMore:false }
    return
  }
  const data = await api<Page<Article>>('/articles?' + query)
  if (sequence === current) result.value = data
}, { immediate: true })
</script>

<template>
  <div class="heading">
    <h1>技术文章</h1>
    <SearchBar />
    <div class="tabs">
      <button v-for="(label, key) in { latest: '最新', hot: '热度', recommend:'推荐' }" :key="key"
        :class="{ selected: sort === key }" @click="sort = key; page = 1">{{ label }}</button>
    </div>
  </div>
  <div class="columns" :class="{ ranked: hot.length }">
    <aside class="panel">
      <button v-for="item in [{ id: 0, name: '全部文章', articleCount: categories.reduce((n,c) => n+c.articleCount,0) }, ...categories]"
        :key="item.id" :class="{ selected: category === item.id }" @click="category = item.id; page = 1">
        {{ item.name }} <small>{{ item.articleCount }}</small>
      </button>
    </aside>
    <section v-if="result">
      <p v-if="!result.items.length" class="panel">这个分类还没有文章。</p>
      <RouterLink v-for="item in result.items" :key="item.id" :to="'/articles/' + item.id" class="panel card">
        <div class="meta"><b>{{ categories.find(c => c.id === item.categoryId)?.name }}</b>{{ item.publishedAt?.slice(0,10) }}</div>
        <h2>{{ item.title }}</h2>
        <p>{{ item.summary }}</p>
        <div class="meta"><span v-for="tag in item.tags" :key="tag"># {{ tag }}</span>
          <small>{{ item.likeCount }} 赞　{{ item.commentCount }} 评论</small></div>
      </RouterLink>
      <div class="row" v-if="page > 1 || result.hasMore">
        <button :disabled="page === 1" @click="page--">上一页</button>{{ page }}
        <button :disabled="!result.hasMore" @click="page++">下一页</button>
      </div>
    </section>
    <section v-if="hot.length" class="panel rankings">
      <h2>今日热榜</h2>
      <ol>
        <li v-for="item in hot" :key="item.id">
          <RouterLink :to="'/articles/' + item.id">{{ item.title }}</RouterLink>
        </li>
      </ol>
    </section>
  </div>
</template>

<style scoped>
.rankings { padding: 18px; font-size: 14px; }
.rankings ol { padding-left: 22px; margin-bottom: 0; }
.rankings li { margin-top: 12px; }
@media (min-width: 970px) {
  .columns.ranked { grid-template-columns: 204px minmax(0,1fr) 230px; gap: 18px; }
}
@media (min-width: 721px) and (max-width: 969px) {
  .rankings { grid-column: 2; }
}
</style>
