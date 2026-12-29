import { execFileSync } from 'node:child_process'
import { readdirSync, statSync, writeFileSync } from 'node:fs'

// Run once per set of trimmed previews. Visitors never need to decode audio to draw the seek bar.
const previews = {}
for (const file of readdirSync('public/audio').filter(name => name.endsWith('.mp3')).sort()) {
  const pcm = execFileSync(process.env.FFMPEG || 'ffmpeg', [
    '-v', 'error', '-i', 'public/audio/' + file, '-ar', '16000', '-ac', '1', '-f', 's16le', '-',
  ], { maxBuffer: 8 * 1024 * 1024 })
  const values = new Int16Array(pcm.buffer, pcm.byteOffset, pcm.length / 2)
  const peaks = Array(108).fill(0)
  values.forEach((value, i) => {
    const bin = Math.floor(i * peaks.length / values.length)
    peaks[bin] = Math.max(peaks[bin], Math.abs(value))
  })
  const max = Math.max(...peaks)
  if (!max) throw new Error('Empty preview ' + file)
  const seconds = values.length / 16000
  previews[file.slice(0, -4)] = {
    seconds,
    kbps: Math.round(statSync('public/audio/' + file).size * 8 / 1000 / seconds),
    peaks: peaks.map(level => Math.round(100 * level / max)),
  }
}
writeFileSync('src/peaks.json', JSON.stringify(previews) + '\n')
