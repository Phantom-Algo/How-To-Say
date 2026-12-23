<script setup>
import { onUnmounted, ref } from 'vue'
import { api } from './api/client.js'

const props = defineProps({ id: String, round: Object, busy: Boolean, command: Function })
const emit = defineEmits(['error'])
const { sections } = props.round.config
const drafts = ref(new Map(sections.map(s => [s.key, ''])))
const previous = ref(new Map())
const loadingFailed = ref(false)
const controller = new AbortController()
onUnmounted(() => controller.abort())

async function loadPrevious() {
  loadingFailed.value = false
  try {
    const result = await api.previousAnswer(props.id, props.round.round_id, controller.signal)
    if (result.source_round_id) previous.value = new Map(result.entries.map(e => [e.key, e.text]))
  } catch (error) {
    if (controller.signal.aborted) return
    loadingFailed.value = true
    emit('error', error)
  }
}
loadPrevious()

function reuse(key) {
  const text = previous.value.get(key)
  if (drafts.value.get(key) && !confirm(text ? '用上一轮答案替换当前内容吗？' : '上一轮未填写这道题，确定清空当前内容吗？')) return
  drafts.value.set(key, text)
}

function submit() {
  const entries = sections.map(({ key }) => {
    const text = drafts.value.get(key)
    return { key, text: text.trim() ? text : '' }
  })
  props.command(signal => api.submitAnswer(props.id, props.round.round_id, entries, signal))
}
</script>

<template>
  <form @submit.prevent="submit">
    <p class="privacy">其他成员看不到你的原文。移除账号信息后，脱敏问卷会发送给外部 AI，保留在本群决策历史中，后续决策可能再次发送。群主清空历史或解散群后系统会清理，退群不会撤回匿名回答。请勿填写姓名、电话或住址，小组内独特描述仍可能透露身份。</p>
    <button v-if="loadingFailed" type="button" @click="loadPrevious">重读上一轮答案</button>
    <div v-for="{ key, title } in sections" :key="key">
      <label>{{ title }}
        <textarea :value="drafts.get(key)" @input="drafts.set(key, $event.target.value)" placeholder="选填，最多 300 字" />
      </label>
      <small v-if="Array.from(drafts.get(key)).length > 300" class="invalid">请删减 {{ Array.from(drafts.get(key)).length - 300 }} 字</small>
      <div v-if="previous.has(key)" class="actions">
        <button type="button" class="link" @click="reuse(key)">使用上一轮答案</button>
        <small v-if="!previous.get(key)">上一轮未填写</small>
      </div>
    </div>
    <button class="primary" :disabled="busy || sections.some(s => Array.from(drafts.get(s.key)).length > 300)">匿名提交</button>
  </form>
</template>
