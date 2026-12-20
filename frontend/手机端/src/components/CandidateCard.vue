<script setup>
defineProps({item:{type:Object,required:true},selected:{type:Boolean,default:false}})
const emit=defineEmits(['select'])
</script>
<template>
  <button type="button" class="card option" :class="{selected}" @click="emit('select',item)">
    <div class="visual" :class="'v'+item.visual"></div>
    <div class="row" style="margin-top:13px"><span class="tag">{{ item.tag }}</span><span style="font-size:12px;color:#c48656">★ {{ item.rating }}</span></div>
    <h3>{{ item.name }}</h3><p>{{ item.detail }}</p>
    <div class="row"><div class="score">群体匹配 <b>{{ item.score }}%</b></div><span style="font-size:11px;color:#8b969a">查看详情 →</span></div>
  </button>
</template>
<style scoped>.option{display:block;width:100%;text-align:left;font:inherit;cursor:pointer}</style>
