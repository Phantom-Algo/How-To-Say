<script setup>
import { ref, nextTick, onUnmounted } from 'vue'

const emit = defineEmits(['found'])
const video = ref(null)
const input = ref('')
const error = ref('')
const running = ref(false)
const starting = ref(false)
const secureContext = typeof window !== 'undefined' && window.isSecureContext
const canStream = secureContext && !!navigator.mediaDevices?.getUserMedia
let controls
let reader
let requestId = 0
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
  if (!canStream || starting.value || running.value) return
  const currentRequest = ++requestId
  running.value = true
  starting.value = true
  try {
    await nextTick()
    const scanner = await getReader()
    if (currentRequest !== requestId) return
    const activeControls = await scanner.decodeFromConstraints(
      { video: { facingMode: { ideal: 'environment' } }, audio: false },
      video.value,
      (result) => { if (result && currentRequest === requestId) found(result.getText()) },
    )
    if (currentRequest !== requestId) activeControls.stop()
    else controls = activeControls
  } catch (cause) {
    if (currentRequest !== requestId) return
    stop()
    error.value = cause?.name === 'NotAllowedError' || cause?.name === 'PermissionDeniedError'
      ? '相机权限被拒绝。请在浏览器设置中允许相机，或使用拍照识别。'
      : cause?.name === 'NotFoundError' || cause?.name === 'DevicesNotFoundError'
        ? '没有找到可用的相机，请上传二维码图片或输入房间号。'
        : '相机暂时无法启动，请使用拍照识别或上传二维码图片。'
  } finally {
    if (currentRequest === requestId) starting.value = false
  }
}
function stop() { requestId++; controls?.stop(); controls = undefined; running.value = false; starting.value = false }
async function upload(event) {
  const file = event.target.files?.[0]
  if (!file) return
  const url = URL.createObjectURL(file)
  error.value = ''
  try { found((await (await getReader()).decodeFromImageUrl(url)).getText()) }
  catch { error.value = '图片中没有识别到二维码，请重试' }
  finally { URL.revokeObjectURL(url); event.target.value = '' }
}
onUnmounted(stop)
</script>
<template>
  <div class="scan-layout"><div class="scan-main card pad"><div class="scan-window" :class="{running}"><video ref="video" autoplay muted playsinline></video><div v-if="!running" class="scan-placeholder"><span>▣</span><b>扫一扫，加入朋友的房间</b><small>对准邀请二维码即可识别</small></div><div class="scan-corners"></div></div>
    <div class="scan-actions" :class="{'has-stream':canStream}"><button v-if="canStream && !running" class="btn dark" type="button" :disabled="starting" @click="start">{{ starting ? '正在开启相机…' : '实时扫码' }}</button><button v-else-if="running" class="btn ghost" type="button" @click="stop">关闭相机</button><label class="btn dark upload-btn">拍照识别<input type="file" accept="image/*" capture="environment" aria-label="拍照识别二维码" @change="upload"></label><label class="btn ghost upload-btn">上传二维码图片<input type="file" accept="image/*" aria-label="上传二维码图片" @change="upload"></label></div>
    <p v-if="!canStream" class="scan-camera-note">{{ !secureContext ? '当前是非 HTTPS 页面，实时扫码需通过 HTTPS 打开。' : '当前浏览器不支持实时扫码。' }}可拍照识别或上传图片。</p>
    <div v-if="error" class="auth-error" role="alert">{{ error }}</div>
    <div class="scan-divider">或者输入房间号 / 邀请链接</div>
    <form class="scan-form" @submit.prevent="found(input)"><input v-model="input" class="field-input" placeholder="例如 F7K2" aria-label="房间号或邀请链接"><button class="btn" type="submit">加入房间　→</button></form>
  </div><div class="scan-side card pad"><div class="auth-eyebrow">HOW TO JOIN</div><h3>三步就能一起决定</h3><div class="scan-step"><span>01</span><div><b>朋友发来二维码</b><p>打开相机扫码，或上传保存的图片。</p></div></div><div class="scan-step"><span>02</span><div><b>确认房间</b><p>看看讨论场景、时间和房间名称。</p></div></div><div class="scan-step"><span>03</span><div><b>匿名说出想法</b><p>登录后提交偏好，个人答案不会展示给朋友。</p></div></div></div></div>
</template>
