export type KnifeVariant = { code: string; name: string; level: number; attack: number[]; effects: string[]; description: string | null }

/**
 * Tooltip de item com o visual do jogo: nome entre colchetes no topo, rótulos azuis alinhados à direita, valores brancos,
 * ícone no canto e a descrição no fim. Rótulos e textos em inglês, como o cliente mostra; nível, ataque, efeitos e
 * descrição vêm do Item.edf/NDItem.edf do cliente da Cerberus.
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
      {variant.description && (
        <>
          <div className="game-tooltip__desc-title">[Description]</div>
          <p className="game-tooltip__desc">{variant.description}</p>
        </>
      )}
    </div>
  )
}
