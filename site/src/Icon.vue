<script setup lang="ts">
defineProps<{ path: string | { line: string } }>()
</script>

<template>
  <svg aria-hidden="true" focusable="false" class="icon" viewBox="0 0 24 24">
    <path :d="typeof path === 'string' ? path : path.line"
      :fill="typeof path === 'string' ? 'currentColor' : 'none'" :stroke="typeof path === 'string' ? 'none' : 'currentColor'"
      stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
  </svg>
</template>
