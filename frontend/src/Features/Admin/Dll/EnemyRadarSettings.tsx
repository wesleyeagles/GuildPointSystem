import { useState, type FormEvent } from 'react'
import {
  ENEMY_HIGHLIGHT_ICONS,
  type EnemyHighlightIcon,
  useAddEnemyGuild,
  useAddEnemyHighlight,
  useEnemyRadar,
  useRemoveEnemyGuild,
  useRemoveEnemyHighlight,
} from '@/Domain/EnemyRadar/hooks/useEnemyRadar'
import { mapLabel } from '@/Domain/Location/gameMaps'
import { Button } from '@/Shared/ui/components/Button/Button'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'

const VISIBILITY_KEY = 'enemy-radar.visible'

const age = (s: number) => (s < 60 ? `${s} s` : `${Math.floor(s / 60)} min`)
const iconOf = (icon: number) => ENEMY_HIGHLIGHT_ICONS.find((i) => i.value === icon) ?? ENEMY_HIGHLIGHT_ICONS[0]

/**
 * Radar de guilds inimigas: a DLL de cada membro lê a guild de quem está por perto e, se for uma guild da lista,
 * avisa o site; todos os membros com a DLL 1.53.0+ veem pontos vermelhos no mapa do jogo (M).
 */
export function EnemyRadarSettings() {
  const { data } = useEnemyRadar()
  const { showToast } = useAppToast()
  const add = useAddEnemyGuild()
  const remove = useRemoveEnemyGuild()
  const addHighlight = useAddEnemyHighlight()
  const removeHighlight = useRemoveEnemyHighlight()
  const [name, setName] = useState('')
  const [nick, setNick] = useState('')
  const [icon, setIcon] = useState<EnemyHighlightIcon>(1)
  const [visible, setVisible] = useState(() => {
    try { return localStorage.getItem(VISIBILITY_KEY) !== 'false' }
    catch { return true }
  })
  if (!data) return null
  const guilds = data.guilds.filter((g) => !g.ally)
  const highlights = data.highlights ?? []
  const highlighted = (n: string) => highlights.some((h) => h.nick.toLowerCase() === n.toLowerCase())

  const fail = (e: unknown) => showToast(e instanceof Error ? e.message : 'Não foi possível salvar.', 'error')
  const toggleVisibility = () => {
    const next = !visible
    setVisible(next)
    try { localStorage.setItem(VISIBILITY_KEY, String(next)) }
    catch { showToast('Preferência aplicada nesta tela, mas não foi possível salvá-la neste navegador.', 'error') }
  }
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const guild = name.trim()
    if (!guild) return
    add.mutate(guild, {
      onSuccess: () => {
        showToast(`${guild} entrou no radar.`, 'success')
        setName('')
      },
      onError: fail,
    })
  }

  const highlight = (target: string, chosen: EnemyHighlightIcon) => {
    addHighlight.mutate({ nick: target, icon: chosen }, {
      onSuccess: () => {
        showToast(`${target} em destaque (${iconOf(chosen).label.toLowerCase()}).`, 'success')
        setNick('')
      },
      onError: fail,
    })
  }
  const submitHighlight = (e: FormEvent) => {
    e.preventDefault()
    const target = nick.trim()
    if (target) highlight(target, icon)
  }

  return (
    <Panel title="Radar de guilds inimigas" code={`${guilds.length}`} className="market-watch">
      <Button size="sm" aria-pressed={visible} aria-controls="enemy-radar-content" onClick={toggleVisibility}>
        {visible ? 'Ocultar radar neste navegador' : 'Mostrar radar neste navegador'}
      </Button>
      <p className="dll-admin__muted">
        Esta opção só mostra ou oculta este painel neste navegador. A coleta e o radar no jogo continuam ativos.
        As guilds cadastradas e as permissões permanecem iguais.
      </p>
      <div id="enemy-radar-content" hidden={!visible}>
      <p className="dll-admin__muted">
        A DLL de cada membro lê a guild de quem está por perto. Quem for de uma guild da lista aparece como ponto
        vermelho no mapa do jogo (M) para todos os membros, por 15 segundos depois da última vez que alguém viu.
        Escreva o nome exatamente como no jogo: maiúsculas contam, e há guilds com nome parecido para enganar
        (ex.: BIackLisT com I). Só Admin e Líder editam a lista.
      </p>

      {data.canConfigure && (
        <form className="market-watch__form" onSubmit={submit}>
          <input
            className="chat-translator__search"
            placeholder="Nome da guild (ex.: Betrayed)"
            aria-label="Nome da guild inimiga"
            maxLength={16}
            value={name}
            onChange={(e) => setName(e.target.value.replace(/\s/g, ''))}
          />
          <Button size="sm" type="submit" loading={add.isPending} disabled={!name.trim()}>Adicionar</Button>
        </form>
      )}

      {guilds.length === 0 ? (
        <p className="dll-admin__muted">Nenhuma guild no radar.</p>
      ) : (
        <div className="chat-translator__chips">
          {guilds.map((g) => (
            <span key={g.id} className="chat-translator__chip">
              {g.name}
              {data.canConfigure && (
                <button
                  type="button"
                  title={`Tirar ${g.name} do radar`}
                  disabled={remove.isPending}
                  onClick={() => remove.mutate(g.id, { onError: fail })}
                >
                  ✕
                </button>
              )}
            </span>
          ))}
        </div>
      )}

      <h4 className="chat-glossary__heading">Inimigos em destaque</h4>
      <p className="dll-admin__muted">
        Pelo nick do jogo: no Mapa Geral e no mapa do jogo (M) o ponto vermelho dele ganha o ícone em cima e fica por
        cima dos outros (DLL 1.89.0+). O mesmo nick de novo troca o ícone.
      </p>
      {data.canConfigure && (
        <form className="market-watch__form" onSubmit={submitHighlight}>
          <input
            className="chat-translator__search"
            placeholder="Nick do inimigo"
            aria-label="Nick do inimigo em destaque"
            maxLength={16}
            value={nick}
            onChange={(e) => setNick(e.target.value.replace(/\s/g, ''))}
          />
          <select
            className="chat-translator__search"
            aria-label="Ícone do destaque"
            value={icon}
            onChange={(e) => setIcon(Number(e.target.value) as EnemyHighlightIcon)}
          >
            {ENEMY_HIGHLIGHT_ICONS.map((i) => (
              <option key={i.value} value={i.value}>{`${i.symbol} ${i.label}`}</option>
            ))}
          </select>
          <Button size="sm" type="submit" loading={addHighlight.isPending} disabled={!nick.trim()}>Destacar</Button>
        </form>
      )}
      {highlights.length === 0 ? (
        <p className="dll-admin__muted">Ninguém em destaque.</p>
      ) : (
        <div className="chat-translator__chips">
          {highlights.map((h) => (
            <span key={h.id} className="chat-translator__chip" title={iconOf(h.icon).label}>
              {`${iconOf(h.icon).symbol} ${h.nick}`}
              {data.canConfigure && (
                <button
                  type="button"
                  title={`Tirar ${h.nick} do destaque`}
                  disabled={removeHighlight.isPending}
                  onClick={() => removeHighlight.mutate(h.id, { onError: fail })}
                >
                  ✕
                </button>
              )}
            </span>
          ))}
        </div>
      )}

      <h4 className="chat-glossary__heading">Vistos nos últimos 10 minutos</h4>
      {data.sightings.length === 0 ? (
        <p className="dll-admin__muted">Ninguém visto.</p>
      ) : (
        <table className="market-watch__table">
          <thead>
            <tr><th>Nick</th><th>Guild</th><th>Onde</th><th>Visto por</th><th>Há</th>{data.canConfigure && <th />}</tr>
          </thead>
          <tbody>
            {data.sightings.map((s) => (
              <tr key={s.nick}>
                <td>{s.nick}</td>
                <td>{s.guild}</td>
                <td>
                  {s.map
                    ? `${mapLabel(s.map)}${s.region && s.region !== s.map ? ` · ${s.region}` : ''}`
                    : <span className="dll-admin__muted">—</span>}
                </td>
                <td>{s.seenBy}</td>
                <td>{age(s.ageSeconds)}</td>
                {data.canConfigure && (
                  <td>
                    {!highlighted(s.nick) && (
                      <button
                        type="button"
                        className="chat-translator__chip"
                        title={`Destacar ${s.nick} com coroa`}
                        disabled={addHighlight.isPending}
                        onClick={() => highlight(s.nick, 1)}
                      >
                        👑
                      </button>
                    )}
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      )}
      </div>
    </Panel>
  )
}
