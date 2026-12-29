import { test } from 'node:test'
import assert from 'node:assert/strict'
import { existsSync, readFileSync, statSync } from 'node:fs'
import { androidCovers, desktopCovers } from '../src/shapes.ts'
import { lineAt, nextIndex, time, tracks } from '../src/tracks.ts'
import { detectPlatform, downloads, files, release, version } from '../src/release.ts'

test('each preview has local media, a waveform and timed lines in both languages', () => {
  const waves = JSON.parse(readFileSync('src/peaks.json', 'utf8'))
  assert.equal(new Set(tracks.map(track => track.id)).size, 5)
  for (const track of tracks) {
    for (const path of [track.audio, track.cover, track.scene]) {
      assert.match(path, /^\.\/(audio|art)\/[\w-]+\.(mp3|webp)$/)
      assert.ok(existsSync('public/' + path))
    }
    const { peaks, seconds, kbps } = waves[track.id]
    assert.equal(kbps, Math.round(statSync('public/' + track.audio).size * 8 / 1000 / seconds))
    assert.equal(peaks.length, 108)
    assert.ok(peaks.every(value => value >= 0 && value <= 100))
    assert.equal(Math.max(...peaks), 100)
    assert.equal(track.lines[0], 0)
    for (const language of [track.ru, track.en]) {
      assert.equal(language.text.length, track.lines.length)
      assert.ok(language.text.every(Boolean))
    }
    for (const [i, start] of track.lines.entries()) {
      assert.ok(start < seconds)
      assert.equal(lineAt(track.lines, start), i)
      assert.equal(lineAt(track.lines, start - 0.001), Math.max(0, i - 1))
    }
    assert.equal(lineAt(track.lines, seconds), track.lines.length - 1)
  }
  assert.equal(time(0), '0:00')
  assert.equal(time(125.97), '2:05')
})

test('the two players use their native shapes with matching vertices for smooth morphs', () => {
  assert.deepEqual(desktopCovers.map(c => c.id), ['round', 'square', 'circle', 'flower', 'squircle', 'diamond', 'clover', 'star', 'capsule'])
  assert.deepEqual(androidCovers.map(c => c.id), ['round', 'circle', 'flower', 'squircle', 'square'])
  for (const covers of [desktopCovers, androidCovers]) {
    assert.equal(new Set(covers.map(c => c.cut)).size, covers.length)
    for (const { cut } of covers) {
      const points = cut.slice('polygon('.length, -1).split(',')
      assert.equal(points.length, 192)
      for (const point of points) {
        const xy = point.split(' ').map(parseFloat)
        assert.equal(xy.length, 2)
        assert.ok(xy.every(v => v >= 0 && v <= 100), point)
      }
    }
  }
  const flower = covers => covers.find(c => c.id === 'flower').cut
  assert.notEqual(flower(desktopCovers), flower(androidCovers))
})

test('the queue wraps in both directions, shuffle never repeats the active track', () => {
  assert.equal(nextIndex(0, -1), 4)
  assert.equal(nextIndex(4, 1), 0)
  assert.equal(nextIndex(2, 1), 3)
  for (const index of tracks.keys()) {
    for (const random of [0, .01, .5, .82, .999]) {
      const next = nextIndex(index, 1, random)
      assert.notEqual(next, index)
      assert.ok(tracks[next])
    }
  }
})

test('Android is recognized before Linux, unsupported platforms keep the chooser', () => {
  assert.equal(detectPlatform('Mozilla/5.0 (Linux; Android 14; Mobile)'), 'Android')
  assert.equal(detectPlatform('Mozilla/5.0 (Windows NT 10.0; Win64; x64)'), 'Windows')
  assert.equal(detectPlatform('X11; Linux x86_64'), 'Linux')
  assert.equal(detectPlatform('Macintosh; Intel Mac OS X'), undefined)
  assert.equal(detectPlatform('iPhone; CPU iPhone OS'), undefined)
})

test('download buttons reference 13 distinct artifacts from one published version', () => {
  const names = Object.values(downloads).flat().map(asset => asset.name)
  assert.equal(names.length, 13)
  assert.equal(new Set(names).size, names.length)
  assert.ok(names.every(name => name.includes(version)))
  assert.equal(downloads.Windows[0].name, 'ToneShelf-' + version + '.exe')
  for (const arch of ['amd64', 'arm64']) {
    assert.equal(downloads.Linux.filter(entry => entry.arch === arch).length, 4)
  }
  assert.deepEqual(downloads.Android.map(apk => apk.arch), ['arm64-v8a', 'armeabi-v7a'])
  assert.equal(files, release.replace('/tag/', '/download/') + '/')
})
