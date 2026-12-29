import { computed, ref, watch } from 'vue'
import { ru } from './locale'
import { lineAt, nextIndex, tracks } from './tracks'
import waveforms from './peaks.json'

const audio = new Audio()
audio.preload = 'none'
const index = ref(0)
export const track = computed(() => tracks[index.value])
export const info = computed(() => track.value[ru.value ? 'ru' : 'en'])
export const wave = computed(() => waveforms[track.value.id])
export const position = ref(0)
export const line = computed(() => lineAt(track.value.lines, position.value))
export const playing = ref(false)
export const loading = ref(false)
export const failed = ref(false)
export const repeat = ref(false)
export const shuffle = ref(false)
export const volume = ref(0.65)
export const favorites = ref(new Set<string>())
export const liked = computed(() => favorites.value.has(track.value.id))
export const shapes = ['flower', 'round', 'circle', 'clover'] as const
export const shape = ref<typeof shapes[number]>('flower')

watch(repeat, enabled => { audio.loop = enabled })
watch(volume, level => {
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
  position.value = audio.currentTime
  if (!audio.paused && !document.hidden) frame = requestAnimationFrame(sync)
}

function updateStatus() {
  cancelAnimationFrame(frame)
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
  else seek(0)
}

// Never fetch a clip until a listener starts playback.
function play() {
  if (!audio.getAttribute('src') || failed.value) {
    audio.src = track.value.audio
    if (position.value) audio.currentTime = position.value
  }
  failed.value = false
  loading.value = true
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
    audio.pause()
    cancelAnimationFrame(frame)
    index.value = i
    position.value = 0
    failed.value = playing.value = loading.value = false
    audio.src = track.value.audio
  }
  if (start) play()
}

export function skip(step: 1 | -1, start = !audio.paused) {
  choose(nextIndex(index.value, step, shuffle.value ? Math.random() : undefined), start)
}

export function seek(seconds: number) {
  position.value = Math.max(0, Math.min(seconds, wave.value.seconds))
  if (audio.getAttribute('src')) audio.currentTime = position.value
}
