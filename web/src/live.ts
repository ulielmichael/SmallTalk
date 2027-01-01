import { useEffect, useRef, useState } from 'react'
import type { LiveEvent } from './api'

const LOGGED_OUT = 4401

/** Keeps one live connection to the server, and reconnects with growing pauses. */
export function useLive(onEvent: (event: LiveEvent) => void, onConnect: () => void) {
  const [connected, setConnected] = useState(true)
  const socket = useRef<WebSocket | null>(null)
  const handlers = useRef({ onEvent, onConnect })
  handlers.current = { onEvent, onConnect }

  useEffect(() => {
    let stopped = false
    let attempts = 0
    let retry = 0

    const connect = () => {
      const current = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/api/live`)
      socket.current = current
      current.onopen = () => {
        attempts = 0
        setConnected(true)
        handlers.current.onConnect() // events may have been missed while disconnected
      }
      current.onmessage = (message) => handlers.current.onEvent(JSON.parse(message.data))
      current.onclose = (closed) => {
        if (stopped) return
        if (closed.code === LOGGED_OUT) {
          window.dispatchEvent(new Event('smalltalk:logged-out'))
          return
        }
        setConnected(false)
        retry = window.setTimeout(connect, Math.min(15_000, 500 * 2 ** attempts++) * (0.7 + Math.random() * 0.6))
      }
    }
    connect()
    const ping = window.setInterval(() => send({ type: 'ping' }), 25_000)
    return () => {
      stopped = true
      clearTimeout(retry)
      clearInterval(ping)
      socket.current?.close()
    }
  }, [])

  const send = (data: object) => {
    if (socket.current?.readyState === WebSocket.OPEN) socket.current.send(JSON.stringify(data))
  }
  return { connected, sendTyping: (chatId: string) => send({ type: 'typing', chatId }) }
}
