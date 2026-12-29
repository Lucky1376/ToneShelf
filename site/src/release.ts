export const repo = 'https://github.com/Lucky1376/ToneShelf'
export const version = '1.1.0'
const androidCode = '10101'
const tag = 'ToneShelf-v' + version
export const release = repo + '/releases/tag/' + tag
export const files = repo + '/releases/download/' + tag + '/'

export const platforms = ['Windows', 'Linux', 'Android'] as const
export type Platform = typeof platforms[number]

export function detectPlatform(agent: string): Platform | undefined {
  if (/android/i.test(agent)) return 'Android'
  if (/windows|win32|win64/i.test(agent)) return 'Windows'
  if (/linux/i.test(agent) && !/cros/i.test(agent)) return 'Linux'
}

const pkg = 'ToneShelf-' + version
export const downloads = {
  Windows: [
    { label: 'EXE', name: pkg + '.exe' },
    { label: 'MSI', name: pkg + '.msi' },
    { label: 'ZIP', name: pkg + '-windows-x64.zip' },
  ],
  Linux: (['amd64', 'arm64'] as const).flatMap(arch => [
    { label: 'AppImage', arch, name: pkg + '-' + (arch === 'amd64' ? 'x86_64' : 'aarch64') + '.AppImage' },
    { label: 'DEB', arch, name: pkg + '-debian-' + arch + '.deb' },
    { label: 'RPM', arch, name: pkg + '-fedora-' + arch + '.rpm' },
    { label: 'ZIP', arch, name: pkg + '-linux-' + arch + '.zip' },
  ]),
  Android: ['arm64-v8a', 'armeabi-v7a'].map(arch => ({
    label: 'APK', arch, name: 'ToneShelf-Android-' + version + '-' + arch + '-' + androidCode + '.apk',
  })),
}
