<script setup lang="ts">
import { computed, nextTick } from 'vue'
import { info, line, position, seek, track, wave } from './player'
import { tr } from './locale'

// Keep hidden lines out of the tab order. The arrow keys can move through the whole excerpt.
async function step(event: KeyboardEvent, delta: number) {
  const parent = event.currentTarget as HTMLElement
  const target = track.value.lines[line.value + delta]
  if (target === undefined) return
  seek(target)
  await nextTick()
  parent.querySelector<HTMLButtonElement>('[aria-current=true]')?.focus({ preventScroll: true })
}
const fill = computed(() => {
  const starts = track.value.lines
  const start = starts[line.value]!
  const end = starts[line.value + 1] ?? wave.value.seconds
  return Math.min(100, 100 * (position.value - start) / (end - start)) + '%'
})
</script>

<template>
  <div class="lyrics" :style="{ '--line': line, '--fill': fill }" role="group" :aria-label="tr('Текст', 'Lyrics')"
    @keydown.up.prevent="step($event, -1)" @keydown.down.prevent="step($event, 1)">
    <div class="lines">
      <button v-for="(text, i) in info.text" :key="i" :aria-current="i === line" :inert="Math.abs(i - line) > 2"
        @click="seek(track.lines[i]!)">
        <span>{{ text }}</span>
      </button>
    </div>
  </div>
</template>

<style>
.lyrics {
  --row: 2.95em;
  position: relative;
  height: 100%;
  width: 100%;
  overflow: clip;
  mask-image: linear-gradient(transparent, black 24%, black 76%, transparent);
  font-size: 19px;
  font-weight: 600;
  color: var(--muted);
}
.lines {
  position: absolute;
  width: 100%;
  top: 50%;
  transform: translateY(calc((-0.5 - var(--line)) * var(--row)));
  transition: transform .55s var(--spring);
}
.lines button {
  display: grid;
  place-items: center;
  width: 100%;
  height: var(--row);
  line-height: 1.15;
  opacity: .56;
  transition: opacity .32s;
  text-wrap: balance;
  outline-offset: -2px;
}
.lines button[aria-current=true], .lines button:hover { opacity: 1; color: var(--ink) }
.lines button[aria-current=true] span {
  font-weight: 770;
  background: linear-gradient(to right, var(--accent) 0% var(--fill), var(--ink) calc(var(--fill) + 8%));
  color: transparent;
  background-clip: text;
}
</style>
