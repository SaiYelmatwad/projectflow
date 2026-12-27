import { useCallback, useEffect, useState, useSyncExternalStore } from 'react'
import { Link, Route, Routes } from 'react-router-dom'
import { getToken, onSessionChange, refresh, signOut } from './api/client'
import { AuthPage } from './auth/AuthPage'
import { ErrorBanner, Loading } from './components/Feedback'
import { WorkflowPage } from './pages/WorkflowPage'
import { WorkflowsPage } from './pages/WorkflowsPage'

export function App() {
  const signedIn = useSyncExternalStore(onSessionChange, () => getToken() !== null)
  const [restoring, setRestoring] = useState(true)
  const [error, setError] = useState<string | null>(null)

  // On page load, try to restore the session from the refresh cookie.
  const restore = useCallback(() => {
    setError(null)
    setRestoring(true)
    refresh()
      .catch(() => setError('Cannot reach the server.'))
      .finally(() => setRestoring(false))
  }, [])
  useEffect(restore, [restore])

  if (restoring) return <main className="page"><Loading what="your session" /></main>
  if (error) return <main className="page"><ErrorBanner message={error} onRetry={restore} /></main>
  if (!signedIn) return <AuthPage />

  return (
    <>
      <header className="top">
        <Link to="/">ProjectFlow</Link>
        <button onClick={() => signOut().catch(() => setError('Sign out failed.'))}>Sign out</button>
      </header>
      <main className="page">
        <Routes>
          <Route path="/workflows/:workflowId" element={<WorkflowPage />} />
          <Route path="*" element={<WorkflowsPage />} />
        </Routes>
      </main>
    </>
  )
}
