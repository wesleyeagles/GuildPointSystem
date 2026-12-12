import { useState, type FormEvent } from 'react'
import { useAddAllyGuild, useEnemyRadar, useRemoveEnemyGuild } from '@/Domain/EnemyRadar/hooks/useEnemyRadar'
import { Button } from '@/Shared/ui/components/Button/Button'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'

/**
 * Guilds aliadas: a DLL 1.64.0+ de cada membro desenha a barra de HP em cima de quem é de uma dessas guilds,
 * sem precisar clicar no personagem. Fica na mesma tabela do radar (ally = true).
 */
export function AllyGuildSettings() {
  const { data } = useEnemyRadar()
  const { showToast } = useAppToast()
  const add = useAddAllyGuild()
  const remove = useRemoveEnemyGuild()
  const [name, setName] = useState('')
  if (!data) return null
  const guilds = data.guilds.filter((g) => g.ally)

  const fail = (e: unknown) => showToast(e instanceof Error ? e.message : 'Não foi possível salvar.', 'error')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const guild = name.trim()
    if (!guild) return
    add.mutate(guild, {
      onSuccess: () => {
        showToast(`${guild} agora mostra a barra de HP.`, 'success')
        setName('')
      },
      onError: fail,
    })
  }

  return (
    <Panel title="Guilds aliadas (barra de HP)" code={`${guilds.length}`} className="market-watch">
      <p className="dll-admin__muted">
        Quem for de uma dessas guilds aparece no jogo com a barra de HP em cima do nome, sem precisar clicar no
        personagem. Escreva o nome exatamente como no jogo: maiúsculas contam (BIackLisT com I é outra guild que
        BlackLisT com L). Só Admin e Líder editam a lista.
      </p>

      {data.canConfigure && (
        <form className="market-watch__form" onSubmit={submit}>
          <input
            className="chat-translator__search"
            placeholder="Nome da guild (ex.: BIackLisT)"
            aria-label="Nome da guild aliada"
            maxLength={16}
            value={name}
            onChange={(e) => setName(e.target.value.replace(/\s/g, ''))}
          />
          <Button size="sm" type="submit" loading={add.isPending} disabled={!name.trim()}>Adicionar</Button>
        </form>
      )}

      {guilds.length === 0 ? (
        <p className="dll-admin__muted">Nenhuma guild aliada.</p>
      ) : (
        <div className="chat-translator__chips">
          {guilds.map((g) => (
            <span key={g.id} className="chat-translator__chip">
              {g.name}
              {data.canConfigure && (
                <button
                  type="button"
                  title={`Tirar ${g.name} das aliadas`}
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
    </Panel>
  )
}
