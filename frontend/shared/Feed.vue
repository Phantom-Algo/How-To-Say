<script setup>
import { ref, watch, nextTick, onUnmounted } from 'vue'
import { formatTime, readEvents } from './room.js'
import { api } from './api/client.js'
import Proposal from './Proposal.vue'
import Result from './Result.vue'

const props = defineProps({ room: Object, account: String })
const emit = defineEmits(['error'])
const box = ref(null)
const expanded = ref(!matchMedia('(max-width: 760px)').matches)
const events = ref([])
const unread = ref([])
const failed = ref(false)
const storageKey = 'hts.seen.' + props.account + '.' + props.room.room_id
let seen = Number(localStorage.getItem(storageKey) ?? props.room.last_event_seq)
let cursor = 0
let reading = false
const controller = new AbortController()
onUnmounted(() => controller.abort())

async function jump() {
  expanded.value = true
  await nextTick()
  const target = box.value.querySelector('[data-seq="' + unread.value[0]?.seq + '"]')
  box.value.scrollTop = target ? target.offsetTop : box.value.scrollHeight
  unread.value = []
}

async function sync() {
  if (reading || cursor >= props.room.last_event_seq) return
  reading = true
  failed.value = false
  try {
    while (cursor < props.room.last_event_seq) {
      const page = await readEvents(cursor, props.room.last_event_seq,
        after => api.listEvents(props.room.room_id, after, controller.signal))
      if (controller.signal.aborted) return
      const el = box.value
      const atBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 24
      const fresh = page.items.filter(item => item.seq > seen)
      if (!expanded.value || !atBottom || unread.value.length || fresh.some(item => item.kind === 'NOTICE')) unread.value.push(...fresh)
      events.value.push(...page.items)
      cursor = page.after
      seen = Math.max(cursor, seen)
      localStorage.setItem(storageKey, String(seen))
      await nextTick()
      if (atBottom && box.value) el.scrollTop = el.scrollHeight
    }
  } catch (error) {
    if (controller.signal.aborted) return
    failed.value = true
    emit('error', error)
  } finally { reading = false }
}
watch(() => props.room.server_now, sync, { immediate: true })
</script>

<template>
  <aside class="paper feed" :hidden="!events.length && !room.current?.config.notice && !failed">
    <div v-if="room.current?.config.notice" class="pinned"><strong>群公告</strong><p>{{ room.current.config.notice }}</p></div>
    <div v-if="events.length" class="lineup">
      <button class="link toggle" :aria-expanded="expanded" @click="expanded ? expanded = false : jump()">群动态 {{ expanded ? '⌃' : '⌄' }}</button>
      <button v-if="unread.length" class="link update" @click="jump">
        {{ unread.some(e => e.kind === 'NOTICE') ? '公告有变更 · ' : '' }}有新消息（{{ unread.length }}）
      </button>
    </div>
    <div v-show="expanded" ref="box" class="stream" tabindex="0" aria-label="公开记录">
      <div v-for="item in events" :key="item.seq" :data-seq="item.seq" class="event">
        <small>{{ formatTime(item.created_at) }}</small>
        <p>{{ item.text }}</p>
        <details v-if="item.proposal"><summary>查看提案</summary><Proposal :proposal="item.proposal" /></details>
        <Result v-if="item.tally" :tally="item.tally" />
      </div>
    </div>
    <button v-if="failed" @click="sync">重新加载动态</button>
  </aside>
</template>
