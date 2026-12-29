<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { glyph } from './icons'
import { tr, ru } from './locale'
import { tracks } from './tracks'
import {
  choose, covers, failed, favorites, info, like, liked, line, mobile, playing, position,
  repeat, shape, shuffle, toggle, track,
} from './player'
import Icon from './Icon.vue'
import Artwork from './Artwork.vue'
import Timeline from './Timeline.vue'
import Transport from './Transport.vue'
import Lyrics from './Lyrics.vue'
import ShapePicker from './ShapePicker.vue'
import Volume from './Volume.vue'

const stage = ref<HTMLDialogElement>()
const coverButton = ref<HTMLButtonElement>()
const expanded = ref(false)
function nextShape() {
  const options = covers.value
  shape.value = options[(options.findIndex(c => c.id === shape.value) + 1) % options.length].id
}
const screen = ref<'art' | 'lyrics' | 'queue' | 'shapes'>('art')
const compact = computed(() => screen.value === 'lyrics' || screen.value === 'queue')
const otherTracks = computed(() => tracks.filter(song => song !== track.value))
const title = computed(() => {
  if (screen.value === 'lyrics') return tr('Текст', 'Lyrics')
  if (screen.value === 'queue') return tr('Очередь', 'Queue')
  if (screen.value === 'shapes') return tr('Форма обложки', 'Cover shape')
  return mobile.value ? tr('Плеер', 'Player') : tr('Сейчас играет', 'Now playing')
})
const likeLabel = computed(() => liked.value ? tr('Убрать из избранного', 'Remove from favorites') : tr('В избранное', 'Add to favorites'))
const shapeLabel = computed(() => tr('Сменить форму обложки', 'Change cover shape'))
const lyricLabel = computed(() => tr('Текст песни', 'Lyrics'))
const coverLabel = computed(() => compact.value ? tr('К обложке', 'Back to artwork') : shapeLabel.value)
const snippet = computed(() => playing.value || position.value ? info.value.text[line.value] : info.value.title)
async function showCoverPanel(panel: 'art' | 'shapes') {
  screen.value = panel
  await nextTick()
  const cover = coverButton.value
  const focus = panel === 'art' ? cover : cover?.parentElement?.querySelector<HTMLButtonElement>('.shape-picker [aria-pressed=true]')
  focus?.focus({ preventScroll: true })
}
function toggleLyrics() {
  screen.value = screen.value === 'lyrics' ? 'art' : 'lyrics'
}
async function open() {
  expanded.value = true
  await nextTick()
  stage.value?.showModal()
}
defineExpose({ open })
</script>

<template>
  <div class="demo">
    <div class="player-frame" :class="{ phone: mobile }" @keydown.esc="showCoverPanel('art')">
      <Transition name="fold">
        <div v-if="!mobile" class="capsule-row">
          <div class="capsule">
            <button class="snippet" :aria-label="lyricLabel + ' · ' + snippet" @click="toggleLyrics">
              <Icon :path="glyph.music" />
              <span class="roll"><Transition name="roll"><span :key="snippet">{{ snippet }}</span></Transition></span>
            </button>
            <button class="icon-btn" :aria-pressed="screen === 'lyrics'" :aria-label="lyricLabel" :title="lyricLabel" @click="toggleLyrics">
              <Icon :path="glyph.lyrics" />
            </button>
            <button class="icon-btn queue-btn" :aria-pressed="screen === 'queue'" :aria-label="tr('Очередь', 'Queue')" :title="tr('Очередь', 'Queue')"
              @click="screen = screen === 'queue' ? 'art' : 'queue'"><Icon :path="glyph.queue" /></button>
            <button class="icon-btn shape-btn" :aria-pressed="screen === 'shapes'" :aria-label="shapeLabel" :title="shapeLabel"
              @click="showCoverPanel(screen === 'shapes' ? 'art' : 'shapes')"><Icon :path="glyph.shapes" /></button>
          </div>
        </div>
      </Transition>
      <section class="player" :class="{ android: mobile }" :aria-label="tr('Демоплеер', 'Demo player')">
        <div class="player-head">
          <button v-if="screen !== 'art'" class="icon-btn back" :aria-label="tr('К обложке', 'Back to artwork')" @click="showCoverPanel('art')">
            <Icon :path="glyph.back" />
          </button>
          <span v-else class="meter" :class="{ active: playing }" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></span>
          <span class="player-label roll"><Transition name="roll"><span :key="title">{{ title }}</span></Transition></span>
          <template v-if="mobile">
            <button class="icon-btn shape-btn" :aria-pressed="screen === 'shapes'" :aria-label="shapeLabel"
              @click="showCoverPanel(screen === 'shapes' ? 'art' : 'shapes')"><Icon :path="glyph.shapes" /></button>
            <button class="icon-btn queue-btn" :aria-pressed="screen === 'queue'" :aria-label="tr('Очередь', 'Queue')"
              @click="screen = screen === 'queue' ? 'art' : 'queue'"><Icon :path="glyph.queue" /></button>
          </template>
          <button class="icon-btn" :aria-label="tr('На весь экран', 'Full screen')" :title="tr('На весь экран', 'Full screen')" @click="open">
            <Icon :path="glyph.fullscreen" />
          </button>
        </div>
        <div class="player-deck" :class="{ compact }">
          <button ref="coverButton" class="player-cover" :aria-label="coverLabel" :title="coverLabel" :inert="screen === 'shapes'"
            @click="compact ? showCoverPanel('art') : nextShape()" @contextmenu.prevent="showCoverPanel('shapes')">
            <Artwork :disc="compact" />
          </button>
          <div class="player-view">
            <Transition name="panel">
              <Lyrics v-if="screen === 'lyrics'" />
              <ShapePicker v-else-if="screen === 'shapes'" @select="showCoverPanel('art')" />
              <div v-else-if="screen === 'queue'" class="queue">
                <div class="queue-label"><Icon :path="glyph.queue" />{{ tr('Другие треки', 'Other tracks') }} · {{ otherTracks.length }}</div>
                <button v-for="song of otherTracks" :key="song.id" @click="choose(tracks.indexOf(song))">
                  <img :src="song.cover" alt="">
                  <span>{{ song[ru ? 'ru' : 'en'].title }}<small>{{ song[ru ? 'ru' : 'en'].artist }}</small></span>
                  <Icon v-if="favorites.has(song.id)" :path="glyph.favorite" />
                  <Icon :path="glyph.play" />
                </button>
              </div>
            </Transition>
          </div>
          <div class="track-meta">
            <div class="roll" aria-live="polite" aria-atomic="true">
              <Transition name="roll">
                <div :key="info.title"><strong>{{ info.title }}</strong><span>{{ info.artist }}</span></div>
              </Transition>
            </div>
            <button v-if="screen === 'queue'" class="icon-btn chip-play" :aria-label="playing ? tr('Пауза', 'Pause') : tr('Воспроизвести', 'Play')" @click="toggle">
              <Icon :path="playing ? glyph.pause : glyph.play" />
            </button>
            <button v-else-if="mobile" class="icon-btn" :aria-label="lyricLabel" :aria-pressed="screen === 'lyrics'"
              @click="toggleLyrics"><Icon :path="glyph.lyrics" /></button>
            <Icon v-else-if="compact && playing" class="chip-playing" :path="glyph.stats" />
          </div>
        </div>
        <Timeline :bars="mobile" />
        <Transport compact />
        <div class="modes">
          <button class="mode" :aria-label="tr('Перемешать', 'Shuffle')" :aria-pressed="shuffle" @click="shuffle = !shuffle"><Icon :path="glyph.shuffle" /></button>
          <button class="mode" :aria-label="tr('Повторять трек', 'Repeat track')" :aria-pressed="repeat" @click="repeat = !repeat"><Icon :path="repeat ? glyph.repeatOne : glyph.repeat" /></button>
          <button class="like" :aria-label="likeLabel" :title="likeLabel" :aria-pressed="liked" @click="like"><Icon :path="liked ? glyph.favorite : glyph.favoriteBorder" /></button>
        </div>
        <Transition name="fold"><Volume v-if="!mobile" /></Transition>
        <p v-if="failed" class="audio-error" role="alert">{{ tr('Не удалось загрузить трек. Попробуйте ещё раз.', 'Couldn’t load the track. Try again.') }}</p>
      </section>
    </div>
    <div class="view-switch segments" role="group" :aria-label="tr('Вид плеера', 'Player layout')">
      <button :aria-pressed="!mobile" @click="mobile = false"><Icon :path="glyph.laptop" />{{ tr('Компьютер', 'Desktop') }}</button>
      <button :aria-pressed="mobile" @click="mobile = true"><Icon :path="glyph.phone" />Android</button>
    </div>
  </div>

  <dialog ref="stage" class="stage" :aria-label="tr('Полноэкранный плеер', 'Full-screen player')" @close="expanded = false">
    <Transition name="dialog-view">
      <div v-if="expanded" class="stage-body">
        <div class="stage-top">
          <span class="brand"><img src="/mark.svg" alt="">ToneShelf</span>
          <button class="icon-btn" :aria-label="tr('Закрыть', 'Close')" autofocus @click="stage?.close()"><Icon :path="glyph.close" /></button>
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
    </Transition>
  </dialog>
</template>

<style>
.demo {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  justify-items: center;
  align-content: center;
  align-items: center;
  --ctrl: clamp(54px, 7.25svh, 72px);
  gap: 16px;
  min-width: 0;
  --disc: clamp(216px, min(34svh, 26vw, 100svh - 570px), 346px);
  --ease: cubic-bezier(.22,.74,.24,1);
}
.player-frame {
  --control: color-mix(in srgb, var(--ink) 76%, var(--accent));
  --art-size: var(--disc);
  width: min(100%, clamp(352px, 48svh, 438px));
  transition: width .44s var(--ease);
}
@media (min-width: 761px) {
  /* Reserve the taller layout so the switch stays under the pointer. */
  .demo { grid-template-rows: minmax(calc(var(--disc) + var(--ctrl) + 335px), auto) auto }
  .player-frame.phone {
    --art-size: calc(var(--disc) + 30px);
    width: min(100%, max(292px, var(--disc) + 74px));
  }
}
.capsule-row { height: 55px }
.capsule {
  height: 47px; display: flex; align-items: center; padding: 0 5px;
  border-radius: 40px;
  color: color-mix(in srgb, var(--ink) 76%, var(--second));
  background: color-mix(in srgb, var(--second) 17%, var(--panel));
  transition: background-color .48s, color .38s;
}
.capsule .icon-btn { width: 36px; height: 36px }
.capsule .icon-btn[aria-pressed=true] { color: var(--on-accent); background: var(--second) }
.snippet {
  display: flex; align-items: center; gap: 7px; height: 38px; min-width: 0; flex: 1;
  border-radius: 30px; padding: 0 9px; font-size: .86rem; line-height: 1.18;
  font-weight: 580; text-align: left; transition: background-color .2s;
}
.snippet:hover { background: var(--veil) }
.snippet .icon { width: 16px; flex-shrink: 0 }
.snippet .roll > span { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden }
.roll { display: grid; overflow: clip; align-items: center }
.roll > * { grid-area: 1 / 1 }
.roll-enter-active { transition: opacity .24s, translate .36s var(--ease) }
.roll-leave-active { transition: opacity .16s, translate .24s var(--ease) }
.roll-enter-from { opacity: 0; translate: 0 55% }
.roll-leave-to { opacity: 0; translate: 0 -55% }
.fold-enter-active, .fold-leave-active {
  transition: height .44s var(--ease), margin .44s var(--ease), opacity .26s, scale .38s var(--ease);
  overflow: clip;
}
.fold-enter-from, .fold-leave-to { opacity: 0; height: 0 !important; margin: 0 !important; scale: .92; pointer-events: none }
.player {
  width: 100%; padding: 10px 16px 13px;
  border-radius: 32px;
  background: color-mix(in srgb, var(--panel) 96%, transparent);
  color: var(--control);
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--ink) 10%, transparent), 0 30px 80px -24px #01081794;
  transition: background-color .5s, color .4s, padding .44s var(--ease), border-radius .4s;
}
.player-head, .track-meta, .modes { display: flex; align-items: center }
.player-head { min-height: 36px; margin-right: -6px }
.player-head .icon-btn { width: 36px; height: 36px }
.player-head .back { margin: 0 4px 0 -7px }
.player-label { margin-right: auto; font-size: .99rem; font-weight: 650; letter-spacing: -.025em }
.meter { display: inline-flex; gap: 2.5px; align-items: center; margin-right: 10px; height: 23px; color: var(--accent) }
.meter i { width: 2.5px; height: 20px; background: currentColor; border-radius: 4px; transform: scaleY(.35) }
.meter i:nth-child(2) { transform: scaleY(.7); animation-delay: -.72s }
.meter i:nth-child(3) { transform: scaleY(1); animation-delay: -.37s }
.meter i:nth-child(4) { transform: scaleY(.65); animation-delay: -.59s }
.meter i:nth-child(5) { animation-delay: -.29s }
.meter.active i { animation-name: levels; animation-duration: .53s; animation-timing-function: ease-in-out; animation-iteration-count: infinite; animation-direction: alternate }
@keyframes levels { from { transform: scaleY(.2) } to { transform: scaleY(1) } }
.player-deck {
  position: relative; display: flex; flex-direction: column; margin-top: 6px; gap: 11px;
  transition: margin .44s var(--ease), gap .44s var(--ease);
}
.player-view {
  height: var(--art-size); display: grid; place-items: center;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  transition: height .44s var(--ease);
}
.player-view > * { grid-area: 1 / 1 }
.player-cover {
  position: absolute; z-index: 1; left: 50%; top: 0; translate: -50% 0;
  width: min(100%, var(--art-size)); border-radius: 25%;
  transition: scale .25s var(--spring), width .44s var(--ease), left .44s var(--ease),
    top .44s var(--ease), translate .44s var(--ease), opacity .2s, border-radius .28s;
}
.player-cover[inert] { opacity: 0; scale: .94; pointer-events: none }
.compact .player-cover { width: 39px; left: 6px; top: 6px; translate: 0; border-radius: 50% }
.player-deck .track-meta { min-height: 51px }
.compact .track-meta {
  order: -1; height: 51px; padding: 0 6px 0 54px;
  background: color-mix(in srgb, var(--shadow) 80%, #000); color: #f5f9ff;
  border-radius: 30px; animation: reveal .28s var(--ease);
}
.light .compact .track-meta { background: white; color: var(--ink) }
.compact .track-meta strong { font-size: .88rem; font-weight: 640; letter-spacing: -.012em }
.compact .track-meta span { margin-top: 3px; font-size: .72rem; font-weight: 550; opacity: .76 }
.compact .track-meta .icon-btn { width: 39px; height: 39px; flex-basis: 39px; margin-right: 0 }
.compact .chip-play { background: var(--accent); color: var(--on-accent); border-radius: 15px }
.compact .chip-playing { width: 18px; margin-right: 9px }
.player-cover:active { scale: .975 }
.player-view .shape-picker { max-height: 100%; overflow-y: auto; scrollbar-width: thin; overscroll-behavior: contain }
.player-view .shape-picker button { outline-offset: -2px }
.panel-enter-active { transition: opacity .27s, transform .38s var(--ease) }
.panel-leave-active { transition: opacity .21s, transform .26s var(--ease); pointer-events: none }
.panel-enter-from { opacity: 0; transform: translateY(10px) scale(.96) }
.panel-leave-to { opacity: 0; transform: translateY(-7px) scale(.96) }
.track-meta { gap: 8px; justify-content: space-between }
.track-meta strong { display: block; font-size: clamp(1.3rem, 1.6vw, 1.52rem); letter-spacing: -.032em; font-weight: 710; line-height: 1.19 }
.track-meta span { display: block; margin-top: 4px; font-size: .93rem; line-height: 1.22; opacity: .84 }
.track-meta .icon-btn { flex: 0 0 42px; margin-right: -4px }
.like .icon { transition: transform .39s var(--spring) }
.like[aria-pressed=true] .icon { transform: scale(1.09) }
.player .timeline { margin: 2px 0 8px; transition: margin .44s var(--ease) }
.player .volume { margin-top: 9px }
.queue {
  height: 100%; width: 100%; display: grid; gap: 4px; grid-template-rows: auto; grid-auto-rows: minmax(44px, 1fr);
  overflow-y: auto; overscroll-behavior: contain; scrollbar-width: thin;
}
.queue-label { display: flex; align-items: center; gap: 8px; padding-block: 4px; font-size: .92rem; font-weight: 600 }
.queue-label .icon { width: 19px }
.queue button {
  display: flex; align-items: center; gap: 9px; text-align: start;
  background: var(--veil); border-radius: 12px; padding: 2px 12px 2px 6px;
  font-size: .92rem; font-weight: 630; letter-spacing: -.02em;
  transition: border-radius .34s var(--spring), color .23s, background-color .32s;
}
.queue span { margin-right: auto }
.queue button:focus-visible { outline-offset: -2px }
.queue small { display: block; margin-top: 2px; opacity: .8; font-weight: 480 }
.queue img { width: min(38px, 10vw); aspect-ratio: 1; border-radius: 10px; transition: border-radius .34s var(--spring) }
.queue button:hover { background-color: color-mix(in srgb, var(--accent) 18%, transparent); border-radius: 26px }
.queue button:hover img { border-radius: 50% }
.audio-error { color: var(--ink); text-align: center; font-size: .9rem; margin: 10px 0 }
.player.android { border-radius: 36px; padding: 14px 18px 17px; color: var(--ink); --ctrl: clamp(47px, 6.4svh, 60px) }
.android .player-head { gap: 5px; margin-right: 0 }
.android .icon-btn { background: color-mix(in srgb, var(--ink) 10%, transparent) }
.android .icon-btn[aria-pressed=true] { background: var(--accent); color: var(--on-accent) }
.android .player-deck { margin-top: 13px; gap: 18px }
.android .timeline { margin-block: 8px 12px }
.player .transport {
  --ctrl-gap: 6px; margin: auto;
  max-width: calc(4.1 * var(--ctrl)); transition: max-width .4s var(--ease);
}
.player .skip, .player .play {
  height: var(--ctrl); width: auto; flex: 1;
  background: var(--accent); color: var(--on-accent);
  transition: background-color .38s, color .38s, flex-grow .24s var(--ease), height .4s var(--ease),
    border-radius .3s var(--ease), transform .28s var(--spring);
}
.player .play { background: var(--second) }
.player .play.playing { flex-grow: 1.42; border-radius: calc(var(--ctrl) * .30) }
.player .skip .icon, .player .play .icon { width: calc(var(--ctrl) * .53); max-width: 40px }
.modes {
  margin: 8px auto 0; padding: 3px; width: min(65%, 208px);
  background: color-mix(in srgb, var(--shadow) 70%, var(--panel));
  border-radius: 99px; gap: 2px; color: white;
  transition: background-color .45s, width .4s, padding .44s, margin .44s;
}
.android .modes { margin-top: 12px; width: 77%; padding: 4px; gap: 3px }
.modes button {
  height: 34px; background: #ffffff19; border-radius: 7px; flex: 1;
  transition: border-radius .32s var(--spring), color .24s, background-color .24s, transform .2s;
}
.modes button:first-child { border-radius: 30px 8px 8px 30px }
.modes button:last-child { border-radius: 8px 30px 30px 8px }
.modes button[aria-pressed=true] { background: var(--accent); color: var(--on-accent); border-radius: 30px }
.android .modes button[aria-pressed=true] { background: var(--second) }
.modes button:hover { box-shadow: inset 0 0 0 2px var(--second) }
.modes button:active { transform: scale(.93) }
.modes .icon { width: 20px }
.stage { max-width: none; max-height: none; width: 100%; height: 100%; border: 0; padding: 0; background: var(--bg); color: var(--ink) }
.stage .stage-body {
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
  .demo { --disc: clamp(208px, 30vw, 274px) }
  .player { --ctrl: 51px; --mode-w: 32px; --ctrl-gap: 5px }
  .player-label { font-size: .92rem }
}
@media (max-width: 760px) {
  .demo { --disc: min(70vw, 286px); gap: 14px; width: 100% }
  .player-frame, .player-frame.phone { width: min(100%, 382px) }
  .player { --ctrl: 54px; border-radius: 30px }
  .player-deck { margin-top: 8px; gap: 17px }
  .stage-main { display: flex; flex-direction: column; gap: 4svh; justify-content: center }
  .stage-art { display: flex; align-items: center; gap: 16px; width: 100%; justify-content: center }
  .stage-art .track-meta { margin: 0; text-align: start }
  .stage-art .artwork { width: min(26vw, 114px) }
  .stage-main .lyrics { height: min(42svh, 24rem); font-size: clamp(19px, 5vw, 24px) }
}
@media (min-width: 570px) and (max-height: 710px) {
  .stage .stage-body { height: 100%; padding-block: 6px max(12px,env(safe-area-inset-bottom)); gap: 7px }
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
  .stage .stage-body { padding-block: 8px max(14px,env(safe-area-inset-bottom)); gap: 9px }
  .stage-main .lyrics { height: min(42svh, calc(100svh - 330px)); min-height: 6em }
}
@media (max-width: 395px) {
  .player-head .icon-btn { width: 34px; height: 36px }
  .player-head .player-label { font-size: .85rem }
  .meter { margin-right: 6px }
  .player, .stage-controls { --ctrl-gap: 3px; --mode-w: 34px; --ctrl: 48px }
  .player-view .lyrics { font-size: 17px }
}
</style>
