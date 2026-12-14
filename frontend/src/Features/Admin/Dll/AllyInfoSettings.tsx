import { useState, type FormEvent } from 'react'
import { usePublishDll } from '@/Domain/Dll/hooks/useDll'
import {
  allyInfoDownloadUrl,
  useAddMapOverviewViewer,
  useAllyInfoReleases,
  useMapOverviewViewers,
  useRemoveMapOverviewViewer,
} from '@/Domain/Dll/hooks/useAllyInfo'
import { dllVersionFromFile } from '@/Domain/Dll/dllFileVersion'
import { Button } from '@/Shared/ui/components/Button/Button'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'

/**
 * Mapa Geral e DLL dos aliados (allyinfo). Líder e Admin sempre veem o Mapa Geral; aqui entram os outros
 * personagens que podem abri-lo, inclusive os líderes das guilds aliadas. A allyinfo tem versões à parte: só as
 * DLLs dos aliados se atualizam com ela, e os membros não recebem aviso.
 */
export function AllyInfoSettings() {
  return (
    <>
      <MapOverviewViewers />
      <AllyInfoRelease />
    </>
  )
}

function MapOverviewViewers() {
  const { data: viewers } = useMapOverviewViewers()
  const add = useAddMapOverviewViewer()
  const remove = useRemoveMapOverviewViewer()
  const { showToast } = useAppToast()
  const [name, setName] = useState('')
  const [note, setNote] = useState('')
  if (!viewers) return null

  const fail = (e: unknown) => showToast(e instanceof Error ? e.message : 'Não foi possível salvar.', 'error')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const character = name.trim()
    if (!character) return
    add.mutate({ name: character, note: note.trim() }, {
      onSuccess: () => {
        showToast(`${character} agora vê o Mapa Geral.`, 'success')
        setName('')
        setNote('')
      },
      onError: fail,
    })
  }

  return (
    <Panel title="Quem vê o Mapa Geral" code={`${viewers.length}`} className="market-watch">
      <p className="dll-admin__muted">
        Líder e Admin sempre veem. Os personagens desta lista também abrem o Mapa Geral no jogo (membros, aliados,
        inimigos e a vida dos PBs em todos os mapas), na nossa DLL ou na DLL dos aliados. Escreva o nome do personagem
        como no jogo.
      </p>
      <form className="market-watch__form" onSubmit={submit}>
        <input
          className="chat-translator__search"
          placeholder="Personagem (ex.: líder da Energy)"
          aria-label="Nome do personagem"
          maxLength={16}
          value={name}
          onChange={(e) => setName(e.target.value.replace(/\s/g, ''))}
        />
        <input
          className="chat-translator__search"
          placeholder="Observação (opcional)"
          aria-label="Observação"
          maxLength={60}
          value={note}
          onChange={(e) => setNote(e.target.value)}
        />
        <Button size="sm" type="submit" loading={add.isPending} disabled={!name.trim()}>Liberar</Button>
      </form>
      {viewers.length === 0 ? (
        <p className="dll-admin__muted">Só Líder e Admin.</p>
      ) : (
        <div className="chat-translator__chips">
          {viewers.map((v) => (
            <span key={v.id} className="chat-translator__chip" title={v.note ?? undefined}>
              {v.name}
              {v.note ? ` · ${v.note}` : ''}
              <button
                type="button"
                title={`Tirar ${v.name} do Mapa Geral`}
                disabled={remove.isPending}
                onClick={() => remove.mutate(v.id, { onError: fail })}
              >
                ✕
              </button>
            </span>
          ))}
        </div>
      )}
    </Panel>
  )
}

function AllyInfoRelease() {
  const { data: releases = [] } = useAllyInfoReleases()
  const publish = usePublishDll()
  const { showToast } = useAppToast()
  const [dll, setDll] = useState<File | null>(null)
  const [version, setVersion] = useState<string | null>(null)
  const [signature, setSignature] = useState<File | null>(null)
  const [notes, setNotes] = useState('')
  const [fileKey, setFileKey] = useState(0)
  const latest = releases[0] ?? null

  const chooseDll = async (chosen: File | null) => {
    setDll(chosen)
    setVersion(chosen ? await dllVersionFromFile(chosen, 'AllyInfo') : null)
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!dll || !version || !signature) return
    try {
      await publish.mutateAsync({ channel: 'allyinfo', version, notes, dll, signature, file: null })
      showToast(`DLL dos aliados v${version} publicada: as instaladas se atualizam sozinhas.`, 'success')
      setDll(null)
      setVersion(null)
      setSignature(null)
      setNotes('')
      setFileKey((k) => k + 1)
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível publicar.', 'error')
    }
  }

  return (
    <Panel title="DLL dos aliados (allyinfo)" code={latest ? `v${latest.version}` : 'NENHUMA'}>
      <p className="dll-admin__muted">
        Só o Mapa Geral, sem a nossa HUD. Quem usa envia onde está, os inimigos que vê e a vida dos PBs, e recebe de
        volta o mesmo que a gente vê. Mande o .zip para os aliados; depois disso a DLL deles se atualiza sozinha.
      </p>
      {latest && (
        <p>
          <strong>v{latest.version}</strong> · {new Date(latest.publishedAt).toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' })}
          {latest.publishedBy ? ` · ${latest.publishedBy}` : ''}{' '}
          <a className="btn btn--secondary btn--sm" href={allyInfoDownloadUrl(latest)} download>Baixar .zip</a>
        </p>
      )}
      <form className="dll-admin__form" onSubmit={submit}>
        <label>
          version.dll da allyinfo
          <input key={`ally-dll-${fileKey}`} type="file" accept=".dll" onChange={(e) => void chooseDll(e.target.files?.[0] ?? null)} />
          {dll && (version
            ? <small>Versão v{version}.</small>
            : <small className="dll-admin__error">Esta não é a DLL dos aliados (não tem AllyInfo/versão dentro).</small>)}
        </label>
        <label>
          version.dll.sig
          <input key={`ally-sig-${fileKey}`} type="file" accept=".sig" onChange={(e) => setSignature(e.target.files?.[0] ?? null)} />
        </label>
        <label>
          O que mudou
          <textarea value={notes} onChange={(e) => setNotes(e.target.value)} rows={2} />
        </label>
        <Button size="sm" type="submit" loading={publish.isPending} disabled={!dll || !version || !signature}>
          Publicar para os aliados
        </Button>
      </form>
    </Panel>
  )
}
