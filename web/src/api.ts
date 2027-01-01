export type Me = { id: string; name: string; email: string; bio: string; hasPicture: boolean }
export type Person = { id: string; name: string; bio: string; hasPicture: boolean; online: boolean }
export type Chat = {
  id: string; name: string; direct: boolean; members: Person[]; canManage: boolean; blocked: boolean
  unread: number; lastMessageAt: string | null
}
export type Message = {
  id: string; senderId: string | null; senderName: string | null; time: string | null; text: string
  mediaType: 'IMAGE' | 'SOUND' | 'FILE' | null; fileName: string | null; cipherText: string | null
  deleted: boolean; unreadable: boolean; edited: boolean; editable: boolean
  quote: { senderId: string | null; senderName: string | null; text: string } | null
  reactions: { userId: string; emoji: string }[]
}
export type MessagePage = { messages: Message[]; hasOlder: boolean; readTimes: Record<string, string> }
export type Device = { id: string; name: string; lastSeen: string; current: boolean }
export type LiveEvent = {
  type: 'NEW_MESSAGE' | 'MESSAGE_CHANGED' | 'READ' | 'TYPING' | 'CHATS_CHANGED' | 'PRESENCE'
  chatId: string | null; messageId: string | null; userId: string | null
}

export const REACTIONS = ['👍', '❤️', '😂', '😮', '😢', '🙏']
export const MAX_FILE_BYTES = 12 * 1024 * 1024

export class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message) }
}

// The server answers in English. These are the errors a person can run into here.
const HEBREW: Record<string, string> = {
  'Wrong email or password': 'האימייל או הסיסמה שגויים',
  'Too many attempts. Please try again in a minute': 'יותר מדי ניסיונות. אפשר לנסות שוב בעוד דקה',
  'Email already registered': 'כבר קיים חשבון עם האימייל הזה',
  'Please enter a valid email address': 'כתובת האימייל אינה תקינה',
  'Please enter your full name (up to 60 characters)': 'צריך למלא שם, עד 60 תווים',
  'Password must have at least 8 characters': 'הסיסמה צריכה להכיל לפחות 8 תווים',
  'Password is too long': 'הסיסמה ארוכה מדי',
  'The current password is wrong': 'הסיסמה הנוכחית שגויה',
  'You cannot send messages in this chat': 'אי אפשר לשלוח הודעות בצ׳אט הזה, כי אחד הצדדים חסם את השני',
  'You are not a member of this chat': 'הצ׳אט הזה כבר לא פתוח בפניך',
  'Group name must have 1 to 60 characters': 'שם הקבוצה צריך להכיל בין תו אחד ל-60 תווים',
  'The file is too large': 'הקובץ גדול מדי. אפשר לשלוח עד 12 מ״ב',
  'The file is empty or larger than 12 MB': 'הקובץ ריק או גדול מ-12 מ״ב',
  'The message is too long (up to 5000 characters)': 'ההודעה ארוכה מדי. אפשר לכתוב עד 5,000 תווים',
  'Please choose a PNG, JPEG, GIF or WebP picture of up to 2 MB': 'אפשר להעלות תמונת PNG, JPEG, GIF או WebP עד 2 מ״ב',
}

export function errorText(error: unknown): string {
  if (error instanceof ApiError) return HEBREW[error.message] ?? 'הפעולה לא הצליחה. אפשר לנסות שוב'
  return 'אין חיבור לשרת. כדאי לבדוק את הרשת ולנסות שוב'
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { 'X-SmallTalk-Client': 'web' }
  const isForm = body instanceof FormData
  if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  const response = await fetch('/api' + path, {
    method, headers, body: body === undefined ? undefined : isForm ? body : JSON.stringify(body),
  })
  if (!response.ok) {
    const answer = await response.json().catch(() => ({}))
    if (response.status === 401 && !path.startsWith('/auth/')) window.dispatchEvent(new Event('smalltalk:logged-out'))
    throw new ApiError(answer.error ?? '', response.status)
  }
  return response.status === 204 ? (undefined as T) : response.json()
}

const id = encodeURIComponent
const form = (file: File) => { const data = new FormData(); data.append('file', file); return data }

export const api = {
  me: () => request<Me>('GET', '/me'),
  login: (email: string, password: string) => request<Me>('POST', '/auth/login', { email, password }),
  register: (fullName: string, email: string, password: string) =>
    request<Me>('POST', '/auth/register', { fullName, email, password }),
  logout: () => request<void>('POST', '/auth/logout'),
  saveProfile: (name: string, bio: string) => request<Me>('PUT', '/me', { name, bio }),
  changePassword: (current: string, replacement: string) => request<void>('PUT', '/me/password', { current, replacement }),
  savePicture: (file: File) => request<void>('POST', '/me/picture', form(file)),
  devices: () => request<Device[]>('GET', '/me/devices'),
  disconnect: (device: string) => request<void>('DELETE', `/me/devices/${id(device)}`),
  findUsers: (query: string) => request<Person[]>('GET', `/users?query=${id(query)}`),
  chats: () => request<Chat[]>('GET', '/chats'),
  createGroup: (name: string, members: string[]) => request<{ id: string }>('POST', '/chats', { name, members }),
  openDirect: (userId: string) => request<{ id: string }>('POST', '/chats/direct', { userId }),
  addMembers: (chat: string, members: string[]) => request<void>('POST', `/chats/${id(chat)}/members`, { members }),
  removeMember: (chat: string, user: string) => request<void>('DELETE', `/chats/${id(chat)}/members/${id(user)}`),
  setBlocked: (chat: string, blocked: boolean) => request<void>(blocked ? 'PUT' : 'DELETE', `/chats/${id(chat)}/block`),
  messages: (chat: string, limit: number) => request<MessagePage>('GET', `/chats/${id(chat)}/messages?limit=${limit}`),
  search: (chat: string, query: string) => request<Message[]>('GET', `/chats/${id(chat)}/search?query=${id(query)}`),
  send: (chat: string, text: string, replyTo: string | null) =>
    request<void>('POST', `/chats/${id(chat)}/messages`, { text, replyTo }),
  sendFile: (chat: string, file: File) => request<void>('POST', `/chats/${id(chat)}/files`, form(file)),
  markRead: (chat: string) => request<void>('POST', `/chats/${id(chat)}/read`),
  edit: (message: string, text: string) => request<void>('PUT', `/messages/${id(message)}`, { text }),
  remove: (message: string) => request<void>('DELETE', `/messages/${id(message)}`),
  react: (message: string, emoji: string) => request<void>('PUT', `/messages/${id(message)}/reaction`, { emoji }),
}

export const fileUrl = (message: string) => `/api/messages/${id(message)}/file`
export const pictureUrl = (user: string) => `/api/users/${id(user)}/picture`
