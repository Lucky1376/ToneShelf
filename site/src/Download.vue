<script setup lang="ts">
import { computed, ref } from 'vue'
import { mdiArrowTopRight, mdiChevronDown, mdiDownload } from '@mdi/js'
import { tr } from './locale'
import { downloads, platforms, files, release, version, type Platform } from './release'
import Icon from './Icon.vue'

const system = defineModel<Platform>({ required: true })
defineProps<{ icons: Record<Platform, string> }>()
const arch = ref<'amd64' | 'arm64'>(/arm64|aarch64/i.test(navigator.userAgent) ? 'arm64' : 'amd64')
const packages = computed(() => {
  if (system.value === 'Linux') return downloads.Linux.filter(entry => entry.arch === arch.value)
  return downloads[system.value]
})
const messages = computed(() => ({
  Windows: tr('Windows 10 или 11, x64, от 8 ГБ ОЗУ', 'Windows 10 or 11, x64, 8 GB RAM or more'),
  Linux: tr('Выберите архитектуру процессора и формат для своего дистрибутива.', 'Choose your processor architecture and a format for your distribution.'),
  Android: tr('Android 11 или новее. Для большинства современных телефонов подходит arm64-v8a.', 'Android 11 or later. Most modern phones use arm64-v8a.'),
}))
const hints = computed<Record<string, string>>(() => ({
  EXE: tr('Установщик', 'Installer'),
  MSI: tr('Пакет Windows', 'Windows package'),
  ZIP: tr('Без установки', 'Portable'),
  AppImage: tr('Без установки', 'Portable'),
  DEB: 'Debian / Ubuntu',
  RPM: 'Fedora',
}))
</script>

<template>
  <section id="download" class="downloads">
    <div class="wrap">
      <h2>{{ tr('Скачать ToneShelf', 'Download ToneShelf') }}</h2>
      <div class="segments" role="group" :aria-label="tr('Платформа', 'Platform')">
        <button v-for="name in platforms" :key="name" :aria-pressed="system === name" @click="system = name">
          <Icon :path="icons[name]" />{{ name }}
        </button>
      </div>
      <p class="requirements" aria-live="polite">{{ messages[system] }}</p>
      <div v-if="system === 'Linux'" class="arch" role="group" :aria-label="tr('Архитектура', 'Architecture')">
        <button :aria-pressed="arch === 'amd64'" @click="arch = 'amd64'">x86-64</button>
        <button :aria-pressed="arch === 'arm64'" @click="arch = 'arm64'">ARM64</button>
      </div>
      <div class="packages">
        <a v-for="item of packages" :key="item.name" :href="files + item.name" :title="item.name">
          <Icon :path="mdiDownload" />
          <span>{{ item.label }}<small>{{ system === 'Android' && 'arch' in item ? item.arch : hints[item.label] }}</small></span>
        </a>
      </div>
      <details class="install" :key="system">
        <summary>
          {{ system === 'Linux' ? tr('Какой пакет выбрать?', 'Which package do I need?') : tr('Как обновиться с 1.0.0?', 'Upgrading from 1.0.0?') }}
          <Icon :path="mdiChevronDown" />
        </summary>
        <p v-if="system === 'Windows'">{{ tr(
          'Закройте ToneShelf через значок в трее. Скачайте и один раз запустите EXE или MSI вручную. Дальше обновления можно запускать из плеера. Если пользуетесь переносной версией, распакуйте ZIP в новую папку.',
          'Quit ToneShelf from the system tray, then download and run the EXE or MSI manually once. Future updates can start inside the app. For the portable edition, extract the ZIP into a new folder.',
        ) }}</p>
        <p v-else-if="system === 'Android'">{{ tr(
          'Выберите ту же архитектуру, что и при первой установке. Сборку 10101 можно установить поверх 1.0.0 или первой 1.1.0. Удалять приложение не нужно.',
          'Choose the same architecture as your original install. Install build 10101 over 1.0.0 or the first 1.1.0 without removing the app.',
        ) }}</p>
        <p v-else>{{ tr(
          'Для Debian и Ubuntu выберите DEB, для Fedora — RPM. Чтобы запустить плеер без установки, разрешите запуск AppImage или распакуйте ZIP в отдельную папку.',
          'Choose DEB for Debian or Ubuntu, or RPM for Fedora. To run without installing, mark the AppImage as executable or extract the ZIP into its own folder.',
        ) }}</p>
      </details>
      <div class="notes">
        <a :href="release">{{ tr('Что нового в ', 'What’s new in ') + version }}<Icon :path="mdiArrowTopRight" /></a>
        <a :href="files + 'SHA256SUMS'">{{ tr('Контрольные суммы', 'Checksums') }}<Icon :path="mdiArrowTopRight" /></a>
      </div>
    </div>
  </section>
</template>

<style>
.downloads { position: relative; isolation: isolate; text-align: center; padding-block: clamp(62px, 7vw, 115px) }
.downloads::before, .downloads::after { content: ""; position: absolute; inset: 0; z-index: -1 }
.downloads::before {
  background: var(--landscape) center 66% / cover; opacity: .43;
}
.downloads::after { background: linear-gradient(var(--bg),transparent 42% 70%,var(--bg)) }
.light .downloads::before { opacity: .24 }
.downloads .segments { margin: 35px auto 0; background: var(--panel) }
.downloads .segments button { height: 45px; font-size: 1.05rem; padding: 0 23px }
.requirements { font-size: 1.07rem; color: var(--ink); margin: 24px auto; max-width: 52ch; text-wrap: balance; line-height: 1.48 }
.arch, .notes, .packages { display: flex; align-items: center; gap: 12px; justify-content: center; flex-wrap: wrap }
.arch { gap: 6px; margin: -5px 0 25px }
.arch button { height: 40px; padding: 0 18px; border-radius: 30px; background: var(--panel); font-weight: 580 }
.arch button[aria-pressed=true] { color: var(--on-accent); background: var(--second) }
.packages a {
  display: flex; align-items: center; gap: 15px; text-align: left;
  border-radius: 25px; padding: 17px 26px; min-width: 198px; color: var(--ink);
  background: var(--panel); box-shadow: inset 0 0 0 1px var(--veil);
  transition: transform .34s var(--spring), border-radius .28s;
}
.packages a:first-child { color: var(--on-accent); background: var(--accent) }
.packages a:hover { transform: translateY(-4px); border-radius: 34px }
.packages .icon { width: 28px }
.packages span { font-size: 1.2rem; font-weight: 680 }
.packages small { display: block; font-size: .9rem; font-weight: 510; margin-top: 1px }
.install { width: min(100%, 550px); margin: 22px auto 0 }
.install summary {
  display: inline-flex; gap: 7px; align-items: center; padding: 9px;
  list-style: none; font-size: 1.05rem; font-weight: 570;
}
.install summary::-webkit-details-marker { display: none }
.install[open] .icon { transform: rotate(180deg) }
.install summary:hover { color: var(--accent) }
.install p { font-size: 1rem; text-wrap: pretty; line-height: 1.46; padding: 17px 19px; border-radius: 22px; background: var(--panel) }
.notes { margin-top: 15px; gap: 28px }
.notes a { display: inline-flex; gap: 4px; align-items: center; padding: 8px 0; font-weight: 535; letter-spacing: -.01em }
.notes a:hover { color: var(--accent) }
.notes .icon { width: 17px }
@media (max-width: 970px) {
  .packages { max-width: 610px; margin: auto }
}
@media (max-width: 760px) {
  .downloads .segments { margin-top: 26px; gap: 0; padding: 3px }
  .downloads .segments button { padding: 0 11px; height: 41px; font-size: .925rem; gap: 5px }
  .downloads .segments .icon { width: 18px }
  .packages { gap: 9px; display: grid; grid-template-columns: repeat(auto-fit,minmax(141px,1fr)); max-width: 440px }
  .packages a { padding: 12px 9px; border-radius: 20px; min-width: 0; gap: 7px; justify-content: center }
  .packages a:first-child:nth-last-child(3) { grid-column: 1/-1 }
  .packages .icon { width: 22px }
  .packages small { font-size: .79rem }
  .packages span { font-size: 1.04rem }
  .requirements { font-size: .97rem; margin-block: 20px }
  .notes { gap: 0 17px; font-size: .91rem; margin-top: 20px }
}
@media (max-width: 365px) {
  .downloads .segments button { font-size: .9rem; padding: 0 9px }
  .downloads .segments .icon { display: none }
}
</style>
