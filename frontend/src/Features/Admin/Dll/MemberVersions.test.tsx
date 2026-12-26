import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { MemberVersions } from './MemberVersions'

const members = Array.from({ length: 23 }, (_, i) => ({
  memberId: i + 1,
  nickname: `Nick${String(i + 1).padStart(2, '0')}`,
  dllVersion: '2.3.1',
  lastSyncAt: '2026-12-26T12:00:00Z',
  outdated: i === 22,
}))
vi.mock('@/Domain/Dll/hooks/useDll', () => ({ useMemberDlls: () => ({ data: members, isLoading: false }) }))

const rows = () => screen.getAllByRole('row').length - 1

it('shows 10 members per page', () => {
  render(<MemberVersions />)
  expect(rows()).toBe(10)
  fireEvent.click(screen.getByRole('button', { name: 'Próxima página' }))
  fireEvent.click(screen.getByRole('button', { name: 'Próxima página' }))
  expect(rows()).toBe(3)
  expect(screen.getByRole('button', { name: 'Próxima página' })).toBeDisabled()
})

it('searches every page by nick and goes back to the first page', () => {
  render(<MemberVersions />)
  fireEvent.click(screen.getByRole('button', { name: 'Próxima página' }))
  fireEvent.change(screen.getByLabelText('Buscar membro'), { target: { value: 'nick2' } })
  expect(rows()).toBe(4)
  expect(screen.getByText('Nick20')).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Buscar membro'), { target: { value: 'ninguem' } })
  expect(screen.getByText('Nenhum membro encontrado.')).toBeInTheDocument()
})

it('filters only outdated members', () => {
  render(<MemberVersions />)
  fireEvent.click(screen.getByLabelText('Só desatualizados'))
  expect(rows()).toBe(1)
  expect(screen.getByText('Nick23')).toBeInTheDocument()
})
