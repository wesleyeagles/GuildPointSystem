import { useState } from 'react'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { GameItemTooltip, type KnifeVariant } from './GameItemTooltip'
import { KnifeViewer } from './KnifeViewer'
import variantsJson from './variants.json'
import './NewYearKnives.styles.scss'

const variants = variantsJson as Record<string, KnifeVariant[]>
/** Os 17 modelos da New Year Knife (o número é o fim do código do item, ex.: iwcri21). */
const IDS = Object.keys(variants).sort()
const icon = (id: string) => `/facas-ano-novo/icons/knife-${id}.png`
const short = (v: KnifeVariant) => v.name.replace('New Year Knife', '').replace(/[()]/g, '').trim() || 'Normal'

/**
 * Facas do evento de Ano Novo da Cerberus: modelos, brilhos e partículas tirados do cliente, o ícone com o tooltip do
 * jogo e uma Cora com a faca na mão. Página sem link no site (só pela URL), de Administrador+.
 */
export function NewYearKnivesPage() {
  const [id, setId] = useState(IDS.includes('21') ? '21' : IDS[0])
  const [variantIdx, setVariantIdx] = useState(0)
  const [hover, setHover] = useState<string | null>(null)
  const list = variants[id] ?? []
  const variant = list[Math.min(variantIdx, list.length - 1)]

  return (
    <div className="new-year-knives">
      <Panel title="Facas de Ano Novo" code="ADM">
        <p className="new-year-knives__muted">
          Os 17 visuais da New Year Knife, com os modelos, brilhos e partículas do cliente da Cerberus. Todas as versões
          do item (normal, Gold Knife, Elan Relict 48/49, PVP 50) usam o mesmo modelo; muda só o tooltip. Passe o mouse
          num ícone para ver o tooltip; arraste o 3D para girar e role para aproximar.
        </p>
        <div className="new-year-knives__layout">
          <div className="new-year-knives__side">
            <ul className="nyk-slots" aria-label="Modelos da faca">
              {IDS.map((k) => (
                <li key={k} className="nyk-slots__item">
                  <button
                    type="button"
                    className={`nyk-slot${k === id ? ' is-active' : ''}`}
                    aria-pressed={k === id}
                    aria-label={`Modelo ${k}`}
                    aria-describedby={hover === k ? 'nyk-hover-tooltip' : undefined}
                    onClick={() => setId(k)}
                    onMouseEnter={() => setHover(k)}
                    onMouseLeave={() => setHover(null)}
                    onFocus={() => setHover(k)}
                    onBlur={() => setHover(null)}
                  >
                    <img src={icon(k)} alt="" width={48} height={48} />
                    <span className="nyk-slot__num">{k}</span>
                  </button>
                  {hover === k && variants[k]?.[0] && (
                    <div className="nyk-slots__hover">
                      <GameItemTooltip id="nyk-hover-tooltip" variant={k === id ? variant : variants[k][0]} icon={icon(k)} />
                    </div>
                  )}
                </li>
              ))}
            </ul>
            <div className="nyk-variants" role="group" aria-label="Versão do item">
              {list.map((v, i) => (
                <button key={v.code} type="button" className={v === variant ? 'is-active' : undefined} onClick={() => setVariantIdx(i)}>
                  {short(v)}
                </button>
              ))}
            </div>
            {variant && <GameItemTooltip variant={variant} icon={icon(id)} />}
            <p className="new-year-knives__muted new-year-knives__code">Código: {variant?.code}</p>
          </div>
          <KnifeViewer knifeId={id} />
        </div>
      </Panel>
    </div>
  )
}
