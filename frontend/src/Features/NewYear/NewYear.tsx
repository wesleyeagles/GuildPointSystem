import { useEffect, useState } from 'react'
import { useNewYear, useUpdateNewYearConfig, type BoardView, type NewYearOverview, type QuestStats } from '@/Domain/NewYear/hooks/useNewYear'
import { Button } from '@/Shared/ui/components/Button/Button'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'
import { useLanguage } from '@/Shared/i18n/i18n'
import {
  CW_TREE_MINUTES, DAILY_RESET_MINUTES, GARLAND_PASSIVE, GARLAND_PASSIVE_EN, HAT_EFFECTS, HAT_EFFECTS_EN, HAT_STEPS, JEWELRY_EFFECTS,
  JEWELRY_EFFECTS_EN, JEWELRY_STEPS, RACES, RECIPES, TOP_BONUSES, TOP_BONUSES_EN, TOP_BONUS_MINUTES, TREE_MINUTES, TYPES, countdown, hhmm,
  nextOf, treeType, upgradeCost,
} from './newYearData'
import './NewYear.styles.scss'

const TREE_NAMES = ['Toys', 'Garlands', 'Stars']
const fmt = (n: number) => n.toLocaleString('pt-BR')
const localTime = (ms: number) => new Date(ms).toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' })
const ago = (iso: string | null) => (iso ? `${Math.max(0, Math.round((Date.now() - Date.parse(iso)) / 60_000))} min` : '—')
/** Tabelas e frases com números no meio: o texto inteiro em inglês fora do PT (o tradutor do site troca nó por nó). */
const useEnglish = () => useLanguage() !== 'pt'
const scopeName = (day: boolean, en: boolean) => (day ? (en ? 'daily' : 'dia') : (en ? 'overall' : 'geral'))

function useNow(stepMs = 1000) {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const id = window.setInterval(() => setNow(Date.now()), stepMs)
    return () => window.clearInterval(id)
  }, [stepMs])
  return now
}

/**
 * Evento de Ano Novo 2027 (Cerberus): horários das árvores, enfeites das raças e tops (lidos de cerberus-games.com/tree
 * pelas DLLs), quests do evento contadas pela DLL, mobs do evento vistos agora em Ether, calculadora do chapéu e da joia.
 */
export function NewYearPage() {
  const { data, isLoading } = useNewYear()
  return (
    <div className="new-year">
      <Schedule />
      {isLoading || !data ? <p className="new-year__muted">Carregando…</p> : (
        <>
          {!data.running && <p className="new-year__warn">O evento acabou.</p>}
          <Decorations data={data} />
          <Tops data={data} />
          <Quests stats={data.quests} />
          <LiveMobs data={data} />
          <Calculator data={data} />
          <Bonuses />
          <Recipes />
        </>
      )}
    </div>
  )
}

function Schedule() {
  const now = useNow()
  const tree = nextOf(TREE_MINUTES, now)
  const rows = [
    { label: 'Árvore de Ano Novo (White Hole, Ether)', detail: `com ${TREE_NAMES[treeType(tree.minute)]}`, next: tree },
    { label: 'Árvore da CW (chip da raça que perdeu)', detail: '10 min antes da CW', next: nextOf(CW_TREE_MINUTES, now) },
    { label: 'Reset da quest diária', detail: 'Event Curator em HQ', next: nextOf(DAILY_RESET_MINUTES, now) },
    { label: 'Bônus dos tops', detail: 'vale 24 h', next: nextOf(TOP_BONUS_MINUTES, now) },
  ]
  const following = [1, 2, 3].map((i) => nextOf(TREE_MINUTES, tree.at + (i - 1) * 3_600_000))
  return (
    <Panel title="Horários">
      <table className="new-year__table">
        <thead><tr><th>Evento</th><th>Brasília</th><th>Seu horário</th><th>Falta</th></tr></thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.label} className={r.next.at - now < 5 * 60_000 ? 'new-year__soon' : undefined}>
              <td>{r.label}<span className="new-year__muted new-year__detail">{r.detail}</span></td>
              <td>{hhmm(r.next.minute)}</td>
              <td>{localTime(r.next.at)}</td>
              <td className="new-year__mono">{countdown(r.next.at - now)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="new-year__muted new-year__note">
        {`Próximas árvores: ${following.map((t) => `${hhmm(t.minute)} ${TREE_NAMES[treeType(t.minute)]}`).join(' · ')}. Quando a árvore morre, nascem Mini-Trees no White Hole a cada 30 s por 5 min: elas são necessárias para a quest diária.`}
      </p>
    </Panel>
  )
}

function Decorations({ data }: { data: NewYearOverview }) {
  const en = useEnglish()
  return (
    <Panel title="Enfeites das raças">
      <div className="new-year__races">
        {data.races.map((race) => (
          <div key={race.race} className={`new-year__race${race.race === data.race ? ' new-year__race--ours' : ''}`}>
            <h3>{RACES[race.race]}</h3>
            {race.decorations.length === 0 ? <p className="new-year__muted">Ainda não lido.</p> : race.decorations.map((d) => {
              const pct = d.points != null && d.needed ? Math.min(100, (d.points / d.needed) * 100) : d.level >= 5 ? 100 : 0
              return (
                <div key={d.type} className="new-year__decoration">
                  <div className="new-year__decoration-head">
                    <span>{TYPES[d.type]}</span>
                    <strong>{`${en ? 'Lv' : 'Nv'} ${d.level}/5`}</strong>
                  </div>
                  <div className="new-year__bar"><span style={{ width: `${pct}%` }} /></div>
                  {d.points != null && d.needed != null && d.level < 5 && (
                    <span className="new-year__muted new-year__small">{`${fmt(d.points)} / ${fmt(d.needed)}`}</span>
                  )}
                </div>
              )
            })}
            <span className="new-year__muted new-year__small">{en ? `Read ${ago(race.readAt)} ago` : `Lido há ${ago(race.readAt)}`}</span>
          </div>
        ))}
      </div>
      <p className="new-year__muted new-year__note">
        {'Toys aumenta as recompensas das quests; Garland, os buffs da raça; Star, o nível máximo do chapéu e da joia. Lido de cerberus-games.com/tree pelas DLLs dos membros a cada ~12 min.'}
      </p>
    </Panel>
  )
}

function Tops({ data }: { data: NewYearOverview }) {
  const en = useEnglish()
  const [scope, setScope] = useState<'day' | 'top'>('day')
  const board: BoardView = scope === 'day' ? data.day : data.top
  return (
    <Panel title={en ? `${RACES[data.race]} tops` : `Tops dos ${RACES[data.race]}s`} actions={
      <div className="new-year__tabs">
        <button type="button" className={scope === 'day' ? 'is-active' : ''} onClick={() => setScope('day')}>Dia anterior</button>
        <button type="button" className={scope === 'top' ? 'is-active' : ''} onClick={() => setScope('top')}>Geral</button>
      </div>
    }>
      {data.mine.length > 0 && (
        <p className="new-year__ok">
          {`${en ? 'You' : 'Você'}: ${data.mine.map((p) => `${TYPES[p.type]} ${scopeName(p.board === 'DAY', en)} ${p.rank}º`).join(' · ')}`}
        </p>
      )}
      {data.guild.length > 0 && (
        <p className="new-year__note">
          <strong>Guild nos tops:</strong>{' '}
          <span data-no-i18n>{data.guild.map((p) => `${p.nickname} (${TYPES[p.type]} ${scopeName(p.board === 'DAY', en)} ${p.rank}º)`).join(', ')}</span>
        </p>
      )}
      {board.columns.length === 0 ? <p className="new-year__muted">Ainda não lido.</p> : (
        <div className="new-year__boards">
          {board.columns.map((column, type) => (
            <div key={type}>
              <h3>{TYPES[type]}</h3>
              <ol className="new-year__board">
                {column.map((e) => (
                  <li key={`${e.rank}-${e.name}`} className={[e.guild ? 'is-guild' : '', e.rank === 30 ? 'is-cut' : '', e.rank > 30 ? 'is-out' : ''].join(' ')}>
                    <span className="new-year__rank">{e.rank}</span>
                    <span data-no-i18n className="new-year__name">{e.name}</span>
                    <span className="new-year__mono">{e.points}</span>
                  </li>
                ))}
              </ol>
            </div>
          ))}
        </div>
      )}
      <p className="new-year__muted new-year__note">
        {en ? `Up to 30th place in each column gets a 24 h bonus (handed out at 18:10 BRT). Guild members in green. Read ${ago(board.readAt)} ago.`
          : `Até o 30º de cada coluna ganha bônus por 24 h (entregue às 18:10). Em verde, membros da guild. Lido há ${ago(board.readAt)}.`}
      </p>
    </Panel>
  )
}

function Quests({ stats }: { stats: QuestStats }) {
  const en = useEnglish()
  const { questPoints, dailyCap } = stats.config
  return (
    <Panel title="Quests do evento">
      <p>
        Hoje você entregou <strong>{stats.mine.count}</strong> quests
        {stats.mine.points > 0 && <> e ganhou <strong>{stats.mine.points}</strong> pontos</>}.
      </p>
      <p className="new-year__muted new-year__note">
        {en
          ? `The DLL counts every Random Reward Box that goes into your bags (not the ones from the Replicator). ${questPoints > 0
            ? `Each quest is worth ${questPoints} site points${dailyCap > 0 ? `, up to ${dailyCap} a day` : ''}.` : 'For now quests give no site points.'}`
          : `A DLL conta cada Random Reward Box que entra nas suas bolsas (não conta a do Replicator). ${questPoints > 0
            ? `Cada quest vale ${questPoints} pontos do site${dailyCap > 0 ? `, até ${dailyCap} por dia` : ''}.` : 'Por enquanto as quests não dão pontos do site.'}`}
      </p>
      <div className="new-year__columns">
        <Ranking title="Hoje" rows={stats.today} />
        <Ranking title="Evento inteiro" rows={stats.event} />
      </div>
      {stats.canConfigure && <QuestConfigForm stats={stats} />}
    </Panel>
  )
}

function Ranking({ title, rows }: { title: string; rows: QuestStats['today'] }) {
  return (
    <div>
      <h3>{title}</h3>
      {rows.length === 0 ? <p className="new-year__muted">Ninguém ainda.</p> : (
        <ol className="new-year__board">
          {rows.map((r, i) => (
            <li key={r.nickname}>
              <span className="new-year__rank">{i + 1}</span>
              <span data-no-i18n className="new-year__name">{r.nickname}</span>
              <span className="new-year__mono">{r.count}</span>
            </li>
          ))}
        </ol>
      )}
    </div>
  )
}

function QuestConfigForm({ stats }: { stats: QuestStats }) {
  const update = useUpdateNewYearConfig()
  const { showToast } = useAppToast()
  const [points, setPoints] = useState(stats.config.questPoints)
  const [cap, setCap] = useState(stats.config.dailyCap)
  return (
    <form className="new-year__config" onSubmit={(e) => {
      e.preventDefault()
      update.mutate({ questPoints: points, dailyCap: cap }, {
        onSuccess: () => showToast('Pontos das quests salvos.', 'success'),
        onError: (err) => showToast(err instanceof Error ? err.message : 'Não foi possível salvar.', 'error'),
      })
    }}>
      <label>Pontos por quest <input type="number" min={0} max={100} value={points} onChange={(e) => setPoints(Number(e.target.value))} /></label>
      <label>Limite por dia (0 = sem limite) <input type="number" min={0} max={10000} value={cap} onChange={(e) => setCap(Number(e.target.value))} /></label>
      <Button type="submit" disabled={update.isPending}>Salvar</Button>
      {stats.config.updatedBy && <span className="new-year__muted new-year__small">Alterado por <span data-no-i18n>{stats.config.updatedBy}</span></span>}
    </form>
  )
}

const GRADE_LABEL = (g: number, en: boolean) => (g === 4 ? (en ? 'Tree' : 'Árvore') : g === 5 ? 'Mini-Tree' : `GR${g}`)

function LiveMobs({ data }: { data: NewYearOverview }) {
  const en = useEnglish()
  const shown = data.liveMobs.filter((m) => m.grade >= 2)
  const gr1 = data.liveMobs.length - shown.length
  return (
    <Panel title="Mobs do evento vistos agora (Ether)">
      {shown.length === 0 ? <p className="new-year__muted">Nenhum GR2, GR3 ou árvore visto no último minuto.</p> : (
        <table className="new-year__table">
          <thead><tr><th>{en ? 'Grade' : 'Grau'}</th><th>Mob</th><th>{en ? 'Position' : 'Posição'}</th><th>{en ? 'Seen' : 'Visto há'}</th></tr></thead>
          <tbody>
            {shown.map((m) => (
              <tr key={`${m.name}-${m.x}-${m.z}`} className={m.grade === 3 || m.grade === 5 ? 'new-year__soon' : undefined}>
                <td>{GRADE_LABEL(m.grade, en)}</td>
                <td data-no-i18n>{m.name}</td>
                <td className="new-year__mono">{`${m.x}, ${m.z}`}</td>
                <td className="new-year__mono">{countdown(m.ageSeconds * 1000)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <p className="new-year__muted new-year__note">
        {en
          ? `${gr1 > 0 ? `${gr1} GR1 near members. ` : ''}Only GR3 drops the Big New Year Gift Box (and there is no loot during CW). In game, GR2, GR3 and the trees show on the map (M) for everyone.`
          : `${gr1 > 0 ? `${gr1} GR1 por perto dos membros. ` : ''}Só o GR3 solta a Big New Year Gift Box (e não dá loot durante a CW). No jogo, os GR2, GR3 e as árvores aparecem no mapa (M) para todos.`}
      </p>
    </Panel>
  )
}

function Calculator({ data }: { data: NewYearOverview }) {
  const en = useEnglish()
  const [item, setItem] = useState<'hat' | 'jewelry'>('hat')
  const [from, setFrom] = useState(0)
  const [to, setTo] = useState(5)
  const steps = item === 'hat' ? HAT_STEPS : JEWELRY_STEPS
  const cost = upgradeCost(steps, Math.min(from, to), Math.max(from, to))
  const star = data.races.find((r) => r.race === data.race)?.decorations.find((d) => d.type === 2)?.level ?? 0
  const effects = item === 'hat' ? (en ? HAT_EFFECTS_EN : HAT_EFFECTS) : (en ? JEWELRY_EFFECTS_EN : JEWELRY_EFFECTS)
  const top = Math.max(from, to)
  return (
    <Panel title="Calculadora: chapéu e joia">
      <div className="new-year__config">
        <label>Item
          <select value={item} onChange={(e) => setItem(e.target.value as 'hat' | 'jewelry')}>
            <option value="hat">{en ? 'New Year Hat (level 50+)' : 'New Year Hat (nível 50+)'}</option>
            <option value="jewelry">{en ? 'New Year Jewelry / MAU Generator (level 35+)' : 'New Year Jewelry / MAU Generator (nível 35+)'}</option>
          </select>
        </label>
        <label>De <select value={from} onChange={(e) => setFrom(Number(e.target.value))}>{[0, 1, 2, 3, 4].map((n) => <option key={n} value={n}>{n}</option>)}</select></label>
        <label>Para <select value={to} onChange={(e) => setTo(Number(e.target.value))}>{[1, 2, 3, 4, 5].map((n) => <option key={n} value={n}>{n}</option>)}</select></label>
      </div>
      <ul className="new-year__cost">
        <li><strong>{cost.needle}</strong> Tree Needle</li>
        {cost.ct > 0 && <li><strong>{cost.ct}</strong> CT</li>}
        {cost.diamond > 0 && <li><strong>{cost.diamond}</strong> Diamond Talic</li>}
        <li><strong>{fmt(cost.kk)}kk</strong></li>
        <li>{en ? `Star Decoration level ${cost.star}+ (yellow snowflake in HQ)` : `Star Decoration nível ${cost.star}+ (floco amarelo em HQ)`}</li>
      </ul>
      <p className={star >= cost.star ? 'new-year__ok' : 'new-year__warn'}>
        {en ? `${RACES[data.race]} Star now: level ${star || '?'}${star >= cost.star ? ' (you can do it)' : ' (not yet)'}.`
          : `Star dos ${RACES[data.race]}s agora: nível ${star || '?'}${star >= cost.star ? ' (dá para fazer)' : ' (ainda não dá)'}.`}
      </p>
      <p className="new-year__muted new-year__note">
        {en
          ? `Level ${top}: ${effects[top]}. ${item === 'jewelry' ? 'With Star 3+, the jewelry combines with the Citadel jewelry (HDH) and keeps the set.' : 'Combines with the helmet and keeps the set; loses the bonus 1 month later.'}`
          : `Nível ${top}: ${effects[top]}. ${item === 'jewelry' ? 'Com Star 3+, a joia combina com a joia Citadel (HDH) e mantém o set.' : 'Combina com o capacete e mantém o set; perde o bônus 1 mês depois.'}`}
      </p>
    </Panel>
  )
}

function Bonuses() {
  const en = useEnglish()
  const bonuses = en ? TOP_BONUSES_EN : TOP_BONUSES
  return (
    <Panel title="Bônus">
      <h3>Tops (por raça, 24 h)</h3>
      <table className="new-year__table">
        <thead><tr><th>Top</th><th>1º–3º</th><th>4º–10º</th><th>11º–30º</th></tr></thead>
        <tbody>
          {bonuses.flatMap((scopes, type) => scopes.map((ranks, scope) => (
            <tr key={`${type}-${scope}`}>
              <td>{`${TYPES[type]} ${scopeName(scope === 0, en)}`}</td>
              {ranks.map((r, i) => <td key={i}>{r}</td>)}
            </tr>
          )))}
        </tbody>
      </table>
      <h3>Garland (buff passivo da raça)</h3>
      <ul className="new-year__list">{(en ? GARLAND_PASSIVE_EN : GARLAND_PASSIVE).slice(2).map((t, i) => <li key={i}>{`${en ? 'Level' : 'Nível'} ${i + 2}: ${t}`}</li>)}</ul>
      <p className="new-year__muted new-year__note">
        {en ? '60 min active buff: kill the blue snowflake in HQ, pick up the Garland Decoration and trade it at the event NPC (up to 10% PVE damage, 25% EXP at level 5).'
          : 'Buff ativo de 60 min: mate o floco azul em HQ, pegue a Garland Decoration e troque no NPC do evento (até 10% dano PVE, 25% EXP no nível 5).'}
      </p>
    </Panel>
  )
}

function Recipes() {
  const en = useEnglish()
  return (
    <Panel title="O que fazer com as caixas">
      <table className="new-year__table">
        <tbody>
          {RECIPES.map((r) => (
            <tr key={r.item}><td data-no-i18n><strong>{r.item}</strong></td><td data-no-i18n>{en ? r.recipeEn : r.recipe}</td></tr>
          ))}
        </tbody>
      </table>
    </Panel>
  )
}
