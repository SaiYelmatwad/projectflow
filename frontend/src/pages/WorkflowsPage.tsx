import { useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { api } from '../api/endpoints'
import type { Role, Workspace } from '../api/types'
import { ErrorBanner, Loading } from '../components/Feedback'
import { useLoad } from '../hooks/useLoad'
import { atLeast } from '../lib/permissions'

export function WorkflowsPage() {
  const [params, setParams] = useSearchParams()
  const workspaces = useLoad(api.workspaces, 'workspaces')
  const [error, setError] = useState<string | null>(null)
  const selected = workspaces.data?.find((w) => w.id === params.get('ws')) ?? workspaces.data?.[0]

  async function createWorkspace(name: string) {
    const created = await api.createWorkspace(name)
    await workspaces.reload()
    setParams({ ws: created.id })
  }

  if (!workspaces.data) {
    return workspaces.error
      ? <ErrorBanner message={workspaces.error} onRetry={workspaces.reload} />
      : <Loading what="workspaces" />
  }

  return (
    <>
      <ErrorBanner message={error} onDismiss={() => setError(null)} />
      <div className="toolbar">
        <h1>Workflows</h1>
        {selected && (
          <label>
            Workspace
            <select value={selected.id} onChange={(e) => setParams({ ws: e.target.value })}>
              {workspaces.data.map((w) => <option key={w.id} value={w.id}>{w.name}</option>)}
            </select>
          </label>
        )}
        {selected && <span className="muted">Your role: {selected.role.toLowerCase()}</span>}
      </div>
      {selected
        ? <WorkflowList key={selected.id} workspace={selected} onError={setError} />
        : <p>Create a workspace to start. You will be its owner.</p>}
      <NameForm label="New workspace name" action="Create workspace" onSubmit={createWorkspace} onError={setError} />
      {selected && atLeast(selected.role, 'ADMIN') && (
        <MemberForm key={`members-${selected.id}`} workspace={selected} onError={setError} />
      )}
    </>
  )
}

function WorkflowList({ workspace, onError }: { workspace: Workspace; onError: (m: string) => void }) {
  const list = useLoad(() => api.workflows(workspace.id), workspace.id)

  return (
    <section>
      <ErrorBanner message={list.error} onRetry={list.reload} />
      {!list.data && !list.error && <Loading what="workflows" />}
      {list.data?.length === 0 && <p>No workflows in this workspace yet.</p>}
      <ul className="rows">
        {list.data?.map((w) => (
          <li key={w.id}>
            <Link to={`/workflows/${w.id}`}>{w.name}</Link>
            <span className="muted">{w.status.toLowerCase()}</span>
          </li>
        ))}
      </ul>
      {atLeast(workspace.role, 'MEMBER') && (
        <NameForm
          label="New workflow name"
          action="Create workflow"
          onError={onError}
          onSubmit={async (name) => {
            await api.createWorkflow(workspace.id, name)
            await list.reload()
          }}
        />
      )}
    </section>
  )
}

function NameForm({ label, action, onSubmit, onError }: {
  label: string
  action: string
  onSubmit: (name: string) => Promise<void>
  onError: (m: string) => void
}) {
  const [name, setName] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (!name.trim()) return
    setBusy(true)
    try {
      await onSubmit(name.trim())
      setName('')
    } catch (err) {
      onError((err as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} className="inline">
      <label>{label}<input value={name} onChange={(e) => setName(e.target.value)} maxLength={100} required /></label>
      <button disabled={busy}>{action}</button>
    </form>
  )
}

function MemberForm({ workspace, onError }: { workspace: Workspace; onError: (m: string) => void }) {
  const [done, setDone] = useState('')
  const roles: Role[] = ['VIEWER', 'MEMBER', 'ADMIN']
  if (workspace.role === 'OWNER') roles.push('OWNER')

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const form = e.currentTarget
    const data = new FormData(form)
    const email = String(data.get('email'))
    setDone('')
    try {
      await api.setMember(workspace.id, email, data.get('role') as Role)
      setDone(`Access saved for ${email}.`)
      form.reset()
    } catch (err) {
      onError((err as Error).message)
    }
  }

  return (
    <form onSubmit={submit} className="inline">
      <label>Member email (registered user)<input name="email" type="email" required /></label>
      <label>Role<select name="role">{roles.map((r) => <option key={r}>{r}</option>)}</select></label>
      <button>Save access</button>
      <span role="status" className="muted">{done}</span>
    </form>
  )
}
