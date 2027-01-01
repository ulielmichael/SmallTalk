import { useEffect, useState, type FormEvent } from 'react'
import { api, errorText, type Me } from './api'
import { colorOf, Face } from './Face'
import { stage } from './stage'

export function Login({ onLogin }: { onLogin: (me: Me) => void }) {
  const [isNew, setIsNew] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [field, setField] = useState('')

  useEffect(() => { stage.setGate(true) }, [])
  // The balloons close their eyes while a password is typed.
  useEffect(() => {
    stage.setCast(['a', 'c', 'e'].map((id) => ({ id, color: colorOf(id), state: 'awake', shy: field === 'password' })))
  }, [field])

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
        <h1 data-slot="title"><span>SmallTalk</span></h1>
        <p>שיחות קטנות, עם האנשים שלך</p>
        <div className="login-cast" data-slot="cast">
          {['a', 'c', 'e'].map((id) => <Face key={id} id={id} size={110} online={field !== 'password'} />)}
        </div>
      </div>
      <form onSubmit={submit} onFocus={(event) => setField((event.target as HTMLElement).getAttribute('name') ?? '')} onBlur={() => setField('')}>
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
