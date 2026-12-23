<script setup>
import { ref, nextTick } from 'vue'
import { api } from './api/client.js'
import { questionnaire, validateRound } from './room.js'

const props = defineProps({ room: Object, direct: Boolean, command: Function, busy: Boolean })
const emit = defineEmits(['close'])
const config = ref(questionnaire(props.room.current))
const previous = props.room.current?.round_id ?? null
const goal = ref(props.room.goal)
const form = ref(null)
const errors = ref({})
let serial = 0

function add() {
  let key
  do { key = 'section_' + ++serial } while (config.value.sections.some(s => s.key === key))
  config.value.sections.push({ key, title: '' })
}

function move(index, offset) {
  const list = config.value.sections
  list.splice(index + offset, 0, ...list.splice(index, 1))
  errors.value = {}
}

async function showErrors(fields) {
  errors.value = fields
  await nextTick()
  const input = form.value?.querySelector('[aria-invalid="true"]')
  input?.focus()
  input?.scrollIntoView({ block: 'center' })
}

async function submit() {
  const fields = validateRound(config.value, props.direct)
  if (Object.keys(fields).length) return showErrors(fields)
  errors.value = {}
  if (goal.value !== props.room.goal) {
    if (!confirm('群目标已改变，确认使用新目标发布？\n' + props.room.goal)) return
    goal.value = props.room.goal
  }
  const result = await props.command(signal => props.direct
    ? api.startDirect(props.room.room_id, previous, goal.value, config.value.prompt.trim(), signal)
    : api.startRound(props.room.room_id, previous, goal.value, config.value, signal),
    '', (field, message) => showErrors({ [field]: message }))
  if (result) emit('close')
}
</script>

<template>
  <form ref="form" class="composer" novalidate @submit.prevent="submit">
    <h2>{{ direct ? '直接决策' : '设置问卷' }}</h2>
    <p>本轮目标 · {{ room.goal }}</p>
    <label>群主要求（群内公开{{ direct ? '，必填' : '，选填' }}）
      <textarea v-model="config.prompt" placeholder="补充时间、地点或其他要求" :aria-invalid="!!(errors.prompt || errors['config.prompt'])" />
      <small class="invalid">{{ errors.prompt || errors['config.prompt'] }}</small>
    </label>
    <template v-if="!direct">
      <label>群公告（置顶，留空清除）
        <textarea v-model="config.notice" :aria-invalid="!!errors['config.notice']" />
        <small class="invalid">{{ errors['config.notice'] }}</small>
      </label>
      <div v-for="(section, i) in config.sections" :key="section.key">
        <div class="question-row">
          <input v-model="section.title" :aria-label="'题目 ' + (i + 1)" :aria-invalid="!!errors['config.sections['+i+'].title']" placeholder="题目名称">
          <button type="button" aria-label="上移" :disabled="!i" @click="move(i, -1)">↑</button>
          <button type="button" aria-label="下移" :disabled="i === config.sections.length - 1" @click="move(i, 1)">↓</button>
          <button type="button" @click="config.sections.splice(i, 1); errors = {}">删除</button>
        </div>
        <small class="invalid">{{ errors['config.sections['+i+'].title'] }}</small>
      </div>
      <button type="button" class="link" :disabled="config.sections.length >= 10" @click="add">＋ 添加题目</button>
      <small v-if="errors['config.sections']" class="invalid">{{ errors['config.sections'] }}</small>
      <label>收集时长（秒）
        <input v-model.number="config.collect_seconds" type="number" min="30" max="1800" :aria-invalid="!!errors['config.collect_seconds']">
        <small class="invalid">{{ errors['config.collect_seconds'] }}</small>
      </label>
    </template>
    <p v-if="room.member_count < 3">至少需要 3 人，还差 {{ 3 - room.member_count }} 人</p>
    <div class="actions">
      <button class="primary" :disabled="busy || room.member_count < 3">{{ direct ? '发送要求' : '开始收集' }}</button>
      <button type="button" :disabled="busy" @click="emit('close')">放弃编辑</button>
    </div>
  </form>
</template>
