import { useEffect, useRef } from 'react'
import { createPortal } from 'react-dom'
import type { AuctionRefundPayload } from '@/Domain/Notice/hooks/useNotices'
import { AuctionItemIcon } from '@/Features/Auction/components/AuctionItemIcon/AuctionItemIcon'
import { Button } from '@/Shared/ui/components/Button/Button'
import '@/Features/Auth/Auth.styles.scss'
import './RefundNoticeDialog.styles.scss'

function DiscordIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
      <path d="M20.3 4.4A19.8 19.8 0 0 0 15.4 3l-.6 1.3a18.3 18.3 0 0 0-5.5 0L8.6 3a19.7 19.7 0 0 0-4.9 1.5C.6 9.1-.3 13.7.1 18.2a19.9 19.9 0 0 0 6 3l1.3-2.1a12.9 12.9 0 0 1-2-1l.5-.4a14.2 14.2 0 0 0 12.2 0l.5.4a12.9 12.9 0 0 1-2 1l1.3 2.1a19.8 19.8 0 0 0 6-3c.5-5.2-.9-9.8-3.6-13.8ZM8 15.5c-1.2 0-2.2-1.1-2.2-2.4S6.8 10.7 8 10.7s2.2 1.1 2.2 2.4-1 2.4-2.2 2.4Zm8 0c-1.2 0-2.2-1.1-2.2-2.4s1-2.4 2.2-2.4 2.2 1.1 2.2 2.4-1 2.4-2.2 2.4Z" />
    </svg>
  )
}

const formatWonAt = (iso: string) =>
  new Date(iso).toLocaleString('pt-BR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }).replace(',', '')

interface RefundNoticeDialogProps {
  nickname: string
  payload: AuctionRefundPayload
  closing: boolean
  onClose: () => void
}

/** Janela "Reembolso de leilão": pontos devolvidos de leilões ganhos que foram cancelados. */
export function RefundNoticeDialog({ nickname, payload, closing, onClose }: RefundNoticeDialogProps) {
  const cardRef = useRef<HTMLDivElement>(null)
  const lots = payload.lots ?? []
  const many = lots.length > 1
  const discordUrl = payload.cancelledByDiscordId ? `https://discord.com/users/${payload.cancelledByDiscordId}` : null

  useEffect(() => {
    cardRef.current?.querySelector<HTMLButtonElement>('[data-autofocus]')?.focus()
  }, [])

  const by = <strong>{payload.cancelledBy}</strong>

  return createPortal(
    <div className="modal-overlay" role="presentation">
      <div ref={cardRef} className="modal-card refund-notice" role="alertdialog" aria-modal="true" aria-labelledby="refund-notice-title">
        <div className="auth-window-bar">
          <span id="refund-notice-title">Reembolso de leilão</span>
          <span className="auth-window-bar__code">PTS</span>
        </div>
        <div className="auth-card-content refund-notice__body">
          <div className="refund-notice__hero">
            <div className="refund-notice__amount">
              +{payload.total}
              <small>pts</small>
            </div>
            <div className="refund-notice__hero-text">
              voltaram para o seu saldo
              <span>Olá, {nickname}</span>
            </div>
          </div>

          <p className="refund-notice__message">
            {many ? (
              <>
                Os <strong>{lots.length} leilões</strong> que você ganhou abaixo foram cancelados
              </>
            ) : (
              'O leilão que você ganhou abaixo foi cancelado'
            )}{' '}
            por {by}, e os pontos que você pagou foram devolvidos.
          </p>

          <div className="refund-notice__list-title">{many ? 'Leilões cancelados' : 'Leilão cancelado'}</div>
          <ul className="refund-notice__list">
            {lots.map((lot) => (
              <li key={lot.auctionId} className="refund-notice__lot">
                <AuctionItemIcon
                  size={40}
                  item={{
                    itemId: 0,
                    itemName: lot.items.replace(/^\(\dGR\)\s*/, ''),
                    imageUrl: null,
                    quantity: 1,
                    gameIcon: lot.gameIcon ?? null,
                  }}
                />
                <div>
                  <div className="refund-notice__lot-name">{lot.items}</div>
                  <div className="refund-notice__lot-meta">
                    #{String(lot.auctionId).padStart(3, '0')} · ganho em {formatWonAt(lot.wonAt)}
                    <em className="refund-notice__tag">Cancelado</em>
                  </div>
                </div>
                <span className="refund-notice__lot-points">+{lot.amount} pts</span>
              </li>
            ))}
          </ul>

          {many && (
            <div className="refund-notice__total">
              <span>Total devolvido</span>
              <b>+{payload.total} pts</b>
            </div>
          )}

          <div className="refund-notice__note">
            <DiscordIcon />
            <span>
              Dúvidas? Fale com{' '}
              {discordUrl ? (
                <a href={discordUrl} target="_blank" rel="noreferrer">
                  {payload.cancelledBy}
                </a>
              ) : (
                <b>{payload.cancelledBy}</b>
              )}{' '}
              no Discord.
            </span>
          </div>

          <div className="refund-notice__actions">
            {discordUrl && (
              <Button type="button" variant="secondary" className="refund-notice__discord" onClick={() => window.open(discordUrl, '_blank', 'noopener')}>
                <DiscordIcon />
                Abrir Discord
              </Button>
            )}
            <Button data-autofocus type="button" variant="primary" loading={closing} onClick={onClose}>
              Entendi
            </Button>
          </div>
        </div>
      </div>
    </div>,
    document.body,
  )
}
