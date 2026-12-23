<script setup>
import { formatTime } from './room.js'
defineProps({ proposal: Object })
const basis = { MAJORITY: '多数意见', TIE: '意见持平', FEASIBILITY: '可行性' }
const source = { group: '群内信息', amap_mcp: '高德地图', campus_demo: '校园演示数据' }
</script>

<template>
  <article class="proposal">
    <b class="badge" :class="{ warn: proposal.mode !== 'LIVE' }">{{ { LIVE: 'AI 提案', DEMO: 'DEMO · 虚构演示数据', DEGRADED: 'DEGRADED · 部分信息待核实' }[proposal.mode] }}</b>
    <h2>{{ proposal.title }}</h2>
    <p>{{ proposal.action }}</p>
    <h3>推荐理由</h3>
    <ul><li v-for="(reason, i) in proposal.reasons" :key="i">{{ reason }}</li></ul>
    <section v-for="(item, i) in proposal.conflicts" :key="i" class="conflict">
      <strong>意见分歧 · {{ basis[item.basis] }}</strong>
      <p>{{ item.issue }}</p><strong>采纳方向与理由</strong>
      <p>{{ item.chosen }}</p><p>{{ item.reason }}</p>
    </section>
    <h3>依据</h3>
    <p v-for="(e, i) in proposal.evidence" :key="i">{{ e.fact }}
      <small><a v-if="e.source === 'open_meteo'" href="https://open-meteo.com/" target="_blank" rel="noopener">Open-Meteo · 按目标时段筛选小时预报</a><template v-else>{{ source[e.source] }}</template> · {{ formatTime(e.observed_at) }}</small>
    </p>
    <template v-if="proposal.warnings.length">
      <h3>待确认</h3>
      <ul><li v-for="(warning, i) in proposal.warnings" :key="i">{{ warning }}</li></ul>
    </template>
  </article>
</template>
