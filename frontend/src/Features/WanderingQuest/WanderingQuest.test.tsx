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
  // um modelo por passo (mob ou NPC) + o Thought Eater à parte
  expect(screen.getAllByTestId('mob').map((m) => m.textContent)).toEqual([
    'npc-neutral-guardian', 'npc-wandering-old-man', 'npc-neutral-guardian', 'shadow-of-fear', 'npc-neutral-guardian',
    'wandering-silence', 'npc-fiery-guardian', 'npc-neutral-guardian', 'npc-neutral-guardian', 'npc-neutral-guardian',
    'caliana-atrock', 'npc-neutral-guardian', 'npc-neutral-guardian', 'guardian-slime', 'shadow-of-elios', 'thought-eater',
  ])
  expect(screen.getByText('Split Stone')).toBeTruthy()
  expect(screen.getByText('→ Vulcão')).toBeTruthy()
})
