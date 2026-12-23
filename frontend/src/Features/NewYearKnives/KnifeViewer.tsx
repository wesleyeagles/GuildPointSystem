import { useEffect, useRef, useState } from 'react'
import type { KnifeData, SceneController, SceneMode } from './knifeScene'

const OUTFITS = [
  { id: 'armor248', label: 'Armadura 1' },
  { id: 'armor203', label: 'Armadura 2' },
  { id: 'default', label: 'Sem armadura' },
]

/**
 * Faca em 3D: na mão da Cora (animações de faca do cliente) ou sozinha girando. O three.js e os modelos só são
 * baixados quando esta página abre.
 */
export function KnifeViewer({ knifeId }: { knifeId: string }) {
  const host = useRef<HTMLDivElement>(null)
  const ctrl = useRef<SceneController | null>(null)
  const data = useRef<KnifeData | null>(null)
  const [state, setState] = useState<'loading' | 'ready' | 'error'>('loading')
  const [clips, setClips] = useState<string[]>([])
  const [mode, setMode] = useState<SceneMode>('cora')
  const [outfit, setOutfit] = useState('armor248')
  const [clip, setClip] = useState('Parado')
  const [effects, setEffects] = useState(true)

  useEffect(() => {
    let cancelled = false
    const el = host.current
    if (!el) return
    void (async () => {
      try {
        const [{ createKnifeScene }, json] = await Promise.all([
          import('./knifeScene'),
          fetch('/facas-ano-novo/knives.json').then((r) => { if (!r.ok) throw new Error(String(r.status)); return r.json() as Promise<KnifeData> }),
        ])
        if (cancelled) return
        data.current = json
        const c = await createKnifeScene(el, json, () => setState('error'))
        if (cancelled) { c.dispose(); return }
        ctrl.current = c
        setClips(c.clips)
        setState('ready')
      } catch {
        if (!cancelled) setState('error')
      }
    })()
    return () => {
      cancelled = true
      ctrl.current?.dispose()
      ctrl.current = null
    }
  }, [])

  useEffect(() => {
    const knife = data.current?.knives.find((k) => k.id === knifeId)
    if (state !== 'ready' || !ctrl.current || !knife) return
    void ctrl.current.update({ knife, mode, outfit, clip, effects })
  }, [state, knifeId, mode, outfit, clip, effects])

  const busy = state !== 'ready'
  return (
    <div className="knife-viewer">
      <div className="knife-viewer__stage" ref={host} role="img" aria-label="Faca em 3D">
        {state === 'loading' && <span className="knife-viewer__status">Carregando modelos…</span>}
        {state === 'error' && <span className="knife-viewer__status">Não foi possível carregar os modelos.</span>}
      </div>
      <div className="knife-viewer__bar">
        <div className="knife-viewer__group" role="group" aria-label="Visualização">
          <button type="button" className={mode === 'cora' ? 'is-active' : undefined} onClick={() => setMode('cora')} disabled={busy}>Cora segurando</button>
          <button type="button" className={mode === 'knife' ? 'is-active' : undefined} onClick={() => setMode('knife')} disabled={busy}>Só a faca</button>
        </div>
        <label className="knife-viewer__check">
          <input type="checkbox" checked={effects} onChange={(e) => setEffects(e.target.checked)} />
          Brilho e partículas
        </label>
      </div>
      {mode === 'cora' && (
        <>
          <div className="knife-viewer__group" role="group" aria-label="Roupa da Cora">
            {OUTFITS.map((o) => (
              <button key={o.id} type="button" className={outfit === o.id ? 'is-active' : undefined} onClick={() => setOutfit(o.id)} disabled={busy}>{o.label}</button>
            ))}
          </div>
          <div className="knife-viewer__group" role="group" aria-label="Animação">
            {clips.map((c) => (
              <button key={c} type="button" className={clip === c ? 'is-active' : undefined} onClick={() => setClip(c)} disabled={busy}>{c}</button>
            ))}
          </div>
        </>
      )}
    </div>
  )
}
