<script setup lang="ts">
import { reactive, ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElSelect, ElOption, ElMessage } from 'element-plus'
import { api, type Article, type Category } from '../api/http'
import MarkdownViewer from '../components/MarkdownViewer.vue'

const route = useRoute()
const router = useRouter()
const id = route.params.id
const form = reactive({ title: '', categoryId: 0, summary: '', contentMd: '', tags: [] as string[], coverUrl: null as string | null })
const choices = ['Java','Spring Boot','Redis','Caffeine','RabbitMQ','Elasticsearch','MySQL','高并发','RAG','Agent']
const categories = ref<Category[]>([])
const ready = ref(false)
const saving = ref(false)
const key = crypto.randomUUID()

onMounted(async () => {
  categories.value = await api<Category[]>('/categories')
  form.categoryId = categories.value[0]?.id
  if (id) {
    const article = await api<Article>('/articles/' + id)
    if (!article.editable) {
      ElMessage.error('无编辑权限')
      await router.replace('/articles/' + id)
      return
    }
    const { title, categoryId, summary, contentMd, tags, coverUrl } = article
    Object.assign(form, { title, categoryId, summary, contentMd, tags, coverUrl })
  }
  ready.value = true
})

async function save(status: number) {
  if (saving.value) return
  saving.value = true
  try {
    const result = await api<{ id: number }>(id ? '/articles/' + id : '/articles', id ? 'PUT' : 'POST',
      { ...form, status }, { 'Idempotency-Key': key })
    await router.replace('/articles/' + result.id)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form v-if="ready" class="panel editor" @submit.prevent="save(1)">
    <div class="heading">
      <h1>{{ id ? '编辑文章' : '写文章' }}</h1>
      <div class="row">
        <button type="button" :disabled="saving" @click="save(0)">存草稿</button>
        <button class="primary" :disabled="saving">发布</button>
      </div>
    </div>
    <input v-model.trim="form.title" aria-label="标题" placeholder="文章标题" maxlength="128" required>
    <div class="split">
      <select v-model="form.categoryId" aria-label="分类" required>
        <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
      </select>
      <ElSelect v-model="form.tags" multiple filterable allow-create default-first-option placeholder="选择或输入标签">
        <ElOption v-for="tag in choices" :key="tag" :value="tag" :label="tag" />
      </ElSelect>
    </div>
    <input v-model="form.summary" aria-label="摘要" placeholder="用一两句话概括文章" maxlength="512">
    <div class="split">
      <label>Markdown 正文<textarea v-model="form.contentMd" required rows="20" /></label>
      <section>预览<MarkdownViewer :source="form.contentMd" /></section>
    </div>
  </form>
</template>
