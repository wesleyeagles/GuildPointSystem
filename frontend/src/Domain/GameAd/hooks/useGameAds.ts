import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { API_BASE, ApiError, apiClient, getToken } from '@/Shared/api/client'
import { formatApiError } from '@/Shared/utils/formatApiError'

export const gameAdKeys = {
  all: ['game-ad'] as const,
}

/** MP4 guardado no site para tocar no canto do jogo (DLL 1.94.0+). */
export interface GameAd {
  id: number
  name: string
  size: number
  sha256: string
  uploadedBy: string | null
  createdAt: string
}

/** O último "Tocar agora"; live = ainda dentro da janela em que a DLL toca para quem está online. */
export interface GameAdPlaying {
  adId: number
  name: string
  startedBy: string | null
  startedAt: string
  live: boolean
  /** false = só a lista em audience (nicks). */
  allMembers: boolean
  audience: string[]
  /** Personagens aliados (DLL allyinfo 1.5.0+) que também recebem. */
  characters: string[]
}

/** Só vem preenchido para Admin/Líder. */
export interface GameAdView {
  canManage: boolean
  ads: GameAd[]
  playing: GameAdPlaying | null
  maxBytes: number
}

export function useGameAds() {
  return useQuery({
    queryKey: gameAdKeys.all,
    queryFn: () => apiClient<GameAdView>('/ads'),
    staleTime: 15_000,
    refetchInterval: 30_000,
  })
}

export function useUploadGameAd() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ file, name }: { file: File; name: string }) => {
      const formData = new FormData()
      formData.append('file', file)
      if (name.trim()) formData.append('name', name.trim())
      const token = getToken()
      const response = await fetch(`${API_BASE}/ads`, {
        method: 'POST',
        headers: token ? { Authorization: `Bearer ${token}` } : {},
        body: formData,
      })
      if (!response.ok) {
        let message = response.status === 413 ? 'Arquivo grande demais.' : response.statusText
        try {
          const err = (await response.json()) as { message?: string }
          if (err.message) message = err.message
        } catch {
          /* ignore */
        }
        throw new ApiError(formatApiError(message), response.status)
      }
      return (await response.json()) as GameAdView
    },
    onSuccess: (data) => queryClient.setQueryData(gameAdKeys.all, data),
  })
}

export function usePlayGameAd() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, allMembers, memberIds, characters }: { id: number; allMembers: boolean; memberIds: number[]; characters: string[] }) =>
      apiClient<GameAdView>(`/ads/${id}/play`, { method: 'POST', body: { allMembers, memberIds, characters } }),
    onSuccess: (data) => queryClient.setQueryData(gameAdKeys.all, data),
  })
}

export function useDeleteGameAd() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<GameAdView>(`/ads/${id}`, { method: 'DELETE' }),
    onSuccess: (data) => queryClient.setQueryData(gameAdKeys.all, data),
  })
}
