import { useRef, useState } from 'react'
import type { MemberEquipment } from '@/Domain/Equipment/types'
import { batchActive, useTeleportMail, type TeleportKind, type EventReward, type TeleportBatch } from '@/Domain/Equipment/hooks/useTeleportMail'
import { ConfirmDialog } from '@/Shared/ui/components/ConfirmDialog/ConfirmDialog'
import { Button } from '@/Shared/ui/components/Button/Button'
import { SCHEDULE_TIME_ZONE } from '@/Shared/utils/scheduleTimeZone'
import './TeleportMail.styles.scss'

const names: Record<TeleportKind, string> = { taraven: 'Taraven Teleport Scroll', ether: 'Ether Scroll (Cora)', whitehole: 'White Hole Ether Scroll', cash499: '500cc potion · ipcss04' }
const states: Record<string, string> = { planned: 'Conferido', queued: 'Aguardando', preparing: 'Preparando carta',
  'opening-confirmation': 'Conferindo envio', confirming: 'Aguardando o jogo', sent: 'Enviado', cancelled: 'Cancelado',
  completed: 'Concluído', uncertain: 'Parado: conferir no jogo', paused: 'Pausado', running: 'Em andamento' }

const letterStates: Record<string, string> = {
  ...states, sent: 'Envio confirmado', queued: 'Aguardando envio', uncertain: 'Confirmação incerta',
  cancelled: 'Cancelado', reserved: 'Reservado', partial: 'Parcial · conferir',
}

function deliveryState(values: (string | undefined)[]) {
  const present = values.filter((v): v is string => !!v)
  if (!present.length) return ''
  if (present.includes('uncertain')) return 'uncertain'
  if (present.length !== values.length || new Set(present).size > 1) return 'partial'
  return present[0]
}

function LetterStatus({ state }: { state: string }) {
  return state ? <span className="teleport-mail__status" data-state={state}>{letterStates[state] ?? 'Conferir no jogo'}</span> : null
}

function lostFocus(batch: TeleportBatch) {
  return batch.state === 'paused' && batch.pauseReason === 'focus' && !batch.control
}

export function TeleportMail({ members, allowed }: { members: MemberEquipment[]; allowed: boolean }) {
  const [open, setOpen] = useState(false)
  return <><Button variant="secondary" disabled={!allowed} onClick={() => setOpen(true)}>Enviar teleportes</Button>
    {open && <TeleportMailDialog members={members} allowed={allowed} close={() => setOpen(false)} />}</>
}

export function TeleportMailDialog({ members, allowed, close, reward }: {
  members: Pick<MemberEquipment, 'memberId' | 'nickname' | 'level'>[]; allowed: boolean; close: () => void; reward?: EventReward
}) {
  const [sender, setSender] = useState(() => localStorage.getItem(reward ? 'reward-mail-sender' : 'teleport-mail-sender') || (reward ? 'boi' : 'meow'))
  const [draftSubject, setSubject] = useState('')
  const [selected, setSelected] = useState<number[]>(() => members.filter(m => (!!reward || m.level === 50) && m.nickname.toLocaleLowerCase() !== sender.toLocaleLowerCase()).map(m => m.memberId))
  const [draftItems, setItems] = useState<Record<TeleportKind, { selected: boolean; quantity: number }>>({
    whitehole: { selected: !reward, quantity: 1 }, taraven: { selected: !reward, quantity: 2 }, ether: { selected: !reward, quantity: 2 }, cash499: { selected: !!reward, quantity: 10 },
  })
  const [submitted, setSubmitted] = useState(false)
  const [confirmedUncertain, setConfirmedUncertain] = useState(false)
  const divisionKey = 'teleport-open-division'
  const [continuation, setContinuation] = useState(() => reward ? '' : localStorage.getItem(divisionKey) || '')
  const [audience, setAudience] = useState<'level50' | 'nearby'>(continuation ? 'nearby' : 'level50')
  const [confirmingLetter, setConfirmingLetter] = useState('')
  const [closingWave, setClosingWave] = useState('')
  const busy = useRef(false)
  const { batches, start, control, nearby, confirmLetter } = useTeleportMail(true)
  const kinds: TeleportKind[] = reward ? ['cash499'] : ['taraven', 'ether', 'whitehole']
  const history = batches.data?.batches ?? []
  const root = history.find(batch => batch.id === continuation)
  const family = root ? history.filter(batch => batch.id === continuation || batch.request?.continuationOf === continuation) : []
  // The division spans every round. A radar refresh can also introduce first-time recipients.
  const participants = new Set(family.flatMap(batch => batch.request?.recipients ?? []))
  if (audience === 'nearby') for (const name of nearby.data?.names ?? []) participants.add(name)
  const divisionItems = [...new Map(family.flatMap(batch => batch.request?.items ?? []).map(item => [item.kind, item])).values()]
  const source = root?.request ? { ...root, request: { ...root.request, items: divisionItems, recipients: [...participants] } } : root
  const subject = source ? source.request?.subject ?? '' : draftSubject
  const items = { ...draftItems }
  if (source?.request) {
    for (const kind of kinds) {
      const item = source.request.items.find(i => i.kind === kind)
      items[kind] = item ? { selected: true, quantity: item.quantity } : kind === 'whitehole' ? draftItems.whitehole : { selected: false, quantity: 1 }
    }
  }
  const nearbyNames = new Set(nearby.data?.sender.toLowerCase() === sender.trim().toLowerCase() ? nearby.data.names.map(name => name.toLowerCase()) : [])
  const seen = new Set<string>()
  const eligible = members.filter(m => (!!reward || (source ? source.request?.recipients.some(name => name.toLowerCase() === m.nickname.toLowerCase()) && (audience !== 'nearby' || nearbyNames.has(m.nickname.toLowerCase())) :
      audience === 'nearby' ? nearbyNames.has(m.nickname.toLowerCase()) : m.level === 50)) && m.nickname.toLocaleLowerCase() !== sender.trim().toLocaleLowerCase())
    .filter(member => {
      if (reward) return true
      const key = member.nickname.toLowerCase()
      if (seen.has(key)) return false
      seen.add(key)
      return true
    })
    .sort((a, b) => a.nickname.localeCompare(b.nickname, 'pt-BR'))
  const claimStates = new Map<number, string>()
  if (reward) for (const batch of history) for (const row of batch.letters) {
    if (row.state === 'cancelled') continue
    for (const id of row.claimIds ?? []) {
      claimStates.set(id, claimStates.has(id) ? 'uncertain' : batch.state === 'planned' ? 'reserved' : row.state)
    }
  }
  const rewardState = (name: string) => deliveryState((reward?.claims[name] ?? []).map(id => claimStates.get(id)))
  const chosen = kinds.filter(kind => items[kind].selected)
  const deliveries = new Map<string, Set<string>>()
  for (const batch of family) for (const row of batch.letters) {
    if (row.state === 'cancelled') continue
    const key = row.recipient.toLowerCase() + ':' + row.kind
    const statuses = deliveries.get(key) ?? new Set<string>()
    statuses.add(row.state)
    deliveries.set(key, statuses)
  }
  const previous = (nickname: string, kind: TeleportKind) => deliveries.get(nickname.toLowerCase() + ':' + kind)
  const missing = (nickname: string) => chosen.filter(kind => !previous(nickname, kind)?.has('sent'))
  const needsReview = (nickname: string) => chosen.some(kind => {
    const statuses = previous(nickname, kind)
    return statuses && (statuses.size > 1 || !statuses.has('sent'))
  })
  const blocked = (nickname: string) => !!rewardState(nickname) ||
    (!!source && (!missing(nickname).length || needsReview(nickname)))
  const counts = { done: 0, fresh: 0, partial: 0, review: 0 }
  for (const member of eligible) {
    const left = missing(member.nickname).length
    if (needsReview(member.nickname)) counts.review++
    else if (!left) counts.done++
    else if (left === chosen.length) counts.fresh++
    else counts.partial++
  }
  const recipients = eligible.filter(m => selected.includes(m.memberId) && !blocked(m.nickname))
  const active = batches.data?.batches.find(batchActive)
  const uncertain = batches.data?.batches[0]?.state === 'uncertain' && !batches.data.batches[0].waveClosed
  const valid = (!continuation || (!!source?.request && !source.divisionClosed)) && !nearby.isPending && !control.isPending && !confirmLetter.isPending &&
    sender.trim().length > 0 && sender.trim().length <= 16 && recipients.length > 0 && chosen.length > 0 &&
    chosen.every(kind => Number.isInteger(items[kind].quantity) && items[kind].quantity >= 1 && items[kind].quantity <= 255)
  const simulationRequired = import.meta.env.VITE_MAIL_SIMULATION_ONLY === 'true'
  const simulation = batches.data?.simulation === true
  const locked = !!active || start.isPending || submitted || confirmLetter.isPending
  return <ConfirmDialog open title={reward ? `Enviar recompensa · ${reward.name}` : "Enviar teleportes"} code="ADM" variant="primary"
      confirmLabel={submitted || active ? 'Fechar' : simulation ? 'Iniciar simulação' : 'Conferir e iniciar envios'} cancelLabel="Fechar"
      loading={start.isPending} confirmDisabled={!submitted && !active && (!valid || (simulationRequired && !simulation) || batches.isPending || !!batches.error || (uncertain && !confirmedUncertain))}
      onCancel={close} onConfirm={() => {
        if (submitted || active) { close(); return }
        if (!valid || busy.current || !allowed || (simulationRequired && !simulation)) return
        busy.current = true
        localStorage.setItem(reward ? 'reward-mail-sender' : 'teleport-mail-sender', sender.trim())
        void start.mutateAsync({ id: crypto.randomUUID().replaceAll('-', ''), sender: sender.trim(), ...(subject.trim() ? { subject: subject.trim() } : {}), recipients: recipients.map(m => m.nickname),
          items: chosen.map(kind => ({ kind, quantity: items[kind].quantity })),
          ...(source ? { continuationOf: source.id } : {}),
          ...(reward ? { reward: { ...reward, claims: Object.fromEntries(recipients.map(m => [m.nickname, reward.claims[m.nickname]])) } } : {}) })
          .then(batch => {
            if (reward || !batch.id) { setSubmitted(true); return }
            const divisionId = source?.id ?? batch.id
            localStorage.setItem(divisionKey, divisionId)
            setContinuation(divisionId)
            setConfirmedUncertain(false)
            setAudience('nearby')
            setSelected([])
            nearby.reset()
          }).catch(() => setSubmitted(true)).finally(() => { busy.current = false })
      }}>
      <div className="teleport-mail">
        {active && <div className="teleport-mail__progress" data-paused={active.state === 'paused'} role="status">
          <strong>{active.request?.reward?.name ?? 'Teleportes'} · {active.sender} · {active.letters.filter(l => l.state === 'sent').length}/{active.letters.length} envios confirmados · {active.letters.filter(l => l.state === 'queued').length} na fila</strong>
          {lostFocus(active) ? <p><strong>Pausado por perda de foco.</strong> Coloque a janela de {active.sender} em primeiro plano. O envio continuará automaticamente.</p>
            : <p>{active.control === 'cancel' ? 'Cancelamento solicitado' : active.state === 'paused' ? 'Pausa manual · use Continuar para retomar.' : states[active.state]}</p>}
          <div className="teleport-mail__selection">
            {active.control !== 'cancel' && <Button size="sm" disabled={control.isPending} onClick={() => control.mutate({ id: active.id, action: active.state === 'paused' && !lostFocus(active) ? 'resume' : 'pause' })}>{lostFocus(active) ? 'Manter pausado' : active.state === 'paused' ? 'Continuar' : active.control === 'pause' ? 'Pausa solicitada' : 'Pausar após esta carta'}</Button>}
            <Button size="sm" variant="danger" disabled={control.isPending || active.control === 'cancel'} onClick={() => control.mutate({ id: active.id, action: 'cancel' })}>Cancelar restantes</Button>
          </div>
        </div>}
        {simulation && <p role="status"><strong>MODO SIMULADO — nenhuma carta será enviada ao jogo. Estoque e confirmações são simulados.</strong></p>}
        {simulationRequired && !simulation && <p role="alert">Aguardando a ponte em modo simulado. Envios reais estão bloqueados nesta prévia.</p>}
        <fieldset disabled={locked} className="teleport-mail__setup">
          <label>Remetente no jogo<input aria-label={reward ? "Remetente da recompensa" : "Remetente dos teleportes"} maxLength={16} value={sender} onChange={e => { setSender(e.target.value); if (audience === 'nearby') { nearby.reset(); setSelected([]) } }} /></label>
          <label>Assunto (opcional)<input disabled={!!source} aria-label="Assunto da carta" maxLength={31} placeholder="1" value={subject} onChange={e => setSubject(e.target.value)} /></label>
          {!reward && <>
            <label>Entrega<select aria-label="Entrega de teleportes" value={continuation} onChange={e => {
              const id = e.target.value
              setContinuation(id)
              setConfirmedUncertain(false)
              if (id) localStorage.setItem(divisionKey, id)
              else localStorage.removeItem(divisionKey)
              setAudience('level50')
              setSelected(members.filter(m => id || m.level === 50).map(m => m.memberId))
            }}><option value="">Nova divisão</option>{history.filter(batch => batch.request && !batch.divisionClosed && !batch.request.reward && !batch.request.continuationOf && ['completed', 'cancelled', 'uncertain'].includes(batch.state)).map(batch =>
              <option key={batch.id} value={batch.id}>Continuar · {new Date(batch.createdAt * 1000).toLocaleString('pt-BR', { timeZone: SCHEDULE_TIME_ZONE })} · {batch.sender}</option>)}</select></label>
            <div className="teleport-mail__selection"><label>Destinatários<select aria-label="Selecionar destinatários" value={audience} onChange={e => {
              setAudience(e.target.value as typeof audience); setSelected(e.target.value === 'level50' ? members.filter(m => source || m.level === 50).map(m => m.memberId) : [])
            }}><option value="level50">{source ? 'Todos do lote' : 'Nível 50'}</option><option value="nearby">Próximos do remetente (radar)</option></select></label>
              {(source || audience === 'nearby') && <Button size="sm" disabled={nearby.isPending || !sender.trim()} onClick={() => {
                setAudience('nearby')
                setSelected([])
                void nearby.mutateAsync(sender.trim()).then(result => setSelected(members.filter(m => result.names.some(name => name.toLowerCase() === m.nickname.toLowerCase())).map(m => m.memberId))).catch(() => {})
              }}>{source ? 'Buscar novos próximos' : 'Atualizar próximos'}</Button>}
            </div>
            {source && !source.divisionClosed && <div className="teleport-mail__selection">
              <strong>{counts.done} atendidos · {counts.fresh} novos · {counts.partial} parciais · {counts.review} a conferir</strong>
              <Button size="sm" variant="ghost" disabled={control.isPending || nearby.isPending} onClick={() => control.mutate({ id: source.id, action: 'close-division' }, { onSuccess: () => { localStorage.removeItem(divisionKey); close() } })}>Encerrar divisão</Button>
            </div>}
            {continuation && (!source || source.divisionClosed) && !batches.isFetching && <p role="alert">Divisão indisponível. Selecione outra entrega ou abra uma nova divisão.</p>}
            {!continuation && <p>Uma nova divisão permite entregar novamente. Selecione “Continuar” para descontar os envios anteriores.</p>}
            {audience === 'nearby' && <p>Somente membros cadastrados carregados no radar do remetente, independentemente do nível. Atualize para conferir quem está perto.</p>}
            {nearby.error && audience === 'nearby' && <p role="alert">{nearby.error.message}</p>}
          </>}
          <fieldset><div className="teleport-mail__items">{kinds.map(kind => <div key={kind}>
            <label><input type="checkbox" disabled={!!source?.request?.items.some(item => item.kind === kind)} checked={items[kind].selected} onChange={e => setItems(old => ({ ...old, [kind]: { ...old[kind], selected: e.target.checked } }))} />{names[kind]}</label>
            <label>Quantidade por personagem<input type="number" disabled={!!source?.request?.items.some(item => item.kind === kind)} min={1} max={255} step={1} aria-label={`Quantidade de ${names[kind]}`} value={Number.isFinite(items[kind].quantity) ? items[kind].quantity : ''}
              onChange={e => setItems(old => ({ ...old, [kind]: { ...old[kind], quantity: e.target.valueAsNumber } }))} /></label>
          </div>)}</div></fieldset>
          <div className="teleport-mail__selection"><strong>{recipients.length}/{eligible.length} personagens</strong>
            <Button type="button" size="sm" variant="ghost" onClick={() => setSelected(eligible.map(m => m.memberId))}>Marcar todos</Button>
            <Button type="button" size="sm" variant="ghost" onClick={() => setSelected([])}>Desmarcar todos</Button></div>
          <div className="teleport-mail__players" role="group" aria-label={reward ? "Destinatários do evento" : source ? "Destinatários da continuação" : audience === 'nearby' ? "Destinatários próximos" : "Destinatários nível 50"}>{eligible.map(member => <label key={member.memberId}>
            <input type="checkbox" checked={selected.includes(member.memberId) && !blocked(member.nickname)} disabled={blocked(member.nickname)} onChange={e => setSelected(old => e.target.checked ? [...old, member.memberId] : old.filter(id => id !== member.memberId))} />{member.nickname}
            {reward && <LetterStatus state={rewardState(member.nickname)} />}
            {source && <small>{chosen.map(kind => {
              const status = deliveryState([...(previous(member.nickname, kind) ?? [])])
              return <span key={kind}>{kind === 'whitehole' ? 'White Hole' : kind === 'ether' ? 'Ether' : 'Taraven'} {status ? <LetterStatus state={status} /> : 'pendente'} · {status === 'sent' ? items[kind].quantity : 0}/{items[kind].quantity} </span>
            })}</small>}
          </label>)}</div>
        </fieldset>
        <p>{recipients.reduce((sum, member) => sum + missing(member.nickname).length, 0)} cartas · {chosen.map(kind => `${names[kind]}: ${recipients.filter(member => missing(member.nickname).includes(kind)).length * items[kind].quantity} unidades`).join(' · ')}</p>
        {reward && members.some(member => member.nickname.toLowerCase() === sender.trim().toLowerCase()) && <p>Para entregar também ao remetente, use outro personagem no campo Remetente.</p>}
        <p>Uma carta por vez. Qualquer confirmação incerta interrompe o lote. Fechar esta janela não interrompe um lote iniciado.</p>
        {uncertain && !locked && <label><input type="checkbox" checked={confirmedUncertain} onChange={e => setConfirmedUncertain(e.target.checked)} />Conferi o último envio no jogo e revisei os destinatários deste novo lote.</label>}
        {(batches.error || start.error || control.error || confirmLetter.error) && <p role="alert">{(batches.error || start.error || control.error || confirmLetter.error)?.message}</p>}
        <Button size="sm" variant="ghost" onClick={() => void batches.refetch()}>Atualizar andamento</Button>
        {batches.data?.batches.map(batch => <details key={batch.id} open={batchActive(batch) || batch.state === 'uncertain'}>
          <summary>{new Date(batch.createdAt * 1000).toLocaleString('pt-BR', { timeZone: SCHEDULE_TIME_ZONE })} (Brasília) · {simulation ? 'SIMULAÇÃO · ' : ''}{batch.request?.reward?.name ?? 'Teleportes'} · {batch.sender} · {batch.waveClosed ? 'Onda encerrada' : states[batch.state] ?? batch.state} · {batch.letters.filter(l => l.state === 'sent').length}/{batch.letters.length} enviadas</summary>
          {batch.error && <p role="alert">{batch.error}</p>}
          {batch.waveClosed && <p role="status"><span>Onda encerrada manualmente</span>{batch.waveClosedAt ? ` · ${new Date(batch.waveClosedAt * 1000).toLocaleString('pt-BR', { timeZone: SCHEDULE_TIME_ZONE })} (Brasília)` : ''}. <span>Os resultados das cartas e a proteção contra duplicatas foram preservados.</span></p>}
          {allowed && !batch.waveClosed && ['completed', 'cancelled', 'uncertain'].includes(batch.state) && <div className="teleport-mail__selection">
            {closingWave === batch.id ? <>
              <p>Encerrar esta onda para iniciar outra? Cartas incertas não serão confirmadas nem reenviadas. Recompensas já reservadas continuam protegidas.</p>
              <Button size="sm" disabled={!!active || start.isPending || control.isPending} onClick={() => control.mutate({ id: batch.id, action: 'close-wave' }, { onSuccess: () => { setClosingWave(''); setConfirmedUncertain(false); setSubmitted(false) } })}>Confirmar encerramento da onda</Button>
              <Button size="sm" variant="ghost" disabled={control.isPending} onClick={() => setClosingWave('')}>Manter onda aberta</Button>
            </> : <Button size="sm" disabled={!!active || start.isPending || control.isPending} onClick={() => setClosingWave(batch.id)}>Encerrar onda</Button>}
          </div>}

          {batch.state === 'planned' && <Button size="sm" variant="danger" disabled={control.isPending} onClick={() => control.mutate({ id: batch.id, action: 'cancel' })}>Cancelar reserva</Button>}
          <ul>{batch.letters.map(letter => <li key={letter.tracking}><strong>{letter.recipient}</strong> · {letter.quantity}× {letter.name} <code>{letter.itemCode}</code> · <LetterStatus state={batch.state === 'planned' ? 'reserved' : letter.state} />{letter.manualConfirmation && <span> · Confirmado manualmente</span>}{letter.manuallyConfirmedAt ? ` · ${new Date(letter.manuallyConfirmedAt * 1000).toLocaleTimeString('pt-BR', { timeZone: SCHEDULE_TIME_ZONE })}` : ''}{letter.sentAt ? ` · ${new Date(letter.sentAt * 1000).toLocaleTimeString('pt-BR', { timeZone: SCHEDULE_TIME_ZONE })}` : ''}{allowed && letter.state === 'uncertain' && ['completed', 'cancelled', 'uncertain'].includes(batch.state) && <div className="teleport-mail__selection">
            {confirmingLetter === letter.tracking ? <>
              <p>Conferi no jogo que esta carta foi enviada ao destinatário, com o item e a quantidade indicados. Registrar somente esta confirmação, sem reenviar ou retomar o lote.</p>
              <Button size="sm" disabled={!!active || start.isPending || control.isPending || confirmLetter.isPending} onClick={() => confirmLetter.mutate({ id: batch.id, tracking: letter.tracking, acknowledged: true }, { onSuccess: () => { setConfirmingLetter(''); setSubmitted(false) } })}>Registrar confirmação manual</Button>
              <Button size="sm" variant="ghost" disabled={confirmLetter.isPending} onClick={() => setConfirmingLetter('')}>Não confirmar esta carta</Button>
            </> : <Button size="sm" disabled={!!active || start.isPending || control.isPending || confirmLetter.isPending} onClick={() => setConfirmingLetter(letter.tracking)}>Confirmar envio desta carta</Button>}
          </div>}</li>)}</ul>
        </details>)}
      </div>
    </ConfirmDialog>
}
