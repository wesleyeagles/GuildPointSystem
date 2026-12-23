// @vitest-environment jsdom
import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { NewYearKnivesPage } from './NewYearKnives'

vi.mock('./KnifeViewer', () => ({ KnifeViewer: ({ knifeId }: { knifeId: string }) => <div data-testid="viewer">{knifeId}</div> }))

it('mostra os 28 modelos, o tooltip do jogo e troca a faca do 3D', () => {
  const { container } = render(<NewYearKnivesPage />)
  expect(screen.getAllByRole('button', { name: /^Modelo N?\d+$/ })).toHaveLength(28)
  expect(screen.getByTestId('viewer').textContent).toBe('21')
  const tooltip = container.querySelector('.game-tooltip')?.textContent
  expect(tooltip).toContain('New Year Knife')
  // efeitos atuais do cliente (o market mostra Moving speed 1.1, Max HP 8%, Dodge 10)
  expect(tooltip).toContain('moving speed 1.10 Increase')
  expect(tooltip).toContain('Max. HP 8% Increase')

  fireEvent.click(screen.getByRole('button', { name: 'Modelo 03' }))
  expect(screen.getByTestId('viewer').textContent).toBe('03')
  expect(screen.getByText(/^Código:/).textContent).toBe('Código: iwcri03')

  fireEvent.mouseEnter(screen.getByRole('button', { name: 'Modelo 27' }))
  expect(document.getElementById('nyk-hover-tooltip')?.textContent).toContain('Required Level')
})

it('inclui a NY Skin roxa (Amethyst Abyss) do patch novo com as versões New Year Knife', () => {
  render(<NewYearKnivesPage />)
  fireEvent.click(screen.getByRole('button', { name: 'Modelo N05' }))
  expect(screen.getByTestId('viewer').textContent).toBe('n05')
  expect(screen.getByRole('button', { name: 'NY Skin' })).toBeTruthy()
  expect(screen.getAllByText('[NY Skin [Amethyst Abyss]]')).not.toHaveLength(0)
  fireEvent.click(screen.getByRole('button', { name: 'Normal' }))
  expect(screen.getByText(/^Código:/).textContent).toBe('Código: iwknn14')
})
