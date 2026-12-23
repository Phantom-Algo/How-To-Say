<script setup>
defineProps({ tally: Object })
</script>
<template>
  <div class="result">
    <strong>{{ tally.passed ? '表决通过' : '表决未通过' }}</strong>
    <div>赞成 {{ tally.yes }}　反对 {{ tally.no }}　未投 {{ tally.missed }}</div>
    <small>本轮共 {{ tally.yes + tally.no + tally.missed }} 人</small>
  </div>
</template>
