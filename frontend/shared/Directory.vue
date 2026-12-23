<script setup>
import { ref, onUnmounted } from 'vue'
import { phases } from './room.js'
import { api } from './api/client.js'

const props = defineProps({ message: String })
const emit = defineEmits(['enter', 'expired'])
const panel = ref('')
const goal = ref('')
const code = ref('')
const id = ref('')
const directory = ref({ rooms: [], applications: [] })
const feedback = ref(props.message)
const busy = ref(false)
const controller = new AbortController()
const { signal } = controller
onUnmounted(() => controller.abort())

async function run(action) {
  if (busy.value) return
  busy.value = true
  if (action !== 'refresh') feedback.value = ''
  try {
    if (action === 'create') {
      if (!goal.value.trim() || Array.from(goal.value.trim()).length > 500) throw Error('群目标需为 1–500 字')
      const room = await api.createRoom(goal.value.trim(), signal)
      return emit('enter', room.room_id)
    }
    if (action === 'join') {
      if (!/^\d{6}$/.test(code.value.trim())) throw Error('请输入六位数字群码')
      const room = await api.joinByCode(code.value.trim(), signal)
      return emit('enter', room.room_id)
    }
    if (action === 'apply') {
      const result = await api.applyToRoom(id.value.trim(), signal)
      if (result.state === 'JOINED') return emit('enter', result.room.room_id)
      panel.value = ''
      feedback.value = '申请已提交，群主通过后刷新列表即可进入'
    }
    directory.value = await api.myRooms(signal)
  } catch (error) {
    if (signal.aborted) return
    if (error.status === 401) return emit('expired')
    if (action === 'create' && error.status === 0) {
      feedback.value = '创建结果尚未确认，请先刷新我的群'
      panel.value = ''
      return
    }
    if (error.code === 'CODE_EXPIRED') panel.value = 'apply'
    feedback.value = error.code === 'CODE_EXPIRED' ? '群码已过期，请改用群 ID 申请' : error.message
  } finally { busy.value = false }
}
run('refresh')
</script>

<template>
  <main class="directory">
    <div class="welcome">
      <div class="lineup"><h1>我的群</h1><button class="link" :disabled="busy" @click="feedback = ''; run('refresh')">刷新</button></div>
      <div class="actions">
        <button class="primary" @click="panel = 'create'">＋ 创建群</button>
        <button @click="panel = 'join'">面对面加入</button>
        <button @click="panel = 'apply'">通过群 ID 申请</button>
      </div>
    </div>
    <section v-if="panel" class="paper">
      <form @submit.prevent="run(panel)">
        <label v-if="panel === 'create'">群目标<textarea v-model="goal" required placeholder="例如，周五读书会讨论什么？" /></label>
        <label v-else-if="panel === 'apply'">群 ID<input v-model.trim="id" required></label>
        <label v-else>六位群码<input v-model.trim="code" required inputmode="numeric" autocomplete="off"></label>
        <div class="actions">
          <button class="primary" :disabled="busy">{{ { create: '确认创建', join: '加入群', apply: '提交申请' }[panel] }}</button>
          <button type="button" @click="panel = ''">取消</button>
        </div>
      </form>
    </section>
    <p v-if="feedback" role="status">{{ feedback }}</p>

    <p v-if="!directory.rooms.length && !busy && !panel && !feedback" class="empty">还没有加入群</p>
    <button v-for="item in directory.rooms" :key="item.room_id" class="room-row" @click="emit('enter', item.room_id)">
      <span><strong>{{ item.goal }}</strong><small>{{ item.role === 'OWNER' ? '群主' : '成员' }} · 群 ID {{ item.room_id }}</small></span>
      <b>{{ phases[item.phase] || '待开始' }}</b>
    </button>
    <p v-for="item in directory.applications.filter(a => a.status !== 'APPROVED')" :key="item.request_id">
      群 {{ item.room_id }} · {{ item.status === 'PENDING' ? '等待审核' : '申请未通过' }}
    </p>
  </main>
</template>
