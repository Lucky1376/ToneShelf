<script setup lang="ts">
defineProps<{ path: string }>()
</script>

<template>
  <svg aria-hidden="true" focusable="false" class="icon" viewBox="0 0 24 24">
    <path :d="path" fill="currentColor" />
  </svg>
</template>
