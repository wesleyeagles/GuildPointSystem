import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '@/Shared/api/client'

export const enemyRadarKeys = { all: ['enemy-radar'] as const }

/** Guild inimiga: o nome tem que ser igual ao do jogo (maiúsculas contam). */
export interface EnemyGuild {
  id: number
  name: string
  createdAt: string
  /** Guild nossa: a DLL 1.64.0+ desenha a barra de HP em cima de quem é dela (não entra no radar). */
  ally: boolean
}

/** Jogador de guild inimiga visto pela DLL de um membro nos últimos minutos. */
export interface EnemySighting {
  nick: string
  guild: string
  /** Mapa e região de quem viu (último local enviado pela DLL dele). */
  map: string | null
  region: string | null
  seenBy: string
  ageSeconds: number
}

/** Ícone em cima do ponto do inimigo no Mapa Geral e no mapa do jogo (DLL 1.89.0+). */
export type EnemyHighlightIcon = 1 | 2 | 3 | 4

export const ENEMY_HIGHLIGHT_ICONS: { value: EnemyHighlightIcon; label: string; symbol: string }[] = [
  { value: 1, label: 'Coroa', symbol: '👑' },
  { value: 2, label: 'Caveira', symbol: '💀' },
  { value: 3, label: 'Estrela', symbol: '⭐' },
  { value: 4, label: 'X', symbol: '✖' },
]

/** Inimigo em destaque pelo nick: o ponto dele fica por cima dos outros, com o ícone em cima. */
export interface EnemyHighlight {
  id: number
  nick: string
  icon: EnemyHighlightIcon
  createdAt: string
}

export interface EnemyRadarView {
  canConfigure: boolean
  gamePointsEnabled?: boolean
  guilds: EnemyGuild[]
  sightings: EnemySighting[]
  highlights?: EnemyHighlight[]
}

export function useEnemyRadar() {
  return useQuery({
    queryKey: enemyRadarKeys.all,
    queryFn: () => apiClient<EnemyRadarView>('/enemy-radar'),
    staleTime: 5_000,
    refetchInterval: 10_000,
  })
}

export function useAddEnemyGuild() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (name: string) => apiClient<EnemyRadarView>('/enemy-radar/guilds', { method: 'POST', body: { name } }),
    onSuccess: (data) => queryClient.setQueryData(enemyRadarKeys.all, data),
  })
}

export function useAddAllyGuild() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (name: string) =>
      apiClient<EnemyRadarView>('/enemy-radar/guilds', { method: 'POST', body: { name, ally: true } }),
    onSuccess: (data) => queryClient.setQueryData(enemyRadarKeys.all, data),
  })
}

/** Mesmo nick de novo (sem diferença de maiúsculas) só troca o ícone. */
export function useAddEnemyHighlight() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (body: { nick: string; icon: EnemyHighlightIcon }) =>
      apiClient<EnemyRadarView>('/enemy-radar/highlights', { method: 'POST', body }),
    onSuccess: (data) => queryClient.setQueryData(enemyRadarKeys.all, data),
  })
}

export function useRemoveEnemyHighlight() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<EnemyRadarView>(`/enemy-radar/highlights/${id}`, { method: 'DELETE' }),
    onSuccess: (data) => queryClient.setQueryData(enemyRadarKeys.all, data),
  })
}

export function useRemoveEnemyGuild() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<EnemyRadarView>(`/enemy-radar/guilds/${id}`, { method: 'DELETE' }),
    onSuccess: (data) => queryClient.setQueryData(enemyRadarKeys.all, data),
  })
}


export function useUpdateEnemyRadarSettings() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (gamePointsEnabled: boolean) =>
      apiClient<EnemyRadarView>('/enemy-radar/settings', { method: 'PUT', body: { gamePointsEnabled } }),
    onSuccess: (data) => queryClient.setQueryData(enemyRadarKeys.all, data),
  })
}
