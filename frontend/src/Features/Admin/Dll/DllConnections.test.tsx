import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { DllConnections } from './DllConnections'

const state = vi.hoisted(() => ({ role: 'ADMINISTRADOR', pending: false, error: false, fetching: false, refetch: vi.fn(), query: vi.fn(), count: 3 }))
vi.mock('@/Features/Auth/contexts/AuthContext', () => ({ useAuthContext: () => ({ user: { memberId: 7 }, hasRole: () => ['ADMINISTRADOR', 'LIDER'].includes(state.role) }) }))
vi.mock('@/Domain/Dll/hooks/useDllConnections', () => ({ useDllConnections: (id: number) => {
  state.query(id)
  return { isPending: state.pending, isError: state.error, isFetching: state.fetching, refetch: state.refetch,
    data: { queriedAt: '2026-12-27T15:00:00Z', characterCount: state.count, groups: state.count ? [
      { ip: '203.0.113.1', characterCount: 2, characters: ['Alpha', 'Beta'].map(characterName => ({ characterName, dllVersion: '2.11.0', lastUploadAt: '2026-12-27T14:59:00Z' })) },
      { ip: '2001:db8::1', characterCount: 1, characters: [{ characterName: 'Solo', dllVersion: null, lastUploadAt: '2026-12-27T14:59:00Z' }] },
    ] : [] } }
} }))
beforeEach(() => { state.role = 'ADMINISTRADOR'; state.pending = false; state.error = false; state.fetching = false; state.count = 3; state.query.mockClear(); state.refetch.mockClear() })
it('groups shared addresses by default and can show single-character IPs', () => {
  render(<DllConnections />)
  expect(screen.getByText('Alpha')).toBeInTheDocument()
  expect(screen.getByText('Beta')).toBeInTheDocument()
  expect(screen.queryByText('Solo')).not.toBeInTheDocument()
  fireEvent.click(screen.getByLabelText('Somente IPs compartilhados'))
  expect(screen.getByText('Solo')).toBeInTheDocument()
  expect(screen.getByText('2001:db8::1')).toBeInTheDocument()
  expect(screen.getByText(/12:00:00/)).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Atualizar conexões' }))
  expect(state.refetch).toHaveBeenCalledOnce()
})
it.each(['MEMBRO', 'MODERADOR'])('does not mount or query the panel for %s', role => {
  state.role = role
  render(<DllConnections />)
  expect(screen.queryByText('Conexões recentes da DLL')).not.toBeInTheDocument()
  expect(state.query).not.toHaveBeenCalled()
})
it('allows the existing leader hierarchy', () => {
  state.role = 'LIDER'
  render(<DllConnections />)
  expect(state.query).toHaveBeenCalledWith(7)
})
it('hides old sensitive data on a failed refresh', () => {
  state.error = true
  render(<DllConnections />)
  expect(screen.getByRole('alert')).toBeInTheDocument()
  expect(screen.queryByText('203.0.113.1')).not.toBeInTheDocument()
})
it('shows the empty snapshot and initial loading states', () => {
  state.count = 0
  const view = render(<DllConnections />)
  expect(screen.getByText(/Nenhum upload recente/)).toBeInTheDocument()
  state.pending = true
  view.rerender(<DllConnections />)
  expect(screen.getByRole('status')).toHaveTextContent('Carregando conexões')
})
