<script setup>
import { ref } from 'vue'
import { api } from './api/client.js'
import { saveSession } from './api/http.js'
import logo from './logo.png'

const props = defineProps({ message: String })
const emit = defineEmits(['success'])
const registering = ref(false)
const username = ref('')
const password = ref('')
const busy = ref(false)
const error = ref(props.message)

async function submit() {
  if (busy.value) return
  const name = username.value.trim()
  if (registering.value && !/^[A-Za-z0-9_一-鿿]{3,24}$/.test(name)) {
    error.value = '用户名需为 3–24 位汉字、字母、数字或下划线'
    return
  }
  if (registering.value && (Array.from(password.value).length < 8 || Array.from(password.value).length > 72)) {
    error.value = '密码需为 8–72 个字符'
    return
  }
  busy.value = true
  try {
    const session = await (registering.value ? api.register : api.login)(name, password.value)
    saveSession(session, name)
    emit('success', { ...session, username: name })
  } catch (cause) {
    error.value = !registering.value && [401, 422].includes(cause.status) ? '用户名或密码错误' : cause.message
  } finally { busy.value = false }
}
</script>

<template>
  <main class="login live">
    <div class="login-box">
      <h1><img :src="logo" alt="">怎么说</h1>
      <form @submit.prevent="submit">
        <label>用户名<input v-model="username" autocomplete="username" required :placeholder="registering ? '3–24 位汉字、字母、数字或下划线' : ''"></label>
        <label>密码<input v-model="password" type="password" :autocomplete="registering ? 'new-password' : 'current-password'" required :placeholder="registering ? '8–72 个字符' : ''"></label>
        <small v-if="error" class="invalid" role="alert">{{ error }}</small>
        <button class="primary auth-submit" :disabled="busy">{{ registering ? '创建账号' : '登录' }}</button>
      </form>
      <button class="link" :disabled="busy" @click="registering = !registering; password = error = ''">{{ registering ? '返回登录' : '注册' }}</button>
    </div>
  </main>
</template>
