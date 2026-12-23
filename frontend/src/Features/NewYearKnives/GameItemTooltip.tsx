export type KnifeVariant = { code: string; name: string; level: number; attack: number[]; effects: string[]; skin: boolean }

// Descrições lidas do cliente da Cerberus (tabela de descrições dos itens, em inglês como no jogo).
const DESCRIPTION_BASE =
  '[Available combination for upgrading: 48,49 Elan relic one-handed weapons, Gold knife, 50 PVP one-handed weapons]. New Year Knife will lost its magical energy at 30th of January (Knife skin will be not changed and knife will have only +1 speed effect)'
const DESCRIPTION_SKIN =
  'Available reverse combination for returning New Year Knife + Weapon. New Year Knife will lost its magical energy at 30th of January (Knife skin will be not changed and knife will have only +1 speed effect)'

/**
 * Tooltip de item com o visual do jogo: nome entre colchetes no topo, rótulos azuis alinhados à direita, valores brancos,
 * ícone no canto e a descrição no fim. Rótulos e textos em inglês, como o cliente mostra.
 */
export function GameItemTooltip({ variant, icon, id }: { variant: KnifeVariant; icon: string; id?: string }) {
  const rows: [string, string, 'value' | 'green'][] = [
    ['Type', 'Knife', 'value'],
    ['Required Level', String(variant.level), 'value'],
    ['Race', 'No limitation', 'value'],
    ['Division', 'Military', 'value'],
    ['Durability', 'No limitation', 'value'],
    ['Attack', `${variant.attack[0]} - ${variant.attack[1]}`, 'green'],
    ['Element', 'None', 'value'],
  ]
  return (
    <div className="game-tooltip" id={id} role="tooltip">
      <div className="game-tooltip__title">[{variant.name}]</div>
      <div className="game-tooltip__body">
        <img className="game-tooltip__icon" src={icon} alt="" width={64} height={64} />
        <dl className="game-tooltip__rows">
          {rows.map(([label, value, kind]) => (
            <div key={label} className="game-tooltip__row">
              <dt>{label}</dt>
              <dd className={kind === 'green' ? 'is-green' : undefined}>{value}</dd>
            </div>
          ))}
          {variant.effects.map((e, i) => (
            <div key={e} className="game-tooltip__row">
              <dt>{i === 0 ? 'Special Effects' : ''}</dt>
              <dd>{e}</dd>
            </div>
          ))}
        </dl>
      </div>
      <div className="game-tooltip__desc-title">[Description]</div>
      <p className="game-tooltip__desc">{variant.skin ? DESCRIPTION_SKIN : DESCRIPTION_BASE}</p>
    </div>
  )
}
