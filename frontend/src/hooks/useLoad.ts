import { useCallback, useEffect, useRef, useState } from 'react'

/** Loads data, keeps the last good value during reloads, and ignores out-of-order responses. */
export function useLoad<T>(load: () => Promise<T>, key: string) {
  const [state, setState] = useState<{ key: string; data?: T; error?: string }>({ key })
  const latest = useRef(0)
  const loader = useRef(load)
  loader.current = load

  const reload = useCallback(async () => {
    const id = ++latest.current
    try {
      const data = await loader.current()
      if (id === latest.current) setState({ key, data })
    } catch (e) {
      if (id === latest.current)
        setState((s) => ({ key, data: s.key === key ? s.data : undefined, error: (e as Error).message }))
    }
  }, [key])

  useEffect(() => {
    void reload()
  }, [reload])

  const current = state.key === key
  return { data: current ? state.data : undefined, error: current ? state.error : undefined, reload }
}
