<script setup lang="ts">
import { computed } from 'vue'
import { tr } from './locale'
import { time } from './tracks'
import { position, seek, wave } from './player'

defineProps<{ bars?: boolean }>()
const progress = computed(() => (100 * position.value / wave.value.seconds) + '%')
const curve = 'M0 12' + 'q 6 -6 12 0 t 12 0 '.repeat(16)
const peaks = computed(() => wave.value.peaks.map((h, i) => {
  const size = 1.1 + (h / 100) ** 2 * 10
  return 'M' + (i * 3 + 1.5) + ' ' + (12 - size) + 'v' + 2 * size
}).join(' '))
</script>

<template>
  <div class="timeline" :class="{ bars }" :style="{ '--seek': progress }">
    <div class="scrub">
      <svg v-for="layer of 2" :key="layer" aria-hidden="true" :viewBox="bars ? '0 0 324 24' : '0 0 384 24'" preserveAspectRatio="none">
        <path :d="bars ? peaks : curve" stroke="currentColor" fill="none" stroke-linecap="round" :stroke-width="bars ? 1.8 : 4.6" />
      </svg>
      <input type="range" min="0" :max="wave.seconds" step="0.1" :value="position"
        :aria-label="tr('Перемотка', 'Seek')" :aria-valuetext="time(position)"
        @input="seek(($event.target as HTMLInputElement).valueAsNumber)">
    </div>
    <div class="timestamps" aria-hidden="true">
      <span>{{ time(position) }}</span>
      <span>{{ time(wave.seconds) }}</span>
    </div>
  </div>
</template>

<style>
.timeline {
  --seek-thumb: 12px;
  padding: 0 3px;
  width: 100%;
}
.scrub { height: 30px; position: relative; color: var(--accent) }
.scrub svg { position: absolute; inset: 0; width: 100%; height: 100%; opacity: .31 }
.scrub svg + svg { clip-path: inset(0 calc(100% - var(--seek)) 0 0); opacity: 1 }
.scrub::after {
  content: "";
  position: absolute;
  top: 50%;
  left: var(--seek);
  transform: translate(-50%,-50%);
  background: currentColor;
  width: var(--seek-thumb);
  height: var(--seek-thumb);
  border-radius: 30px;
  transition: height .2s, width .2s;
}
.scrub:has(input:active)::after, .bars .scrub::after { width: 5px; height: 28px }
.scrub input {
  cursor: pointer;
  position: absolute;
  width: calc(100% + 16px);
  height: 38px;
  top: calc(50% - 19px);
  left: -8px;
  z-index: 1;
  opacity: 0;
  margin: 0;
}
.scrub:has(:focus-visible) { outline: 2px solid currentColor; outline-offset: 4px; border-radius: 5px }
.timestamps { display: flex; justify-content: space-between; font-size: .79rem; font-weight: 570; font-variant-numeric: tabular-nums }
</style>
