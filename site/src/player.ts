import { computed, ref, watch } from 'vue'
import { ru } from './locale'
import { androidCovers, desktopCovers, type Shape } from './shapes'
import { lineAt, nextIndex, tracks } from './tracks'
import waveforms from './peaks.json'

const audio = new Audio()
audio.preload = 'none'
const index = ref(0)
export const track = computed(() => tracks[index.value])
export const info = computed(() => track.value[ru.value ? 'ru' : 'en'])
export const wave = computed(() => waveforms[track.value.id])
const elapsed = ref(0)
export const preview = ref<number>()
export const position = computed(() => preview.value ?? elapsed.value)
export const line = computed(() => lineAt(track.value.lines, position.value))
export const playing = ref(false)
export const loading = ref(false)
export const failed = ref(false)
export const repeat = ref(false)
export const shuffle = ref(false)
export const volume = ref(0.8)
export const favorites = ref(new Set<string>())
export const liked = computed(() => favorites.value.has(track.value.id))
export const mobile = ref(false)
export const covers = computed(() => mobile.value ? androidCovers : desktopCovers)
const desktopShape = ref<Shape>('flower')
const androidShape = ref<Shape>('flower')
export const shape = computed({
  get: () => mobile.value ? androidShape.value : desktopShape.value,
  set: (value: Shape) => { (mobile.value ? androidShape : desktopShape).value = value },
})
export const cut = computed(() => covers.value.find(cover => cover.id === shape.value)!.cut)

watch(repeat, enabled => { audio.loop = enabled })
let lastVolume = volume.value
export function mute() {
  volume.value = volume.value ? 0 : lastVolume
}
watch(volume, level => {
  if (level) lastVolume = level
  audio.volume = level
  audio.muted = level === 0
}, { immediate: true })

export function like() {
  const id = track.value.id
  if (liked.value) favorites.value.delete(id)
  else favorites.value.add(id)
}

let frame = 0
function sync() {
  elapsed.value = Math.min(audio.currentTime, wave.value.seconds)
  if (!audio.paused && !document.hidden) frame = requestAnimationFrame(sync)
}

function updateStatus() {
  cancelAnimationFrame(frame)
  if (audio.ended) return
  playing.value = !audio.paused
  if (audio.paused || audio.readyState >= 3) loading.value = false
  if (audio.readyState) sync()
}

audio.onplaying = audio.onpause = updateStatus
document.addEventListener('visibilitychange', updateStatus)
audio.onwaiting = () => { loading.value = !audio.paused }
audio.onerror = () => {
  loading.value = playing.value = false
  failed.value = true
}
audio.onended = () => {
  if (index.value < tracks.length - 1 || shuffle.value) skip(1, true)
  else {
    playing.value = false
    seek(0)
  }
}

// Never fetch a clip until a listener starts playback.
function play() {
  if (!audio.getAttribute('src') || failed.value) {
    audio.src = track.value.audio
    if (position.value) audio.currentTime = position.value
  }
  failed.value = false
  loading.value = playing.value = true
  audio.play().catch(error => {
    if (error.name === 'AbortError') return
    failed.value = true
    loading.value = playing.value = false
  })
}

export function toggle() {
  if (audio.paused || failed.value) play()
  else audio.pause()
}

export function choose(i: number, start = true) {
  if (i !== index.value) {
    cancelAnimationFrame(frame)
    index.value = i
    preview.value = undefined
    elapsed.value = 0
    failed.value = false
    playing.value = loading.value = start
    audio.src = track.value.audio
  }
  if (start) play()
}

export function skip(step: 1 | -1, start = !audio.paused) {
  choose(nextIndex(index.value, step, shuffle.value ? Math.random() : undefined), start)
}

export function seek(seconds: number) {
  preview.value = undefined
  elapsed.value = Math.max(0, Math.min(seconds, wave.value.seconds))
  if (audio.getAttribute('src')) audio.currentTime = elapsed.value
}
