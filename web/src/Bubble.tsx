import { useState } from 'react'
import { fileUrl, REACTIONS, type Chat, type Me, type Message } from './api'
import { hour } from './time'

export function Bubble({ message, chat, me, readTimes, showCipher, first, onReply, onEdit, onDelete, onReact }: {
  message: Message; chat: Chat; me: Me; readTimes: Record<string, string>; showCipher: boolean; first: boolean
  onReply: () => void; onEdit: () => void; onDelete: () => void; onReact: (emoji: string) => void
}) {
  const [open, setOpen] = useState(false)
  const mine = message.senderId === me.id
  const live = !message.deleted && !message.unreadable
  const names = (ids: string[]) => ids.map((id) => chat.members.find((person) => person.id === id)?.name ?? '').filter(Boolean).join(', ')
  const emojis = [...new Set(message.reactions.map((reaction) => reaction.emoji))]
  const close = (action: () => void) => () => { setOpen(false); action() }

  return (
    <article className={`bubble ${mine ? 'mine' : 'theirs'} ${first ? 'first' : ''}`}
      onKeyDown={(event) => event.key === 'Escape' && setOpen(false)}
      onBlur={(event) => !event.currentTarget.contains(event.relatedTarget) && setOpen(false)}>
      {first && !mine && !chat.direct && <strong className="sender"><bdi>{message.senderName ?? 'משתמש לא ידוע'}</bdi></strong>}
      {message.quote && <blockquote><strong><bdi>{message.quote.senderName}</bdi></strong><p dir="auto">{message.quote.text}</p></blockquote>}
      <Content message={message} />
      {showCipher && live && (
        <p className="cipher" dir="ltr">{message.cipherText ?? <span dir="rtl">הודעה ישנה שאינה מוצפנת במסד הנתונים</span>}</p>
      )}
      <div className="meta">
        {emojis.map((emoji) => {
          const users = message.reactions.filter((reaction) => reaction.emoji === emoji).map((reaction) => reaction.userId)
          return <button key={emoji} className="reaction" title={names(users)} aria-pressed={users.includes(me.id)}
            onClick={() => onReact(emoji)}>{emoji} {users.length}</button>
        })}
        <span>{message.edited && !message.deleted && 'נערכה · '}{hour(message.time)}</span>
        {mine && live && <Ticks message={message} chat={chat} me={me} readTimes={readTimes} />}
        {live && <button className="more" aria-expanded={open} aria-label="פעולות על ההודעה" onClick={() => setOpen(!open)}>⋯</button>}
      </div>
      {open && (
        <div className="menu">
          <div>{REACTIONS.map((emoji) => <button key={emoji} onClick={close(() => onReact(emoji))} aria-label={`תגובה ${emoji}`}>{emoji}</button>)}</div>
          <button onClick={close(onReply)}>תשובה</button>
          {mine && message.editable && <button onClick={close(onEdit)}>עריכה</button>}
          {mine && <button className="danger" onClick={close(onDelete)}>מחיקה</button>}
        </div>
      )}
    </article>
  )
}

function Ticks({ message, chat, me, readTimes }: { message: Message; chat: Chat; me: Me; readTimes: Record<string, string> }) {
  const others = chat.members.filter((person) => person.id !== me.id)
  const readers = others.filter((person) => message.time && readTimes[person.id] && Date.parse(readTimes[person.id]) >= Date.parse(message.time))
  const text = readers.length === 0 ? 'נשלחה' : readers.length === others.length ? 'נקראה' : `נקראה על ידי ${readers.length}`
  return <span className={readers.length > 0 ? 'ticks read' : 'ticks'} title={readers.map((person) => person.name).join(', ')}>{text}</span>
}

function Content({ message }: { message: Message }) {
  if (message.deleted) return <p className="note">ההודעה נמחקה</p>
  if (message.unreadable) return <p className="note">לא ניתן לפענח את ההודעה</p>
  const url = fileUrl(message.id)
  switch (message.mediaType) {
    case 'IMAGE': return <a href={url} target="_blank" rel="noreferrer"><img className="photo" src={url} alt={message.fileName ?? 'תמונה'} /></a>
    case 'SOUND': return <audio controls preload="metadata" src={url} aria-label={message.fileName ?? 'הקלטה'} />
    case 'FILE': return <a className="file" href={url} download={message.fileName ?? 'file'}>⬇ <bdi>{message.fileName ?? 'קובץ'}</bdi></a>
    default: return <p className="text" dir="auto">{message.text}</p>
  }
}
