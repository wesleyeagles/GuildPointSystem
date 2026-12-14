import { GAME_MAP_GEOMETRY, type GameMapGeometry } from './gameMapGeometry'

/** Lado da imagem do mapa: a textura de 400x400 que a janela do mapa do jogo desenha sem esticar. */
export const GAME_MAP_SIDE = 400

/** Limites do mapa no mundo (X e Z), como a janela do mapa do jogo usa. */
export interface GameMapBounds {
  minX: number
  minZ: number
  maxX: number
  maxZ: number
}

export interface GameMapPlacement {
  geometry: GameMapGeometry
  /** Ponto na imagem de GAME_MAP_SIDE x GAME_MAP_SIDE (como o jogo desenha). */
  px: number
  py: number
}

/**
 * Onde (x, z) do mundo cai na imagem do mapa {@code code}, pela mesma conta do marcador do jogo (0x678ED2 no
 * cliente): deslocamento do registro + (x - minX) * largura / (maxX - minX).
 * live = limites que a DLL enviou (valem mais: seguem um patch); sem eles, os tirados dos arquivos do cliente.
 * null = mapa sem imagem/limites conhecidos ou ponto fora do mapa.
 */
export function gameMapPoint(code: number, x: number, z: number, live?: GameMapBounds | null): GameMapPlacement | null {
  const geometry = GAME_MAP_GEOMETRY[code]
  const box = live ?? geometry?.box
  if (!geometry || !box || box.maxX <= box.minX || box.maxZ <= box.minZ) return null
  const px = geometry.offsetX + ((x - box.minX) * geometry.width) / (box.maxX - box.minX)
  const py = geometry.offsetY + ((box.maxZ - z) * geometry.height) / (box.maxZ - box.minZ)
  if (!(px >= 0 && py >= 0 && px <= GAME_MAP_SIDE && py <= GAME_MAP_SIDE)) return null
  return { geometry, px, py }
}
