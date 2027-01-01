/** The link between React and the 3D world. Without WebGL every call does nothing, and the page uses flat faces. */
export type Actor = { id: string; color: string; state: 'awake' | 'asleep' | 'typing'; shy?: boolean }
export type WorldApi = {
  setGate(gate: boolean): void
  setCast(actors: Actor[]): void
  hop(id: string): void
  send(): void
  burst(emoji: string): void
  dispose(): void
}

let world: WorldApi | null = null
let gate = true
let cast: Actor[] = []

export const stage: Omit<WorldApi, 'dispose'> = {
  setGate(value) { gate = value; world?.setGate(value) },
  setCast(actors) { cast = actors; world?.setCast(actors) },
  hop(id) { world?.hop(id) },
  send() { world?.send() },
  burst(emoji) { world?.burst(emoji) },
}

/** The page is usable first. The 3D code is loaded after it and fades in. */
export async function openWorld() {
  const canvas = document.getElementById('world') as HTMLCanvasElement
  const root = document.documentElement
  try {
    if (!document.createElement('canvas').getContext('webgl2')) return
    const { createWorld } = await import('./world')
    world = createWorld(canvas)
    world.setGate(gate)
    world.setCast(cast)
    root.classList.add('has-world')
    canvas.addEventListener('webglcontextlost', () => {
      root.classList.remove('has-world')
      world?.dispose()
      world = null
    })
  } catch (problem) {
    root.classList.remove('has-world')
    console.warn('The 3D view is not available', problem)
  }
}
