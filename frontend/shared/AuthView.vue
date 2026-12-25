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
const passwordVisible = ref(false)
const agreed = ref(false)
const consentMissing = ref(false)
const consent = ref(null)
const terms = ref(null)
const documentTitle = ref('')
const busy = ref(false)
const error = ref(props.message)

function switchMode() {
  registering.value = !registering.value
  password.value = ''
  error.value = ''
  passwordVisible.value = false
  consentMissing.value = false
}

function readTerms(title) {
  documentTitle.value = title
  terms.value.showModal()
}

async function submit() {
  if (busy.value) return
  consentMissing.value = false
  const name = username.value.trim()
  if (registering.value && !/^[A-Za-z0-9_一-鿿]{3,24}$/.test(name)) {
    error.value = '用户名需为 3–24 位汉字、字母、数字或下划线'
    return
  }
  if (registering.value && (Array.from(password.value).length < 8 || Array.from(password.value).length > 72)) {
    error.value = '密码需为 8–72 个字符'
    return
  }
  error.value = ''
  if (!agreed.value) {
    consentMissing.value = true
    consent.value.focus()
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
  <main class="login">
    <header class="brand">
      <div class="brand-mark" aria-hidden="true">
        <svg viewBox="0 0 260 100" fill="none">
          <g transform="translate(22 48) rotate(-12 19 15)">
            <path d="M9 0h20q9 0 9 9v9q0 9-9 9h-7l-8 6v-6H9q-9 0-9-9V9q0-9 9-9Z" fill="#c9ede0"/>
            <path d="M11 14h.1m7.9 0h.1m7.9 0h.1" stroke="#64b89c" stroke-linecap="round" stroke-width="4"/>
          </g>
          <g transform="translate(202 16) rotate(12 17 13)">
            <path d="M8 0h18q8 0 8 8v8q0 8-8 8v6l-8-6H8q-8 0-8-8V8q0-8 8-8Z" fill="#d6f2e7" stroke="#93d6bd" stroke-width="1.5"/>
            <path d="M9 9h16M9 15h10" stroke="#80cbb0" stroke-linecap="round" stroke-width="2.5"/>
          </g>
          <path d="M61 12q1 8 8 8-7 1-8 8-1-7-8-8 7 0 8-8Zm138 58q1 7 7 7-6 1-7 7-1-6-7-7 6 0 7-7Z" fill="#76c9aa"/>
          <circle cx="15" cy="29" r="3" fill="#b7e6d4"/>
          <circle cx="242" cy="61" r="3.5" fill="#b7e6d4"/>
        </svg>
        <img :src="logo" alt="">
      </div>
      <h1>怎么说</h1>
      <p>让每一个说不出口的想法都得到重视<br>让低效的群体决策不再发生</p>
    </header>

    <form @submit.prevent="submit" aria-labelledby="auth-title">
      <h2 id="auth-title">{{ registering ? '注册' : '登录' }}</h2>
      <div class="field">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="12" cy="7.5" r="4"/>
          <path d="M4.5 21v-1.5a6 6 0 0 1 6-6h3a6 6 0 0 1 6 6V21"/>
        </svg>
        <input v-model="username" aria-label="用户名" name="username" autocomplete="username"
               autocapitalize="none" spellcheck="false" required
               :placeholder="registering ? '设置用户名（3–24 个字符）' : '请输入用户名'">
      </div>
      <div class="field">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <rect x="4" y="10" width="16" height="11" rx="3"/>
          <path d="M7.5 10V7a4.5 4.5 0 0 1 9 0v3M12 14.5v2"/>
        </svg>
        <input v-model="password" aria-label="密码" name="password" :type="passwordVisible ? 'text' : 'password'"
               :autocomplete="registering ? 'new-password' : 'current-password'" required
               :placeholder="registering ? '设置密码（8–72 个字符）' : '请输入密码'">
        <button type="button" class="reveal" :aria-label="passwordVisible ? '隐藏密码' : '显示密码'"
                @click="passwordVisible = !passwordVisible">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z"/>
            <circle cx="12" cy="12" r="3"/>
            <path v-if="!passwordVisible" d="m3 3 18 18" stroke="white" stroke-width="4"/>
            <path v-if="!passwordVisible" d="m3 3 18 18"/>
          </svg>
        </button>
      </div>
      <small v-if="error" class="invalid" role="alert">{{ error }}</small>
      <button class="primary auth-submit" :disabled="busy">
        {{ registering ? (busy ? '注册中…' : '注册') : (busy ? '登录中…' : '登录') }}
      </button>
      <p class="switch">
        {{ registering ? '已有账号？' : '没有账号？' }}
        <button type="button" class="link" :disabled="busy" @click="switchMode">{{ registering ? '立即登录' : '立即注册' }}</button>
      </p>

      <div class="consent">
        <label>
          <input ref="consent" v-model="agreed" type="checkbox" aria-label="阅读并同意隐私政策和用户协议"
                 :aria-invalid="consentMissing" @change="consentMissing = false">
          阅读并同意
        </label>
        <button type="button" class="link" @click="readTerms('隐私政策')">《隐私政策》</button>
        和
        <button type="button" class="link" @click="readTerms('用户协议')">《用户协议》</button>
      </div>
      <small v-if="consentMissing" class="invalid" role="alert">请先阅读并同意隐私政策和用户协议</small>
    </form>

    <dialog ref="terms" aria-labelledby="terms-title">
      <h2 id="terms-title">{{ documentTitle }}（试用版）</h2>
      <template v-if="documentTitle === '隐私政策'">
        <p>用户名和密码用于注册和登录。登录后，当前浏览器标签页会保存会话凭据，退出登录时清除。</p>
        <p>申请入群时，群主可以看到你的用户名。其他成员看不到你的问卷原文和个人票向。</p>
        <p>脱敏后的问卷可能发送给外部 AI，并保留在群决策历史中供后续使用。退群不会撤回匿名回答。请避免填写能识别个人身份的信息。</p>
      </template>
      <template v-else>
        <p>「怎么说」供小组收集意见、生成提案和投票。请妥善保管账号，在共用设备上使用后及时退出登录。</p>
        <p>请尊重其他成员的意愿，不公开他人的隐私，不尝试识别匿名回答者。</p>
        <p>AI 生成的提案仅供讨论。作出决定前，请和成员核实时间、地点、费用等重要信息。</p>
      </template>
      <button class="primary" @click="terms.close()">关闭</button>
    </dialog>
  </main>
</template>

<style scoped>
.login {
  max-width: none;
  min-height: 100svh;
  padding: max(24px, env(safe-area-inset-top)) clamp(20px, 7vw, 36px) max(18px, env(safe-area-inset-bottom));
  display: grid;
  grid-template-columns: minmax(0, 380px);
  place-content: center;
  overflow-wrap: anywhere;
  row-gap: clamp(28px, 6svh, 60px);
  color: #162b25;
  background: radial-gradient(ellipse 520px 380px at 50% 0, #dbf6eb, transparent),
              linear-gradient(#f2fbf7, white 44%);
}
.brand { text-align: center; }
.brand-mark {
  display: grid;
  place-items: center;
  height: clamp(72px, 12svh, 100px);
  position: relative;
}
.brand-mark svg { position: absolute; height: 100%; max-width: 100%; }
.brand-mark img { position: absolute; height: 100%; filter: brightness(1.03); mix-blend-mode: multiply; }
.brand h1 { margin: 10px 0 8px; font-size: 32px; letter-spacing: .04em; }
.brand p { font-size: 14px; line-height: 1.7; color: #607871; letter-spacing: .03em; }
form { gap: 16px; }
h2 { font-size: 24px; margin-bottom: 4px; }
.field { display: flex; align-items: center; position: relative; color: #788782; }
.field svg {
  width: 21px;
  height: 21px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
}
.field > svg { position: absolute; left: 16px; pointer-events: none; }
.field input {
  color: var(--ink);
  background: #f7f9f8;
  border-color: #e2e9e6;
  border-radius: 14px;
  padding: 0 14px 0 48px;
  height: 56px;
}
.field input[name=password] { padding-right: 48px; }
.field input::placeholder { color: #64746e; }
.field:focus-within { color: var(--green); }
.field input:focus {
  background: white;
  border-color: var(--green);
  outline: none;
  box-shadow: 0 0 0 3px #08795716;
}
.reveal {
  display: grid;
  place-items: center;
  position: absolute;
  right: 3px;
  padding: 0;
  width: 46px;
  height: 46px;
  color: #788782;
  border: none;
  background: transparent;
}
.reveal:hover:enabled { background: transparent; color: var(--green); }
.primary {
  width: 100%;
  min-height: 54px;
  border-radius: 14px;
  font-size: 17px;
  font-weight: 600;
}
.auth-submit { margin-top: 8px; box-shadow: 0 6px 14px #0879571f; }
.switch, .consent {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  font-size: 14px;
  color: #62716c;
}
.switch { margin-top: -6px; }
button.link {
  min-height: 44px;
  background: transparent;
  color: var(--green);
  font-size: inherit;
  font-weight: 600;
}
.consent { margin-top: clamp(4px, 4svh, 40px); font-size: 13px; }
.consent button.link { font-weight: 500; }
.consent label {
  display: flex;
  align-items: center;
  min-height: 44px;
  font-weight: 400;
  cursor: pointer;
}
.consent input {
  appearance: none;
  width: 18px;
  height: 18px;
  margin: 0 2px 0 0;
  padding: 0;
  border: 1.5px solid #97a8a1;
  border-radius: 50%;
  cursor: pointer;
}
.consent input:checked { background: var(--green); border-color: var(--green); }
.consent input:checked::after {
  content: '';
  display: block;
  width: 4px;
  height: 8px;
  border: solid white;
  border-width: 0 2px 2px 0;
  transform: translate(5px, 2px) rotate(45deg);
}
.consent input[aria-invalid=true] { border-color: #b13027; }
.consent + .invalid { text-align: center; margin-top: -14px; }
dialog {
  width: min(90%, 380px);
  max-height: 85svh;
  padding: 24px;
  border: none;
  border-radius: 20px;
  color: inherit;
}
dialog::backdrop { background: #0e292366; }
dialog h2 { font-size: 20px; }
dialog p { margin: 14px 0; line-height: 1.75; }
dialog button.primary { min-height: 46px; margin-top: 8px; }
@media (max-height: 700px) {
  .login { row-gap: 22px; padding-block: max(14px, env(safe-area-inset-top)) max(12px, env(safe-area-inset-bottom)); }
  .brand h1 { margin: 4px 0; font-size: 28px; }
  form { gap: 12px; }
  .field input, .auth-submit { height: 50px; min-height: 50px; }
  .consent { margin-top: 0; }
}
@media (max-width: 355px) {
  .login { padding-inline: 16px; }
  .consent { font-size: 12px; }
  .field input::placeholder { font-size: 14px; }
}
</style>
