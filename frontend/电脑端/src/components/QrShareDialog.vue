<script setup>
import { ref, watch } from 'vue'

const props = defineProps({ open: Boolean, url: String, roomId: String, roomName: String })
const emit = defineEmits(['close', 'copy'])
const qr = ref('')
watch(() => [props.open, props.url], async () => {
  if (!props.open || !props.url) { qr.value = ''; return }
  const { default: QRCode } = await import('qrcode')
  qr.value = await QRCode.toDataURL(props.url, { width: 272, margin: 2, color: { dark: '#163344', light: '#ffffff' } })
}, { immediate: true })
function download() {
  if (!qr.value) return
  const link = document.createElement('a')
  link.href = qr.value
  link.download = `怎么说-房间-${props.roomId}.png`
  link.click()
}
</script>
<template>
  <div v-if="open" class="modal-backdrop" @click.self="emit('close')">
    <div class="share-dialog" role="dialog" aria-modal="true" aria-label="分享房间二维码">
      <button class="dialog-close" type="button" aria-label="关闭" @click="emit('close')">×</button>
      <div class="auth-eyebrow">INVITE YOUR PEOPLE</div><h2>把朋友叫进来</h2>
      <p>扫码加入「{{ roomName }}」，每个人登录后都可以匿名表达偏好。</p>
      <div class="qr-frame"><img v-if="qr" :src="qr" alt="房间邀请二维码"><span v-else>正在生成二维码…</span></div>
      <div class="share-code">房间号 <strong>#{{ roomId }}</strong></div>
      <div class="share-url" :title="url">{{ url }}</div>
      <div class="share-actions"><button class="btn dark" type="button" @click="emit('copy')">复制邀请链接</button><button class="btn ghost" type="button" @click="download">下载二维码</button></div>
    </div>
  </div>
</template>
