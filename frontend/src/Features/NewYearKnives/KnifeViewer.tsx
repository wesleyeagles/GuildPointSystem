import { useEffect, useRef, useState } from 'react'
import type { KnifeData, SceneController } from './knifeScene'

/** Faca em 3D girando sozinha. O three.js e os modelos só são baixados quando esta página abre. */
export function KnifeViewer({ knifeId }: { knifeId: string }) {
  const host = useRef<HTMLDivElement>(null)
  const ctrl = useRef<SceneController | null>(null)
  const data = useRef<KnifeData | null>(null)
  const [state, setState] = useState<'loading' | 'ready' | 'error'>('loading')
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
    void ctrl.current.update({ knife, effects })
  }, [state, knifeId, effects])

  return (
    <div className="knife-viewer">
      <div className="knife-viewer__stage" ref={host} role="img" aria-label="Faca em 3D">
        {state === 'loading' && <span className="knife-viewer__status">Carregando modelos…</span>}
        {state === 'error' && <span className="knife-viewer__status">Não foi possível carregar os modelos.</span>}
      </div>
      <div className="knife-viewer__bar">
        <label className="knife-viewer__check">
          <input type="checkbox" checked={effects} onChange={(e) => setEffects(e.target.checked)} />
          Brilho e partículas
        </label>
      </div>
    </div>
  )
}
