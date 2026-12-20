<script setup>
defineProps({ title: String, description: String, variant: String, selected: Boolean })
const emit = defineEmits(['select'])
</script>
<template>
  <button type="button" class="scene-card" :class="[variant, { selected }]" @click="emit('select')">
    <span><h3>{{ title }}</h3><p>{{ description }}</p></span>
    <span class="arrow">↗</span>
  </button>
</template>
<style scoped>
.scene-card{border:0;width:100%;text-align:left;color:var(--ink);font:inherit;cursor:pointer}
.scene-card span{position:relative;z-index:2}
</style>
