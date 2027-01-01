/** The link between React and the 3D world. Without WebGL every call does nothing, and the page uses flat faces. */
export type Actor = { id: string; color: string; state: 'awake' | 'asleep' | 'typing'; shy?: boolean }
/** What is happening in a chat, as weather: see weatherOf in Messenger. */
export type Weather = 'sun' | 'wind' | 'rain' | 'storm' | 'night' | 'snow'
export type IslandInfo = { id: string; people: Actor[]; weather: Weather; flowers: number }
export type WorldApi = {
  /** Every chat is an island. The open one comes to data-slot="island", the others stay at their data-island row. */
  setIslands(islands: IslandInfo[], open: string): void
  setGate(gate: boolean): void
  setCast(actors: Actor[]): void
  hop(chat: string, person?: string): void
  send(): void
  burst(emoji: string): void
  dispose(): void
}

let world: WorldApi | null = null
let gate = true
let cast: Actor[] = []
let islands: [IslandInfo[], string] = [[], '']

export const stage: Omit<WorldApi, 'dispose'> = {
  setGate(value) { gate = value; world?.setGate(value) },
  setCast(actors) { cast = actors; world?.setCast(actors) },
  setIslands(list, open) { islands = [list, open]; world?.setIslands(list, open) },
  hop(chat, person) { world?.hop(chat, person) },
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
    world.setIslands(...islands)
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
