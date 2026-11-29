// @vitest-environment jsdom
import { render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { GrMapPage } from './GrMap'
const state = vi.hoisted(() => ({ access: { isPending: false, isError: false, data: { canView: false } } }))
vi.mock('@/Domain/GrMap/hooks/useGrMap', () => ({
  useGrMapAccess: () => state.access,
  useGrMapDocument: () => ({ data: { id: 'snapshot1', html: '<h1>Private data</h1>' }, isFetching: false, isError: false, refetch: vi.fn() }),
}))
beforeEach(() => { state.access = { isPending: false, isError: false, data: { canView: false } } })
it('does not mount private data without authorization; revocation removes the frame', () => {
  const view = render(<GrMapPage />)
  expect(screen.queryByTitle('Mapa 3D privado')).toBeNull()
  state.access.data.canView = true; view.rerender(<GrMapPage />)
  expect(screen.getByTitle('Mapa 3D privado').getAttribute('sandbox')).toBe('allow-scripts')
  state.access.data.canView = false; view.rerender(<GrMapPage />)
  expect(screen.queryByTitle('Mapa 3D privado')).toBeNull()
})
it('fails closed on an access refresh error', () => {
  state.access.data.canView = true; state.access.isError = true
  render(<GrMapPage />)
  expect(screen.queryByTitle('Mapa 3D privado')).toBeNull()
})
