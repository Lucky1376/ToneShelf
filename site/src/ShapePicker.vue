<script setup lang="ts">
import { covers, mobile, shape } from './player'
import { tr } from './locale'

defineEmits<{ select: [] }>()
const names = {
  round: ['Скруглённая', 'Rounded'], square: ['Квадрат', 'Square'], circle: ['Круг', 'Circle'],
  flower: ['Цветок', 'Flower'], squircle: ['Суперэллипс', 'Squircle'], diamond: ['Ромб', 'Diamond'],
  clover: ['Клевер', 'Clover'], star: ['Звезда', 'Star'], capsule: ['Капсула', 'Capsule'],
} as const
</script>

<template>
  <div class="shape-picker" :class="{ 'phone-shapes': mobile }" role="group" :aria-label="tr('Форма обложки', 'Cover shape')">
    <button v-for="cover in covers" :key="cover.id" :aria-pressed="cover.id === shape"
      @click="shape = cover.id; $emit('select')">
      <span :style="{ clipPath: cover.cut }"></span>{{ tr(names[cover.id][0], names[cover.id][1]) }}
    </button>
  </div>
</template>

<style>
.shape-picker {
  width: min(100%, 410px);
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 5px;
  container-type: inline-size;
}
.shape-picker button {
  display: grid;
  justify-items: center;
  align-content: center;
  gap: 5px;
  min-height: 52px;
  padding: 6px 0;
  background: color-mix(in srgb, var(--ink) 9%, transparent);
  font-weight: 580;
  font-size: clamp(.65rem, 3.65cqw, .85rem);
  border-radius: 12px;
  transition: background-color .28s, color .28s, border-radius .38s var(--spring), transform .28s var(--spring);
}
.shape-picker button:first-child { border-top-left-radius: 26px }
.shape-picker button:nth-child(3) { border-top-right-radius: 26px }
.phone-shapes button:nth-child(4), .shape-picker button:nth-child(7) { border-bottom-left-radius: 26px }
.phone-shapes { grid-template-columns: repeat(6, minmax(0, 1fr)) }
.phone-shapes button { grid-column: span 2 }
.phone-shapes button:nth-child(n + 4) { grid-column: span 3 }
.shape-picker button:last-child { border-bottom-right-radius: 26px }
.shape-picker button[aria-pressed=true] { border-radius: 40px; background: var(--accent); color: var(--on-accent) }
.shape-picker span { width: clamp(20px, 7cqw, 28px); aspect-ratio: 1; background: currentColor }
.shape-picker button:hover { box-shadow: inset 0 0 0 2px var(--accent) }
.shape-picker button:active { transform: scale(.94) }
</style>
