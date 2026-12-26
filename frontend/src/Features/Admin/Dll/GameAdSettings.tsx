import { useRef, useState, type FormEvent } from 'react'
import {
  useDeleteGameAd,
  useGameAds,
  usePlayGameAd,
  useUploadGameAd,
  type GameAdView,
} from '@/Domain/GameAd/hooks/useGameAds'
import { Button } from '@/Shared/ui/components/Button/Button'
import { MemberPicker, type Chosen } from './MemberPicker'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'

function megabytes(bytes: number) {
  return `${(bytes / (1024 * 1024)).toLocaleString('pt-BR', { maximumFractionDigits: 1 })} MB`
}

function when(iso: string) {
  return new Date(iso).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
}

/**
 * Admin/Líder: sobe um MP4 e toca no canto esquerdo da tela de todos os membros online (DLL 1.94.0+), com som e
 * sem botão de fechar. "English Player" não recebe.
 */
export function GameAdSettings() {
  const { data } = useGameAds()
  if (!data?.canManage) return null
  return <GameAdPanel view={data} />
}

function GameAdPanel({ view }: { view: GameAdView }) {
  const { showToast } = useAppToast()
  const upload = useUploadGameAd()
  const play = usePlayGameAd()
  const remove = useDeleteGameAd()
  const [file, setFile] = useState<File | null>(null)
  const [name, setName] = useState('')
  const [allMembers, setAllMembers] = useState(true)
  const [audience, setAudience] = useState<Chosen[]>([])
  const [allies, setAllies] = useState<string[]>([])
  const [allyDraft, setAllyDraft] = useState('')
  const canPlay = allMembers || audience.length > 0 || allies.length > 0
  const members = allMembers ? 'todos no jogo' : audience.length === 1 ? audience[0].nickname : `${audience.length} membros`
  const who = allies.length === 0 ? members
    : !allMembers && audience.length === 0 ? `${allies.length} aliado(s)`
    : `${members} + ${allies.length} aliado(s)`
  const addAllies = () => {
    const names = allyDraft.split(/[,;\s]+/).map((n) => n.trim()).filter(Boolean)
    if (names.length === 0) return
    setAllies((current) => {
      const seen = new Set(current.map((n) => n.toLowerCase()))
      const next = [...current]
      for (const n of names) if (!seen.has(n.toLowerCase()) && n.length <= 40) { seen.add(n.toLowerCase()); next.push(n) }
      return next.slice(0, 200)
    })
    setAllyDraft('')
  }
  const input = useRef<HTMLInputElement>(null)
  const fail = (err: unknown) => showToast(err instanceof Error ? err.message : 'Não foi possível.', 'error')

  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (!file) return
    if (file.size > view.maxBytes) {
      showToast(`O vídeo pode ter no máximo ${megabytes(view.maxBytes)}.`, 'error')
      return
    }
    upload.mutate({ file, name }, {
      onSuccess: () => {
        showToast('AD guardado. Agora é só tocar.', 'success')
        setFile(null)
        setName('')
        if (input.current) input.current.value = ''
      },
      onError: fail,
    })
  }

  const playing = view.playing

  return (
    <Panel title="AD no jogo" code={`${view.ads.length}`} className="market-watch">
      <p className="dll-admin__muted">
        Toca um vídeo MP4 pequeno no canto esquerdo da tela de todos os membros que estão no jogo (DLL 1.94.0 ou mais
        nova), com som e sem botão de fechar, para todos ou só para a lista que você escolher. Quem tem a tag English
        Player não recebe, nem estando na lista. Quem entrar no jogo mais de
        2 minutos depois do "Tocar agora" não vê. Até {megabytes(view.maxBytes)}; vídeo curto e leve (360p) chega mais
        rápido para todos.
      </p>

      {playing && (
        <p className="dll-admin__muted">
          {playing.live ? 'Tocando agora' : 'Último'}: <strong>{playing.name}</strong>
          {' '}· {playing.startedBy ?? '?'} · {when(playing.startedAt)}
          {' '}· {playing.allMembers ? 'todos os membros' : playing.audience.length > 0 ? `para ${playing.audience.join(', ')}` : 'nenhum membro'}
          {playing.characters?.length > 0 && <> · aliados: {playing.characters.join(', ')}</>}
        </p>
      )}

      <form className="market-watch__form" onSubmit={submit}>
        <input
          ref={input}
          className="chat-translator__search"
          type="file"
          accept="video/mp4,.mp4"
          aria-label="Arquivo MP4 do AD"
          onChange={(e) => setFile(e.target.files?.[0] ?? null)}
        />
        <input
          className="chat-translator__search market-watch__field--item"
          placeholder="Nome (opcional)"
          aria-label="Nome do AD"
          maxLength={120}
          value={name}
          onChange={(e) => setName(e.target.value)}
        />
        <Button size="sm" type="submit" loading={upload.isPending} disabled={!file}>Enviar MP4</Button>
      </form>

      <h4 className="chat-glossary__heading">Quem vê ({allMembers ? 'todos' : audience.length})</h4>
      <div className="market-watch__form member-picker__row">
        <MemberPicker
          label="Adicionar quem vê o AD"
          placeholder="Adicionar quem vê (nick)"
          picked={audience}
          onChange={setAudience}
          max={200}
          disabled={allMembers}
        />
        {audience.length > 0 && !allMembers && (
          <Button size="sm" variant="ghost" type="button" onClick={() => setAudience([])}>Limpar</Button>
        )}
        <label className="dll-admin__filter">
          <input type="checkbox" checked={allMembers} onChange={(e) => setAllMembers(e.target.checked)} />
          Todos os membros
        </label>
      </div>

      <h4 className="chat-glossary__heading">Aliados ({allies.length})</h4>
      <p className="dll-admin__muted">
        Nick do personagem de fora da guild que usa a DLL dos aliados (allyinfo 1.5.0 ou mais nova). Recebe junto com os
        membros escolhidos acima.
      </p>
      <form
        className="market-watch__form member-picker__row"
        onSubmit={(e) => { e.preventDefault(); addAllies() }}
      >
        <input
          className="chat-translator__search market-watch__field--item"
          placeholder="Nick do aliado"
          aria-label="Nick do personagem aliado"
          maxLength={200}
          value={allyDraft}
          onChange={(e) => setAllyDraft(e.target.value)}
        />
        <Button size="sm" type="submit" disabled={!allyDraft.trim()}>Adicionar</Button>
        {allies.length > 0 && (
          <Button size="sm" variant="ghost" type="button" onClick={() => setAllies([])}>Limpar</Button>
        )}
      </form>
      {allies.length > 0 && (
        <ul className="market-watch__alerts">
          {allies.map((n) => (
            <li key={n.toLowerCase()}>
              <strong>{n}</strong>{' '}
              <Button size="sm" variant="ghost" type="button" onClick={() => setAllies(allies.filter((a) => a !== n))}>
                Tirar
              </Button>
            </li>
          ))}
        </ul>
      )}

      {view.ads.length > 0 && (
        <>
          <h4 className="chat-glossary__heading">ADs guardados</h4>
          <ul className="market-watch__alerts">
            {view.ads.map((ad) => (
              <li key={ad.id}>
                <strong>{ad.name}</strong>
                {' '}<span className="dll-admin__muted">· {megabytes(ad.size)} · {ad.uploadedBy ?? '?'} · {when(ad.createdAt)}</span>
                {' '}
                <Button
                  size="sm"
                  loading={play.isPending && play.variables?.id === ad.id}
                  disabled={!canPlay}
                  title={canPlay ? undefined : 'Escolha quem vê, um aliado ou marque Todos os membros'}
                  onClick={() => play.mutate({
                    id: ad.id,
                    allMembers,
                    memberIds: allMembers ? [] : audience.map((m) => m.id),
                    characters: allies,
                  }, {
                    onSuccess: () => showToast(`"${ad.name}" tocando para ${who}.`, 'success'),
                    onError: fail,
                  })}
                >
                  Tocar agora
                </Button>
                {' '}
                <Button
                  size="sm"
                  variant="danger"
                  loading={remove.isPending && remove.variables === ad.id}
                  onClick={() => {
                    if (!window.confirm(`Apagar o AD "${ad.name}"?`)) return
                    remove.mutate(ad.id, { onError: fail })
                  }}
                >
                  Apagar
                </Button>
              </li>
            ))}
          </ul>
        </>
      )}
    </Panel>
  )
}
