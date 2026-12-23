/**
 * Dados fixos do evento de Ano Novo 2027 da Cerberus (thread 33440), em horário de Brasília (UTC-3 fixo; o servidor
 * anuncia em Moscou, 6 h na frente). Sem React: testado em newYearData.test.ts.
 */

export const TYPES = ['Toys', 'Garland', 'Star'] as const
export const RACES = ['Bellato', 'Cora', 'Accretia'] as const

const BRT_OFFSET_MS = -3 * 3600_000
const DAY_MS = 86_400_000

export interface NextTime {
  /** Instante (ms) do próximo. */
  at: number
  /** Minuto do dia em Brasília. */
  minute: number
}

/** Próximo horário (estritamente depois de agora) entre os minutos do dia de Brasília. */
export function nextOf(minutes: number[], now: number): NextTime {
  const local = now + BRT_OFFSET_MS
  const dayStart = Math.floor(local / DAY_MS) * DAY_MS
  let best: NextTime | null = null
  for (const day of [0, 1]) {
    for (const minute of minutes) {
      const at = dayStart + day * DAY_MS + minute * 60_000 - BRT_OFFSET_MS
      if (at > now && (!best || at < best.at)) best = { at, minute }
    }
  }
  return best!
}

const range = (from: number, step: number, count: number) => Array.from({ length: count }, (_, i) => from + i * step)

/** Árvore de Ether (White Hole): toda hora :30; o tipo gira: 0:30 Toys, 1:30 Garlands, 2:30 Stars… */
export const TREE_MINUTES = range(30, 60, 24)
export const treeType = (minute: number) => Math.floor(minute / 60) % 3
/** Árvore da CW: 10 min antes da CW (06/14/22 Moscou = 00/08/16 Brasília), ao lado do chip da raça que perdeu. */
export const CW_TREE_MINUTES = [23 * 60 + 50, 7 * 60 + 50, 15 * 60 + 50]
/** Reset da quest diária (09:00 Moscou) e entrega dos bônus dos tops (00:10 Moscou). */
export const DAILY_RESET_MINUTES = [3 * 60]
export const TOP_BONUS_MINUTES = [18 * 60 + 10]

export const hhmm = (minute: number) => `${String(Math.floor(minute / 60)).padStart(2, '0')}:${String(minute % 60).padStart(2, '0')}`

/** "2h 05m", "4m 10s". */
export function countdown(ms: number) {
  const s = Math.max(0, Math.round(ms / 1000))
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = s % 60
  return h > 0 ? `${h}h ${String(m).padStart(2, '0')}m` : `${m}m ${String(sec).padStart(2, '0')}s`
}

/** Upgrade do NY Hat (Star da raça no nível pedido ou acima): needle, CT, Diamond Talic e kk por passo. */
export const HAT_STEPS = [
  { star: 1, needle: 1, ct: 0, diamond: 0, kk: 10 },
  { star: 2, needle: 25, ct: 50, diamond: 0, kk: 75 },
  { star: 3, needle: 50, ct: 99, diamond: 0, kk: 100 },
  { star: 4, needle: 75, ct: 0, diamond: 2, kk: 100 },
  { star: 5, needle: 99, ct: 0, diamond: 4, kk: 130 },
]

/** Upgrade da NY Jewelry / MAU Generator: needle e 7,5 kk por passo. */
export const JEWELRY_STEPS = [
  { star: 1, needle: 1, ct: 0, diamond: 0, kk: 7.5 },
  { star: 2, needle: 5, ct: 0, diamond: 0, kk: 7.5 },
  { star: 3, needle: 10, ct: 0, diamond: 0, kk: 7.5 },
  { star: 4, needle: 15, ct: 0, diamond: 0, kk: 7.5 },
  { star: 5, needle: 20, ct: 0, diamond: 0, kk: 7.5 },
]

export interface Cost { needle: number; ct: number; diamond: number; kk: number; star: number }

/** Soma do nível {@code from} até {@code to} (0..5); star = nível de Star que o último passo pede. */
export function upgradeCost(steps: typeof HAT_STEPS, from: number, to: number): Cost {
  const out: Cost = { needle: 0, ct: 0, diamond: 0, kk: 0, star: 0 }
  for (let i = from; i < to; i++) {
    const s = steps[i]
    out.needle += s.needle
    out.ct += s.ct
    out.diamond += s.diamond
    out.kk += s.kk
    out.star = s.star
  }
  return out
}

/** Bônus do chapéu e da joia por nível de Star (texto da thread). */
export const HAT_EFFECTS = ['—', '2 crítico', '3 crítico, 2% HP', '4 crítico, 4% HP, 2% dano', '6 crítico, 7% HP, 5% dano', '8 crítico, 12% HP, 8% dano']
export const HAT_EFFECTS_EN = ['—', '2 crit', '3 crit, 2% HP', '4 crit, 4% HP, 2% damage', '6 crit, 7% HP, 5% damage', '8 crit, 12% HP, 8% damage']
export const JEWELRY_EFFECTS = ['—', '10% ataque, 1 crítico, 1 anti-crit, 5 esquiva/10 defesa', '15% ataque, 2 crítico, 2 anti-crit, 10 esquiva/15 defesa',
  '20% ataque, 3 crítico, 3 anti-crit, 15 esquiva/20 defesa', '25% ataque, 4 crítico, 4 anti-crit, 20 esquiva/25 defesa',
  '30% ataque, 5 crítico, 5 anti-crit, 20 esquiva/25 defesa']
export const JEWELRY_EFFECTS_EN = ['—', '10% attack, 1 crit, 1 anti-crit, 5 dodge/10 defense', '15% attack, 2 crit, 2 anti-crit, 10 dodge/15 defense',
  '20% attack, 3 crit, 3 anti-crit, 15 dodge/20 defense', '25% attack, 4 crit, 4 anti-crit, 20 dodge/25 defense',
  '30% attack, 5 crit, 5 anti-crit, 20 dodge/25 defense']

/** Buff passivo da raça pelo nível de Garland. */
export const GARLAND_PASSIVE = ['—', '—', '0,9% absorção, 1% drop, 2,5% dano de animus, 1,5% absorção MAU',
  '1,8% absorção, 2% drop, 5% dano de animus, 3,5% absorção MAU', '2,7% absorção, 3% drop, 7,5% dano de animus, 6% absorção MAU',
  '3,6% absorção, 4% drop, 10% dano de animus, 9% absorção MAU']
export const GARLAND_PASSIVE_EN = ['—', '—', '0.9% absorption, 1% drop, 2.5% animus damage, 1.5% MAU absorption',
  '1.8% absorption, 2% drop, 5% animus damage, 3.5% MAU absorption', '2.7% absorption, 3% drop, 7.5% animus damage, 6% MAU absorption',
  '3.6% absorption, 4% drop, 10% animus damage, 9% MAU absorption']

/** Bônus dos tops por raça (passivo de 24 h, entregue às 18:10): [tipo][escopo 0 dia / 1 geral][faixa 1-3, 4-10, 11-30]. */
export const TOP_BONUSES: string[][][] = [
  [['8% HP', '5% HP', '3% HP'], ['10% dano, 5% absorção MAU', '7% dano, 3% absorção MAU', '5% dano, 1% absorção MAU']],
  [['5% dano geral, 8% dano MAU', '3% dano geral, 5% dano MAU', '2% dano geral, 3% dano MAU'], ['8 anti-crit', '5 anti-crit', '3 anti-crit']],
  [['6% absorção, 6% absorção MAU', '4% absorção, 4% absorção MAU', '2% absorção, 2% absorção MAU'], ['8% vampirismo, 6% dano MAU', '5% vampirismo, 4% dano MAU', '3% vampirismo, 2% dano MAU']],
]

export const TOP_BONUSES_EN: string[][][] = [
  [['8% HP', '5% HP', '3% HP'], ['10% damage, 5% MAU absorption', '7% damage, 3% MAU absorption', '5% damage, 1% MAU absorption']],
  [['5% general damage, 8% MAU damage', '3% general damage, 5% MAU damage', '2% general damage, 3% MAU damage'], ['8 anti-crit', '5 anti-crit', '3 anti-crit']],
  [['6% absorption, 6% MAU absorption', '4% absorption, 4% MAU absorption', '2% absorption, 2% MAU absorption'], ['8% vampirism, 6% MAU damage', '5% vampirism, 4% MAU damage', '3% vampirism, 2% MAU damage']],
]

export const tier = (rank: number) => (rank <= 3 ? 0 : rank <= 10 ? 1 : rank <= 30 ? 2 : -1)

/** Combinações das caixas (Small/Normal/Big New Year Gift Box). */
export const RECIPES = [
  { item: '(3GR) Relic Swapper', recipe: '1 Swapper + 1 relic 3GR qualquer + 40kk = 1 relic 3GR aleatória (não negociável)', recipeEn: '1 Swapper + any 3GR relic + 40kk = 1 random 3GR relic (untradable)' },
  { item: '(4GR) Relic Swapper', recipe: '1 Swapper + 1 relic 4GR qualquer + 300kk = 1 relic 4GR aleatória (não negociável)', recipeEn: '1 Swapper + any 4GR relic + 300kk = 1 random 4GR relic (untradable)' },
  { item: 'Mysterious Empty Envelope', recipe: '1 envelope + 10 T5 Envelope + 75kk = 1 T6 Gem Set', recipeEn: '1 envelope + 10 T5 Envelope + 75kk = 1 T6 Gem Set' },
  { item: 'Chocolate Thickener', recipe: '1 thickener + 15 Chocolate (33%) = 15 Event Chocolate (50%) (Lv. 1-55)', recipeEn: '1 thickener + 15 Chocolate (33%) = 15 Event Chocolate (50%) (Lv. 1-55)' },
  { item: 'Alchemical Mixer', recipe: '1 mixer + 15 Attack Potion 55% = 15 Attack Potion 60%; ou + 1 Crit Potion 15 = 15 Attack/Crit Potion 55%/5', recipeEn: '1 mixer + 15 Attack Potion 55% = 15 Attack Potion 60%; or + 1 Crit Potion 15 = 15 Attack/Crit Potion 55%/5' },
  { item: 'Extra Charge Spray', recipe: '1 spray + 1 Extra Charge Clip [5%] (1000) = clip [7%] (1000); 3 sprays + clip [5%] (5000) = clip [7%] (5000)', recipeEn: '1 spray + 1 Extra Charge Clip [5%] (1000) = clip [7%] (1000); 3 sprays + clip [5%] (5000) = clip [7%] (5000)' },
  { item: 'Random Reward Box Doubler', recipe: '1 doubler + 1 Random Reward Box = Doubled Random Reward Box (não dobra de novo)', recipeEn: '1 doubler + 1 Random Reward Box = Doubled Random Reward Box (cannot be doubled again)' },
  { item: 'Random Reward Box Replicator', recipe: '33 replicators + 33 Random Reward Box do mesmo nível = 66 caixas daquele nível', recipeEn: '33 replicators + 33 Random Reward Box of the same level = 66 boxes of that level' },
  { item: 'New Year Booster Coupon', recipe: 'cupom + seu booster = NY Booster (mantém as talics; +5% anti-crit até 29/01, a skin fica)', recipeEn: 'coupon + your booster = NY Booster (keeps the talics; +5% anti-crit until 01/29, the skin stays)' },
  { item: 'Box with New Year Sword', recipe: 'skin de espada aleatória: 1,1 velocidade, 10 esquiva, 8% HP até 29/01 (talic NÃO fica)', recipeEn: 'random sword skin: 1.1 speed, 10 dodge, 8% HP until 01/29 (the talic does NOT stay)' },
]
