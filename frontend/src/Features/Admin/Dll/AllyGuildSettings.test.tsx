import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { AllyGuildSettings } from './AllyGuildSettings'

const state = vi.hoisted(() => ({
  data: {
    canConfigure: true,
    guilds: [
      { id: 7, name: 'Betrayed', createdAt: '2026-11-26T20:00:00Z', ally: false },
      { id: 8, name: 'BIackLisT', createdAt: '2026-12-09T20:00:00Z', ally: true },
    ],
    sightings: [],
  },
  add: vi.fn(),
  remove: vi.fn(),
}))
vi.mock('@/Domain/EnemyRadar/hooks/useEnemyRadar', () => ({
  useEnemyRadar: () => ({ data: state.data }),
  useAddAllyGuild: () => ({ mutate: state.add, isPending: false }),
  useRemoveEnemyGuild: () => ({ mutate: state.remove, isPending: false }),
}))
vi.mock('@/Shared/ui/components/AppToast/AppToast', () => ({ useAppToast: () => ({ showToast: vi.fn() }) }))
beforeEach(() => { state.data.canConfigure = true; state.add.mockClear(); state.remove.mockClear() })

it('shows only our guilds and lets admins add and remove', () => {
  render(<AllyGuildSettings />)
  expect(screen.queryByText('Betrayed')).not.toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Nome da guild aliada'), { target: { value: 'Black LisT' } })
  fireEvent.click(screen.getByRole('button', { name: 'Adicionar' }))
  expect(state.add).toHaveBeenCalledWith('BlackLisT', expect.anything())
  fireEvent.click(screen.getByTitle('Tirar BIackLisT das aliadas'))
  expect(state.remove).toHaveBeenCalledWith(8, expect.anything())
})

it('members only see the list', () => {
  state.data.canConfigure = false
  render(<AllyGuildSettings />)
  expect(screen.getByText('BIackLisT')).toBeInTheDocument()
  expect(screen.queryByLabelText('Nome da guild aliada')).not.toBeInTheDocument()
})
