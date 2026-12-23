import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { MobViewer } from './MobViewer'
import steps from './questData.json'
import './WanderingQuest.styles.scss'

type Reward = { name: string; count: number; icon: string | null; dest: string | null }
type Step = {
  row: number
  title: string
  objective: string
  kind: 'kill' | 'talk' | string
  note: string | null
  text: string | null
  rewards: Reward[]
  mob?: string
  npc?: string
  mobCode?: string
  model?: string | null
}

const APPROX = new Set(['shadow-of-elios'])
/** No cliente da Cerberus estes 5 NPCs são cópias do mesmo arquivo de modelo (NEUTRALC_COINEXCHANGE_017). */
const SHARED_NPC = 'npc-neutral-guardian'

/**
 * Cadeia de quests do Wandering Silence, montada do cliente da Cerberus (Quest.edf + NDQuest.edf), com os ícones dos
 * itens e os mobs em 3D animados. Página sem link no site (só pela URL), de Administrador+.
 */
export function WanderingQuestPage() {
  const list = steps as Step[]
  return (
    <div className="wandering-quest">
      <Panel title="Cadeia de quests do Wandering Silence" code="ADM">
        <p className="wandering-quest__muted">
          Montada dos arquivos do cliente da Cerberus. A ordem segue a tabela de quests e os itens que passam de uma quest
          para a outra (quem liga as quests é o servidor). Mobs e NPCs são os modelos do cliente, com as animações do jogo:
          arraste para girar, role para aproximar.
        </p>
        <ol className="wandering-quest__steps">
          {list.map((s, i) => (
            <li key={s.row} className={`wq-step wq-step--${s.kind}${s.row === 4149 ? ' wq-step--focus' : ''}`}>
              <span className="wq-step__num">{i + 1}</span>
              {s.model && (
                <div className="wq-step__mob">
                  <MobViewer model={s.model} label={s.mob ?? s.npc ?? ''} />
                  <p className="wq-step__approx">{s.mob ?? s.npc}</p>
                  {APPROX.has(s.model) && <p className="wq-step__approx">Modelo base (aproximado): o da Cerberus está cifrado no cliente.</p>}
                  {s.model === SHARED_NPC && (
                    <p className="wq-step__approx">
                      No cliente, Guardian of the Abyss, Blind Seer, Guardian of Choice, Logos-01 e Wanderer of Dust usam o mesmo modelo.
                    </p>
                  )}
                </div>
              )}
              <div className="wq-step__body">
                <h3>{s.title} <small>linha {s.row}</small></h3>
                <p className="wq-step__objective">{s.objective}</p>
                {s.note && <p>{s.note}</p>}
                {s.text && <blockquote>“{s.text}”</blockquote>}
              </div>
              <div className="wq-step__rewards">
                <span className="wandering-quest__muted">Recompensa</span>
                {s.rewards.length === 0 && <span>—</span>}
                {s.rewards.map((r) => (
                  <div key={r.name} className="wq-reward">
                    <span className="wq-reward__slot">
                      {r.icon && <img src={`/quest-wandering/icons/${r.icon}`} alt="" width={48} height={48} />}
                      {r.count > 1 && <b>x{r.count}</b>}
                    </span>
                    <span>
                      <span className="wq-reward__name">{r.name}</span>
                      {r.dest && <span className="wq-reward__dest">→ {r.dest}</span>}
                    </span>
                  </div>
                ))}
              </div>
            </li>
          ))}
        </ol>
      </Panel>

      <Panel title="Thought Eater" code="EXTRA">
        <div className="wq-extra">
          <div className="wq-step__mob"><MobViewer model="thought-eater" label="Thought Eater" /></div>
          <p className="wandering-quest__muted">
            Não é alvo de nenhuma quest no cliente. Mesmo HP do Wandering Silence (12.850); o modelo é o DREADNOUGHT.
            As respostas das charadas e onde fica cada NPC ou monstro não estão nos arquivos do cliente.
          </p>
        </div>
      </Panel>
    </div>
  )
}
