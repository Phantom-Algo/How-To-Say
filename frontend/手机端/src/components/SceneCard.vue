<script setup>
defineProps({ title: String, description: String, variant: String, selected: Boolean })
const emit = defineEmits(['select'])
</script>
<template>
  <button type="button" class="scene-card" :class="[variant, { selected }]" @click="emit('select')">
    <span class="scene-icon" aria-hidden="true">
      <svg v-if="variant==='food-scene'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="6.5"/><circle cx="12" cy="12" r="3.5"/><path d="M3 4v8m2-8v8m-2 0h2m16-8v16m-2-16c-2 2-2 5 2 6"/></svg>
      <svg v-else-if="variant==='outing-scene'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M3 18 9 7l4 6 3-4 5 9H3z"/><circle cx="17.5" cy="5.5" r="2"/></svg>
      <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2l1.8 7.2L21 11l-7.2 1.8L12 20l-1.8-7.2L3 11l7.2-1.8L12 2z"/><path d="m19 18 .6 2.4L22 21l-2.4.6L19 24l-.6-2.4L16 21l2.4-.6L19 18z"/></svg>
    </span>
    <span class="scene-copy"><h3>{{ title }}</h3><p>{{ description }}</p></span>
    <span class="arrow" aria-hidden="true">↗</span>
  </button>
</template>
<style scoped>
.scene-card{border:0;width:100%;text-align:left;color:var(--ink);font:inherit;cursor:pointer}
.scene-card span{position:relative;z-index:2}
.scene-icon{display:none}.scene-icon svg{width:24px;height:24px}
</style>
