import * as THREE from 'three'
import { mergeGeometries } from 'three/addons/utils/BufferGeometryUtils.js'
import { Balloon } from './balloon'
import type { IslandInfo, Weather } from './stage'

/*
 * Every chat is a floating island. Its id decides the land, the trees and the house, so a chat always
 * has the same island, and the weather says what is happening in the chat.
 * All that stands on one island is a single mesh, so a screen full of islands stays fast.
 */
const { damp, clamp } = THREE.MathUtils
type Random = () => number
type Land = { grass: string; tip: string; edge: string; soil: string[]; leaf: string[]; flowers: string[]; drift: string; tree: (build: Builder, at: THREE.Vector3, size: number, random: Random) => void; home: 'cottage' | 'cabin' | 'tent' | 'hut' }

function randomOf(text: string): Random {
  let seed = [...text].reduce((sum, letter) => Math.imul(sum ^ letter.charCodeAt(0), 16777619) >>> 0, 2166136261)
  return () => {
    seed = (seed + 0x6d2b79f5) >>> 0
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

/** Collects coloured shapes into one geometry. "sway" moves in the wind, "glow" shines in the dark. */
class Builder {
  private readonly parts: THREE.BufferGeometry[] = []
  private readonly place = new THREE.Object3D()
  add(shape: THREE.BufferGeometry, color: string, at: [number, number, number], { size = [1, 1, 1], turn = [0, 0, 0], sway = 0, glow = 0, top = color }: {
    size?: [number, number, number]; turn?: [number, number, number]; sway?: number; glow?: number; top?: string } = {}) {
    const part = shape.index ? shape.toNonIndexed() : shape.clone()
    shape.dispose()
    for (const name of Object.keys(part.attributes)) if (name !== 'position' && name !== 'normal') part.deleteAttribute(name)
    part.computeBoundingBox()
    const { min, max } = part.boundingBox!
    const points = part.attributes.position
    const low = new THREE.Color(color), high = new THREE.Color(top), mixed = new THREE.Color()
    const colors = new Float32Array(points.count * 3), moves = new Float32Array(points.count), lights = new Float32Array(points.count).fill(glow)
    for (let i = 0; i < points.count; i++) {
      const up = (points.getY(i) - min.y) / (max.y - min.y || 1)
      mixed.copy(low).lerp(high, up).toArray(colors, i * 3)
      moves[i] = sway
    }
    part.setAttribute('color', new THREE.BufferAttribute(colors, 3))
    this.place.position.set(...at); this.place.rotation.set(...turn); this.place.scale.set(...size)
    this.place.updateMatrix()
    part.applyMatrix4(this.place.matrix)
    if (sway) for (let i = 0; i < points.count; i++) moves[i] = sway * Math.max(0, points.getY(i) - 0.2)
    part.setAttribute('sway', new THREE.BufferAttribute(moves, 1))
    part.setAttribute('glow', new THREE.BufferAttribute(lights, 1))
    this.parts.push(part)
  }
  raw(positions: number[], normals: number[], colors: number[], sways: number[]) {
    const part = new THREE.BufferGeometry()
    part.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3))
    part.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3))
    part.setAttribute('color', new THREE.Float32BufferAttribute(colors, 3))
    part.setAttribute('sway', new THREE.Float32BufferAttribute(sways, 1))
    part.setAttribute('glow', new THREE.Float32BufferAttribute(new Array(sways.length).fill(0), 1))
    this.parts.push(part)
  }
  done() { const all = mergeGeometries(this.parts); this.parts.forEach((part) => part.dispose()); return all }
}

const ball = (detail = 2) => new THREE.IcosahedronGeometry(1, detail)
const pole = (top: number, bottom: number, height: number, sides = 8) => new THREE.CylinderGeometry(top, bottom, height, sides).translate(0, height / 2, 0)
const pick = <T,>(random: Random, list: T[]) => list[Math.floor(random() * list.length)]

const leafy = (build: Builder, at: THREE.Vector3, size: number, random: Random, colors: string[], light: string) => {
  const { x, y, z } = at
  build.add(pole(0.035, 0.06, 0.5), '#7a4a35', [x, y - 0.03, z], { size: [size, size, size], turn: [0, 0, (random() - 0.5) * 0.2] })
  const color = pick(random, colors)
  for (const [dx, dy, dz, r] of [[0, 0.62, 0, 0.27], [-0.17, 0.5, 0.06, 0.19], [0.18, 0.52, 0.04, 0.2], [0.03, 0.8, -0.03, 0.18]]) {
    build.add(ball(), color, [x + dx * size, y + dy * size, z + dz * size], { size: [r * size, r * size * 0.92, r * size], sway: 1, top: light })
  }
}
const LANDS: Land[] = [
  { // a meadow with round trees
    grass: '#5fae2f', tip: '#c5ee55', edge: '#4c9a2c', soil: ['#a65a46', '#7f3f3b', '#5a2c3c'], leaf: ['#3f9b3c', '#57ad3a'], flowers: ['#ffffff', '#ffd23e', '#ff7fb6'], drift: '#b9e84f', home: 'cottage',
    tree(build, at, size, random) { leafy(build, at, size, random, this.leaf, '#a5dd4d') },
  },
  { // cherry trees in bloom
    grass: '#68ad5c', tip: '#d6f29a', edge: '#4e9457', soil: ['#8d5a78', '#6a3f66', '#46294f'], leaf: ['#f27fae', '#ff9cc4'], flowers: ['#ffffff', '#ffc2dc', '#ffe27a'], drift: '#ffb3d3', home: 'cottage',
    tree(build, at, size, random) { leafy(build, at, size * 1.1, random, this.leaf, '#ffdcea') },
  },
  { // a pine forest
    grass: '#3f8f5d', tip: '#9ad9a0', edge: '#2f7850', soil: ['#7c6a72', '#5c4c5c', '#3c3247'], leaf: ['#1f6b50', '#2a7d55'], flowers: ['#ffffff', '#9fd0ff', '#ffe27a'], drift: '#8fd1a0', home: 'cabin',
    tree(build, { x, y, z }, size, random) {
      const color = pick(random, this.leaf)
      build.add(pole(0.04, 0.05, 0.2), '#6a4232', [x, y - 0.03, z], { size: [size, size, size] })
      for (let i = 0; i < 4; i++) build.add(new THREE.ConeGeometry(0.27 - i * 0.055, 0.34, 12), color, [x, y + (0.27 + i * 0.19) * size, z], { size: [size, size, size], sway: 0.7, top: i === 3 ? '#f4fbff' : '#5fbf86' })
    },
  },
  { // a desert
    grass: '#e0a95a', tip: '#f7d98d', edge: '#cf9148', soil: ['#c9683f', '#9d4536', '#6a2c35'], leaf: ['#3f9a68', '#4cab6c'], flowers: ['#ff5f8f', '#ffffff', '#ffd23e'], drift: '#ffd894', home: 'tent',
    tree(build, { x, y, z }, size, random) {
      const color = pick(random, this.leaf)
      const arm = (dx: number, dy: number, length: number, r: number) => build.add(new THREE.CapsuleGeometry(r, length, 5, 12), color, [x + dx * size, y + dy * size, z], { size: [size, size, size], top: '#8fd486', sway: 0.15 })
      arm(0, 0.33, 0.5, 0.095); arm(-0.19, 0.42, 0.16, 0.055); arm(0.19, 0.5, 0.18, 0.055)
      for (const side of [-1, 1]) build.add(new THREE.CapsuleGeometry(0.05, 0.1, 4, 10), color, [x + side * 0.13 * size, y + (side < 0 ? 0.33 : 0.4) * size, z], { size: [size, size, size], turn: [0, 0, Math.PI / 2] })
      build.add(ball(1), '#ff5f8f', [x, y + 0.69 * size, z], { size: [0.05 * size, 0.04 * size, 0.05 * size] })
    },
  },
  { // giant mushrooms
    grass: '#4f8f86', tip: '#a8ecc9', edge: '#3d7a7c', soil: ['#6b4f8f', '#4d3875', '#33265a'], leaf: ['#ff5f57', '#ff8a3d', '#b46bff'], flowers: ['#c9f7ff', '#ffb3f0', '#fff3a6'], drift: '#b7ffe2', home: 'hut',
    tree(build, { x, y, z }, size, random) {
      const color = pick(random, this.leaf), lean = (random() - 0.5) * 0.3
      build.add(pole(0.06, 0.09, 0.5, 12), '#f6e4cf', [x, y - 0.03, z], { size: [size, size, size], turn: [0, 0, lean] })
      const tx = x - Math.sin(lean) * 0.5 * size, ty = y + 0.44 * size
      build.add(new THREE.SphereGeometry(0.3, 24, 10, 0, Math.PI * 2, 0, Math.PI / 2), color, [tx, ty, z], { size: [size, size * 0.85, size], turn: [0, 0, lean], top: '#ffb08a', glow: 0.12 })
      build.add(new THREE.CircleGeometry(0.295, 24).rotateX(Math.PI / 2), '#ffe9d2', [tx, ty + 0.002, z], { size: [size, size, size], turn: [0, 0, lean], glow: 0.5 })
      for (const [a, b] of [[0.4, 0.9], [1.7, 0.6], [2.8, 1], [4.1, 0.7], [5.3, 1]]) build.add(ball(1), '#fff6e6', [tx + Math.cos(a) * Math.sin(b) * 0.3 * size, ty + Math.cos(b) * 0.255 * size, z + Math.sin(a) * Math.sin(b) * 0.3 * size], { size: [0.035 * size, 0.03 * size, 0.035 * size], glow: 0.6 })
    },
  },
  { // a beach with palms
    grass: '#e9cf93', tip: '#fff0bd', edge: '#54ad4a', soil: ['#c98f5c', '#a0653f', '#6e4038'], leaf: ['#2fa35a', '#46b552'], flowers: ['#ff6a5a', '#ffffff', '#ffb52e'], drift: '#8fe07a', home: 'hut',
    tree(build, { x, y, z }, size, random) {
      const bend = (random() - 0.5) * 0.9, color = pick(random, this.leaf)
      let px = x, py = y - 0.03
      for (let i = 0; i < 5; i++) {
        const lean = bend * (i / 5)
        build.add(pole(0.032, 0.045, 0.19), '#a8754a', [px, py, z], { size: [size, size, size], turn: [0, 0, -lean], top: '#c99660' })
        px += Math.sin(lean) * 0.17 * size; py += Math.cos(lean) * 0.17 * size
      }
      for (let i = 0; i < 7; i++) {
        const a = i * 0.9 + 0.3
        build.add(new THREE.SphereGeometry(1, 12, 6).translate(0.95, 0, 0), color, [px, py, z], { size: [0.2 * size, 0.022 * size, 0.065 * size], turn: [0, a, -0.32 - (i % 2) * 0.22], sway: 1.3, top: '#8fe06a' })
      }
      for (const a of [0, 2, 4]) build.add(ball(1), '#7a4a2c', [px + Math.cos(a) * 0.045 * size, py - 0.03 * size, z + Math.sin(a) * 0.045 * size], { size: [0.035 * size, 0.035 * size, 0.035 * size] })
    },
  },
]

const POND = 0.62 // the angle of the pond and its waterfall, in front on the right
const HOUSE = -2.8 // on the left

function island(id: string, crowd: boolean) {
  const random = randomOf(id)
  const land = pick(random, LANDS)
  const wave = random() * 6
  const build = new Builder()
  const rim = (angle: number) => 1 + 0.055 * Math.sin(angle * 3 + wave) + 0.03 * Math.sin(angle * 7 - wave)
  const height = (x: number, z: number) => 0.2 * Math.sqrt(Math.max(0, 1.14 - x * x - z * z)) + 0.02 * Math.sin(x * 5 + wave) * Math.cos(z * 4)
  const spot = (angle: number, far: number) => { const x = Math.cos(angle) * far, z = Math.sin(angle) * far; return new THREE.Vector3(x, height(x, z), z) }

  // The land, and the rock below it in layers.
  const top = new THREE.RingGeometry(0.001, 1, 64, 12).rotateX(-Math.PI / 2)
  const topAt = top.attributes.position
  for (let i = 0; i < topAt.count; i++) {
    const angle = Math.atan2(topAt.getZ(i), topAt.getX(i)), far = Math.hypot(topAt.getX(i), topAt.getZ(i)) * 1.05 * rim(angle)
    const x = Math.cos(angle) * far, z = Math.sin(angle) * far
    topAt.setXYZ(i, x, height(x, z), z)
  }
  top.computeVertexNormals()
  build.add(top, land.grass, [0, 0, 0], { top: land.tip })
  const soil = new THREE.SphereGeometry(1, 56, 30, 0, Math.PI * 2, Math.PI / 2, Math.PI / 2)
  const soilAt = soil.attributes.position
  for (let i = 0; i < soilAt.count; i++) {
    const angle = Math.atan2(soilAt.getZ(i), soilAt.getX(i)), y = soilAt.getY(i)
    const rough = rim(angle) * (1 + 0.06 * Math.sin(angle * 9 + y * 9) + 0.05 * Math.sin(y * 16 + angle * 2))
    soilAt.setXYZ(i, soilAt.getX(i) * rough, y * 0.95 * (1 + 0.14 * Math.sin(angle * 4 + wave)), soilAt.getZ(i) * rough)
  }
  soil.computeVertexNormals()
  build.add(soil, land.soil[2], [0, 0.06, 0], { top: land.soil[0] })
  for (let i = 0; i < 7; i++) {
    const a = i * 0.9 + random(), far = 0.2 + random() * 0.45, long = 0.2 + random() * 0.3
    build.add(new THREE.ConeGeometry(0.13 + random() * 0.08, long, 7).rotateX(Math.PI), land.soil[2], [Math.cos(a) * far, -0.72 + far * 0.5 - long / 2, Math.sin(a) * far], { top: land.soil[1] })
  }
  const crystal = pick(random, ['#7df0ff', '#ff9df2', '#ffe27a', '#9dffb0'])
  for (let i = 0; i < 6; i++) {
    const a = 0.25 + i * 0.5 + random() * 0.2, y = -0.28 - random() * 0.3, far = 0.97 * Math.sqrt(Math.max(0, 1 - (y / 0.95) ** 2))
    build.add(new THREE.OctahedronGeometry(1), crystal, [Math.cos(a) * far, y, Math.sin(a) * far], { size: [0.05, 0.1 + random() * 0.07, 0.05], turn: [Math.sin(a) * 0.7, 0, -Math.cos(a) * 0.7], glow: 0.35 })
  }
  for (let i = 0; i < 120; i++) {
    const a = (i / 120) * Math.PI * 2, r = 0.04 + random() ** 2 * 0.05
    build.add(ball(1), land.edge, [Math.cos(a) * rim(a) * 1.02, 0.05 - random() * 0.07, Math.sin(a) * rim(a) * 1.02], { size: [r, r * (0.9 + random() * 1.1), r], top: land.grass })
  }

  const wet = (x: number, z: number) => Math.hypot(x - Math.cos(POND) * 0.62, z - Math.sin(POND) * 0.62) < 0.25 || (Math.abs(Math.atan2(z, x) - POND) < 0.14 && Math.hypot(x, z) > 0.6)
  // Grass: each blade is one triangle.
  const at: number[] = [], up: number[] = [], colors: number[] = [], sways: number[] = []
  const root = new THREE.Color(land.grass), tip = new THREE.Color(land.tip)
  const bare = land.home === 'tent' || land.tip === '#fff0bd'
  for (let i = 0; i < (bare ? 260 : 1500); i++) {
    const a = random() * Math.PI * 2, far = Math.sqrt(random()) * 1.02 * rim(a), x = Math.cos(a) * far, z = Math.sin(a) * far
    if (wet(x, z)) continue
    const y = height(x, z) - 0.01, tall = 0.05 + random() * 0.1, side = random() * Math.PI, dx = Math.cos(side) * 0.014, dz = Math.sin(side) * 0.014, lean = (random() - 0.5) * 0.07
    at.push(x - dx, y, z - dz, x + dx, y, z + dz, x + lean, y + tall, z + lean * 0.5)
    up.push(0, 1, 0.2, 0, 1, 0.2, 0, 1, 0.2)
    colors.push(...root.toArray(), ...root.toArray(), ...(bare ? new THREE.Color('#9fc45c') : tip).toArray())
    sways.push(0, 0, 0.75)
  }
  build.raw(at, up, colors, sways)

  // The house, with light in its windows, and a path of stones to the pond.
  const home = spot(HOUSE, 0.72), face = 0.42
  const part = (shape: THREE.BufferGeometry, color: string, x: number, y: number, z: number, more: { glow?: number; top?: string } = {}) =>
    { const k = 1.22; build.add(shape, color, [home.x + (Math.cos(face) * x + Math.sin(face) * z) * k, home.y - 0.02 + y * k, home.z + (Math.cos(face) * z - Math.sin(face) * x) * k], { turn: [0, face, 0], size: [k, k, k], ...more }) }
  const roof = (r: number, tall: number) => new THREE.ConeGeometry(r, tall, 4).rotateY(Math.PI / 4)
  if (land.home === 'tent') {
    part(roof(0.34, 0.46), '#f4e6cf', 0, 0.22, 0, { top: '#ff7a5a' })
    part(new THREE.ConeGeometry(0.1, 0.26, 3), '#ffd98a', 0, 0.13, 0.17, { glow: 1 })
  } else {
    const wood = land.home === 'cabin', straw = land.home === 'hut'
    if (straw) part(new THREE.CylinderGeometry(0.2, 0.2, 0.28, 18), '#f3dfbd', 0, 0.15, 0)
    else part(new THREE.BoxGeometry(0.4, 0.3, 0.32), wood ? '#a5683f' : '#fff1dc', 0, 0.15, 0)
    part(straw ? new THREE.ConeGeometry(0.31, 0.3, 18) : roof(0.37, 0.27), straw ? '#c98d3f' : wood ? '#45566e' : pick(random, ['#ef5f4b', '#4a7fe0', '#8a5bd6', '#f2932e']), 0, straw ? 0.43 : 0.42, 0, { top: straw ? '#f0c268' : wood ? '#eef7ff' : undefined })
    part(new THREE.BoxGeometry(0.09, 0.16, 0.02), '#6b3f2c', straw ? 0 : 0.09, 0.1, straw ? 0.2 : 0.165)
    for (const x of straw ? [-0.12, 0.12] : [-0.1]) part(new THREE.BoxGeometry(0.09, 0.09, 0.02), '#ffe08a', x, 0.18, straw ? 0.165 : 0.163, { glow: 1.1 })
    if (!straw) { part(new THREE.BoxGeometry(0.02, 0.1, 0.1), '#ffe08a', 0.203, 0.18, 0, { glow: 1.1 }); part(new THREE.BoxGeometry(0.06, 0.18, 0.06), '#8d6a62', -0.12, 0.5, -0.05) }
  }
  for (let i = 0; i < 6; i++) { const x = home.x + 0.16 + i * 0.1, z = home.z + 0.3 + Math.sin(i * 0.7) * 0.12 + i * 0.03; build.add(ball(1), '#d8ccd0', [x, height(x, z), z], { size: [0.055, 0.018, 0.045] }) }

  // Trees stand at the back and the sides, so people are never hidden.
  const places = [[-1.5, 0.78, 1.15], [-0.88, 0.76, 1.3], [-0.3, 0.84, 0.85], [-2.1, 0.86, 1.05], [2.75, 0.9, 0.42]]
  for (const [angle, far, size] of places) if (random() < 0.9) land.tree(build, spot(angle + (random() - 0.5) * 0.2, far), size * (0.85 + random() * 0.3), random)
  for (let i = 0; i < 7; i++) {
    const a = POND + 0.35 + (i / 7) * (Math.PI * 2 - 0.7), x = Math.cos(POND) * 0.62 + Math.cos(a) * 0.235, z = Math.sin(POND) * 0.62 + Math.sin(a) * 0.235
    build.add(ball(1), '#9d93a8', [x, height(x, z), z], { size: [0.05 + random() * 0.02, 0.04, 0.05], top: '#d8d0da' })
  }
  const lamp = spot(2.15, 0.88)
  build.add(pole(0.012, 0.016, 0.26, 6), '#4a3b55', [lamp.x, lamp.y - 0.02, lamp.z])
  build.add(ball(1), '#ffd76a', [lamp.x, lamp.y + 0.27, lamp.z], { size: [0.042, 0.05, 0.042], glow: 1.4 })
  if (crowd) { // a campfire for a group
    const fire = spot(1.25, 0.66)
    for (const a of [0, 1.05, 2.1]) build.add(new THREE.CapsuleGeometry(0.022, 0.16, 3, 8), '#6b3f2c', [fire.x, fire.y + 0.02, fire.z], { turn: [0, a, Math.PI / 2] })
    build.add(new THREE.ConeGeometry(0.06, 0.17, 9), '#ff7a2e', [fire.x, fire.y + 0.1, fire.z], { glow: 1.6, top: '#ffe27a', sway: 1 })
  }

  return { geometry: build.done(), water: stream(height), land, height, wet }
}

/** A pond that runs over the edge and falls into the sky. */
function stream(height: (x: number, z: number) => number) {
  const c = Math.cos(POND), s = Math.sin(POND)
  const pond = new THREE.CircleGeometry(0.21, 28).rotateX(-Math.PI / 2)
  const pondUv = pond.attributes.uv
  for (let i = 0; i < pondUv.count; i++) pondUv.setXY(i, pondUv.getX(i), pondUv.getY(i) * 0.18)
  pond.translate(c * 0.62, height(c * 0.62, s * 0.62) + 0.03, s * 0.62)
  const steps = 22, fall = new THREE.PlaneGeometry(1, 1, 6, steps)
  const at = fall.attributes.position, uv = fall.attributes.uv
  for (let i = 0; i < at.count; i++) {
    const t = 1 - uv.getY(i), across = (uv.getX(i) - 0.5) * (0.17 + t * 0.12)
    const over = Math.max(0, t - 0.26) / 0.74
    const far = 0.78 + Math.min(t, 0.26) * 1.2 + 0.2 * Math.sqrt(over)
    const y = over > 0 ? height(c, s) + 0.03 - 1.75 * over * over - 0.1 * over : height(c * far, s * far) + 0.035
    at.setXYZ(i, c * far - s * across, y, s * far + c * across)
    uv.setXY(i, uv.getX(i), 0.2 + t * 0.8)
  }
  const both = mergeGeometries([pond, fall])
  pond.dispose(); fall.dispose()
  return both
}

const PARTICLES = 110
const MODES: Record<Weather, number> = { sun: 4, wind: 2, rain: 0, storm: 0, night: 3, snow: 1 }
const shared = (() => {
  const clock = { value: 0 }, pixels = { value: 800 }, dark = { value: 0 }
  const seeds = new THREE.BufferGeometry()
  seeds.setAttribute('position', new THREE.BufferAttribute(new Float32Array(PARTICLES * 3), 3))
  seeds.setAttribute('seed', new THREE.BufferAttribute(new Float32Array(PARTICLES * 4).map(() => Math.random()), 4))
  const puff = mergeGeometries([[-0.4, 0, 0, 0.2], [-0.15, 0.11, 0.03, 0.29], [0.17, 0.08, 0, 0.26], [0.42, -0.01, 0.02, 0.18], [0.02, -0.02, 0.17, 0.2], [-0.24, -0.03, 0.13, 0.16], [0.28, -0.03, 0.13, 0.15]]
    .map(([x, y, z, r]) => new THREE.IcosahedronGeometry(r, 4).translate(x, y, z)))
  const rays = mergeGeometries(Array.from({ length: 12 }, (_, i) => new THREE.CapsuleGeometry(0.022, i % 2 ? 0.07 : 0.13, 4, 8).translate(0, i % 2 ? 0.33 : 0.36, 0).rotateZ((i * Math.PI) / 6)))
  const crescent = new THREE.Shape()
  crescent.absarc(0, 0, 0.25, 0.997, 5.286, false)
  crescent.absarc(0.13, 0, 0.21, 4.74, 1.543, true)
  const bolt = new THREE.Shape([[0.04, 0.5], [-0.16, 0.02], [-0.02, 0.05], [-0.12, -0.45], [0.16, 0.13], [0.02, 0.11], [0.16, 0.5]].map(([x, y]) => new THREE.Vector2(x, y)))
  const bow = mergeGeometries(['#ff5b5b', '#ffa03d', '#ffe14d', '#66d96a', '#4bb3ff', '#a07bff'].map((color, i) => {
    const arc = new THREE.RingGeometry(1.2 - i * 0.045, 1.245 - i * 0.045, 60, 1, 0, Math.PI)
    const tint = new THREE.Color(color), colors = new Float32Array(arc.attributes.position.count * 3)
    for (let n = 0; n < colors.length; n += 3) tint.toArray(colors, n)
    arc.setAttribute('color', new THREE.BufferAttribute(colors, 3))
    return arc
  }))
  // A flower on its stem, looking up and forwards.
  const tinted = (shape: THREE.BufferGeometry, r: number, g: number, b: number) => {
    shape.setAttribute('color', new THREE.BufferAttribute(new Float32Array(shape.attributes.position.count * 3).map((_, i) => [r, g, b][i % 3]), 3))
    return shape
  }
  const flower = mergeGeometries([
    ...[0, 1, 2, 3, 4].map((i) => tinted(new THREE.SphereGeometry(0.026, 8, 6).scale(1, 0.45, 0.85).translate(0.03, 0, 0).rotateY(i * 1.257).rotateX(1).translate(0, 0.11, 0), 1, 1, 1)),
    tinted(new THREE.SphereGeometry(0.018, 8, 6).translate(0, 0.008, 0).rotateX(1).translate(0, 0.11, 0), 1, 0.62, 0.1),
    tinted(new THREE.CylinderGeometry(0.005, 0.006, 0.11, 5).translate(0, 0.055, -0.004), 0.25, 0.5, 0.16),
  ])
  const paper = document.createElement('canvas')
  paper.width = paper.height = 64
  const pen = paper.getContext('2d')!, light = pen.createRadialGradient(32, 32, 0, 32, 32, 32)
  light.addColorStop(0, 'rgb(255 255 255 / 0.9)'); light.addColorStop(0.35, 'rgb(255 255 255 / 0.28)'); light.addColorStop(1, 'rgb(255 255 255 / 0)')
  pen.fillStyle = light; pen.fillRect(0, 0, 64, 64)
  return {
    clock, pixels, dark, seeds, puff, rays, bow, flower,
    sun: new THREE.SphereGeometry(0.21, 28, 20),
    moon: new THREE.ExtrudeGeometry(crescent, { depth: 0.04, bevelSize: 0.03, bevelThickness: 0.03, bevelSegments: 4, curveSegments: 20 }),
    bolt: new THREE.ExtrudeGeometry(bolt, { depth: 0.04, bevelEnabled: false }),
    halo: new THREE.CanvasTexture(paper),
    water: new THREE.ShaderMaterial({
      transparent: true, side: THREE.DoubleSide, depthWrite: false, uniforms: { time: clock, dark },
      vertexShader: 'varying vec2 at; void main() { at = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }',
      fragmentShader: `
        uniform float time, dark; varying vec2 at;
        float hash(vec2 p) { return fract(sin(dot(p, vec2(41.3, 289.1))) * 43758.5); }
        float noise(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + 1.0), f.x), f.y); }
        void main() {
          bool pond = at.y < 0.19;
          float flow = pond ? noise(vec2(at.x * 9.0 + sin(time) * 0.4, at.y * 45.0 - time * 0.5)) : noise(vec2(at.x * 11.0, at.y * 7.0 - time * 2.6));
          vec3 color = mix(vec3(0.06, 0.42, 0.75), vec3(0.72, 0.95, 1.0), smoothstep(pond ? 0.62 : 0.35, pond ? 0.9 : 0.75, flow));
          float edge = pond ? 1.0 : smoothstep(0.0, 0.14, at.x) * smoothstep(1.0, 0.86, at.x);
          gl_FragColor = vec4(color * (1.0 - dark * 0.45), edge * (pond ? 0.95 : 0.92) * smoothstep(1.0, 0.55, at.y));
          #include <colorspace_fragment>
        }`,
    }),
  }
})()

function landSkin(wind: { value: number }, lit: { value: number }) {
  const skin = new THREE.MeshStandardMaterial({ vertexColors: true, roughness: 0.85, envMapIntensity: 0.55, side: THREE.DoubleSide })
  skin.onBeforeCompile = (shader) => {
    Object.assign(shader.uniforms, { time: shared.clock, wind, lit })
    shader.vertexShader = shader.vertexShader
      .replace('#include <common>', '#include <common>\nattribute float sway, glow; uniform float time, wind; varying float shine;')
      .replace('#include <begin_vertex>', `#include <begin_vertex>
        shine = glow;
        transformed.x += sway * (sin(time * 1.4 + position.x * 3.0 + position.z * 2.0) * 0.045 + wind * (0.13 + 0.07 * sin(time * 7.0 + position.x * 5.0 + position.z * 3.0)));`)
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', '#include <common>\nuniform float lit; varying float shine;')
      .replace('#include <emissivemap_fragment>', '#include <emissivemap_fragment>\ntotalEmissiveRadiance += diffuseColor.rgb * shine * lit;')
      .replace('#include <normal_fragment_begin>', '#include <normal_fragment_begin>\nif (!gl_FrontFacing) normal = -normal;')
  }
  return skin
}

function particleSkin() {
  return new THREE.ShaderMaterial({
    transparent: true, depthWrite: false,
    uniforms: { time: shared.clock, pixels: shared.pixels, mode: { value: 0 }, amount: { value: 0 }, grow: { value: 1 }, color: { value: new THREE.Color() } },
    vertexShader: `
      attribute vec4 seed; uniform float time, pixels, mode, amount, grow; varying float fade, spin;
      void main() {
        vec3 at; float size = 0.16; fade = 1.0; spin = seed.w * 6.28;
        if (mode < 0.5) { float f = fract(seed.z + time * 1.25); at = vec3((seed.x - 0.5) * 1.5, 1.72 - f * 1.6, (seed.y - 0.45) * 1.3); }
        else if (mode < 1.5) { float f = fract(seed.z + time * 0.16); at = vec3((seed.x - 0.5) * 1.9 + sin(time + seed.w * 9.0) * 0.1, 1.8 - f * 1.65, (seed.y - 0.4) * 1.6); size = 0.05 + seed.w * 0.035; fade = smoothstep(1.0, 0.9, f) * smoothstep(0.0, 0.1, f); }
        else if (mode < 2.5) { float a = seed.x * 6.28 + time * (1.3 + seed.y * 1.2); float r = 0.75 + seed.z * 0.65; at = vec3(cos(a) * r, 0.25 + seed.w * 1.25 + sin(time * 2.0 + seed.y * 20.0) * 0.12, sin(a) * r); size = 0.1; spin += time * 5.0; fade = step(seed.y, 0.6); }
        else if (mode < 3.5) { at = vec3((seed.x - 0.5) * 2.1 + sin(time * 0.5 + seed.w * 20.0) * 0.16, 0.3 + seed.z * 0.95 + sin(time * 0.7 + seed.y * 20.0) * 0.1, (seed.y - 0.35) * 1.7); size = 0.11; fade = step(seed.w, 0.34) * (0.35 + 0.65 * pow(0.5 + 0.5 * sin(time * 1.8 + seed.x * 40.0), 2.0)); }
        else { float f = fract(seed.z + time * 0.08); at = vec3((seed.x - 0.5) * 2.0, 0.25 + f * 1.2, (seed.y - 0.4) * 1.6); size = 0.035; fade = step(seed.w, 0.3) * sin(f * 3.14); }
        fade *= amount;
        vec4 seen = modelViewMatrix * vec4(at, 1.0);
        gl_Position = projectionMatrix * seen;
        gl_PointSize = max(1.0, size * grow * pixels / -seen.z);
      }`,
    fragmentShader: `
      uniform vec3 color; uniform float mode; varying float fade, spin;
      void main() {
        vec2 p = gl_PointCoord - 0.5; float shape;
        if (mode < 0.5) shape = smoothstep(0.055, 0.02, abs(p.x)) * smoothstep(0.5, 0.3, abs(p.y)) * 0.85;
        else if (mode > 1.5 && mode < 2.5) { p = mat2(cos(spin), -sin(spin), sin(spin), cos(spin)) * p; shape = smoothstep(0.5, 0.42, length(p * vec2(1.25, 2.6))); }
        else if (mode > 2.5 && mode < 3.5) { float d = length(p); shape = smoothstep(0.5, 0.0, d) * 0.5 + smoothstep(0.13, 0.08, d); }
        else shape = smoothstep(0.5, 0.35, length(p));
        if (shape * fade < 0.01) discard;
        gl_FragColor = vec4(color, min(shape, 1.0) * fade);
        #include <colorspace_fragment>
      }`,
  })
}

const basic = (color: string) => new THREE.MeshBasicMaterial({ color, toneMapped: false, transparent: true, fog: false })
const FLOWERS = 40

class Island {
  readonly group = new THREE.Group()
  private readonly ground: THREE.Group = new THREE.Group() // turns when dragged
  private readonly air = new THREE.Group()
  private readonly wind = { value: 0 }
  private readonly lit = { value: 0.4 }
  private readonly skin: THREE.MeshStandardMaterial
  private readonly people = new Map<string, Balloon>()
  private readonly flowers: THREE.InstancedMesh
  private readonly beds: { at: THREE.Vector3; grown: number }[] = []
  private readonly mist = particleSkin()
  private readonly land: Land
  private readonly parts: { sun: THREE.Group; moon: THREE.Group; cloud: THREE.Mesh; drift: THREE.Mesh[]; bolt: THREE.Mesh; bow: THREE.Mesh }
  private readonly cloudSkin = new THREE.MeshStandardMaterial({ roughness: 1, envMapIntensity: 0.5 })
  private shows = { sun: 0, moon: 0, cloud: 0, drift: 0 }
  private weather: Weather
  private shown: Weather
  private bowTime = 0
  private bow = 0
  private nextBolt = 2
  private flash = 0
  private spin = 0
  private spinSpeed = 0
  private twirl = 0
  private bounce = 0
  private bounceSpeed = 0
  size = 0
  readonly home = new THREE.Vector3()
  placed = false
  seen = 0

  constructor(public info: IslandInfo, readonly order: number) {
    const made = island(info.id, info.people.length > 1)
    this.land = made.land
    this.weather = this.shown = info.weather
    this.skin = landSkin(this.wind, this.lit)
    const body = new THREE.Mesh(made.geometry, this.skin)
    body.castShadow = body.receiveShadow = true
    body.userData.island = true
    this.ground.add(body, new THREE.Mesh(made.water, shared.water))

    const petals = new THREE.MeshStandardMaterial({ roughness: 0.6, vertexColors: true })
    this.flowers = new THREE.InstancedMesh(shared.flower, petals, FLOWERS)
    this.flowers.frustumCulled = false
    const random = randomOf(info.id + 'flowers')
    while (this.beds.length < FLOWERS) {
      const i = this.beds.length, a = random() * Math.PI * 2, far = 0.42 + random() * 0.52, x = Math.cos(a) * far, z = Math.sin(a) * far
      if (made.wet(x, z) || (z < -0.25 && random() < 0.75)) continue
      this.beds.push({ at: new THREE.Vector3(x, made.height(x, z) - 0.01, z), grown: 0 })
      this.flowers.setColorAt(i, new THREE.Color(pick(random, made.land.flowers)))
    }
    this.ground.add(this.flowers)

    const glow = (color: string, size: number, strength: number) => {
      const halo = new THREE.Sprite(new THREE.SpriteMaterial({ map: shared.halo, color, transparent: true, opacity: strength, depthWrite: false, blending: THREE.AdditiveBlending, toneMapped: false, fog: false }))
      halo.scale.setScalar(size)
      return halo
    }
    const sun = new THREE.Group()
    sun.add(new THREE.Mesh(shared.sun, basic('#ffe477')), new THREE.Mesh(shared.rays, basic('#ffb52e')), glow('#ffc24a', 1.7, 0.6))
    sun.position.set(-0.72, 1.56, -0.35)
    const moon = new THREE.Group()
    moon.add(new THREE.Mesh(shared.moon, basic('#fff0b8')), glow('#cfd8ff', 1.4, 0.45))
    moon.position.set(-0.7, 1.6, -0.2)
    const cloud = new THREE.Mesh(shared.puff, this.cloudSkin)
    const drift = [0, 1].map(() => new THREE.Mesh(shared.puff, this.cloudSkin))
    const bolt = new THREE.Mesh(shared.bolt, basic('#fff3a0'))
    bolt.position.set(0.55, 1.2, 0.35); bolt.visible = false
    const bow = new THREE.Mesh(shared.bow, new THREE.MeshBasicMaterial({ vertexColors: true, transparent: true, opacity: 0, side: THREE.DoubleSide, depthWrite: false, toneMapped: false, fog: false }))
    bow.position.set(0, 0.1, -0.75)
    this.parts = { sun, moon, cloud, drift, bolt, bow }
    const mist = new THREE.Points(shared.seeds, this.mist)
    mist.frustumCulled = false
    this.air.add(sun, moon, cloud, ...drift, bolt, bow, mist)
    this.group.add(this.ground, this.air)
    this.set(info)
  }

  set(info: IslandInfo) {
    const before = this.info
    this.info = info
    // The rain has stopped because the messages were read: a rainbow.
    if (/rain|storm/.test(before.weather) && !/rain|storm/.test(info.weather)) this.bowTime = 9
    this.weather = info.weather
    const ids = info.people.map((one) => one.id)
    for (const [id, one] of this.people) one.leaving = !ids.includes(id)
    for (const actor of info.people) {
      const known = this.people.get(actor.id)
      if (known) {
        if (known.actor.state === 'asleep' && actor.state !== 'asleep') known.poke(0.8)
        known.actor = actor
      } else {
        const one = new Balloon(actor)
        this.people.set(actor.id, one)
        this.ground.add(one.group)
      }
    }
  }

  hop(power: number, person?: string) {
    this.bounceSpeed -= 2.4 * power
    const one = person && this.people.get(person)
    for (const each of one ? [one] : this.people.values()) each.poke(power)
  }
  turn(by: number) { this.spin += by; this.spinSpeed = by * 30 }
  fly() { this.twirl = Math.PI * 2 }
  nextFlower() {
    this.group.updateMatrixWorld(true)
    return this.ground.localToWorld(this.beds[Math.min(this.info.flowers, FLOWERS - 1)].at.clone())
  }

  update(dt: number, time: number, size: number, still: boolean, eye: THREE.Vector3, main: boolean) {
    const ease = (from: number, to: number, speed: number) => still ? to : damp(from, to, speed, dt)
    this.size = this.placed ? ease(this.size, size, main ? 3.6 : 4.6) : main ? size * 0.3 : 0.001
    if (!this.placed) this.group.position.copy(this.home)
    this.placed = true
    const at = this.group.position
    at.x = ease(at.x, this.home.x, 3.8); at.y = ease(at.y, this.home.y, 3.8)
    const way = Math.hypot(at.x - this.home.x, at.y - this.home.y)
    // The chosen island comes towards the camera, and the other one goes around it at the back.
    at.z = ease(at.z, (main ? 1 : -1) * Math.min(way * 0.55, 1.8), 6)
    this.bounceSpeed += (-60 * this.bounce - 6 * this.bounceSpeed) * dt
    this.bounce += this.bounceSpeed * dt
    this.twirl = ease(this.twirl, 0, 2.4)
    this.spin += this.spinSpeed * dt
    this.spinSpeed = damp(this.spinSpeed, 0, 2.2, dt)
    // Left alone, a turned island comes back to face the camera.
    if (Math.abs(this.spinSpeed) < 0.05) this.spin = damp(this.spin, Math.round(this.spin / (Math.PI * 2)) * Math.PI * 2, 0.5, dt)
    const float = still ? 0 : Math.sin(time * 0.8 + this.order * 1.7) * 0.03
    this.group.scale.setScalar(Math.max(this.size, 0.001))
    this.group.rotation.set(0.3, 0, still ? 0 : Math.sin(time * 0.5 + this.order) * 0.015)
    this.ground.position.y = float + this.bounce
    this.ground.rotation.y = this.spin + this.twirl + (still ? 0 : Math.sin(time * 0.25 + this.order) * 0.12)
    this.sky(dt, time, still, ease)

    const count = this.info.people.length
    const tall = count === 1 ? 0.43 : count === 2 ? 0.34 : count < 5 ? 0.28 : 0.24
    const look = eye.clone().sub(at).divideScalar(Math.max(this.size, 0.3))
    const facing = -this.ground.rotation.y
    this.info.people.forEach((actor, i) => {
      const one = this.people.get(actor.id)!
      const row = count > 3 ? i % 2 : 0, across = (i - (count - 1) / 2) * (count === 2 ? 0.76 : count === 3 ? 0.56 : 0.33)
      const x = across + 0.06, z = count > 3 ? row * 0.36 : 0.14
      one.update(dt, time, new THREE.Vector3(x, 0.19 + tall * 1.02, z), tall, look, still)
      one.group.rotation.y = facing
    })
    for (const [id, one] of this.people) {
      if (!one.leaving) continue
      one.update(dt, time, one.group.position.clone(), 0, look, still)
      if (one.size < 0.02) { this.ground.remove(one.group); one.dispose(); this.people.delete(id) }
    }

    const place = new THREE.Object3D()
    let moved = false
    this.beds.forEach((bed, i) => {
      const grown = ease(bed.grown, main && i < this.info.flowers ? 1 : 0, 3 + (i % 5) * 0.5)
      if (Math.abs(grown - bed.grown) < 0.0005 && bed.grown !== 0) return
      bed.grown = grown; moved = true
      place.position.copy(bed.at); place.position.y -= (1 - grown) * 0.1
      place.rotation.set(0, Math.sin(i * 9) * 0.5, Math.sin(i * 5) * 0.15); place.scale.setScalar(grown * (1.15 + (i % 4) * 0.2) + 0.0001)
      place.updateMatrix(); this.flowers.setMatrixAt(i, place.matrix)
    })
    if (moved) this.flowers.instanceMatrix.needsUpdate = true
    this.flowers.visible = this.beds[0].grown > 0.01
  }

  private sky(dt: number, time: number, still: boolean, ease: (from: number, to: number, speed: number) => number) {
    const now = this.weather, shows = this.shows, { sun, moon, cloud, drift, bolt, bow } = this.parts
    const wet = now === 'rain' || now === 'storm'
    shows.sun = ease(shows.sun, now === 'sun' ? 1 : 0, 3)
    shows.moon = ease(shows.moon, now === 'night' ? 1 : 0, 3)
    shows.cloud = ease(shows.cloud, wet ? 1.3 : now === 'snow' ? 1.1 : 0, 3)
    shows.drift = ease(shows.drift, now === 'wind' ? 1 : 0, 3)
    this.wind.value = ease(this.wind.value, now === 'wind' ? 1 : now === 'storm' ? 0.7 : wet ? 0.25 : 0, 2)
    const show = (item: THREE.Object3D, size: number) => { item.visible = size > 0.01; item.scale.setScalar(Math.max(size, 0.001)) }
    show(sun, shows.sun * 0.85); sun.children[1].rotation.z = still ? 0 : time * 0.35
    show(moon, shows.moon); moon.rotation.y = still ? 0.2 : Math.sin(time * 0.6) * 0.35
    show(cloud, shows.cloud); cloud.position.set(still ? 0 : Math.sin(time * 0.4) * 0.08, 1.78, 0.05)
    drift.forEach((one, i) => {
      const f = still ? 0.3 + i * 0.4 : (time * 0.16 + i * 0.5) % 1
      one.position.set(-1.35 + f * 2.7, 1.55 + i * 0.28, 0.1 - i * 0.5)
      show(one, shows.drift * (0.62 - i * 0.14) * Math.sin(f * Math.PI))
    })
    this.cloudSkin.color.lerp(CLOUD[now] ?? CLOUD.wind!, still ? 1 : Math.min(1, dt * 3))

    // Lightning is short, soft and rare, and there is none when the person asked for less motion.
    this.flash = Math.max(0, this.flash - dt * 3.2)
    if (now === 'storm' && !still && (this.nextBolt -= dt) < 0) { this.flash = 1; this.nextBolt = 4 + Math.random() * 4; bolt.position.x = Math.random() - 0.5 }
    bolt.visible = this.flash > 0.45

    this.bowTime -= dt
    this.bow = ease(this.bow, this.bowTime > 0 ? 1 : 0, 1.8)
    bow.visible = this.bow > 0.01
    ;(bow.material as THREE.MeshBasicMaterial).opacity = this.bow * 0.6
    bow.scale.setScalar(0.85 + this.bow * 0.15)

    // One kind of particle fades out before the next one fades in.
    const amount = this.mist.uniforms.amount
    if (this.shown !== now) { amount.value = ease(amount.value, 0, 7); if (amount.value < 0.04) this.shown = now }
    else amount.value = ease(amount.value, still ? 0 : 1, 2.5)
    this.mist.uniforms.mode.value = MODES[this.shown]
    this.mist.uniforms.grow.value = this.size
    this.mist.uniforms.color.value.set(this.shown === 'wind' ? this.land.drift : TINT[this.shown])
    const night = shared.dark.value
    this.lit.value = ease(this.lit.value, 0.35 + night * 0.8 + (now === 'night' ? 0.6 : wet ? 0.35 : 0) + this.flash, 5)
    this.skin.color.lerp(SHADE[now], still ? 1 : Math.min(1, dt * 2.5))
  }

  targets() { return this.ground }

  dispose() {
    this.group.removeFromParent()
    for (const one of this.people.values()) one.dispose()
    this.ground.traverse((item) => { if (item instanceof THREE.Mesh && item.userData.island) item.geometry.dispose() })
    this.ground.children[1] instanceof THREE.Mesh && this.ground.children[1].geometry.dispose()
    this.skin.dispose(); this.mist.dispose(); this.cloudSkin.dispose(); this.flowers.dispose()
  }
}
const CLOUD: Partial<Record<Weather, THREE.Color>> = { wind: new THREE.Color('#fff4ee'), snow: new THREE.Color('#eef3ff'), rain: new THREE.Color('#8b93bb'), storm: new THREE.Color('#565a86') }
const TINT: Record<Weather, string> = { sun: '#fff3c0', wind: '#ffffff', rain: '#d3ecff', storm: '#d3ecff', night: '#ffe98a', snow: '#ffffff' }
const SHADE: Record<Weather, THREE.Color> = { sun: new THREE.Color('#ffffff'), wind: new THREE.Color('#f4f2f0'), rain: new THREE.Color('#b9bed6'), storm: new THREE.Color('#9297bb'), night: new THREE.Color('#8f9ad0'), snow: new THREE.Color('#e9f0ff') }

type Slot = { at: THREE.Vector3; width: number; height: number }
type View = { still: boolean; gate: boolean; slot: (name: string) => Slot | null; eye: THREE.Vector3; height: number; unit: number }

/** All the islands. Only the ones that can be seen exist. */
export class Archipelago {
  private readonly islands = new Map<string, Island>()
  private infos: IslandInfo[] = []
  private open = ''
  private count = 0
  main: Island | null = null
  speed = 0
  busy = false
  constructor(private readonly scene: THREE.Scene) {}

  set pixels(value: number) { shared.pixels.value = value }
  paint(stars: number) { shared.dark.value = stars }
  targets() { return this.main ? [this.main.targets()] : [] }

  set(infos: IslandInfo[], open: string) {
    if (open !== this.open) this.islands.get(open)?.fly()
    this.infos = infos
    this.open = open
    for (const info of infos) this.islands.get(info.id)?.set(info)
  }
  hop(chat: string, person?: string) { this.islands.get(chat)?.hop(1, person) }

  update(dt: number, time: number, { still, gate, slot, eye, height, unit }: View) {
    shared.clock.value = time
    const stage = gate ? null : slot('island')
    const rows = new Map<string, { x: number; y: number; size: number }>()
    const list = gate ? null : document.querySelector('aside nav')?.getBoundingClientRect()
    if (list && list.width > 0) {
      for (const row of document.querySelectorAll<HTMLElement>('[data-island]')) {
        const box = row.getBoundingClientRect(), middle = box.y + box.height / 2
        // At the ends of the list an island shrinks away instead of leaving the list.
        const near = clamp(Math.min(middle - list.top, Math.min(list.bottom, height) - middle) / 46, 0, 1)
        if (near > 0) rows.set(row.dataset.island!, { x: box.x + box.width / 2, y: middle, size: box.height * near })
      }
    }
    this.main = null
    this.busy = false
    let built = false
    const before = this.speed
    let speed = 0
    for (const info of this.infos) {
      const isMain = info.id === this.open && !!stage
      const row = rows.get(info.id)
      let isle = this.islands.get(info.id)
      if (!isMain && !row && !isle) continue
      if (!isle) {
        if (built && !isMain) { this.busy = true; continue } // one new island in a frame, so nothing stutters
        built = true
        isle = new Island(info, this.count++)
        this.islands.set(info.id, isle)
        this.scene.add(isle.group)
      }
      let size = 0
      if (isMain) {
        size = Math.min(stage!.width / 2.3, stage!.height / 3.45)
        isle.home.set(stage!.at.x, stage!.at.y - size * 0.34, 0)
        this.main = isle
      } else if (row) {
        size = (row.size * unit) / 2.9
        isle.home.set((row.x - innerWidth / 2) * unit, (height / 2 - row.y) * unit - size * 0.34, 0)
      }
      const from = isle.group.position.x
      isle.update(dt, time, size, still, eye, isMain)
      if (isMain && dt > 0) speed = (isle.group.position.x - from) / dt
      if (Math.abs(isle.size - size) > 0.01) this.busy = true
      isle.group.visible = isle.size > 0.012
      if (size > 0) isle.seen = time
      else if (isle.size < 0.012 && (time - isle.seen > 20 || still)) { isle.dispose(); this.islands.delete(info.id) }
    }
    for (const [id, isle] of this.islands) {
      if (this.infos.some((info) => info.id === id)) continue
      isle.update(dt, time, 0, still, eye, false)
      if (isle.size < 0.02 || gate) { isle.dispose(); this.islands.delete(id) }
    }
    this.speed = damp(before, clamp(speed, -6, 6), 5, dt)
  }
}
