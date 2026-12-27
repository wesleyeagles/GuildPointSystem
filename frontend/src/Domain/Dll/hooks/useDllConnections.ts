import { useQuery } from '@tanstack/react-query'
import { apiClient } from '@/Shared/api/client'

export interface DllConnectionsSnapshot {
  queriedAt: string
  windowSeconds: number
  characterCount: number
  groups: { ip: string; characterCount: number; characters: { characterName: string; dllVersion: string | null; lastUploadAt: string }[] }[]
}

export function useDllConnections(memberId: number) {
  return useQuery({
    queryKey: ['admin-dll-connections', memberId],
    queryFn: () => apiClient<DllConnectionsSnapshot>('/dll/connections', { cache: 'no-store' }),
    gcTime: 0,
    staleTime: Infinity,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  })
}
