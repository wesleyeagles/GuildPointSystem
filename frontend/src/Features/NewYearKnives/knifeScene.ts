// Cena 3D das facas de Ano Novo (three.js carregado sob demanda pela página).
// Faca: malhas no espaço do osso "Bip01 R Finger0" da Cora (como o jogo encaixa a arma na mão), brilhos do .EFF e
// partículas do .spt simuladas a partir dos parâmetros do script (num, live_time, pos box, start_power, gravity, quadros-chave).
import type * as THREEType from 'three'
import type { GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js'

type Three = typeof THREEType

export type Glow = { key: string; tex1: string | null; mode1: number; tex2: string | null; mode2: number; f: number[] }
type Key = { t: number; color: number[] | null; alpha: number | null; scale: number | null; zrot: number | null; yrot: number | null }
export type Particle = {
  key: string; index: number; anchors: number[][]; tex: string | null; texAlpha: boolean; atlas: number[]; corners: number[]
  num: number; boxMin: number[]; boxMax: number[]; live: number; speed: number; gravity: number[]
  scale: number; scaleMin: number; scaleMax: number; color: number[]; alpha: number; zrot: number[]
  powerMin: number[]; powerMax: number[]; alphaType: number; zFront: number; noBillboard: boolean; keys: Key[]
}
export type KnifeAsset = { id: string; glb: string; pieces: string[]; bounds: number[][]; glows: Glow[]; particles: Particle[] }
/** armorGlows: brilhos dos .EFF das armaduras da Cora, por roupa ("armor203") e peça ("U0"; "U*" = toda a parte de cima). */
/**
 * jetpacks: Cloak da Cora (normal / gold / newyear), peças no espaço do osso "Bip01 Spine1".
 * hats: New Year Hat (HELMET_045X/047X/048X/0487), no espaço do osso "Bip01 Head".
 */
export type KnifeData = { finger: number[]; knives: KnifeAsset[]; armorGlows?: Record<string, Glow[]>; jetpacks?: KnifeAsset[]; hats?: KnifeAsset[] }

export type SceneMode = 'cora' | 'knife'
/**
 * jetpack: id do jetpack nas costas da Cora ('' = sem jetpack). wings: asas abertas (voando). Parado, o jogo deixa as
 * asas fechadas: no CLOAK_*_DEFAULT.ANI os ossos "BONE Cloak Wing*" vão a escala 0; no _USE.ANI crescem até 1.
 */
/** hat: id do chapéu ("" = sem chapéu); o cabelo da Cora continua por baixo, como no jogo. */
export type SceneState = { knife: KnifeAsset; mode: SceneMode; outfit: string; clip: string; effects: boolean; jetpack: string; wings: boolean; hat: string }
export type SceneController = {
  update: (s: SceneState) => Promise<void>
  clips: string[]
  dispose: () => void
}

const BASE = '/facas-ano-novo/'
const FINGER = 'Bip01_R_Finger0'
const SPINE = 'Bip01_Spine1'
const HEAD = 'Bip01_Head'
/** Jetpack: alfa 0 recorta as asas; alfa baixo (painéis do New Year) continua sólido e vira máscara do brilho. */
const JETPACK_CUT = 0.05

/** Passo a passo do cliente (SptEmitter): cada trecho anda (alvo - atual) / duração; zrot soma o valor do trecho. */
function channel(keys: Key[], pick: (k: Key) => number[] | null, fallback: number[], age: number, accumulate = false): number[] {
  const pts: { t: number; v: number[] }[] = []
  for (const k of keys) { const v = pick(k); if (v) pts.push({ t: k.t, v }) }
  if (pts.length === 0) return fallback
  let cur = [...pts[0].v]
  let t0 = pts[0].t
  let step = cur.map(() => 0)
  for (let i = 1; i < pts.length && age > t0; i++) {
    let div = pts[i].t - t0
    if (Math.abs(div) < 0.3) div = 1
    step = pts[i].v.map((v, j) => (accumulate ? v : v - cur[j]) / div)
    const reach = Math.min(age, pts[i].t)
    cur = cur.map((c, j) => c + step[j] * (reach - t0))
    t0 = reach
  }
  if (age > t0) cur = cur.map((c, j) => c + step[j] * (age - t0))
  return cur
}

function hash(a: number, b: number) {
  let h = (a * 374761393 + b * 668265263) | 0
  h = Math.imul(h ^ (h >>> 13), 1274126177)
  return ((h ^ (h >>> 16)) >>> 0) / 4294967295
}
const lerp = (a: number, b: number, t: number) => a + (b - a) * t

export async function createKnifeScene(el: HTMLElement, data: KnifeData, onError: (e: unknown) => void): Promise<SceneController> {
  const THREE: Three = await import('three')
  const { GLTFLoader } = await import('three/examples/jsm/loaders/GLTFLoader.js')
  const { OrbitControls } = await import('three/examples/jsm/controls/OrbitControls.js')

  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, preserveDrawingBuffer: true })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
  renderer.outputColorSpace = THREE.SRGBColorSpace
  el.appendChild(renderer.domElement)
  const scene = new THREE.Scene()
  const camera = new THREE.PerspectiveCamera(32, 1, 0.05, 2000)
  scene.add(new THREE.HemisphereLight(0xffffff, 0x4a4036, 2.4))
  const sun = new THREE.DirectionalLight(0xffffff, 1.5)
  sun.position.set(-4, 8, 6)
  scene.add(sun)
  const controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.enablePan = false

  const loader = new GLTFLoader()
  const texLoader = new THREE.TextureLoader()
  const texCache = new Map<string, THREEType.Texture>()
  const tex = (url: string) => {
    let t = texCache.get(url)
    if (!t) {
      t = texLoader.load(BASE + url)
      t.colorSpace = THREE.SRGBColorSpace
      t.wrapS = t.wrapT = THREE.RepeatWrapping
      t.flipY = false // UV do cliente (DirectX): origem no canto de cima, como as texturas do .glb
      texCache.set(url, t)
    }
    return t
  }

  const cora: GLTF = await loader.loadAsync(BASE + 'cora.glb')
  const coraRoot = cora.scene
  coraRoot.traverse((o) => {
    const m = o as THREEType.Mesh
    if (!m.isMesh) return
    m.frustumCulled = false
    const mat = m.material as THREEType.MeshStandardMaterial
    if (mat.transparent) { mat.alphaTest = 0.5; mat.transparent = false }
  })
  scene.add(coraRoot)
  const finger = coraRoot.getObjectByName(FINGER)
  const spine = coraRoot.getObjectByName(SPINE)
  const head = coraRoot.getObjectByName(HEAD)
  if (!finger || !spine || !head) throw new Error('osso da mão não encontrado')
  const mixer = new THREE.AnimationMixer(coraRoot)
  let action: THREEType.AnimationAction | null = null
  const clips = cora.animations.map((a) => a.name)

  // Só a faca: o mesmo espaço do dedo, sem a personagem (matriz de amarração do dedo dentro do giro Z-up → Y-up).
  const knifeStage = new THREE.Group()
  knifeStage.rotation.x = -Math.PI / 2
  const fingerBind = new THREE.Group()
  fingerBind.matrixAutoUpdate = false
  fingerBind.matrix.fromArray(data.finger)
  knifeStage.add(fingerBind)
  scene.add(knifeStage)

  // ---- a faca atual ----
  type Emitter = { p: Particle; anchor: THREEType.Matrix4; meshes: THREEType.Mesh[]; mats: THREEType.ShaderMaterial[]; geo: THREEType.BufferGeometry }
  /** Faca na mão ou jetpack nas costas: malhas do .glb, camadas de brilho e emissores de partículas. */
  type Attachment = { id: string; obj: THREEType.Object3D; overlays: THREEType.ShaderMaterial[]; emitters: Emitter[] }
  let knife: Attachment | null = null
  let jetpack: Attachment | null = null
  let hat: Attachment | null = null
  const fxGroup = new THREE.Group()
  scene.add(fxGroup)
  const glowCache = new Map<string, GLTF>()

  const envVert = /* glsl */ `
    varying vec2 vUv; varying vec3 vN;
    void main() { vUv = uv; vN = normalize(normalMatrix * normal); gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }`
  // modo 1/5 = reflexo (mapa esférico pela normal na câmera), modo 2 = textura correndo pela UV da malha; somados à cor.
  // A camada que corre só aparece onde a textura base tem alfa baixo (máscara = 1 - alfa): o passe base ignora o alfa.
  const glowFrag = /* glsl */ `
    uniform sampler2D map; uniform sampler2D diffuse; uniform bool useMask; uniform float time; uniform int mode; uniform float speed; uniform float cut;
    varying vec2 vUv; varying vec3 vN;
    void main() {
      if (cut > 0.0 && texture2D(diffuse, vUv).a < cut) discard;
      vec2 uv = mode == 2 ? vUv + vec2(0.0, time * speed) : vN.xy * 0.5 + 0.5;
      float mask = (mode == 2 && useMask) ? 1.0 - texture2D(diffuse, vUv).a : 1.0;
      gl_FragColor = vec4(texture2D(map, uv).rgb * mask, 0.0);
    }`
  const particleVert = /* glsl */ `
    varying vec2 vUv; void main() { vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }`
  const particleFrag = /* glsl */ `
    uniform sampler2D map; uniform vec3 color; uniform float alpha; uniform bool hasMap; uniform bool hasAlpha; uniform vec4 rect;
    varying vec2 vUv;
    void main() {
      vec4 t = hasMap ? texture2D(map, rect.xy + vUv * rect.zw) : vec4(1.0);
      float a = hasAlpha ? t.a : 1.0;
      gl_FragColor = vec4(t.rgb * color * alpha * a, 0.0);
    }`

  // A mesma camada de brilho para as peças da Cora, que são malhas com esqueleto: o vértice passa pelo skinning.
  const skinnedEnvVert = /* glsl */ `
    #include <common>
    #include <skinning_pars_vertex>
    varying vec2 vUv; varying vec3 vN;
    void main() {
      vUv = uv;
      #include <beginnormal_vertex>
      #include <skinbase_vertex>
      #include <skinnormal_vertex>
      #include <begin_vertex>
      #include <skinning_vertex>
      vN = normalize(normalMatrix * objectNormal);
      gl_Position = projectionMatrix * modelViewMatrix * vec4(transformed, 1.0);
    }`
  const glowMaterial = (m: THREEType.Mesh, l: { url: string; mode: number }, speed: number, skinned: boolean, cut = 0) => {
    const base = m.material as THREEType.MeshStandardMaterial
    return new THREE.ShaderMaterial({
      uniforms: { map: { value: tex(l.url) }, diffuse: { value: base.map }, useMask: { value: !!base.map && base.userData.hasAlpha !== false }, time: { value: 0 }, mode: { value: l.mode }, speed: { value: speed || 0.1 }, cut: { value: base.map ? cut : 0 } },
      vertexShader: skinned ? skinnedEnvVert : envVert, fragmentShader: glowFrag,
      transparent: true, blending: THREE.CustomBlending, blendSrc: THREE.OneFactor, blendDst: THREE.OneFactor, depthWrite: false, depthFunc: THREE.LessEqualDepth,
      polygonOffset: true, polygonOffsetFactor: -1, polygonOffsetUnits: -1, side: THREE.DoubleSide,
    })
  }
  const glowLayers = (g: Glow) => {
    const layers: { url: string; mode: number }[] = []
    if (g.tex1 && g.mode1) layers.push({ url: g.tex1, mode: g.mode1 === 2 ? 2 : 1 })
    if (g.tex2 && g.mode2) layers.push({ url: g.tex2, mode: g.mode2 === 2 ? 2 : 1 })
    return layers
  }

  // Brilhos das armaduras: registro da peça (U0) vale para ela; "U*" vale para as peças daquela parte sem registro próprio.
  // Nessas peças o alfa da textura é máscara do brilho (como nas armas), então o passe base fica opaco.
  const armorOverlays: THREEType.ShaderMaterial[] = []
  coraRoot.traverse((o) => {
    const m = o as THREEType.SkinnedMesh
    if (!m.isSkinnedMesh || !m.name.includes('|')) return
    const [tag, piece] = m.name.split('|')
    const glows = data.armorGlows?.[tag] ?? []
    const own = glows.filter((g) => g.key === piece)
    const list = own.length ? own : glows.filter((g) => g.key === `${piece[0]}*`)
    if (!list.length) return
    const base = m.material as THREEType.MeshStandardMaterial
    base.alphaTest = 0; base.transparent = false; base.needsUpdate = true
    for (const g of list) for (const l of glowLayers(g)) {
      const mat = glowMaterial(m, l, g.f[1], true)
      armorOverlays.push(mat)
      const ov = new THREE.SkinnedMesh(m.geometry, mat)
      ov.bind(m.skeleton, m.bindMatrix)
      ov.frustumCulled = false
      m.add(ov)
    }
  })

  const removeAttachment = (at: Attachment | null) => {
    if (!at) return
    at.obj.removeFromParent()
    for (const m of at.overlays) m.dispose()
    for (const e of at.emitters) { e.geo.dispose(); e.mats.forEach((m) => m.dispose()); e.meshes.forEach((m) => m.removeFromParent()) }
  }

  // cut = 0: o alfa da textura é só máscara do brilho (armas), passe base opaco; cut > 0: alfa abaixo disso recorta (asas do jetpack)
  const buildAttachment = async (k: KnifeAsset, cut: number): Promise<Attachment> => {
    let gltf = glowCache.get(k.glb)
    if (!gltf) { gltf = await loader.loadAsync(BASE + k.glb); glowCache.set(k.glb, gltf) }
    const obj = gltf.scene.clone(true)
    const pieces: THREEType.Mesh[] = []
    obj.traverse((o) => { const m = o as THREEType.Mesh; if (m.isMesh) { m.frustumCulled = false; pieces.push(m) } })
    for (const m of pieces) {
      const mat = (m.material as THREEType.MeshStandardMaterial).clone()
      m.material = mat
      mat.transparent = false; mat.alphaTest = cut; mat.depthWrite = true; mat.needsUpdate = true
    }
    const overlays: THREEType.ShaderMaterial[] = []
    // brilhos: registro com nome de peça vale para ela; registro sem nome ("") vale para todas as peças
    for (const g of k.glows) {
      const targets = g.key === '' ? pieces : pieces.filter((m) => m.name === g.key.replace(/ /g, '_') || m.name === g.key)
      for (const m of targets) for (const l of glowLayers(g)) {
        const mat = glowMaterial(m, l, g.f[1], false, cut)
        overlays.push(mat)
        const o = new THREE.Mesh(m.geometry, mat)
        o.frustumCulled = false
        m.add(o)
      }
    }
    // partículas: uma instância por marcador com o mesmo nome (P02/P03 aparecem dos dois lados)
    const emitters: Emitter[] = []
    for (const p of k.particles) for (const a of p.anchors) {
      const geo = new THREE.BufferGeometry()
      const c = p.corners.length ? p.corners : [-0.5, -0.5, 0, 0, 1, 0.5, -0.5, 0, 1, 1, 0.5, 0.5, 0, 1, 0, -0.5, -0.5, 0, 0, 1, 0.5, 0.5, 0, 1, 0, -0.5, 0.5, 0, 0, 0]
      const n = c.length / 5
      const pos = new Float32Array(n * 3), uv = new Float32Array(n * 2)
      for (let i = 0; i < n; i++) { pos.set(c.slice(i * 5, i * 5 + 3), i * 3); uv.set(c.slice(i * 5 + 3, i * 5 + 5), i * 2) }
      geo.setAttribute('position', new THREE.BufferAttribute(pos, 3))
      geo.setAttribute('uv', new THREE.BufferAttribute(uv, 2))
      const meshes: THREEType.Mesh[] = [], mats: THREEType.ShaderMaterial[] = []
      for (let i = 0; i < p.num; i++) {
        const mat = new THREE.ShaderMaterial({
          uniforms: { map: { value: p.tex ? tex(p.tex) : null }, hasMap: { value: !!p.tex }, hasAlpha: { value: p.texAlpha }, color: { value: new THREE.Color() }, alpha: { value: 0 }, rect: { value: new THREE.Vector4(0, 0, 1, 1) } },
          vertexShader: particleVert, fragmentShader: particleFrag,
          transparent: true, depthWrite: false, depthTest: true, side: THREE.DoubleSide,
          blending: THREE.CustomBlending, blendSrc: THREE.OneFactor, blendDst: THREE.OneFactor,
        })
        const mesh = new THREE.Mesh(geo, mat)
        mesh.frustumCulled = false
        mesh.renderOrder = 10
        fxGroup.add(mesh)
        meshes.push(mesh); mats.push(mat)
      }
      emitters.push({ p, anchor: new THREE.Matrix4().fromArray(a), meshes, mats, geo })
    }
    return { id: k.id, obj, overlays, emitters }
  }

  // ---- quadro a quadro ----
  const tmp = new THREE.Vector3(), q = new THREE.Quaternion(), roll = new THREE.Quaternion(), fwd = new THREE.Vector3()
  const world = new THREE.Matrix4(), axisZ = new THREE.Vector3(0, 0, 1)
  let effectsOn = true
  const tick = (time: number) => {
    for (const m of armorOverlays) m.uniforms.time.value = time
    camera.getWorldDirection(fwd)
    if (knife) tickAttachment(knife, time, true)
    if (jetpack) tickAttachment(jetpack, time, coraRoot.visible)
    if (hat) tickAttachment(hat, time, coraRoot.visible)
  }
  const tickAttachment = (at: Attachment, time: number, active: boolean) => {
    for (const m of at.overlays) m.uniforms.time.value = time
    const owner = at.obj
    owner.updateWorldMatrix(true, false)
    const sc = new THREE.Vector3().setFromMatrixScale(owner.matrixWorld)
    const worldScale = (sc.x + sc.y + sc.z) / 3
    for (const e of at.emitters) {
      const p = e.p
      world.multiplyMatrices(owner.matrixWorld, e.anchor)
      const anchorScale = new THREE.Vector3().setFromMatrixScale(e.anchor)
      const s0 = ((anchorScale.x + anchorScale.y + anchorScale.z) / 3) * worldScale
      for (let i = 0; i < p.num; i++) {
        const mesh = e.meshes[i], mat = e.mats[i]
        if (!effectsOn || !active) { mesh.visible = false; continue }
        const clock = time * p.speed + (p.live * i) / p.num
        const age = ((clock % p.live) + p.live) % p.live
        const cycle = Math.floor(clock / p.live)
        const seed = i + cycle * 7919
        const alpha = channel(p.keys, (k) => (k.alpha == null ? null : [k.alpha]), [p.alpha], age)[0]
        const scale = channel(p.keys, (k) => (k.scale == null ? null : [k.scale]), [p.scale], age)[0]
        if (alpha <= 0.002 || scale <= 0) { mesh.visible = false; continue }
        const color = channel(p.keys, (k) => k.color, p.color, age)
        const zr = channel(p.keys, (k) => (k.zrot == null ? null : [k.zrot]), [0], age, true)[0]
        // nasce em um ponto do "pos box" e anda com start_power + gravidade, no espaço do marcador
        const v = [0, 1, 2].map((j) => lerp(p.powerMin[j], p.powerMax[j], hash(seed, 11 + j)))
        tmp.set(
          lerp(p.boxMin[0], p.boxMax[0], hash(seed, 1)) + v[0] * age + 0.5 * p.gravity[0] * age * age,
          lerp(p.boxMin[1], p.boxMax[1], hash(seed, 2)) + v[1] * age + 0.5 * p.gravity[1] * age * age,
          lerp(p.boxMin[2], p.boxMax[2], hash(seed, 3)) + v[2] * age + 0.5 * p.gravity[2] * age * age,
        ).applyMatrix4(world)
        mesh.position.copy(tmp).addScaledVector(fwd, p.zFront * s0)
        const startRoll = lerp(p.zrot[0], p.zrot[1], hash(seed, 4))
        if (p.noBillboard) {
          world.decompose(new THREE.Vector3(), q, new THREE.Vector3())
          mesh.quaternion.copy(q)
        } else {
          mesh.quaternion.copy(camera.quaternion)
        }
        roll.setFromAxisAngle(axisZ, THREE.MathUtils.degToRad(startRoll + zr))
        mesh.quaternion.multiply(roll)
        const variety = lerp(p.scaleMin, p.scaleMax, hash(seed, 7))
        const f = (p.scale > 1e-4 ? scale / p.scale : 1) * variety * s0
        mesh.scale.setScalar(f)
        ;(mat.uniforms.color.value as THREEType.Color).setRGB(color[0], color[1], color[2])
        mat.uniforms.alpha.value = alpha
        const [frames, cols, rows, spd] = p.atlas
        if (frames > 1) {
          const fr = Math.floor(spd * age) % frames
          ;(mat.uniforms.rect.value as THREEType.Vector4).set((fr % cols) / cols, 1 - (Math.floor(fr / cols) + 1) / rows, 1 / cols, 1 / rows)
        }
        mesh.visible = true
      }
    }
  }

  // ---- enquadramento ----
  const frame = (mode: SceneMode, k: KnifeAsset) => {
    let center: THREEType.Vector3, radius: number
    if (mode === 'cora') {
      mixer.update(0)
      coraRoot.updateMatrixWorld(true)
      const box = new THREE.Box3().setFromObject(coraRoot, true)
      const sph = box.getBoundingSphere(new THREE.Sphere())
      center = sph.center; radius = sph.radius * 1.05
    } else {
      knifeStage.updateMatrixWorld(true)
      const box = new THREE.Box3(new THREE.Vector3(...k.bounds[0]), new THREE.Vector3(...k.bounds[1]))
      const sph = box.getBoundingSphere(new THREE.Sphere())
      sph.applyMatrix4(fingerBind.matrixWorld)
      center = sph.center; radius = sph.radius * 0.8
    }
    const dist = radius / Math.sin(THREE.MathUtils.degToRad(camera.fov / 2))
    controls.target.copy(center)
    const dir = mode === 'cora' ? new THREE.Vector3(-0.55, 0.12, 1) : new THREE.Vector3(1, 0.3, 0.12)
    camera.position.copy(center).add(dir.normalize().multiplyScalar(dist))
    camera.near = radius / 40
    camera.far = radius * 40
    camera.updateProjectionMatrix()
    controls.update()
  }

  const resize = () => {
    const w = el.clientWidth, h = el.clientHeight
    renderer.setSize(w, h, false)
    camera.aspect = w / Math.max(1, h)
    camera.updateProjectionMatrix()
  }
  resize()
  const ro = new ResizeObserver(resize)
  ro.observe(el)
  let visible = true
  const io = new IntersectionObserver(([e]) => { visible = e.isIntersecting })
  io.observe(el)
  const clock = new THREE.Clock()
  let elapsed = 0
  renderer.setAnimationLoop(() => {
    const dt = Math.min(clock.getDelta(), 0.1)
    if (!visible) return
    elapsed += dt
    mixer.update(dt)
    controls.update()
    scene.updateMatrixWorld(true)
    tick(elapsed)
    renderer.render(scene, camera)
  })

  let last: SceneState | null = null
  // Uma atualização por vez, sempre com o estado mais recente: um clique durante o download de uma faca não pode ser
  // desfeito pela chamada anterior terminando depois.
  let pending: SceneState | null = null
  let running = false
  const run = async () => {
    if (running) return
    running = true
    while (pending) {
      const s = pending
      pending = null
      await apply(s)
    }
    running = false
  }
  const apply = async (s: SceneState) => {
    try {
      if (s.knife.id !== knife?.id) {
        const next = await buildAttachment(s.knife, 0)
        removeAttachment(knife)
        knife = next
      }
      if (s.jetpack !== (jetpack?.id ?? '')) {
        const asset = data.jetpacks?.find((j) => j.id === s.jetpack)
        const next = asset ? await buildAttachment(asset, JETPACK_CUT) : null
        removeAttachment(jetpack)
      removeAttachment(hat)
        jetpack = next
        if (jetpack) spine.add(jetpack.obj)
      }
      if (s.hat !== (hat?.id ?? '')) {
        const asset = data.hats?.find((h) => h.id === s.hat)
        const next = asset ? await buildAttachment(asset, 0) : null
        removeAttachment(hat)
        hat = next
        if (hat) head.add(hat.obj)
      }
      jetpack?.obj.traverse((o) => { if ((o as THREEType.Mesh).isMesh && /^Wing\d+$/.test(o.name)) o.visible = s.wings })
      effectsOn = s.effects
      for (const at of [knife, jetpack, hat]) if (at) for (const m of at.overlays) m.visible = s.effects
      for (const m of armorOverlays) m.visible = s.effects
      const holder = s.mode === 'cora' ? finger : fingerBind
      if (knife.obj.parent !== holder) holder.add(knife.obj)
      coraRoot.visible = s.mode === 'cora'
      coraRoot.traverse((o) => {
        const m = o as THREEType.Mesh
        if (!m.isMesh || !m.name.includes('|')) return
        const tag = m.name.split('|')[0]
        m.visible = tag === 'hair' || tag === 'face' || tag === s.outfit
      })
      if (!last || last.clip !== s.clip) {
        const c = cora.animations.find((a) => a.name === s.clip)
        if (c) {
          const next = mixer.clipAction(c)
          next.reset().setLoop(THREE.LoopRepeat, Infinity).play()
          if (action && action !== next) action.crossFadeTo(next, 0.2, false)
          action = next
        }
      }
      controls.autoRotate = s.mode === 'knife'
      controls.autoRotateSpeed = 1.5
      if (!last || last.mode !== s.mode || (s.mode === 'knife' && last.knife.id !== s.knife.id)) frame(s.mode, s.knife)
      last = s
    } catch (e) {
      onError(e)
    }
  }
  return {
    clips,
    update: (s) => {
      pending = s
      return run()
    },
    dispose: () => {
      renderer.setAnimationLoop(null)
      ro.disconnect(); io.disconnect(); controls.dispose()
      removeAttachment(knife)
      removeAttachment(jetpack)
      for (const t of texCache.values()) t.dispose()
      scene.traverse((o) => {
        const m = o as THREEType.Mesh
        if (!m.isMesh) return
        m.geometry.dispose()
        const mat = m.material as THREEType.MeshStandardMaterial
        mat.map?.dispose(); mat.dispose()
      })
      renderer.dispose()
      renderer.domElement.remove()
    },
  }
}
