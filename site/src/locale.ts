import { ref, watchEffect } from 'vue'

const params = new URLSearchParams(location.search)
const language = params.get('lang')
export const ru = ref(language === 'ru' || (language !== 'en' && navigator.language.toLowerCase().startsWith('ru')))
export const tr = <R, E>(russian: R, english: E): R | E => ru.value ? russian : english

export function toggleLanguage() {
  ru.value = !ru.value
  const url = new URL(location.href)
  url.searchParams.set('lang', tr('ru', 'en'))
  history.replaceState(null, '', url)
}

watchEffect(() => {
  document.documentElement.lang = tr('ru', 'en')
  document.title = tr(
    'ToneShelf — музыкальный плеер для Windows, Linux и Android',
    'ToneShelf — a music player for Windows, Linux and Android',
  )
})
