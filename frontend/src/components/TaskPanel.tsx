import { currentUserId } from '../api/client'
import { api } from '../api/endpoints'
import type { Graph, Role, Task } from '../api/types'
import { atLeast, isEditable, TASK_ACTIONS, transitionBlocker } from '../lib/permissions'
import { statusText } from './DagView'

export function TaskPanel({ graph, task, role, busy, run }: {
  graph: Graph
  task: Task
  role: Role
  busy: boolean
  run: (action: () => Promise<unknown>) => void
}) {
  const { workflow, tasks, edges } = graph
  const userId = currentUserId()
  const blocker = transitionBlocker(task, workflow, role, userId)
  const canEdit = atLeast(role, 'MEMBER') && isEditable(workflow)
  const dependencies = edges.filter((e) => e.successorId === task.id)

  return (
    <aside className="panel" aria-label="Selected task">
      <h2>{task.title}</h2>
      <p className="muted">
        {statusText(task.status)}, priority {task.priority},{' '}
        {task.assigneeId ? (task.assigneeId === userId ? 'assigned to you' : 'assigned to someone else') : 'unassigned'}
      </p>
      {task.description && <p>{task.description}</p>}

      <div className="actions">
        {TASK_ACTIONS[task.status].map((a) => (
          <button
            key={a.target}
            disabled={busy || blocker !== null}
            onClick={() => {
              if (a.target === 'CANCELLED' && !window.confirm('Cancel this task? This cannot be undone.')) return
              run(() => api.transition(task, a.target))
            }}
          >
            {a.label}
          </button>
        ))}
      </div>
      {blocker && TASK_ACTIONS[task.status].length > 0 && <p className="muted">{blocker}</p>}

      <h3>Depends on</h3>
      {dependencies.length === 0 && <p className="muted">Nothing.</p>}
      <ul className="rows">
        {dependencies.map((e) => {
          const other = tasks.find((t) => t.id === e.predecessorId)
          return (
            <li key={e.predecessorId}>
              <span>{other?.title} ({other && statusText(other.status)})</span>
              {canEdit && (
                <button disabled={busy} onClick={() => run(() => api.removeEdge(workflow.id, e.predecessorId, task.id))}>
                  Remove
                </button>
              )}
            </li>
          )
        })}
      </ul>
    </aside>
  )
}
