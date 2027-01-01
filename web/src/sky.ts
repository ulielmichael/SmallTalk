/** The sky follows the clock, or the user's own choice. The page colours follow the sky. */
export type Sky = 'dawn' | 'day' | 'dusk' | 'night'
export type SkyChoice = Sky | 'auto'
export const SKY_CHOICES: [SkyChoice, string][] = [
  ['auto', 'לפי השעה'], ['dawn', 'זריחה'], ['day', 'יום'], ['dusk', 'שקיעה'], ['night', 'לילה'],
]
const KEY = 'smalltalk-sky'

export function skyChoice(): SkyChoice {
  const saved = localStorage.getItem(KEY)
  return SKY_CHOICES.find(([name]) => name === saved)?.[0] ?? 'auto'
}

export function currentSky(): Sky {
  const choice = skyChoice()
  if (choice !== 'auto') return choice
  const hour = new Date().getHours()
  return hour < 5 || hour >= 20 ? 'night' : hour < 8 ? 'dawn' : hour < 17 ? 'day' : 'dusk'
}

export function chooseSky(choice: SkyChoice) {
  localStorage.setItem(KEY, choice)
  applySky()
}

export function applySky() {
  const sky = currentSky()
  if (document.documentElement.dataset.sky === sky) return
  document.documentElement.dataset.sky = sky
  window.dispatchEvent(new Event('smalltalk:sky'))
}
