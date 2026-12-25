<script setup>
import { ref } from 'vue'
import AuthView from './AuthView.vue'
import { getSession, clearSession } from './api/http.js'
import logo from './logo.png'
import Directory from './Directory.vue'
import Room from './Room.vue'
import './live.css'

const icon = document.createElement('link')
icon.rel = 'icon'
icon.href = logo
document.head.append(icon)

const user = ref(getSession())
const message = ref('')
const roomId = ref('')
const memoryKey = () => 'hts.room.' + user.value.user_id

function signedIn(account) {
  user.value = account
  message.value = ''
  roomId.value = sessionStorage.getItem(memoryKey()) || ''
}
if (user.value) signedIn(user.value)

function navigate(id = '', feedback = '') {
  roomId.value = id
  if (id) sessionStorage.setItem(memoryKey(), id)
  else sessionStorage.removeItem(memoryKey())
  message.value = feedback
  window.scrollTo(0, 0)
}

function signOut(expired) {
  if (!expired) navigate()
  clearSession()
  user.value = null
  message.value = expired ? '登录已过期，请重新登录' : ''
}
</script>

<template>
  <AuthView v-if="!user" :message="message" @success="signedIn" />
  <Room v-else-if="roomId" :key="roomId" :id="roomId" :account="user.user_id" @back="navigate('', $event)" @expired="signOut(true)" />
  <div v-else class="live home">
    <header class="mast">
      <button class="wordmark" @click="navigate()"><img :src="logo" alt="">怎么说</button>
      <span :title="user.username">{{ user.username }}</span>
      <button class="link" @click="signOut(false)">退出登录</button>
    </header>
    <Directory :message="message" @enter="navigate" @expired="signOut(true)" />
  </div>
</template>
