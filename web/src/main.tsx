import '@fontsource-variable/assistant/index.css'
import '@fontsource-variable/fredoka/wght.css'
import { StrictMode, useCallback, useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { api, ApiError, type Me } from './api'
import { Login } from './Login'
import { Messenger } from './Messenger'
import { applySky } from './sky'
import { openWorld } from './stage'
import './style.css'

function App() {
  const [me, setMe] = useState<Me | null>(null)
  const [state, setState] = useState<'loading' | 'ready' | 'failed'>('loading')

  const load = useCallback(async () => {
    try {
      setMe(await api.me())
      setState('ready')
    } catch (problem) {
      if (problem instanceof ApiError && problem.status === 401) { setMe(null); setState('ready') }
      else setState((old) => (old === 'loading' ? 'failed' : old))
    }
  }, [])
  useEffect(() => {
    load()
    const loggedOut = () => setMe(null)
    window.addEventListener('smalltalk:logged-out', loggedOut)
    return () => window.removeEventListener('smalltalk:logged-out', loggedOut)
  }, [load])

  if (state === 'loading') return null
  if (state === 'failed') {
    return <main className="failed"><p>אין חיבור לשרת</p><button className="primary" onClick={() => { setState('loading'); load() }}>ניסיון נוסף</button></main>
  }
  if (!me) return <Login onLogin={setMe} />
  return <Messenger key={me.id} me={me} onProfile={load} onLogout={() => api.logout().finally(() => setMe(null))} />
}

applySky()
setInterval(applySky, 60_000)
openWorld()
createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>)
