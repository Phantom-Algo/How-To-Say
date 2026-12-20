<script setup>
import { ref, onUnmounted } from 'vue'

const emit = defineEmits(['found'])
const video = ref(null)
const input = ref('')
const error = ref('')
const running = ref(false)
let controls
let reader
async function getReader() { if (!reader) { const { BrowserQRCodeReader } = await import('@zxing/browser'); reader = new BrowserQRCodeReader() } return reader }

function parse(value) {
  const raw = value.trim()
  if (/^[A-Z0-9]{4,8}$/i.test(raw)) return { room: raw.toUpperCase() }
  try {
    const url = new URL(raw)
    const room = url.searchParams.get('room')
    if (url.searchParams.get('screen') === 'join' && /^[A-Z0-9]{4,8}$/i.test(room || '')) {
      return { room: room.toUpperCase(), name: url.searchParams.get('name') || '', scene: url.searchParams.get('scene') || 'food' }
    }
  } catch {}
  return null
}
function found(raw) {
  const result = parse(raw)
  if (!result) { error.value = '未识别到有效房间，请使用邀请二维码或输入房间号'; return }
  stop()
  emit('found', result)
}
async function start() {
  error.value = ''
  if (!navigator.mediaDevices?.getUserMedia) { error.value = '当前环境无法使用相机，请上传图片或输入房间号'; return }
  try {
    controls = await (await getReader()).decodeFromConstraints({ video: { facingMode: { ideal: 'environment' } } }, video.value, (result) => { if (result) found(result.getText()) })
    running.value = true
  } catch { error.value = '相机未开启。请允许相机权限，或上传二维码图片。' }
}
function stop() { controls?.stop(); controls = undefined; running.value = false }
async function upload(event) {
  const file = event.target.files?.[0]
  if (!file) return
  const url = URL.createObjectURL(file)
  try { found((await (await getReader()).decodeFromImageUrl(url)).getText()) }
  catch { error.value = '图片中没有识别到二维码，请重试' }
  finally { URL.revokeObjectURL(url); event.target.value = '' }
}
onUnmounted(stop)
</script>
<template>
  <div class="scan-layout"><div class="scan-main card pad"><div class="scan-window" :class="{running}"><video ref="video" autoplay muted playsinline></video><div v-if="!running" class="scan-placeholder"><span>▣</span><b>扫一扫，加入朋友的房间</b><small>对准邀请二维码即可识别</small></div><div class="scan-corners"></div></div>
    <div class="scan-actions"><button v-if="!running" class="btn dark" type="button" @click="start">开启相机扫码</button><button v-else class="btn ghost" type="button" @click="stop">关闭相机</button><label class="btn ghost upload-btn">上传二维码图片<input type="file" accept="image/*" @change="upload"></label></div>
    <div v-if="error" class="auth-error" role="alert">{{ error }}</div>
    <div class="scan-divider">或者输入房间号 / 邀请链接</div>
    <form class="scan-form" @submit.prevent="found(input)"><input v-model="input" class="field-input" placeholder="例如 F7K2" aria-label="房间号或邀请链接"><button class="btn" type="submit">加入房间　→</button></form>
  </div><div class="scan-side card pad"><div class="auth-eyebrow">HOW TO JOIN</div><h3>三步就能一起决定</h3><div class="scan-step"><span>01</span><div><b>朋友发来二维码</b><p>打开相机扫码，或上传保存的图片。</p></div></div><div class="scan-step"><span>02</span><div><b>确认房间</b><p>看看讨论场景、时间和房间名称。</p></div></div><div class="scan-step"><span>03</span><div><b>匿名说出想法</b><p>登录后提交偏好，个人答案不会展示给朋友。</p></div></div></div></div>
</template>
