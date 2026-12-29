<script setup lang="ts">
import { info, playing, shape, track } from './player'
</script>

<template>
  <div class="artwork" :class="[shape, { live: playing }]">
    <img :key="track.id" :src="track.cover" :alt="info.title" draggable="false">
  </div>
</template>

<style>
.artwork {
  position: relative;
  aspect-ratio: 1;
  isolation: isolate;
  --cut: url(#flower);
  --round: 0;
}
.round { --cut: none; --round: 17% }
.circle { --cut: none; --round: 50% }
.clover { --cut: url(#clover) }
.artwork img, .artwork::before, .artwork::after {
  width: 100%;
  height: 100%;
  object-fit: cover;
  clip-path: var(--cut);
  border-radius: var(--round);
  transition: border-radius .4s var(--spring);
}
.artwork::before, .artwork::after {
  content: "";
  position: absolute;
  inset: 0;
  z-index: -1;
  background: var(--accent);
  opacity: .18;
  transform: rotate(5deg) scale(1.015);
}
.artwork::after {
  background: var(--second);
  transform: rotate(-6deg) scale(1.015);
  opacity: .12;
}
.artwork.live::before { animation: bloom calc(var(--beat) * 4) ease-in-out infinite alternate }
.artwork.live::after { animation: bloom calc(var(--beat) * 3) ease-in-out infinite alternate-reverse }
.artwork img { animation: reveal .5s var(--spring) }
.artwork.live img { animation: reveal .5s var(--spring), pulse var(--beat) ease-out infinite }
@keyframes pulse {
  0%, 100% { transform: scale(1) }
  20% { transform: scale(1.014) }
}
@keyframes bloom {
  0% { transform: rotate(-5deg) scale(1.025) }
  100% { transform: rotate(23deg) scale(1.07) }
}
@keyframes reveal {
  from { opacity: .15; scale: .947 }
}
</style>
