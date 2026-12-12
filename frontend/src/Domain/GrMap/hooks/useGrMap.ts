import { useQuery } from '@tanstack/react-query'
import { apiClient } from '@/Shared/api/client'
import { useCurrentMember } from '@/Domain/Member/hooks/useMembers'
import { VIEWER_FILES, viewerDocument } from '../viewerDocument'

export function useGrMapAccess() {
  const { data: member } = useCurrentMember()
  return useQuery({ queryKey: ['gr-map-access', member?.id], enabled: !!member,
    queryFn: ({ signal }) => apiClient<{ canView: boolean }>('/private/gr-map/access', { signal, cache: 'no-store' }),
    refetchInterval: 15000, refetchIntervalInBackground: true, staleTime: 0, gcTime: 0, retry: false })
}

export function useGrMapDocument(enabled: boolean) {
  const { data: member } = useCurrentMember()
  return useQuery({ queryKey: ['gr-map-document', member?.id], enabled: enabled && !!member, gcTime: 0, retry: false,
    queryFn: async ({ signal }) => {
      const current = await apiClient<{ id: string; manifest: { files: Record<string, string> } }>('/private/gr-map/current', { signal, cache: 'no-store' })
      if (!/^[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}$/.test(current.id)
        || Object.keys(current.manifest.files).sort().join() !== [...VIEWER_FILES].sort().join()) throw new Error('Snapshot inválido')
      const files: Record<string, string> = {}
      for (const name of VIEWER_FILES) {
        const asset = await apiClient<{ content: string; sha256: string }>(`/private/gr-map/snapshots/${current.id}/${name}`, { signal, cache: 'no-store' })
        const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(asset.content))
        const hash = [...new Uint8Array(digest)].map(v => v.toString(16).padStart(2, '0')).join('')
        if (hash !== current.manifest.files[name] || hash !== asset.sha256) throw new Error('Snapshot incompleto ou alterado')
        files[name] = asset.content
      }
      // Re-check after the potentially long download, before mounting any private data.
      const access = await apiClient<{ canView: boolean }>('/private/gr-map/access', { signal, cache: 'no-store' })
      if (!access.canView) throw new Error('Permissão revogada')
      return { id: current.id, html: viewerDocument(files) }
    } })
}
