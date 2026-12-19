<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUser, type Tokens, type User } from '../stores/user'
import { api } from '../api/http'

const route = useRoute()
const router = useRouter()
const store = useUser()
const register = ref(false)
const account = ref('')
const password = ref('')
const nickname = ref('')
const email = ref('')
const busy = ref(false)

async function submit() {
  busy.value = true
  try {
    if (register.value) {
      await api('/auth/register', 'POST', { username: account.value, password: password.value,
        nickname: nickname.value, email: email.value })
      register.value = false
    }
    const result = await api<Tokens & { user: User }>('/auth/login', 'POST',
      { account: account.value, password: password.value })
    store.save(result, result.user)
    const target = String(route.query.redirect || '/')
    await router.replace(/^\/(?![\/\\])/.test(target) && router.resolve(target).matched.length ? target : '/')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form class="panel login" @submit.prevent="submit">
    <h1>{{ register ? '创建账号' : '登录 TechFlow' }}</h1>
    <label>{{ register ? '用户名' : '用户名或邮箱' }}<input v-model.trim="account" required autocomplete="username"></label>
    <template v-if="register">
      <label>邮箱<input v-model.trim="email" required type="email"></label>
      <label>昵称<input v-model.trim="nickname" required maxlength="64"></label>
    </template>
    <label>密码<input v-model="password" type="password" minlength="8" required
      :autocomplete="register ? 'new-password' : 'current-password'"></label>
    <button class="primary" :disabled="busy">{{ register ? '注册并登录' : '登录' }}</button>
    <button type="button" @click="register = !register">{{ register ? '已有账号，去登录' : '注册新账号' }}</button>
  </form>
</template>
