import { describe, expect, it } from 'vitest'
import { gameMapPoint } from './gameMapPoint'

describe('gameMapPoint', () => {
  it('uses the game marker math (offset + scale) on the unstretched 400x400 image', () => {
    // Cora HQ (1), conferido ao vivo em 14/12/2026: personagem em 9177, 3015 -> pixel 347, 162 da janela do mapa.
    const p = gameMapPoint(1, 9177, 3015)
    expect(p?.px).toBeCloseTo(347.4, 0)
    expect(p?.py).toBeCloseTo(162.3, 0)
    // Sette Desert (11): 337x400, deslocamento 31, 0 (escala 0,0305171, a mesma que a DLL leu).
    const corner = gameMapPoint(11, -5198, 6339)
    expect(corner?.px).toBeCloseTo(31)
    expect(corner?.py).toBeCloseTo(0)
  })

  it('prefers the bounds sent by the DLL and needs them when the client has none', () => {
    expect(gameMapPoint(53, 0, 0)).toBeNull() // Elan novo: .bsp criptografado
    const live = { minX: -100, minZ: -100, maxX: 100, maxZ: 100 }
    const p = gameMapPoint(53, 0, 0, live)
    expect(p?.px).toBeCloseTo(-516 + 1380 / 2)
    expect(p?.py).toBeCloseTo(-550 + 1433 / 2)
  })

  it('returns null outside the map or for unknown maps', () => {
    expect(gameMapPoint(11, 9000, 0)).toBeNull()
    expect(gameMapPoint(999, 0, 0)).toBeNull()
  })
})
