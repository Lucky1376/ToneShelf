export const desktopShapes = ['round', 'square', 'circle', 'flower', 'squircle', 'diamond', 'clover', 'star', 'capsule'] as const
export const androidShapes = ['round', 'circle', 'flower', 'squircle', 'square'] as const
export type Shape = typeof desktopShapes[number]

// PlayerArtworkShape.kt and Android's AlbumMotion.kt sample the same rays.
// Matching point counts let CSS interpolate even when the user changes shape mid-transition.
function radius(shape: Shape, angle: number, x: number, y: number, android: boolean) {
  const corner = (android ? 24 : 50) / 170
  const major = Math.max(x, y)
  const minor = Math.min(x, y)
  switch (shape) {
    case 'round': {
      const flat = 1 - corner
      if (minor <= flat * major) return 1 / major
      return flat * (x + y) + Math.sqrt(Math.max(0, corner ** 2 - (flat * (major - minor)) ** 2))
    }
    case 'square': return 1 / major
    case 'circle': return 1
    case 'flower': return android ? .924 + .076 * Math.cos(10 * angle) : .92 + .08 * Math.cos(8 * angle)
    case 'squircle':
    case 'diamond': {
      const p = shape === 'diamond' ? 1 + .6 * corner : android ? 4 : 7 - 4 * corner
      return (x ** p + y ** p) ** (-1 / p)
    }
    case 'clover': return .79 + .21 * Math.cos(4 * angle)
    case 'star': return .63 + .74 * Math.abs((4 * angle / Math.PI) % 1 - .5)
    case 'capsule': return .68 * x <= .32 * y ? .68 / y : .32 * x + Math.sqrt(.68 ** 2 - (.32 * y) ** 2)
  }
}

function outline(shape: Shape, android: boolean) {
  const points = Array.from({ length: 192 }, (_, i) => {
    const angle = i * Math.PI / 96
    const x = Math.cos(angle), y = Math.sin(angle)
    const r = radius(shape, angle, Math.abs(x), Math.abs(y), android)
    return (50 + 50 * x * r).toFixed(2) + '% ' + (50 + 50 * y * r).toFixed(2) + '%'
  })
  return 'polygon(' + points.join(',') + ')'
}

export const desktopCovers = desktopShapes.map(id => ({ id, cut: outline(id, false) }))
export const androidCovers = androidShapes.map(id => ({ id, cut: outline(id, true) }))
