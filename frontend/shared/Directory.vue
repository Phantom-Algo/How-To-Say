<script setup>
import { computed, nextTick, ref, onUnmounted } from 'vue'
import { directoryGroups, phases } from './room.js'
import { api } from './api/client.js'
import Icon from './DirectoryIcon.vue'

const props = defineProps({ message: String })
const emit = defineEmits(['enter', 'expired'])
const actions = { create: '创建群', join: '面对面加群', apply: '群 ID 加群' }
const sorts = { recent: '按最近使用时间', created: '按创建时间' }
const order = ref({ OWNER: 'recent', MEMBER: 'recent' })
const menu = ref('')
const openAbove = ref(false)
const dialog = ref(null)
const panel = ref('')
const goal = ref('')
const code = ref('')
const id = ref('')
const directory = ref({ rooms: [], applications: [] })
const groups = computed(() => directoryGroups(directory.value.rooms, order.value))
const applications = computed(() => directory.value.applications.filter(a => a.status !== 'APPROVED'))
const feedback = ref(props.message)
const error = ref('')
const busy = ref(false)
const controller = new AbortController()
const { signal } = controller
onUnmounted(() => controller.abort())

async function openSort(role, button) {
  menu.value = role
  openAbove.value = false
  await nextTick()
  const popup = button.nextElementSibling
  openAbove.value = popup.getBoundingClientRect().bottom > window.innerHeight
}

async function openPanel(action) {
  menu.value = ''
  error.value = ''
  panel.value = action
  await nextTick()
  dialog.value.showModal()
}

async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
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
      dialog.value.close()
      feedback.value = '申请已提交，群主通过后刷新列表即可进入'
      id.value = ''
    }
    directory.value = await api.myRooms(signal)
  } catch (cause) {
    if (signal.aborted) return
    if (cause.status === 401) return emit('expired')
    if (action === 'create' && cause.status === 0) {
      dialog.value.close()
      error.value = '创建结果尚未确认，请先刷新群列表'
      return
    }
    if (cause.code === 'CODE_EXPIRED') panel.value = 'apply'
    error.value = cause.code === 'CODE_EXPIRED' ? '群码已过期，请改用群 ID 申请' : cause.message
  } finally { busy.value = false }
}
run('refresh')
</script>

<template>
  <main class="directory" @keydown.esc="menu = ''">
    <p v-if="feedback" class="notice" role="status">{{ feedback }}</p>
    <p v-if="error && !panel" class="notice invalid" role="alert">{{ error }}</p>
    <button v-if="menu" class="dismiss" tabindex="-1" aria-label="关闭菜单" @click="menu = ''"></button>

    <section v-for="group in groups" :key="group.role" :aria-label="group.title">
      <div class="heading">
        <h2>{{ group.title }}</h2>
        <span class="count">{{ group.rooms.length }}</span>
        <div class="sort">
          <button class="tool" aria-label="排序方式" :title="sorts[order[group.role]]"
                  :aria-expanded="menu === group.role" @click="openSort(group.role, $event.currentTarget)">
            <Icon name="sort" />
          </button>
          <div v-if="menu === group.role" class="popup" :class="{ above: openAbove }">
            <button v-for="(label, key) in sorts" :key="key" :aria-pressed="order[group.role] === key"
                    @click="order[group.role] = key; menu = ''">
              {{ label }} <Icon v-if="order[group.role] === key" name="check" />
            </button>
          </div>
        </div>
        <button class="tool" aria-label="刷新" title="刷新" :disabled="busy" @click="feedback = ''; run('refresh')">
          <Icon name="refresh" />
        </button>
      </div>

      <button v-for="item in group.rooms" :key="item.room_id" class="room-row"
              :title="item.goal" @click="emit('enter', item.room_id)">
        <span class="avatar" :class="group.role"><Icon :name="group.role" /></span>
        <strong>{{ item.goal }}</strong>
        <span class="phase" :class="item.phase">
          <Icon :name="item.phase || 'IDLE'" />{{ phases[item.phase] || '待开始' }}
        </span>
      </button>
    </section>

    <div v-if="!groups.length && !busy && !error" class="no-rooms">
      <svg viewBox="0 0 180 124" width="180" aria-hidden="true">
        <ellipse cx="89" cy="112" rx="53" ry="5" fill="#dfeee8"/>
        <g transform="rotate(10 124 49)">
          <path d="M88 19h49q15 0 15 15v28q0 13-12 14v13l-19-13H88q-14 0-14-14V34q0-15 14-15" fill="#a4e2cd"/>
          <path d="M115 39h21m-17 10h11" stroke="white" stroke-width="4" stroke-linecap="round"/>
        </g>
        <g transform="rotate(-7 73 70)">
          <path d="M44 34h54q18 0 18 18v25q0 18-18 18H66l-21 12V95q-18 0-18-18V52q0-18 17-18" fill="#fff" stroke="#70c6a6" stroke-width="2.5"/>
          <path d="M54 65h.1M71 65h.1M88 65h.1" stroke="#12966e" stroke-width="9" stroke-linecap="round"/>
        </g>
        <path d="M42 6q1 10 10 11-9 1-10 11-1-10-10-11 9-1 10-11Zm111 71q1 8 8 9-7 1-8 9-1-8-8-9 7-1 8-9Z" fill="#66c1a0"/>
        <circle cx="18" cy="57" r="3" fill="#96dbbf"/><circle cx="164" cy="34" r="4" fill="#b0e6d3"/>
      </svg>
      <h2>暂时还没有群</h2>
      <p>点击右下角的加号，创建或加入群</p>
    </div>

    <section v-if="applications.length" aria-label="入群申请">
      <div class="heading">
        <h2>入群申请</h2>
        <button class="tool" aria-label="刷新" :disabled="busy" @click="feedback = ''; run('refresh')">
          <Icon name="refresh" />
        </button>
      </div>
      <p v-for="item in applications" :key="item.request_id" class="application">
        <span>群 ID {{ item.room_id }}</span>
        <b>{{ item.status === 'PENDING' ? '等待审核' : '申请未通过' }}</b>
      </p>
    </section>
    <button v-if="!groups.length && !applications.length && error" class="link" @click="run('refresh')">重新加载</button>

    <div class="add">
      <button class="primary fab" :aria-expanded="menu === 'add'" :disabled="busy"
              :aria-label="menu === 'add' ? '收起操作' : '创建或加入群'" @click="menu = menu === 'add' ? '' : 'add'">
        <Icon name="plus" />
      </button>
      <div v-if="menu === 'add'" class="popup">
        <button v-for="(label, key) in actions" :key="key" @click="openPanel(key)">
          <Icon :name="key" />{{ label }}
        </button>
      </div>
    </div>

    <dialog ref="dialog" aria-labelledby="action-title" @close="panel = ''" @cancel="busy ? $event.preventDefault() : error = ''">
      <form @submit.prevent="run(panel)">
        <h2 id="action-title">{{ actions[panel] }}</h2>
        <label v-if="panel === 'create'">群目标<textarea v-model="goal" autofocus required placeholder="例如，周末去哪玩？" /></label>
        <label v-else-if="panel === 'join'">六位群码<input v-model="code" autofocus required inputmode="numeric" placeholder="请输入六位群码"></label>
        <label v-else-if="panel === 'apply'">群 ID<input v-model.trim="id" autofocus required placeholder="请输入群 ID"></label>
        <small v-if="error" class="invalid" role="alert">{{ error }}</small>
        <div class="actions">
          <button type="button" :disabled="busy" @click="error = ''; dialog.close()">取消</button>
          <button class="primary" :disabled="busy">{{ { create: '确认创建', join: '加入群', apply: '提交申请' }[panel] }}</button>
        </div>
      </form>
    </dialog>
  </main>
</template>

<style scoped>
.directory {
  max-width: 740px;
  padding: 20px 0 calc(114px + env(safe-area-inset-bottom));
  color: #192f28;
}
section + section { margin-top: 26px; }
.heading, .room-row, .phase, .application, .popup button {
  display: flex;
  align-items: center;
}
.heading { margin-bottom: 6px; }
.heading h2 { font-size: 20px; }
.count {
  margin-left: 8px;
  min-width: 23px;
  padding: 0 7px;
  text-align: center;
  color: #457265;
  background: #e2f0eb;
  border-radius: 10px;
  font-size: 13px;
  font-weight: 600;
}
.sort, .heading h2 + button { margin-left: auto; }
.sort { position: relative; }
.tool, .fab, .avatar {
  display: grid;
  place-items: center;
  padding: 0;
  border: 0;
  height: 44px;
  width: 44px;
}
.tool { color: #536c63; background: transparent; border-radius: 12px; }
@media (hover: hover) {
  .tool:hover:enabled { background: #e1f2ea; color: var(--green); }
}
.tool[aria-expanded=true] { background: #e1f2ea; color: var(--green); }
.heading > .tool { margin-right: -8px; }
.room-row, .application {
  width: 100%;
  gap: 12px;
  margin-top: 10px;
  padding: 15px;
  border-radius: 16px;
  border: 1px solid #e6eeea;
  background: white;
  box-shadow: 0 3px 10px #183e3005;
  text-align: left;
}
.room-row:hover:enabled { background: #fcfffd; border-color: #b8dbcd; }
.room-row strong {
  font-size: 16px;
  font-weight: 600;
  min-width: 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.avatar { color: var(--green); background: #e0f5ec; border-radius: 13px; flex: none; }
.avatar.MEMBER { color: #3977b6; background: #eaf3ff; }
.avatar svg { width: 24px; height: 24px; }
.phase {
  margin-left: auto;
  gap: 4px;
  flex: none;
  font-size: 12px;
  padding: 5px 9px;
  color: #626f69;
  border-radius: 20px;
  background: #f1f4f3;
}
.phase svg { width: 15px; height: 15px; }
.COLLECTING { color: #166a96; background: #e9f5fc; }
.DECIDING { color: #6652ad; background: #f3efff; }
.PUBLISHED, .CLOSED { color: #097553; background: #e6f7ef; }
.VOTING { color: #995309; background: #fff3dc; }
.FAILED { color: #b03732; background: #fff1ef; }
.application { color: var(--muted); font-size: 13px; justify-content: space-between; }
.application b { color: var(--green); flex: none; font-weight: 500; }
.notice { padding: 12px; border-radius: 12px; background: white; font-size: 14px; margin-bottom: 14px; }
.no-rooms { padding-top: max(16px, calc(40svh - 180px)); text-align: center; }
.no-rooms:has(+ section) { padding-top: 4svh; margin-bottom: 24px; }
.no-rooms h2 { margin: 14px 0 6px; }
.no-rooms p { color: #65776f; font-size: 14px; }
.dismiss, .dismiss:hover:enabled {
  position: fixed;
  inset: 0;
  z-index: 1;
  width: 100%;
  height: 100%;
  background: transparent;
  border: none;
  border-radius: 0;
  cursor: default;
}
.popup {
  position: absolute;
  z-index: 3;
  right: 0;
  min-width: 178px;
  padding: 6px;
  border-radius: 16px;
  border: 1px solid #e6eeea;
  background: white;
  box-shadow: 0 8px 32px #123d3021;
}
.popup button {
  width: 100%;
  padding: 12px;
  border: none;
  border-radius: 10px;
  gap: 12px;
  text-align: left;
}
.popup svg { color: var(--green); }
.sort .popup.above { bottom: 100%; }
.sort .popup button { justify-content: space-between; font-size: 14px; }
.sort .popup svg { width: 17px; }
.add {
  position: fixed;
  right: max(5vw, calc((100vw - 740px) / 2));
  bottom: calc(28px + env(safe-area-inset-bottom));
}
.add:has(.popup) { z-index: 2; }
.add .popup { bottom: calc(100% + 16px); }
.fab {
  width: 58px;
  height: 58px;
  border-radius: 50%;
  box-shadow: 0 6px 18px #08795740;
}
.fab svg { width: 31px; height: 31px; }
.fab[aria-expanded=true] svg { transform: rotate(45deg); }
dialog {
  width: min(90%, 380px);
  max-height: 85dvh;
  border: none;
  padding: 24px;
  border-radius: 20px;
  color: inherit;
}
dialog::backdrop { background: #0e292366; }
dialog input, dialog textarea, dialog button { border-radius: 12px; }
dialog button { min-height: 46px; flex: 1; }
@media (max-width: 365px) {
  .room-row { padding: 12px; gap: 9px; }
  .room-row strong { font-size: 15px; }
  .phase { padding: 4px 7px; }
  .avatar { width: 38px; height: 38px; }
}
@media (prefers-reduced-motion: no-preference) {
  .fab svg { transition: transform .18s ease; }
  .tool:disabled svg { animation: spin .7s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
}
</style>
