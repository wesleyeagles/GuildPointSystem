import { useEffect } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '@/Shared/api/client'
import type { ItemGameIcon } from '@/Domain/types/models'
import { subscribeTopicEffect } from '@/Shared/websocket/socketClient'

export const noticeKeys = {
  unseen: ['notices', 'unseen'] as const,
}

/** Um leilão ganho que foi cancelado e teve os pontos devolvidos. */
export interface RefundLot {
  auctionId: number
  items: string
  amount: number
  wonAt: string
  gameIcon?: ItemGameIcon | null
}

export interface AuctionRefundPayload {
  total: number
  cancelledBy: string
  cancelledByDiscordId?: string
  lots: RefundLot[]
}

export type MemberNotice =
  | { id: number; type: 'AUCTION_REFUND'; payload: AuctionRefundPayload; createdAt: string }
  | { id: number; type: string; payload: Record<string, unknown>; createdAt: string }

/** Avisos guardados que esperam o membro clicar em "Entendi"; chegam também pelo WebSocket. */
export function useUnseenNotices(memberId: number | undefined) {
  const queryClient = useQueryClient()

  useEffect(() => {
    if (!memberId) return
    return subscribeTopicEffect(`/topic/notices/${memberId}`, () => {
      void queryClient.invalidateQueries({ queryKey: noticeKeys.unseen })
    })
  }, [memberId, queryClient])

  return useQuery({
    queryKey: noticeKeys.unseen,
    queryFn: () => apiClient<MemberNotice[]>('/notices'),
    enabled: !!memberId,
    staleTime: 60_000,
  })
}

export function useMarkNoticeSeen() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<void>(`/notices/${id}/seen`, { method: 'POST' }),
    onSuccess: (_, id) => {
      queryClient.setQueryData<MemberNotice[]>(noticeKeys.unseen, (list) => list?.filter((n) => n.id !== id))
    },
  })
}
