import { useEffect, useRef, useState } from 'react'
import type { KnifeData, SceneController, SceneMode } from './knifeScene'

// Set 53: malhas 203 / 211 / 219 do cliente (Crusader / Lunatic / Storm), uma por classe, com os brilhos dos .EFF.
// Set Conselho (Decem's Messenger): malha 007, a mesma nas 3 classes (800207/800307/800407/800507), sem brilho.
const OUTFITS = [
  { id: 'armor203', label: 'Set 53 Melee' },
  { id: 'armor211', label: 'Set 53 Ranged' },
  { id: 'armor219', label: 'Set 53 Force' },
  { id: 'armor007', label: 'Set Conselho' },
  { id: 'armor248', label: 'Armadura 248' },
  { id: 'default', label: 'Sem armadura' },
]

// Jetpacks da Cora: CLOAK_000 (normal), CLOAK_001 (Golden Ether Wing) e CLOAK_DEF1 (New Year Booster).
const JETPACKS = [
  { id: '', label: 'Sem jetpack' },
  { id: 'normal', label: 'Jetpack normal' },
  { id: 'gold', label: 'Jetpack gold' },
  { id: 'newyear', label: 'Jetpack New Year' },
]

// New Year Hat da Cora: o modelo muda com o nível do item (8000D9 / 8000F1 / 8000F2 / 8000FF). Só o de nível 1–2 tem partículas.
const HATS = [
  { id: '', label: 'Sem chapéu' },
  { id: 'hat045X', label: 'New Year Hat nv. 1–2' },
  { id: 'hat047X', label: 'nv. 3–4' },
  { id: 'hat048X', label: 'nv. 5' },
  { id: 'hat0487', label: '6GR' },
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
  const [mode, setMode] = useState<SceneMode>('knife')
  const [outfit, setOutfit] = useState('armor203')
  const [clip, setClip] = useState('Parado')
  const [effects, setEffects] = useState(true)
  const [jetpack, setJetpack] = useState('normal')
  const [wings, setWings] = useState(false)
  const [hat, setHat] = useState('')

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
    void ctrl.current.update({ knife, mode, outfit, clip, effects, jetpack, wings, hat })
  }, [state, knifeId, mode, outfit, clip, effects, jetpack, wings, hat])

  const busy = state !== 'ready'
  return (
    <div className="knife-viewer">
      <div className="knife-viewer__stage" ref={host} role="img" aria-label="Faca em 3D">
        {state === 'loading' && <span className="knife-viewer__status">Carregando modelos…</span>}
        {state === 'error' && <span className="knife-viewer__status">Não foi possível carregar os modelos.</span>}
      </div>
      <div className="knife-viewer__bar">
        <div className="knife-viewer__group" role="group" aria-label="Visualização">
          <button type="button" className={mode === 'knife' ? 'is-active' : undefined} onClick={() => setMode('knife')} disabled={busy}>Só a faca</button>
          <button type="button" className={mode === 'cora' ? 'is-active' : undefined} onClick={() => setMode('cora')} disabled={busy}>Cora equipada</button>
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
          <div className="knife-viewer__group" role="group" aria-label="Chapéu">
            {HATS.map((h) => (
              <button key={h.id || 'none'} type="button" className={hat === h.id ? 'is-active' : undefined} onClick={() => setHat(h.id)} disabled={busy}>{h.label}</button>
            ))}
          </div>
          <div className="knife-viewer__group" role="group" aria-label="Jetpack">
            {JETPACKS.map((j) => (
              <button key={j.id || 'none'} type="button" className={jetpack === j.id ? 'is-active' : undefined} onClick={() => setJetpack(j.id)} disabled={busy}>{j.label}</button>
            ))}
          </div>
          {jetpack && (
            <div className="knife-viewer__group" role="group" aria-label="Asas do jetpack">
              <button type="button" className={!wings ? 'is-active' : undefined} onClick={() => setWings(false)} disabled={busy}>Fechado (parado)</button>
              <button type="button" className={wings ? 'is-active' : undefined} onClick={() => setWings(true)} disabled={busy}>Aberto (voando)</button>
            </div>
          )}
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
