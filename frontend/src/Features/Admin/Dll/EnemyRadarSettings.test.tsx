import { fireEvent, render, screen, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { EnemyRadarSettings } from './EnemyRadarSettings'

const state = vi.hoisted(() => ({
  data: {
    canConfigure: true,
    gamePointsEnabled: true as boolean | undefined,
    guilds: [{ id: 7, name: 'Betrayed', createdAt: '2026-11-26T20:00:00Z', ally: false },
      { id: 8, name: 'BIackLisT', createdAt: '2026-12-09T20:00:00Z', ally: true }],
    sightings: [
      { nick: 'Judas', guild: 'Betrayed', map: 'Crag Mind Field', region: 'Portal', seenBy: 'Scout', ageSeconds: 4 },
      { nick: 'MaterWelon', guild: 'Betrayed', map: null, region: null, seenBy: 'Scout', ageSeconds: 130 },
    ],
    highlights: [{ id: 3, nick: 'judas', icon: 1 as const, createdAt: '2026-12-17T20:00:00Z' }],
  },
  updateSettings: vi.fn(),
  add: vi.fn(),
  remove: vi.fn(),
  addHighlight: vi.fn(),
  removeHighlight: vi.fn(),
}))
vi.mock('@/Domain/EnemyRadar/hooks/useEnemyRadar', () => ({
  useEnemyRadar: () => ({ data: state.data }),
  useUpdateEnemyRadarSettings: () => ({ mutate: state.updateSettings, isPending: false }),
  useAddEnemyGuild: () => ({ mutate: state.add, isPending: false }),
  useRemoveEnemyGuild: () => ({ mutate: state.remove, isPending: false }),
  useAddEnemyHighlight: () => ({ mutate: state.addHighlight, isPending: false }),
  useRemoveEnemyHighlight: () => ({ mutate: state.removeHighlight, isPending: false }),
  ENEMY_HIGHLIGHT_ICONS: [
    { value: 1, label: 'Coroa', symbol: '👑' },
    { value: 2, label: 'Caveira', symbol: '💀' },
    { value: 3, label: 'Estrela', symbol: '⭐' },
    { value: 4, label: 'X', symbol: '✖' },
  ],
}))
vi.mock('@/Shared/ui/components/AppToast/AppToast', () => ({ useAppToast: () => ({ showToast: vi.fn() }) }))
beforeEach(() => {
  state.data.canConfigure = true
  state.data.gamePointsEnabled = true
  state.updateSettings.mockClear()
  state.add.mockClear(); state.remove.mockClear(); state.addHighlight.mockClear(); state.removeHighlight.mockClear()
})

it('highlights an enemy by nick with the chosen icon, from the form or the seen list', () => {
  render(<EnemyRadarSettings />)
  fireEvent.change(screen.getByLabelText('Nick do inimigo em destaque'), { target: { value: 'Mater Welon' } })
  fireEvent.change(screen.getByLabelText('Ícone do destaque'), { target: { value: '2' } })
  fireEvent.click(screen.getByRole('button', { name: 'Destacar' }))
  expect(state.addHighlight).toHaveBeenCalledWith({ nick: 'MaterWelon', icon: 2 }, expect.anything())
  // Judas ja esta em destaque (sem diferenca de maiusculas): so MaterWelon tem a coroa na lista de vistos.
  expect(screen.queryByTitle('Destacar Judas com coroa')).not.toBeInTheDocument()
  fireEvent.click(screen.getByTitle('Destacar MaterWelon com coroa'))
  expect(state.addHighlight).toHaveBeenLastCalledWith({ nick: 'MaterWelon', icon: 1 }, expect.anything())
  fireEvent.click(screen.getByTitle('Tirar judas do destaque'))
  expect(state.removeHighlight).toHaveBeenCalledWith(3, expect.anything())
})

it('lists who was seen, with the map label and age', () => {
  render(<EnemyRadarSettings />)
  const table = screen.getByRole('table')
  expect(within(table).getByText('Judas')).toBeInTheDocument()
  expect(within(table).getByText('Crag Mine Field · Portal')).toBeInTheDocument()
  expect(within(table).getByText('2 min')).toBeInTheDocument()
})

it('lets admins add a guild without spaces and remove one', () => {
  render(<EnemyRadarSettings />)
  fireEvent.change(screen.getByLabelText('Nome da guild inimiga'), { target: { value: 'BIack LisT' } })
  fireEvent.click(screen.getByRole('button', { name: 'Adicionar' }))
  expect(state.add).toHaveBeenCalledWith('BIackLisT', expect.anything())
  fireEvent.click(screen.getByTitle('Tirar Betrayed do radar'))
  expect(state.remove).toHaveBeenCalledWith(7, expect.anything())
})

it('leaves our own guilds out of the radar', () => {
  render(<EnemyRadarSettings />)
  expect(screen.queryByText('BIackLisT')).not.toBeInTheDocument()
})

it('members only see the list', () => {
  state.data.canConfigure = false
  render(<EnemyRadarSettings />)
  expect(screen.queryByLabelText('Nome da guild inimiga')).not.toBeInTheDocument()
  expect(screen.queryByTitle('Tirar Betrayed do radar')).not.toBeInTheDocument()
})


it('controls game points globally without hiding the panel or changing guilds', () => {
  const view = render(<EnemyRadarSettings />)
  fireEvent.click(screen.getByRole('button', { name: 'Desligar pontos vermelhos no jogo' }))
  expect(state.updateSettings).toHaveBeenCalledWith(false, expect.anything())
  expect(state.add).not.toHaveBeenCalled()
  expect(state.remove).not.toHaveBeenCalled()
  state.data.gamePointsEnabled = false
  view.rerender(<EnemyRadarSettings />)
  expect(screen.getByRole('table')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: 'Ligar pontos vermelhos no jogo' }))
  expect(state.updateSettings).toHaveBeenLastCalledWith(true, expect.anything())
})

it('does not grant ordinary members the global switch', () => {
  state.data.canConfigure = false
  render(<EnemyRadarSettings />)
  expect(screen.queryByRole('button', { name: /pontos vermelhos no jogo/i })).not.toBeInTheDocument()
})

it('disables the switch against an older backend and ignores the removed local preference', () => {
  state.data.gamePointsEnabled = undefined
  localStorage.setItem('enemy-radar.visible', 'false')
  render(<EnemyRadarSettings />)
  expect(screen.getByRole('button', { name: 'Desligar pontos vermelhos no jogo' })).toBeDisabled()
  expect(screen.getByRole('table')).toBeVisible()
  localStorage.removeItem('enemy-radar.visible')
})
