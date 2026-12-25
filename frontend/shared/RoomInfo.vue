<script setup>
import { onUnmounted, ref, watch } from 'vue'
import { api } from './api/client.js'
import { formatTime } from './room.js'
import Icon from './ChatIcon.vue'

const props = defineProps({ room: Object, disabled: Boolean, command: Function, refresh: Function })
const emit = defineEmits(['back', 'leave', 'error', 'feedback', 'edit'])
const id = props.room.room_id
const owner = props.room.role === 'OWNER'
const members = ref([])
const expanded = ref(false)
const requests = ref([])
const loading = ref(false)
const controller = new AbortController()
const { signal } = controller
onUnmounted(() => controller.abort())
const failed = ref(false)

async function load() {
  loading.value = true
  failed.value = false
  try {
    const [list, pending] = await Promise.all([
      api.listMembers(id, signal), owner ? api.listRequests(id, signal) : null,
    ])
    members.value = list.items
    requests.value = pending?.items ?? []
  } catch (cause) {
    if (!signal.aborted) {
      failed.value = true
      emit('error', cause)
    }
  } finally { loading.value = false }
}
watch(() => props.room.member_count, load, { immediate: true })

async function review(requestId, action) {
  const result = await props.command(s => api.reviewRequest(id, requestId, action, s))
  if (result) requests.value = requests.value.filter(item => item.request_id !== requestId)
  await props.refresh()
  if (!result) await load()
}

async function copyId() {
  try {
    await navigator.clipboard.writeText(id)
    emit('feedback', '群号已复制')
  } catch { prompt('请复制群号', id) }
}

function remove(member) {
  if (confirm('确定将「' + member.username + '」移出群聊？对方将无法继续查看本群。'))
    props.command(s => api.removeMember(id, member.user_id, s), '已移出群聊')
}

async function leave() {
  if (!confirm(owner ? '解散后所有成员将失去访问权，进行中的决策将终止。确定解散群聊？'
    : '退出群聊将删除本人复用副本，再加入也无法参加本轮。确定退出？')) return
  if (await props.command(s => api.leaveRoom(id, s))) emit('leave')
}
</script>

<template>
  <section class="info-page">
    <header class="chat-bar">
      <button class="icon-btn" aria-label="返回群聊" @click="emit('back')"><Icon name="back" /></button>
      <h1>群信息</h1>
    </header>
    <div class="info-body">
      <section class="info-card">
        <small>群目标</small>
        <strong class="full-text">{{ room.goal }}</strong>
        <button class="copy-number" aria-label="复制群号" @click="copyId">
          <span>群号</span><span class="identifier">{{ id }}</span><Icon name="copy" />
        </button>
      </section>
      <section class="info-card roster">
        <div class="lineup">
          <h2>群成员（{{ room.member_count }}）</h2>
          <button class="link" :disabled="loading" @click="load">{{ failed ? '重新加载' : '刷新' }}</button>
        </div>
        <div v-for="member in expanded ? members : members.slice(0, 6)" :key="member.username" class="person">
          <span class="initial">{{ member.username[0] }}</span>
          <span>{{ member.username }}</span>
          <small v-if="member.role === 'OWNER'" class="owner-tag">群主</small>
          <button v-else-if="owner" class="link danger" :disabled="disabled" @click="remove(member)">移出</button>
        </div>
        <button v-if="members.length > 6" class="link" :aria-expanded="expanded" @click="expanded = !expanded">
          {{ expanded ? '收起名单' : '查看全部成员' }}
        </button>
      </section>
      <template v-if="owner">
        <h2>群管理</h2>
        <section class="info-card">
          <button class="setting" @click="emit('edit', 'goal')">修改群目标<Icon name="next" /></button>
          <button class="setting" @click="emit('edit', 'notice')">{{ room.notice ? '修改群公告' : '设置群公告' }}<Icon name="next" /></button>
        </section>
        <section class="info-card">
          <div class="lineup"><h3>入群申请</h3><button class="link" :disabled="loading" @click="load">刷新申请</button></div>
          <small v-if="!requests.length && !loading && !failed">暂无待审申请</small>
          <div v-for="item in requests" :key="item.request_id" class="person">
            <span>{{ item.username }}<small>{{ formatTime(item.created_at) }}</small></span>
            <button class="link" :disabled="disabled" @click="review(item.request_id, 'REJECT')">拒绝</button>
            <button class="primary" :disabled="disabled" @click="review(item.request_id, 'APPROVE')">通过</button>
          </div>
        </section>
      </template>
      <button class="danger leave" :disabled="disabled" @click="leave">{{ owner ? '解散群聊' : '退出群聊' }}</button>
    </div>
  </section>
</template>
