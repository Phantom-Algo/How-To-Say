<script>
const paths = {
  back: 'M15 5l-7 7 7 7',
  more: 'M5 12h.1m6.9 0h.1m6.9 0h.1',
  invite: 'M15 21a6 6 0 0 0-6-6H8a6 6 0 0 0-6 6M12.5 7.5a4 4 0 1 1-8 0 4 4 0 1 1 8 0M18.5 8v7M15 11.5h7',
  notice: 'M4 9h5l10-5v16L9 15H4a2 2 0 0 1-2-2v-2a2 2 0 0 1 2-2M6 15l2 6h3l-2-6M22 10v4',
  next: 'M9 5l7 7-7 7',
  survey: 'M9 5H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-3M9 3h6v4H9zM9 12h6m-6 4h4',
  vote: 'M4 20V10h4v10H4zm6 0V4h4v16h-4zm6 0v-7h4v7h-4z',
  clear: 'M3 6h18M9 6V3h6v3m-10 0 1 15h12l1-15M10 10v7m4-7v7',
  copy: 'M8 9a1 1 0 0 1 1-1h11a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1zM15 5V3H3v12h2',
  plus: 'M12 5v14M5 12h14',
  close: 'M6 6l12 12M6 18 18 6',
  owner: 'M17 8a5 5 0 1 1-10 0 5 5 0 1 1 10 0M3 22a9 7 0 0 1 18 0',
  agent: 'M12 3v3M10.5 3h3M3.5 11q0-5 5-5h7q5 0 5 5v4q0 5-5 5h-7q-5 0-5-5ZM1 12v3m22-3v3M9 11v2m6-2v2m-5 3q2 1.5 4 0',
}
</script>
<script setup>
defineProps({ name: String })
</script>
<template>
  <svg :data-icon="name" viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" aria-hidden="true"
       :stroke-width="name === 'more' ? 3.6 : 1.85" stroke-linecap="round" stroke-linejoin="round">
    <path :d="paths[name]" />
  </svg>
</template>
