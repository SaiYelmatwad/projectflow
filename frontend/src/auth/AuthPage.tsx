import { useState, type FormEvent } from 'react'
import { signIn } from '../api/client'
import { ErrorBanner } from '../components/Feedback'

export function AuthPage() {
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = Object.fromEntries(new FormData(event.currentTarget)) as Record<string, string>
    setBusy(true)
    setError(null)
    try {
      await signIn(mode, fields)
    } catch (e) {
      setError((e as Error).message)
      setBusy(false)
    }
  }

  const registering = mode === 'register'
  return (
    <main className="auth">
      <h1>ProjectFlow</h1>
      <p className="muted">Plan work as a graph. Tasks unlock when their dependencies are done.</p>
      <ErrorBanner message={error} />
      <form onSubmit={submit} className="stack">
        {registering && (
          <label>Name<input name="displayName" required maxLength={100} autoComplete="name" /></label>
        )}
        <label>Email<input name="email" type="email" required autoComplete="email" /></label>
        <label>
          Password
          <input
            name="password"
            type="password"
            required
            minLength={registering ? 12 : undefined}
            maxLength={72}
            autoComplete={registering ? 'new-password' : 'current-password'}
          />
        </label>
        <button className="primary" disabled={busy}>{registering ? 'Create account' : 'Sign in'}</button>
      </form>
      <button className="link" onClick={() => { setMode(registering ? 'login' : 'register'); setError(null) }}>
        {registering ? 'I already have an account' : 'Create an account'}
      </button>
    </main>
  )
}
