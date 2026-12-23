import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '@/Shared/api/client'

/** type: 0 Toys, 1 Garland, 2 Star. points/needed: null quando a página da Cerberus não traz. */
export interface Decoration {
  type: number
  level: number
  points: number | null
  needed: number | null
}

export interface RaceView {
  race: number
  readAt: string | null
  decorations: Decoration[]
}

export interface BoardEntry {
  rank: number
  name: string
  points: number
  /** Membro aprovado da guild. */
  guild: boolean
}

export interface BoardView {
  readAt: string | null
  /** Toys, Garland, Star. */
  columns: BoardEntry[][]
}

export interface Placement {
  nickname: string
  board: 'DAY' | 'TOP'
  type: number
  rank: number
  points: number
}

export interface MemberCount {
  nickname: string
  count: number
  points: number
}

export interface QuestConfig {
  questPoints: number
  dailyCap: number
  updatedBy: string | null
}

export interface QuestStats {
  mine: { count: number; points: number }
  today: MemberCount[]
  event: MemberCount[]
  config: QuestConfig
  canConfigure: boolean
}

export interface LiveMob {
  name: string
  /** 1..3 = grau; 4 = árvore; 5 = Mini-Tree. */
  grade: number
  x: number
  z: number
  ageSeconds: number
}

export interface DecorationSample {
  race: number
  type: number
  level: number
  points: number | null
  readAt: string
}

export interface NewYearOverview {
  race: number
  endsAt: string
  running: boolean
  races: RaceView[]
  day: BoardView
  top: BoardView
  guild: Placement[]
  mine: Placement[]
  quests: QuestStats
  liveMobs: LiveMob[]
  history: DecorationSample[]
}

export const newYearKeys = { all: ['new-year'] as const }

export function useNewYear() {
  return useQuery({
    queryKey: newYearKeys.all,
    queryFn: () => apiClient<NewYearOverview>('/new-year'),
    refetchInterval: 30_000,
  })
}

export function useUpdateNewYearConfig() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (body: { questPoints: number; dailyCap: number }) =>
      apiClient<QuestConfig>('/new-year/config', { method: 'PUT', body }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: newYearKeys.all }),
  })
}
