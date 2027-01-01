import { useEffect, useRef, useState, type ReactNode } from 'react'
import { api, errorText, type Chat, type Device, type Me, type Message, type Person } from './api'
import { chooseSky, SKY_CHOICES, skyChoice } from './sky'
import { Face } from './Face'
import { dayAndTime } from './time'

export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const element = useRef<HTMLDialogElement>(null)
  useEffect(() => { element.current?.showModal() }, [])
  return (
    <dialog ref={element} onClose={onClose} aria-label={title}
      onClick={(event) => event.target === element.current && onClose()}>
      <div className="dialog-body">
        <header><h2>{title}</h2><button className="icon" onClick={onClose} aria-label="סגירה">✕</button></header>
        {children}
      </div>
    </dialog>
  )
}

function useSearch<T>(words: string, search: (words: string) => Promise<T[]>) {
  const [found, setFound] = useState<T[] | null>(null)
  useEffect(() => {
    let active = true
    const timer = setTimeout(() => search(words).then((items) => active && setFound(items), () => active && setFound([])), 200)
    return () => { active = false; clearTimeout(timer) }
  }, [words])
  return found
}

/** Chooses one person for a private chat, or several people for a group. */
export function PeopleDialog({ title, action, withName, single, exclude = [], onClose, onDone }: {
  title: string; action: string; withName?: boolean; single?: boolean; exclude?: string[]
  onClose: () => void; onDone: (people: string[], name: string) => Promise<void>
}) {
  const [words, setWords] = useState('')
  const [name, setName] = useState('')
  const [chosen, setChosen] = useState<Person[]>([])
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const found = useSearch(words, api.findUsers)?.filter((person) => !exclude.includes(person.id))

  const finish = async (people: string[]) => {
    setBusy(true)
    try {
      await onDone(people, name)
      onClose()
    } catch (problem) {
      setError(errorText(problem))
      setBusy(false)
    }
  }
  const toggle = (person: Person) => single
    ? finish([person.id])
    : setChosen(chosen.some((one) => one.id === person.id)
      ? chosen.filter((one) => one.id !== person.id) : [...chosen, person])

  return (
    <Dialog title={title} onClose={onClose}>
      {withName && <label>שם הקבוצה<input value={name} maxLength={60} onChange={(e) => setName(e.target.value)} autoFocus /></label>}
      <label>חיפוש לפי שם או אימייל מלא
        <input type="search" value={words} onChange={(e) => setWords(e.target.value)} autoFocus={!withName} />
      </label>
      <ul className="people">
        {found?.map((person) => (
          <li key={person.id}>
            <button disabled={busy} onClick={() => toggle(person)} aria-pressed={single ? undefined : chosen.some((one) => one.id === person.id)}>
              <Face {...person} size={36} /><span><bdi>{person.name}</bdi>{person.bio && <small dir="auto">{person.bio}</small>}</span>
            </button>
          </li>
        ))}
        {found?.length === 0 && <li className="hint">לא נמצא אף אחד. אפשר לנסות את האימייל המלא</li>}
      </ul>
      {error && <p className="error" role="alert">{error}</p>}
      {!single && (
        <button className="primary" disabled={busy || (withName ? !name.trim() : chosen.length === 0)}
          onClick={() => finish(chosen.map((person) => person.id))}>
          {action}{chosen.length > 0 && ` (${chosen.length})`}
        </button>
      )}
    </Dialog>
  )
}

export function SearchDialog({ chat, onClose }: { chat: Chat; onClose: () => void }) {
  const [words, setWords] = useState('')
  const found = useSearch<Message>(words, (text) => text.trim() ? api.search(chat.id, text) : Promise.resolve([]))
  return (
    <Dialog title="חיפוש בצ׳אט" onClose={onClose}>
      <input type="search" aria-label="מה לחפש" placeholder="מילה או שם קובץ" value={words} autoFocus
        onChange={(e) => setWords(e.target.value)} />
      <ul className="results">
        {found?.map((message) => (
          <li key={message.id}>
            <small><bdi>{message.senderName}</bdi> · {dayAndTime(message.time)}</small>
            <p dir="auto">{message.text || message.fileName}</p>
          </li>
        ))}
        {words.trim() && found?.length === 0 && <li className="hint">לא נמצאו הודעות</li>}
      </ul>
    </Dialog>
  )
}

export function MembersDialog({ chat, me, onRemove, onClose }: {
  chat: Chat; me: Me; onRemove: (person: Person) => void; onClose: () => void
}) {
  return (
    <Dialog title={chat.members.length === 1 ? 'חבר אחד' : `${chat.members.length} חברים`} onClose={onClose}>
      <ul className="people">
        {chat.members.map((person) => (
          <li key={person.id} className="row">
            <Face {...person} size={36} /><span><bdi>{person.name}</bdi>{person.bio && <small dir="auto">{person.bio}</small>}</span>
            {chat.canManage && person.id !== me.id &&
              <button className="link danger" onClick={() => onRemove(person)}>הסרה</button>}
          </li>
        ))}
      </ul>
    </Dialog>
  )
}

export function ProfileDialog({ me, onChange, onClose, onLogout }: {
  me: Me; onChange: () => Promise<void>; onClose: () => void; onLogout: () => void
}) {
  const [name, setName] = useState(me.name)
  const [bio, setBio] = useState(me.bio)
  const [current, setCurrent] = useState('')
  const [replacement, setReplacement] = useState('')
  const [sky, setSky] = useState(skyChoice)
  const [devices, setDevices] = useState<Device[]>([])
  const [note, setNote] = useState<{ text: string; bad?: boolean } | null>(null)
  const loadDevices = () => api.devices().then(setDevices, () => undefined)
  useEffect(() => { loadDevices() }, [])

  const attempt = async (done: string, action: () => Promise<unknown>) => {
    try {
      await action()
      await onChange()
      setNote({ text: done })
    } catch (problem) {
      setNote({ text: errorText(problem), bad: true })
    }
  }

  return (
    <Dialog title="הפרופיל שלי" onClose={onClose}>
      {note && <p className={note.bad ? 'error' : 'success'} role="status">{note.text}</p>}
      <div className="picture-row">
        <Face id={me.id} hasPicture={me.hasPicture} online size={72} />
        <label className="button">בחירת תמונה
          <input type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden onChange={(e) => {
            const file = e.target.files?.[0]
            if (file) attempt('התמונה נשמרה', () => api.savePicture(file))
            e.target.value = ''
          }} />
        </label>
      </div>
      <form onSubmit={(e) => { e.preventDefault(); attempt('הפרופיל נשמר', () => api.saveProfile(name, bio)) }}>
        <label>שם מלא<input value={name} maxLength={60} required onChange={(e) => setName(e.target.value)} /></label>
        <label>כמה מילים עליי<textarea value={bio} maxLength={200} rows={2} onChange={(e) => setBio(e.target.value)} /></label>
        <button className="primary">שמירת הפרופיל</button>
      </form>
      <fieldset className="skies">
        <legend>השמיים שלי</legend>
        {SKY_CHOICES.map(([name, text]) => (
          <label key={name} data-choice={name}>
            <input type="radio" name="sky" checked={sky === name} onChange={() => { setSky(name); chooseSky(name) }} />{text}
          </label>
        ))}
      </fieldset>
      <details>
        <summary>החלפת סיסמה</summary>
        <form onSubmit={(e) => {
          e.preventDefault()
          attempt('הסיסמה הוחלפה, וכל שאר המכשירים נותקו', async () => {
            await api.changePassword(current, replacement)
            setCurrent(''); setReplacement('')
            await loadDevices()
          })
        }}>
          <label>סיסמה נוכחית<input type="password" dir="ltr" autoComplete="current-password" required value={current} onChange={(e) => setCurrent(e.target.value)} /></label>
          <label>סיסמה חדשה<input type="password" dir="ltr" autoComplete="new-password" required minLength={8} value={replacement} onChange={(e) => setReplacement(e.target.value)} /></label>
          <button className="primary">החלפת הסיסמה</button>
        </form>
      </details>
      <details>
        <summary>מכשירים מחוברים ({devices.length})</summary>
        <ul className="people">
          {devices.map((device) => (
            <li key={device.id} className="row">
              <span><span>{device.name}</span><small>{device.current ? 'המכשיר הזה' : `פעילות אחרונה: ${dayAndTime(device.lastSeen)}`}</small></span>
              {!device.current && <button className="link danger"
                onClick={() => attempt('המכשיר נותק', () => api.disconnect(device.id).then(loadDevices))}>ניתוק</button>}
            </li>
          ))}
        </ul>
      </details>
      <button className="link danger" onClick={onLogout}>יציאה מהחשבון</button>
    </Dialog>
  )
}

export function ConfirmDialog({ title, text, action, onConfirm, onClose }: {
  title: string; text: string; action: string; onConfirm: () => void; onClose: () => void
}) {
  return (
    <Dialog title={title} onClose={onClose}>
      <p>{text}</p>
      <div className="buttons">
        <button className="primary danger" onClick={() => { onClose(); onConfirm() }}>{action}</button>
        <button onClick={onClose}>ביטול</button>
      </div>
    </Dialog>
  )
}
