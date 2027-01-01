const time = new Intl.DateTimeFormat('he-IL', { hour: '2-digit', minute: '2-digit' })
const date = new Intl.DateTimeFormat('he-IL', { day: 'numeric', month: 'long', year: 'numeric' })

export const hour = (value: string | null) => (value ? time.format(new Date(value)) : '')

export function day(value: string | null): string {
  if (!value) return ''
  const then = new Date(value)
  const today = new Date()
  const yesterday = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 1)
  if (then.toDateString() === today.toDateString()) return 'היום'
  if (then.toDateString() === yesterday.toDateString()) return 'אתמול'
  return date.format(then)
}

export const dayAndTime = (value: string | null) => (value ? `${day(value)}, ${hour(value)}` : '')
