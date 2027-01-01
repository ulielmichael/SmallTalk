import { useState, type FormEvent } from 'react'
import { api, errorText, type Me } from './api'
import { Face } from './Face'

export function Login({ onLogin }: { onLogin: (me: Me) => void }) {
  const [isNew, setIsNew] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [typing, setTyping] = useState(false)

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const text = (name: string) => String(values.get(name) ?? '')
    setBusy(true)
    setError('')
    try {
      onLogin(isNew
        ? await api.register(text('name'), text('email'), text('password'))
        : await api.login(text('email'), text('password')))
    } catch (problem) {
      setError(errorText(problem))
      setBusy(false)
    }
  }

  return (
    <main className="login">
      <div className="login-talk">
        <Face id="c" size={112} online typing={typing} />
        <Face id="a" size={168} online typing={typing} />
        <h1>SmallTalk</h1>
        <p>שיחות קטנות, עם האנשים שלך</p>
      </div>
      <form onSubmit={submit} onFocus={() => setTyping(true)} onBlur={() => setTyping(false)}>
        <h2>{isNew ? 'חשבון חדש' : 'כניסה'}</h2>
        {isNew && <label>שם מלא<input name="name" autoComplete="name" maxLength={60} required /></label>}
        <label>אימייל<input name="email" type="email" dir="ltr" autoComplete="email" required /></label>
        <label>סיסמה
          <input name="password" type="password" dir="ltr" required minLength={isNew ? 8 : undefined}
            autoComplete={isNew ? 'new-password' : 'current-password'} />
          {isNew && <small>לפחות 8 תווים</small>}
        </label>
        {error && <p className="error" role="alert">{error}</p>}
        <button className="primary" disabled={busy}>{isNew ? 'פתיחת חשבון' : 'כניסה'}</button>
        <button type="button" className="link" onClick={() => { setIsNew(!isNew); setError('') }}>
          {isNew ? 'כבר יש לי חשבון' : 'אין לי עדיין חשבון'}
        </button>
      </form>
    </main>
  )
}
