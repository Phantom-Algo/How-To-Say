<script setup>
import { ref } from 'vue'
import { login, register, liveMode } from '../services/authGateway'
import brandMark from '../assets/brand-mark.svg'

const props = defineProps({ mode: { type: String, default: 'login' } })
const emit = defineEmits(['success', 'change'])
const name = ref('')
const email = ref('')
const password = ref('')
const confirm = ref('')
const error = ref('')
const busy = ref(false)

async function submit() {
  error.value = ''
  if ((props.mode === 'login' && !email.value.trim()) || !password.value) { error.value = '请填写账号和密码'; return }
  if (props.mode === 'register') {
    if (!name.value.trim()) { error.value = '请填写昵称'; return }
    if (liveMode && (Array.from(name.value.trim()).length < 3 || !/^[A-Za-z0-9_一-鿿]+$/.test(name.value.trim()))) { error.value = '用户名需为 3–24 位汉字、字母、数字或下划线'; return }
    if (Array.from(password.value).length < 8 || Array.from(password.value).length > 72) { error.value = '密码需要 8–72 位'; return }
    if (password.value !== confirm.value) { error.value = '两次输入的密码不一致'; return }
  }
  busy.value = true
  try {
    const user = props.mode === 'register'
      ? await register({ name: name.value, email: email.value, password: password.value })
      : await login({ email: email.value, password: password.value })
    emit('success', user)
  } catch (cause) { error.value = cause.message || '操作失败，请重试' }
  finally { busy.value = false }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-visual">
      <div class="auth-brand">怎么说<span class="dot"></span></div>
      <div class="auth-art"><span class="art-orbit one"></span><span class="art-orbit two"></span><span class="art-center"><img :src="brandMark" alt=""></span><span class="art-bubble a">想吃什么？</span><span class="art-bubble b">周末去哪？</span><span class="art-bubble c">一起决定！</span></div>
      <div><span class="auth-kicker">GROUP DECISIONS, MADE HUMAN</span><h1>每个人的想法，<br>都值得被听见。</h1><p>登录后创建房间，邀请朋友扫码加入。真实偏好匿名表达，决定一起做。</p></div>
    </div>
    <div class="auth-panel"><div class="auth-box">
      <button class="auth-back" type="button" @click="emit('change','home')">← 返回探索</button>
      <div class="auth-mobile-brand">怎么说<span class="dot"></span></div>
      <div class="auth-eyebrow">{{ mode==='register'?'JOIN THE CONVERSATION':'WELCOME BACK' }}</div>
      <h2>{{ mode==='register'?'创建你的账号':'欢迎回来' }}</h2>
      <p class="auth-intro">{{ mode==='register'?'先认识一下，再和朋友一起说。':'继续你的房间，或发起一个新决定。' }}</p>
      <div class="auth-tabs" role="tablist"><button type="button" :class="{active:mode==='login'}" @click="emit('change','login')">登录</button><button type="button" :class="{active:mode==='register'}" @click="emit('change','register')">注册</button></div>
      <form @submit.prevent="submit">
        <label v-if="mode==='register'" class="auth-field">{{ liveMode?'用户名':'昵称' }}<input v-model="name" :autocomplete="liveMode?'username':'nickname'" :placeholder="liveMode?'3–24 位字母、数字、汉字或下划线':'朋友们怎么称呼你'" maxlength="24" required></label>
        <label v-if="mode==='login'||!liveMode" class="auth-field">{{ liveMode?'用户名':mode==='register'?'邮箱':'邮箱 / 用户名' }}<input v-model="email" :type="mode==='register'?'email':'text'" :autocomplete="mode==='register'?'email':'username'" :placeholder="mode==='register'?'name@example.com':liveMode?'输入用户名':'输入邮箱或 demo'" required></label>
        <label class="auth-field">密码<input v-model="password" type="password" :autocomplete="mode==='register'?'new-password':'current-password'" :placeholder="mode==='register'?'至少 8 位':'输入密码'" required></label>
        <label v-if="mode==='register'" class="auth-field">确认密码<input v-model="confirm" type="password" autocomplete="new-password" placeholder="再次输入密码" required></label>
        <div v-if="error" class="auth-error" role="alert">{{ error }}</div>
        <button class="auth-submit" type="submit" :disabled="busy">{{ busy?'请稍候…':mode==='register'?'创建账号　→':'登录并继续　→' }}</button>
      </form>
      <p class="auth-switch">{{ mode==='register'?'已经有账号？':'还没有账号？' }} <button type="button" @click="emit('change',mode==='register'?'login':'register')">{{ mode==='register'?'直接登录':'免费注册' }}</button></p>
      <p class="auth-foot">当前为本机前端演示。正式上线需要接入服务端账号与房间数据。</p>
    </div></div>
  </div>
</template>
