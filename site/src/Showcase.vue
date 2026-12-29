<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  mdiArrowTopRight, mdiChevronDown, mdiFolderMusicOutline, mdiFullscreen,
  mdiMusicNoteOutline, mdiPause, mdiPlay, mdiServerOutline,
} from '@mdi/js'
import { ru, tr } from './locale'
import { repo } from './release'
import { info, playing, shape, shapes, toggle, track } from './player'
import Icon from './Icon.vue'
import Artwork from './Artwork.vue'
import Lyrics from './Lyrics.vue'
import Gallery from './Gallery.vue'

defineEmits<{ expand: [] }>()
const gallery = ref<InstanceType<typeof Gallery>>()
const sources = computed(() => [
  {
    icon: mdiFolderMusicOutline, title: tr('Файлы на устройстве', 'Music on your device'),
    body: tr(
      'Выберите папки с музыкой. ToneShelf разложит треки по альбомам, исполнителям и жанрам. Слушайте FLAC, MP3, AAC, M4A, Ogg и WAV даже в авиарежиме.',
      'Choose your music folders. ToneShelf sorts your tracks by album, artist and genre. Play FLAC, MP3, AAC, M4A, Ogg and WAV even in airplane mode.',
    ),
  },
  {
    icon: mdiServerOutline, title: tr('Домашний сервер', 'Your home server'),
    body: tr(
      'Подключите Navidrome, Subsonic или Jellyfin. Перед поездкой сохраните любимые альбомы на устройстве, чтобы они играли и без связи.',
      'Connect Navidrome, Subsonic or Jellyfin. Save your favorite albums before a trip so you can keep listening when you lose signal.',
    ),
  },
  {
    icon: mdiMusicNoteOutline, title: tr('Музыкальные сервисы', 'Music services'),
    body: tr(
      'Откройте плейлисты из VK Музыки, включите «Мою волну» в Яндекс Музыке или найдите трек в JioSaavn и Soulseek. Для полных треков Яндекса нужен Плюс.',
      'Play your VK Music playlists, start My Wave in Yandex Music or search JioSaavn and Soulseek. Full tracks on Yandex Music require Yandex Plus.',
    ),
  },
])
const activeSource = ref(0)
const shapeNames = computed(() => ({
  flower: tr('Цветок', 'Flower'), round: tr('Скруглённая', 'Rounded'),
  circle: tr('Круг', 'Circle'), clover: tr('Клевер', 'Clover'),
}))
const calendar = [2,3,4,0,1,2,4,3,0,1,2,3,2,4,3,3,2,4,1,0,4,3,4,0,3,2,1,3,1,4,2]
</script>

<template>
  <div id="features" class="wrap features">
    <section class="library">
      <Gallery ref="gallery" />
      <div>
        <h2>{{ tr('Вся ваша музыка в одном месте', 'All your music in one place') }}</h2>
        <div class="sources">
          <div v-for="(source, i) of sources" :key="i" :class="{ selected: activeSource === i }">
            <h3>
              <button :aria-expanded="activeSource === i" :aria-controls="'source-' + i" @click="activeSource = activeSource === i ? -1 : i">
                <Icon :path="source.icon" />{{ source.title }}<Icon :path="mdiChevronDown" />
              </button>
            </h3>
            <div class="source" :id="'source-' + i" :aria-hidden="activeSource !== i"><div><p>{{ source.body }}</p></div></div>
          </div>
        </div>
      </div>
    </section>
    <div class="session">
      <section class="appearance">
        <h2>{{ tr('Обложка в ритме трека', 'Artwork that moves to the beat') }}</h2>
        <p>{{ tr('Выберите форму и нажмите на обложку. Она начнёт двигаться в такт, а плеер наверху подхватит вашу настройку.', 'Pick a shape and tap the cover to see it move to the beat. The player above will use the same shape.') }}</p>
        <div class="studio">
          <button class="studio-play" :aria-label="playing ? tr('Пауза', 'Pause') : tr('Воспроизвести', 'Play')" @click="toggle">
            <Artwork />
            <span><Icon :path="playing ? mdiPause : mdiPlay" /></span>
          </button>
          <div class="shape-picker" role="group" :aria-label="tr('Форма обложки', 'Cover shape')">
            <button v-for="kind in shapes" :key="kind" :aria-pressed="kind === shape" :title="shapeNames[kind]"
              :aria-label="shapeNames[kind]" @click="shape = kind"><span :class="kind"></span></button>
          </div>
        </div>
      </section>
      <section class="sing">
        <h2>{{ tr('Строчка за строчкой', 'Follow the lyrics') }}</h2>
        <p>{{ tr('Нажмите на строчку, чтобы вернуться к ней. В приложении на компьютере нажмите F11, а на телефоне включите режим для подставки.', 'Tap a line to jump to it. Press F11 in the desktop app or turn on Stand mode on your phone.') }}</p>
        <div class="lyric-preview">
          <Lyrics />
          <button class="full" @click="$emit('expand')"><Icon :path="mdiFullscreen" />{{ tr('На весь экран', 'Full screen') }}</button>
        </div>
      </section>
    </div>

    <div class="moments">
      <section class="history">
        <div class="history-art" aria-hidden="true">
          <div class="calendar">
            <div class="month">{{ tr('Август', 'August') }}<small>2026</small></div>
            <div class="days"><span v-for="(level, i) in calendar" :key="i" :class="'day-' + level">{{ i + 1 }}</span></div>
          </div>
          <img :src="track.cover" alt="" loading="lazy">
        </div>
        <h2>{{ tr('Включите тот самый день', 'Play that day again') }}</h2>
        <p>{{ tr('Помните, что слушали по дороге к морю? Выберите дату в календаре. «Машина времени» вернёт песни в том же порядке, даже если одну вы включили пять раз подряд.', 'What did you listen to on the drive to the sea? Pick the day in your calendar. Time Machine plays it back in order, even if you played one song five times in a row.') }}</p>
        <p>{{ tr('А в ToneShelf Wrapped вас ждут итоги месяца и года. В статистику попадают треки с устройства и личных серверов. Музыка из сервисов в неё не входит.', 'Revisit your month and year in ToneShelf Wrapped. Stats count local files and music from your own servers. Music services are excluded.') }}</p>
      </section>
      <section class="cards">
        <div class="card-art">
          <figure>
            <img :src="track.cover" alt="" loading="lazy">
            <figcaption>{{ info.title }}<span>{{ info.artist }}</span></figcaption>
            <blockquote>{{ info.text[4] }}<br>{{ info.text[5] }}</blockquote>
            <div><img src="/mark.svg" alt="">ToneShelf<i></i></div>
          </figure>
        </div>
        <h2>{{ tr('Пара строк для друга', 'Send a couple of lines') }}</h2>
        <p>{{ tr('Зажмите любимую строчку песни на телефоне или нажмите «Поделиться» на компьютере. Подберите палитру и размер обложки, а потом сохраните карточку в PNG.', 'Long-press a lyric on your phone or choose Share on desktop. Pick a palette, adjust the size of the cover and save your track card as a PNG.') }}</p>
        <button class="text-link" @click="gallery?.open(6)">{{ tr('Посмотреть редактор', 'See the editor') }}<Icon :path="mdiArrowTopRight" /></button>
      </section>
    </div>

    <section id="about" class="about">
      <div>
        <img src="/mark.svg" alt="" loading="lazy">
        <h2>{{ tr('О проекте', 'About ToneShelf') }}</h2>
      </div>
      <div>
        <p>{{ tr('ToneShelf — плеер с открытым исходным кодом. Для своей музыки достаточно выбрать папку. Регистрироваться в ToneShelf не нужно.', 'ToneShelf is an open-source music player. Pick a folder to start listening to your collection. No ToneShelf account required.') }}</p>
        <p v-if="ru"><strong>rizza</strong> разрабатывает версии для Windows и Android, <strong>velarance</strong> отвечает за Linux. В основе Android-версии лежит <a href="https://github.com/PixelPlayerHQ/PixelPlayerOSS">PixelPlayerOSS</a>.</p>
        <p v-else><strong>rizza</strong> develops the Windows and Android apps. <strong>velarance</strong> builds the Linux version. The Android app is based on <a href="https://github.com/PixelPlayerHQ/PixelPlayerOSS">PixelPlayerOSS</a>.</p>
        <a class="text-link" :href="repo + '/tree/toneshelf'">{{ tr('Исходный код на GitHub', 'Source code on GitHub') }}<Icon :path="mdiArrowTopRight" /></a>
      </div>
    </section>
  </div>
</template>

<style src="./showcase.css"></style>
