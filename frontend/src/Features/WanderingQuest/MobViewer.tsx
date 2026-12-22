import { useEffect, useRef, useState } from 'react'

const CLIPS = ['Parado', 'Andando', 'Atacando', 'Morrendo'] as const
type Clip = (typeof CLIPS)[number]

type Props = {
  /** Arquivo em /quest-wandering/models (sem .glb). */
  model: string
  label: string
}

type Controller = {
  play: (clip: Clip) => void
  setSolid: (solid: boolean) => void
  dispose: () => void
}

/**
 * Modelo 3D animado de um mob, convertido do cliente da Cerberus (.msh + .ANI → .glb). A transparência vem da textura
 * do jogo: material com alfa igual na textura toda (o Wandering Silence, 20%) fica translúcido como no jogo.
 * O three.js só é baixado quando esta página abre.
 */
export function MobViewer({ model, label }: Props) {
  const host = useRef<HTMLDivElement>(null)
  const ctrl = useRef<Controller | null>(null)
  const [clip, setClip] = useState<Clip>('Parado')
  const [translucent, setTranslucent] = useState<number | null>(null)
  const [solid, setSolid] = useState(false)
  const [state, setState] = useState<'loading' | 'ready' | 'error'>('loading')

  useEffect(() => {
    let cancelled = false
    const el = host.current
    if (!el) return
    void (async () => {
      try {
        const THREE = await import('three')
        const { GLTFLoader } = await import('three/examples/jsm/loaders/GLTFLoader.js')
        const { OrbitControls } = await import('three/examples/jsm/controls/OrbitControls.js')
        if (cancelled) return

        const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true })
        renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
        renderer.outputColorSpace = THREE.SRGBColorSpace
        el.appendChild(renderer.domElement)
        const scene = new THREE.Scene()
        const camera = new THREE.PerspectiveCamera(35, 1, 0.1, 5000)
        scene.add(new THREE.HemisphereLight(0xffffff, 0x50463a, 2.2))
        const sun = new THREE.DirectionalLight(0xffffff, 1.6)
        sun.position.set(-3, 6, 5)
        scene.add(sun)
        const controls = new OrbitControls(camera, renderer.domElement)
        controls.enableDamping = true
        controls.enablePan = false
        controls.autoRotate = true
        controls.autoRotateSpeed = 1.2

        const gltf = await new GLTFLoader().loadAsync(`/quest-wandering/models/${model}.glb`)
        if (cancelled) { renderer.dispose(); return }
        const root = gltf.scene
        scene.add(root)

        // Materiais: como no jogo (padrão) ou sem a transparência.
        type Mat = InstanceType<typeof THREE.MeshStandardMaterial>
        const mats: { m: Mat; transparent: boolean; alphaTest: number; depthWrite: boolean; uniform: boolean }[] = []
        let uniformAlpha: number | null = null
        root.traverse((o) => {
          const mesh = o as InstanceType<typeof THREE.Mesh>
          if (!mesh.isMesh) return
          const m = mesh.material as Mat
          if (mats.some((x) => x.m === m)) return
          const uniform = m.userData?.uniformAlpha === true
          if (uniform) {
            // textura toda com o mesmo alfa: translúcido de verdade, sem gravar profundidade (dá para ver através)
            m.depthWrite = false
            uniformAlpha = Number(m.userData.alpha ?? 0.2)
          } else if (m.transparent) {
            // transparência só em partes (bordas, asas): corta o quase invisível e mantém a profundidade
            m.alphaTest = 0.05
            m.depthWrite = true
          }
          mats.push({ m, transparent: m.transparent, alphaTest: m.alphaTest, depthWrite: m.depthWrite, uniform })
        })
        setTranslucent(uniformAlpha)

        const box = new THREE.Box3().setFromObject(root)
        const size = box.getSize(new THREE.Vector3())
        const center = box.getCenter(new THREE.Vector3())
        const radius = Math.max(size.x, size.y, size.z) * 0.62
        controls.target.copy(center)
        camera.position.set(center.x + radius * 1.4, center.y + radius * 0.5, center.z + radius * 2.4)
        camera.near = radius / 50
        camera.far = radius * 50
        camera.updateProjectionMatrix()
        controls.update()

        const mixer = new THREE.AnimationMixer(root)
        let action: InstanceType<typeof THREE.AnimationAction> | null = null
        const play = (name: Clip) => {
          const c = gltf.animations.find((a) => a.name === name)
          if (!c) return
          const next = mixer.clipAction(c)
          next.reset()
          next.setLoop(name === 'Morrendo' ? THREE.LoopOnce : THREE.LoopRepeat, Infinity)
          next.clampWhenFinished = true
          next.play()
          if (action && action !== next) action.crossFadeTo(next, 0.2, false)
          action = next
        }
        play('Parado')

        const resize = () => {
          const w = el.clientWidth, h = el.clientHeight
          renderer.setSize(w, h, false)
          camera.aspect = w / Math.max(1, h)
          camera.updateProjectionMatrix()
        }
        resize()
        const ro = new ResizeObserver(resize)
        ro.observe(el)

        // só anima quando está na tela
        let visible = true
        const io = new IntersectionObserver(([e]) => { visible = e.isIntersecting })
        io.observe(el)
        const clock = new THREE.Clock()
        renderer.setAnimationLoop(() => {
          const dt = clock.getDelta()
          if (!visible) return
          mixer.update(dt)
          controls.update()
          renderer.render(scene, camera)
        })

        ctrl.current = {
          play,
          setSolid: (s) => {
            for (const x of mats) {
              x.m.transparent = s ? false : x.transparent
              x.m.alphaTest = s ? (x.uniform ? 0 : 0.5) : x.alphaTest
              x.m.depthWrite = s ? true : x.depthWrite
              x.m.needsUpdate = true
            }
          },
          dispose: () => {
            renderer.setAnimationLoop(null)
            ro.disconnect()
            io.disconnect()
            controls.dispose()
            root.traverse((o) => {
              const mesh = o as InstanceType<typeof THREE.Mesh>
              if (!mesh.isMesh) return
              mesh.geometry.dispose()
              const m = mesh.material as Mat
              m.map?.dispose()
              m.dispose()
            })
            renderer.dispose()
            renderer.domElement.remove()
          },
        }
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
  }, [model])

  const choose = (c: Clip) => { setClip(c); ctrl.current?.play(c) }
  const toggleSolid = () => { const s = !solid; setSolid(s); ctrl.current?.setSolid(s) }

  return (
    <div className="mob-viewer">
      <div className="mob-viewer__stage" ref={host} role="img" aria-label={`Modelo 3D de ${label}`}>
        {state === 'loading' && <span className="mob-viewer__status">Carregando modelo…</span>}
        {state === 'error' && <span className="mob-viewer__status">Não foi possível carregar o modelo.</span>}
      </div>
      <div className="mob-viewer__clips">
        {CLIPS.map((c) => (
          <button key={c} type="button" className={c === clip ? 'is-active' : undefined} onClick={() => choose(c)} disabled={state !== 'ready'}>
            {c}
          </button>
        ))}
      </div>
      {translucent !== null && (
        <label className="mob-viewer__solid">
          <input type="checkbox" checked={solid} onChange={toggleSolid} />
          Ver sem a transparência (no jogo: {Math.round(translucent * 100)}% opaco)
        </label>
      )}
    </div>
  )
}
