export function ErrorBanner({ message, onDismiss, onRetry }: {
  message?: string | null
  onDismiss?: () => void
  onRetry?: () => void
}) {
  if (!message) return null
  return (
    <div className="banner" role="alert">
      <span>{message}</span>
      {onRetry && <button onClick={onRetry}>Try again</button>}
      {onDismiss && <button onClick={onDismiss}>Dismiss</button>}
    </div>
  )
}

export const Loading = ({ what }: { what: string }) => <p className="muted" role="status">Loading {what}…</p>
