<script setup lang="ts">
import { computed } from 'vue'
import { tr } from './locale'
import { time } from './tracks'
import { playing, position, preview, seek, wave } from './player'

defineProps<{ bars?: boolean }>()
const progress = computed(() => (100 * position.value / wave.value.seconds) + '%')
// One cycle is 40 CSS pixels, independent of the width of the player.
const curve = 'M0 0' + 'c6 -3.4 14 -3.4 20 0s14 3.4 20 0'.repeat(16)
const peaks = computed(() => wave.value.peaks.map((h, i) => {
  const size = 1.1 + (h / 100) ** 2 * 10
  return 'M' + (i * 3 + 1.5) + ' ' + (12 - size) + 'v' + 2 * size
}).join(' '))
</script>

<template>
  <div class="timeline" :class="{ bars }">
    <div class="scrub" :class="{ moving: playing && preview == null }" :style="{ '--seek': progress }">
      <template v-if="bars">
        <svg v-for="layer of 2" :key="layer" aria-hidden="true" viewBox="0 0 324 24" preserveAspectRatio="none">
          <path :d="peaks" stroke="currentColor" fill="none" stroke-linecap="round" stroke-width="1.8" />
        </svg>
      </template>
      <template v-else>
        <div class="elapsed" aria-hidden="true">
          <svg width="640" height="14">
            <g transform="translate(0 7)">
              <path :d="curve" stroke="currentColor" fill="none" vector-effect="non-scaling-stroke" stroke-width="5" />
            </g>
          </svg>
        </div>
        <div class="remaining"></div>
      </template>
      <input type="range" min="0" :max="wave.seconds" step="0.1" :value="position"
        :aria-label="tr('Перемотка', 'Seek')" :aria-valuetext="time(position)"
        @input="preview = ($event.target as HTMLInputElement).valueAsNumber"
        @change="seek(($event.target as HTMLInputElement).valueAsNumber)"
        @pointercancel="preview = undefined" @blur="preview = undefined">
    </div>
    <div class="timestamps" aria-hidden="true">
      <span>{{ time(position) }}</span>
      <span v-if="!bars" class="format">MP3 · {{ wave.kbps }} {{ tr('кбит/с', 'kbps') }}</span>
      <span>{{ time(wave.seconds) }}</span>
    </div>
  </div>
</template>

<style>
.timeline { width: 100%; color: var(--control, var(--ink)) }
.scrub { height: 26px; position: relative; margin: 0 6px }
.bars .scrub { height: 30px; color: var(--accent); margin: 0 3px }
.bars svg { position: absolute; inset: 0; width: 100%; height: 100%; opacity: .31 }
.bars svg + svg { clip-path: inset(0 calc(100% - var(--seek)) 0 0); opacity: 1 }
.elapsed, .remaining { position: absolute; top: 50%; transform: translateY(-50%); overflow: hidden }
.elapsed { width: var(--seek); height: 14px; border-radius: 4px }
.elapsed svg { display: block; animation: travel 2s linear infinite paused }
.elapsed path { transform: scaleY(.001); transition: transform .42s ease-in-out }
.moving .elapsed svg { animation-play-state: running }
.moving:not(:has(:active)) .elapsed path { transform: scaleY(1) }
@keyframes travel { to { transform: translateX(-40px) } }
.remaining {
  left: min(100%, calc(var(--seek) + 12px)); right: 0; height: 5px;
  background: color-mix(in srgb, currentColor 28%, transparent); border-radius: 5px;
}
.remaining::after {
  content: ""; position: absolute; right: 1px; top: 1px; width: 3px; height: 3px;
  background: currentColor; border-radius: 50%;
}
.scrub::after {
  content: "";
  position: absolute;
  top: 50%;
  left: var(--seek);
  transform: translate(-50%,-50%);
  background: currentColor;
  width: 12px;
  height: 12px;
  border-radius: 30px;
  transition: height .2s, width .2s;
}
.scrub:has(input:active)::after { width: 6px; height: 24px }
.bars .scrub::after { width: 5px; height: 28px }
.scrub input {
  cursor: pointer;
  position: absolute;
  width: calc(100% + 16px);
  height: 36px;
  top: calc(50% - 18px);
  left: -8px;
  z-index: 1;
  opacity: 0;
  margin: 0;
}
.scrub:has(:focus-visible) { outline: 2px solid currentColor; outline-offset: 4px; border-radius: 5px }
.timestamps { display: flex; justify-content: space-between; align-items: center; font-size: .75rem; font-weight: 570; font-variant-numeric: tabular-nums }
.timestamps span { min-width: 4ch }
.timestamps span:last-child { text-align: right }
.format {
  font-size: .72rem; line-height: 20px; padding: 0 8px; border-radius: 12px;
  background: color-mix(in srgb, currentColor 12%, transparent);
}
@media (prefers-reduced-motion: reduce) {
  .moving .elapsed path { transform: scaleY(.001) }
}
</style>
