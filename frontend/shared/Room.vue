<script setup>
import { computed, ref, watch } from 'vue'
import { api } from './api/client.js'
import { formatTime, phases } from './room.js'
import { useRoom } from './useRoom.js'
import Composer from './Composer.vue'
import AnswerForm from './AnswerForm.vue'
import Proposal from './Proposal.vue'
import Result from './Result.vue'
import Feed from './Feed.vue'

const props = defineProps({ id: String, account: String })
const emit = defineEmits(['back', 'expired'])
const { id } = props
const { room, round, remaining, codeSeconds, busy, error, feedback, offline, refresh, report, command, signal } = useRoom(id, emit)
const owner = computed(() => room.value?.role === 'OWNER')
const phase = computed(() => round.value?.phase)
const canStart = computed(() => owner.value && (!round.value || ['PUBLISHED', 'CLOSED', 'EMPTY', 'FAILED'].includes(phase.value)))
const disabled = computed(() => busy.value || offline.value)
const choice = ref('')
const manage = ref(false)
const requests = ref([])
const newGoal = ref('')
const editor = ref('')
const voteSeconds = ref(60)
watch(() => round.value?.round_id, () => { editor.value = ''; voteSeconds.value = 60; choice.value = '' })
watch(canStart, allowed => { if (!allowed) editor.value = '' })

async function copyId() {
  try {
    await navigator.clipboard.writeText(id)
    feedback.value = '群 ID 已复制'
  } catch { prompt('请复制群 ID', id) }
}
async function listRequests() {
  try { requests.value = (await api.listRequests(id, signal)).items }
  catch (cause) { report(cause) }
}
function toggleManage() {
  manage.value = !manage.value
  if (manage.value) {
    newGoal.value = room.value.goal
    listRequests()
  }
}
async function review(requestId, action) {
  await command(s => api.reviewRequest(id, requestId, action, s))
  await Promise.all([refresh(), listRequests()])
}
async function leave() {
  if (!confirm(owner.value ? '解散群后所有成员将失去访问权，当前任务会取消。确定解散？' : '退出群将删除本人复用副本，再加入也无法参加本轮。确定退出？')) return
  if (await command(s => api.leaveRoom(id, s))) emit('back')
}
function clearHistory() {
  if (confirm('确定清空 Agent 历史？后续决策从空上下文开始，失败轮将放弃重试。保留群目标、成员、公告、公开记录、提案、投票、本人复用答案和统计。'))
    command(s => api.clearAgentHistory(id, s), 'Agent 历史已清空')
}
function roundAction(method, confirmation, ...args) {
  if (!confirmation || confirm(confirmation))
    command(s => method(id, round.value.round_id, ...args, s))
}
</script>

<template>
  <main>
    <div class="lineup">
      <button class="link" @click="emit('back')">← 我的群</button>
      <div class="actions">
        <button v-if="owner" class="link" @click="toggleManage">{{ manage ? '收起管理' : '群管理' }}</button>
        <button class="link danger" :disabled="disabled" @click="leave">{{ owner ? '解散群' : '退出群' }}</button>
      </div>
    </div>
    <div v-if="error || feedback" class="feedback" role="status">
      <span>{{ error || feedback }}</span>
      <button v-if="offline" @click="refresh">刷新</button>
      <button v-else class="link" aria-label="关闭提示" @click="error = feedback = ''">×</button>
    </div>
    <template v-if="room">
      <section class="room-head">
        <div>
          <h1>{{ room.goal }}</h1>
          <small>{{ owner ? '群主' : '成员' }} · 当前 {{ room.member_count }} 人</small>
          <button class="copy-id" aria-label="复制群 ID" @click="copyId">群 ID <span class="identifier">{{ id }}</span>
            <svg width="14" height="14" viewBox="0 0 16 16" fill="none" stroke="currentColor" aria-hidden="true"><rect x="5" y="5" width="9" height="9" rx="2"/><path d="M3 11H2V2H11V3"/></svg>
          </button>
        </div>
        <div v-if="codeSeconds" class="invitation">
          群码 <strong>{{ room.code }}</strong>
          <small>{{ codeSeconds }} 秒后失效</small>
        </div>
        <small v-else>群码已过期</small>
      </section>
      <section v-if="manage" class="paper management">
        <form @submit.prevent="command(s => api.updateGoal(id, newGoal.trim(), s), '群目标已更新')">
          <label>群目标<textarea v-model="newGoal" /></label>
          <button :disabled="disabled || !newGoal.trim() || Array.from(newGoal.trim()).length > 500">保存目标</button>
          <small v-if="Array.from(newGoal.trim()).length > 500" class="invalid">最多 500 字</small>
        </form>
        <div>
          <div class="lineup"><h3>入群申请</h3><button class="link" @click="listRequests">刷新申请</button></div>
          <p v-if="!requests.length">暂无待审申请</p>
          <div v-for="item in requests" :key="item.request_id" class="lineup">
            <span>{{ item.username }}<small>{{ formatTime(item.created_at) }}</small></span>
            <div class="actions">
              <button :disabled="disabled" @click="review(item.request_id,'APPROVE')">通过</button>
              <button :disabled="disabled" @click="review(item.request_id,'REJECT')">拒绝</button>
            </div>
          </div>
        </div>
      </section>
      <div class="workspace">
        <Feed :room="room" :account="account" @error="report" />
        <section class="paper decision">
          <Composer v-if="editor" :room="room" :direct="editor === 'direct'" :command="command" :busy="disabled" @close="editor = ''" />
          <template v-else>
            <template v-if="round">
              <div class="lineup"><b>第 {{ round.number }} 轮 · {{ round.config.type === 'DIRECT' ? '直接决策' : '问卷' }}</b><span class="badge">{{ phases[phase] }}<span v-if="round.deadline_at" class="deadline">{{ remaining ? ' · ' + remaining + ' 秒' : ' · 已截止' }}</span></span></div>
              <h2 v-if="round.goal !== room.goal">本轮目标 · {{ round.goal }}</h2>
              <p v-if="round.config.prompt" class="prompt">群主要求 · {{ round.config.prompt }}</p>
              <p v-if="!round.eligible && ['COLLECTING','VOTING'].includes(phase)">本轮已开始，你可从下一轮参与</p>
              <template v-if="phase === 'COLLECTING' && round.config.type !== 'DIRECT'">
                <p v-if="round.submitted">已匿名提交，等待收集结束</p>
                <AnswerForm v-else-if="round.eligible && remaining" :key="round.round_id" :id="id" :round="round" :busy="disabled" :command="command" @error="report" />
                <button v-if="owner" class="link" :disabled="disabled || !remaining" @click="roundAction(api.endCollection, '结束后，未提交的回答将作废。' + (round.submitted ? '' : '你自己的回答也尚未提交。'))">提前结束收集</button>
              </template>
              <p v-if="phase === 'DECIDING'">正在生成方案…</p>
              <p v-if="phase === 'EMPTY'">本轮无人提交</p>
              <template v-if="phase === 'FAILED'">
                <p>{{ {TIMEOUT:'决策超时', UPSTREAM:'决策服务暂不可用', INVALID_RESULT:'提案格式异常'}[round.failure] }}。{{ owner ? '可发起新一轮决策。' : '请等待群主处理。' }}</p>
                <button v-if="owner && round.can_retry" :disabled="disabled" @click="roundAction(api.retryDecision)">重试生成</button>
              </template>
              <Proposal v-if="round.proposal" :proposal="round.proposal" />
              <form class="vote-start" v-if="phase === 'PUBLISHED' && owner" @submit.prevent="roundAction(api.startVote, '确认发起 ' + voteSeconds + ' 秒投票？', voteSeconds)">
                <label>投票时长（秒）<input v-model.number="voteSeconds" type="number" min="30" max="1800" required></label>
                <button class="primary" :disabled="disabled">发起投票</button>
              </form>
              <template v-if="phase === 'VOTING'">
                <p v-if="round.voted">已投票</p>
                <div v-else-if="round.eligible" class="actions">
                  <button v-for="(title, key) in { YES: '赞成', NO: '反对' }" :key="key" :aria-pressed="choice === key" :disabled="disabled || !remaining" @click="choice = key">{{ title }}</button>
                  <button class="primary" :disabled="disabled || !remaining || !choice" @click="roundAction(api.castVote, '', choice)">确认投票</button>
                </div>
                <button v-if="owner" class="link" :disabled="disabled || !remaining" @click="roundAction(api.endVote,'确定提前结束投票？未投票者无法补投。')">提前结束投票</button>
              </template>
              <Result v-if="round.tally" :tally="round.tally" />
            </template>
            <h2 v-else>{{ owner ? '发起第一次决策' : '等待群主发起决策' }}</h2>
            <div v-if="canStart" class="next-round">
              <div class="actions">
                <button :disabled="disabled" :class="{primary: !round}" @click="editor = 'survey'">{{ round ? '再来一轮' : '设置问卷' }}</button>
                <button :disabled="disabled" @click="editor = 'direct'">直接决策</button>
              </div>
              <button class="link" :disabled="disabled" @click="clearHistory">清空 Agent 历史</button>
            </div>
          </template>
        </section>
      </div>
    </template>
  </main>
</template>
