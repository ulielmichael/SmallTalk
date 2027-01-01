import * as THREE from 'three'
import { mergeGeometries } from 'three/addons/utils/BufferGeometryUtils.js'
import { Balloon, shared, vinyl } from './balloon'
import { Archipelago } from './islands'
import type { WorldApi } from './stage'
import { currentSky, type Sky } from './sky'
import letters from './wordmark.json'

/*
 * One canvas lies behind the whole page. HTML elements with data-slot say where things stand:
 * "title" holds the inflated wordmark, and "cast" holds the people, each one a speech balloon.
 * Before sign-in the camera is at the meadow. After it, the meadow sinks and the camera is in the sky.
 */
const FOV = 30
const DISTANCE = 12
const HALF_HEIGHT = DISTANCE * Math.tan(THREE.MathUtils.degToRad(FOV / 2)) // visible at z = 0
const { damp, clamp, randFloat, randFloatSpread } = THREE.MathUtils

const SKIES: Record<Sky, {
  top: string; middle: string; horizon: string; sun: string; power: number; fill: number
  cloud: string; shade: string; root: string; tip: string; stars: number; glow: string
}> = {
  dawn: { top: '#4a6fd6', middle: '#f09ab5', horizon: '#ffe2b0', sun: '#ffd9a8', power: 2.6, fill: 1.3, cloud: '#fff0ec', shade: '#b58fc0', root: '#2f6b3a', tip: '#a9cf5c', stars: 0, glow: '#fff3c9' },
  day: { top: '#0b45b8', middle: '#2f8bee', horizon: '#c5eaff', sun: '#fff6e0', power: 3, fill: 1.1, cloud: '#ffffff', shade: '#8fbcf0', root: '#26702c', tip: '#a6dc3f', stars: 0, glow: '#fffbe6' },
  dusk: { top: '#2c2270', middle: '#cf4f7c', horizon: '#ffb264', sun: '#ffe0c4', power: 2.7, fill: 0.9, cloud: '#ffd6cc', shade: '#a06a9c', root: '#2b5a34', tip: '#b9b848', stars: 0.35, glow: '#ffe0a0' },
  night: { top: '#050a22', middle: '#14265f', horizon: '#4059a8', sun: '#eaeeff', power: 2.3, fill: 0.8, cloud: '#7f92cc', shade: '#1d2c63', root: '#0f3330', tip: '#3f8a6a', stars: 1, glow: '#eef2ff' },
}

function skyMaterial() {
  return new THREE.ShaderMaterial({
    depthWrite: false, depthTest: false, toneMapped: false,
    uniforms: {
      top: { value: new THREE.Color() }, middle: { value: new THREE.Color() }, horizon: { value: new THREE.Color() },
      glow: { value: new THREE.Color() }, stars: { value: 0 }, lift: { value: 0 }, time: { value: 0 }, aspect: { value: 1 },
    },
    vertexShader: 'varying vec2 at; void main() { at = uv; gl_Position = vec4(position.xy, 1.0, 1.0); }',
    fragmentShader: `
      uniform vec3 top, middle, horizon, glow; uniform float stars, lift, time, aspect; varying vec2 at;
      float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
      void main() {
        float y = at.y * 0.9 + lift * 0.22;
        vec3 color = mix(horizon, middle, smoothstep(0.12, 0.55, y));
        color = mix(color, top, smoothstep(0.45, 1.05, y));
        vec2 p = vec2((at.x - 0.5) * aspect, at.y);
        vec2 center = vec2(-0.12 * aspect, 0.9 - lift * 0.1);
        float d = distance(p, center);
        color += glow * 0.22 * exp(-d * 7.0);
        color = mix(color, glow, smoothstep(0.052, 0.046, d) * (1.0 - smoothstep(0.2, 0.9, lift))); // each island has its own sun
        vec2 cell = floor(p * 46.0), inside = fract(p * 46.0) - 0.5;
        float seed = hash(cell);
        float star = step(0.93, seed) * smoothstep(0.13, 0.0, length(inside - (vec2(hash(cell + 3.0), hash(cell + 7.0)) - 0.5) * 0.7));
        color += star * stars * smoothstep(0.35, 0.8, y) * (0.65 + 0.35 * sin(time * 1.5 + seed * 400.0));
        // Now and then a shooting star.
        float turn = floor(time / 7.0), run = fract(time / 7.0) * 7.0;
        vec2 start = vec2((hash(vec2(turn, 1.0)) - 0.3) * aspect * 0.8, 0.75 + hash(vec2(turn, 2.0)) * 0.25);
        vec2 way = normalize(vec2(-1.0, -0.42));
        vec2 gone = p - start - way * run * 0.9;
        float along = dot(gone, -way), side = abs(dot(gone, vec2(way.y, -way.x)));
        color += vec3(1.0, 0.95, 0.85) * step(0.1, stars) * step(0.0, along) * smoothstep(0.22, 0.0, along) * smoothstep(0.003, 0.0, side) * smoothstep(1.0, 0.5, run);
        gl_FragColor = vec4(color, 1.0);
        #include <colorspace_fragment>
      }`,
  })
}

const ground = (x: number, z: number) => -2.15 - 0.018 * x * x + 0.22 * Math.sin(x * 0.55 + 1) * Math.cos(z * 0.4) + (z < 0 ? z * 0.02 : -z * 0.05)

function meadow(small: boolean, time: { value: number }) {
  const group = new THREE.Group()
  const soilShape = new THREE.PlaneGeometry(44, 22, 88, 44).rotateX(-Math.PI / 2).translate(0, 0, -6)
  const soilAt = soilShape.attributes.position as THREE.BufferAttribute
  for (let i = 0; i < soilAt.count; i++) soilAt.setY(i, ground(soilAt.getX(i), soilAt.getZ(i)))
  soilShape.computeVertexNormals()
  const soil = new THREE.MeshStandardMaterial({ roughness: 1 })
  group.add(new THREE.Mesh(soilShape, soil))

  const blade = new THREE.PlaneGeometry(0.06, 1, 1, 3).translate(0, 0.5, 0)
  const at = blade.attributes.position as THREE.BufferAttribute
  const shade = new Float32Array(at.count)
  for (let i = 0; i < at.count; i++) {
    shade[i] = at.getY(i)
    at.setX(i, at.getX(i) * (1 - at.getY(i) * 0.92))
  }
  blade.setAttribute('height', new THREE.BufferAttribute(shade, 1))
  // Blades are lit as if they were the hill itself, which looks soft instead of noisy.
  blade.setAttribute('normal', new THREE.BufferAttribute(new Float32Array(at.count * 3).map((_, i) => (i % 3 === 1 ? 1 : 0)), 3))
  const root = { value: new THREE.Color() }
  const tip = { value: new THREE.Color() }
  const grass = new THREE.MeshStandardMaterial({ roughness: 0.8, side: THREE.DoubleSide })
  grass.onBeforeCompile = (shader) => {
    Object.assign(shader.uniforms, { time, root, tip })
    shader.vertexShader = shader.vertexShader
      .replace('#include <common>', '#include <common>\nattribute float height; uniform float time; varying float up;')
      .replace('#include <begin_vertex>', `#include <begin_vertex>
        up = height;
        vec4 base = instanceMatrix * vec4(0.0, 0.0, 0.0, 1.0);
        float wind = sin(time * 1.3 + base.x * 0.9 + base.z * 0.6) + 0.45 * sin(time * 3.1 + base.x * 2.7);
        transformed.z += height * height * 0.25; transformed.x += wind * height * height * 0.16;`)
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', '#include <common>\nuniform vec3 root, tip; varying float up;')
      .replace('#include <color_fragment>', '#include <color_fragment>\ndiffuseColor.rgb = mix(root, tip, up * up * 0.85 + 0.05);')
      .replace('#include <normal_fragment_begin>', '#include <normal_fragment_begin>\nnormal = normalize(vNormal);')
  }
  const place = new THREE.Object3D()
  const scatter = (mesh: THREE.InstancedMesh, put: (i: number, x: number, z: number) => void) => {
    for (let i = 0; i < mesh.count; i++) {
      const z = 3.4 - 13 * Math.random() ** 1.35
      put(i, randFloatSpread(2 * (4.2 + (4 - z) * 0.75)), z)
      place.updateMatrix()
      mesh.setMatrixAt(i, place.matrix)
    }
    mesh.frustumCulled = false
    group.add(mesh)
  }
  scatter(new THREE.InstancedMesh(blade, grass, small ? 6000 : 16000), (_, x, z) => {
    place.position.set(x, ground(x, z) - 0.03, z)
    place.rotation.set(0, randFloatSpread(2.4), 0)
    place.scale.set(randFloat(0.8, 1.5), randFloat(0.22, 0.62), 1)
  })

  const petal = (angle: number) => new THREE.SphereGeometry(0.05, 6, 4).scale(1, 0.35, 0.62).translate(0.06, 0, 0).rotateY(angle)
  const petals = mergeGeometries([0, 1, 2, 3, 4, 5].map((i) => petal((i * Math.PI) / 3)))
  const petalSkin = new THREE.MeshStandardMaterial({ roughness: 0.55 })
  const heart = new THREE.MeshStandardMaterial({ color: '#ffc52e', roughness: 0.6 })
  const count = small ? 110 : 260
  const flowers = new THREE.InstancedMesh(petals, petalSkin, count)
  const hearts = new THREE.InstancedMesh(new THREE.SphereGeometry(0.035, 8, 6), heart, count)
  const colors = ['#ffffff', '#ffffff', '#ff6a3d', '#ff8fc4', '#c49bff', '#ffd23e'].map((color) => new THREE.Color(color))
  scatter(flowers, (i, x, z) => {
    place.position.set(x, ground(x, z) + randFloat(0.3, 0.52), z)
    place.rotation.set(randFloat(0.3, 1), randFloatSpread(1.2), 0, 'YXZ')
    place.scale.setScalar(randFloat(0.9, 1.9))
    flowers.setColorAt(i, colors[i % colors.length])
    place.updateMatrix()
    hearts.setMatrixAt(i, place.matrix)
  })
  hearts.frustumCulled = false
  group.add(hearts)
  return { group, paint(sky: typeof SKIES.day) { root.value.set(sky.root); tip.value.set(sky.tip); soil.color.set(sky.root) } }
}

/** Clouds are heaps of soft balls, all in one draw call. Each has its own depth and speed. */
function clouds(small: boolean) {
  const heaps = Array.from({ length: small ? 6 : 10 }, (_, i) => ({
    x: randFloatSpread(22), y: -3.4 + (i % 7) * 1.5 + randFloatSpread(0.5), z: -3 - (i % 4) * 2.4, drift: randFloat(0.06, 0.16), size: randFloat(0.55, 1.15),
    low: false,
    balls: Array.from({ length: 9 }, (_, n) => ({ x: (n - 4) * 0.42 + randFloatSpread(0.2), y: randFloat(0, 0.42) * (1 - Math.abs(n - 4) / 5), z: randFloatSpread(0.7), r: 0.62 * (1 - Math.abs(n - 4) / 6.5) + randFloatSpread(0.14) })),
  }))
  // Far below the islands lies a sea of clouds.
  for (let i = 0; i < (small ? 5 : 12); i++) heaps.push({ ...heaps[i % heaps.length], low: true, x: -13 + i * (small ? 5 : 2.3), y: -4.5 + (i % 3) * 0.28, z: -2.5 - (i % 3) * 1.6, drift: 0.05 + (i % 3) * 0.03, size: 1.5 + (i % 4) * 0.2 })
  const skin = new THREE.MeshStandardMaterial({ roughness: 1 })
  const mesh = new THREE.InstancedMesh(new THREE.IcosahedronGeometry(1, small ? 3 : 4), skin, heaps.length * 9)
  mesh.frustumCulled = false
  const place = new THREE.Object3D()
  return {
    mesh, skin,
    update(time: number, altitude: number, width: number, rush: number) {
      let index = 0
      const span = Math.max(width * 2.4, 12)
      for (const heap of heaps) {
        const x = THREE.MathUtils.euclideanModulo(heap.x + time * heap.drift + rush * (1 + heap.z * 0.08) + span / 2, span) - span / 2
        // Flying up, clouds pass downwards and come back from above.
        const y = heap.low ? heap.y - (1 - altitude) * 5 : THREE.MathUtils.euclideanModulo(heap.y + 1.5 - altitude * (1.1 + heap.z * 0.05) * 9 + 5, 11) - 5
        for (const ball of heap.balls) {
          place.position.set(x + ball.x * heap.size, y + ball.y * heap.size, heap.z + ball.z * heap.size)
          place.scale.set(ball.r * heap.size, ball.r * heap.size * 0.86, ball.r * heap.size)
          place.updateMatrix()
          mesh.setMatrixAt(index++, place.matrix)
        }
      }
      mesh.instanceMatrix.needsUpdate = true
    },
  }
}

/** The word SmallTalk in inflated letters. Each letter can be poked. */
function wordmark() {
  const group = new THREE.Group()
  const word = 'SmallTalk'
  const colors = ['#ffc928', '#ff7a3d', '#ff9fcd', '#ffffff', '#ffffff', '#ffc928', '#8fe08a', '#c9a7f5', '#ff7a3d']
  const shapes = letters as unknown as Record<string, { advance: number; path: [string, ...number[]][] }>
  const parts: { mesh: THREE.Mesh; x: number; lift: number; speed: number; phase: number }[] = []
  let x = 0
  const made = new Map<string, THREE.ExtrudeGeometry>()
  for (const [i, letter] of [...word].entries()) {
    const { advance, path } = shapes[letter]
    if (!made.has(letter)) {
      const outline = new THREE.ShapePath()
      for (const [kind, ...n] of path) {
        if (kind === 'M') outline.moveTo(n[0], n[1])
        else if (kind === 'L') outline.lineTo(n[0], n[1])
        else outline.quadraticCurveTo(n[0], n[1], n[2], n[3])
      }
      const shape = new THREE.ExtrudeGeometry(outline.toShapes(), { depth: 0.06, curveSegments: 6, bevelEnabled: true, bevelThickness: 0.1, bevelSize: 0.042, bevelOffset: -0.006, bevelSegments: 6 })
      made.set(letter, shape.translate(-advance / 2, -0.35, -0.03))
    }
    const mesh = new THREE.Mesh(made.get(letter), vinyl(colors[i]))
    const gap = 0.045
    parts.push({ mesh, x: x + advance / 2, lift: 0, speed: 0, phase: i * 0.55 })
    mesh.userData.letter = i
    group.add(mesh)
    x += advance + gap
  }
  const width = x
  return {
    group, width,
    poke(index: number) { for (const [i, part] of parts.entries()) part.speed += 4.5 / (1 + Math.abs(i - index) ** 2 * 1.5) },
    update(dt: number, time: number, look: THREE.Vector2) {
      for (const part of parts) {
        part.speed += (-90 * part.lift - 6 * part.speed) * dt
        part.lift = clamp(part.lift + part.speed * dt, -0.5, 0.5)
        part.mesh.position.set(part.x - width / 2, part.lift * 0.6 + Math.sin(time * 1.1 + part.phase) * 0.025, part.lift * 0.5)
        part.mesh.rotation.set(-look.y * 0.16 - part.lift * 0.8, look.x * 0.3 + Math.sin(time * 0.8 + part.phase) * 0.06, Math.sin(time * 0.9 + part.phase) * 0.03)
      }
    },
  }
}

/** A few birds far away. Their wings beat in the shader. */
function birds(time: { value: number }) {
  const shape = new THREE.BufferGeometry()
  shape.setAttribute('position', new THREE.Float32BufferAttribute([0, 0, 0.05, 0, 0, -0.05, 0.24, 0, -0.03, 0, 0, -0.05, 0, 0, 0.05, -0.24, 0, -0.03], 3))
  const skin = new THREE.MeshBasicMaterial({ side: THREE.DoubleSide, transparent: true, opacity: 0.6 })
  skin.onBeforeCompile = (shader) => {
    shader.uniforms.time = time
    shader.vertexShader = shader.vertexShader.replace('#include <common>', '#include <common>\nuniform float time;').replace('#include <project_vertex>', `
      float id = float(gl_InstanceID);
      transformed.y += abs(transformed.x) * sin(time * 7.0 + id * 1.9) * 0.8;
      float go = mod(time * 0.55 + 3.0, 30.0) - 15.0;
      transformed += vec3(go - abs(id - 3.0) * 0.36, 2.0 + (id - 3.0) * 0.16 + sin(time * 0.6 + id) * 0.1, -5.0);
      #include <project_vertex>`)
  }
  const mesh = new THREE.InstancedMesh(shape, skin, 7)
  const place = new THREE.Matrix4()
  for (let i = 0; i < 7; i++) mesh.setMatrixAt(i, place)
  mesh.frustumCulled = false
  return { mesh, skin }
}

function paperPlane() {
  const shape = new THREE.BufferGeometry()
  const nose = [0, 0, 0.6], left = [-0.42, 0.1, -0.45], right = [0.42, 0.1, -0.45], keel = [0, -0.2, -0.4], a = [-0.07, 0.08, -0.45], b = [0.07, 0.08, -0.45]
  shape.setAttribute('position', new THREE.Float32BufferAttribute([nose, left, a, nose, b, right, nose, a, keel, nose, keel, b].flat(), 3))
  shape.computeVertexNormals()
  return {
    shape, dot: new THREE.SphereGeometry(1, 10, 8),
    skin: new THREE.MeshStandardMaterial({ color: '#ffd23e', emissive: '#ffb400', emissiveIntensity: 0.35, roughness: 0.6, side: THREE.DoubleSide }),
    trail: new THREE.MeshBasicMaterial({ color: '#fff3c4', transparent: true, opacity: 0.75, depthWrite: false }),
  }
}

export function createWorld(canvas: HTMLCanvasElement): WorldApi {
  const small = Math.min(innerWidth, innerHeight) < 600
  const calm = matchMedia('(prefers-reduced-motion: reduce)')
  const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: 'high-performance' })
  renderer.toneMapping = THREE.NeutralToneMapping
  renderer.shadowMap.enabled = !small
  renderer.shadowMap.type = THREE.PCFShadowMap
  let ratio = Math.min(devicePixelRatio, small ? 1.5 : 2)
  const scene = new THREE.Scene()
  const camera = new THREE.PerspectiveCamera(FOV, 1, 0.1, 60)
  const clock = { value: 0 }

  const sky = skyMaterial()
  const backdrop = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), sky)
  backdrop.frustumCulled = false
  backdrop.renderOrder = -1
  const sun = new THREE.DirectionalLight()
  sun.position.set(-3, 6, 6)
  // Only the big island has shadows, so the shadow picture is small and sharp.
  sun.castShadow = !small
  sun.shadow.mapSize.set(1536, 1536)
  Object.assign(sun.shadow.camera, { left: -2.9, right: 2.9, top: 3.4, bottom: -2.4, near: 1, far: 20 })
  sun.shadow.normalBias = 0.03
  sun.shadow.radius = 4
  const fill = new THREE.HemisphereLight()
  const isles = new Archipelago(scene)
  const flock = birds(clock)
  const field = meadow(small, clock)
  const heaps = clouds(small)
  const title = wordmark()
  const fog = new THREE.Fog('#ffffff', 13, 30)
  scene.fog = fog
  scene.add(backdrop, sun, fill, field.group, heaps.mesh, title.group, sun.target, flock.mesh)

  // What the vinyl reflects: the sky's own colours and two large soft lights.
  const pmrem = new THREE.PMREMGenerator(renderer)
  let reflections: THREE.WebGLRenderTarget | null = null
  const paint = () => {
    const look = SKIES[currentSky()]
    sky.uniforms.top.value.set(look.top)
    sky.uniforms.middle.value.set(look.middle)
    sky.uniforms.horizon.value.set(look.horizon)
    sky.uniforms.glow.value.set(look.glow)
    sky.uniforms.stars.value = look.stars
    sun.color.set(look.sun); sun.intensity = look.power
    fill.color.set(look.cloud); fill.groundColor.set(look.shade); fill.intensity = look.fill
    heaps.skin.color.set(look.cloud)
    heaps.skin.envMapIntensity = 0.5
    fog.color.set(look.horizon)
    field.paint(look)
    isles.paint(look.stars)
    flock.skin.color.set(look.stars === 1 ? '#a9b8ea' : '#2a2350')
    const room = new THREE.Scene()
    const ball = new THREE.SphereGeometry(10, 32, 16)
    const tint = new Float32Array(ball.attributes.position.count * 3)
    for (let i = 0; i < tint.length / 3; i++) {
      const y = ball.attributes.position.getY(i) / 10
      const color = (y < -0.1 ? new THREE.Color(look.root).lerp(new THREE.Color(look.horizon), 0.55) : new THREE.Color(look.horizon)).lerp(new THREE.Color(look.middle), clamp(y * 1.6, 0, 1))
        .lerp(new THREE.Color('#ffffff'), look.stars === 1 ? 0.35 : 0.45) // people keep their own colour
      color.toArray(tint, i * 3)
    }
    ball.setAttribute('color', new THREE.BufferAttribute(tint, 3))
    const walls = new THREE.MeshBasicMaterial({ vertexColors: true, side: THREE.BackSide })
    const lamp = new THREE.MeshBasicMaterial({ color: new THREE.Color(look.sun).multiplyScalar(look.stars === 1 ? 5 : 9), side: THREE.DoubleSide })
    const panel = new THREE.PlaneGeometry(4, 2.4)
    room.add(new THREE.Mesh(ball, walls))
    for (const spot of [[-5, 6, 4], [6, 3, 5]]) {
      const soft = new THREE.Mesh(panel, lamp)
      soft.position.set(spot[0], spot[1], spot[2])
      soft.lookAt(0, 0, 0)
      room.add(soft)
    }
    reflections?.dispose()
    reflections = pmrem.fromScene(room, 0.03)
    scene.environment = reflections.texture
    scene.environmentIntensity = look.stars === 1 ? 0.75 : 0.6
    ;[ball, walls, lamp, panel].forEach((used) => used.dispose())
  }
  paint()

  const resize = () => {
    renderer.setPixelRatio(ratio)
    renderer.setSize(innerWidth, innerHeight, false)
    camera.aspect = innerWidth / innerHeight
    camera.updateProjectionMatrix()
    sky.uniforms.aspect.value = camera.aspect
    isles.pixels = renderer.domElement.height / (2 * Math.tan(THREE.MathUtils.degToRad(FOV / 2)))
    wake()
  }

  // Where an HTML element is, in the scene.
  const unit = () => (2 * HALF_HEIGHT) / innerHeight
  const placeOf = (x: number, y: number) => new THREE.Vector3((x - innerWidth / 2) * unit(), (innerHeight / 2 - y) * unit(), 0)
  const slot = (name: string) => {
    const box = document.querySelector(`[data-slot="${name}"]`)?.getBoundingClientRect()
    return box && box.width > 0 ? { at: placeOf(box.x + box.width / 2, box.y + box.height / 2), width: box.width * unit(), height: box.height * unit() } : null
  }

  const cast = new Map<string, Balloon>()
  let order: string[] = []
  let gate = true
  let altitude = 0
  let rush = 0
  const pointer = new THREE.Vector2()
  const eyeTarget = new THREE.Vector3()
  const lean = new THREE.Vector2()

  type Effect = (dt: number) => boolean // true while it is running
  const effects: Effect[] = []

  const burst = (emoji: string) => {
    if (calm.matches) return
    const from = isles.main ? { at: isles.main.group.position.clone().add(new THREE.Vector3(0, isles.main.size * 0.7, 0)) } : slot('cast')
    if (!from) return
    const paper = document.createElement('canvas')
    paper.width = paper.height = 128
    const pen = paper.getContext('2d')!
    pen.font = '96px sans-serif'; pen.textAlign = 'center'; pen.textBaseline = 'middle'
    pen.fillText(emoji, 64, 70)
    const picture = new THREE.CanvasTexture(paper)
    picture.colorSpace = THREE.SRGBColorSpace
    const skin = new THREE.SpriteMaterial({ map: picture, transparent: true, depthWrite: false, toneMapped: false, fog: false })
    const pieces = Array.from({ length: 12 }, () => {
      const sprite = new THREE.Sprite(skin)
      sprite.position.copy(from.at).add(new THREE.Vector3(randFloatSpread(0.6), 0.2, 0.9))
      sprite.scale.setScalar(randFloat(0.2, 0.42))
      scene.add(sprite)
      return { sprite, v: new THREE.Vector3(randFloatSpread(3.4), randFloat(2, 4.6), randFloat(0, 1.5)) }
    })
    let age = 0
    effects.push((dt) => {
      age += dt
      for (const { sprite, v } of pieces) { v.y -= 5.5 * dt; sprite.position.addScaledVector(v, dt) }
      skin.opacity = clamp(3.6 - age * 2, 0, 1)
      if (age < 1.8) return true
      pieces.forEach(({ sprite }) => scene.remove(sprite)); skin.dispose(); picture.dispose()
      return false
    })
  }

  /** A sent message leaves as a paper plane. It circles the island and lands, and a flower grows there. */
  const plane = paperPlane()
  const send = () => {
    const box = document.querySelector('.writing')?.getBoundingClientRect()
    const isle = isles.main
    if (!isle) return
    if (!box || calm.matches) { isle.hop(0.6); return }
    const from = placeOf(box.x + box.width / 2, box.y).setZ(1.5)
    const size = isle.size
    const round = (angle: number, far: number, high: number) => isle.group.position.clone().add(new THREE.Vector3(Math.cos(angle) * far, high, Math.sin(angle) * far).multiplyScalar(size))
    const end = isle.nextFlower()
    const path = new THREE.CatmullRomCurve3([from, round(2.6, 1.5, 0.9), round(1.2, 1.5, 1.2), round(-0.4, 1.35, 1.35), round(-1.9, 1.3, 1.1), round(-3.3, 1, 0.75), end.clone().add(new THREE.Vector3(0, 0.35 * size, 0)), end])
    const flyer = new THREE.Mesh(plane.shape, plane.skin)
    const trail = Array.from({ length: 16 }, () => new THREE.Mesh(plane.dot, plane.trail))
    scene.add(flyer, ...trail)
    let age = 0
    const ahead = new THREE.Vector3()
    effects.push((dt) => {
      age += dt / 1.7
      const at = Math.min(age, 1)
      path.getPointAt(at, flyer.position)
      path.getPointAt(Math.min(at + 0.02, 1), ahead)
      if (at < 0.97) flyer.lookAt(ahead)
      flyer.rotateZ(Math.sin(at * 9) * 0.5)
      flyer.scale.setScalar(0.42 * size * Math.min(1, age * 8) * (1 - 0.5 * at))
      trail.forEach((dot, i) => {
        const back = at - (i + 1) * 0.016
        dot.visible = back > 0
        if (back > 0) path.getPointAt(back, dot.position)
        dot.scale.setScalar(0.035 * size * (1 - i / 16))
      })
      if (age < 1) return true
      scene.remove(flyer, ...trail)
      isle.hop(0.8)
      return false
    })
  }

  const ray = new THREE.Raycaster()
  let grip: { x: number; moved: number } | null = null
  const turn = (event: PointerEvent) => {
    if (!grip || !isles.main) return
    const by = event.clientX - grip.x
    grip.x = event.clientX; grip.moved += Math.abs(by)
    isles.main.turn(by * 0.009)
    wake()
  }
  const release = () => { grip = null }
  const poke = (event: PointerEvent) => {
    if ((event.target as Element).closest?.('button, a, input, textarea, form, dialog, aside, .talk')) return
    ray.setFromCamera(new THREE.Vector2((event.clientX / innerWidth) * 2 - 1, 1 - (event.clientY / innerHeight) * 2), camera)
    const hit = ray.intersectObjects([...[...cast.values()].map((one) => one.group), title.group, ...isles.targets()], true)[0]?.object
    if ((event.target as Element).closest?.('.stand')) grip = { x: event.clientX, moved: 0 }
    if (hit?.userData.island) isles.main?.hop(0.7)
    else if (hit?.userData.balloon) (hit.userData.balloon as Balloon).poke()
    else if (hit?.userData.letter !== undefined) title.poke(hit.userData.letter)
    wake()
  }
  const move = (event: PointerEvent) => {
    pointer.set((event.clientX / innerWidth) * 2 - 1, 1 - (event.clientY / innerHeight) * 2)
    wake()
  }

  let frame = 0
  let last = performance.now()
  let busyUntil = 0
  let skipped = false
  let slow = 0
  function wake() { busyUntil = performance.now() + 1500 }

  const draw = (dt: number) => {
    const still = calm.matches
    if (!still) clock.value += dt
    const time = clock.value
    altitude = still ? (gate ? 0 : 1) : damp(altitude, gate ? 0 : 1, 2.2, dt)
    lean.set(damp(lean.x, still ? 0 : pointer.x, 3, dt), damp(lean.y, still ? 0 : pointer.y, 3, dt))
    eyeTarget.set(pointer.x * HALF_HEIGHT * camera.aspect, pointer.y * HALF_HEIGHT, 3)
    camera.position.set(lean.x * 0.22, lean.y * 0.12, DISTANCE)
    camera.lookAt(0, 0, 0)
    sky.uniforms.time.value = time
    sky.uniforms.lift.value = altitude

    // Moving to another island, the whole sky rushes by and the camera tilts.
    isles.update(dt, time, { still, gate, slot, eye: eyeTarget, height: innerHeight, unit: unit() })
    const speed = still ? 0 : isles.speed
    rush += speed * dt * 1.6
    camera.rotateZ(speed * 0.012)
    camera.position.z += Math.abs(speed) * 0.05
    if (isles.main) {
      sun.target.position.copy(isles.main.group.position)
      sun.position.copy(isles.main.group.position).add(new THREE.Vector3(-4, 6, 6))
    }
    flock.mesh.visible = altitude > 0.5
    field.group.visible = altitude < 0.98
    field.group.position.y = -altitude * 7
    heaps.update(time, altitude, HALF_HEIGHT * camera.aspect, rush)

    const head = slot('title')
    title.group.visible = gate ? !!head : altitude < 0.9
    if (head) {
      title.group.scale.setScalar(head.width / title.width)
      title.group.position.set(head.at.x, head.at.y, 0)
    } else title.group.position.y += dt * 9
    if (title.group.visible) title.update(dt, time, lean)

    const stage = slot('cast')
    if (stage) {
      const across = order.length > 1 && stage.width > stage.height * 1.15 ? order.length : Math.min(order.length, 2)
      const down = Math.ceil(order.length / Math.max(across, 1))
      const size = Math.min(stage.width / (across * 2.5), stage.height / (down * 2.7))
      order.forEach((id, i) => {
        const row = Math.floor(i / across)
        const inRow = Math.min(across, order.length - row * across)
        const target = new THREE.Vector3(
          stage.at.x + ((i % across) - (inRow - 1) / 2) * size * 2.35,
          stage.at.y + ((down - 1) / 2 - row) * size * 2.5 + (order.length > 1 ? (i % 2 ? 0.16 : -0.1) * size : 0), (i % 2) * -0.3)
        cast.get(id)!.update(dt, time, target, size * (i % 2 ? 0.86 : 1), eyeTarget, still)
      })
    }
    for (const [id, one] of cast) {
      if (!one.leaving && stage) continue
      one.update(dt, time, one.group.position.clone(), 0, eyeTarget, still)
      if (one.leaving && one.size < 0.02) { scene.remove(one.group); one.dispose(); cast.delete(id) }
    }
    for (let i = effects.length - 1; i >= 0; i--) if (!effects[i](dt)) effects.splice(i, 1)
    renderer.render(scene, camera)
  }

  const tick = (now: number) => {
    frame = requestAnimationFrame(tick)
    const busy = now < busyUntil || effects.length > 0 || isles.busy || Math.abs(altitude - (gate ? 0 : 1)) > 0.02
    // Nothing urgent: half of the frames are enough, and the battery lasts longer.
    if (!busy && !skipped) { skipped = true; return }
    skipped = false
    if (calm.matches && !busy) return
    const passed = now - last
    last = now
    draw(Math.min(passed / 1000, 0.05))
    if (!busy || passed > 500) return
    // A slow device gets fewer pixels before it gets a slow page.
    slow = passed > 26 ? slow + 1 : Math.max(0, slow - 1)
    if (slow > 40 && sun.castShadow) { sun.castShadow = false; slow = 0 }
    if (slow > 40 && ratio > 0.75) { ratio = Math.max(0.75, ratio * 0.75); slow = 0; resize() }
  }

  const repaint = () => { paint(); wake() }
  addEventListener('resize', resize)
  addEventListener('pointermove', move, { passive: true })
  addEventListener('pointerdown', poke)
  addEventListener('pointermove', turn, { passive: true })
  addEventListener('pointerup', release)
  addEventListener('pointercancel', release)
  addEventListener('smalltalk:sky', repaint)
  resize()
  draw(0.016)
  frame = requestAnimationFrame(tick)

  return {
    setGate(value) { gate = value; wake() },
    setCast(actors) {
      order = actors.map((actor) => actor.id)
      for (const [id, one] of cast) one.leaving = !order.includes(id)
      for (const actor of actors) {
        const known = cast.get(actor.id)
        if (known) {
          if (known.actor.state === 'asleep' && actor.state !== 'asleep') known.poke(0.8)
          known.actor = actor
        } else {
          const one = new Balloon(actor)
          const at = slot('cast')?.at
          if (at) one.group.position.copy(at)
          cast.set(actor.id, one)
          scene.add(one.group)
        }
      }
      wake()
    },
    setIslands(list, open) { isles.set(list, open); wake() },
    hop(chat, person) { isles.hop(chat, person); wake() },
    send() { send(); wake() },
    burst(emoji) { burst(emoji); isles.main?.hop(0.5); wake() },
    dispose() {
      cancelAnimationFrame(frame)
      removeEventListener('resize', resize)
      removeEventListener('pointermove', move)
      removeEventListener('pointerdown', poke)
      removeEventListener('pointermove', turn)
      removeEventListener('pointerup', release)
      removeEventListener('pointercancel', release)
      removeEventListener('smalltalk:sky', repaint)
      scene.traverse((item) => {
        if (item instanceof THREE.Mesh && item.geometry !== shared.balloon) item.geometry.dispose()
      })
      reflections?.dispose()
      pmrem.dispose()
      renderer.dispose()
    },
  }
}
