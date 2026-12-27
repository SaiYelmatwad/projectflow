import { getToken, refresh } from '../api/client'

export type StreamState = 'connecting' | 'live' | 'reconnecting' | 'stopped'

/** Splits a text/event-stream buffer into complete events and the unfinished remainder. */
export function parseSse(buffer: string) {
  const blocks = buffer.replace(/\r\n/g, '\n').split('\n\n')
  const rest = blocks.pop() ?? ''
  const events = blocks.flatMap((block) => {
    const name = block.split('\n').find((line) => line.startsWith('event:'))
    return name ? [name.slice(6).trim()] : []
  })
  return { events, rest }
}

/**
 * fetch-based SSE, because EventSource cannot send an Authorization header.
 * onChange also fires on every (re)connect to recover events missed while offline.
 */
export function subscribe(url: string, onChange: () => void, onState: (s: StreamState) => void) {
  const stop = new AbortController()

  async function run() {
    let attempt = 0
    while (!stop.signal.aborted) {
      const connection = new AbortController()
      const abort = () => connection.abort()
      stop.signal.addEventListener('abort', abort)
      let idle: number | undefined
      // The server pings every 20s. Silence means the connection is dead.
      const watch = () => {
        window.clearTimeout(idle)
        idle = window.setTimeout(abort, 45_000)
      }
      try {
        watch()
        const res = await fetch(url, {
          headers: { Authorization: `Bearer ${getToken()}`, Accept: 'text/event-stream' },
          signal: connection.signal,
        })
        if (res.status === 403 || res.status === 404) break
        if (res.status === 401 && !(await refresh())) break
        if (res.ok && res.body) {
          attempt = 0
          onState('live')
          onChange()
          const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
          let buffer = ''
          for (;;) {
            const { value, done } = await reader.read()
            if (done) break
            watch()
            const parsed = parseSse(buffer + value)
            buffer = parsed.rest
            if (parsed.events.includes('workflow-changed')) onChange()
          }
        }
      } catch {
        // network error or abort: fall through to backoff
      } finally {
        window.clearTimeout(idle)
        stop.signal.removeEventListener('abort', abort)
      }
      if (stop.signal.aborted) return
      onState('reconnecting')
      // Exponential backoff with jitter, capped at 30s.
      const delay = Math.min(30_000, 1000 * 2 ** attempt++) * (0.5 + Math.random() / 2)
      await new Promise((r) => setTimeout(r, delay))
    }
    if (!stop.signal.aborted) onState('stopped')
  }

  void run()
  return () => stop.abort()
}
