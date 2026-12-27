/**
 * The access token lives only in this module's memory, never in web storage.
 * The refresh token is an HttpOnly cookie that scripts cannot read.
 */
let accessToken: string | null = null
let inflightRefresh: Promise<boolean> | null = null
const listeners = new Set<() => void>()
const channel = 'BroadcastChannel' in window ? new BroadcastChannel('pf-auth') : null

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message)
  }
}

export const getToken = () => accessToken

export function currentUserId(): string | null {
  if (!accessToken) return null
  const payload = accessToken.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
  return JSON.parse(atob(payload)).sub as string
}

export function onSessionChange(listener: () => void) {
  listeners.add(listener)
  return () => void listeners.delete(listener)
}

function setToken(token: string | null) {
  const previous = currentUserId()
  accessToken = token
  // Another tab signed in as someone else: drop everything on screen.
  if (previous && token && currentUserId() !== previous) window.location.assign('/')
  listeners.forEach((l) => l())
}

channel?.addEventListener('message', () => setToken(null))

async function doRefresh(): Promise<boolean> {
  const res = await fetch('/api/auth/refresh', { method: 'POST' })
  if (res.ok) {
    setToken((await res.json()).accessToken)
    return true
  }
  if (res.status === 401) {
    setToken(null)
    return false
  }
  throw new ApiError(res.status, 'The server is unavailable')
}

/**
 * Refresh tokens rotate and reuse ends the session, so only one refresh may run at a time:
 * one promise per tab, and a Web Lock across tabs.
 */
export function refresh(): Promise<boolean> {
  inflightRefresh ??= (
    navigator.locks ? navigator.locks.request('pf-refresh', doRefresh) : doRefresh()
  ).finally(() => (inflightRefresh = null)) as Promise<boolean>
  return inflightRefresh
}

interface Options {
  method?: string
  body?: unknown
  /** Makes the request safe to retry after a network failure. */
  idempotencyKey?: string
}

export async function request<T>(path: string, options: Options = {}): Promise<T> {
  const { method = 'GET', body, idempotencyKey } = options
  const send = () => {
    const headers: Record<string, string> = {}
    if (accessToken) headers.Authorization = `Bearer ${accessToken}`
    if (body !== undefined) headers['Content-Type'] = 'application/json'
    if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey
    return fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  }

  const attempts = idempotencyKey ? 3 : 1
  let res: Response | undefined
  for (let i = 1; i <= attempts; i++) {
    try {
      res = await send()
      if (![502, 503, 504].includes(res.status) || i === attempts) break
    } catch {
      if (i === attempts) throw new ApiError(0, 'Cannot reach the server. Check your connection and try again.')
    }
    await new Promise((r) => setTimeout(r, 500 * i))
  }
  if (res!.status === 401 && !path.startsWith('/api/auth/') && (await refresh())) res = await send()

  if (!res!.ok) {
    const problem = await res!.json().catch(() => null)
    throw new ApiError(res!.status, problem?.detail ?? `Request failed (${res!.status})`)
  }
  return (res!.status === 204 ? undefined : await res!.json()) as T
}

export async function signIn(kind: 'login' | 'register', body: Record<string, string>) {
  const result = await request<{ accessToken: string }>(`/api/auth/${kind}`, { method: 'POST', body })
  setToken(result.accessToken)
}

export async function signOut() {
  await request('/api/auth/logout', { method: 'POST' })
  setToken(null)
  channel?.postMessage('logout')
}
