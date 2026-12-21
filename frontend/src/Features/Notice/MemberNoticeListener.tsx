import { useAuthContext } from '@/Features/Auth/contexts/AuthContext'
import { useMarkNoticeSeen, useUnseenNotices, type AuctionRefundPayload } from '@/Domain/Notice/hooks/useNotices'
import { RefundNoticeDialog } from './RefundNoticeDialog'

/** Montado uma vez no layout: abre, um de cada vez, os avisos guardados que o membro ainda não viu. */
export function MemberNoticeListener() {
  const { user } = useAuthContext()
  const { data: notices } = useUnseenNotices(user?.memberId)
  const markSeen = useMarkNoticeSeen()

  const notice = notices?.find((n) => n.type === 'AUCTION_REFUND')
  if (!notice || !user) return null

  return (
    <RefundNoticeDialog
      key={notice.id}
      nickname={user.nickname ?? ''}
      payload={notice.payload as AuctionRefundPayload}
      closing={markSeen.isPending}
      onClose={() => markSeen.mutate(notice.id)}
    />
  )
}
