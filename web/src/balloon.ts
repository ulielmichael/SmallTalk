import * as THREE from 'three'
import type { Actor } from './stage'

const { damp, clamp } = THREE.MathUtils

/** A shiny vinyl surface, as on a balloon. */
export const vinyl = (color: string) => new THREE.MeshPhysicalMaterial({ color, roughness: 0.28, clearcoat: 1, clearcoatRoughness: 0.08, envMapIntensity: 0.8 })

function balloonGeometry() {
  const geometry = Math.min(innerWidth, innerHeight) < 600 ? new THREE.SphereGeometry(1, 40, 28) : new THREE.SphereGeometry(1, 64, 44)
  const at = geometry.attributes.position as THREE.BufferAttribute
  const tail = new THREE.Vector3(-0.62, -0.78, 0.08).normalize()
  const v = new THREE.Vector3()
  for (let i = 0; i < at.count; i++) {
    v.fromBufferAttribute(at, i)
    const angle = v.angleTo(tail)
    const pull = 0.62 * Math.exp(-((angle / 0.24) ** 2))
    v.multiply(new THREE.Vector3(1.08, 0.94, 0.8)).addScaledVector(tail, pull)
    at.setXYZ(i, v.x, v.y, v.z)
  }
  geometry.computeVertexNormals()
  return geometry
}

export const shared = {
  balloon: balloonGeometry(),
  eye: new THREE.SphereGeometry(0.15, 24, 18),
  spark: new THREE.SphereGeometry(0.045, 12, 8),
  lid: new THREE.TorusGeometry(0.16, 0.035, 10, 24, Math.PI),
  black: new THREE.MeshPhysicalMaterial({ color: '#10172b', roughness: 0.15, clearcoat: 1 }),
  white: new THREE.MeshBasicMaterial({ color: '#ffffff' }),
}

/** One person: a speech balloon that looks at the pointer, sleeps when away, and bounces. */
export class Balloon {
  readonly group = new THREE.Group()
  private readonly body = new THREE.Group()
  private readonly eyes: { holder: THREE.Group; open: THREE.Group; lid: THREE.Mesh; side: number }[] = []
  private readonly skin: THREE.MeshPhysicalMaterial
  private readonly phase = Math.random() * 10
  private stretch = 0
  private speed = 0
  private spin = 0
  private shut = 0
  private nextBlink = 2 + Math.random() * 3
  private readonly look = new THREE.Vector2()
  actor: Actor
  leaving = false
  size = 0

  constructor(actor: Actor) {
    this.actor = actor
    this.skin = vinyl(actor.color)
    const skin = new THREE.Mesh(shared.balloon, this.skin)
    skin.userData.balloon = this
    skin.castShadow = true
    this.body.add(skin)
    for (const side of [-1, 1]) {
      const holder = new THREE.Group()
      const open = new THREE.Group()
      const ball = new THREE.Mesh(shared.eye, shared.black)
      ball.scale.set(1, 1.15, 0.5)
      const spark = new THREE.Mesh(shared.spark, shared.white)
      spark.position.set(0.05, 0.07, 0.07)
      open.add(ball, spark)
      const lid = new THREE.Mesh(shared.lid, shared.black)
      lid.rotation.z = Math.PI
      holder.add(open, lid)
      this.body.add(holder)
      this.eyes.push({ holder, open, lid, side })
    }
    this.group.add(this.body)
    this.group.scale.setScalar(0.001)
  }

  poke(power = 1) { this.speed -= 7 * power; this.spin += 0.5 * power * (Math.random() < 0.5 ? -1 : 1) }

  update(dt: number, time: number, target: THREE.Vector3, size: number, pointer: THREE.Vector3, still: boolean) {
    const { state, shy } = this.actor
    const asleep = state === 'asleep'
    const talking = state === 'typing'
    this.size = damp(this.size, this.leaving ? 0 : size, this.leaving ? 9 : 6, dt)
    this.speed += (-170 * this.stretch - 9 * this.speed) * dt
    this.stretch = clamp(this.stretch + this.speed * dt, -0.45, 0.45)
    this.spin = damp(this.spin, 0, 3, dt)
    const t = still ? 0 : time + this.phase
    const beat = talking && !still ? Math.abs(Math.sin(t * 7)) * 0.07 : 0
    const breath = still ? 0 : Math.sin(t * (asleep ? 1 : 1.7)) * 0.018
    const tall = 1 + this.stretch + beat + breath
    this.body.scale.set(1 / Math.sqrt(tall), tall, 1 / Math.sqrt(tall))

    this.group.position.x = damp(this.group.position.x, target.x, 7, dt)
    this.group.position.y = target.y + (still ? 0 : Math.sin(t * 0.9) * 0.07 * this.size) - (asleep ? 0.06 * this.size : 0)
    this.group.position.z = target.z
    this.group.scale.setScalar(Math.max(this.size, 0.001))

    const away = pointer.clone().sub(this.group.position)
    const wantX = asleep ? 0 : talking ? Math.sin(t * 2.2) * 0.8 : clamp(away.x / 4, -1, 1)
    const wantY = asleep ? -0.4 : talking ? 0.1 : clamp(away.y / 3, -1, 1)
    this.look.set(damp(this.look.x, shy ? 0.9 : wantX, 6, dt), damp(this.look.y, shy ? 0.5 : wantY, 6, dt))
    this.body.rotation.set(-this.look.y * 0.22, this.look.x * 0.42 + this.spin, (asleep ? -0.2 : 0) + this.spin * 0.3 + (still ? 0 : Math.sin(t * 0.7) * 0.03))

    this.nextBlink -= dt
    if (this.nextBlink < -0.13) this.nextBlink = 2 + Math.random() * 4
    this.shut = damp(this.shut, asleep || shy || this.nextBlink < 0 ? 1 : 0, 28, dt)
    for (const eye of this.eyes) {
      const yaw = eye.side * 0.33 + this.look.x * 0.16
      const pitch = 0.1 + this.look.y * 0.14
      const out = new THREE.Vector3(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch))
      eye.holder.position.copy(out).multiply(new THREE.Vector3(1.08, 0.94, 0.8)).multiplyScalar(1.01)
      eye.holder.rotation.set(-pitch, yaw, 0)
      eye.open.scale.set(1, 1 - this.shut * 0.95, 1)
      eye.open.visible = this.shut < 0.8
      eye.lid.visible = this.shut >= 0.8
    }
    this.skin.color.set(this.actor.color)
    if (asleep) this.skin.color.lerp(new THREE.Color('#8b93a8'), 0.35)
  }

  dispose() { this.skin.dispose() }
}
