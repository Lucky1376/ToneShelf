<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import {
  mdiAndroid, mdiArrowDown, mdiArrowTopRight, mdiChevronDown, mdiClose, mdiDownload,
  mdiGithub, mdiLinux, mdiMenu, mdiMicrosoftWindows, mdiTranslate, mdiWeatherNight, mdiWhiteBalanceSunny,
} from '@mdi/js'
import { tr, toggleLanguage, ru } from './locale'
import { detectPlatform, downloads, files, platforms, repo, type Platform } from './release'
import { choose, info, playing, toggle, track } from './player'
import { tracks } from './tracks'
import Icon from './Icon.vue'
import Player from './Player.vue'
import Showcase from './Showcase.vue'
import Download from './Download.vue'
import Transport from './Transport.vue'

const detected = detectPlatform(navigator.userAgent)
const platform = ref<Platform>(detected ?? 'Windows')
const mobile = ref(detected === 'Android' || /iPhone|iPad|iPod/.test(navigator.userAgent) || window.innerWidth <= 760)
const light = ref(false)
const icons = { Windows: mdiMicrosoftWindows, Linux: mdiLinux, Android: mdiAndroid }
const menu = ref<'nav' | 'versions'>()
const hero = ref<HTMLElement>()
const player = ref<InstanceType<typeof Player>>()
const dock = ref(false)
const nav = computed(() => [
  ['#player', tr('Плеер', 'Player')], ['#features', tr('Возможности', 'Features')],
  ['#about', tr('О проекте', 'About')], ['#download', tr('Скачать', 'Download')],
])
const getLabel = computed(() => {
  if (!detected) return tr('Скачать ToneShelf', 'Download ToneShelf')
  return tr('Скачать для ', 'Download for ') + detected
})
const backdrop = ref(track.value.scene)
watch(track, async selected => {
  // Keep the previous scene until the next image can be painted.
  const image = new Image()
  image.src = selected.scene
  try {
    await image.decode()
    if (selected === track.value) backdrop.value = selected.scene
  } catch {
    // A missing landscape must not interrupt playback.
  }
})
const theme = computed(() => ({
  '--color': track.value.accent,
  '--dark': track.value.light,
  '--alt': track.value.secondary,
  '--beat': 60 / track.value.bpm + 's',
  '--landscape': 'url("' + new URL(backdrop.value, document.baseURI).href + '")',
  '--picture': 'url("' + new URL(track.value.cover, document.baseURI).href + '")',
}))
const nightLabel = computed(() => light.value ? tr('Тёмная тема', 'Dark theme') : tr('Светлая тема', 'Light theme'))

function closeOutside(event: Event) {
  if (!(event.target as Element).closest('.popup-holder')) menu.value = undefined
}
function shortcuts(event: KeyboardEvent) {
  if (event.key === 'Escape') menu.value = undefined
  if (event.code === 'Space' && !event.repeat && event.target === document.body) {
    event.preventDefault()
    toggle()
  }
}
function selectVersion(item: Platform) {
  menu.value = undefined
  platform.value = item
}
const observer = new IntersectionObserver(([entry]) => { dock.value = !entry!.isIntersecting })
onMounted(() => {
  observer.observe(hero.value!)
  document.addEventListener('keydown', shortcuts)
  document.addEventListener('click', closeOutside)
  document.addEventListener('focusin', closeOutside)
})
onUnmounted(() => {
  observer.disconnect()
  document.removeEventListener('keydown', shortcuts)
  document.removeEventListener('click', closeOutside)
  document.removeEventListener('focusin', closeOutside)
})
</script>

<template>
  <div class="page" :class="{ light }" :style="theme">
    <svg class="masks" width="0" height="0" aria-hidden="true">
      <defs>
        <clipPath id="flower" clipPathUnits="objectBoundingBox">
          <path d="M.41 .038 Q.5 -.033 .59 .038 Q.63 .07 .685 .064 Q.814 .05 .839 .166 Q.85 .227 .914 .258 Q1.025 .31 .979 .433 Q.95 .5 .979 .567 Q1.025 .69 .914 .742 Q.85 .773 .839 .834 Q.814 .95 .685 .936 Q.63 .93 .59 .962 Q.5 1.033 .41 .962 Q.37 .93 .315 .936 Q.186 .95 .161 .834 Q.15 .773 .086 .742 Q-.025 .69 .021 .567 Q.05 .5 .021 .433 Q-.025 .31 .086 .258 Q.15 .227 .161 .166 Q.186 .05 .315 .064 Q.37 .07 .41 .038Z"/>
        </clipPath>
        <clipPath id="clover" clipPathUnits="objectBoundingBox">
          <path d="M.5 .082 C.83 -.17 1.17 .17 .918 .5 C1.17 .83 .83 1.17 .5 .918 C.17 1.17 -.17 .83 .082 .5 C-.17 .17 .17 -.17 .5 .082Z" />
        </clipPath>
      </defs>
    </svg>
    <a class="skip-main" href="#features">{{ tr('К возможностям', 'Skip to features') }}</a>
    <main>
      <section id="player" ref="hero" class="opening">
        <div class="sky" aria-hidden="true">
          <Transition name="scene"><img :key="backdrop" :src="backdrop" alt="" fetchpriority="high"></Transition>
        </div>
        <header class="top wrap">
          <a class="brand" href="#player" rel="home"><img src="/mark.svg" alt="">ToneShelf</a>
          <div class="popup-holder navigation">
            <button class="icon-btn burger" :aria-label="tr('Меню', 'Menu')" :aria-expanded="menu === 'nav'" aria-controls="sections"
              @click="menu = menu === 'nav' ? undefined : 'nav'"><Icon :path="menu === 'nav' ? mdiClose : mdiMenu" /></button>
            <nav id="sections" :class="{ expanded: menu === 'nav' }">
              <a v-for="[href, label] in nav" :key="href" :href="href" @click="menu = undefined">{{ label }}</a>
            </nav>
          </div>
          <div class="utilities">
            <button class="icon-btn theme" :aria-label="nightLabel" :title="nightLabel" @click="light = !light">
              <Icon :path="light ? mdiWeatherNight : mdiWhiteBalanceSunny" />
            </button>
            <button class="language" :aria-label="tr('Switch to English', 'Переключить на русский')" :title="tr('English', 'Русский')" @click="toggleLanguage">
              <Icon :path="mdiTranslate" />{{ tr('RU', 'EN') }}
            </button>
            <a class="git" :href="repo" target="_blank" rel="noopener" aria-label="GitHub">
              <Icon :path="mdiGithub" /><span>GitHub</span>
            </a>
          </div>
        </header>
        <div class="intro wrap">
          <div class="pitch">
            <h1>ToneShelf<svg aria-hidden="true" viewBox="0 0 76 72" fill="currentColor">
              <path d="M29 5C33 26 35 28 54 32C35 36 33 39 29 59C25 39 22 36 3 32C22 28 25 26 29 5Z" />
              <path d="M60 0Q62 12 74 14Q62 16 60 28Q58 16 46 14Q58 12 60 0Z" fill="var(--second)" />
              <path d="M56 47Q58 56 66 58Q58 60 56 69Q54 60 46 58Q54 56 56 47Z" />
            </svg></h1>
            <p class="subtitle">{{ tr('Музыкальный плеер с открытым кодом', 'An open-source music player') }}<br>{{ tr('для Windows, Linux и Android.', 'for Windows, Linux and Android.') }}</p>
            <div class="actions">
              <div class="split popup-holder">
                <a class="cta" :href="detected === 'Windows' ? files + downloads.Windows[0]!.name : '#download'"
                  @click="selectVersion(detected ?? platform)">
                  <Icon :path="detected ? icons[detected] : mdiDownload" />{{ getLabel }}
                </a>
                <button class="more" :aria-label="tr('Другие версии', 'Other versions')" :aria-expanded="menu === 'versions'"
                  aria-controls="versions" @click="menu = menu === 'versions' ? undefined : 'versions'">
                  <Icon :path="mdiChevronDown" />
                </button>
                <div v-if="menu === 'versions'" id="versions" class="popup">
                  <a v-for="item of platforms" :key="item" href="#download" @click="selectVersion(item)">
                    <Icon :path="icons[item]" />{{ item }}<Icon :path="mdiArrowDown" />
                  </a>
                </div>
              </div>
              <a class="other" href="#download">{{ tr('Все платформы', 'All platforms') }}<Icon :path="mdiArrowTopRight" /></a>
            </div>
            <div class="samples" role="group" :aria-label="tr('Демотреки', 'Demo tracks')">
              <p>{{ tr('Попробуйте плеер', 'Try the player') }}</p>
              <div class="strip">
                <button v-for="(song, i) of tracks" :key="song.id" :aria-pressed="track === song"
                  :aria-label="(track === song && playing ? tr('Пауза', 'Pause') : tr('Слушать', 'Play')) + ' · ' + song[ru ? 'ru' : 'en'].title"
                  :title="song[ru ? 'ru' : 'en'].title" @click="track === song ? toggle() : choose(i)">
                  <img :src="song.cover" alt="">
                  <span v-if="track === song && playing" class="meter active" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></span>
                </button>
              </div>
            </div>
          </div>
          <Player ref="player" v-model="mobile" />
        </div>
        <a class="down" href="#features" :aria-label="tr('К возможностям', 'Explore features')"><Icon :path="mdiChevronDown" /></a>
      </section>
      <Showcase @expand="player?.open()" />
      <Download v-model="platform" :icons="icons" />
    </main>
    <footer class="wrap">
      <a class="brand" href="#player"><img src="/mark.svg" alt="">ToneShelf</a>
      <a :href="repo + '/blob/toneshelf/LICENSE'">GPL-3.0+</a>
      <a :href="repo + '/issues'">{{ tr('Сообщить об ошибке', 'Report an issue') }}</a>
      <a :href="repo"><Icon :path="mdiGithub" />GitHub</a>
    </footer>
    <Transition>
      <aside v-if="dock && playing" class="dock" :aria-label="tr('Сейчас играет', 'Now playing')">
        <a href="#player"><img :src="track.cover" alt=""><span>{{ info.title }}<small>{{ info.artist }}</small></span></a>
        <Transport compact />
      </aside>
    </Transition>
  </div>
</template>
