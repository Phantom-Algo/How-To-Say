<script setup>
import { computed, ref } from 'vue'

const props = defineProps({
  items: { type: Array, required: true },
  modelValue: { type: Array, default: () => [] },
  single: { type: Boolean, default: false },
  exclusive: { type: String, default: '' },
  customPlaceholder: { type: String, default: '输入其他选项，按回车添加' },
})
const emit = defineEmits(['update:modelValue'])
const draft = ref('')
const customItems = computed(() => props.modelValue.filter(item => !props.items.includes(item)))

function toggle(item) {
  if (props.single) { emit('update:modelValue', props.modelValue.includes(item) ? [] : [item]); return }
  if (item === props.exclusive) { emit('update:modelValue', props.modelValue.includes(item) ? [] : [item]); return }
  const current = new Set(props.modelValue.filter(value => value !== props.exclusive))
  current.has(item) ? current.delete(item) : current.add(item)
  emit('update:modelValue', [...current])
}

function addCustom() {
  const value = draft.value.trim().replace(/\s+/g, ' ')
  if (!value) return
  const existing = [...props.items, ...props.modelValue].find(item => item.toLocaleLowerCase() === value.toLocaleLowerCase())
  if (existing) {
    if (!props.modelValue.includes(existing)) toggle(existing)
  } else if (props.single) {
    emit('update:modelValue', [value])
  } else {
    emit('update:modelValue', [...props.modelValue.filter(item => item !== props.exclusive), value])
  }
  draft.value = ''
}
</script>

<template>
  <div class="choice-group">
    <div class="chips">
      <button v-for="item in items" :key="item" type="button" class="chip" :class="{on:modelValue.includes(item)}" :aria-pressed="modelValue.includes(item)" @click="toggle(item)">{{ item }}</button>
      <button v-for="item in customItems" :key="item" type="button" class="chip custom-chip on" :aria-label="`移除自定义选项 ${item}`" @click="toggle(item)">{{ item }} <span aria-hidden="true">×</span></button>
    </div>
    <form class="custom-choice" @submit.prevent="addCustom">
      <input v-model="draft" type="text" :placeholder="customPlaceholder" maxlength="30" :aria-label="customPlaceholder">
      <button type="submit" :disabled="!draft.trim()">添加</button>
    </form>
  </div>
</template>

<style scoped>
.chip{font-family:inherit;cursor:pointer}.choice-group{display:grid;gap:12px}.custom-chip span{margin-left:5px;font-size:16px;line-height:0}.custom-choice{display:flex;max-width:420px;border:1px solid #e1e8e5;border-radius:11px;background:#fbfcfa;overflow:hidden}.custom-choice:focus-within{border-color:#88b3a5;box-shadow:0 0 0 3px #e8f3ed}.custom-choice input{min-width:0;flex:1;border:0;outline:0;background:transparent;padding:10px 13px;font-size:12px;color:#34414c}.custom-choice input::placeholder{color:#a2adae}.custom-choice button{border:0;background:transparent;padding:0 15px;color:var(--teal);font-size:12px;font-weight:800;cursor:pointer}.custom-choice button:disabled{color:#aab5b3;cursor:default}
</style>
