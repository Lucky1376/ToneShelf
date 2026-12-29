<script setup lang="ts">
import { glyph } from './icons'
import { tr } from './locale'
import { mute, volume } from './player'
import Icon from './Icon.vue'
</script>

<template>
  <div class="volume">
    <button class="icon-btn" :aria-label="volume ? tr('Выключить звук', 'Mute') : tr('Включить звук', 'Unmute')" @click="mute">
      <Icon :path="volume ? glyph.volume : glyph.mute" />
    </button>
    <div class="volume-track" :style="{ '--level': volume * 100 + '%' }">
      <div class="volume-rest"></div>
      <input v-model.number="volume" type="range" min="0" max="1" step=".01" :aria-label="tr('Громкость', 'Volume')"
        :aria-valuetext="Math.round(volume * 100) + '%'">
    </div>
    <span aria-hidden="true">{{ Math.round(volume * 100) }}%</span>
  </div>
</template>

<style>
.volume {
  display: grid; align-items: center; grid-template-columns: 28px 1fr 49px;
  column-gap: 9px; color: var(--control); height: 39px;
}
.volume .icon-btn { width: 28px; height: 32px }
.volume .icon { width: 17px }
.volume span {
  border-radius: 24px; background: color-mix(in srgb, currentColor 10%, transparent);
  font-size: .75rem; line-height: 24px; text-align: center; font-weight: 580;
  font-variant-numeric: tabular-nums;
}
.volume-track { position: relative; height: 16px }
.volume-track::before, .volume-rest {
  position: absolute; inset: 0; content: ""; background: currentColor;
  right: min(100%, calc(100% - var(--level) + 8px)); border-radius: 12px 2px 2px 12px;
}
.volume-rest {
  overflow: hidden; background: color-mix(in srgb, currentColor 25%, transparent);
  left: min(100%, calc(var(--level) + 8px)); right: 0; border-radius: 2px 12px 12px 2px;
}
.volume-rest::after {
  content: ""; position: absolute; right: 6px; top: 6px; background: currentColor;
  width: 4px; height: 4px; border-radius: 50%;
}
.volume-track::after {
  content: ""; pointer-events: none; position: absolute; left: var(--level); top: 50%;
  transform: translate(-50%, -50%); height: 38px; width: 4px; border-radius: 2px;
  background: currentColor; transition: width .16s;
}
.volume-track:has(:active)::after { width: 2px }
.volume-track:has(:focus-visible) { outline: 2px solid currentColor; outline-offset: 4px; border-radius: 12px }
.volume-track input {
  cursor: pointer; margin: 0; opacity: 0; position: absolute;
  height: 39px; top: calc(50% - 19.5px); width: calc(100% + 16px); left: -8px;
}
</style>
