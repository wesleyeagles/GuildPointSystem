import { useCallback, useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import {
  useAuction,
  useAuctions,
  useAuctionTieBreak,
  useCancelAuction,
  useConfirmAuctionDelivery,
  useDeleteAuction,
  useAuctionAdminAction,
  useExtendAuction,
  usePlaceBid,
} from '@/Domain/Auction/hooks/useAuction'
import { useAuthContext } from '@/Features/Auth/contexts/AuthContext'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'
import { useGameMail } from '@/Shared/hooks/useGameMail'
import { canResolveAuctionMailAttachment, resolveAuctionMailAttachment } from '@/Domain/Auction/auctionMail'
import { formatAuctionItems, isAuctionFinished } from '@/Domain/types/models'
import { useCurrentMember } from '@/Domain/Member/hooks/useMembers'
import { sellBlockedUntil } from '@/Features/Dashboard/utils/sellBlock'
import { useItem } from '@/Domain/Item/hooks/useItems'
import { useItemSeeds } from '@/Domain/Seed/hooks/useItemSeeds'
import { Roulette } from '@/Features/Auction/components/Roulette/Roulette'
import type { RoulettePhase } from '@/Features/Auction/components/Roulette/Roulette.types'
import { Button } from '@/Shared/ui/components/Button/Button'
import { ConfirmDialog } from '@/Shared/ui/components/ConfirmDialog/ConfirmDialog'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { ItemCard } from '@/Features/Items/components/ItemCard/ItemCard'
import type { Auction, AuctionItem, SeedOption } from '@/Domain/types/models'
import { formatStartsAt, formatTime, pausedSeconds, useCountdown } from '@/Features/Auction/hooks/useCountdown'
import { useFillViewport } from '@/Features/Auction/hooks/useFillViewport'
import { AuctionChat } from '@/Features/Auction/components/AuctionChat/AuctionChat'
import { AuctionViewers } from '@/Features/Auction/components/AuctionViewers/AuctionViewers'
import { ItemQuantity } from '@/Shared/ui/components/ItemQuantity/ItemQuantity'
import { ManageAuctionBids } from './components/ManageAuctionBids/ManageAuctionBids'
import './Auction.styles.scss'

// ─── Single auction item card (fetches full data) ─────────────────────────────

function AuctionItemCard({
  auctionItem,
  weaponCasts,
}: {
  auctionItem: AuctionItem
  weaponCasts: SeedOption[]
}) {
  const { data: item } = useItem(auctionItem.itemId)

  if (!item) {
    return (
      <div className="auction-item-placeholder">
        {auctionItem.imageUrl && (
          <img src={auctionItem.imageUrl} alt={auctionItem.itemName} className="auction-item-placeholder__img" />
        )}
        <span>{auctionItem.itemName}</span>
        <ItemQuantity quantity={auctionItem.quantity} />
      </div>
    )
  }

  return (
    <div className="auction-item-wrap">
      <ItemCard
        item={item}
        canAdmin={false}
        onDelete={() => {}}
        weaponCasts={weaponCasts}
        quantity={auctionItem.quantity}
      />
    </div>
  )
}

// ─── Page ─────────────────────────────────────────────────────────────────────

const STATUS_LABEL: Record<string, string> = {
  SCHEDULED: 'Em breve',
  PAUSED: 'Pausado',
  OPEN: 'Aberto',
  DOLE: 'DOLE',
  TIE_BREAK: 'Empate',
  CLOSED: 'Encerrado',
  CANCELLED: 'Cancelado',
}

/** Lance novo: no mínimo o atual + isso (o servidor confere também). */
const MIN_INCREMENT = 10

/** Mesmo lote = mesmos itens nas mesmas quantidades (a ordem nao importa). */
function lotKey(auction: Pick<Auction, 'items'>) {
  return (auction.items ?? []).map((i) => `${i.itemId}x${i.quantity}`).sort().join('|')
}

/** Com o maior lance (sozinho ou empatado). */
function leads(auction: Auction, memberId: number) {
  return auction.tied ? (auction.tiedMemberIds ?? []).includes(memberId) : auction.leaderId === memberId
}

const ACTIVE = new Set(['OPEN', 'DOLE', 'TIE_BREAK', 'PAUSED'])
const QUICK_INCREMENTS = [10, 50, 100, 500]
const EXTEND_OPTIONS = [
  { minutes: 1, label: '+1 min' },
  { minutes: 5, label: '+5 min' },
  { minutes: 15, label: '+15 min' },
  { minutes: 30, label: '+30 min' },
  { minutes: 60, label: '+1 h' },
]
const FEEDBACK_MS = 4000

type BidFeedback = { kind: 'ok' | 'error'; text: string }

export function AuctionDetailPage() {
  const { id } = useParams<{ id: string }>()
  const auctionId = Number(id)

  const navigate = useNavigate()
  const fillViewport = useFillViewport<HTMLDivElement>()
  const { showToast } = useAppToast()
  const { hasRole } = useAuthContext()
  const canManage = hasRole('ADMINISTRADOR') // Líder ranks above Administrador
  const mailSender = 'boi'
  const { canPrepareMail, preparingMail, prepareMail } = useGameMail(canManage, mailSender)

  // Someone deleted this auction while we were watching it.
  const onDeleted = useCallback(() => {
    showToast(`Leilão #${String(auctionId).padStart(3, '0')} foi excluído.`, 'info')
    navigate('/auctions')
  }, [auctionId, navigate, showToast])

  const { data: auction, isLoading, isError } = useAuction(auctionId, onDeleted)
  const { data: allAuctions = [] } = useAuctions()
  const tieBreak = useAuctionTieBreak(auctionId)
  const { data: member } = useCurrentMember()
  const { data: weaponCasts = [] } = useItemSeeds('WEAPON_CAST')
  const placeBid = usePlaceBid()
  const cancelAuction = useCancelAuction()
  const confirmDelivery = useConfirmAuctionDelivery()
  const deleteAuction = useDeleteAuction()
  const extendAuction = useExtendAuction()
  const startAuction = useAuctionAdminAction('start')
  const pauseAuction = useAuctionAdminAction('pause')
  const resumeAuction = useAuctionAdminAction('resume')

  const [bidAmount, setBidAmount] = useState('')
  const [feedback, setFeedback] = useState<BidFeedback | null>(null)
  const [rouletteShown, setRouletteShown] = useState(false)
  const [rouletteStopped, setRouletteStopped] = useState(false)
  const [confirm, setConfirm] = useState<'cancel' | 'delete' | 'delivery' | null>(null)
  const closeConfirm = useCallback(() => setConfirm(null), [])

  const remaining = useCountdown(auction?.endsAt ?? '')
  const untilStart = useCountdown(auction?.status === 'SCHEDULED' ? (auction.startsAt ?? '') : '')

  useEffect(() => {
    if (!feedback) return
    const timer = setTimeout(() => setFeedback(null), FEEDBACK_MS)
    return () => clearTimeout(timer)
  }, [feedback])

  // Once this viewer has watched a tie-break start, the winner stays hidden until the wheel stops.
  if (auction?.status === 'TIE_BREAK' && !rouletteShown) setRouletteShown(true)

  const tieSegments = auction?.tied
    ? auction.tiedMemberNicknames.map((nickname, i) => ({
        id: auction.tiedMemberIds[i] ?? i,
        label: nickname,
      }))
    : []

  const submitBid = async (amount: number) => {
    if (!amount || amount < 1) return
    const current = auction?.currentBid ?? 0
    // Igualar e o all-in (todo o saldo) passam; superar exige +10. O servidor confere de novo.
    const allIn = amount === (member?.availablePoints ?? -1)
    if (amount !== current && !allIn && amount < current + MIN_INCREMENT) {
      setFeedback({ kind: 'error', text: `O lance mínimo é ${current + MIN_INCREMENT} (lance atual ${current} + ${MIN_INCREMENT}), ou all-in com todo o seu saldo.` })
      return
    }
    try {
      await placeBid.mutateAsync({ id: auctionId, amount })
      setFeedback({ kind: 'ok', text: `Lance de ${amount} pts aceito.` })
      setBidAmount('')
    } catch (err) {
      setFeedback({ kind: 'error', text: err instanceof Error ? err.message : 'Lance recusado.' })
    }
  }

  const quickBid = (increment: number) => {
    const current = auction?.currentBid ?? 0
    setBidAmount(String(current + increment))
  }

  const handleCancel = async () => {
    try {
      await cancelAuction.mutateAsync(auctionId)
      showToast('Leilão encerrado. Pontos reservados devolvidos.', 'success')
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível encerrar o leilão.', 'error')
    } finally {
      setConfirm(null)
    }
  }

  const handleExtend = async (minutes: number, label: string) => {
    try {
      await extendAuction.mutateAsync({ id: auctionId, minutes })
      showToast(`${label} adicionados ao leilão.`, 'success')
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível adicionar tempo.', 'error')
    }
  }

  const runAdminAction = async (
    mutation: typeof startAuction,
    success: string,
    failure: string,
  ) => {
    try {
      await mutation.mutateAsync(auctionId)
      showToast(success, 'success')
    } catch (err) {
      showToast(err instanceof Error ? err.message : failure, 'error')
    }
  }

  const handleDelete = async () => {
    try {
      await deleteAuction.mutateAsync(auctionId)
      showToast('Leilão excluído.', 'success')
      navigate('/auctions')
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível excluir o leilão.', 'error')
      setConfirm(null)
    }
  }

  if (isLoading) {
    return <p className="auction-detail__loading">Carregando leilão...</p>
  }

  if (isError || !auction) {
    return <p className="auction-detail__loading">Leilão não encontrado.</p>
  }

  const isClosed = auction.status === 'CLOSED'
  const isCancelled = auction.status === 'CANCELLED'
  const isFinished = isAuctionFinished(auction.status)
  const isTieBreak = auction.status === 'TIE_BREAK'
  const isScheduled = auction.status === 'SCHEDULED'
  const isPaused = auction.status === 'PAUSED'
  const lotLabel = `#${String(auction.id).padStart(3, '0')}`
  // Whoever holds the current bid has points reserved here; cancelling releases them.
  const reservedNames = auction.tied
    ? auction.tiedMemberNicknames
    : auction.leaderNickname
      ? [auction.leaderNickname]
      : []
  const canBid = auction.status === 'OPEN' || auction.status === 'DOLE'
  const isUrgent = canBid && remaining > 0 && remaining <= 15
  const iAmLeading = !!(member && (
    auction.tied
      ? auction.tiedMemberIds?.includes(member.id)
      : auction.leaderId !== null && auction.leaderId === member.id
  ))
  // Not leading here → none of my reserve is in this auction, so this is my true maximum.
  const myMax = member?.availablePoints ?? 0
  // Só conta bloqueada para venda no site dá lance (o servidor também recusa).
  const sellLocked = !!member && !sellBlockedUntil(member)
  // Ganhando outro leilão do mesmo lote (mesmos itens e quantidades): não disputa este (o servidor também recusa).
  const sameLotWinning = member && lotKey(auction)
    ? allAuctions.find((a) => a.id !== auction.id && ACTIVE.has(a.status) && a.currentBid > 0 && leads(a, member.id)
        && lotKey(a) === lotKey(auction))
    : undefined
  const bidLocked = sellLocked || !!sameLotWinning
  const canTieAllIn = canBid && !iAmLeading && !bidLocked && auction.currentBid > 0 && myMax === auction.currentBid
  const minBid = auction.currentBid + MIN_INCREMENT
  // All-in (todo o saldo) supera mesmo abaixo dos +10.
  const canOutbid = canBid && !iAmLeading && !bidLocked && myMax > auction.currentBid

  // A closed auction still tied at the final amount was decided by the roulette.
  const closedWinnerIndex =
    isClosed && auction.tied && auction.winnerId != null
      ? auction.tiedMemberIds.indexOf(auction.winnerId)
      : -1
  const winnerIndex = tieBreak?.winnerIndex ?? (closedWinnerIndex >= 0 ? closedWinnerIndex : null)
  const showRoulette = tieSegments.length > 1 && (isTieBreak || closedWinnerIndex >= 0)
  // Viewers who watched the spin wait for the wheel; a later visit (or reload) sees the result directly.
  const revealWinner = isClosed && (!rouletteShown || rouletteStopped)

  let roulettePhase: RoulettePhase = 'idle'
  if (isTieBreak && auction.tieBreakPhase >= 2) {
    roulettePhase = tieBreak?.winnerIndex != null ? 'landing' : 'spinning'
  } else if (isClosed && winnerIndex !== null) {
    roulettePhase = rouletteShown ? 'landing' : 'stopped'
  }

  return (
    <div className="auction-detail" ref={fillViewport}>
      {/* ── LEFT ────────────────────────────────────────────────────────────── */}
      <div className="auction-detail__left">
        <Panel
          title={`Lote #${String(auction.id).padStart(3, '0')}`}
          code={`${auction.items.length} ITM`}
          className="auction-detail__lot"
        >
          <div className="auction-detail__items">
            {auction.items.map((ai) => (
              <AuctionItemCard key={ai.itemId} auctionItem={ai} weaponCasts={weaponCasts} />
            ))}
          </div>
        </Panel>

        {/* Tie-break: countdown → blind spin → landing → reveal */}
        {showRoulette && (
          <Panel title="Desempate" variant="danger" code="RNG" className="auction-tiebreak">
            {isTieBreak && auction.tieBreakPhase === 1 ? (
              <div className="auction-tiebreak__countdown" role="alert">
                <span className="auction-tiebreak__number">{Math.max(remaining, 0)}</span>
                <p className="auction-tiebreak__text">
                  Empate em <strong>{auction.currentBid} pts</strong> entre{' '}
                  <strong>{auction.tiedMemberNicknames.join(', ')}</strong>.
                  <br />
                  O vencedor será sorteado aleatoriamente pela roleta.
                </p>
              </div>
            ) : (
              <>
                <Roulette
                  segments={tieSegments}
                  phase={roulettePhase}
                  winnerIndex={winnerIndex}
                  // Stop slightly before the server closes the auction so the name never leads the wheel.
                  // Without a live draw (reloaded mid-spin) the wheel just lands quickly once it closes.
                  landingMs={tieBreak?.winnerIndex != null ? Math.max(1500, tieBreak.landingMs - 600) : 2500}
                  onStopped={() => setRouletteStopped(true)}
                />
                <p className="auction-tiebreak__status">
                  {revealWinner && auction.winnerNickname
                    ? `Vencedor: ${auction.winnerNickname}`
                    : roulettePhase === 'landing'
                      ? 'Parando...'
                      : 'Sorteando...'}
                </p>
              </>
            )}
          </Panel>
        )}

        {/* Bid console */}
        <Panel
          title="Console de lance"
          variant={auction.status === 'DOLE' ? 'amber' : 'default'}
          code={STATUS_LABEL[auction.status] ?? auction.status}
          className="auction-console"
        >
          <div className="auction-console__displays">
            <div className="auction-console__display auction-console__display--bid">
              <span className="auction-console__label">Lance atual</span>
              <span className="auction-console__value">{auction.currentBid}</span>
            </div>
            <div
              className={`auction-console__display auction-console__display--timer${isUrgent ? ' auction-console__display--urgent' : ''}`}
            >
              <span className="auction-console__label">
                {isScheduled ? 'Começa em' : isPaused ? 'Tempo (pausado)' : 'Tempo'}
              </span>
              {(() => {
                const shown = isScheduled
                  ? untilStart
                  : isPaused
                    ? pausedSeconds(auction.pausedRemainingMs)
                    : remaining
                const blank = isFinished || isTieBreak || (isScheduled && !auction.startsAt)
                return (
                  <span className={`auction-console__value${shown >= 3600 ? ' auction-console__value--long' : ''}`}>
                    {blank ? '--:--' : formatTime(shown)}
                  </span>
                )
              })()}
            </div>
          </div>

          <dl className="auction-console__rows">
            <div>
              <dt>Status</dt>
              <dd>
                <span className={`auction-detail__badge auction-detail__badge--${auction.status.toLowerCase()}`}>
                  {STATUS_LABEL[auction.status] ?? auction.status}
                </span>
              </dd>
            </div>
            {isScheduled && (
              <div>
                <dt>Início</dt>
                <dd className="auction-console__mono">
                  {auction.startsAt ? formatStartsAt(auction.startsAt) : 'Manual (pela administração)'}
                </dd>
              </div>
            )}
            {member && (
              <div>
                <dt>Seu saldo disponível</dt>
                <dd className="auction-console__mono">{member.availablePoints} pts</dd>
              </div>
            )}
            {!isFinished && auction.tied && (
              <div>
                <dt>Empatados ({auction.tiedCount})</dt>
                <dd className="auction-detail__tied-names">
                  {auction.tiedMemberNicknames.map((nickname, i) => (
                    <span
                      key={auction.tiedMemberIds[i] ?? nickname}
                      className={
                        member && auction.tiedMemberIds[i] === member.id
                          ? 'auction-detail__leader--me'
                          : 'auction-detail__winner-name'
                      }
                    >
                      {nickname}
                    </span>
                  ))}
                </dd>
              </div>
            )}
            {!isFinished && !auction.tied && auction.leaderNickname && (
              <div>
                <dt>Vencendo</dt>
                <dd>
                  <span className={iAmLeading ? 'auction-detail__leader--me' : 'auction-detail__winner-name'}>
                    {iAmLeading ? 'Você' : auction.leaderNickname}
                  </span>
                </dd>
              </div>
            )}
            {isClosed && revealWinner && !auction.winnerNickname ? (
              <div>
                <dd className="auction-console__mono">Encerrado sem vencedor</dd>
              </div>
            ) : isClosed && (
              <div>
                <dt>Vencedor</dt>
                <dd>
                  <span className="auction-detail__winner-name">
                    {!revealWinner ? '...' : auction.winnerNickname}
                  </span>
                </dd>
              </div>
            )}
            {isCancelled && (
              <div>
                <dd className="auction-console__mono">Encerrado pela administração</dd>
              </div>
            )}
          </dl>

          {isClosed && revealWinner && auction.winnerNickname && (
            <div className="auction-detail__notice">
              {auction.deliveredAt ? (
                <p>Item enviado em {new Date(auction.deliveredAt).toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' })} (Brasília)</p>
              ) : <>
                <p>Entrega pendente</p>
                {canManage && (
                  <div className="auction-admin">
            <ManageAuctionBids auction={auction} />
                    {canPrepareMail && (
                      <Button size="sm" variant="secondary" loading={preparingMail} onClick={() => {
                        const resolveAttachment = canResolveAuctionMailAttachment(auction) ? () => resolveAuctionMailAttachment(auction) : undefined
                        if (auction.winnerNickname) void prepareMail(auction.winnerNickname, resolveAttachment, async () => {
                          await confirmDelivery.mutateAsync(auctionId)
                          showToast('Envio confirmado pelo jogo.', 'success')
                        })
                      }}>Preparar carta ({mailSender})</Button>
                    )}
                    <Button size="sm" onClick={() => setConfirm('delivery')}>Confirmar envio</Button>
                  </div>
                )}
              </>}
            </div>
          )}

          {isScheduled && (
            <div className="auction-detail__notice" role="status">
              {auction.startsAt
                ? `Este leilão abre ${formatStartsAt(auction.startsAt)}. Os lances começam nessa hora.`
                : 'Este leilão ainda não começou. A administração vai iniciá-lo em breve.'}
            </div>
          )}
          {isPaused && (
            <div className="auction-detail__notice auction-detail__notice--paused" role="status">
              Leilão pausado pela administração. Os lances voltam quando ele for retomado; os pontos
              reservados continuam reservados.
            </div>
          )}

          {/* DOLE system alert */}
          {auction.status === 'DOLE' && (
            <div className="auction-dole" role="alert">
              <span className="auction-dole__tag">Sistema</span>
              <span className="auction-dole__text">DOLE {auction.dolePhase}</span>
            </div>
          )}

          {/* "You're winning / tied" banner */}
          {canBid && iAmLeading && (
            <div className="auction-detail__leading-banner">
              {auction.tied
                ? `Você está empatado (all-in) entre ${auction.tiedCount} pessoas`
                : 'Seu lance é o atual vencedor — você está ganhando!'}
            </div>
          )}

          {/* Bid input — hidden if I'm already leading */}
          {canBid && !iAmLeading && (
            <div className="auction-detail__bid">
              {sellLocked && (
                <div className="auction-detail__notice auction-detail__notice--locked" role="status">
                  <strong>Lance bloqueado.</strong> Sua conta não está bloqueada para venda no site. Bloqueie a conta
                  no site da Cerberus e mande a print da aba Characters (com Name, Guild e Char lock state visíveis)
                  no canal bloqueio-de-contas do Discord: o bot atualiza o site em alguns segundos.
                </div>
              )}
              {!sellLocked && sameLotWinning && (
                <div className="auction-detail__notice auction-detail__notice--locked" role="status">
                  <strong>Lance bloqueado.</strong> Você já está ganhando o leilão{' '}
                  #{String(sameLotWinning.id).padStart(3, '0')} com os mesmos itens. Só dá para disputar um leilão do
                  mesmo lote por vez.
                </div>
              )}
              <input
                type="number"
                min={Math.max(1, Math.min(minBid, myMax))}
                step={1}
                disabled={bidLocked}
                value={bidAmount}
                onChange={(e) => setBidAmount(e.target.value)}
                placeholder={`Mínimo ${minBid}`}
                className="auction-detail__bid-input"
                onKeyDown={(e) => e.key === 'Enter' && !bidLocked && submitBid(Number(bidAmount))}
              />
              <div className="auction-detail__bid-actions">
                {QUICK_INCREMENTS.map((inc) => (
                  <Button
                    key={inc}
                    variant="secondary"
                    size="sm"
                    disabled={bidLocked || auction.currentBid + inc > myMax}
                    onClick={() => quickBid(inc)}
                  >
                    +{inc}
                  </Button>
                ))}
                <Button
                  onClick={() => submitBid(Number(bidAmount))}
                  loading={placeBid.isPending}
                  disabled={bidLocked || !bidAmount}
                  title={sellLocked ? 'Conta não bloqueada para venda no site'
                    : sameLotWinning ? 'Você já está ganhando outro leilão do mesmo lote' : undefined}
                >
                  {bidLocked ? 'Lance bloqueado' : 'Lance'}
                </Button>
              </div>
              {(canOutbid || canTieAllIn) && (
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => submitBid(myMax)}
                  disabled={placeBid.isPending}
                >
                  {canTieAllIn ? `Empatar com all-in (${myMax})` : `All-in (${myMax})`}
                </Button>
              )}
              {!canOutbid && !canTieAllIn && member && !bidLocked && (
                <p className="auction-detail__bid-hint">
                  Seu saldo disponível ({myMax}) não cobre o lance atual.
                </p>
              )}
              {feedback && (
                <p
                  className={`auction-detail__bid-feedback auction-detail__bid-feedback--${feedback.kind}`}
                  role="status"
                >
                  {feedback.text}
                </p>
              )}
            </div>
          )}
        </Panel>

        {/* Leadership actions (Líder / Administrador) */}
        {canManage && (
          <div className="auction-admin">
            <ManageAuctionBids auction={auction} />
            {isFinished ? (
              <Button variant="danger" size="sm" onClick={() => setConfirm('delete')}>
                Excluir leilão
              </Button>
            ) : isScheduled ? (
              <>
                <Button
                  size="sm"
                  loading={startAuction.isPending}
                  onClick={() => runAdminAction(startAuction, 'Leilão iniciado.', 'Não foi possível iniciar o leilão.')}
                >
                  Iniciar agora
                </Button>
                <Button variant="danger" size="sm" onClick={() => setConfirm('delete')}>
                  Excluir leilão
                </Button>
              </>
            ) : (
              <>
                {isPaused ? (
                  <Button
                    size="sm"
                    loading={resumeAuction.isPending}
                    onClick={() => runAdminAction(resumeAuction, 'Leilão retomado.', 'Não foi possível retomar o leilão.')}
                  >
                    Retomar leilão
                  </Button>
                ) : !isTieBreak && !auction.fixedDeadline && (
                  <Button
                    variant="secondary"
                    size="sm"
                    loading={pauseAuction.isPending}
                    onClick={() => runAdminAction(pauseAuction, 'Leilão pausado.', 'Não foi possível pausar o leilão.')}
                  >
                    Pausar leilão
                  </Button>
                )}
                {!isTieBreak && !auction.fixedDeadline && (
                  <div className="auction-admin__extend" role="group" aria-label="Adicionar tempo">
                    <span>Adicionar tempo</span>
                    {EXTEND_OPTIONS.map((opt) => (
                      <Button
                        key={opt.minutes}
                        variant="secondary"
                        size="sm"
                        disabled={extendAuction.isPending}
                        onClick={() => handleExtend(opt.minutes, opt.label)}
                      >
                        {opt.label}
                      </Button>
                    ))}
                  </div>
                )}
                <Button variant="danger" size="sm" onClick={() => setConfirm('cancel')}>
                  Encerrar leilão
                </Button>
              </>
            )}
          </div>
        )}

        <ConfirmDialog
          open={confirm === 'delivery' && canManage && revealWinner && !!auction.winnerNickname && !auction.deliveredAt}
          title={`Confirmar envio do leilão ${lotLabel}`}
          code="ADM"
          confirmLabel="Marcar como enviado"
          variant="primary"
          loading={confirmDelivery.isPending}
          onConfirm={async () => {
            try {
              await confirmDelivery.mutateAsync(auctionId)
              closeConfirm()
              showToast('Envio do leilão confirmado.', 'success')
            } catch (err) {
              showToast(err instanceof Error ? err.message : 'Não foi possível confirmar o envio.', 'error')
            }
          }}
          onCancel={closeConfirm}
        >
          <p>Confirme após enviar todos os itens do lote para <strong>{auction.winnerNickname}</strong> no jogo.</p>
        </ConfirmDialog>

        <ConfirmDialog
          open={confirm === 'cancel'}
          title={`Encerrar leilão ${lotLabel}`}
          code="ADM"
          confirmLabel="Encerrar leilão"
          loading={cancelAuction.isPending}
          onConfirm={handleCancel}
          onCancel={closeConfirm}
        >
          <p>
            O leilão termina agora <strong>sem vencedor</strong> e ninguém é cobrado.
          </p>
          {reservedNames.length > 0 ? (
            <p className="confirm-dialog__note">
              {reservedNames.length > 1 ? 'Recebem' : 'Recebe'} de volta {auction.currentBid} pts
              reservados: <strong>{reservedNames.join(', ')}</strong>
            </p>
          ) : (
            <p className="confirm-dialog__note">Nenhum lance foi dado ainda.</p>
          )}
        </ConfirmDialog>

        <ConfirmDialog
          open={confirm === 'delete'}
          title={`Excluir leilão ${lotLabel}`}
          code="ADM"
          confirmLabel="Excluir leilão"
          loading={deleteAuction.isPending}
          onConfirm={handleDelete}
          onCancel={closeConfirm}
        >
          <p>
            <strong>{formatAuctionItems(auction.items)}</strong> — o leilão, os lances e
            o chat serão apagados. Essa ação não pode ser desfeita.
          </p>
          <p className="confirm-dialog__note">
            Os pontos não são alterados
            {auction.winnerNickname
              ? `: ${auction.winnerNickname} continua debitado em ${auction.currentBid} pts.`
              : '.'}
          </p>
        </ConfirmDialog>
      </div>

      {/* ── RIGHT ───────────────────────────────────────────────────────────── */}
      <div className="auction-detail__right">
        <AuctionChat auctionId={auctionId} closed={isFinished} />
      </div>

      <div className="auction-detail__viewers">
        <AuctionViewers auctionId={auctionId} />
      </div>
    </div>
  )
}
