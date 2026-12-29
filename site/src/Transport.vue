<script setup lang="ts">
import { glyph } from './icons'
import { failed, loading, playing, repeat, shuffle, skip, toggle } from './player'
import { tr } from './locale'
import Icon from './Icon.vue'
defineProps<{ compact?: boolean }>()
</script>

<template>
  <div class="transport">
    <button v-if="!compact" class="icon-btn mode" :aria-pressed="shuffle" :aria-label="tr('Перемешать', 'Shuffle')" @click="shuffle = !shuffle">
      <Icon :path="glyph.shuffle" />
    </button>
    <button class="skip" :aria-label="tr('Предыдущий трек', 'Previous track')" @click="skip(-1)">
      <Icon :path="glyph.previous" />
    </button>
    <button class="play" :class="{ playing }" :aria-busy="loading"
      :aria-label="failed ? tr('Повторить попытку', 'Retry') : playing || loading ? tr('Пауза', 'Pause') : tr('Воспроизвести', 'Play')" @click="toggle">
      <Icon v-if="failed" :path="glyph.refresh" />
      <Icon v-else class="transport-symbol" :path="playing ? glyph.pause : glyph.play" />
    </button>
    <button class="skip" :aria-label="tr('Следующий трек', 'Next track')" @click="skip(1)">
      <Icon :path="glyph.next" />
    </button>
    <button v-if="!compact" class="icon-btn mode" :aria-pressed="repeat" :aria-label="tr('Повторять трек', 'Repeat track')" @click="repeat = !repeat">
      <Icon :path="repeat ? glyph.repeatOne : glyph.repeat" />
    </button>
  </div>
</template>

<style>
.transport {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--ctrl-gap, 8px);
  width: 100%;
}
.transport .mode { min-width: 32px; width: var(--mode-w, 40px); flex-shrink: 0; color: var(--muted) }
.transport .mode[aria-pressed=true] { color: var(--accent); background: var(--veil) }
.skip, .play {
  display: grid;
  place-items: center;
  width: var(--ctrl, 60px);
  height: var(--ctrl, 60px);
  color: var(--ink);
  background: color-mix(in srgb, var(--accent) 18%, var(--panel));
  border-radius: 100px;
  transition: background .28s, border-radius .36s var(--spring), transform .28s var(--spring);
}
.play {
  width: calc(var(--ctrl, 60px) * 1.54);
  height: calc(var(--ctrl, 60px) * 1.08);
  background: var(--accent);
  color: var(--on-accent);
}
.skip .icon { width: 46%; max-width: 29px }
.play .icon { width: 45%; max-width: 36px }
.play.playing { border-radius: calc(var(--ctrl, 60px) * .32); background: var(--second) }
/* PixelMotion.kt uses the same two rounded pieces. The SVG paths also work without CSS morphs. */
@supports (d: path("M0 0")) {
  .transport-symbol path {
    transition: d .23s cubic-bezier(.22,.74,.24,1);
    d: path("M7.99,6.95Q7.99,4.99 8.82,5.52L13.92,8.76Q13.92,8.76 13.92,8.76L13.92,15.24Q13.92,15.24 13.92,15.24L8.82,18.48Q7.99,19.01 7.99,17.05ZM12.96,8.16Q12.96,8.16 12.96,8.16L18.16,11.15Q19.01,11.64 19.01,11.74L19.01,12.26Q19.01,12.36 18.16,12.85L12.96,15.84Q12.96,15.84 12.96,15.84Z");
  }
  .playing .transport-symbol path { d: path("M6,6.95Q6,4.99 6.56,4.99L9.45,4.99Q10.01,4.99 10.01,6.95L10.01,17.05Q10.01,19.01 9.45,19.01L6.56,19.01Q6,19.01 6,17.05ZM13.99,6.95Q13.99,4.99 14.55,4.99L17.44,4.99Q18,4.99 18,6.95L18,17.05Q18,19.01 17.44,19.01L14.55,19.01Q13.99,19.01 13.99,17.05Z") }
}
.play[aria-busy=true] { animation: waiting .85s .25s ease-in-out infinite alternate }
@keyframes waiting { to { opacity: .57 } }
@media (hover: hover) {
  .skip:hover, .play:hover { transform: scale(1.055); border-radius: 21px }
}
.skip:active, .play:active { transform: scale(.93) }
</style>
