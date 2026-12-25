<script setup>
import { computed, ref, watch, nextTick, onUnmounted } from 'vue'
import { formatTime, phases, readEvents } from './room.js'
import { api } from './api/client.js'
import Proposal from './Proposal.vue'
import Result from './Result.vue'
import Icon from './ChatIcon.vue'

const props = defineProps({ room: Object, account: String, remaining: Number, disabled: Boolean, visible: Boolean })
const emit = defineEmits(['error', 'open', 'end-survey', 'end-vote', 'retry'])
const box = ref(null)
const events = ref([])
const unread = ref([])
const failed = ref(false)
const ready = ref(false)
const noticeChanged = ref(false)
const owner = computed(() => props.room.role === 'OWNER')
const round = computed(() => props.room.current)
const hostKinds = ['PROMPT', 'NOTICE', 'COLLECTING', 'VOTING']
const active = computed(() => events.value.findLast(item =>
  round.value && item.round_id === round.value.round_id && item.kind === round.value.phase))
const missingProposal = computed(() => round.value?.proposal && !round.value.eligible &&
  !events.value.some(item => item.round_id === round.value.round_id && item.kind === 'PUBLISHED'))
const storageKey = 'hts.seen.' + props.account + '.' + props.room.room_id
let seen = Number(localStorage.getItem(storageKey) ?? props.room.last_event_seq)
let cursor = 0
let reading = false
const controller = new AbortController()
onUnmounted(() => controller.abort())

function jump() {
  const first = box.value.querySelector('[data-seq="' + unread.value[0]?.seq + '"]')
  const last = box.value.querySelector('.event:last-of-type')
  const target = first || (last?.offsetHeight > box.value.clientHeight ? last : null)
  box.value.scrollTop = target ? target.offsetTop : box.value.scrollHeight
  unread.value = []
}

async function sync() {
  if (reading) return
  reading = true
  try {
    while (cursor < props.room.last_event_seq) {
      const page = await readEvents(cursor, props.room.last_event_seq,
        after => api.listEvents(props.room.room_id, after, controller.signal))
      if (controller.signal.aborted) return
      failed.value = false
      const el = box.value
      const atBottom = props.visible && el.scrollHeight - el.scrollTop - el.clientHeight < 36
      const fresh = page.items.filter(item => item.seq > seen)
      if (!atBottom || unread.value.length) unread.value.push(...fresh)
      else if (fresh.some(item => item.kind === 'NOTICE')) noticeChanged.value = true
      events.value.push(...page.items)
      cursor = page.after
      seen = Math.max(cursor, seen)
      localStorage.setItem(storageKey, String(seen))
      ready.value = true
      await nextTick()
      if (atBottom && !unread.value.length && box.value) jump()
    }
    ready.value = true
  } catch (error) {
    if (controller.signal.aborted) return
    failed.value = true
    emit('error', error)
  } finally { reading = false }
}
watch(noticeChanged, (changed, previous, onCleanup) => {
  if (!changed) return
  const timer = setTimeout(() => { noticeChanged.value = false }, 2500)
  onCleanup(() => clearTimeout(timer))
})
watch(() => props.room.server_now, sync, { immediate: true, flush: 'post' })
</script>

<template>
  <div class="feed">
    <div ref="box" class="stream" tabindex="0" aria-label="群聊记录">
      <div v-if="ready && !events.length && !round" class="chat-empty">
        <span class="avatar agent"><Icon name="agent" /></span>
        <strong>{{ owner ? '准备开始第一次决策' : '等待群主发起决策' }}</strong>
        <p v-if="room.member_count < 3">还差 {{ 3 - room.member_count }} 人，满 3 人即可开始</p>
        <p v-else-if="owner">直接发送要求，或点击加号发起问卷</p>
      </div>
      <article v-for="item in events" :key="item.seq" :data-seq="item.seq" class="event">
        <span v-if="hostKinds.includes(item.kind)" class="avatar host"><Icon name="owner" /></span>
        <span v-else class="avatar agent"><Icon name="agent" /></span>
        <div class="message">
          <div class="byline">
            <strong>{{ hostKinds.includes(item.kind) ? '群主' : 'Agent' }}</strong>
            <time :datetime="item.created_at">{{ formatTime(item.created_at, room.server_now) }}</time>
          </div>
          <div class="bubble">
            <template v-if="item.kind === 'COLLECTING' || item.kind === 'VOTING'">
              <div class="card-title">
                <Icon :name="item.kind === 'COLLECTING' ? 'survey' : 'vote'" />
                <strong>{{ item.kind === 'COLLECTING' ? '群主发起了问卷' : '群主发起了表决' }}</strong>
              </div>
              <p v-if="item.kind === 'COLLECTING'" class="question-goal">{{ item.text }}</p>
              <Proposal v-else-if="item === active && missingProposal" :proposal="round.proposal" />
              <p v-else-if="item === active">{{ round.proposal.title }}</p>
              <small v-if="item !== active">已结束</small>
              <template v-else>
                <small class="deadline">{{ remaining ? '剩余 ' + remaining + ' 秒' : '已截止' }}</small>
                <p v-if="!round.eligible">本轮已开始，你可从下一轮参与</p>
                <template v-if="item.kind === 'COLLECTING'">
                  <small v-if="round.submitted">已匿名提交，等待收集结束</small>
                  <button v-else-if="remaining && round.eligible" class="primary participate" :disabled="disabled" @click="emit('open', 'answer')">填写问卷</button>
                  <button v-if="owner && remaining" class="link" :disabled="disabled" @click="emit('end-survey')">提前结束收集</button>
                </template>
                <template v-else>
                  <small v-if="round.voted">已投票</small>
                  <button v-else-if="remaining && round.eligible" class="primary participate" :disabled="disabled" @click="emit('open', 'vote')">参与表决</button>
                  <button v-if="owner && remaining" class="link" :disabled="disabled" @click="emit('end-vote')">提前结束投票</button>
                </template>
              </template>
            </template>
            <Proposal v-else-if="item.proposal" :proposal="item.proposal" />
            <template v-else-if="item.tally">
              <Proposal v-if="item === active && missingProposal" :proposal="round.proposal" />
              <Result :tally="item.tally" />
            </template>
            <template v-else-if="item.kind === 'FAILED' && item === active">
              <p>{{ {TIMEOUT:'决策超时', UPSTREAM:'决策服务暂不可用', INVALID_RESULT:'提案格式异常'}[round.failure] || item.text }}</p>
              <button v-if="owner && round.can_retry" class="link" :disabled="disabled" @click="emit('retry')">重试生成</button>
            </template>
            <p v-else class="full-text">{{ item.kind === 'PROMPT' ? item.text.replace(/^群主要求：/, '') : item.text }}</p>
          </div>
        </div>
      </article>
      <section v-if="ready && round && !active && !round.eligible" class="late-member">
        <strong>第 {{ round.number }} 轮 · {{ phases[round.phase] }}</strong>
        <p v-if="['COLLECTING', 'VOTING'].includes(round.phase)">本轮已开始，你可从下一轮参与</p>
        <Proposal v-if="round.proposal" :proposal="round.proposal" />
        <Result v-if="round.tally" :tally="round.tally" />
      </section>
      <p v-if="round && round.goal !== room.goal" class="prior-goal">本轮目标 · {{ round.goal }}</p>
      <button v-if="failed" class="link" @click="failed = false; sync()">重新加载消息</button>
    </div>
    <span v-if="noticeChanged && !unread.length" class="notice-changed" role="status">公告有变更</span>
    <button v-if="unread.length" class="update" @click="jump">
      {{ unread.some(e => e.kind === 'NOTICE') ? '公告有变更 · ' : '' }}有新消息（{{ unread.length }}）↓
    </button>
  </div>
</template>
