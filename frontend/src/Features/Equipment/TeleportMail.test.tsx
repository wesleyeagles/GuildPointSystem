import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { MemberEquipment } from '@/Domain/Equipment/types'
import { TeleportMail, TeleportMailDialog } from './TeleportMail'

const state = vi.hoisted(() => ({ start: vi.fn(), confirm: vi.fn(), control: vi.fn(), nearby: vi.fn(), nearbyData: undefined as undefined | { sender: string; names: string[] }, error: null as Error | null, simulation: false, batches: [] as object[] }))
vi.mock('@/Domain/Equipment/hooks/useTeleportMail', async original => ({
  ...await original<object>(),
  useTeleportMail: () => ({ batches: { data: { batches: state.batches, simulation: state.simulation }, isPending: false, refetch: vi.fn() },
    start: { mutateAsync: state.start, isPending: false, error: state.error }, control: { mutate: state.control, isPending: false },
    confirmLetter: { mutate: state.confirm, isPending: false },
    nearby: { mutateAsync: state.nearby, data: state.nearbyData, isPending: false, reset: vi.fn() } }),
}))
const member = (id: number, nickname: string, level: number): MemberEquipment => ({ memberId: id, nickname, level, slots: [] })
const members = [member(1, 'Alpha', 50), member(2, 'Beta', 50), member(3, 'Level49', 49), member(4, 'Level51', 51), member(5, 'meow', 50)]
beforeEach(() => { state.start.mockReset().mockResolvedValue({}); state.confirm.mockReset(); state.control.mockClear(); state.nearby.mockReset(); state.nearbyData = undefined; state.error = null; state.batches = []; state.simulation = false })
afterEach(() => { vi.unstubAllEnvs(); cleanup(); localStorage.removeItem('teleport-mail-sender'); localStorage.removeItem('teleport-open-division') })
function open() { render(<TeleportMail members={members} allowed />); fireEvent.click(screen.getByRole('button', { name: 'Enviar teleportes' })) }
describe('Lote de teleportes', () => {
  it('counts and submits each nearby nickname once across duplicate registrations', async () => {
    const names = ['Sylla', ...Array.from({ length: 20 }, (_, i) => 'Player' + i)]
    const rows = [...names, 'sylla'].map((name, i) => member(i + 1, name, 50))
    state.nearbyData = { sender: 'meow', names }
    state.nearby.mockResolvedValue(state.nearbyData)
    render(<TeleportMail members={rows} allowed />)
    fireEvent.click(screen.getByRole('button', { name: 'Enviar teleportes' }))
    fireEvent.change(screen.getByLabelText('Selecionar destinatários'), { target: { value: 'nearby' } })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Atualizar próximos' })) })
    for (const input of screen.getAllByRole('spinbutton')) fireEvent.change(input, { target: { value: '2' } })
    expect(screen.getByText('21/21 personagens')).toBeInTheDocument()
    expect(screen.getByText(/63 cartas .*Taraven Teleport Scroll: 42 unidades .*Ether Scroll \(Cora\): 42 unidades .*White Hole Ether Scroll: 42 unidades/)).toBeInTheDocument()
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start.mock.calls[0][0].recipients).toEqual(names.sort((a, b) => a.localeCompare(b, 'pt-BR')))
  })
  it('selects registered nearby players at any level and excludes the sender', async () => {
    state.nearbyData = { sender: 'meow', names: ['meow', 'Level49', 'Alpha', 'NotRegistered'] }
    state.nearby.mockResolvedValue(state.nearbyData)
    open()
    fireEvent.change(screen.getByLabelText('Selecionar destinatários'), { target: { value: 'nearby' } })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Atualizar próximos' })) })
    const targets = within(screen.getByRole('group', { name: 'Destinatários próximos' }))
    expect(targets.getByLabelText('Level49')).toBeChecked()
    expect(targets.queryByText('Beta')).not.toBeInTheDocument()
    expect(targets.queryByText('meow')).not.toBeInTheDocument()
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start).toHaveBeenCalledWith(expect.objectContaining({ recipients: ['Alpha', 'Level49'] }))
  })
  it('keeps the first round open and lets the admin close it without another send', async () => {
    const id = 'a'.repeat(32)
    state.start.mockResolvedValue({ id })
    const view = render(<TeleportMail members={members} allowed />)
    fireEvent.click(screen.getByRole('button', { name: 'Enviar teleportes' }))
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(localStorage.getItem('teleport-open-division')).toBe(id)
    state.batches = [{ id, sender: 'meow', state: 'completed', createdAt: 1, request: state.start.mock.calls[0][0], letters: [] }]
    view.rerender(<TeleportMail members={members} allowed />)
    expect(screen.getByRole('button', { name: 'Buscar novos próximos' })).toBeEnabled()
    expect(screen.getByRole('button', { name: 'Conferir e iniciar envios' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: 'Encerrar divisão' }))
    expect(state.control).toHaveBeenCalledWith({ id, action: 'close-division' }, expect.anything())
    expect(state.start).toHaveBeenCalledOnce()
  })
  it('restores a division and selects only 12 new players after finding 22', async () => {
    const names = Array.from({ length: 22 }, (_, i) => 'Player' + i)
    const id = 'b'.repeat(32)
    localStorage.setItem('teleport-open-division', id)
    state.batches = [{ id, sender: 'meow', state: 'completed', createdAt: 1,
      request: { recipients: names.slice(0, 10), subject: 'boss', items: [{ kind: 'ether', quantity: 2 }] },
      letters: names.slice(0, 10).map(recipient => ({ recipient, kind: 'ether', name: 'Ether', state: 'sent', tracking: recipient, quantity: 2 })) }]
    state.nearbyData = { sender: 'meow', names }
    state.nearby.mockResolvedValue(state.nearbyData)
    render(<TeleportMail members={names.map((name, i) => member(i, name, 49))} allowed />)
    fireEvent.click(screen.getByRole('button', { name: 'Enviar teleportes' }))
    fireEvent.click(screen.getByLabelText('White Hole Ether Scroll'))
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Buscar novos próximos' })) })
    expect(screen.getByText(/10 atendidos · 12 novos/)).toBeInTheDocument()
    expect(screen.getByText('12/22 personagens')).toBeInTheDocument()
    expect(screen.getByText(/12 cartas .*24 unidades/)).toBeInTheDocument()
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start).toHaveBeenCalledWith(expect.objectContaining({ continuationOf: id, subject: 'boss', recipients: names.slice(10), items: [{ kind: 'ether', quantity: 2 }] }))
  })
  it('continues a selected delivery, locks its quantities and skips fully delivered players', async () => {
    const row = (recipient: string, kind: string, status: string) => ({ recipient, kind, state: status, tracking: recipient + kind, name: kind, itemCode: kind === 'ether' ? 'iqcsa60' : 'iqcsa62', quantity: 10 })
    state.batches = [{ id: '1'.repeat(32), sender: 'meow', state: 'cancelled', createdAt: 1,
      request: { recipients: ['Alpha', 'Beta'], items: [{kind:'taraven',quantity:10},{kind:'ether',quantity:10}] },
      letters: [row('Alpha','taraven','sent'), row('Alpha','ether','cancelled'), row('Beta','taraven','sent'), row('Beta','ether','sent')] }]
    open()
    fireEvent.change(screen.getByLabelText('Entrega de teleportes'), { target: { value: '1'.repeat(32) } })
    fireEvent.click(screen.getByLabelText('White Hole Ether Scroll'))
    const targets = within(screen.getByRole('group', { name: 'Destinatários da continuação' }))
    expect(targets.getByLabelText(/Beta/)).toBeDisabled()
    expect(screen.getByLabelText('Quantidade de Ether Scroll (Cora)')).toBeDisabled()
    expect(screen.getByLabelText('Quantidade de Ether Scroll (Cora)')).toHaveValue(10)
    expect(screen.getByText(/1 cartas/)).toBeInTheDocument()
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start).toHaveBeenCalledWith(expect.objectContaining({ continuationOf: '1'.repeat(32), recipients: ['Alpha'] }))
  })
  it('preselects level 50, excludes sender and defaults to 2/2/1', async () => {
    open()
    expect(screen.getByLabelText('Quantidade de Taraven Teleport Scroll')).toHaveValue(2)
    expect(screen.getByLabelText('Quantidade de Ether Scroll (Cora)')).toHaveValue(2)
    expect(screen.getByLabelText('Quantidade de White Hole Ether Scroll')).toHaveValue(1)
    expect(screen.getByText(/6 cartas .*Taraven Teleport Scroll: 4 unidades .*Ether Scroll \(Cora\): 4 unidades .*White Hole Ether Scroll: 2 unidades/)).toBeInTheDocument()
    const targets = within(screen.getByRole('group', { name: 'Destinatários nível 50' }))
    expect(targets.getByLabelText('Alpha')).toBeChecked()
    expect(targets.getByLabelText('Beta')).toBeChecked()
    expect(targets.queryByText('Level49')).not.toBeInTheDocument()
    expect(targets.queryByText('Level51')).not.toBeInTheDocument()
    expect(targets.queryByText('meow')).not.toBeInTheDocument()
    fireEvent.click(targets.getByLabelText('Beta'))
    fireEvent.change(screen.getByLabelText('Remetente dos teleportes'), { target: { value: 'OutroSender' } })
    fireEvent.change(screen.getByLabelText('Quantidade de Taraven Teleport Scroll'), { target: { value: '3' } })
    fireEvent.change(screen.getByLabelText('Quantidade de Ether Scroll (Cora)'), { target: { value: '4' } })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start).toHaveBeenCalledOnce()
    expect(state.start).toHaveBeenCalledWith(expect.objectContaining({ sender: 'OutroSender', recipients: ['Alpha'], items: [{ kind: 'taraven', quantity: 3 }, { kind: 'ether', quantity: 4 }, { kind: 'whitehole', quantity: 1 }] }))
    expect(localStorage.getItem('teleport-mail-sender')).toBe('OutroSender')
  })
  it('includes a trimmed optional subject and omits it when blank for title 1', async () => {
    open()
    expect(screen.getByLabelText('Assunto da carta')).toHaveAttribute('placeholder', '1')
    fireEvent.change(screen.getByLabelText('Assunto da carta'), { target: { value: '  Teleportes  ' } })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start).toHaveBeenCalledWith(expect.objectContaining({ subject: 'Teleportes' }))
    cleanup(); state.start.mockClear()
    open()
    fireEvent.change(screen.getByLabelText('Assunto da carta'), { target: { value: '   ' } })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start.mock.calls[0][0]).not.toHaveProperty('subject')
  })
  it('blocks an empty selection and invalid quantities', () => {
    open()
    fireEvent.click(screen.getByRole('button', { name: 'Desmarcar todos' }))
    expect(screen.getByRole('button', { name: 'Conferir e iniciar envios' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: 'Marcar todos' }))
    fireEvent.change(screen.getByLabelText('Quantidade de Ether Scroll (Cora)'), { target: { value: '256' } })
    expect(screen.getByRole('button', { name: 'Conferir e iniciar envios' })).toBeDisabled()
  })
  it('does not offer a silent retry after a failed/uncertain start', async () => {
    state.start.mockRejectedValue(new Error('Uncertain'))
    open()
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start).toHaveBeenCalledOnce()
    expect(screen.queryByRole('button', { name: 'Conferir e iniciar envios' })).not.toBeInTheDocument()
  })
  it('requires reviewing an uncertain previous batch before authorizing a new one', () => {
    state.batches = [{ id: 'a', sender: 'meow', state: 'uncertain', createdAt: 1, letters: [], error: 'Confira no jogo' }]
    open()
    expect(screen.getByRole('button', { name: 'Conferir e iniciar envios' })).toBeDisabled()
    fireEvent.click(screen.getByLabelText('Conferi o último envio no jogo e revisei os destinatários deste novo lote.'))
    expect(screen.getByRole('button', { name: 'Conferir e iniciar envios' })).toBeEnabled()
  })
})

describe('Recompensa do evento', () => {

  it('requires explicit closure, never sends, and retains uncertainty and duplicate protection', () => {
    state.batches = [{ id: 'wave', sender: 'boi', state: 'uncertain', createdAt: 1,
      letters: [{ recipient: 'Alpha', claimIds: [11], state: 'uncertain', tracking: 'x', quantity: 2, name: 'CC', itemCode: 'ipcss04' }] }]
    render(<TeleportMailDialog allowed close={() => {}} members={members.slice(0, 2)}
      reward={{ name: 'PB Major', claims: { Alpha: [11], Beta: [12] } }} />)
    expect(screen.getByRole('button', { name: 'Conferir e iniciar envios' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: 'Encerrar onda' }))
    expect(state.control).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Manter onda aberta' }))
    expect(state.control).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Encerrar onda' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar encerramento da onda' }))
    expect(state.control).toHaveBeenCalledWith({ id: 'wave', action: 'close-wave' }, expect.anything())
    expect(state.start).not.toHaveBeenCalled()
    expect(screen.getByLabelText(/Alpha.*Confirmação incerta/)).toBeDisabled()
  })
  it('unblocks a fresh wave after persisted closure but never re-enables old claims', () => {
    state.batches = [{ id: 'wave', sender: 'boi', state: 'uncertain', waveClosed: true, waveClosedAt: 2, createdAt: 1,
      letters: [{ recipient: 'Alpha', claimIds: [11], state: 'uncertain', tracking: 'x', quantity: 2, name: 'CC', itemCode: 'ipcss04' }] }]
    render(<TeleportMailDialog allowed close={() => {}} members={members.slice(0, 2)}
      reward={{ name: 'PB Major', claims: { Alpha: [11], Beta: [12] } }} />)
    expect(screen.getByRole('button', { name: 'Conferir e iniciar envios' })).toBeEnabled()
    expect(screen.getByLabelText(/Alpha.*Confirmação incerta/)).toBeDisabled()
    expect(screen.getByLabelText('Beta')).toBeChecked()
    expect(screen.queryByRole('button', { name: 'Encerrar onda' })).not.toBeInTheDocument()
    expect(screen.getByText(/Onda encerrada manualmente/)).toBeInTheDocument()
    expect(state.start).not.toHaveBeenCalled()
  })
  it('does not offer closure to unauthorized viewers or while sending', () => {
    state.batches = [{ id: 'wave', sender: 'boi', state: 'uncertain', createdAt: 1, letters: [] }]
    const view = render(<TeleportMailDialog allowed={false} close={() => {}} members={members} />)
    expect(screen.queryByRole('button', { name: 'Encerrar onda' })).not.toBeInTheDocument()
    state.batches.push({ id: 'active', sender: 'boi', state: 'running', createdAt: 2, letters: [] })
    view.rerender(<TeleportMailDialog allowed close={() => {}} members={members} />)
    expect(screen.getByRole('button', { name: 'Encerrar onda' })).toBeDisabled()
  })

  it('shows the focus pause and separates sent, queued and uncertain claims without resending', () => {
    state.batches = [{ id: 'batch', state: 'paused', pauseReason: 'focus', sender: 'boi', createdAt: 1,
      request: { reward: { name: 'PB Major' } },
      letters: ['sent', 'queued', 'uncertain'].map((state, i) => ({
        recipient: 'Old' + i, claimIds: [11 + i], state, tracking: String(i), quantity: 2, name: 'CC', itemCode: 'ipcss04',
      })) }]
    render(<TeleportMailDialog allowed close={() => {}} members={members.slice(0, 3)}
      reward={{ name: 'PB Major', claims: { Alpha: [11], Beta: [12], Level49: [13] } }} />)
    const panel = screen.getByRole('status')
    expect(panel).toHaveTextContent('1/3 envios confirmados · 1 na fila')
    expect(panel).toHaveTextContent('Pausado por perda de foco. Coloque a janela de boi em primeiro plano.')
    expect(screen.queryByRole('button', { name: 'Continuar' })).not.toBeInTheDocument()
    const targets = within(screen.getByRole('group', { name: 'Destinatários do evento' }))
    expect(targets.getByLabelText(/Alpha.*Envio confirmado/)).toBeDisabled()
    expect(targets.getByLabelText(/Beta.*Aguardando envio/)).toBeDisabled()
    expect(targets.getByLabelText(/Level49.*Confirmação incerta/)).toBeDisabled()
    expect(state.start).not.toHaveBeenCalled()
    expect(state.control).not.toHaveBeenCalled()
  })
  it('keeps manual pause distinct from loss of focus', () => {
    state.batches = [{ id: 'batch', state: 'paused', control: 'pause', pauseReason: 'focus', sender: 'boi', createdAt: 1, letters: [] }]
    open()
    expect(screen.getByRole('status')).toHaveTextContent('Pausa manual')
    fireEvent.click(screen.getByRole('button', { name: 'Continuar' }))
    expect(state.control).toHaveBeenCalledWith({ id: 'batch', action: 'resume' })
  })
  it('includes any level, sends only ipcss04 kind and snapshots selected claims', async () => {
    render(<TeleportMailDialog allowed close={() => {}} members={members} reward={{ name: 'PBs Major', claims: { Alpha: [11], Beta: [12], Level49: [13], Level51: [14], meow: [15] } }} />)
    const targets=within(screen.getByRole('group',{name:'Destinatários do evento'}))
    expect(targets.getByLabelText('Level49')).toBeChecked()
    expect(targets.getByLabelText('Level51')).toBeChecked()
    fireEvent.click(targets.getByLabelText('Beta'))
    expect(screen.queryByLabelText('Ether Scroll (Cora)')).not.toBeInTheDocument()
    await act(async()=>{fireEvent.click(screen.getByRole('button',{name:'Conferir e iniciar envios'}))})
    expect(state.start).toHaveBeenCalledWith(expect.objectContaining({items:[{kind:'cash499',quantity:10}],
      reward:{name:'PBs Major',claims:{Alpha:[11],Level49:[13],Level51:[14],meow:[15]}}}))
  })
  it('disables recipients whose claims were sent or became uncertain, including renamed players', () => {
    state.batches=[{id:'old',state:'uncertain',sender:'boi',createdAt:1,letters:[{recipient:'old-nick',claimIds:[11],state:'sent',tracking:'a',quantity:10,name:'CC',itemCode:'ipcss04'}]}]
    render(<TeleportMailDialog allowed close={() => {}} members={[member(1,'Alpha',45),member(2,'Beta',40)]}
      reward={{name:'PBs Major',claims:{Alpha:[11],Beta:[12]}}} />)
    const targets=within(screen.getByRole('group',{name:'Destinatários do evento'}))
    expect(targets.getByLabelText(/Alpha/)).toBeDisabled()
    expect(targets.getByLabelText('Beta')).toBeChecked()
  })
})

it('lets an admin cancel an unused planned reservation without sending a letter', () => {
  state.batches=[{id:'planned',state:'planned',sender:'boi',createdAt:1,letters:[]}]
  render(<TeleportMailDialog allowed close={() => {}} members={[]} reward={{name:'PBs Major',claims:{}}} />)
  fireEvent.click(screen.getByRole('button',{name:'Cancelar reserva'}))
  expect(state.control).toHaveBeenCalledWith({id:'planned',action:'cancel'})
  expect(state.start).not.toHaveBeenCalled()
})

it('labels simulation explicitly and blocks real mode when the local preview requires simulation', () => {
  vi.stubEnv('VITE_MAIL_SIMULATION_ONLY','true')
  render(<TeleportMailDialog allowed close={() => {}} members={[member(1,'Alpha',40)]} reward={{name:'PBs Major',claims:{Alpha:[1]}}} />)
  expect(screen.getByRole('alert')).toHaveTextContent('Envios reais estão bloqueados')
  fireEvent.click(screen.getByRole('button',{name:'Conferir e iniciar envios'}))
  expect(state.start).not.toHaveBeenCalled()
  cleanup();state.simulation=true
  render(<TeleportMailDialog allowed close={() => {}} members={[member(1,'Alpha',40)]} reward={{name:'PBs Major',claims:{Alpha:[1]}}} />)
  expect(screen.getByRole('status')).toHaveTextContent('MODO SIMULADO')
  expect(screen.getByRole('button',{name:'Iniciar simulação'})).toBeEnabled()
})


describe('White Hole e confirmação individual', () => {
  it('continues a legacy 2/2 round with only White Hole pending for every recipient', async () => {
    const id = 'c'.repeat(32)
    const rows = ['Alpha', 'Beta'].flatMap(recipient => ['taraven', 'ether'].map(kind => ({ recipient, kind, state: 'sent', tracking: recipient + kind, name: kind, itemCode: kind, quantity: 2 })))
    state.batches = [{ id, sender: 'meow', state: 'completed', createdAt: 1,
      request: { recipients: ['Alpha', 'Beta'], items: [{ kind: 'taraven', quantity: 2 }, { kind: 'ether', quantity: 2 }] }, letters: rows }]
    open()
    fireEvent.change(screen.getByLabelText('Entrega de teleportes'), { target: { value: id } })
    expect(screen.getByLabelText('Quantidade de White Hole Ether Scroll')).toHaveValue(1)
    expect(screen.getByLabelText('White Hole Ether Scroll')).toBeChecked()
    expect(screen.getByLabelText('Quantidade de Taraven Teleport Scroll')).toBeDisabled()
    expect(screen.getByText(/2 cartas .*Taraven Teleport Scroll: 0 unidades .*Ether Scroll \(Cora\): 0 unidades .*White Hole Ether Scroll: 2 unidades/)).toBeInTheDocument()
    const targets = within(screen.getByRole('group', { name: 'Destinatários da continuação' }))
    expect(targets.getByLabelText(/Alpha/)).toBeChecked()
    expect(targets.getByLabelText(/Beta/)).toBeChecked()
    expect(targets.getByLabelText(/Alpha/).closest('label')).toHaveTextContent('2/2')
    expect(targets.getByLabelText(/Alpha/).closest('label')).toHaveTextContent('0/1')
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Conferir e iniciar envios' })) })
    expect(state.start).toHaveBeenCalledWith(expect.objectContaining({ continuationOf: id, recipients: ['Alpha', 'Beta'],
      items: [{ kind: 'taraven', quantity: 2 }, { kind: 'ether', quantity: 2 }, { kind: 'whitehole', quantity: 1 }] }))
  })
  it('confirms just one uncertain letter after explicit acknowledgement without sending or resuming', () => {
    const tracking = 'd'.repeat(32)
    state.batches = [{ id: 'old', sender: 'meow', state: 'uncertain', createdAt: 1, letters: [
      { recipient: 'Alpha', tracking, state: 'uncertain', quantity: 2, name: 'Ether', itemCode: 'iqcsa60' },
      { recipient: 'Beta', tracking: 'e'.repeat(32), state: 'cancelled', quantity: 2, name: 'Ether', itemCode: 'iqcsa60' }] }]
    open()
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar envio desta carta' }))
    expect(state.confirm).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Não confirmar esta carta' }))
    expect(state.confirm).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar envio desta carta' }))
    fireEvent.click(screen.getByRole('button', { name: 'Registrar confirmação manual' }))
    expect(state.confirm).toHaveBeenCalledWith({ id: 'old', tracking, acknowledged: true }, expect.anything())
    expect(state.start).not.toHaveBeenCalled()
    expect(state.control).not.toHaveBeenCalled()
  })
})

it('keeps the third item history after reopening and never selects a player already fully served', () => {
  const root = 'a'.repeat(32)
  state.batches = [{ id: 'child', sender: 'meow', state: 'cancelled', createdAt: 2,
    request: { continuationOf: root, recipients: ['Alpha', 'Beta'], items: [{ kind: 'whitehole', quantity: 1 }] },
    letters: [{ recipient: 'Alpha', kind: 'whitehole', state: 'sent', tracking: 'a', quantity: 1, name: 'White Hole', itemCode: 'iqcsb52' },
              { recipient: 'Beta', kind: 'whitehole', state: 'cancelled', tracking: 'b', quantity: 1, name: 'White Hole', itemCode: 'iqcsb52' }] },
    { id: root, sender: 'meow', state: 'completed', createdAt: 1,
      request: { recipients: ['Alpha', 'Beta'], items: [{ kind: 'taraven', quantity: 2 }, { kind: 'ether', quantity: 2 }] },
      letters: ['Alpha', 'Beta'].flatMap(recipient => ['taraven', 'ether'].map(kind => ({ recipient, kind, state: 'sent', tracking: recipient+kind, name: kind, quantity: 2, itemCode: kind }))) }]
  open()
  fireEvent.change(screen.getByLabelText('Entrega de teleportes'), { target: { value: root } })
  expect(screen.getByLabelText('Quantidade de White Hole Ether Scroll')).toBeDisabled()
  const targets = within(screen.getByRole('group', { name: 'Destinatários da continuação' }))
  expect(targets.getByLabelText(/Alpha/)).toBeDisabled()
  expect(targets.getByLabelText(/Beta/)).toBeChecked()
  expect(screen.getByText(/1 cartas .*White Hole Ether Scroll: 1 unidades/)).toBeInTheDocument()
})

it('protects individual confirmation during another active round and from unauthorized viewers', () => {
  const stopped = { id: 'old', sender: 'meow', state: 'uncertain', createdAt: 1,
    letters: [{ recipient: 'Alpha', kind: 'ether', state: 'uncertain', tracking: 'a'.repeat(32), name: 'Ether', quantity: 2, itemCode: 'iqcsa60' }] }
  state.batches = [stopped]
  const view = render(<TeleportMailDialog allowed={false} close={() => {}} members={members} />)
  expect(screen.queryByRole('button', { name: 'Confirmar envio desta carta' })).not.toBeInTheDocument()
  state.batches = [{ id: 'active', sender: 'meow', state: 'running', createdAt: 2, letters: [] }, stopped]
  view.rerender(<TeleportMailDialog allowed close={() => {}} members={members} />)
  expect(screen.getByRole('button', { name: 'Confirmar envio desta carta' })).toBeDisabled()
  expect(state.confirm).not.toHaveBeenCalled()
})
