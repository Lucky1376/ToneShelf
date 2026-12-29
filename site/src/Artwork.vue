<script setup lang="ts">
import { cut, info, playing, shape, track } from './player'
import { desktopCovers } from './shapes'

defineProps<{ disc?: boolean }>()
const circle = desktopCovers.find(c => c.id === 'circle')!.cut
</script>

<template>
  <div class="artwork" :data-shape="shape" :class="{ live: playing, disc }" :style="{ '--cut': disc ? circle : cut }">
    <div class="cover-mask">
      <Transition name="fade-picture">
        <img :key="track.id" :src="track.cover" :alt="info.title" draggable="false">
      </Transition>
    </div>
  </div>
</template>

<style>
.artwork {
  position: relative;
  aspect-ratio: 1;
  isolation: isolate;
  overflow: clip;
  overflow-clip-margin: 4px;
  --motion: paused;
}
.artwork.live { --motion: running }
.cover-mask, .artwork::before, .artwork::after {
  position: absolute;
  inset: 0;
  clip-path: var(--cut);
  transition: clip-path .48s cubic-bezier(.2,.82,.22,1), scale .48s cubic-bezier(.2,.82,.22,1),
    opacity .3s, background-color .46s;
}
.artwork::before, .artwork::after {
  content: "";
  background: var(--accent);
  opacity: .18;
  animation: bloom 3.2s ease-in-out infinite alternate var(--motion);
}
.artwork::after {
  background: var(--second);
  animation-direction: alternate-reverse;
  animation-duration: 2.7s;
  opacity: .14;
}
/* Rotated square corners need more room than the disc. Tuck both layers under the cover. */
.artwork:is([data-shape=square], [data-shape=round], [data-shape=squircle], .disc)::before,
.artwork:is([data-shape=square], [data-shape=round], [data-shape=squircle], .disc)::after {
  scale: .82;
  opacity: 0;
}
.cover-mask { animation: pulse var(--beat) ease-out infinite var(--motion) }
.cover-mask img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover }
.player-cover .cover-mask::after {
  content: ""; position: absolute; inset: 0; background: var(--picture) center / cover;
  opacity: 0; transition: opacity .14s; animation: spin-disc 11.52s linear infinite paused;
}
.disc .cover-mask::after { opacity: 1; transition-delay: .32s; animation-play-state: var(--motion) }
@keyframes spin-disc { to { transform: rotate(1turn) } }
@keyframes pulse {
  0%, 100% { transform: scale(1) }
  20% { transform: scale(1.014) }
}
@keyframes bloom {
  0% { transform: rotate(-6deg) scale(1.014) }
  100% { transform: rotate(9deg) scale(1.019) }
}
</style>
