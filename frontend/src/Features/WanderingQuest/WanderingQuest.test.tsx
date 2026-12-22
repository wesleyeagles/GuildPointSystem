// @vitest-environment jsdom
import { render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { WanderingQuestPage } from './WanderingQuest'

vi.mock('./MobViewer', () => ({ MobViewer: ({ model }: { model: string }) => <div data-testid="mob">{model}</div> }))

it('lista os 15 passos em ordem, com os mobs e as recompensas', () => {
  const { container } = render(<WanderingQuestPage />)
  const steps = container.querySelectorAll('.wq-step')
  expect(steps).toHaveLength(15)
  expect(steps[0].textContent).toContain('Fearlessness and experience')
  expect(steps[5].textContent).toContain('Matar 1 Wandering Silence')
  expect(steps[5].classList.contains('wq-step--focus')).toBe(true)
  expect(steps[14].textContent).toContain('Pilgrim')
  // 5 mobs da cadeia + o Thought Eater à parte
  expect(screen.getAllByTestId('mob').map((m) => m.textContent)).toEqual([
    'shadow-of-fear', 'wandering-silence', 'caliana-atrock', 'guardian-slime', 'shadow-of-elios', 'thought-eater',
  ])
  expect(screen.getByText('Split Stone')).toBeTruthy()
  expect(screen.getByText('→ Vulcão')).toBeTruthy()
})
