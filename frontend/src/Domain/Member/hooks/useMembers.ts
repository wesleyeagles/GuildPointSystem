import { useEffect } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '@/Shared/api/client'
import { onSocketReconnect, subscribeTopicEffect } from '@/Shared/websocket/socketClient'
import type { AuctionCharge, EventClaim, Member, PointsModality } from '@/Domain/types/models'
import { authKeys } from '@/Domain/Auth/hooks/useAuth'

export const memberKeys = {
  all: ['members'] as const,
  ranking: ['members', 'ranking'] as const,
  pending: ['members', 'pending'] as const,
  suspended: ['members', 'suspended'] as const,
  detail: (id: number) => ['members', id] as const,
  claims: (id: number) => ['members', id, 'claims'] as const,
  auctionCharges: (id: number) => ['members', id, 'auction-charges'] as const,
  me: ['members', 'me'] as const,
}

export function useMemberRanking() {
  return useQuery({
    queryKey: memberKeys.ranking,
    queryFn: () => apiClient<Member[]>('/members/ranking'),
  })
}

export function usePendingMembers() {
  return useQuery({
    queryKey: memberKeys.pending,
    queryFn: () => apiClient<Member[]>('/members/pending'),
  })
}

export function useSuspendedMembers(enabled = true) {
  return useQuery({
    queryKey: memberKeys.suspended,
    queryFn: () => apiClient<Member[]>('/members/suspended'),
    enabled,
  })
}

export interface PendingMemberNotice {
  memberId: number
  nickname: string
}

/** Moderators: keeps the pending queue live and reports each new registration (toast). */
export function usePendingApprovalsSubscription(onPending: (notice: PendingMemberNotice) => void) {
  const queryClient = useQueryClient()

  useEffect(
    () =>
      subscribeTopicEffect('/topic/approvals', (message) => {
        const payload = JSON.parse(message.body) as { type: string } & Partial<PendingMemberNotice>
        queryClient.invalidateQueries({ queryKey: memberKeys.pending })
        if (payload.type === 'MEMBER_PENDING' && payload.memberId && payload.nickname) {
          onPending({ memberId: payload.memberId, nickname: payload.nickname })
        }
      }),
    [onPending, queryClient],
  )

  useEffect(
    () => onSocketReconnect(() => queryClient.invalidateQueries({ queryKey: memberKeys.pending })),
    [queryClient],
  )
}

export function useMember(id: number) {
  return useQuery({
    queryKey: memberKeys.detail(id),
    queryFn: () => apiClient<Member>(`/members/${id}`),
    enabled: id > 0,
  })
}

export function useCurrentMember() {
  return useQuery({
    queryKey: memberKeys.me,
    queryFn: () => apiClient<Member>('/members/me'),
  })
}

export function useUpdateProfile() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({
      id,
      ...body
    }: {
      id: number
      nickname: string
      raceId: number
      classId: number
      level: number
      avatarUrl?: string
    }) => apiClient<Member>(`/members/${id}/profile`, { method: 'PUT', body }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: authKeys.me })
      queryClient.invalidateQueries({ queryKey: ['equipment', 'board'] })
      queryClient.invalidateQueries({ queryKey: ['quests'] })
    },
  })
}

export function useApproveMember() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, status }: { id: number; status: 'APROVADO' | 'REJEITADO' }) =>
      apiClient<Member>(`/members/${id}/approval`, { method: 'PATCH', body: { status } }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
    },
  })
}

export function useSuspendMember() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, reason }: { id: number; reason?: string }) =>
      apiClient<Member>(`/members/${id}/suspend`, { method: 'POST', body: { reason } }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['parties'] })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

export function useUnsuspendMember() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<Member>(`/members/${id}/unsuspend`, { method: 'POST' }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

/** Líder/Administrador: undoes a deletion (back to APROVADO; Discord/e-mail recovered from the logs). */
export function useRestoreMember() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<Member>(`/members/${id}/restore`, { method: 'POST' }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

/** Líder/Administrador: blocks a member's account for sale through `until` (yyyy-mm-dd), or lifts it (null). */
export function useSetSellBlock() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, until }: { id: number; until: string | null }) =>
      apiClient<Member>(`/members/${id}/sell-block`, { method: 'PUT', body: { until } }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

/** Líder/Administrador: tag "English Player" (the member's DLL shows everything in English). */
export function useSetEnglishPlayer() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, englishPlayer }: { id: number; englishPlayer: boolean }) =>
      apiClient<Member>(`/members/${id}/english-player`, { method: 'PUT', body: { englishPlayer } }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

export function useMemberClaims(id: number) {
  return useQuery({
    queryKey: memberKeys.claims(id),
    queryFn: () => apiClient<EventClaim[]>(`/members/${id}/claims`),
    enabled: id > 0,
  })
}

/** Descontos de leilão do membro (o próprio ou Administrador+). */
export function useMemberAuctionCharges(id: number, enabled = true) {
  return useQuery({
    queryKey: memberKeys.auctionCharges(id),
    queryFn: () => apiClient<AuctionCharge[]>(`/members/${id}/auction-charges`),
    enabled: enabled && id > 0,
  })
}

export function useGrantManualEvent() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ memberId, objectiveId }: { memberId: number; objectiveId: number }) =>
      apiClient<EventClaim>(`/members/${memberId}/manual-event`, {
        method: 'POST',
        body: { objectiveId },
      }),
    onSuccess: (_, { memberId }) => {
      queryClient.invalidateQueries({ queryKey: memberKeys.detail(memberId) })
      queryClient.invalidateQueries({ queryKey: memberKeys.claims(memberId) })
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

export function useAdjustPoints() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({
      id,
      amount,
      modality,
      reason,
    }: {
      id: number
      amount: number
      modality: PointsModality
      reason: string
    }) =>
      apiClient<Member>(`/members/${id}/points`, {
        method: 'POST',
        body: { amount, modality, reason },
      }),
    onSuccess: (_, { id }) => {
      queryClient.invalidateQueries({ queryKey: memberKeys.detail(id) })
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

/** Líder/Administrador: delete a member's account (history kept, login and personal data wiped). */
/** Líder/Administrador: new temporary password for a member (returned once, never stored in plain text). */
export function useResetPassword() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) =>
      apiClient<{ password: string }>(`/members/${id}/reset-password`, { method: 'POST' }),
    onSuccess: (_, id) => {
      queryClient.invalidateQueries({ queryKey: memberKeys.detail(id) })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

/** The logged-in member's own password (currentPassword empty when the account has none yet). */
export function useChangeOwnPassword() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (body: { currentPassword: string; newPassword: string }) =>
      apiClient<void>('/members/me/password', { method: 'PUT', body }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
    },
  })
}

export function useDeleteMember() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => apiClient<void>(`/members/${id}`, { method: 'DELETE' }),
    onSuccess: (_, id) => {
      queryClient.invalidateQueries({ queryKey: memberKeys.detail(id) })
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: ['parties'] })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

export function useUpdateMemberRole() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, role }: { id: number; role: Member['role'] }) =>
      apiClient<Member>(`/members/${id}/role`, { method: 'PATCH', body: { role } }),
    onSuccess: (_, { id }) => {
      queryClient.invalidateQueries({ queryKey: memberKeys.detail(id) })
      queryClient.invalidateQueries({ queryKey: memberKeys.all })
      queryClient.invalidateQueries({ queryKey: authKeys.me })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
    },
  })
}

/** Líder/Administrador: link a member to a Discord account, or unlink with `discordId: null`. */
export function useLinkDiscord() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, discordId }: { id: number; discordId: string | null }) =>
      apiClient<Member>(`/members/${id}/discord`, { method: 'PUT', body: { discordId } }),
    onSuccess: (_, { id }) => {
      queryClient.invalidateQueries({ queryKey: memberKeys.detail(id) })
      queryClient.invalidateQueries({ queryKey: ['logs'] })
      // The backend pushes the refreshed Discord list over the socket; this covers a dropped socket.
      window.setTimeout(() => queryClient.invalidateQueries({ queryKey: ['discord', 'members'] }), 2500)
    },
  })
}
