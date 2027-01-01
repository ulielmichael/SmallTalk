import { useEffect, useRef, useState } from 'react'
import { MAX_FILE_BYTES, type Message } from './api'

/** The writing area: text, files, and voice recording. */
export function Composer({ reply, editing, onCancel, onText, onFile, onTyping, onError }: {
  reply: Message | null; editing: Message | null; onCancel: () => void
  onText: (text: string) => Promise<boolean>; onFile: (file: File) => Promise<boolean>
  onTyping: () => void; onError: (text: string) => void
}) {
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [recording, setRecording] = useState<{ recorder: MediaRecorder; since: number } | null>(null)
  const [now, setNow] = useState(0)
  const area = useRef<HTMLTextAreaElement>(null)
  const lastTyping = useRef(0)
  const keep = useRef(false)

  useEffect(() => { if (editing) setText(editing.text) }, [editing])
  useEffect(() => { if (reply || editing) area.current?.focus() }, [reply, editing])
  useEffect(() => {
    if (!area.current) return
    area.current.style.height = 'auto'
    area.current.style.height = `${Math.min(area.current.scrollHeight, 160)}px`
  }, [text, recording])
  useEffect(() => {
    if (!recording) return
    const timer = setInterval(() => setNow(Date.now()), 500)
    return () => { clearInterval(timer); keep.current = false; if (recording.recorder.state !== 'inactive') recording.recorder.stop() }
  }, [recording])

  const submit = async () => {
    if (!text.trim() || busy) return
    setBusy(true)
    if (await onText(text)) setText('') // on failure the text stays, so nothing is lost
    setBusy(false)
    area.current?.focus()
  }

  const sendFile = async (file: File | undefined) => {
    if (!file) return
    if (file.size > MAX_FILE_BYTES) return onError('הקובץ גדול מדי. אפשר לשלוח עד 12 מ״ב')
    setBusy(true)
    await onFile(file)
    setBusy(false)
  }

  const record = async () => {
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
      const type = ['audio/webm', 'audio/mp4'].find((one) => MediaRecorder.isTypeSupported(one))
      const recorder = new MediaRecorder(stream, type ? { mimeType: type } : undefined)
      const parts: Blob[] = []
      recorder.ondataavailable = (event) => parts.push(event.data)
      recorder.onstop = () => {
        stream.getTracks().forEach((track) => track.stop())
        setRecording(null)
        if (!keep.current) return
        const mime = recorder.mimeType.split(';')[0]
        sendFile(new File(parts, `הודעה קולית.${mime === 'audio/mp4' ? 'm4a' : 'webm'}`, { type: mime }))
      }
      keep.current = false
      recorder.start()
      setNow(Date.now())
      setRecording({ recorder, since: Date.now() })
    } catch {
      onError('אין גישה למיקרופון. אפשר לאשר אותה בהגדרות הדפדפן')
    }
  }
  const stop = (send: boolean) => { keep.current = send; recording?.recorder.stop() }
  const cancel = () => { if (editing) setText(''); onCancel() }

  const context = editing ? 'עריכת הודעה' : reply ? `תשובה אל ${reply.senderName ?? ''}` : ''
  const seconds = recording ? Math.max(0, Math.floor((now - recording.since) / 1000)) : 0
  return (
    <footer className="composer">
      {context && (
        <div className="context">
          <span><strong>{context}</strong><bdi>{(editing ?? reply)?.text || (editing ?? reply)?.fileName}</bdi></span>
          <button className="icon" onClick={cancel} aria-label="ביטול">✕</button>
        </div>
      )}
      {recording
        ? <div className="writing">
            <button className="link danger" onClick={() => stop(false)}>מחיקה</button>
            <span className="recording" role="timer">{Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</span>
            <button className="send" onClick={() => stop(true)}>שליחה</button>
          </div>
        : <div className="writing">
            <label className="icon" title="צירוף קובץ">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg>
              <input type="file" aria-label="צירוף קובץ" disabled={busy} onChange={(e) => { sendFile(e.target.files?.[0]); e.target.value = '' }} />
            </label>
            <textarea ref={area} rows={1} dir="auto" value={text} maxLength={5000} placeholder="מה חדש?" aria-label="הודעה"
              onChange={(event) => {
                setText(event.target.value)
                if (Date.now() - lastTyping.current > 2000) { lastTyping.current = Date.now(); onTyping() }
              }}
              onPaste={(event) => { const file = event.clipboardData.files[0]; if (file) { event.preventDefault(); sendFile(file) } }}
              onKeyDown={(event) => {
                if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) { event.preventDefault(); submit() }
                if (event.key === 'Escape') cancel()
              }} />
            {text.trim() || editing
              ? <button className="send" disabled={busy} onClick={submit}>{editing ? 'שמירה' : 'שליחה'}</button>
              : <button className="icon" disabled={busy} onClick={record} aria-label="הקלטת הודעה קולית" title="הקלטת הודעה קולית">
                  <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4a2.500 2.500 0 0 1 2.500 2.500v5a2.500 2.500 0 0 1-5 0v-5A2.500 2.500 0 0 1 12 4zM6.500 11.500a5.500 5.500 0 0 0 11 0M12 17v3" /></svg>
                </button>}
          </div>}
    </footer>
  )
}
