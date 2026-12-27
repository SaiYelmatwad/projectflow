import { useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { ApiError } from '../api/client'
import { api } from '../api/endpoints'
import { DagView } from '../components/DagView'
import { ErrorBanner, Loading } from '../components/Feedback'
import { AddEdgeForm, AddTaskForm } from '../components/GraphForms'
import { TaskPanel } from '../components/TaskPanel'
import { useLoad } from '../hooks/useLoad'
import { atLeast, isEditable, WORKFLOW_ACTIONS } from '../lib/permissions'
import { subscribe, type StreamState } from '../lib/sse'

const STREAM_TEXT: Record<StreamState, string> = {
  connecting: 'Connecting to live updates',
  live: 'Live',
  reconnecting: 'Reconnecting, data may be out of date',
  stopped: 'Live updates unavailable',
}

export function WorkflowPage() {
  const { workflowId = '' } = useParams()
  // key resets all local state when the route changes
  return <WorkflowDetail key={workflowId} workflowId={workflowId} />
}

function WorkflowDetail({ workflowId }: { workflowId: string }) {
  const graph = useLoad(() => api.graph(workflowId), workflowId)
  const workspaces = useLoad(api.workspaces, 'workspaces')
  const [stream, setStream] = useState<StreamState>('connecting')
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const reloadGraph = graph.reload
  const reloadRoles = workspaces.reload
  const reloadAll = useCallback(() => {
    void reloadGraph()
    void reloadRoles()
  }, [reloadGraph, reloadRoles])

  useEffect(
    () => subscribe(`/api/workflows/${workflowId}/events`, reloadAll, setStream),
    [workflowId, reloadAll],
  )

  /** Runs a mutation, then refetches. A 403 or 409 means our view was stale, so refetch then too. */
  async function run(action: () => Promise<unknown>) {
    setBusy(true)
    setError(null)
    try {
      await action()
      await reloadGraph()
      return true
    } catch (e) {
      setError((e as Error).message)
      if (e instanceof ApiError && [403, 404, 409].includes(e.status)) reloadAll()
      return false
    } finally {
      setBusy(false)
    }
  }

  const loadError = graph.error ?? workspaces.error
  if (!graph.data || !workspaces.data) {
    return loadError
      ? <ErrorBanner message={loadError} onRetry={reloadAll} />
      : <Loading what="workflow" />
  }

  const { workflow, tasks, edges } = graph.data
  const role = workspaces.data.find((w) => w.id === workflow.workspaceId)?.role ?? 'VIEWER'
  const selected = tasks.find((t) => t.id === selectedId)
  const canEdit = atLeast(role, 'MEMBER') && isEditable(workflow)
  const ready = tasks.filter((t) => t.status === 'READY').length

  return (
    <>
      <Link to={`/?ws=${workflow.workspaceId}`}>All workflows</Link>
      <div className="toolbar">
        <h1>{workflow.name}</h1>
        <span className="muted">{workflow.status.toLowerCase()}, {ready} ready of {tasks.length} tasks</span>
        {atLeast(role, 'ADMIN') && WORKFLOW_ACTIONS[workflow.status].map((a) => (
          <button
            key={a.target}
            disabled={busy}
            onClick={() => {
              if (a.target === 'ARCHIVED' && !window.confirm('Archive this workflow? It becomes read only.')) return
              void run(() => api.setWorkflowStatus(workflow, a.target))
            }}
          >
            {a.label}
          </button>
        ))}
        <span className={`stream ${stream}`} role="status">{STREAM_TEXT[stream]}</span>
        <button onClick={reloadAll}>Refresh</button>
      </div>
      {workflow.status === 'DRAFT' && <p className="muted">Tasks can be started once an admin activates this workflow.</p>}

      <ErrorBanner message={error} onDismiss={() => setError(null)} />
      <ErrorBanner message={loadError} onRetry={reloadAll} />

      <div className="workspace">
        {tasks.length === 0
          ? <p className="canvas">No tasks yet.{canEdit && ' Add the first one below.'}</p>
          : <DagView tasks={tasks} edges={edges} selectedId={selectedId} onSelect={setSelectedId} />}
        {selected
          ? <TaskPanel graph={graph.data} task={selected} role={role} busy={busy} run={run} />
          : <aside className="panel muted">Select a task to see its dependencies and actions.</aside>}
      </div>

      {canEdit ? (
        <div className="forms">
          <AddTaskForm workflowId={workflow.id} busy={busy} run={run} />
          {tasks.length > 1 && <AddEdgeForm graph={graph.data} busy={busy} run={run} />}
        </div>
      ) : (
        <p className="muted">{isEditable(workflow) ? 'You have read-only access.' : 'This workflow is read only.'}</p>
      )}
    </>
  )
}
