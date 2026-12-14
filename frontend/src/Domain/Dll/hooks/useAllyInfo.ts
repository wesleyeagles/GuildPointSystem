import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { API_BASE, apiClient } from '@/Shared/api/client'
import type { DllRelease } from './useDll'

/** Personagem liberado para o Mapa Geral (além de Líder/Admin, que sempre veem). */
export interface MapOverviewViewer {
  id: number
  name: string
  note: string | null
  createdAt: string
}

export const allyInfoKeys = {
  releases: ['dll', 'releases', 'allyinfo'] as const,
  viewers: ['map-overview', 'viewers'] as const,
}

/** Versões da DLL dos aliados (allyinfo), mais recente primeiro. */
export function useAllyInfoReleases() {
  return useQuery({
    queryKey: allyInfoKeys.releases,
    queryFn: () => apiClient<DllRelease[]>('/dll/releases?channel=allyinfo'),
  })
}

/** .zip com o version.dll da allyinfo, para mandar aos aliados. */
export function allyInfoDownloadUrl(release: DllRelease) {
  return `${API_BASE}/dll/download?channel=allyinfo&v=${encodeURIComponent(release.version)}`
}

export function useMapOverviewViewers() {
  return useQuery({
    queryKey: allyInfoKeys.viewers,
    queryFn: () => apiClient<MapOverviewViewer[]>('/map-overview/viewers'),
  })
}

export function useAddMapOverviewViewer() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (body: { name: string; note: string }) =>
      apiClient<MapOverviewViewer[]>('/map-overview/viewers', { method: 'POST', body }),
    onSuccess: (data) => queryClient.setQueryData(allyInfoKeys.viewers, data),
  })
}

export function useRemoveMapOverviewViewer() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<MapOverviewViewer[]>(`/map-overview/viewers/${id}`, { method: 'DELETE' }),
    onSuccess: (data) => queryClient.setQueryData(allyInfoKeys.viewers, data),
  })
}
