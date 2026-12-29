// The audio files are already trimmed. Timings are relative to the first sample in each excerpt.
export const tracks = [
  {
    id: 'north',
    cover: './art/north.webp',
    audio: './audio/north.mp3',
    scene: './art/sky.webp',
    accent: '#94eed8', light: '#006858', secondary: '#b3d5ff',
    bpm: 80,
    lines: [0, 3, 6, 9, 12, 15, 18, 21],
    ru: {
      title: 'Северное сияние', artist: 'Север',
      text: [
        'Мы с тобой до залива дойдём', 'И домой возвращаться не поздно',
        'Прямо над нами', 'Северное сияние',
        'Небо шьёт зелёной нитью', 'Два далёких берега',
        'И пока горят огни', 'Постой со мной ещё немного',
      ],
    },
    en: {
      title: 'Northern Lights', artist: 'North',
      text: [
        'We’ll walk down to the shore', 'We have time to make it home',
        'Look up above us', 'Northern lights',
        'A single thread of green', 'Stitches shore to shore',
        'While the sky is still alight', 'Stay a little longer',
      ],
    },
  },
  {
    id: 'sunset',
    cover: './art/sunset.webp',
    audio: './audio/sunset.mp3',
    scene: './art/sunset-sky.webp',
    accent: '#ffb9ab', light: '#963830', secondary: '#ffdb95',
    bpm: 100,
    lines: [0, 2.4, 4.8, 8.4, 12, 14.4, 16.8, 20.4],
    ru: {
      title: 'После заката', artist: 'Маяки',
      text: [
        'На проводах сидят стрижи', 'И ждут зелёного сигнала',
        'Ещё минуту подержи', 'Наш город на ладони алой',
        'Внизу последний поворот', 'За ним трамвай уйдёт к вокзалу',
        'Давай останемся ещё', 'Ведь нам и целой ночи мало',
      ],
    },
    en: {
      title: 'After Sunset', artist: 'Beacons',
      text: [
        'Swifts balance on the wires', 'Waiting for the light to change',
        'Hold the city for a moment', 'In the palm of your red hand',
        'One last bend below us', 'A tram pulls into the station',
        'Let’s stay a little longer', 'Even a whole night feels too short',
      ],
    },
  },
  {
    id: 'orbit',
    cover: './art/orbit.webp',
    audio: './audio/orbit.mp3',
    scene: './art/orbit-sky.webp',
    accent: '#d9b8ff', light: '#6b3f99', secondary: '#ffc2e4',
    bpm: 120,
    lines: [0, 2, 6, 9, 12, 14, 18, 21],
    ru: {
      title: 'Орбиты', artist: 'Космос',
      text: [
        'Не спит мой спутник', 'Считает окна с высоты',
        'Мелькнул на кухне', 'Квадрат оранжевой Луны',
        'Ещё один виток', 'И мы увидимся опять',
        'Я на пороге', 'Ты начинаешь рассветать',
      ],
    },
    en: {
      title: 'Orbits', artist: 'Cosmos',
      text: [
        'My satellite stays up', 'Counting windows from above',
        'Across the kitchen floor', 'A square of orange moonlight',
        'One more orbit', 'And we’ll see each other again',
        'I’m at the door', 'You’re breaking into dawn',
      ],
    },
  },
  {
    id: 'shore',
    cover: './art/shore.webp',
    audio: './audio/shore.mp3',
    scene: './art/shore-sky.webp',
    accent: '#94e8ff', light: '#006384', secondary: '#a3f6cb',
    bpm: 90,
    lines: [0, 2.67, 5.33, 8, 12, 14.67, 17.33, 20],
    ru: {
      title: 'Берег', artist: 'Тихий океан',
      text: [
        'Соль на губах', 'Песок в кармане',
        'На две ладони', 'Теплее стало море',
        'След на воде', 'Исчезнет к утру',
        'А камень с полоской', 'Я с собой заберу',
      ],
    },
    en: {
      title: 'Shoreline', artist: 'Pacific',
      text: [
        'Salt on my lips', 'Sand in my pocket',
        'The sea grew warmer', 'By the warmth of two hands',
        'A trail on the water', 'Will be gone by morning',
        'But the striped pebble', 'Is coming home with me',
      ],
    },
  },
  {
    id: 'gold',
    cover: './art/gold.webp',
    audio: './audio/gold.mp3',
    scene: './art/gold-sky.webp',
    accent: '#ffd292', light: '#8a4a11', secondary: '#ffb695',
    bpm: 70,
    lines: [0, 2.57, 6, 9.43, 12, 15.43, 17.14, 20.57],
    ru: {
      title: 'Тёплый воздух', artist: 'Октябрь',
      text: [
        'Кто-то открыл окно', 'И в коридоре пахнет лесом',
        'Как же здесь давно', 'Мне всё знакомо и чудесно',
        'Чай остывает', 'Солнце идёт по стене',
        'А тёплый воздух', 'Останется в свитере мне',
      ],
    },
    en: {
      title: 'Warm Air', artist: 'October',
      text: [
        'Someone opened a window', 'The hallway smells of pine',
        'How long I’ve known this place', 'How new it feels today',
        'The tea is cooling', 'Sunlight moves across the wall',
        'And the warm air', 'Will stay in my sweater',
      ],
    },
  },
] as const

export function time(seconds: number) {
  return Math.floor(seconds / 60) + ':' + String(Math.floor(seconds % 60)).padStart(2, '0')
}

export function lineAt(times: readonly number[], seconds: number) {
  const next = times.findIndex(start => start > seconds)
  return next < 0 ? times.length - 1 : Math.max(0, next - 1)
}

export function nextIndex(index: number, step: 1 | -1, random?: number) {
  const count = tracks.length
  const offset = random === undefined ? step : 1 + Math.floor(random * (count - 1))
  return (index + offset + count) % count
}
