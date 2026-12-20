<script setup lang="ts">
import { ref, reactive } from 'vue'
import { ElMessage } from 'element-plus'
import { api, type Page, type Category } from '../api/http'
import { useUser, type User } from '../stores/user'

const actor = useUser()
const metrics = ref<Record<string,number>>()
const labels:Record<string,string> = {users:'用户', articles:'已发布文章', todayCalls:'今日 AI 请求', dlq:'死信积压'}
const users = ref<Page<User & {status:number}>>()
const page = ref(1)
const categories = ref<(Category & {slug:string, sortOrder:number})[]>([])
const category = reactive({id:0,name:'',slug:'',sortOrder:0})
const campaign = reactive({title:'',description:'',totalQuota:20,startTime:'',endTime:''})
const busy = ref(false)
async function load(n=page.value) {
  const [summary,people,list] = await Promise.all([
    api<Record<string,number>>('/admin/metrics/overview'),
    api<typeof users.value>('/admin/users?page='+n),
    api<typeof categories.value>('/categories')
  ])
  metrics.value = summary
  users.value = people
  categories.value = list
  page.value = n
}
void load()
async function toggle(id:number,status:number) {
  await api('/admin/users/'+id+'/status','PUT',{status:1-status})
  await load()
}
function reset() { Object.assign(category,{id:0,name:'',slug:'',sortOrder:0}) }
async function save() {
  const {id,name,slug,sortOrder} = category
  await api('/admin/categories'+(id?'/'+id:''),id?'PUT':'POST',{name,slug,sortOrder})
  reset()
  await load()
}
async function create() {
  busy.value = true
  try {
    const result = await api<{id:number}>('/admin/campaigns','POST',{...campaign,
      startTime:new Date(campaign.startTime).toISOString(),endTime:new Date(campaign.endTime).toISOString()})
    ElMessage.success('已创建活动 #'+result.id)
    campaign.title = ''
  } finally { busy.value = false }
}
</script>

<template>
  <div class="heading"><h1>平台管理</h1><button @click="load()">刷新</button></div>
  <div class="metrics">
    <div class="panel" v-for="(label,key) in labels" :key="key">{{ label }}<h2>{{ metrics?.[key] ?? '—' }}</h2></div>
  </div>
  <section v-if="users" class="panel">
    <h2>用户管理</h2>
    <div class="row person" v-for="u in users.items" :key="u.id">
      <strong>{{ u.nickname }} · {{ u.username }}</strong><small>{{ u.role }}</small>
      <button :disabled="actor.user?.id===u.id" @click="toggle(u.id,u.status)">{{ u.status?'禁用':'启用' }}</button>
    </div>
    <button :disabled="page===1" @click="load(page-1)">上一页</button>
    <button :disabled="!users.hasMore" @click="load(page+1)">下一页</button>
  </section>
  <div class="forms">
    <form class="panel" @submit.prevent="save">
      <h2>分类管理</h2>
      <button type="button" v-for="c in categories" :key="c.id" @click="Object.assign(category,c)">{{ c.name }}</button>
      <label>分类名称<input required maxlength="32" v-model="category.name"></label>
      <label>英文标识<input required maxlength="32" pattern="[a-z0-9]+(-[a-z0-9]+)*" v-model="category.slug"></label>
      <label>顺序<input type="number" v-model.number="category.sortOrder"></label>
      <button class="primary">{{ category.id?'保存修改':'新增分类' }}</button>
      <button type="button" @click="reset">重置</button>
    </form>
    <form class="panel" @submit.prevent="create">
      <h2>创建限量活动</h2>
      <label>活动标题<input required maxlength="128" v-model="campaign.title"></label>
      <label>说明<textarea maxlength="512" v-model="campaign.description" /></label>
      <label>名额<input required type="number" min="1" v-model.number="campaign.totalQuota"></label>
      <label>开始时间<input required type="datetime-local" v-model="campaign.startTime"></label>
      <label>结束时间<input required type="datetime-local" v-model="campaign.endTime"></label>
      <button class="primary" :disabled="busy">创建并预热库存</button>
    </form>
  </div>
</template>

<style scoped>
.metrics,.forms { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr)); gap:16px }
.metrics h2 { color:#087666; font-size:30px }
.person { border-bottom:1px solid #dce6e6; padding:8px 0; flex-wrap:wrap }
strong { margin-right:auto }
label { display:block; margin:12px 0 }
button { margin:4px }
</style>
