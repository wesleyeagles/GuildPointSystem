import { useQuery } from '@tanstack/react-query'
import { apiClient } from '@/Shared/api/client'

/**
 * DROP = anúncio do servidor, PARTY = loot da PT, REWARD = recompensa de dungeon/Citadel, BOX = item que saiu de uma
 * caixa de recompensa aberta (DLL 1.59.0+, lido nas bolsas).
 */
export type LootKind = 'DROP' | 'PARTY' | 'REWARD' | 'BOX'

/** Um loot de membro lido pela DLL (1.49.0+) no chat do sistema do jogo. */
export interface LootRow {
  id: number
  memberId: number
  nickname: string
  /** Nome do personagem como veio no chat. */
  looter: string
  kind: LootKind
  item: string
  quantity: number
  lootedAt: string
  /** Quantos membros com a DLL viram a mesma linha. */
  seenBy: number
  /** BD pelo nome da recompensa (REWARD) ou da caixa aberta (BOX); null se o nome não diz. */
  dungeon: string | null
  /** Caixa de onde o item saiu (só BOX). */
  source: string | null
}

/** Um membro numa BD num dia de Brasília (Admin → Loot, BDs terminadas). */
export interface DungeonDay {
  /** yyyy-mm-dd, dia de Brasília. */
  day: string
  memberId: number
  nickname: string
  /** "Mid Citadel", "BD 50-55"… ou "Outra" quando o nome da recompensa não diz. */
  dungeon: string
  /** Vezes que terminou: caixas que chegam juntas (BD + quests + Epic) contam uma. */
  runs: number
  /** Caixas de recompensa recebidas. */
  rewards: number
  firstAt: string
  lastAt: string
  items: string[]
}

/** BDs terminadas com recompensa: hoje (days=1) e os dias antes. */
export function useLootDungeons(days: number) {
  return useQuery({
    queryKey: ['loot', 'dungeons', days],
    queryFn: () => apiClient<DungeonDay[]>(`/loot/dungeons?days=${days}`),
    refetchInterval: 30_000,
    placeholderData: (previous) => previous,
  })
}

export interface LootPage {
  items: LootRow[]
  /** Linhas no filtro inteiro. */
  total: number
  page: number
  size: number
}

export const LOOT_PAGE_SIZE = 50

export interface LootQuery {
  nickname: string
  item: string
  kind: LootKind | ''
  days: number
  /** A partir de 0. */
  page: number
}

export function useLoot(query: LootQuery) {
  return useQuery({
    queryKey: ['loot', query],
    queryFn: () => {
      const params = new URLSearchParams({ days: String(query.days), page: String(query.page), size: String(LOOT_PAGE_SIZE) })
      if (query.nickname.trim()) params.set('nickname', query.nickname.trim())
      if (query.item.trim()) params.set('item', query.item.trim())
      if (query.kind) params.set('kind', query.kind)
      return apiClient<LootPage>(`/loot?${params}`)
    },
    refetchInterval: 30_000,
    placeholderData: (previous) => previous,
  })
}
