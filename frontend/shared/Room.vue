<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { api } from './api/client.js'
import { useRoom } from './useRoom.js'
import { phases, validateRound } from './room.js'
import Composer from './Composer.vue'
import AnswerForm from './AnswerForm.vue'
import RoomInfo from './RoomInfo.vue'
import Feed from './Feed.vue'
import Icon from './ChatIcon.vue'
import './chat.css'

const props = defineProps({ id: String, account: String })
const emit = defineEmits(['back', 'expired'])
const { id } = props
const { room, round, remaining, codeSeconds, busy, error, feedback, offline, refresh, report, command } = useRoom(id, emit)
const owner = computed(() => room.value?.role === 'OWNER')
const phase = computed(() => round.value?.phase)
const canStart = computed(() => !round.value || ['PUBLISHED', 'CLOSED', 'EMPTY', 'FAILED'].includes(phase.value))
const enough = computed(() => room.value?.member_count >= 3)
const disabled = computed(() => busy.value || offline.value)
const canSend = computed(() => canStart.value && enough.value && !disabled.value)
const info = ref(false)
const popover = ref('')
const panel = ref('')
const dialog = ref(null)
const draft = ref('')
const editing = ref('')
const choice = ref('')
const voteSeconds = ref(60)
const noticeAction = computed(() => room.value?.notice ? '修改群公告' : '设置群公告')
const titles = computed(() => ({
  invite: '面对面加群', pinned: '群公告', goal: '修改群目标', notice: noticeAction.value,
  survey: '设置问卷', answer: '填写问卷', startVote: '发起表决', vote: '参与表决',
  clear: '清空 Agent 历史？',
}))
const placeholder = computed(() => {
  if (!canStart.value) return phases[phase.value] + '，暂不可发送'
  return enough.value ? '输入决策需求，发送给 Agent' : '满 3 人后可发起决策'
})

watch(() => round.value?.round_id, () => {
  draft.value = ''
  choice.value = ''
  voteSeconds.value = 60
  if (['survey', 'answer', 'vote', 'startVote'].includes(panel.value)) panel.value = ''
})
watch([phase, remaining, () => round.value?.submitted, () => round.value?.voted], () => {
  if (panel.value === 'answer' && (phase.value !== 'COLLECTING' || !remaining.value || round.value.submitted)
    || panel.value === 'vote' && (phase.value !== 'VOTING' || !remaining.value || round.value.voted)
    || panel.value === 'startVote' && phase.value !== 'PUBLISHED'
    || ['survey', 'clear'].includes(panel.value) && !canStart.value) panel.value = ''
})
watch(feedback, (value, previous, onCleanup) => {
  if (!value) return
  const timer = setTimeout(() => { feedback.value = '' }, 3500)
  onCleanup(() => clearTimeout(timer))
})
watch(codeSeconds, seconds => { if (!seconds && panel.value === 'invite') panel.value = '' })
watch(() => room.value?.notice, value => { if (!value && panel.value === 'pinned') panel.value = '' })
watch(panel, async value => {
  if (!value) return dialog.value?.close()
  await nextTick()
  dialog.value.showModal()
})

function open(name) {
  popover.value = ''
  error.value = feedback.value = ''
  if (name === 'goal' || name === 'notice') editing.value = room.value[name]
  panel.value = name
}

async function saveEdit() {
  const goal = panel.value === 'goal'
  const result = await command(s => (goal ? api.updateGoal : api.updateNotice)(id, editing.value.trim(), s),
    goal ? '群目标已更新' : '群公告已更新')
  if (result) panel.value = ''
}

async function send() {
  const text = draft.value.trim()
  if (!canSend.value || !text) return
  const fields = validateRound({ prompt: text }, true)
  if (fields.prompt) {
    error.value = fields.prompt
    return
  }
  await command(s => api.startDirect(id, round.value?.round_id ?? null, room.value.goal, text, s))
}

async function clearHistory() {
  const result = await command(s => api.clearAgentHistory(id, s), 'Agent 历史已清空')
  if (result) panel.value = ''
}

function roundAction(method, confirmation, ...args) {
  if (!confirmation || confirm(confirmation)) command(s => method(id, round.value.round_id, ...args, s))
}
</script>

<template>
  <main class="chat-shell" @keydown.esc="popover = ''">
    <div v-if="(error || feedback) && !panel" class="chat-feedback" role="status">
      <span>{{ error || feedback }}</span>
      <button v-if="offline" class="link" @click="refresh">刷新</button>
      <button v-else class="icon-btn" aria-label="关闭提示" @click="error = feedback = ''"><Icon name="close" /></button>
    </div>
    <RoomInfo v-if="info" :room="room" :command="command" :disabled="disabled" :refresh="refresh"
              @error="report" @edit="open" @feedback="feedback = $event" @back="info = false; feedback = ''" @leave="emit('back')" />
    <section v-show="!info" class="conversation">
      <header class="chat-bar">
        <button class="icon-btn" aria-label="返回首页" @click="emit('back')"><Icon name="back" /></button>
        <button v-if="room" class="chat-title" :aria-expanded="popover === 'goal'" @click="popover = 'goal'">
          <strong>{{ room.goal }}</strong><span>({{ room.member_count }})</span>
        </button>
        <div v-if="room" class="chat-tools">
          <button v-if="codeSeconds" class="icon-btn" aria-label="查看群码" @click="open('invite')"><Icon name="invite" /></button>
          <button class="icon-btn" aria-label="群信息" @click="info = true"><Icon name="more" /></button>
        </div>
        <div v-if="popover === 'goal'" class="goal-bubble full-text">{{ room.goal }}</div>
      </header>
      <button v-if="room?.notice" class="pinned" @click="open('pinned')">
        <Icon name="notice" /><strong>群公告</strong><span>{{ room.notice }}</span><Icon name="next" />
      </button>
      <Feed v-if="room" :room="room" :account="account" :remaining="remaining" :disabled="disabled"
            :visible="!info" @error="report" @open="open"
            @end-survey="roundAction(api.endCollection, '结束后，未提交的回答将作废。确定提前结束收集？')"
            @end-vote="roundAction(api.endVote, '确定提前结束投票？未投票者无法补投。')"
            @retry="roundAction(api.retryDecision)" />
      <button v-if="popover" class="chat-dismiss" aria-label="关闭菜单" @click="popover = ''"></button>
      <form v-if="owner" class="chat-input" @submit.prevent="send">
        <button type="button" class="icon-btn plus" aria-label="更多操作" :aria-expanded="popover === 'actions'"
                @click="popover = popover ? '' : 'actions'"><Icon name="plus" /></button>
        <div v-if="popover === 'actions'" class="chat-actions">
          <button v-if="canStart && enough" type="button" @click="open('survey')"><Icon name="survey" />发起问卷</button>
          <button v-if="phase === 'PUBLISHED'" type="button" @click="open('startVote')"><Icon name="vote" />发起表决</button>
          <button type="button" @click="open('notice')"><Icon name="notice" />{{ noticeAction }}</button>
          <button v-if="canStart" type="button" :disabled="disabled" @click="open('clear')"><Icon name="clear" />清空 Agent 历史</button>
        </div>
        <input v-model="draft" aria-label="群主要求（群内公开）" :disabled="!canSend" :placeholder="placeholder" autocomplete="off">
        <button type="submit" class="primary" :disabled="!canSend || !draft.trim()">发送</button>
      </form>
    </section>

    <dialog ref="dialog" class="chat-dialog" aria-labelledby="dialog-title"
            :aria-describedby="panel === 'clear' ? 'clear-description' : undefined" @cancel.prevent="!busy && (panel = '')">
      <div class="lineup">
        <h2 id="dialog-title"><Icon v-if="panel === 'clear'" name="clear" />{{ titles[panel] }}</h2>
        <button class="icon-btn" aria-label="关闭" :disabled="busy" @click="panel = ''"><Icon name="close" /></button>
      </div>
      <p v-if="panel && (error || feedback)" class="invalid" role="alert">{{ error || feedback }}</p>
      <div v-if="panel === 'invite'" class="invitation"><strong>{{ room.code }}</strong><small>群码将在 {{ codeSeconds }} 秒后失效</small></div>
      <p v-else-if="panel === 'pinned'" class="full-text">{{ room.notice }}</p>
      <template v-else-if="panel === 'clear'">
        <p id="clear-description">
          Agent 将不再参考此前的对话。群消息和个人复用答案会保留。
          <strong v-if="phase === 'FAILED' && round.can_retry">清空后，本轮将无法重试。</strong>
        </p>
        <div class="actions">
          <button :disabled="busy" @click="panel = ''">取消</button>
          <button class="confirm-clear" :disabled="disabled || !canStart" @click="clearHistory">确认清空</button>
        </div>
      </template>
      <form v-else-if="panel === 'notice' || panel === 'goal'" @submit.prevent="saveEdit">
        <textarea v-model="editing" :aria-label="panel === 'goal' ? '群目标' : '群公告'" rows="5"
                  :placeholder="panel === 'goal' ? '输入群目标' : '输入公告，留空保存可清除公告'" />
        <small :class="{ invalid: Array.from(editing.trim()).length > 500 }">{{ Array.from(editing.trim()).length }} / 500</small>
        <button class="primary" :disabled="disabled || (panel === 'goal' && !editing.trim()) || Array.from(editing.trim()).length > 500">保存</button>
      </form>
      <Composer v-else-if="panel === 'survey'" :room="room" :command="command" :busy="disabled" @close="panel = ''" />
      <form v-else-if="panel === 'startVote'" @submit.prevent="roundAction(api.startVote, '', voteSeconds)">
        <strong>{{ round.proposal.title }}</strong>
        <label>投票时长（秒）<input v-model.number="voteSeconds" type="number" min="30" max="1800" required></label>
        <button class="primary" :disabled="disabled">确认发起</button>
      </form>
      <form v-else-if="panel === 'vote'" @submit.prevent="roundAction(api.castVote, '', choice)">
        <strong>{{ round.proposal.title }}</strong>
        <p class="full-text">{{ round.proposal.action }}</p>
        <small>剩余 {{ remaining }} 秒</small>
        <div class="actions">
          <button v-for="(title, key) in { YES: '赞成', NO: '反对' }" :key="key" type="button" :aria-pressed="choice === key" @click="choice = key">{{ title }}</button>
        </div>
        <button class="primary" :disabled="disabled || !remaining || !choice">确认投票</button>
      </form>
      <AnswerForm v-if="phase === 'COLLECTING' && round.eligible && !round.submitted && remaining" v-show="panel === 'answer'"
                  :key="round.round_id" :id="id" :round="round" :busy="disabled" :command="command" @error="report" />
    </dialog>
  </main>
</template>
