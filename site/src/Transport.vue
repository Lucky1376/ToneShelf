<script setup lang="ts">
import { mdiPause, mdiPlay, mdiShuffleVariant, mdiRepeatOnce, mdiRepeat, mdiSkipNext, mdiSkipPrevious, mdiRefresh } from '@mdi/js'
import { failed, loading, playing, repeat, shuffle, skip, toggle } from './player'
import { tr } from './locale'
import Icon from './Icon.vue'
defineProps<{ compact?: boolean }>()
</script>

<template>
  <div class="transport">
    <button v-if="!compact" class="icon-btn mode" :aria-pressed="shuffle" :aria-label="tr('Перемешать', 'Shuffle')" @click="shuffle = !shuffle">
      <Icon :path="mdiShuffleVariant" />
    </button>
    <button class="skip" :aria-label="tr('Предыдущий трек', 'Previous track')" @click="skip(-1)">
      <Icon :path="mdiSkipPrevious" />
    </button>
    <button class="play" :class="{ playing }" :aria-busy="loading"
      :aria-label="failed ? tr('Повторить попытку', 'Retry') : playing || loading ? tr('Пауза', 'Pause') : tr('Воспроизвести', 'Play')" @click="toggle">
      <Icon :path="failed ? mdiRefresh : playing || loading ? mdiPause : mdiPlay" />
    </button>
    <button class="skip" :aria-label="tr('Следующий трек', 'Next track')" @click="skip(1)">
      <Icon :path="mdiSkipNext" />
    </button>
    <button v-if="!compact" class="icon-btn mode" :aria-pressed="repeat" :aria-label="tr('Повторять трек', 'Repeat track')" @click="repeat = !repeat">
      <Icon :path="repeat ? mdiRepeatOnce : mdiRepeat" />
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
.play[aria-busy=true] { animation: waiting .85s .25s ease-in-out infinite alternate }
@keyframes waiting { to { opacity: .57 } }
@media (hover: hover) {
  .skip:hover, .play:hover { transform: scale(1.055); border-radius: 21px }
}
.skip:active, .play:active { transform: scale(.93) }
</style>
