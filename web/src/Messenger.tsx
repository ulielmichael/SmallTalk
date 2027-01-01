import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { api, ApiError, errorText, pictureUrl, type Chat, type LiveEvent, type Me, type Message, type MessagePage } from './api'
import { Bubble } from './Bubble'
import { Composer } from './Composer'
import { ConfirmDialog, MembersDialog, PeopleDialog, ProfileDialog, SearchDialog } from './Dialogs'
import { colorOf, Face, GroupFace } from './Face'
import { useLive } from './live'
import { stage, type Actor, type IslandInfo, type Weather } from './stage'
import { day, hour } from './time'

const PAGE = 40
const HOME = 'home'
type Open = 'chat' | 'group' | 'add' | 'members' | 'search' | 'profile' | null
type Question = { title: string; text: string; action: string; run: () => Promise<unknown> }

export function Messenger({ me, onProfile, onLogout }: { me: Me; onProfile: () => Promise<void>; onLogout: () => void }) {
  const [chats, setChats] = useState<Chat[] | null>(null)
  const [chatId, setChatId] = useState<string | null>(null)
  const [page, setPage] = useState<MessagePage | null>(null)
  const [limit, setLimit] = useState(PAGE)
  const [typing, setTyping] = useState<Record<string, string>>({}) // chat id -> user id
  const [open, setOpen] = useState<Open>(null)
  const [question, setQuestion] = useState<Question | null>(null)
  const [reply, setReply] = useState<Message | null>(null)
  const [editing, setEditing] = useState<Message | null>(null)
  const [showCipher, setShowCipher] = useState(false)
  const [notice, setNotice] = useState('')
  const typingTimers = useRef<Record<string, number>>({})
  const chatsRequest = useRef(0)
  const pageRequest = useRef(0)

  const chat = chats?.find((one) => one.id === chatId) ?? null
  const unread = chats?.reduce((sum, one) => sum + one.unread, 0) ?? 0
  useEffect(() => { document.title = unread ? `(${unread}) SmallTalk` : 'SmallTalk' }, [unread])
  useEffect(() => {
    if (!notice) return
    const timer = setTimeout(() => setNotice(''), 5000)
    return () => clearTimeout(timer)
  }, [notice])

  // Answers can arrive out of order, so only the answer to the newest request counts.
  const loadChats = useCallback(async () => {
    const number = ++chatsRequest.current
    const list = await api.chats().catch(() => null)
    if (list && number === chatsRequest.current) setChats(list)
  }, [])
  const loadMessages = useCallback(async () => {
    if (!chatId) return
    const number = ++pageRequest.current
    try {
      const answer = await api.messages(chatId, limit)
      if (number !== pageRequest.current) return
      setPage(answer)
      if (!document.hidden) { await api.markRead(chatId) }
    } catch (problem) {
      if (number !== pageRequest.current) return
      if (problem instanceof ApiError && problem.status === 403) setChatId(null)
      else setNotice(errorText(problem))
    }
  }, [chatId, limit])

  useEffect(() => { loadChats() }, [loadChats])
  useEffect(() => { loadMessages() }, [loadMessages])
  useEffect(() => {
    const visible = () => { if (!document.hidden) { loadMessages(); loadChats() } }
    document.addEventListener('visibilitychange', visible)
    return () => document.removeEventListener('visibilitychange', visible)
  }, [loadMessages, loadChats])

  const stopTyping = (id: string) => setTyping(({ [id]: _, ...rest }) => rest)
  const live = useLive((event: LiveEvent) => {
    const isOpen = event.chatId === chatId
    if (event.type === 'TYPING' && event.chatId && event.userId && event.userId !== me.id) {
      const id = event.chatId
      setTyping((old) => ({ ...old, [id]: event.userId! }))
      clearTimeout(typingTimers.current[id])
      typingTimers.current[id] = window.setTimeout(() => stopTyping(id), 4000)
      return
    }
    if (event.type === 'NEW_MESSAGE' && event.chatId) stopTyping(event.chatId)
    if (event.type === 'NEW_MESSAGE' && event.chatId && event.userId && event.userId !== me.id) stage.hop(event.chatId, isOpen ? event.userId : undefined)
    if (isOpen && ['NEW_MESSAGE', 'MESSAGE_CHANGED', 'READ'].includes(event.type)) loadMessages()
    if (event.type !== 'MESSAGE_CHANGED' && (event.type !== 'READ' || event.userId === me.id)) loadChats()
  }, () => { loadChats(); loadMessages() })

  // In the 3D scene every chat is an island. Without an open chat, the user's own island is in the middle.
  useEffect(() => { stage.setGate(false); stage.setCast([]) }, [])
  const islands: IslandInfo[] = [
    { id: HOME, people: [{ id: me.id, color: colorOf(me.id), state: 'awake' }], weather: 'sun', flowers: 12 },
    ...(chats ?? []).map((one) => ({
      id: one.id, people: castOf(one, me, typing[one.id]), weather: weatherOf(one, me, typing[one.id]),
      flowers: one.id === chatId ? page?.messages.length ?? 0 : 0,
    })),
  ]
  const islandsKey = JSON.stringify(islands)
  useEffect(() => { stage.setIslands(JSON.parse(islandsKey), chat?.id ?? HOME) }, [islandsKey, chat?.id])

  const show = (id: string | null) => {
    if (id === chatId) return
    setPage(null); setLimit(PAGE); setReply(null); setEditing(null); setChatId(id)
  }
  const attempt = async (action: () => Promise<unknown>) => {
    try { await action(); return true } catch (problem) { setNotice(errorText(problem)); return false }
  }
  const openNew = async (created: Promise<{ id: string }>) => { const { id } = await created; await loadChats(); show(id) }

  return (
    <div className={chat ? 'messenger in-chat' : 'messenger'}>
      <aside>
        <header>
          <h1>SmallTalk</h1>
          <button className="me" onClick={() => setOpen('profile')} aria-label={`הפרופיל שלי: ${me.name}`}>
            <Face id={me.id} hasPicture={me.hasPicture} online={live.connected} size={40} />
          </button>
        </header>
        <div className="new">
          <button className="primary" onClick={() => setOpen('chat')}>שיחה חדשה</button>
          <button onClick={() => setOpen('group')}>קבוצה חדשה</button>
        </div>
        <nav aria-label="צ׳אטים">
          {chats?.length === 0 && <p className="hint">עוד אין כאן שיחות. אפשר להתחיל אחת עם ״שיחה חדשה״</p>}
          {chats?.map((one) => <ChatRow key={one.id} chat={one} me={me} current={one.id === chatId} typing={typing[one.id]} onOpen={() => show(one.id)} />)}
        </nav>
      </aside>

      <main>
        {!live.connected && <p className="offline" role="status">החיבור נותק. מתחברים מחדש…</p>}
        {!chat
          ? <div className="empty"><div className="stand" data-slot="island"><Face id={me.id} online hasPicture={me.hasPicture} size={150} /></div><p>עם מי מדברים?</p></div>
          : <div className="chat">
              <div className="stand" data-slot="island" title={WEATHER[weatherOf(chat, me, typing[chat.id])]}><ChatFace chat={chat} me={me} typing={typing[chat.id]} /></div>
              <section className="talk" aria-label={titleOf(chat, me)}>
              <ChatHeader chat={chat} me={me} typing={typing[chat.id]} showCipher={showCipher} onBack={() => show(null)}
                onOpen={setOpen} onCipher={() => setShowCipher(!showCipher)}
                onBlock={() => attempt(() => api.setBlocked(chat.id, !chat.blocked).then(loadChats))}
                onLeave={() => setQuestion({
                  title: 'לעזוב את הקבוצה?', text: 'לא יהיה לך יותר גישה להודעות שלה.', action: 'עזיבה',
                  run: () => api.removeMember(chat.id, me.id),
                })} />
              <MessageList key={chat.id} page={page} chat={chat} me={me} showCipher={showCipher}
                onOlder={() => setLimit(limit + PAGE)}
                onReply={(message) => { setEditing(null); setReply(message) }}
                onEdit={(message) => { setReply(null); setEditing(message) }}
                onReact={async (message, emoji) => {
                  const isNew = !message.reactions.some((one) => one.userId === me.id && one.emoji === emoji)
                  if (await attempt(() => api.react(message.id, emoji)) && isNew) stage.burst(emoji)
                }}
                onDelete={(message) => setQuestion({
                  title: 'למחוק את ההודעה?', text: 'היא תימחק אצל כל מי שנמצא בצ׳אט.', action: 'מחיקה',
                  run: () => api.remove(message.id),
                })} />
              <Composer key={`write-${chat.id}`} reply={reply} editing={editing} onError={setNotice}
                onCancel={() => { setReply(null); setEditing(null) }}
                onTyping={() => live.sendTyping(chat.id)}
                onFile={async (file) => {
                  const done = await attempt(() => api.sendFile(chat.id, file))
                  if (done) stage.send()
                  return done
                }}
                onText={async (text) => {
                  const done = await attempt(() => editing ? api.edit(editing.id, text) : api.send(chat.id, text, reply?.id ?? null))
                  if (done && !editing) stage.send()
                  if (done) { setReply(null); setEditing(null) }
                  return done
                }} />
              </section>
            </div>}
      </main>

      {notice && <p className="notice" role="alert">{notice}</p>}
      {open === 'chat' && <PeopleDialog single title="שיחה חדשה" action="" onClose={() => setOpen(null)}
        onDone={([person]) => openNew(api.openDirect(person))} />}
      {open === 'group' && <PeopleDialog withName title="קבוצה חדשה" action="יצירת הקבוצה" onClose={() => setOpen(null)}
        onDone={(people, name) => openNew(api.createGroup(name, people))} />}
      {open === 'add' && chat && <PeopleDialog title="הוספת חברים" action="הוספה" exclude={chat.members.map((one) => one.id)}
        onClose={() => setOpen(null)} onDone={(people) => api.addMembers(chat.id, people)} />}
      {open === 'members' && chat && <MembersDialog chat={chat} me={me} onClose={() => setOpen(null)}
        onRemove={(person) => setQuestion({
          title: `להסיר את ${person.name}?`, text: 'ההודעות שכבר נשלחו יישארו בקבוצה.', action: 'הסרה',
          run: () => api.removeMember(chat.id, person.id),
        })} />}
      {open === 'search' && chat && <SearchDialog chat={chat} onClose={() => setOpen(null)} />}
      {open === 'profile' && <ProfileDialog me={me} onChange={onProfile} onClose={() => setOpen(null)} onLogout={onLogout} />}
      {question && <ConfirmDialog {...question} onClose={() => setQuestion(null)} onConfirm={() => attempt(question.run)} />}
    </div>
  )
}

const otherOf = (chat: Chat, me: Me) => chat.members.find((person) => person.id !== me.id)
/** Everyone in the chat but the user, up to six people. */
function castOf(chat: Chat, me: Me, typing?: string): Actor[] {
  const others = chat.members.filter((person) => person.id !== me.id)
  return (others.length ? others : chat.members)
    .toSorted((a, b) => Number(b.online) - Number(a.online)).slice(0, 6)
    .map(({ id, online }) => ({ id, color: colorOf(id), state: typing === id ? 'typing' : online ? 'awake' : 'asleep' }))
}

const WEEK = 7 * 24 * 60 * 60 * 1000
/** Wind: someone is typing. Rain: messages wait for the user, and many of them make a storm. Snow: a week of silence. */
function weatherOf(chat: Chat, me: Me, typing?: string): Weather {
  if (typing) return 'wind'
  if (chat.unread > 0) return chat.unread >= 5 ? 'storm' : 'rain'
  if (chat.lastMessageAt && Date.now() - Date.parse(chat.lastMessageAt) > WEEK) return 'snow'
  return chat.members.some((person) => person.id !== me.id && person.online) ? 'sun' : 'night'
}
const WEATHER: Record<Weather, string> = {
  sun: 'שמש: יש כאן מישהו עכשיו', wind: 'רוח: מישהו מקליד', rain: 'גשם: מחכים לתשובה ממך', storm: 'סערה: הרבה הודעות מחכות לך',
  night: 'לילה: אף אחד לא כאן כרגע', snow: 'שלג: לא דיברתם יותר משבוע',
}
const titleOf = (chat: Chat, me: Me) => chat.direct ? otherOf(chat, me)?.name ?? 'משתמש לא ידוע' : chat.name

function ChatFace({ chat, me, typing }: { chat: Chat; me: Me; typing?: string }) {
  const other = otherOf(chat, me)
  return chat.direct && other ? <Face {...other} typing={typing === other.id} /> : <GroupFace ids={chat.members.map((one) => one.id)} />
}

/** The 3D people have no photos, so a photo stands beside the name. */
function Photo({ chat, me }: { chat: Chat; me: Me }) {
  const other = chat.direct && otherOf(chat, me)
  return other && other.hasPicture ? <img className="photo-of" src={pictureUrl(other.id)} alt="" /> : null
}

function statusOf(chat: Chat, me: Me, typing?: string) {
  if (typing) {
    const name = chat.members.find((person) => person.id === typing)?.name
    return chat.direct || !name ? 'בהקלדה…' : `${name}: בהקלדה…`
  }
  if (chat.direct) return otherOf(chat, me)?.online ? 'כאן עכשיו' : otherOf(chat, me)?.bio || 'לא כאן כרגע'
  const online = chat.members.filter((person) => person.online).length
  if (chat.members.length === 1) return 'רק אני כאן'
  return `${chat.members.length} חברים, ${online} כאן עכשיו`
}

function ChatRow({ chat, me, current, typing, onOpen }: { chat: Chat; me: Me; current: boolean; typing?: string; onOpen: () => void }) {
  const time = chat.lastMessageAt && (day(chat.lastMessageAt) === 'היום' ? hour(chat.lastMessageAt) : day(chat.lastMessageAt))
  const status = !typing && chat.unread > 0 ? 'מחכים לתשובה ממך' : statusOf(chat, me, typing)
  return (
    <button className="chat-row" aria-current={current || undefined} onClick={onOpen}>
      <span className="isle" data-island={current ? undefined : chat.id} title={WEATHER[weatherOf(chat, me, typing)]}><ChatFace chat={chat} me={me} typing={typing} /></span>
      <span className="sign">
        <Photo chat={chat} me={me} />
        <span className="names"><bdi>{titleOf(chat, me)}</bdi><small className={typing ? 'typing-text' : ''}><bdi>{status}</bdi></small></span>
        <span className="side"><small>{time}</small>{chat.unread > 0 && <span className="unread" aria-label={`${chat.unread} שלא נקראו`}>{chat.unread > 99 ? '99+' : chat.unread}</span>}</span>
      </span>
    </button>
  )
}

function ChatHeader({ chat, me, typing, showCipher, onBack, onOpen, onCipher, onBlock, onLeave }: {
  chat: Chat; me: Me; typing?: string; showCipher: boolean; onBack: () => void; onOpen: (open: Open) => void
  onCipher: () => void; onBlock: () => void; onLeave: () => void
}) {
  const [menu, setMenu] = useState(false)
  const item = (text: string, action: () => void, danger = false) =>
    <button className={danger ? 'danger' : ''} onClick={() => { setMenu(false); action() }}>{text}</button>
  return (
    <header className="chat-header">
      <button className="icon back" onClick={onBack} aria-label="חזרה לצ׳אטים">→</button>
      <Photo chat={chat} me={me} />
      <div className="names">
        <h2><bdi>{titleOf(chat, me)}</bdi></h2>
        <small className={typing ? 'typing-text' : ''} aria-live="polite"><bdi>{statusOf(chat, me, typing)}</bdi></small>
      </div>
      <div className="options" onKeyDown={(event) => event.key === 'Escape' && setMenu(false)}
        onBlur={(event) => !event.currentTarget.contains(event.relatedTarget) && setMenu(false)}>
        <button className="icon" aria-expanded={menu} aria-label="אפשרויות הצ׳אט" onClick={() => setMenu(!menu)}>⋮</button>
        {menu && (
          <div className="menu">
            {item('חיפוש בצ׳אט', () => onOpen('search'))}
            {!chat.direct && item('חברי הקבוצה', () => onOpen('members'))}
            {chat.canManage && item('הוספת חברים', () => onOpen('add'))}
            {item(showCipher ? 'הסתרת ההצפנה' : 'הצגת ההצפנה', onCipher)}
            {chat.direct ? item(chat.blocked ? 'ביטול החסימה' : 'חסימה', onBlock, !chat.blocked) : item('עזיבת הקבוצה', onLeave, true)}
          </div>
        )}
      </div>
    </header>
  )
}

function MessageList({ page, chat, me, showCipher, onOlder, onReply, onEdit, onDelete, onReact }: {
  page: MessagePage | null; chat: Chat; me: Me; showCipher: boolean; onOlder: () => void
  onReply: (message: Message) => void; onEdit: (message: Message) => void; onDelete: (message: Message) => void
  onReact: (message: Message, emoji: string) => void
}) {
  const list = useRef<HTMLDivElement>(null)
  const atEnd = useRef(true)
  const before = useRef({ first: '', last: '', height: 0 })
  const messages = page?.messages ?? []
  // Only messages that arrive while the chat is open inflate. Old ones are simply there.
  const known = useRef({ ids: new Set<string>(), fresh: new Set<string>(), loaded: false })
  if (page) {
    const { ids, fresh } = known.current
    const lastKnown = messages.findLastIndex((message) => ids.has(message.id))
    messages.forEach((message, index) => {
      if (known.current.loaded && index > lastKnown && !ids.has(message.id)) fresh.add(message.id)
    })
    messages.forEach((message) => ids.add(message.id))
    known.current.loaded = true
  }

  // New messages keep the end in view, unless the user is reading older ones. Older messages
  // that are added above must not move what the user is looking at.
  useLayoutEffect(() => {
    const element = list.current
    if (!element || messages.length === 0) return
    const first = messages[0].id
    const last = messages[messages.length - 1]
    if (before.current.first && before.current.first !== first && before.current.last === last.id) {
      element.scrollTop += element.scrollHeight - before.current.height
    } else if (atEnd.current || (last.senderId === me.id && last.id !== before.current.last)) {
      element.scrollTop = element.scrollHeight
    }
    before.current = { first, last: last.id, height: element.scrollHeight }
  }, [page])

  return (
    <div className="messages" ref={list} role="log" tabIndex={0} aria-label="הודעות"
      onScroll={(event) => { const box = event.currentTarget; atEnd.current = box.scrollHeight - box.scrollTop - box.clientHeight < 80 }}
      onLoadCapture={() => { if (atEnd.current && list.current) list.current.scrollTop = list.current.scrollHeight }}>
      {page?.hasOlder && <button className="older" onClick={onOlder}>הודעות קודמות</button>}
      {page && messages.length === 0 && <p className="hint center">השיחה ריקה. הגיע הזמן לומר שלום</p>}
      {messages.map((message, index) => {
        const previous = messages[index - 1]
        const newDay = day(previous?.time ?? null) !== day(message.time)
        return (
          <div key={message.id} className={known.current.fresh.has(message.id) ? 'line fresh' : 'line'}>
            {newDay && <p className="day">{day(message.time)}</p>}
            <Bubble message={message} chat={chat} me={me} readTimes={page!.readTimes} showCipher={showCipher}
              first={newDay || previous?.senderId !== message.senderId}
              onReply={() => onReply(message)} onEdit={() => onEdit(message)} onDelete={() => onDelete(message)}
              onReact={(emoji) => onReact(message, emoji)} />
          </div>
        )
      })}
    </div>
  )
}
