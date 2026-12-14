import { useEffect } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { API_BASE, ApiError, apiClient, getToken } from '@/Shared/api/client'
import { formatApiError } from '@/Shared/utils/formatApiError'
import { onSocketReconnect, subscribeTopicEffect } from '@/Shared/websocket/socketClient'
import { syncAccessKeys } from '@/Domain/CharacterStatus/hooks/useSyncAccess'

/** Versão da DLL publicada pela administração. */
export interface DllRelease {
  id: number
  version: string
  notes: string | null
  fileName: string
  fileSize: number
  publishedBy: string | null
  publishedAt: string
  /** Publicada com o version.dll assinado: as DLLs instaladas se atualizam sozinhas. */
  autoUpdate: boolean
}

/** Versão da DLL de cada membro (painel da administração). */
export interface MemberDll {
  memberId: number
  nickname: string
  dllVersion: string | null
  lastSyncAt: string | null
  outdated: boolean
}

export const dllKeys = {
  latest: ['dll', 'latest'] as const,
  releases: ['dll', 'releases'] as const,
  members: ['dll', 'members'] as const,
}

/** Antes da primeira publicação no site, o download usa o arquivo de frontend/public. */
const FALLBACK_DOWNLOAD_URL = '/version.rar?v=1.0.0'

/** Primeira versão da DLL com atualização automática assinada. */
const FIRST_AUTO_UPDATE_VERSION = [1, 2, 0]

/** A versão instalada é igual ou mais nova que `minimum` (ex.: [1, 7, 0]); sem versão, não. */
export function dllAtLeast(installed: string | null | undefined, minimum: readonly number[]) {
  if (!installed) return false
  const parts = installed.split('.').map(Number)
  if (parts.some(Number.isNaN)) return false
  for (let i = 0; i < minimum.length; i++) {
    const diff = (parts[i] ?? 0) - minimum[i]
    if (diff !== 0) return diff > 0
  }
  return true
}

/** A DLL instalada se troca sozinha pela release publicada (assinada e instalada >= 1.2.0). */
export function dllUpdatesItself(installed: string | null | undefined, latest: DllRelease | null | undefined) {
  return !!latest?.autoUpdate && dllAtLeast(installed, FIRST_AUTO_UPDATE_VERSION)
}

/** Temporarily quiet this manual release; signed or subsequent releases use normal notices. */
export function dllReleaseNoticeEnabled(latest: DllRelease | null | undefined) {
  return !!latest && (latest.version !== '1.52.2' || latest.autoUpdate)
}

/** Link do botão "Download DLL": sempre a versão mais recente publicada. */
export function dllDownloadUrl(latest: DllRelease | null | undefined) {
  if (latest?.version === '1.52.3' && latest.autoUpdate) return '/downloads/CerberusBags-1.52.3.zip'
  return latest ? `${API_BASE}/dll/download?v=${encodeURIComponent(latest.version)}` : FALLBACK_DOWNLOAD_URL
}

export function useLatestDll(enabled = true) {
  return useQuery({
    queryKey: dllKeys.latest,
    // 204 enquanto nada foi publicado: apiClient devolve undefined.
    queryFn: async () => (await apiClient<DllRelease | undefined>('/dll/latest')) ?? null,
    enabled,
    staleTime: 5 * 60_000,
  })
}

/** Nova versão publicada: atualiza o aviso de todo mundo na hora. */
export function useDllReleaseSubscription() {
  const queryClient = useQueryClient()
  useEffect(() => {
    const refresh = () => {
      queryClient.invalidateQueries({ queryKey: ['dll'] })
      queryClient.invalidateQueries({ queryKey: syncAccessKeys.me })
    }
    const unsubscribe = subscribeTopicEffect('/topic/dll-release', refresh)
    const offReconnect = onSocketReconnect(refresh)
    return () => {
      unsubscribe()
      offReconnect()
    }
  }, [queryClient])
}

export function useDllReleases() {
  return useQuery({ queryKey: dllKeys.releases, queryFn: () => apiClient<DllRelease[]>('/dll/releases') })
}

export function useMemberDlls() {
  return useQuery({ queryKey: dllKeys.members, queryFn: () => apiClient<MemberDll[]>('/dll/members') })
}

/** Admin-only recent game uploads; IPs never travel on public socket topics. */
export interface DllConnection {
  memberId: number
  nickname: string
  character: string
  ip: string
  lastUploadAt: string
  dllVersion: string | null
  sameIpCharacters: number
}

export function useDllConnections() {
  return useQuery({ queryKey: ['dll', 'connections'], queryFn: () => apiClient<DllConnection[]>('/dll/connections') })
}

export function usePublishDll() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({
      version,
      notes,
      dll,
      signature,
      file,
      channel,
    }: {
      /** "allyinfo" = DLL dos aliados (versões e atualização à parte); vazio = a nossa. */
      channel?: 'allyinfo'
      version: string
      notes: string
      /** version.dll e version.dll.sig (tools/dll-signing.ps1): atualização automática. */
      dll: File | null
      signature: File | null
      /** .rar/.zip para download manual; opcional com a DLL assinada (o site gera um .zip). */
      file: File | null
    }) => {
      const formData = new FormData()
      if (channel) formData.append('channel', channel)
      formData.append('version', version)
      if (notes.trim()) formData.append('notes', notes)
      if (dll) formData.append('dll', dll)
      if (signature) formData.append('signature', signature)
      if (file) formData.append('file', file)
      const token = getToken()
      const response = await fetch(`${API_BASE}/dll/releases`, {
        method: 'POST',
        headers: token ? { Authorization: `Bearer ${token}` } : {},
        body: formData,
      })
      if (!response.ok) {
        let message = response.statusText
        try {
          const err = (await response.json()) as { message?: string }
          if (err.message) message = err.message
        } catch {
          /* ignore */
        }
        throw new ApiError(formatApiError(message), response.status)
      }
      return (await response.json()) as DllRelease
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['dll'] })
      queryClient.invalidateQueries({ queryKey: syncAccessKeys.me })
    },
  })
}

/** Ajustes visuais que a DLL de todos aplica (Admin -> DLL): % das setas da PT e da guild do jogo. */
export interface DllDisplaySettings {
  partyArrowScale: number
  guildArrowScale: number
  /** Distância das setas até o alvo, em % da normal (100 = centro da seta onde ficaria no tamanho normal). */
  arrowDistance: number
  /** Seta de marcação da guild (Ctrl+Shift+clique de Líder/Admin): tamanho em % e cor RRGGBB. */
  markerArrowScale: number
  markerColor: string
  updatedBy: string | null
  updatedAt: string | null
}

export const ARROW_SCALE_MIN = 50
export const ARROW_SCALE_MAX = 500
export const ARROW_DISTANCE_MIN = 0
export const ARROW_DISTANCE_MAX = 200

export function useDllDisplaySettings() {
  return useQuery({
    queryKey: ['dll', 'display'] as const,
    queryFn: () => apiClient<DllDisplaySettings>('/dll/display'),
  })
}

export function useUpdateDllDisplaySettings() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (body: {
      partyArrowScale: number
      guildArrowScale: number
      arrowDistance: number
      markerArrowScale: number
      markerColor: string
    }) =>
      apiClient<DllDisplaySettings>('/dll/display', { method: 'PUT', body }),
    onSuccess: (data) => queryClient.setQueryData(['dll', 'display'], data),
  })
}
