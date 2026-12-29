<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { glyph } from './icons'
import { tr, ru } from './locale'
import Icon from './Icon.vue'

const screens = import.meta.glob<string>('../../docs/screenshots/1.1.0/*.webp', {
  eager: true, import: 'default', query: '?url',
})
const slides = [
  ['desktop-library', 'Медиатека на компьютере', 'Desktop library'],
  ['desktop-fullscreen', 'Полноэкранный плеер', 'Full-screen player'],
  ['android-home', 'Главная на Android', 'Home on Android'],
  ['android-library', 'Медиатека на Android', 'Library on Android'],
  ['android-player', 'Плеер на Android', 'Player on Android'],
  ['android-lyrics', 'Текст песни на Android', 'Lyrics on Android'],
  ['android-card', 'Карточка трека на Android', 'Track card on Android'],
] as const
const dialog = ref<HTMLDialogElement>()
const current = ref(0)
const visible = ref(false)
const images = computed(() => slides.map(([id, russian, english]) => {
  const language = ru.value && id === 'desktop-fullscreen' ? '' : tr('-ru', '-en')
  return {
    src: screens['../../docs/screenshots/1.1.0/' + id + language + '.webp']!,
    label: tr(russian, english),
  }
}))
const slide = computed(() => images.value[current.value]!)
async function open(i = 0) {
  current.value = i
  visible.value = true
  await nextTick()
  dialog.value?.showModal()
}
function move(step: number) {
  current.value = (current.value + step + slides.length) % slides.length
}
defineExpose({ open })
</script>

<template>
  <div class="exhibit">
    <button class="shots" :aria-label="tr('Посмотреть скриншоты', 'View screenshots')" @click="open()">
      <img class="pc-shot" :src="images[0]!.src" :alt="images[0]!.label" loading="lazy">
      <img class="phone-shot" :src="images[2]!.src" :alt="images[2]!.label" loading="lazy">
      <span><Icon :path="glyph.fullscreen" />{{ tr('Скриншоты', 'Screenshots') }}</span>
    </button>
  </div>
  <dialog ref="dialog" class="gallery" :aria-label="tr('Скриншоты', 'Screenshots')" @close="visible = false"
    @keydown.left.prevent="move(-1)" @keydown.right.prevent="move(1)">
    <Transition name="dialog-view">
      <div v-if="visible" class="gallery-body" @click.self="dialog?.close()">
        <div class="gallery-head">
          <h3 aria-live="polite">{{ slide.label }}</h3>
          <button class="icon-btn" :aria-label="tr('Закрыть', 'Close')" @click="dialog?.close()"><Icon :path="glyph.close" /></button>
        </div>
        <Transition name="panel"><img :key="slide.src" :src="slide.src" :alt="slide.label"></Transition>
        <div class="gallery-nav">
          <button class="icon-btn" :aria-label="tr('Предыдущий снимок', 'Previous screenshot')" @click="move(-1)"><Icon :path="glyph.chevronLeft" /></button>
          <span>{{ current + 1 }} / {{ slides.length }}</span>
          <button class="icon-btn" :aria-label="tr('Следующий снимок', 'Next screenshot')" @click="move(1)"><Icon :path="glyph.chevronRight" /></button>
        </div>
      </div>
    </Transition>
  </dialog>
</template>

<style>
.exhibit { position: relative; min-width: 0 }
.exhibit::before {
  content: ""; position: absolute; inset: -27% -14%;
  background: radial-gradient(ellipse at 38% center, var(--second), transparent 68%); opacity: .24; pointer-events: none;
}
.shots { width: 100%; aspect-ratio: 1.51; position: relative; display: block; border-radius: 22px }
.shots img {
  position: absolute; border-radius: 3% / 5%; border: 1px solid #ffffff25; background: var(--shadow);
  box-shadow: 0 7px 25px #00000029, 0 25px 60px -20px #00000052;
  transition: transform .48s var(--spring);
}
.pc-shot { left: 0; width: 94%; top: 3% }
.shots .phone-shot { right: 0; bottom: 0; width: 22.7%; border-radius: 12% / 5.5%; outline: 4px solid #101524 }
.shots span {
  position: absolute; bottom: -5px; left: 0;
  display: inline-flex; gap: 7px; align-items: center;
  font-weight: 610; color: var(--accent); padding-block: 4px; font-size: .99rem;
}
.shots:hover .phone-shot { transform: translate(-4px, -7px) }
.shots:hover .pc-shot { transform: translateY(-4px) }
.gallery {
  background: #070d18eb; color: #f7fbff; max-width: 100%; width: 100%; max-height: 100%; height: 100%;
  border: none; padding: 0;
}
.gallery::backdrop { background: #0c1726cc }
.gallery-body {
  display: grid; grid-template-rows: auto minmax(0, 1fr) auto; align-items: center; justify-items: center;
  gap: 16px; height: 100%; padding: 19px 3vw;
}
.gallery-head,.gallery-nav { display: flex; align-items: center; gap: 20px }
.gallery-head { width: 100%; justify-content: space-between }
.gallery-head h3 { font-weight: 530; font-size: 1.22rem }
.gallery .icon-btn { background: #ffffff19 }
.gallery .icon-btn:hover { background: #ffffff39 }
.gallery-nav span { font-variant-numeric: tabular-nums }
.gallery img { grid-area: 2 / 1; object-fit: contain; max-height: 100%; border-radius: 12px }
@media (max-width: 760px) {
  .shots span { font-size: .87rem; bottom: -10px }
  .gallery-head h3 { font-size: 1.04rem }
}
</style>
