<script setup lang="ts">
import { ref, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, type Page } from '../api/http'
import { useUser } from '../stores/user'

const user = useUser()

interface Doc {
  documentId: number, fileName: string, scope: string, parseStatus: string,
  chunkCount: number, errorMsg: string, deletable: boolean
}
const docs = ref<Doc[]>([])
const page = ref(1)
const more = ref(false)
const busy = ref(false)
const scope = ref('PRIVATE')
const input = ref<HTMLInputElement>()
const status: Record<string,string> = { PENDING:'等待解析', INDEXING:'建立索引中', READY:'可检索', FAILED:'解析失败' }
let timer = 0
let version = 0
async function load(number: number) {
  const current = ++version
  clearTimeout(timer)
  const result = await api<Page<Doc>>('/kb/documents?page=' + number)
  if (version !== current) return
  if (!result.items.length && number > 1) return void load(number - 1)
  page.value = number
  docs.value = result.items
  more.value = result.hasMore
  if (docs.value.some(d => ['PENDING','INDEXING'].includes(d.parseStatus)))
    timer = window.setTimeout(() => load(number), 1800)
}
void load(1)
onUnmounted(() => { version++; clearTimeout(timer) })

async function upload(file?: File) {
  if (!file || busy.value) return
  if (input.value) input.value.value = ''
  if (!/\.(pdf|md|txt)$/i.test(file.name) || !file.size || file.size > 20*1024*1024)
    return ElMessage.warning('请选择 20 MB 以内的非空 PDF、MD 或 TXT 文件')
  busy.value = true
  try {
    const form = new FormData()
    form.append('scope', scope.value)
    form.append('file', file)
    await api('/kb/documents', 'POST', form)
    await load(1)
  } finally { busy.value = false }
}
async function remove(doc: Doc) {
  if (!await ElMessageBox.confirm('确定删除“' + doc.fileName + '”及索引？', '删除文档').catch(() => false)) return
  await api('/kb/documents/' + doc.documentId, 'DELETE')
  await load(page.value)
}
</script>

<template>
  <div class="heading"><h1>知识库</h1><RouterLink to="/ai">前往 AI 助手 ↗</RouterLink></div>
  <section class="panel">
    <label>上传可见范围
      <select v-model="scope" :disabled="busy"><option value="PRIVATE">仅自己</option><option v-if="user.user?.role === 'ADMIN'" value="PUBLIC">所有用户</option></select>
    </label>
    <input ref="input" hidden type="file" accept=".pdf,.md,.txt" @change="upload(input?.files?.[0])">
    <button class="drop" :disabled="busy" @dragover.prevent @drop.prevent="upload($event.dataTransfer?.files[0])" @click="input?.click()">
      {{ busy ? '上传中…' : '拖入或点击上传文档' }}<br><small>PDF、MD 或 TXT · 最大 20 MB</small>
    </button>
    <p v-if="!docs.length">暂无可见文档。上传后，索引完成的资料可用于知识库问答。</p>
    <div v-for="doc in docs" :key="doc.documentId" class="row file">
      <strong>{{ doc.fileName }}</strong><small>{{ doc.scope === 'PRIVATE' ? '私有' : '公开' }}</small>
      <span>{{ status[doc.parseStatus] }} {{ doc.errorMsg }} {{ doc.chunkCount ? doc.chunkCount + ' 个片段' : '' }}</span>
      <button v-if="doc.deletable && ['FAILED','READY'].includes(doc.parseStatus)" @click="remove(doc)">删除</button>
    </div>
    <div v-if="page > 1 || more" class="row">
      <button :disabled="page === 1" @click="load(page-1)">上一页</button>{{ page }}
      <button :disabled="!more" @click="load(page+1)">下一页</button>
    </div>
  </section>
</template>
<style scoped>
input[hidden] { display:none }
.drop { display:block; width:100%; border:2px dashed #93c6bf; padding:32px; margin:20px 0; color:#11675e; background:#f4fbf9 }
.file { border-top:1px solid #e2ebeb; padding:16px 0; flex-wrap:wrap }
strong { margin-right:auto; overflow-wrap:anywhere }
</style>
