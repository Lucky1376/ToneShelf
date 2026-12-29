<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  mdiCellphone, mdiChevronLeft, mdiClose, mdiFullscreen, mdiHeart, mdiHeartOutline,
  mdiLaptop, mdiPause, mdiPlay, mdiPlaylistMusic, mdiRepeat, mdiRepeatOnce, mdiShuffleVariant,
  mdiVolumeHigh, mdiVolumeMute, mdiWaveform,
} from '@mdi/js'
import { tr, ru } from './locale'
import { tracks } from './tracks'
import {
  choose, failed, favorites, info, like, liked, playing, repeat, shape, shapes, shuffle,
  toggle, track, volume,
} from './player'
import Icon from './Icon.vue'
import Artwork from './Artwork.vue'
import Timeline from './Timeline.vue'
import Transport from './Transport.vue'
import Lyrics from './Lyrics.vue'

const mobile = defineModel<boolean>({ required: true })
const stage = ref<HTMLDialogElement>()
const expanded = ref(false)
function nextShape() {
  shape.value = shapes[(shapes.indexOf(shape.value) + 1) % shapes.length]!
}
const screen = ref<'art' | 'lyrics' | 'queue'>('art')
const lyrics = 'M14 4H4v16h16V11h-2v7H6V6h8z M8 8h6v2H8zm0 4h4v2H8zm12-9v7.12A2.5 2.5 0 1 1 18 7.67V2h5v3h-3z'
const title = computed(() => {
  if (screen.value === 'lyrics') return tr('Текст', 'Lyrics')
  if (screen.value === 'queue') return tr('Очередь', 'Queue')
  return mobile.value ? tr('Плеер', 'Player') : tr('Сейчас играет', 'Now playing')
})
const likeLabel = computed(() => liked.value ? tr('Убрать из избранного', 'Remove from favorites') : tr('В избранное', 'Add to favorites'))
const shapeLabel = computed(() => tr('Сменить форму обложки', 'Change cover shape'))
let oldVolume = volume.value
function mute() {
  if (volume.value) {
    oldVolume = volume.value
    volume.value = 0
  } else volume.value = oldVolume
}
function open() {
  expanded.value = true
  stage.value?.showModal()
}
watch(mobile, () => { screen.value = 'art' })
defineExpose({ open })
</script>

<template>
  <div class="demo">
    <section class="player" :class="{ android: mobile }" :aria-label="tr('Демоплеер', 'Demo player')">
      <div class="player-head">
        <button v-if="screen !== 'art'" class="icon-btn" :aria-label="tr('К обложке', 'Back to artwork')" @click="screen = 'art'">
          <Icon :path="mdiChevronLeft" />
        </button>
        <span v-else class="meter" :class="{ active: playing }" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></span>
        <span class="player-label">{{ title }}</span>
        <button v-if="!mobile" class="icon-btn" :aria-pressed="screen === 'lyrics'"
          :aria-label="tr('Текст песни', 'Lyrics')" :title="tr('Текст песни', 'Lyrics')" @click="screen = screen === 'lyrics' ? 'art' : 'lyrics'">
          <Icon :path="lyrics" />
        </button>
        <button v-else class="icon-btn" :aria-label="shapeLabel" @click="nextShape">
          <Icon :path="mdiWaveform" />
        </button>
        <button class="icon-btn" :aria-pressed="screen === 'queue'" :aria-label="tr('Очередь', 'Queue')" :title="tr('Очередь', 'Queue')"
          @click="screen = screen === 'queue' ? 'art' : 'queue'"><Icon :path="mdiPlaylistMusic" /></button>
        <button class="icon-btn" :aria-label="tr('На весь экран', 'Full screen')" :title="tr('На весь экран', 'Full screen')" @click="open">
          <Icon :path="mdiFullscreen" />
        </button>
      </div>
      <div class="player-view">
        <button v-if="screen === 'art'" class="player-cover" :aria-label="shapeLabel" :title="shapeLabel"
          @click="nextShape"><Artwork /></button>
        <Lyrics v-else-if="screen === 'lyrics'" />
        <div v-else class="queue">
          <button v-for="(song, i) of tracks" :key="song.id" :aria-current="song === track"
            @click="song === track ? toggle() : choose(i)">
            <img :src="song.cover" alt="">
            <span>{{ song[ru ? 'ru' : 'en'].title }}<small>{{ song[ru ? 'ru' : 'en'].artist }}</small></span>
            <Icon v-if="favorites.has(song.id)" :path="mdiHeart" />
            <Icon :path="song === track && playing ? mdiPause : mdiPlay" />
          </button>
        </div>
      </div>
      <div class="track-meta">
        <div aria-live="polite" aria-atomic="true">
          <strong>{{ info.title }}</strong>
          <span>{{ info.artist }}</span>
        </div>
        <button v-if="mobile" class="icon-btn" :aria-label="tr('Текст песни', 'Lyrics')" :aria-pressed="screen === 'lyrics'"
          @click="screen = screen === 'lyrics' ? 'art' : 'lyrics'"><Icon :path="lyrics" /></button>
        <button v-else class="icon-btn like" :aria-pressed="liked" :aria-label="likeLabel" :title="likeLabel" @click="like">
          <Icon :path="liked ? mdiHeart : mdiHeartOutline" />
        </button>
      </div>
      <Timeline :bars="mobile" />
      <Transport :compact="mobile" />
      <div v-if="mobile" class="android-modes">
        <button :aria-label="tr('Перемешать', 'Shuffle')" :aria-pressed="shuffle" @click="shuffle = !shuffle"><Icon :path="mdiShuffleVariant" /></button>
        <button :aria-label="tr('Повторять трек', 'Repeat track')" :aria-pressed="repeat" @click="repeat = !repeat"><Icon :path="repeat ? mdiRepeatOnce : mdiRepeat" /></button>
        <button :aria-label="likeLabel" :aria-pressed="liked" @click="like"><Icon :path="liked ? mdiHeart : mdiHeartOutline" /></button>
      </div>
      <div v-else class="volume">
        <button class="icon-btn" :aria-label="volume ? tr('Выключить звук', 'Mute') : tr('Включить звук', 'Unmute')" @click="mute">
          <Icon :path="volume ? mdiVolumeHigh : mdiVolumeMute" />
        </button>
        <input v-model.number="volume" type="range" min="0" max="1" step=".01" :aria-label="tr('Громкость', 'Volume')"
          :style="{ '--volume': volume * 100 + '%' }">
        <span>{{ Math.round(volume * 100) }}%</span>
      </div>
      <p v-if="failed" class="audio-error" role="alert">{{ tr('Не удалось загрузить трек. Попробуйте ещё раз.', 'Couldn’t load the track. Try again.') }}</p>
    </section>
    <div class="view-switch segments" role="group" :aria-label="tr('Вид плеера', 'Player layout')">
      <button :aria-pressed="!mobile" @click="mobile = false"><Icon :path="mdiLaptop" />{{ tr('Компьютер', 'Desktop') }}</button>
      <button :aria-pressed="mobile" @click="mobile = true"><Icon :path="mdiCellphone" />Android</button>
    </div>
  </div>

  <dialog ref="stage" class="stage" :aria-label="tr('Полноэкранный плеер', 'Full-screen player')" @close="expanded = false">
    <div v-if="expanded" class="stage-body">
      <div class="stage-top">
        <span class="brand"><img src="/mark.svg" alt="">ToneShelf</span>
        <button class="icon-btn" :aria-label="tr('Закрыть', 'Close')" autofocus @click="stage?.close()"><Icon :path="mdiClose" /></button>
      </div>
      <div class="stage-main">
        <div class="stage-art">
          <Artwork />
          <div class="track-meta"><div><strong>{{ info.title }}</strong><span>{{ info.artist }}</span></div></div>
        </div>
        <Lyrics />
      </div>
      <div class="stage-controls">
        <Timeline :bars="mobile" />
        <Transport />
      </div>
    </div>
  </dialog>
</template>

<style>
.demo {
  display: grid;
  justify-items: center;
  align-content: center;
  gap: 20px;
  min-width: 0;
  --disc: clamp(246px, min(34svh, 26vw), 346px);
  --card-pad: clamp(18px, 2.6vh, 26px);
}
.player {
  --ctrl: clamp(49px, 7vh, 60px);
  --card: calc(var(--disc) + 100px);
  width: min(100%, var(--card));
  padding: 14px var(--card-pad) 11px;
  border-radius: 40px;
  background: color-mix(in srgb, var(--panel) 94%, transparent);
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--ink) 13%, transparent), 0 30px 80px -24px #01081794;
  transition: background .5s, width .45s var(--spring), border-radius .4s;
}
.player-head, .track-meta, .volume, .android-modes { display: flex; align-items: center }
.player-head { min-height: 40px; margin-right: -6px }
.player-head .icon-btn { width: 39px; height: 39px }
.player-label { margin-right: auto; font-size: .99rem; font-weight: 650; letter-spacing: -.025em }
.meter { display: inline-flex; gap: 2.5px; align-items: center; margin-right: 10px; height: 23px; color: var(--accent) }
.meter i { width: 2.5px; height: 7px; background: currentColor; border-radius: 4px }
.meter i:nth-child(2) { height: 14px; animation-delay: -.72s }
.meter i:nth-child(3) { height: 20px; animation-delay: -.37s }
.meter i:nth-child(4) { height: 13px; animation-delay: -.59s }
.meter i:nth-child(5) { animation-delay: -.29s }
.meter.active i { animation-name: levels; animation-duration: .53s; animation-timing-function: ease-in-out; animation-iteration-count: infinite; animation-direction: alternate }
@keyframes levels { from { height: 4px } to { height: 20px } }
.player-view {
  height: var(--disc);
  display: grid;
  place-items: center;
  margin: clamp(10px, 1.65svh, 19px) auto clamp(16px, 2.2svh, 24px);
}
.player-cover { width: min(100%, var(--disc)); border-radius: 25% }
.player-cover:active { scale: .975 }
.track-meta { gap: 8px; justify-content: space-between }
.track-meta strong { display: block; font-size: clamp(1.34rem, 1.65vw, 1.62rem); letter-spacing: -.038em; font-weight: 735; line-height: 1.19 }
.track-meta span { display: block; margin-top: 4px; color: var(--muted); font-size: 1rem; line-height: 1.25 }
.track-meta .icon-btn { flex: 0 0 42px; margin-right: -4px }
.like .icon { width: 26px; transition: transform .39s var(--spring) }
.like[aria-pressed=true] .icon { transform: scale(1.05) }
.player .timeline { margin: 8px 0 12px }
.volume { gap: 8px; font-size: .8rem; color: var(--muted); margin: 9px 5px 0 -7px }
.volume .icon-btn { width: 36px; height: 36px }
.volume .icon { width: 19px }
.volume span { text-align: right; min-width: 43px; font-weight: 600 }
.volume input {
  cursor: pointer;
  height: 32px;
  appearance: none;
  flex: 1;
  width: 40px;
  margin: 0;
  background: linear-gradient(to right, currentColor 0 var(--volume), var(--veil) var(--volume)) center / 100% 6px no-repeat;
  color: var(--muted);
  accent-color: var(--accent);
}
.volume input::-webkit-slider-thumb { appearance: none; width: 4px; height: 20px; background: var(--ink); border-radius: 4px; box-shadow: 0 0 0 3px var(--panel) }
.volume input::-moz-range-thumb { border: none; width: 4px; height: 20px; background: var(--ink); border-radius: 4px }
.queue {
  height: 100%; width: 100%; display: grid; gap: 4px; grid-template-rows: repeat(5, minmax(44px, 1fr));
  overflow-y: auto; overscroll-behavior: contain; scrollbar-width: thin;
}
.queue button {
  display: flex; align-items: center; gap: 9px; text-align: start;
  background: var(--veil); border-radius: 12px; padding: 2px 12px 2px 6px;
  font-size: .92rem; font-weight: 630; letter-spacing: -.02em;
}
.queue span { margin-right: auto }
.queue button:focus-visible { outline-offset: -2px }
.queue small { display: block; margin-top: 2px; opacity: .8; font-weight: 480 }
.queue img { width: min(38px, 10vw); aspect-ratio: 1; border-radius: 10px }
.queue button[aria-current=true] { border-radius: 50px; color: var(--on-accent); background: var(--accent) }
.queue button[aria-current=true] img { border-radius: 50% }
.queue button:hover { box-shadow: inset 0 0 0 2px var(--accent) }
.audio-error { color: var(--ink); text-align: center; font-size: .9rem; margin: 10px 0 }
.player.android { --card: calc(var(--disc) + 54px); border-radius: 36px; padding: 14px 18px 17px; --ctrl: clamp(47px, 6.4vh, 60px) }
.android .player-head { gap: 5px; margin-right: 0 }
.android .icon-btn { background: color-mix(in srgb, var(--ink) 10%, transparent) }
.android .skip { background: var(--accent); color: var(--on-accent); width: calc(1.24 * var(--ctrl)) }
.android .play { background: var(--second); border-radius: 23px; width: calc(1.65 * var(--ctrl)); height: var(--ctrl) }
.android .play.playing { border-radius: 14px }
.android-modes {
  margin: 12px auto 0;
  padding: 4px;
  width: 77%;
  background: color-mix(in srgb, var(--shadow) 66%, var(--panel));
  border-radius: 99px;
  gap: 3px;
  color: white;
}
.android-modes button { height: 34px; background: #ffffff19; border-radius: 7px; flex: 1 }
.android-modes button:first-child { border-radius: 30px 8px 8px 30px }
.android-modes button:last-child { border-radius: 8px 30px 30px 8px }
.android-modes button[aria-pressed=true] { background: var(--second); color: var(--on-accent); border-radius: 30px }
.android-modes button:hover { box-shadow: inset 0 0 0 2px var(--second) }
.android-modes .icon { width: 20px }
.stage { max-width: none; max-height: none; width: 100%; height: 100%; border: 0; padding: 0; background: var(--bg); color: var(--ink) }
.stage[open] .stage-body {
  position: relative; isolation: isolate; overflow: clip; display: grid; grid-template-rows: auto 1fr auto;
  min-height: 100%; padding: 22px 4vw max(24px, env(safe-area-inset-bottom)); gap: 20px;
}
.stage-body::before {
  content: ""; z-index: -1; position: absolute; inset: 0;
  background: var(--picture) center / cover; opacity: .42; filter: blur(7vw); transform: scale(1.22);
}
.stage-top { display: flex; justify-content: space-between; align-items: center }
.stage-top .icon-btn { background: var(--veil) }
.stage-main {
  width: min(100%, 1500px); margin: auto;
  display: grid; grid-template-columns: 39% 54%; gap: 7%;
  align-items: center; justify-items: center;
}
.stage-art { width: min(100%, 54svh) }
.stage-main .lyrics { font-size: clamp(22px,2.1vw,48px); height: 61svh }
.stage-art .track-meta { margin-top: 3.8vh; justify-content: center; text-align: center }
.stage-controls { width: min(100%, 490px); margin: auto; --ctrl: 54px }
.stage-controls .transport { margin-top: 12px }
@media (max-width: 900px) {
  .demo { --disc: clamp(226px, 30vw, 274px); --card-pad: 17px }
  .player { --ctrl: 51px; --mode-w: 32px; --ctrl-gap: 5px }
  .player-label { font-size: .92rem }
}
@media (max-width: 760px) {
  .demo { --disc: min(70vw, 286px); gap: 14px; width: 100% }
  .player { width: min(100%, 382px); --ctrl: 54px; border-radius: 30px }
  .player-view { margin: 8px 0 17px }
  .stage-main { display: flex; flex-direction: column; gap: 4svh; justify-content: center }
  .stage-art { display: flex; align-items: center; gap: 16px; width: 100%; justify-content: center }
  .stage-art .track-meta { margin: 0; text-align: start }
  .stage-art .artwork { width: min(26vw, 114px) }
  .stage-main .lyrics { height: min(42svh, 24rem); font-size: clamp(19px, 5vw, 24px) }
}
@media (min-width: 570px) and (max-height: 710px) {
  .stage[open] .stage-body { height: 100%; padding-block: 6px max(12px,env(safe-area-inset-bottom)); gap: 7px }
  .stage-main {
    display: grid; grid-template-columns: 36% 57%; height: 100%; min-height: 0;
    gap: 7%; max-width: 1120px;
  }
  .stage-art { display: block; width: min(100%, calc(100svh - 212px)) }
  .stage-art .artwork { width: 100% }
  .stage-art .track-meta { margin-top: 10px; text-align: center }
  .stage-art .track-meta strong { font-size: 1.13rem }
  .stage-art .track-meta span { margin-top: 1px; font-size: .92rem }
  .stage-main .lyrics { height: 100%; font-size: clamp(17px,2.4vw,27px) }
  .stage-controls {
    display: grid; grid-template-columns: 1fr minmax(247px,42%); align-items: center;
    width: min(97%,890px); gap: 5%; --ctrl: 46px; --mode-w: 32px; --ctrl-gap: 4px;
  }
  .stage-controls .transport { margin: 0 }
}
@media (max-width: 569px) and (max-height: 675px) {
  .stage[open] .stage-body { padding-block: 8px max(14px,env(safe-area-inset-bottom)); gap: 9px }
  .stage-main .lyrics { height: min(42svh, calc(100svh - 330px)); min-height: 6em }
}
@media (max-width: 395px) {
  .player-head .icon-btn { width: 34px; height: 36px }
  .meter { margin-right: 6px }
  .player, .stage-controls { --ctrl-gap: 3px; --mode-w: 34px; --ctrl: 48px }
  .player-view .lyrics { font-size: 17px }
}
</style>
