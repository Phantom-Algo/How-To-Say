import { computed, onUnmounted, ref, shallowRef, watch } from 'vue'
import { api } from './api/client.js'
import { mergeRoom, secondsLeft } from './room.js'

export function useRoom(id, emit) {
  const room = shallowRef(null)
  const round = computed(() => room.value?.current)
  const busy = ref(false)
  const error = ref('')
  const feedback = ref('')
  const offline = ref(false)
  const controller = new AbortController()
  const { signal } = controller
  let received = 0
  const elapsed = ref(0)
  const remaining = computed(() => round.value?.deadline_at
    ? secondsLeft(round.value.deadline_at, room.value.server_now, elapsed.value) : 0)
  const codeSeconds = computed(() => room.value?.code &&
    secondsLeft(room.value.code_expires_at, room.value.server_now, elapsed.value))

  function accept(snapshot) {
    const merged = mergeRoom(room.value, snapshot)
    if (merged.server_now !== room.value?.server_now) {
      received = performance.now()
      elapsed.value = 0
    }
    const before = round.value
    if (before?.phase === 'COLLECTING' && before.eligible && !before.submitted &&
        merged.current?.phase !== 'COLLECTING' && !merged.current?.submitted)
      feedback.value = '收集已结束，本次回答未提交'
    room.value = merged
    if (offline.value) error.value = ''
    offline.value = false
  }

  let retryAt = 0
  function report(cause) {
    if (signal.aborted) return
    if (cause.status === 401) return emit('expired')
    if ([404, 410].includes(cause.status) || cause.code === 'FORBIDDEN') return emit('back', cause.message)
    if (cause.status === 429) {
      retryAt = performance.now() + 10000
      offline.value = true
    }
    error.value = cause.message
  }

  let reading
  function refresh() {
    if (reading || signal.aborted || performance.now() < retryAt) return reading
    reading = api.getRoom(id, signal).then(accept).catch(cause => {
      offline.value = true
      report(cause)
    }).finally(() => { reading = null })
    return reading
  }

  async function command(action, success = '', onFieldError) {
    if (busy.value || offline.value || performance.now() < retryAt) return
    busy.value = true
    error.value = feedback.value = ''
    try {
      const result = await action(signal)
      if (signal.aborted) return
      if (result.server_now) accept(result)
      if (success) feedback.value = success
      return result
    } catch (cause) {
      if (cause.field && onFieldError) onFieldError(cause.field, cause.message)
      else if (cause.status === 0) error.value = '正在确认操作结果…'
      else report(cause)
      if (cause.status === 409 || cause.status === 0 || cause.status >= 500) {
        // 等待写入前已在途的轮询，再独立读取写入后的回执。
        await reading
        await refresh()
        if (!offline.value && cause.status === 0) {
          error.value = ''
          feedback.value = '已刷新群状态，请核对操作结果'
        }
      }
    } finally { busy.value = false }
  }

  function foreground() {
    if (!document.hidden) refresh()
  }
  const polling = setInterval(foreground, 2000)
  const ticking = setInterval(() => { elapsed.value = performance.now() - received }, 250)
  document.addEventListener('visibilitychange', foreground)
  window.addEventListener('online', foreground)
  watch(remaining, (now, before) => { if (!now && before && round.value?.deadline_at) foreground() })
  onUnmounted(() => {
    controller.abort()
    clearInterval(ticking)
    clearInterval(polling)
    document.removeEventListener('visibilitychange', foreground)
    window.removeEventListener('online', foreground)
  })
  refresh()
  return { room, round, remaining, codeSeconds, busy, error, feedback, offline, refresh, report, command, signal }
}
