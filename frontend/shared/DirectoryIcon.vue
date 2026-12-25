<script>
const paths = {
  OWNER: 'M15 20v-1a5 5 0 0 0-5-5H7a5 5 0 0 0-5 5v1 M12 7.5a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0 M16 4.5a3.5 3.5 0 0 1 0 6.6 M18 14.5a5 5 0 0 1 4 5V20',
  MEMBER: 'M3 8a4 4 0 0 1 4-4h10a4 4 0 0 1 4 4v6a4 4 0 0 1-4 4h-6l-6 3v-3.5A4 4 0 0 1 3 14Z M8 11h.1 M12 11h.1 M16 11h.1',
  sort: 'M3 5h11M3 11h8M3 17h5M18 5v14m-4-4 4 4 4-4',
  refresh: 'M20 4v6h-6 M20 10a8.2 8.2 0 1 0-.8 6',
  plus: 'M12 4v16M4 12h16',
  check: 'm5 12 4 4L19 6',
  create: 'M13 20v-1a5 5 0 0 0-5-5H7a5 5 0 0 0-5 5v1 M11 7.5a3.5 3.5 0 1 1-7 0 3.5 3.5 0 0 1 7 0 M18 8v8m-4-4h8',
  join: 'M3 8V5a2 2 0 0 1 2-2h3m8 0h3a2 2 0 0 1 2 2v3m0 8v3a2 2 0 0 1-2 2h-3m-8 0H5a2 2 0 0 1-2-2v-3 M6 12h12',
  apply: 'M10 4 7 20M17 4l-3 16M4 9h17M3 15h17',
  IDLE: 'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M12 7v5l3 2',
  COLLECTING: 'M9 5H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-3M9 3h6v4H9zM9 12h6m-6 4h4',
  DECIDING: 'M10 4q0 9 9 9-9 0-9 9 0-9-9-9 9 0 9-9ZM19 2v6m-3-3h6',
  PUBLISHED: 'M4 9h5l10-5v16L9 15H4z M6 15l2 6h3l-2-6M22 10v4',
  VOTING: 'M5 13H3v7h18v-7h-2M7 16h10M5 9l7-7 6 6-7 7z',
  CLOSED: 'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M8 12l3 3 5-6',
  EMPTY: 'M3 13l3-9h12l3 9v7H3zM3 13h6l1 3h4l1-3h6',
  FAILED: 'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M12 7v6m0 4v.1',
}
</script>

<script setup>
defineProps({ name: String })
</script>

<template>
  <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor"
       stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path :d="paths[name]" />
  </svg>
</template>
