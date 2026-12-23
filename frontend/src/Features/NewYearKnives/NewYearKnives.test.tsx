// @vitest-environment jsdom
import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { NewYearKnivesPage } from './NewYearKnives'

vi.mock('./KnifeViewer', () => ({ KnifeViewer: ({ knifeId }: { knifeId: string }) => <div data-testid="viewer">{knifeId}</div> }))

it('mostra os 17 modelos, o tooltip do jogo e troca a faca do 3D', () => {
  const { container } = render(<NewYearKnivesPage />)
  expect(screen.getAllByRole('button', { name: /^Modelo \d+$/ })).toHaveLength(17)
  expect(screen.getByTestId('viewer').textContent).toBe('21')
  expect(container.querySelector('.game-tooltip')?.textContent).toContain('New Year Knife')

  fireEvent.click(screen.getByRole('button', { name: 'Modelo 03' }))
  expect(screen.getByTestId('viewer').textContent).toBe('03')
  expect(screen.getByText(/^Código:/).textContent).toMatch(/Código: \S+/)

  fireEvent.mouseEnter(screen.getByRole('button', { name: 'Modelo 27' }))
  expect(document.getElementById('nyk-hover-tooltip')?.textContent).toContain('Required Level')
})
