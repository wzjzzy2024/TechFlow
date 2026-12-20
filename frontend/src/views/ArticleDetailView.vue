<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useUser } from '../stores/user'
import { api, type Article, type Page } from '../api/http'
import MarkdownViewer from '../components/MarkdownViewer.vue'

interface Comment {
  id: number
  userId: number
  nickname: string
  content: string
  parentId: number
  replies: Comment[]
}
const route = useRoute()
const router = useRouter()
const store = useUser()
const path = '/articles/' + route.params.id
const article = ref<Article>()
const comments = ref<Page<Comment>>()
const page = ref(1)
const reply = ref<Comment>()
const content = ref('')
const busy = ref(false)
const login = { path: '/login', query: { redirect: route.fullPath } }

async function loadComments(next: number) {
  comments.value = await api<Page<Comment>>(path + '/comments?page=' + next)
  page.value = next
}
async function load() {
  article.value = await api<Article>(path)
  if (article.value.status === 1) await loadComments(1)
}
let timer = 0
let disposed = false
const report = (actionType:string, durationSec = 0) =>
  api('/behaviors','POST',{ articleId:article.value?.id, actionType, durationSec })
onMounted(async () => {
  await load()
  if (disposed || !store.user || article.value?.status !== 1) return
  let seconds = 0
  timer = window.setInterval(() => {
    if (document.hidden) return
    seconds++
    if (seconds >= 15) {
      clearInterval(timer)
      void report('VIEW')
      void report('STUDY',seconds)
    }
  },1000)
})
onUnmounted(() => { disposed = true; clearInterval(timer) })

async function react(kind: 'like' | 'favorite') {
  if (!store.user) return router.push(login)
  const item = article.value!
  const liked = kind === 'like'
  const active = liked ? item.liked : item.favorited
  busy.value = true
  try {
    const result = await api<{ active: boolean, count: number }>(path + '/' + kind, active ? 'DELETE' : 'POST')
    item[liked ? 'liked' : 'favorited'] = result.active
    if (result.active) void report(kind.toUpperCase())
    item[liked ? 'likeCount' : 'favoriteCount'] = result.count
  } finally {
    busy.value = false
  }
}

async function post() {
  busy.value = true
  try {
    await api(path + '/comments', 'POST', {
      content: content.value, parentId: reply.value?.parentId || reply.value?.id || 0,
      replyToUserId: reply.value?.userId
    })
    reply.value = undefined
    content.value = ''
    void report('COMMENT')
    await load()
  } finally {
    busy.value = false
  }
}

async function remove(comment?: Comment) {
  if (!window.confirm(comment ? '删除这条评论及其回复？' : '确认删除文章？')) return
  await api(comment ? '/comments/' + comment.id : path, 'DELETE')
  if (comment) {
    reply.value = undefined
    await load()
  } else await router.replace('/')
}
</script>

<template>
  <div v-if="article" class="detail">
    <article class="panel">
      <div class="row">
        <RouterLink to="/">← 文章列表</RouterLink>
        <b v-if="article.status !== 1">{{ article.status ? '已下架' : '草稿' }}</b>
        <template v-if="article.editable">
          <RouterLink :to="'/editor/' + article.id">编辑</RouterLink>
          <button @click="remove()">删除</button>
        </template>
      </div>
      <h1>{{ article.title }}</h1>
      <div class="meta">{{ article.publishedAt?.slice(0,10) }}<span v-for="tag in article.tags" :key="tag"># {{ tag }}</span></div>
      <MarkdownViewer :source="article.contentMd" />
      <div v-if="article.status === 1" class="row">
        <button :disabled="busy" :class="{ selected: article.liked }" @click="react('like')">
          {{ article.liked ? '已赞' : '点赞' }} {{ article.likeCount }}
        </button>
        <button :disabled="busy" :class="{ selected: article.favorited }" @click="react('favorite')">
          {{ article.favorited ? '已收藏' : '收藏' }} {{ article.favoriteCount }}
        </button>
      </div>
    </article>
    <section v-if="comments" class="panel">
      <h2>评论 {{ article.commentCount }}</h2>
      <form v-if="store.user" @submit.prevent="post">
        <button v-if="reply" type="button" @click="reply = undefined">回复 {{ reply.nickname }} ×</button>
        <textarea v-model.trim="content" aria-label="评论" placeholder="分享你的看法" required maxlength="1024" />
        <button class="primary" :disabled="busy">发表评论</button>
      </form>
      <RouterLink v-else :to="login">登录后参与讨论</RouterLink>
      <div v-for="root in comments.items" :key="root.id" class="thread">
        <div v-for="item in [root, ...root.replies]" :key="item.id" :class="{ child: item.parentId }">
          <strong>{{ item.nickname }}</strong>
          <button v-if="store.user" @click="reply = item">回复</button>
          <button v-if="store.user?.id === item.userId || store.user?.role === 'ADMIN'" @click="remove(item)">删除</button>
          <p>{{ item.content }}</p>
        </div>
      </div>
      <button v-if="page > 1" @click="loadComments(page - 1)">上一页</button>
      <button v-if="comments.hasMore" @click="loadComments(page + 1)">下一页</button>
    </section>
  </div>
</template>
